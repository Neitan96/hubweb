package br.com.hubweb

import android.annotation.SuppressLint
import android.content.Context
import dalvik.system.BaseDexClassLoader
import java.io.File

/**
 * O que o GeckoView pergunta para achar os arquivos dele. As chamadas chegam aqui pelo desvio feito na compilação
 * (buildSrc/DesvioGecko): os nomes e as assinaturas dos três métodos são os do Android e não podem mudar.
 */
object GeckoExterno {
    /** A pasta do Gecko baixado; null = embutido no APK (ou não instalado). */
    @Volatile var pasta: File? = null

    /**
     * As bibliotecas que outras procuram só pelo nome. O Android não olha a nossa pasta, mas aceita as que já estão
     * carregadas: por isso entram todas, nesta ordem (cada uma só depende das anteriores).
     */
    private val BASE = listOf(
        "mozglue", "nss3", "gkcodecs", "lgpllibs", "softokn3", "freebl3", "mozavutil", "mozavcodec", "GLESv2_angle", "EGL_angle",
    )
    private var baseCarregada = false

    private fun arquivo(p: File, nome: String) = File(p, "lib/lib$nome.so")

    @JvmStatic
    @Synchronized
    @SuppressLint("UnsafeDynamicallyLoadedCode") // só arquivos do pacote conferido por SHA-256 (GeckoPacote)
    fun loadLibrary(nome: String) {
        val p = pasta
        if (p == null || !arquivo(p, nome).exists()) { System.loadLibrary(nome); return }
        if (!baseCarregada) {
            BASE.forEach { System.load(arquivo(p, it).path) }
            baseCarregada = true
        }
        if (nome !in BASE) System.load(arquivo(p, nome).path)
    }

    @JvmStatic
    fun findLibrary(origem: BaseDexClassLoader, nome: String): String? =
        pasta?.let { arquivo(it, nome) }?.takeIf { it.exists() }?.path ?: origem.findLibrary(nome)

    /** O arquivo que faz o papel do APK: tem o omni.ja e a extensão interna. */
    @JvmStatic
    fun getPackageResourcePath(ctx: Context): String = pasta?.let { GeckoPacote.recursos(ctx, it).path } ?: ctx.packageResourcePath
}
