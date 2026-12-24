package br.com.hubweb

import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Download que continua de onde parou quando a rede cai (cabeçalho `Range`), sem gravar o arquivo. Quem lê não percebe a
 * queda; a conferência do conteúdo (SHA-256) fica com quem usa. [esperas] são as pausas entre as tentativas seguidas.
 */
class EntradaRetomavel(
    private val url: String,
    private val cancelado: () -> Boolean = { false },
    private val esperas: List<Long> = listOf(2_000, 5_000, 15_000, 30_000, 60_000, 60_000),
) : InputStream() {
    private class Definitivo(m: String) : IOException(m)

    /** Tamanho do arquivo; -1 enquanto não se sabe. */
    @Volatile var total = -1L; private set
    private var lidos = 0L
    private var falhas = 0
    private var conn: HttpURLConnection? = null
    private var corpo: InputStream? = null

    private fun abrir(): InputStream {
        val c = URL(url).openConnection() as HttpURLConnection
        conn = c
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        c.setRequestProperty("User-Agent", "HubWeb-Android")
        c.setRequestProperty("Accept-Encoding", "identity")
        if (lidos > 0) c.setRequestProperty("Range", "bytes=$lidos-")
        val codigo = c.responseCode
        when {
            codigo == 429 || codigo >= 500 -> throw IOException("HTTP $codigo")
            codigo !in 200..299 -> throw Definitivo("HTTP $codigo")
            lidos > 0 && codigo != 206 -> throw Definitivo("a rede caiu, e o servidor não continua downloads interrompidos")
        }
        if (lidos == 0L) total = c.contentLengthLong
        return c.inputStream.also { corpo = it }
    }

    override fun read(): Int {
        val b = ByteArray(1)
        return if (read(b, 0, 1) < 0) -1 else b[0].toInt() and 0xff
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        while (true) {
            if (cancelado()) throw IOException("cancelado")
            if (total in 1..lidos) return -1
            try {
                val n = (corpo ?: abrir()).read(b, off, len)
                if (n < 0) {
                    if (total <= 0) return -1
                    throw IOException("a conexão caiu")
                }
                lidos += n
                falhas = 0
                return n
            } catch (e: Definitivo) {
                throw e
            } catch (e: IOException) {
                fechar()
                if (falhas >= esperas.size) throw e
                esperar(esperas[falhas++])
            }
        }
    }

    private fun esperar(ms: Long) {
        var resta = ms
        while (resta > 0 && !cancelado()) { Thread.sleep(minOf(resta, 250)); resta -= 250 }
    }

    private fun fechar() {
        runCatching { corpo?.close() }
        runCatching { conn?.disconnect() }
        corpo = null
        conn = null
    }

    override fun close() = fechar()
}
