package br.com.hubweb

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import java.io.File
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Imagens, CSS e scripts da aparência (do chat e do painel de gerência). A referência é um endereço http(s), guardado em
 * disco para valer sem rede; `data:` embutido no JSON; ou `arquivo:nome`, enviado pelo painel ao aparelho. Falhou: vale o
 * que estava guardado ou, sem nada, o visual padrão.
 */
object Recursos {
    private const val MAXIMO = 3_000_000
    private const val VALIDADE_MS = 6 * 3_600_000L
    private const val REPETIR_MS = 60_000L
    private val NOME = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,79}")
    private val falhas = HashMap<String, Long>()

    fun nomeValido(nome: String): String? = nome.trim().takeIf { NOME.matches(it) && ".." !in it }

    fun pasta(ctx: Context) = File(ctx.filesDir, "midia")

    /** Só as formas aceitas; null = ignorar. */
    fun referencia(v: String?): String? = v?.trim()?.takeIf {
        it.startsWith("https://", true) || it.startsWith("http://", true) || it.startsWith("data:", true) ||
            (it.startsWith("arquivo:") && nomeValido(it.removePrefix("arquivo:")) != null)
    }

    /** O conteúdo de [ref]. Pode esperar a rede na primeira vez: não chamar na thread principal. */
    fun bytes(ctx: Context, ref: String?): ByteArray? {
        val r = referencia(ref) ?: return null
        return when {
            r.startsWith("data:", true) -> runCatching {
                val dados = r.substringAfter(',')
                if (r.substringBefore(',').endsWith(";base64", true)) Base64.decode(dados, Base64.DEFAULT)
                else java.net.URLDecoder.decode(dados.replace("+", "%2B"), "UTF-8").toByteArray()
            }.getOrNull()
            r.startsWith("arquivo:") -> File(pasta(ctx), r.removePrefix("arquivo:")).takeIf { it.isFile }?.readBytes()
            else -> {
                val f = File(File(ctx.cacheDir, "recursos"), sha256Hex(r))
                if (!f.exists()) baixar(r, f)
                else if (System.currentTimeMillis() - f.lastModified() !in 0..VALIDADE_MS) thread(name = "hubweb-recurso") { baixar(r, f) }
                f.takeIf { it.exists() }?.readBytes()
            }
        }
    }

    private fun baixar(url: String, destino: File) {
        val agora = System.currentTimeMillis()
        synchronized(falhas) { if (agora - (falhas[url] ?: 0L) in 0 until REPETIR_MS) return; falhas[url] = agora }
        runCatching {
            val b = Baixador.bytes(url, MAXIMO)
            destino.parentFile?.mkdirs()
            val tmp = File(destino.path + "." + Thread.currentThread().id + ".tmp")
            tmp.writeBytes(b)
            if (!tmp.renameTo(destino)) { destino.delete(); tmp.renameTo(destino) }
        }.onFailure { AppLog.historico("aparência → não foi possível baixar ${AppLog.limpa(url)}: ${it.message}") }
    }

    /** Tipo da imagem pelo começo do arquivo; null = não é uma imagem que o navegador e o app mostrem. */
    fun tipoImagem(b: ByteArray): String? {
        fun comeca(vararg v: Int) = b.size > v.size && v.indices.all { b[it].toInt() and 0xff == v[it] }
        return when {
            comeca(0x89, 0x50, 0x4e, 0x47) -> "image/png"
            comeca(0xff, 0xd8, 0xff) -> "image/jpeg"
            comeca(0x47, 0x49, 0x46, 0x38) -> "image/gif"
            comeca(0x52, 0x49, 0x46, 0x46) && b.size > 12 && String(b, 8, 4, Charsets.ISO_8859_1) == "WEBP" -> "image/webp"
            else -> null
        }
    }

    fun resposta(ctx: Context, ref: String?): RespostaHttp {
        val b = bytes(ctx, ref)
        val tipo = b?.let(::tipoImagem) ?: return RespostaHttp.erro(404, "Imagem indisponível.")
        return RespostaHttp(200, tipo, b, mapOf("Cache-Control" to "max-age=3600"))
    }

    fun imagem(ctx: Context, ref: String?, maximo: Int): ImageBitmap? = runCatching {
        val b = bytes(ctx, ref) ?: return null
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(b, 0, b.size, o)
        var n = 1
        while (o.outWidth / (n * 2) >= maximo || o.outHeight / (n * 2) >= maximo) n *= 2
        BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = n })?.asImageBitmap()
    }.getOrNull()
}

/** A imagem de [ref] para a tela; null enquanto carrega ou se não der para mostrar. */
@Composable
fun rememberImagem(ref: String?, maximo: Int = 256): ImageBitmap? {
    val ctx = LocalContext.current.applicationContext
    var img by remember(ref) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(ref) { if (ref != null) img = withContext(Dispatchers.IO) { Recursos.imagem(ctx, ref, maximo) } }
    return img
}
