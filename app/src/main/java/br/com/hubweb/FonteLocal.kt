package br.com.hubweb

import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONArray
import org.json.JSONObject

/** Um GET simples, com limite de tamanho. Só http e https. */
object Baixador {
    fun bytes(url: String, maximo: Int, token: String? = null, tipoAceito: String = "*/*"): ByteArray {
        require(url.startsWith("https://", true) || url.startsWith("http://", true)) { "use http:// ou https://" }
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("Accept", tipoAceito)
            if (!token.isNullOrBlank() && url.startsWith("https://", true)) conn.setRequestProperty("Authorization", "Bearer $token")
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            if (conn.contentLengthLong > maximo) throw IllegalStateException("grande demais")
            val saida = ByteArrayOutputStream()
            conn.inputStream.use { e ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = e.read(buf)
                    if (n < 0) break
                    if (saida.size() + n > maximo) throw IllegalStateException("grande demais")
                    saida.write(buf, 0, n)
                }
            }
            return saida.toByteArray()
        } finally {
            conn.disconnect()
        }
    }

    fun texto(url: String, maximo: Int, token: String? = null) = String(bytes(url, maximo, token), Charsets.UTF_8)
}

/** O que chegou por QR code ou colado no modo Local: um JSON ou um endereço de onde baixá-lo uma vez. */
sealed class EntradaLocal {
    class Json(val texto: String) : EntradaLocal()
    class Endereco(val url: String) : EntradaLocal()
    object Invalida : EntradaLocal()

    companion object {
        fun ler(texto: String): EntradaLocal {
            val t = texto.trim().removePrefix("\uFEFF")
            return when {
                t.startsWith("{") || t.startsWith("[") -> Json(t)
                (t.startsWith("https://", true) || t.startsWith("http://", true)) && t.none { it.isWhitespace() } -> Endereco(t)
                else -> Invalida
            }
        }
    }
}

/** Mudanças pequenas no JSON do aparelho feitas pela tela, sem mexer no resto. */
object EdicaoLocal {
    const val MODELO = "{\n  \"apps\": []\n}"
    /** Um QR code comporta pouco mais que isto; acima, só por arquivo. */
    const val MAXIMO_QR = 2_300

    /** Põe (hash com sal) ou tira ([senha] vazia) a senha das Configurações no JSON. */
    fun comSenha(texto: String, senha: String): String = naTela(texto) { tela, raiz ->
        listOf("senha", "senhaSha256").forEach(raiz::remove) // lugares antigos
        if (senha.isEmpty()) tela.remove("senhaSha256") else tela.put("senhaSha256", Senhas.nova(senha))
    }

    /** Acrescenta um administrador à senha rotativa. */
    fun comTotp(texto: String, chave: ChaveTotp): String = naTela(texto) { tela, _ ->
        val t = tela.optJSONObject("totp") ?: JSONObject()
        t.put("ativo", true)
        t.put("chaves", (t.optJSONArray("chaves") ?: JSONArray()).put(JSONObject().put("nome", chave.nome).put("segredo", chave.segredo)))
        tela.put("totp", t)
    }

    private fun naTela(texto: String, mudar: (JSONObject, JSONObject) -> Unit): String {
        val t = texto.trim().removePrefix("\uFEFF").ifEmpty { MODELO }
        val raiz = if (t.startsWith("[")) JSONObject().put("apps", JSONArray(t)) else JSONObject(t)
        val seg = raiz.optJSONObject("seguranca") ?: JSONObject()
        val tela = seg.optJSONObject("telaConfiguracoes") ?: JSONObject()
        mudar(tela, raiz)
        if (tela.length() > 0) seg.put("telaConfiguracoes", tela) else seg.remove("telaConfiguracoes")
        if (seg.length() > 0) raiz.put("seguranca", seg) else raiz.remove("seguranca")
        return raiz.toString(2)
    }

    /** Sem espaços nem quebras, para caber no QR code; null = não cabe. */
    fun paraQr(texto: String): String? = runCatching {
        val t = texto.trim().removePrefix("\uFEFF")
        (if (t.startsWith("[")) JSONArray(t).toString() else JSONObject(t).toString()).replace("\\/", "/")
    }.getOrNull()?.takeIf { it.toByteArray(Charsets.UTF_8).size <= MAXIMO_QR }
}

/** As últimas versões do JSON que valeram neste aparelho (as 10 mais novas), para comparar e voltar. */
class HistoricoConfig(private val pasta: File) {
    class Versao(val id: String, val quando: Long, val bytes: Long)

    private fun arquivos() = pasta.listFiles { f -> NOME.matches(f.name) }?.sortedByDescending { it.name.substringBefore('.').toLong() }.orEmpty()

    /** Guarda [texto], se for diferente do último. */
    @Synchronized
    fun guardar(texto: String, agora: Long = System.currentTimeMillis()) {
        runCatching {
            pasta.mkdirs()
            val atuais = arquivos()
            if (atuais.firstOrNull()?.let(::abrir) == texto) return
            // O nome é o horário; se o relógio voltou, continua depois do último, para a ordem não se perder.
            val quando = maxOf(agora, (atuais.firstOrNull()?.name?.substringBefore('.')?.toLongOrNull() ?: 0L) + 1)
            ArquivoCifrado.gravar(File(pasta, "$quando.json"), texto)
            arquivos().drop(MAXIMO).forEach { it.delete() }
        }
    }

    fun versoes(): List<Versao> = arquivos().map { Versao(it.name.substringBefore('.'), it.name.substringBefore('.').toLong(), it.length()) }

    fun texto(id: String): String? = arquivos().firstOrNull { it.name == "$id.json" }?.let(::abrir)

    private fun abrir(f: File) = runCatching { ArquivoCifrado.ler(f) }.getOrNull()

    /** Cifra as versões guardadas em texto por um app anterior. */
    @Synchronized
    fun proteger() = arquivos().forEach { runCatching { ArquivoCifrado.proteger(it) } }

    private companion object {
        const val MAXIMO = 10
        val NOME = Regex("\\d{1,18}\\.json")
    }
}
