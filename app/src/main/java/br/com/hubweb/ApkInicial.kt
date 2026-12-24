package br.com.hubweb

import android.content.Context
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import org.json.JSONObject

/** O que `seguranca.gerarApk` deixa fazer. */
enum class RegraApk(val nome: String) {
    PERMITIR("permitir"), SEM_TOKEN("semToken"), BLOQUEAR("bloquear");

    companion object {
        /** Ausente = permitir. Escrito errado = bloquear: um engano não pode soltar o token. */
        fun de(v: Any?): RegraApk = when (v) {
            null, JSONObject.NULL, true -> PERMITIR
            else -> values().firstOrNull { it.nome.equals(v.toString().trim(), true) } ?: BLOQUEAR
        }
    }
}

/** A configuração que vai dentro de um APK gerado: um endereço de lista ou, no modo Local, o JSON inteiro. */
class ConfigInicial(val url: String, val token: String, val chaveLista: String, val textoLocal: String?, val origem: String) {
    fun json(): String = JSONObject().put("v", 1).put("url", url).put("token", token).put("chaveLista", chaveLista)
        .put("local", textoLocal ?: JSONObject.NULL).put("origem", origem).toString()

    companion object {
        /** null = ilegível, ou não traz nada que sirva. */
        fun ler(texto: String): ConfigInicial? = runCatching {
            val o = JSONObject(texto)
            val url = o.optString("url").trim().takeIf { it.startsWith("https://", true) || it.startsWith("http://", true) }.orEmpty()
            val local = if (o.isNull("local")) null else o.optString("local").ifBlank { null }
            ConfigInicial(url, o.optString("token"), o.optString("chaveLista"), local, o.optString("origem").take(80)).takeIf { url.isNotEmpty() || local != null }
        }.getOrNull()
    }
}

/**
 * Guarda e lê um bloco de dados na área de assinatura do APK (entre os arquivos e o índice do zip). A assinatura v2 não cobre
 * os blocos que ela não conhece, então o APK continua com a assinatura original: instala por cima e se atualiza como antes.
 * Pelo mesmo motivo, este bloco não é protegido: qualquer um pode trocá-lo. Por isso o app pergunta antes de usar.
 */
object BlocoApk {
    private const val ID = 0x48554257 // "HUBW"
    private const val ID_ENCHIMENTO = 0x42726577
    private const val PAGINA = 4096
    private const val MAXIMO_BLOCO = 32 * 1024 * 1024L
    private val MARCA = "APK Sig Block 42".toByteArray(Charsets.US_ASCII)

    private class Partes(val inicioBloco: Long, val inicioIndice: Long, val fim: Long, val eocd: ByteArray, val pares: List<Pair<Int, ByteArray>>)

