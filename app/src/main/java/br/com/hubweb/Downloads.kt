package br.com.hubweb

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File
import java.io.InputStream
import org.json.JSONArray
import org.json.JSONObject

/** Bloco `downloads`: onde os arquivos baixados pelos sistemas ficam, por quanto tempo e o que acontece ao terminar. */
data class DownloadsConfig(
    /** `destino: "app"`: a pasta do próprio app, que some com ele; false = a pasta Downloads do aparelho. */
    val interno: Boolean = false,
    /** Pasta dentro do destino; null = direto nele. */
    val pasta: String? = null,
    /** Apaga os arquivos com mais horas do que isto; 0 = não apaga. */
    val retencaoHoras: Int = 0,
    val apagarAoSair: Saida = Saida.NUNCA,
    val abrirAoTerminar: Boolean = false,
    /** Manda o evento `download` ao terminar ou falhar. */
    val evento: Boolean = false,
) {
    enum class Saida { NUNCA, SISTEMA, COLABORADOR }

    companion object {
        fun parse(o: JSONObject?): DownloadsConfig {
            if (o == null) return DownloadsConfig()
            fun texto(k: String) = if (o.isNull(k)) "" else o.optString(k).trim()
            fun sim(k: String) = !o.isNull(k) && o.optBoolean(k, false)
            return DownloadsConfig(
                interno = texto("destino").equals("app", true),
                pasta = texto("pasta").takeIf { it.isNotEmpty() }?.let { ArquivosWeb.nomeSeguro(it).take(40).trim() }?.takeIf { it != "arquivo" },
                retencaoHoras = o.optInt("retencaoHoras", 0).coerceIn(0, 24 * 365),
                apagarAoSair = when (texto("apagarAoSair").lowercase()) {
                    "sistema" -> Saida.SISTEMA
                    "colaborador" -> Saida.COLABORADOR
                    else -> Saida.NUNCA
                },
                abrirAoTerminar = sim("abrirAoTerminar"),
                evento = sim("evento"),
            )
        }
    }
}

/** Um arquivo baixado pelo app. Só um dos três endereços é usado: [id] do Android, [uri] do MediaStore ou [arquivo]. */
data class Baixado(
    val sistema: String, val nome: String, val mime: String, val em: Long,
    val id: Long = 0, val uri: String? = null, val arquivo: String? = null,
) {
    fun json(): JSONObject = JSONObject().put("sistema", sistema).put("nome", nome).put("mime", mime).put("em", em)
        .put("id", id).put("uri", uri ?: JSONObject.NULL).put("arquivo", arquivo ?: JSONObject.NULL)

    companion object {
        fun ler(texto: String): List<Baixado> = runCatching {
            JSONArray(texto).objetos().map { o ->
                fun str(k: String) = if (o.isNull(k)) null else o.optString(k)
                Baixado(o.optString("sistema"), o.optString("nome"), o.optString("mime"), o.optLong("em"), o.optLong("id"), str("uri"), str("arquivo"))
            }
        }.getOrDefault(emptyList())
    }
}

/**
 * Os arquivos que os sistemas baixam, nos dois motores: destino, anotação do que foi baixado, limpeza, abertura e evento.
 * Só apaga o que o próprio app anotou ter baixado; nunca outros arquivos da pasta Downloads.
 */
object Downloads {
    private const val MAXIMO = 500
    var config: () -> DownloadsConfig = { DownloadsConfig() }
    /** Evento `download`: sistema e dados. */
    var enviar: (String, JSONObject) -> Unit = { _, _ -> }
    /** Mostra o arquivo que terminou de baixar (endereço, tipo e nome). */
    var abrir: (Uri, String, String) -> Unit = { _, _, _ -> }

    private var prefs: Prefs? = null
    private val lista = ArrayList<Baixado>()
    private val esperando = HashMap<Long, Baixado>()
    private var ouvindo = false

    fun iniciar(p: Prefs) = synchronized(lista) {
        prefs = p
        lista.clear()
        lista += Baixado.ler(p.baixados)
        Unit
    }

    fun todos(): List<Baixado> = synchronized(lista) { lista.toList() }

    private fun anotar(b: Baixado) = synchronized(lista) {
        lista += b
        while (lista.size > MAXIMO) lista.removeAt(0)
        salvar()
    }

    private fun salvar() { prefs?.baixados = if (lista.isEmpty()) "" else JSONArray(lista.map { it.json() }).toString() }

    /** Onde o arquivo fica, em palavras para o usuário. */
    fun lugar(c: DownloadsConfig): String = (if (c.interno) "na pasta do app" else "em Downloads") + (c.pasta?.let { "/$it" } ?: "")

