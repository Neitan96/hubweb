package br.com.hubweb

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import java.io.File
import java.io.IOException

/** Arquivos que passam entre o aparelho e as páginas: nome do download e cópia para upload no Gecko. */
object ArquivosWeb {
    private const val VALIDADE_MS = 24 * 60 * 60_000L
    private const val NOME_MAX = 100
    private val genericos = setOf(
        "application/octet-stream", "binary/octet-stream", "application/force-download",
        "application/x-download", "application/download", "application/x-force-download",
    )

    /** Tipo sem significado ("só bytes") vira null: com ele o Android trocaria "relatorio.txt" por "relatorio.bin". */
    fun tipoUtil(mime: String?): String? =
        mime?.substringBefore(';')?.trim()?.lowercase()?.takeIf { it.isNotEmpty() && it !in genericos }

    fun nomeDownload(url: String, disposition: String?, mime: String?): String =
        URLUtil.guessFileName(url, disposition, tipoUtil(mime))

    /** Nome sem pastas nem caracteres inválidos, curto o bastante para o sistema de arquivos. Mantém a extensão. */
    fun nomeSeguro(nome: String?): String {
        val limpo = nome.orEmpty().substringAfterLast('/').substringAfterLast('\\')
            .filter { it >= ' ' && it !in ":*?\"<>|" }.trim().trimStart('.')
        if (limpo.isEmpty()) return "arquivo"
        if (limpo.length <= NOME_MAX) return limpo
        val ext = limpo.substringAfterLast('.', "").take(10)
        return if (ext.isEmpty()) limpo.take(NOME_MAX) else limpo.take(NOME_MAX - ext.length - 1) + "." + ext
    }

    private fun pasta(ctx: Context) = File(ctx.cacheDir, "upload-gecko")

    /**
     * O Gecko só lê caminho de arquivo, e o seletor devolve `content://`: copia para o cache e devolve `file://`.
     * Cada arquivo fica numa pasta própria para a página ver o nome original. Chamar fora da tela principal.
     */
    fun copiarParaUpload(ctx: Context, uris: List<Uri>): List<Uri> {
        limparUploads(ctx, VALIDADE_MS)
        val lote = File(pasta(ctx), java.util.UUID.randomUUID().toString())
        try {
            return uris.mapIndexed { i, uri ->
                // Só content://: um file:// vindo de outro app poderia apontar para dados internos do HubWeb.
                if (uri.scheme != ContentResolver.SCHEME_CONTENT) throw IOException("origem do arquivo não aceita")
                val dir = File(lote, i.toString())
                if (!dir.mkdirs()) throw IOException("sem espaço ou sem acesso ao cache")
                val destino = File(dir, nomeDe(ctx, uri))
                (ctx.contentResolver.openInputStream(uri) ?: throw IOException("não foi possível abrir o arquivo"))
                    .use { entrada -> destino.outputStream().use { entrada.copyTo(it) } }
                Uri.fromFile(destino)
            }
        } catch (e: Exception) {
            lote.deleteRecursively()
            throw e
        }
    }

    private fun nomeDe(ctx: Context, uri: Uri): String {
        val dado = runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()
        val nome = nomeSeguro(dado ?: uri.lastPathSegment)
        if ('.' in nome) return nome
        // A página descobre o tipo pela extensão.
        val ext = runCatching { MimeTypeMap.getSingleton().getExtensionFromMimeType(ctx.contentResolver.getType(uri)) }.getOrNull()
        return if (ext.isNullOrEmpty()) nome else "$nome.$ext"
    }

    /** Apaga cópias com mais de [idadeMs]; as recentes podem ainda estar num formulário não enviado. */
    fun limparUploads(ctx: Context, idadeMs: Long) {
        val limite = System.currentTimeMillis() - idadeMs
        pasta(ctx).listFiles()?.forEach { if (it.lastModified() <= limite) it.deleteRecursively() }
    }
}