    private fun intel(b: ByteArray) = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)

    private fun abrir(f: RandomAccessFile): Partes {
        val cauda = ByteArray(minOf(f.length(), 65_557L).toInt())
        f.seek(f.length() - cauda.size); f.readFully(cauda)
        val b = intel(cauda)
        val i = (cauda.size - 22 downTo 0).firstOrNull { b.getInt(it) == 0x06054b50 && (b.getShort(it + 20).toInt() and 0xffff) == cauda.size - it - 22 }
            ?: throw IllegalStateException("o arquivo não é um APK")
        val fim = f.length() - cauda.size + i
        val indice = b.getInt(i + 16).toLong() and 0xffffffffL
        check(indice in 32..fim) { "APK com índice inválido" }
        val rodape = ByteArray(24)
        f.seek(indice - 24); f.readFully(rodape)
        check(rodape.copyOfRange(8, 24).contentEquals(MARCA)) { "o APK não tem assinatura v2" }
        val tamanho = intel(rodape).getLong(0)
        check(tamanho in 24..MAXIMO_BLOCO && tamanho + 8 <= indice) { "assinatura do APK inválida" }
        val inicio = indice - tamanho - 8
        val bloco = ByteArray(tamanho.toInt() - 24)
        f.seek(inicio + 8); f.readFully(bloco)
        val r = intel(bloco)
        val pares = ArrayList<Pair<Int, ByteArray>>()
        while (r.remaining() >= 12) {
            val n = r.getLong()
            check(n in 4..r.remaining().toLong()) { "assinatura do APK inválida" }
            val id = r.getInt()
            pares += id to ByteArray(n.toInt() - 4).also { r.get(it) }
        }
        return Partes(inicio, indice, fim, cauda.copyOfRange(i, cauda.size), pares)
    }

    fun ler(apk: File): ByteArray? = runCatching { RandomAccessFile(apk, "r").use { f -> abrir(f).pares.firstOrNull { it.first == ID }?.second } }.getOrNull()

    /** O APK [origem] com [dados] dentro, pronto para ser escrito sem passar inteiro pela memória. */
    fun com(origem: File, dados: ByteArray): Fluxo {
        val p = RandomAccessFile(origem, "r").use(::abrir)
        val pares = p.pares.filter { it.first != ID && it.first != ID_ENCHIMENTO } + (ID to dados)
        val usado = 32L + pares.sumOf { 12L + it.second.size }
        // O índice do zip começa em um múltiplo de 4096, como o apksigner faz.
        var folga = ((PAGINA - usado % PAGINA) % PAGINA).toInt()
        if (folga in 1..11) folga += PAGINA
        val total = usado + folga
        check(total <= MAXIMO_BLOCO) { "a configuração é grande demais" }
        val b = ByteBuffer.allocate(total.toInt()).order(ByteOrder.LITTLE_ENDIAN)
        fun par(id: Int, v: ByteArray) { b.putLong(v.size + 4L).putInt(id).put(v) }
        b.putLong(total - 8)
        pares.forEach { par(it.first, it.second) }
        if (folga > 0) par(ID_ENCHIMENTO, ByteArray(folga - 12))
        b.putLong(total - 8).put(MARCA)
        val eocd = p.eocd.copyOf().also { intel(it).putInt(16, (p.inicioBloco + total).toInt()) }
        return Fluxo(p.inicioBloco + total + (p.fim - p.inicioIndice) + eocd.size) { saida ->
            RandomAccessFile(origem, "r").use { f ->
                copiar(f, 0, p.inicioBloco, saida)
                saida.write(b.array())
                copiar(f, p.inicioIndice, p.fim, saida)
                saida.write(eocd)
            }
        }
    }

    private fun copiar(f: RandomAccessFile, de: Long, ate: Long, saida: OutputStream) {
        val buf = ByteArray(64 * 1024)
        f.seek(de)
        var falta = ate - de
        while (falta > 0) {
            val n = f.read(buf, 0, minOf(buf.size.toLong(), falta).toInt())
            if (n < 0) throw java.io.EOFException()
            saida.write(buf, 0, n)
            falta -= n
        }
    }
}

/** "Gerar APK com esta configuração" e a leitura dela na primeira abertura. */
object ApkInicial {
    private const val MAXIMO_TEXTO = 10_000_000

    /** O build da empresa leva o endereço e o token dela no próprio código, com ou sem a opção do token. */
    val tokenNoApp: Boolean get() = BuildConfig.EMPRESA_TOKEN.isNotEmpty()

    fun empacotar(c: ConfigInicial): ByteArray =
        ByteArrayOutputStream().also { s -> GZIPOutputStream(s).use { it.write(c.json().toByteArray(Charsets.UTF_8)) } }.toByteArray()

