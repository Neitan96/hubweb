package br.com.hubweb

import android.content.Context
import android.net.ConnectivityManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.storage.StorageManager
import androidx.annotation.WorkerThread
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.json.JSONObject
import kotlin.concurrent.thread

/**
 * O motor Gecko fora do APK (a build padrão, sem `-Pcompleto`): baixado para a pasta do app, conferido e removido sem passar pelo
 * instalador do Android. A pasta leva a versão do Gecko: atualizar o HubWeb aproveita o que já está no aparelho, e só há
 * download novo quando a versão do Gecko muda. O arquivo é o pacote oficial da Mozilla, e só serve o que tiver
 * exatamente o SHA-256 gravado nesta build ou, na versão que a lista pedir ([GeckoVersoes]), o publicado pela Mozilla.
 */
object GeckoPacote {
    const val MB = 1_048_576L
    private const val FOLGA = 60 * MB
    private const val PRONTO = "pronto"
    private const val RECURSOS = "recursos.zip"
    private const val EXTENSAO = "hubweb-ext"
    private val LIB = Regex("jni/arm64-v8a/(lib[A-Za-z0-9_.-]+\\.so)")
    private const val OMNI = "assets/omni.ja"
    private const val ESPERA_MS = 30 * 60_000L
    /** Resposta de [instalar] quando o download começou. */
    const val BAIXANDO = "baixando o Gecko"

    private val main by lazy { Handler(Looper.getMainLooper()) }

    /** 0 a 100 durante o download; -1 = parado. */
    var progresso by mutableIntStateOf(-1); private set
    var mensagem by mutableStateOf<String?>(null); private set
    var instalado by mutableStateOf(false); private set
    /** Por que a última tentativa falhou; null = deu certo ou nunca tentou. */
    var erro: String? = null; private set
    @Volatile private var cancelado = false

    /** A regra em vigor (`atualizacao.gecko`); a tela principal a liga à lista. */
    var regra: () -> RegraGecko = { RegraGecko() }
    private var prefs: Prefs? = null
    private var aoTerminar: ((String) -> Unit)? = null
    private var regraVista: RegraGecko? = null
    private var sorteado = 0L

    /**
     * O Gecko só carrega num processo da mesma arquitetura, a principal do aparelho. Constar como aceita não basta: um
     * aparelho Intel com tradução também lista arm64, e o Gecko derrubaria o app.
     */
    val compativel: Boolean get() = compativel(BuildConfig.GECKO_ABI, Build.SUPPORTED_ABIS)
    internal fun compativel(abi: String, doAparelho: Array<String>) = doAparelho.firstOrNull() == abi

    fun raiz(ctx: Context) = File(ctx.filesDir, "gecko-motor")
    private fun versoes(ctx: Context) = GeckoVersoes(raiz(ctx), BuildConfig.GECKO_VERSAO)
    /** A do Gecko em uso: a da build ou a que a lista pediu. */
    fun pasta(ctx: Context) = versoes(ctx).let { it.pasta(it.ativa) }

    /** A versão nova que acabou de ser abandonada por não abrir; avisada quando o app estiver de pé. */
    private var abandonada: String? = null

    /** No começo do processo principal, antes de tudo: troca de versão ou volta atrás, se for o caso. */
    fun comecar(ctx: Context) {
        runCatching { abandonada = versoes(ctx).comecar(if (travou(ctx)) marcaAbertura(ctx).lastModified() else null) }
    }

    /** Há uma versão nova baixada que só entra quando o app reiniciar. */
    var esperaReinicio = false; private set
    fun completo(p: File) = File(p, PRONTO).isFile

    /** Dá para abrir sistemas no Gecko agora? */
    val disponivel: Boolean get() = compativel && (BuildConfig.GECKO || GeckoExterno.pasta != null)

