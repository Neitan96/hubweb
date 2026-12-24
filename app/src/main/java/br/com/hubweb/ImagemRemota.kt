package br.com.hubweb

import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/** Uma imagem da lista (fundo, logo) guardada no aparelho: só é baixada de novo quando a URL muda. Usar na thread principal. */
class ImagemRemota(
    private val arquivo: File, private val maximoPx: Int, private val prefs: Prefs,
    private val urlGuardada: () -> String, private val guardarUrl: (String) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private var baixando = false
    var imagem by mutableStateOf<ImageBitmap?>(null); private set

    /** Sem URL, apaga. Enquanto a nova não chega (ou se o download falhar), continua a anterior. */
    fun usar(url: String?) {
        if (url == null) {
            arquivo.delete()
            guardarUrl("")
            imagem = null
            return
        }
        if (imagem == null && arquivo.exists()) imagem = decodificar(arquivo, maximoPx)
        if ((url == urlGuardada() && arquivo.exists()) || baixando) return
        baixando = true
        val token = prefs.token
        val servidorDaLista = runCatching { URL(prefs.configUrl).host }.getOrNull()
        thread(name = "hubweb-imagem") {
            try {
                val tmp = File(arquivo.parentFile, arquivo.name + ".tmp")
                baixar(url, token, servidorDaLista, tmp)
                if (!tmp.renameTo(arquivo)) { arquivo.delete(); tmp.renameTo(arquivo) }
                val nova = decodificar(arquivo, maximoPx)
                main.post { guardarUrl(url); imagem = nova; baixando = false }
            } catch (_: Exception) {
                main.post { baixando = false } // tenta de novo no próximo refresh
            }
        }
    }

    /** Apaga a cópia guardada e baixa outra; a da tela fica até a nova chegar. Devolve quantos bytes saíram. */
    fun baixarDeNovo(): Long {
        val url = urlGuardada()
        if (url.isEmpty() || baixando) return 0
        val bytes = arquivo.length()
        arquivo.delete()
        guardarUrl("")
        usar(url)
        return bytes
    }

    private fun baixar(url: String, token: String, servidorDaLista: String?, to: File) {
        val u = URL(url)
        val conn = u.openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 20_000
            // O token só vai se a imagem estiver no mesmo servidor da lista e por HTTPS.
            if (token.isNotBlank() && u.protocol == "https" && u.host.equals(servidorDaLista, ignoreCase = true)) {
                conn.setRequestProperty("Authorization", "Bearer $token")
            }
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            if (conn.contentLengthLong > MAX_IMAGE) throw IllegalStateException("Imagem muito grande")
            conn.inputStream.use { input ->
                to.outputStream().use { out ->
                    val buf = ByteArray(16 * 1024)
                    var total = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > MAX_IMAGE) throw IllegalStateException("Imagem muito grande")
                        out.write(buf, 0, n)
                    }
                }
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(to.path, bounds)
            if (bounds.outWidth <= 0) {
                to.delete()
                throw IllegalStateException("Imagem inválida")
            }
        } finally {
            conn.disconnect()
        }
    }

    /** Reduz para no máximo ~[maxPx] no maior lado, para não estourar a memória. */
    private fun decodificar(file: File, maxPx: Int): ImageBitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxPx) sample *= 2
        BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?.asImageBitmap()
    } catch (_: Throwable) {
        null
    }

    private companion object { const val MAX_IMAGE = 15_000_000L }
}