    fun desempacotar(b: ByteArray): ConfigInicial? = runCatching {
        val saida = ByteArrayOutputStream()
        GZIPInputStream(ByteArrayInputStream(b)).use { e ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = e.read(buf)
                if (n < 0) break
                if (saida.size() + n > MAXIMO_TEXTO * 2) return null
                saida.write(buf, 0, n)
            }
        }
        ConfigInicial.ler(saida.toString("UTF-8"))
    }.getOrNull()

    /** O que seria levado agora; sem [comToken], ficam o token da lista e a chave de assinatura. */
    fun daqui(ctx: Context, prefs: Prefs, repo: ConfigRepo, comToken: Boolean) = ConfigInicial(
        prefs.configUrl, if (comToken) prefs.token else "", if (comToken) prefs.chaveLista else "",
        if (prefs.modoLocal) repo.textoAtual().ifEmpty { null } else null, DeviceInfo.nomeApp(ctx) ?: DeviceInfo.name(ctx),
    )

    fun gerar(ctx: Context, prefs: Prefs, repo: ConfigRepo, comToken: Boolean): Fluxo {
        val regra = repo.regraApk
        check(regra != RegraApk.BLOQUEAR) { "A lista não permite gerar o APK (seguranca.gerarApk)." }
        check(!comToken || regra == RegraApk.PERMITIR) { "A lista não permite levar o token no APK (seguranca.gerarApk)." }
        check(prefs.temFonte) { "Este aparelho ainda não tem configuração." }
        check(ctx.applicationInfo.splitSourceDirs.isNullOrEmpty()) { "O HubWeb foi instalado em partes: não dá para gerar um APK único." }
        return BlocoApk.com(File(ctx.applicationInfo.sourceDir), empacotar(daqui(ctx, prefs, repo, comToken)))
    }

    fun nomeArquivo(ctx: Context): String {
        val v = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull().orEmpty()
        return "HubWeb-$v-configurado.apk"
    }

    /** A configuração que veio neste APK, se ainda for preciso usá-la: só em aparelho sem configuração. */
    fun oferta(ctx: Context, prefs: Prefs, listaRecebida: Boolean): ConfigInicial? {
        val semeado = BuildConfig.EMPRESA_URL.isNotEmpty() && prefs.configUrl == BuildConfig.EMPRESA_URL && !listaRecebida
        if (prefs.removido || prefs.urlGerenciada || prefs.modoLocal || (prefs.configUrl.isNotBlank() && !semeado)) return null
        val dados = BlocoApk.ler(File(ctx.applicationInfo.sourceDir)) ?: return null
        if (marca(dados) == prefs.apkRecusado) return null
        val c = desempacotar(dados) ?: return null
        val igual = c.textoLocal == null && c.url == prefs.configUrl && (c.token.isEmpty() || c.token == prefs.token) && (c.chaveLista.isEmpty() || c.chaveLista == prefs.chaveLista)
        return c.takeIf { !igual }
    }

    fun recusar(ctx: Context, prefs: Prefs) {
        prefs.apkRecusado = BlocoApk.ler(File(ctx.applicationInfo.sourceDir))?.let(::marca).orEmpty()
        AppLog.historico("configuração do APK → recusada")
    }

    /** Põe em vigor. Devolve o erro, e então a oferta continua de pé. Chamar na thread principal. */
    fun usar(c: ConfigInicial, prefs: Prefs, repo: ConfigRepo): String? {
        val antes = Triple(prefs.configUrl, prefs.token, prefs.chaveLista)
        // O token que já estava aqui é de outro endereço: não pode seguir para o novo.
        if (c.url.isNotEmpty()) { prefs.configUrl = c.url; prefs.token = c.token; prefs.chaveLista = c.chaveLista }
        if (c.textoLocal != null) repo.salvarLocal(c.textoLocal)?.let { erro ->
            prefs.configUrl = antes.first; prefs.token = antes.second; prefs.chaveLista = antes.third
            return erro
        }
        AppLog.historico("configuração do APK → usada (${if (c.textoLocal != null) "modo Local" else AppLog.limpa(c.url)})")
        return null
    }

    private fun marca(dados: ByteArray) = java.security.MessageDigest.getInstance("SHA-256").digest(dados).joinToString("") { "%02x".format(it) }
}