    fun ligar(ctx: Context, p: Prefs) {
        prefs = p
        if (!BuildConfig.GECKO_SEPARADO) {
            // Trocou o app padrão pelo completo: o baixado só ocuparia espaço.
            if (raiz(ctx).exists()) thread(name = "hubweb-gecko-limpeza") { raiz(ctx).deleteRecursively() }
            return
        }
        instalado = GeckoExterno.pasta != null
        espacoLivre(ctx) // já deixa a primeira medida pronta
        abandonada?.let { AppLog.registrar("gecko_abandonado", null, "o Gecko $it não abriu ${GeckoVersoes.MAXIMO_FALHAS} vezes: voltou para o ${BuildConfig.GECKO_VERSAO}") }
        abandonada = null
        // Sobras: versões anteriores do Gecko e downloads interrompidos. E, se o app foi atualizado, refaz os recursos agora,
        // e não quando alguém abrir um sistema.
        if (progresso < 0) thread(name = "hubweb-gecko-limpeza") {
            GeckoExterno.pasta?.let { g -> runCatching { recursos(ctx, g) } }
            versoes(ctx).sobras().forEach { it.deleteRecursively() }
        }
    }

    /** O livre mais o que o Android libera limpando o cache de outros apps. Pode demorar: nunca na thread da tela. */
    @WorkerThread
    private fun medirEspaco(ctx: Context): Long = runCatching {
        val sm = ctx.getSystemService(StorageManager::class.java)
        maxOf(ctx.filesDir.usableSpace, sm.getAllocatableBytes(sm.getUuidForPath(ctx.filesDir)))
    }.getOrElse { ctx.filesDir.usableSpace }

    private var medido by mutableLongStateOf(0L)
    @Volatile private var medidoEm = 0L

    /** A última medida, renovada em segundo plano; antes da primeira, só o espaço livre. [baixar] mede de novo. */
    fun espacoLivre(ctx: Context): Long {
        val app = ctx.applicationContext
        val agora = SystemClock.elapsedRealtime()
        if (medidoEm == 0L || agora - medidoEm > 10_000) {
            medidoEm = agora
            thread(name = "hubweb-gecko-espaco") { val v = medirEspaco(app); main.post { medido = v } }
        }
        return maxOf(app.filesDir.usableSpace, medido)
    }

    private fun faltaMemoria(minimo: Long, livre: Long) = "Memória insuficiente: precisa de ${minimo / MB} MB livres e há ${livre / MB} MB."

    /** Memória livre exigida para baixar (nunca menos que o necessário para instalar). */
    val espacoNecessario: Long get() = regra().espacoMinimo(prefs?.geckoEspacoMinimoMb ?: 0, BuildConfig.GECKO_BYTES + FOLGA)

    fun ocupa(ctx: Context): Long = raiz(ctx).walkTopDown().filter { it.isFile }.sumOf { it.length() }

    fun cancelar() {
        cancelado = true
        prefs?.geckoQuerido = false
    }

    private fun recusar(motivo: String): String {
        mensagem = motivo
        erro = motivo
        return motivo
    }

    /**
     * Começa a baixar; chamar na thread principal. Devolve [BAIXANDO] ou o motivo de não ter começado; [aoFim] recebe o
     * resultado quando o download termina. Pedido de uma pessoa fica lembrado: se uma atualização do app trocar a versão do
     * Gecko, a nova é baixada sozinha.
     */
    fun instalar(ctx: Context, aoFim: ((String) -> Unit)? = null): String {
        if (BuildConfig.GECKO) return "este app já traz o Gecko"
        if (!BuildConfig.GECKO_SEPARADO) return "esta versão do app não usa o Gecko"
        if (instalado) return "o Gecko já está instalado"
        if (progresso >= 0) return "o Gecko já está sendo baixado"
        if (regra().instalar == false) return recusar("A lista não permite o Gecko neste aparelho.")
        if (!compativel) return recusar("Este aparelho não é de 64 bits (arm64): o Gecko não funciona nele.")
        val app = ctx.applicationContext
        val alvo = versaoAlvo(app)
        if (versoes(app).completa(alvo)) { ativar(app, alvo); prefs?.geckoQuerido = true; return Comandos.OK }
        val livre = espacoLivre(app)
        val minimo = espacoNecessario
        if (livre < minimo) return recusar(faltaMemoria(minimo, livre))
        prefs?.geckoQuerido = true
        baixarVersao(app, alvo, minimo, aoFim)
        return BAIXANDO
    }

