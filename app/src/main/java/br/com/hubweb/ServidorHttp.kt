package br.com.hubweb

import java.io.BufferedInputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import org.json.JSONObject

class PedidoHttp(
    val metodo: String,
    /** Caminho sem a parte depois do `?`. */
    val rota: String,
    val parametros: Map<String, String>,
    val cabecalhos: Map<String, String>,
    val tamanho: Long,
    val origem: String,
    private val entrada: InputStream,
) {
    /** O corpo inteiro como texto; null se passar de [maximo] bytes ou vier cortado. */
    fun texto(maximo: Int): String? {
        if (tamanho > maximo) return null
        val dados = ByteArray(tamanho.toInt())
        // Corpo a conta-gotas não segura um atendente: 15 s, mais 1 s a cada 20 KB.
        val prazo = System.nanoTime() + (15 + tamanho / 20_000) * 1_000_000_000L
        var n = 0
        while (n < dados.size) {
            if (System.nanoTime() > prazo) return null
            val r = entrada.read(dados, n, dados.size - n)
            if (r < 0) return null
            n += r
        }
        return String(dados, Charsets.UTF_8)
    }

    /** Copia o corpo para [destino] sem o pôr na memória; false se vier cortado. */
    fun copiar(destino: java.io.OutputStream): Boolean {
        val buf = ByteArray(64 * 1024)
        var falta = tamanho
        while (falta > 0) {
            val r = entrada.read(buf, 0, minOf(buf.size.toLong(), falta).toInt())
            if (r < 0) return false
            destino.write(buf, 0, r)
            falta -= r
        }
        return true
    }
}

/** Um corpo grande, escrito aos poucos em vez de montado na memória. */
class Fluxo(val tamanho: Long, val escrever: (java.io.OutputStream) -> Unit)

class RespostaHttp(
    val status: Int,
    val tipo: String,
    val corpo: ByteArray,
    val cabecalhos: Map<String, String> = emptyMap(),
    /** No lugar de [corpo]. */
    val fluxo: Fluxo? = null,
) {
    val tamanho: Long get() = fluxo?.tamanho ?: corpo.size.toLong()
    fun escrever(saida: java.io.OutputStream) = fluxo?.escrever?.invoke(saida) ?: saida.write(corpo)

    companion object {
        fun json(status: Int, o: Any) = RespostaHttp(status, "application/json; charset=utf-8", o.toString().toByteArray(Charsets.UTF_8))
        fun erro(status: Int, motivo: String) = json(status, JSONObject().put("erro", motivo))
        fun html(corpo: ByteArray, csp: String) = RespostaHttp(200, "text/html; charset=utf-8", corpo, mapOf("Content-Security-Policy" to csp))
    }
}

/**
 * Servidor HTTP mínimo para a rede local, usado pelo chat e pela gerência. Só atende endereços privados, um pedido por
 * conexão. Sem HTTPS, salvo com [fabrica]: quem consegue escutar a rede lê o que passa.
 */
