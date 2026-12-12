package br.com.hubweb

import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject

/** O que precisa sobreviver a uma reconexão (e ao app sair e voltar da tela). Só na memória. */
class FilaConversa {
    /** Mensagens do coletor ainda sem o `recebida` do servidor, por `ref`, na ordem. */
    val pendentes = LinkedHashMap<String, JSONObject>()
    /** Mensagens do servidor já mostradas: ele reenvia o que não teve `entregue`. */
    private val vistas = LinkedHashSet<String>()

    fun nova(ref: String, texto: String, de: String, chamado: Boolean) {
        pendentes[ref] = JSONObject().put("tipo", "msg").put("ref", ref).put("texto", texto).put("de", de).put("chamado", chamado)
        while (pendentes.size > MAXIMO_PENDENTES) pendentes.remove(pendentes.keys.first())
    }

    /** true na primeira vez que a mensagem aparece. */
    fun primeiraVez(chave: String): Boolean {
        if (!vistas.add(chave)) return false
        if (vistas.size > MAXIMO_VISTAS) vistas.remove(vistas.first())
        return true
    }

    private companion object {
        const val MAXIMO_PENDENTES = 50
        const val MAXIMO_VISTAS = 500
    }
}

/**
 * Lado do coletor no servidor de chat (pasta `servidor-conversa/`): um WebSocket que se reconecta sozinho.
 * Todo o estado é mexido na thread de [naTela]; os avisos do OkHttp são repassados para ela.
 */
class ClienteConversa(
    private val url: String,
    private val token: String,
    private val id: String,
    private val nome: String,
    private val fila: FilaConversa,
    private val naTela: (() -> Unit) -> Unit,
    private val depois: (Long, () -> Unit) -> Unit,
    private val aoReceber: (de: String, texto: String) -> Unit,
    private val aoMudar: () -> Unit,
) {
    var conectado = false; private set
    var erro: String? = null; private set
    /** Quem está no painel do servidor. */
    var presentes: List<String> = emptyList(); private set

    private var socket: WebSocket? = null
    private var parado = false
    private var falhas = 0

    fun iniciar() {
        parado = false
        conectar()
    }

    fun parar() {
        parado = true
        conectado = false
        socket?.close(1000, null)
        socket = null
    }

    /** Manda o que está na fila; sem conexão, vai quando ela voltar. */
    fun enviarPendentes() {
        if (conectado) fila.pendentes.values.forEach { socket?.send(it.toString()) }
    }

    private fun conectar() {
        if (parado) return
        val pedido = runCatching { Request.Builder().url(url).build() }.getOrElse {
            erro = "Endereço do servidor de chat inválido."
            aoMudar()
            return
        }
        socket = http.newWebSocket(pedido, object : WebSocketListener() {
            // Avisos de uma conexão que já foi trocada são ignorados.
            private fun atual(w: WebSocket, acao: () -> Unit) = naTela { if (w === socket && !parado) acao() }

            override fun onOpen(webSocket: WebSocket, response: Response) = atual(webSocket) {
                webSocket.send(JSONObject().put("tipo", "entrar").put("papel", "coletor").put("token", token).put("id", id).put("nome", nome).toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) = atual(webSocket) { tratar(webSocket, text) }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                atual(webSocket) { caiu() }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = atual(webSocket) { caiu() }
        })
    }

    private fun tratar(w: WebSocket, texto: String) {
        val o = runCatching { JSONObject(texto) }.getOrNull() ?: return
        when (o.optString("tipo")) {
            "ok" -> {
                conectado = true
                erro = null
                falhas = 0
                enviarPendentes()
                aoMudar()
            }
            "erro" -> {
                erro = o.optString("erro").take(120)
                AppLog.historico("conversa → servidor recusou: $erro")
                // Token errado não se conserta sozinho; insistir só bloquearia o endereço no servidor.
                w.close(1000, null)
                caiu(ESPERA_RECUSADO_MS)
            }
            "recebida" -> {
                fila.pendentes.remove(o.optString("ref"))
                aoMudar()
            }
            "msg" -> {
                val id = o.optLong("id")
                val corpo = o.optString("texto")
                if (fila.primeiraVez("$id:${o.optLong("hora")}")) aoReceber(o.optString("de").take(60).ifEmpty { "Servidor" }, corpo)
                w.send(JSONObject().put("tipo", "entregue").put("id", id).toString())
            }
            "presentes" -> {
                val a = o.optJSONArray("nomes")
                presentes = if (a == null) emptyList() else (0 until a.length()).map { a.optString(it).take(60) }
                aoMudar()
            }
        }
    }

    private fun caiu(esperaFixa: Long = 0) {
        socket = null
        conectado = false
        presentes = emptyList()
        aoMudar()
        // Espera crescente com um sorteio, para os coletores não voltarem todos juntos depois de uma queda do servidor.
        val base = (2_000L shl minOf(falhas++, 5)).coerceAtMost(60_000L)
        val espera = if (esperaFixa > 0) esperaFixa else base + (Math.random() * base / 2).toLong()
        depois(espera) { if (socket == null) conectar() }
    }

    private companion object {
        const val ESPERA_RECUSADO_MS = 5 * 60_000L
        val http: OkHttpClient by lazy { OkHttpClient.Builder().pingInterval(30, TimeUnit.SECONDS).build() }
    }
}