    private fun versaoAlvo(ctx: Context): String {
        val r = regra()
        return versoes(ctx).alvo(r.versao, r.versao != null && Rollout(r.percentual).inclui(DeviceInfo.serial(ctx), DeviceInfo.androidId(ctx), DeviceInfo.name(ctx), 0L))
    }

    /** Passa a usar [v] já, se o motor ainda não foi carregado; senão, quando o app reiniciar. */
    private fun ativar(app: Context, v: String) {
        val vs = versoes(app)
        if (MotorGecko.iniciado) { vs.proxima = v; esperaReinicio = true; mensagem = "Gecko ${v.substringBefore('.')} atualizado: entra quando o app reiniciar."; return }
        vs.usar(v)
        esperaReinicio = false
        GeckoExterno.pasta = pasta(app)
        instalado = true
    }

    /** Baixa o Gecko [pedida] em segundo plano e passa a usá-lo; chamar na thread principal. */
    private fun baixarVersao(app: Context, pedida: String, minimo: Long, aoFim: ((String) -> Unit)?) {
        val primeira = !instalado
        aoTerminar = aoFim
        progresso = 0
        mensagem = null
        erro = null
        cancelado = false
        val r0 = regra()
        thread(name = "hubweb-gecko") {
            val acordado = app.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "hubweb:gecko")
            acordado.acquire(30 * 60_000L)
            val r = runCatching {
                // Sem alcançar a Mozilla não há como conferir a versão da lista: a primeira instalação fica com a da build.
                val sha = if (pedida == BuildConfig.GECKO_VERSAO) BuildConfig.GECKO_SHA256 else runCatching { shaDaMozilla(pedida) }.getOrElse { if (primeira) null else throw it }
                val v = if (sha == null) BuildConfig.GECKO_VERSAO else pedida
                baixar(app, v, sha ?: BuildConfig.GECKO_SHA256, r0.endereco(enderecoDe(v), v), minimo)
                v
            }
            runCatching { acordado.release() }
            main.post {
                progresso = -1
                r.onSuccess { v ->
                    mensagem = "Gecko instalado."
                    ativar(app, v)
                    AppLog.historico("gecko → instalado ($v)" + if (esperaReinicio) ", entra quando o app reiniciar" else "")
                }.onFailure {
                    mensagem = if (cancelado) "Download cancelado." else "Não foi possível instalar: ${it.message ?: it.javaClass.simpleName}"
                    erro = mensagem
                    AppLog.historico("gecko → $mensagem")
                }
                val avisar = aoTerminar
                aoTerminar = null
                avisar?.invoke(if (erro == null) Comandos.OK else erro.orEmpty())
            }
        }
    }

    private fun enderecoDe(v: String) = BuildConfig.GECKO_URL.replace(BuildConfig.GECKO_VERSAO, v)

    /**
     * O SHA-256 que a Mozilla publica ao lado do pacote, por https e sempre no endereço dela: nem a lista nem um espelho
     * (`url`) conseguem fazer o app aceitar outro arquivo.
     */
    @WorkerThread
    private fun shaDaMozilla(v: String): String {
        val c = java.net.URL(enderecoDe(v) + ".sha256").openConnection() as java.net.HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 15_000
            c.instanceFollowRedirects = false
            if (c.responseCode != 200) throw IOException("a Mozilla não tem o Gecko $v (HTTP ${c.responseCode})")
            val t = c.inputStream.use { e -> val b = ByteArray(200); var n = 0; while (n < b.size) { val l = e.read(b, n, b.size - n); if (l < 0) break; n += l }; String(b, 0, n, Charsets.US_ASCII) }
            return SHA.find(t.trim())?.value?.lowercase() ?: throw IOException("a Mozilla não informou o SHA-256 do Gecko $v")
        } finally { c.disconnect() }
    }

    private val SHA = Regex("^[0-9A-Fa-f]{64}\\b")

    /**
     * O que a lista manda, ou o que falta depois de uma atualização do app; chamada a cada poucos segundos. Tenta de novo a
     * cada [ESPERA_MS], ou na hora se a regra mudar. [espalharSegundos] sorteia o começo, para muitos aparelhos não baixarem
     * juntos. Devolve true quando a remoção precisa ser feita (quem chama fecha os sistemas antes).
     */
    fun verificar(ctx: Context, espalharSegundos: Int, agora: Long, aoFim: (String) -> Unit): Boolean {
        val p = prefs ?: return false
        if (!BuildConfig.GECKO_SEPARADO || progresso >= 0) return false
        val r = regra()
        when (r.passo(p.geckoQuerido, instalado)) {
            RegraGecko.Passo.REMOVER -> return true
            RegraGecko.Passo.NADA -> if (!instalado) return false
            RegraGecko.Passo.BAIXAR -> Unit
        }
        if (!compativel) { erro = "aparelho sem arm64"; return false }
        val vs = versoes(ctx)
        val alvo = versaoAlvo(ctx)
        if (instalado) {
            if (alvo == (vs.proxima ?: vs.ativa)) return false
            if (alvo == vs.ativa) { vs.proxima = null; esperaReinicio = false; mensagem = null; return false }
            if (vs.completa(alvo)) { ativar(ctx.applicationContext, alvo); return false }
        }
        val mudou = regraVista != null && regraVista != r
        if (regraVista == null || mudou) sorteado = agora + if (espalharSegundos > 0) kotlin.random.Random.nextLong(espalharSegundos * 1000L + 1) else 0L
        if (mudou) p.geckoTentativaEm = 0
        regraVista = r
        if (agora < sorteado || (agora - p.geckoTentativaEm) in 0 until ESPERA_MS) return false
        if (r.somenteWifi && ctx.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered) {
            mensagem = "Esperando uma rede Wi-Fi para baixar o Gecko."
            return false
        }
        p.geckoTentativaEm = agora
        if (!instalado) { instalar(ctx, aoFim); return false }
        val livre = espacoLivre(ctx)
        val minimo = espacoNecessario
        if (livre < minimo) recusar(faltaMemoria(minimo, livre)) else baixarVersao(ctx.applicationContext, alvo, minimo, aoFim)
        return false
    }

    /** Situação para a telemetria e o painel. */
    fun estadoJson(ctx: Context): JSONObject {
        val nulo = JSONObject.NULL
        return JSONObject()
            .put("instalado", BuildConfig.GECKO || instalado)
            .put("versao", versaoPronta ?: nulo)
            .put("versaoEsperando", if (BuildConfig.GECKO_SEPARADO) versoes(ctx).proxima ?: nulo else nulo)
            .put("versaoRecusada", if (BuildConfig.GECKO_SEPARADO) versoes(ctx).recusada ?: nulo else nulo)
            .put("embutido", BuildConfig.GECKO)
            .put("compativel", compativel)
            .put("instalar", regra().instalar ?: nulo)
            .put("ultimaAbertura", when (aberturaCrua(ctx)) { "abriu" -> "funcionou"; "abrindo" -> "nao_terminou"; else -> nulo })
            .put("tempoAbertura", tempoAbertura(ctx) ?: nulo)
            .apply {
                if (!BuildConfig.GECKO_SEPARADO) return@apply
                put("baixandoPercentual", if (progresso >= 0) progresso else nulo)
                put("ocupaMb", ocupa(ctx) / MB).put("espacoMinimoMb", espacoNecessario / MB).put("espacoLivreMb", espacoLivre(ctx) / MB)
                put("erro", erro ?: nulo)
            }
    }

    /** Versão do Gecko que os sistemas usam agora; null = não há Gecko neste aparelho. */
    val versaoPronta: String? get() = (GeckoExterno.pasta?.name ?: BuildConfig.GECKO_VERSAO).takeIf { disponivel }

    @WorkerThread
    private fun baixar(app: Context, versao: String, sha256: String, endereco: String, minimo: Long) {
        val livre = medirEspaco(app)
        if (livre < minimo) throw IOException(faltaMemoria(minimo, livre))
        val sm = app.getSystemService(StorageManager::class.java)
        // Pede ao Android que libere cache de outros apps, se só assim couber.
        if (app.filesDir.usableSpace < minimo) sm.allocateBytes(sm.getUuidForPath(app.filesDir), BuildConfig.GECKO_BYTES + FOLGA)
        val tmp = File(raiz(app), "baixando")
        tmp.deleteRecursively()
        try {
            EntradaRetomavel(endereco, { cancelado }).use { e ->
                extrair(e, tmp, sha256, BuildConfig.GECKO_BYTES + 20 * MB) { lidos ->
                    val p = (lidos * 100 / e.total.coerceAtLeast(lidos)).toInt().coerceIn(0, 99)
                    if (p != progresso) main.post { if (progresso in 0 until p) progresso = p }
                }
            }
            montarRecursos(app, tmp, File(tmp, "omni.ja").inputStream())
            File(tmp, "omni.ja").delete()
            val destino = versoes(app).pasta(versao)
            destino.deleteRecursively()
            if (!tmp.renameTo(destino)) throw IOException("não foi possível gravar na pasta do app")
            File(destino, PRONTO).writeText(sha256)
        } catch (e: Throwable) {
            tmp.deleteRecursively()
            throw e
        }
    }

    /**
     * Extrai do pacote só as bibliotecas e o omni.ja, direto da rede (sem guardar o arquivo baixado, que pesa ~90 MB). O
     * SHA-256 é do pacote inteiro e sai no fim: não conferiu, lança, e quem chama apaga tudo antes de qualquer uso.
     */
    fun extrair(entrada: InputStream, destino: File, sha256: String, limite: Long, aoLer: (Long) -> Unit = {}) {
        val libs = File(destino, "lib").apply { mkdirs() }
        var lidos = 0L
        val contado = object : java.io.FilterInputStream(entrada) {
            override fun read(): Int = super.read().also { if (it >= 0) lidos++ }
            override fun read(b: ByteArray, o: Int, n: Int): Int = super.read(b, o, n).also { if (it > 0) { lidos += it; aoLer(lidos) } }
        }
        val digest = MessageDigest.getInstance("SHA-256")
        val resumo = DigestInputStream(contado.buffered(64 * 1024), digest)
        val zip = ZipInputStream(resumo)
        val buf = ByteArray(64 * 1024)
        var gravados = 0L
        while (true) {
            val e = zip.nextEntry ?: break
            val lib = LIB.matchEntire(e.name)?.groupValues?.get(1)
            val alvo = if (lib != null) File(libs, lib) else if (e.name == OMNI) File(destino, "omni.ja") else continue
            alvo.outputStream().use { s ->
                while (true) {
                    val n = zip.read(buf)
                    if (n < 0) break
                    gravados += n
                    if (gravados > limite) throw IOException("pacote maior que o esperado")
                    s.write(buf, 0, n)
                }
            }
            alvo.setReadOnly()
        }
        while (resumo.read(buf) >= 0) { /* o índice no fim do zip também entra no SHA-256 */ }
        val feito = digest.digest().joinToString("") { "%02x".format(it) }
        if (feito != sha256.lowercase()) throw IOException("o arquivo baixado não é o esperado (SHA-256 diferente)")
        if (!File(destino, "omni.ja").isFile || !File(libs, "libxul.so").isFile) throw IOException("pacote incompleto")
    }

    /** Muda a cada instalação do app: a extensão interna do HubWeb vai junto do omni.ja e precisa acompanhar. */
    private fun marcaDoApp(ctx: Context) = "${BuildConfig.VERSION_CODE}-${ctx.packageManager.getPackageInfo(ctx.packageName, 0).lastUpdateTime}"

    /** O zip com o omni.ja e a extensão desta versão do app, refeito se o app foi atualizado. */
    @Synchronized
    fun recursos(ctx: Context, p: File): File {
        val f = File(p, RECURSOS)
        if (runCatching { File(p, "app").readText() }.getOrNull() == marcaDoApp(ctx) && f.isFile) return f
        val omni = File(p, "omni.tmp")
        try {
            ZipFile(f).use { z -> z.getInputStream(z.getEntry(OMNI)).use { e -> omni.outputStream().use { e.copyTo(it) } } }
            montarRecursos(ctx, p, omni.inputStream())
        } finally {
            omni.delete()
        }
        return f
    }

    private fun montarRecursos(ctx: Context, p: File, omni: InputStream) {
        val dados = omni.use { it.readBytes() }
        val novo = File(p, "$RECURSOS.tmp")
        ZipOutputStream(novo.outputStream().buffered()).use { z ->
            // Sem compressão, o Gecko lê o omni.ja direto do arquivo, em vez de abri-lo inteiro na memória.
            z.putNextEntry(ZipEntry(OMNI).apply { method = ZipEntry.STORED; size = dados.size.toLong(); compressedSize = size; crc = CRC32().apply { update(dados) }.value })
            z.write(dados)
            z.closeEntry()
            ctx.assets.list(EXTENSAO).orEmpty().forEach { nome ->
                z.putNextEntry(ZipEntry("assets/$EXTENSAO/$nome"))
                ctx.assets.open("$EXTENSAO/$nome").use { it.copyTo(z) }
                z.closeEntry()
            }
        }
        val f = File(p, RECURSOS)
        f.delete()
        if (!novo.renameTo(f)) throw IOException("não foi possível gravar os recursos do Gecko")
        File(p, "app").writeText(marcaDoApp(ctx))
    }

    /** Apaga o Gecko; os logins dos sistemas ficam. Devolve true se o app precisa reiniciar (o motor já estava em uso). */
    fun remover(ctx: Context, emUso: Boolean): Boolean {
        if (progresso >= 0) return false
        prefs?.geckoQuerido = false
        erro = null
        File(pasta(ctx), PRONTO).delete()
        raiz(ctx).deleteRecursively()
        esperaReinicio = false
        GeckoExterno.pasta = null
        instalado = false
        mensagem = "Gecko removido."
        AppLog.historico("gecko → removido")
        return emUso
    }

    // ------------------------------------------------------------ resultado da última abertura

    private fun marcaAbertura(ctx: Context) = File(ctx.filesDir, "gecko-abrindo")

    fun vaiAbrir(ctx: Context) { runCatching { marcaAbertura(ctx).writeText("abrindo") } }
    /** O motor iniciou sem problema, e nenhuma página foi pedida ainda. */
    fun motorSubiu(ctx: Context) { runCatching { marcaAbertura(ctx).writeText("motor") } }
    /** [resumo]: o tempo de cada etapa ([GeckoAbertura]). */
    fun abriu(ctx: Context, resumo: String) {
        runCatching { marcaAbertura(ctx).writeText("abriu\n$resumo") }
        if (BuildConfig.GECKO_SEPARADO) runCatching { versoes(ctx).abriu() }
    }
    /** A última vez que o motor foi iniciado, ou uma página pedida, não chegou ao fim. */
    fun travou(ctx: Context) = aberturaCrua(ctx) == "abrindo"
    private fun tempoAbertura(ctx: Context) = runCatching { marcaAbertura(ctx).readLines().getOrNull(1) }.getOrNull()

    private fun aberturaCrua(ctx: Context) = runCatching { marcaAbertura(ctx).readLines().firstOrNull() }.getOrNull()

    /** Texto para as Configurações: o Gecko abriu da última vez ou derrubou o app? */
    fun ultimaAbertura(ctx: Context): String? = when (aberturaCrua(ctx)) {
        "abriu" -> "Última abertura: funcionou" + (tempoAbertura(ctx)?.let { " em $it" } ?: "") + "."
        "abrindo" -> "Última abertura: não terminou." + (saida(ctx)?.let { "\n$it" } ?: "")
        else -> null
    }

    /** O que o Android registrou quando um processo do app caiu (Android 11 ou mais). */
    private fun saida(ctx: Context): String? {
        if (Build.VERSION.SDK_INT < 30) return null
        return runCatching {
            ctx.getSystemService(android.app.ActivityManager::class.java).getHistoricalProcessExitReasons(ctx.packageName, 0, 5)
                .joinToString("\n") { "${it.processName.substringAfter(ctx.packageName).ifEmpty { "app" }}: motivo ${it.reason}, status ${it.status} ${it.description.orEmpty()}".trim() }
        }.getOrNull()?.ifEmpty { null }
    }
}
