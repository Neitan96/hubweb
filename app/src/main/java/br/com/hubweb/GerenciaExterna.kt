package br.com.hubweb

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.InputStream
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import org.json.JSONObject

/**
 * A gerência pelo servidor do chat (`gerencia.servidor`). O pedido chega pela conexão do [ClienteConversa] só com um
 * bilhete de uso único; o corpo e a resposta vão por HTTPS em `aparelhos/canal/<bilhete>`. Nenhuma porta é aberta.
 */
class GerenciaExterna(
    /** O segredo que prova ao servidor que este é o mesmo aparelho que foi aprovado lá. */
    private val lerChave: () -> String,
    private val estadoAparelho: () -> JSONObject,
    private val responder: (PedidoHttp, quem: String, perfil: Perfil) -> RespostaHttp,
) {
    /** O máximo que este aparelho aceita do servidor. */
    @Volatile var perfil: Perfil = Perfil.OPERADOR
    val chave: String get() = lerChave()

    /** O que o servidor disse deste aparelho, em palavras; mexido só na thread principal. */
    var situacao by mutableStateOf(SEM_CONEXAO); private set
    var aprovado by mutableStateOf(false); private set

    private val fila = ThreadPoolExecutor(3, 3, 10, TimeUnit.SECONDS, ArrayBlockingQueue(16)) { r -> Thread(r, "hubweb-gerencia-externa").apply { isDaemon = true } }
        .apply { allowCoreThreadTimeOut(true) }

    /** [s] é a situação que veio do servidor; null = ele não tem o painel. */
    fun conectou(s: String?) {
        aprovado = s == "aprovado"
        situacao = when (s) {
            "aprovado" -> "Conectado"
            "pendente" -> "Esperando aprovação no painel do servidor"
            "cheio" -> "O servidor chegou ao limite de aparelhos"
            else -> "O servidor não tem o painel: atualize-o e defina ADMIN_SENHA"
        }
    }

    fun caiu() { aprovado = false; situacao = SEM_CONEXAO; ligacao = null }

    /** A conexão do momento, enquanto ela durar. */
    var ligacao: ((String) -> Boolean)? = null
    /** O servidor guardou o lote de pontos de cobertura (veja [Cobertura]). */
    var aoConfirmarCobertura: ((String) -> Unit)? = null

    /** Manda uma mensagem ao servidor; false = agora não dá (sem conexão ou não aprovado). */
    fun mandar(o: JSONObject): Boolean = aprovado && ligacao?.invoke(o.toString()) == true

    fun entrada(): JSONObject = JSONObject().put("chave", chave).put("perfil", perfil.nome)

    /** Monta o resumo que aparece na lista de aparelhos e o entrega a [enviar], fora da thread principal. */
    fun resumo(enviar: (String) -> Unit) = naFila { enviar(JSONObject().put("tipo", "gerenciaResumo").put("resumo", resumir(estadoAparelho())).toString()) }

    fun atender(urlServidor: String, o: JSONObject) {
        val bilhete = o.optString("bilhete").takeIf { BILHETE.matches(it) } ?: return
        naFila { trocar(canal(urlServidor, bilhete), o) }
    }

    private fun naFila(acao: () -> Unit) {
        try {
            fila.execute { runCatching(acao).onFailure { AppLog.historico("gerência → falha com o servidor: ${it.javaClass.simpleName}") } }
        } catch (_: RejectedExecutionException) {} // cheia: o servidor avisa quem pediu quando o prazo acabar
    }

    private fun trocar(canal: String, o: JSONObject) {
        val tamanho = o.optLong("tamanho", 0)
        val r = if (tamanho <= 0) chamar(o, 0, ByteArray(0).inputStream()) else
            http.newCall(Request.Builder().url(canal).build()).execute().use { corpo ->
                if (!corpo.isSuccessful) return // quem pediu já saiu
                chamar(o, tamanho, corpo.body!!.byteStream())
            }
        http.newCall(Request.Builder().url(canal).header("X-Status", r.status.toString()).post(corpoDe(r)).build()).execute().close()
    }

    private fun chamar(o: JSONObject, tamanho: Long, entrada: InputStream): RespostaHttp {
        val quem = o.optString("quem").take(60).ifEmpty { "?" } + " (servidor)"
        // Quem manda é o aparelho: o servidor não passa do perfil que a lista permitiu.
        val pedido = minOf(Perfil.de(o.optString("perfil")) ?: Perfil.LEITURA, perfil)
        val p = PedidoHttp(o.optString("metodo"), "/api/v1/" + o.optString("rota"), ServidorHttp.parametros(o.optString("consulta")), emptyMap(), tamanho, "servidor", entrada)
        return try {
            responder(p, quem, pedido)
        } catch (e: Exception) {
            AppLog.historico("gerência → erro ao atender ${o.optString("rota").take(60)}: ${e.javaClass.simpleName}")
            RespostaHttp.erro(500, "Erro ao atender o pedido.")
        }
    }

    private fun corpoDe(r: RespostaHttp) = object : RequestBody() {
        override fun contentType() = r.tipo.toMediaTypeOrNull()
        override fun contentLength() = r.tamanho
        override fun isOneShot() = r.fluxo != null
        override fun writeTo(sink: BufferedSink) = r.escrever(sink.outputStream())
    }

    companion object {
        private const val SEM_CONEXAO = "Sem conexão com o servidor"
        private val BILHETE = Regex("[0-9a-f]{64}")
        // Sem redirecionar: o bilhete e o conteúdo só vão ao servidor escrito na lista.
        private val http: OkHttpClient by lazy {
            OkHttpClient.Builder().followRedirects(false).connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS).build()
        }

        /** `wss://servidor/conversa/ws` → `https://servidor/conversa/aparelhos/canal/<bilhete>`. */
        fun canal(urlServidor: String, bilhete: String): String {
            val u = urlServidor.substringBefore('?').trimEnd('/').removeSuffix("/ws")
            val http = if (u.startsWith("ws", true)) "http" + u.substring(2) else u
            return "$http/aparelhos/canal/$bilhete"
        }

        fun resumir(e: JSONObject): JSONObject {
            val a = e.optJSONObject("aparelho") ?: JSONObject()
            val s = e.optJSONObject("saude") ?: JSONObject()
            val f = e.optJSONObject("fonte") ?: JSONObject()
            val c = e.optJSONObject("colaborador")
            fun str(o: JSONObject?, k: String) = if (o == null || o.isNull(k)) null else o.optString(k).ifEmpty { null }
            return JSONObject()
                .put("modelo", str(a, "modelo")).put("android", str(a, "android")).put("grupo", str(a, "grupo")).put("versaoApp", str(e, "versaoApp"))
                .put("ip", str(s, "ip")).put("bateria", if (s.isNull("bateriaPercentual")) null else s.optInt("bateriaPercentual")).put("carregando", s.optBoolean("carregando", false))
                .put("colaborador", str(c, "nome") ?: str(c, "codigo"))
                .put("sistema", e.optJSONArray("abertos").objetos().firstOrNull { it.optBoolean("naTela") }?.let { str(it, "nome") })
                .put("modo", str(f, "modo")).put("erro", str(f, "erro")?.take(200))
        }
    }
}