class ServidorHttp(
    private val nome: String,
    private val fabrica: () -> ServerSocket = { ServerSocket() },
    /** Quem pode conectar, além da regra da rede privada. */
    private val aceita: (InetAddress) -> Boolean = { true },
    /** false = [aceita] decide sozinha (uma lista de endereços liberados pode incluir a VPN). */
    private val soRedePrivada: Boolean = true,
    /** Cabeçalhos a mais em toda resposta (CORS, por exemplo). */
    private val extras: (Map<String, String>) -> Map<String, String> = { emptyMap() },
    private val responder: (PedidoHttp) -> RespostaHttp,
) {
    private var socket: ServerSocket? = null
    private var atendentes: ThreadPoolExecutor? = null

    /** Devolve a porta em uso, ou lança se não deu para abrir. */
    fun iniciar(porta: Int): Int {
        val s = fabrica()
        s.reuseAddress = true
        try { s.bind(InetSocketAddress(porta)) } catch (e: Exception) { runCatching { s.close() }; throw e }
        socket = s
        val pool = ThreadPoolExecutor(4, 4, 10, TimeUnit.SECONDS, ArrayBlockingQueue(32))
        pool.allowCoreThreadTimeOut(true)
        atendentes = pool
        Thread({
            while (!s.isClosed) {
                val cliente = try { s.accept() } catch (_: Exception) { continue }
                if ((soRedePrivada && !daRede(cliente.inetAddress)) || !aceita(cliente.inetAddress)) { runCatching { cliente.close() }; continue }
                try {
                    pool.execute { runCatching { atender(cliente) }; runCatching { cliente.close() } }
                } catch (_: Exception) { runCatching { cliente.close() } } // fila cheia ou desligando
            }
        }, "hubweb-$nome").apply { isDaemon = true }.start()
        return s.localPort
    }

    /** Abre na primeira porta livre de [portas]; se nenhuma servir, lança o erro da primeira. */
    fun iniciar(portas: List<Int>): Int {
        var erro: Exception? = null
        for (p in portas) try { return iniciar(p) } catch (e: Exception) { if (erro == null) erro = e }
        throw erro ?: IllegalArgumentException("nenhuma porta")
    }

    fun parar() {
        runCatching { socket?.close() }
        atendentes?.shutdownNow()
        socket = null
        atendentes = null
    }

    private fun atender(cliente: Socket) {
        cliente.soTimeout = 5_000
        val prazo = System.nanoTime() + PRAZO_CABECALHO_NS // quem manda os cabeçalhos a conta-gotas não segura um atendente
        val entrada = BufferedInputStream(cliente.getInputStream())
        val partes = linha(entrada, prazo)?.split(' ') ?: return
        if (partes.size < 3) return
        val cabecalhos = HashMap<String, String>()
        var lidos = 0
        while (true) {
            val l = linha(entrada, prazo) ?: return
            if (l.isEmpty()) break
            if (++lidos > 60) return
            val i = l.indexOf(':')
            if (i > 0) cabecalhos[l.substring(0, i).trim().lowercase()] = l.substring(i + 1).trim()
        }
        val tamanho = cabecalhos["content-length"]?.let { it.toLongOrNull() ?: -1 } ?: 0
        val r = when {
            // Checagem prévia do navegador (CORS): não tem corpo nem chega às rotas.
            partes[0] == "OPTIONS" -> RespostaHttp(204, "text/plain", ByteArray(0))
            tamanho < 0 || cabecalhos.containsKey("transfer-encoding") -> RespostaHttp.erro(400, "Tamanho do corpo inválido.")
            else -> try {
                responder(
                    PedidoHttp(
                        partes[0], partes[1].substringBefore('?'), parametros(partes[1].substringAfter('?', "")), cabecalhos, tamanho,
                        cliente.inetAddress.hostAddress ?: "?", entrada,
                    ),
                )
            } catch (e: Exception) {
                AppLog.historico("$nome → erro ao atender ${partes[1].substringBefore('?').take(60)}: ${e.javaClass.simpleName}")
                RespostaHttp.erro(500, "Erro ao atender o pedido.")
            }
        }
        val cabeca = StringBuilder("HTTP/1.1 ${r.status} ${RAZOES[r.status] ?: "Erro"}\r\nContent-Type: ${r.tipo}\r\nContent-Length: ${r.tamanho}\r\n")
        val padrao = linkedMapOf(
            "Cache-Control" to "no-store", "X-Content-Type-Options" to "nosniff", "X-Frame-Options" to "DENY",
            "Referrer-Policy" to "no-referrer", "Content-Security-Policy" to "default-src 'none'; frame-ancestors 'none'",
        )
        (padrao + r.cabecalhos + extras(cabecalhos)).forEach { (k, v) -> cabeca.append(k).append(": ").append(v.filter { it >= ' ' }).append("\r\n") }
        cabeca.append("Connection: close\r\n\r\n")
        cliente.getOutputStream().apply {
            write(cabeca.toString().toByteArray(Charsets.ISO_8859_1))
            if (partes[0] != "HEAD") r.escrever(this)
            flush()
        }
    }

    private fun linha(e: InputStream, prazo: Long): String? {
        val b = java.io.ByteArrayOutputStream(80)
        while (true) {
            val c = e.read()
            if (c < 0 || System.nanoTime() > prazo) return null
            if (c == '\n'.code) return b.toString("ISO-8859-1").trimEnd('\r')
            if (b.size() >= MAXIMO_LINHA) return null
            b.write(c)
        }
    }

    companion object {
        private const val MAXIMO_LINHA = 4_000
        private const val PRAZO_CABECALHO_NS = 10_000_000_000L
        private val RAZOES = mapOf(
            200 to "OK", 202 to "Accepted", 204 to "No Content", 400 to "Bad Request", 401 to "Unauthorized", 403 to "Forbidden", 404 to "Not Found",
            405 to "Method Not Allowed", 409 to "Conflict", 413 to "Payload Too Large", 422 to "Unprocessable Entity", 429 to "Too Many Requests",
            500 to "Internal Server Error", 503 to "Service Unavailable",
        )

        fun daRede(a: InetAddress) = a.isSiteLocalAddress || a.isLinkLocalAddress || a.isLoopbackAddress

        fun parametros(s: String): Map<String, String> = s.split('&').filter { '=' in it }.associate { p ->
            fun d(t: String) = runCatching { URLDecoder.decode(t, "UTF-8") }.getOrDefault("")
            d(p.substringBefore('=')) to d(p.substringAfter('='))
        }
    }
}