    /** Antes do Android 10, gravar em Downloads pede permissão; na pasta do app, nunca. */
    fun precisaPermissao(): Boolean = Build.VERSION.SDK_INT < 29 && !config().interno

    // ------------------------------------------------------------------------------------------ WebView (DownloadManager)

    /** Põe o destino da lista no pedido e o entrega ao Android. */
    fun pedir(ctx: Context, sistema: String, req: DownloadManager.Request, nome: String, mime: String?) {
        val c = config()
        val caminho = listOfNotNull(c.pasta, nome).joinToString("/")
        if (c.interno) req.setDestinationInExternalFilesDir(ctx, Environment.DIRECTORY_DOWNLOADS, caminho)
        else req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, caminho)
        ouvir(ctx.applicationContext)
        val id = ctx.getSystemService(DownloadManager::class.java).enqueue(req)
        val b = Baixado(sistema, nome, ArquivosWeb.tipoUtil(mime).orEmpty(), System.currentTimeMillis(), id = id)
        esperando[id] = b
        anotar(b)
    }

    private fun ouvir(ctx: Context) {
        if (ouvindo) return
        ouvindo = true
        // Quem avisa é outro processo (o do gerenciador de downloads): só valem os ids que este app pediu.
        ContextCompat.registerReceiver(ctx, object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val b = esperando.remove(i.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, 0)) ?: return
                val dm = c.getSystemService(DownloadManager::class.java)
                var bytes = 0L
                var erro: String? = "cancelado"
                runCatching {
                    dm.query(DownloadManager.Query().setFilterById(b.id))?.use { q ->
                        if (!q.moveToFirst()) return@use
                        fun num(col: String) = q.getLong(q.getColumnIndexOrThrow(col))
                        bytes = num(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                        erro = if (num(DownloadManager.COLUMN_STATUS) == DownloadManager.STATUS_SUCCESSFUL.toLong()) null
                        else "código ${num(DownloadManager.COLUMN_REASON)}"
                    }
                }
                terminou(c, b, bytes, erro, "webview")
            }
        }, IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE), ContextCompat.RECEIVER_EXPORTED)
    }

    // ------------------------------------------------------------------------------------------------ Gecko (corpo pronto)

    private val gravando = java.util.concurrent.atomic.AtomicInteger()

    /** Há arquivo chegando pelo Gecko: reiniciar o app ou fechar as páginas o cortaria. (Os do WebView são do Android.) */
    val emAndamento: Boolean get() = gravando.get() > 0

    /** Grava o corpo de uma resposta no destino da lista. Se falhar no meio, não deixa o pedaço para trás. */
    fun gravar(ctx: Context, sistema: String, nome: String, mime: String, entrada: InputStream) {
        gravando.incrementAndGet()
        try { gravarAgora(ctx, sistema, nome, mime, entrada) } finally { gravando.decrementAndGet() }
    }

    private fun gravarAgora(ctx: Context, sistema: String, nome: String, mime: String, entrada: InputStream) {
        val c = config()
        val agora = System.currentTimeMillis()
        val b = try {
            if (c.interno || Build.VERSION.SDK_INT < 29) {
                val raiz = (if (c.interno) ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) else Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS))
                    ?: throw IllegalStateException("armazenamento indisponível")
                val f = livre(c.pasta?.let { File(raiz, it) } ?: raiz, nome)
                try { f.outputStream().use { entrada.copyTo(it) } } catch (e: Exception) { f.delete(); throw e }
                if (!c.interno) android.media.MediaScannerConnection.scanFile(ctx, arrayOf(f.absolutePath), null, null)
                Baixado(sistema, f.name, mime, agora, arquivo = f.absolutePath) to f.length()
            } else {
                val cv = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, nome)
                    put(MediaStore.Downloads.MIME_TYPE, mime)
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + (c.pasta?.let { "/$it" } ?: ""))
                }
                val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv) ?: throw IllegalStateException("não foi possível criar o arquivo")
                val bytes = try { ctx.contentResolver.openOutputStream(uri)!!.use { entrada.copyTo(it) } } catch (e: Exception) { ctx.contentResolver.delete(uri, null, null); throw e }
                Baixado(sistema, nome, mime, agora, uri = uri.toString()) to bytes
            }
        } catch (e: Exception) {
            terminou(ctx, Baixado(sistema, nome, mime, agora), 0, e.message ?: e.javaClass.simpleName, "gecko")
            throw e
        }
        anotar(b.first)
        terminou(ctx, b.first, b.second, null, "gecko")
    }

    /** O primeiro nome que ainda não existe: "nota.pdf", "nota (1).pdf"... */
    internal fun livre(pasta: File, nome: String): File {
        pasta.mkdirs()
        val base = nome.substringBeforeLast('.', nome)
        val ext = if ('.' in nome) "." + nome.substringAfterLast('.') else ""
        var f = File(pasta, nome)
        var n = 1
        while (f.exists()) f = File(pasta, "$base (${n++})$ext")
        return f
    }

    // -------------------------------------------------------------------------------------------------- ao terminar

    private fun terminou(ctx: Context, b: Baixado, bytes: Long, erro: String?, motor: String) {
        val c = config()
        AppLog.historico("${b.sistema}: download de ${b.nome} → " + (erro ?: "pronto (${bytes / 1024} KB)"))
        if (c.evento) enviar(
            b.sistema,
            JSONObject().put("arquivo", b.nome).put("tipoConteudo", b.mime.ifEmpty { null } ?: JSONObject.NULL).put("bytes", bytes)
                .put("ok", erro == null).put("motivo", erro ?: JSONObject.NULL).put("motor", motor),
        )
        if (erro == null && c.abrirAoTerminar && podeAbrir(b.nome, b.mime)) runCatching { endereco(ctx, b)?.let { abrir(it, b.mime, b.nome) } }
    }

    /** Programas nunca abrem sozinhos: seria instalar um app a pedido de uma página. */
    internal fun podeAbrir(nome: String, mime: String): Boolean =
        nome.substringAfterLast('.', "").lowercase() !in setOf("apk", "apks", "apkm", "xapk", "aab") && !mime.contains("android.package-archive", true)

    private fun endereco(ctx: Context, b: Baixado): Uri? = when {
        b.id != 0L -> ctx.getSystemService(DownloadManager::class.java).getUriForDownloadedFile(b.id)
        b.uri != null -> Uri.parse(b.uri)
        b.arquivo != null -> FileProvider.getUriForFile(ctx, "${ctx.packageName}.arquivos", File(b.arquivo))
        else -> null
    }

    // ------------------------------------------------------------------------------------------------------ limpeza

    /** Os que passaram da retenção. */
    internal fun vencidos(l: List<Baixado>, horas: Int, agora: Long): List<Baixado> =
        if (horas <= 0) emptyList() else l.filter { agora - it.em >= horas * 3_600_000L }

    /** A cada tick: arquivos baixados e cópias de envio do Gecko com mais tempo que o da lista. */
    fun limparVencidos(ctx: Context, agora: Long = System.currentTimeMillis()) {
        val horas = config().retencaoHoras
        if (horas <= 0) return
        emSegundoPlano { apagar(ctx, vencidos(todos(), horas, agora), "passou de $horas h"); ArquivosWeb.limparUploads(ctx, horas * 3_600_000L) }
    }

    fun saiuDoSistema(ctx: Context, sistema: String) {
        if (config().apagarAoSair != DownloadsConfig.Saida.SISTEMA) return
        emSegundoPlano { apagar(ctx, todos().filter { it.sistema == sistema }, "saída do sistema"); ArquivosWeb.limparUploads(ctx, 0) }
    }

    fun saiuColaborador(ctx: Context) {
        if (config().apagarAoSair == DownloadsConfig.Saida.NUNCA) return
        emSegundoPlano { apagar(ctx, todos(), "saída do colaborador"); ArquivosWeb.limparUploads(ctx, 0) }
    }

    /** Remoção do app pela lista: o que está na pasta do app vai junto; o que foi para Downloads, só se a lista já o apagava. */
    fun aoRemover(ctx: Context) {
        if (config().apagarAoSair != DownloadsConfig.Saida.NUNCA || config().retencaoHoras > 0) apagar(ctx, todos(), "remoção do app")
        runCatching { ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)?.deleteRecursively() }
        synchronized(lista) { lista.clear(); salvar() }
    }

    private fun emSegundoPlano(acao: () -> Unit) = Thread({ runCatching(acao) }, "hubweb-downloads").start()

    internal fun apagar(ctx: Context, quais: List<Baixado>, motivo: String) {
        if (quais.isEmpty()) return
        quais.forEach { b ->
            runCatching {
                when {
                    b.id != 0L -> ctx.getSystemService(DownloadManager::class.java).remove(b.id)
                    b.uri != null -> ctx.contentResolver.delete(Uri.parse(b.uri), null, null)
                    b.arquivo != null -> File(b.arquivo).delete()
                }
            }
        }
        synchronized(lista) { lista.removeAll(quais.toSet()); salvar() }
        AppLog.historico("downloads → ${quais.size} arquivo(s) apagado(s): $motivo")
    }
}
