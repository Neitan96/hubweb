package br.com.hubweb

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import android.net.Uri
import android.app.AlertDialog
import android.widget.EditText
import android.widget.Toast
import org.mozilla.geckoview.WebResponse
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView

/**
 * PROTÓTIPO do motor GeckoView (Firefox embutido), para aparelhos cujo WebView do sistema é antigo demais.
 * Por enquanto: abre a urlInicial, navega, volta, atualiza e mantém uma sessão por sistema (o login fica; os cookies
 * também sobrevivem ao fechar o app). Ainda NÃO tem: detecção de usuário, leitor de código, upload, download, câmera,
 * botões flutuantes nem barra configurável.
 */
object MotorGecko {
    // O Gecko embutido é só arm64-v8a: em outros aparelhos (32 bits, emulador x86) o item abre no WebView.
    // No app padrão, só depois de baixado (GeckoPacote).
    val disponivel: Boolean get() = GeckoPacote.disponivel

    /** O motor já foi carregado neste processo? */
    val iniciado: Boolean get() = runtime != null

    private const val TODOS_OS_SITES = "<all_urls>"

    // Página de erro própria (sem rede, certificado...), no lugar da do Firefox: mensagem em português e botão de tentar de novo.
    private const val ERRO_PREFIXO = "data:text/html;charset=utf-8,%3C%21--hubweb-erro--%3E"

    private fun paginaErro(sistema: String, uri: String?, codigo: Int): String {
        fun esc(t: String) = t.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
        val destino = uri?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
        val html = "<!--hubweb-erro--><html><head><meta name='viewport' content='width=device-width,initial-scale=1'></head>" +
            "<body style='font-family:sans-serif;text-align:center;padding:12vh 24px;color:#333'>" +
            "<h2>Não foi possível abrir ${esc(sistema)}</h2>" +
            "<p>Verifique a conexão com a rede e tente de novo.</p>" +
            (if (destino != null) "<p><a href=\"${esc(destino)}\" style='display:inline-block;padding:12px 24px;" +
                "background:#1565c0;color:#fff;border-radius:8px;text-decoration:none'>Tentar de novo</a></p>" else "") +
            "<p style='color:#888;font-size:12px'>código $codigo</p></body></html>"
        return "data:text/html;charset=utf-8," + java.net.URLEncoder.encode(html, "UTF-8").replace("+", "%20")
    }

    private class Sessao(val session: GeckoSession, val perfil: String?, val injeta: Boolean) {
        /** Identifica esta abertura para a extensão: cada valor é gravado uma vez só. */
        val marca: String = java.util.UUID.randomUUID().toString()
        /** Os valores gravados nesta abertura; se mudarem, o sistema é aberto de novo. */
        var valores = ""
        /** Os cookies vão uma vez só: depois disso a página é dona deles. */
        var cookiesEntregues = false
        /** Caiu vezes demais: mostra o aviso com o botão, em vez de reabrir sozinho. */
        var caiu by mutableStateOf(false)
        /** A extensão falou nesta sessão, e a medição da página atual chegou por ela. */
        var extensaoFalou = false
        var mediu = false
        var comecouEm = 0L
        var viuEm = 0L
        var podeVoltar by mutableStateOf(false)
        var enderecoAtual: String? = null
        /** null = a primeira página já apareceu. */
        var etapa by mutableStateOf<GeckoAbertura.Etapa?>(GeckoAbertura.Etapa.MOTOR)
        /** O endereço que o app pediu para abrir (não um quadro nem um redirecionamento). */
        var pedida = ""
        val abertura = GeckoAbertura(android.os.SystemClock::elapsedRealtime)
        // Canais com o relay.js de cada quadro da página (digitar o que o teclado não mapeia); o do campo focado é que age.
        val portas = java.util.concurrent.CopyOnWriteArrayList<WebExtension.Port>()
    }

    /** A MainActivity (arquivos, permissões do Android e avisos); definida por ela. */
    var activity: MainActivity? = null

    /** Quem recebe os usuários detectados (definido pela MainActivity). */
    var tracker: Variaveis? = null

    private var runtime: GeckoRuntime? = null
    private var extensao: WebExtension? = null
    private var extensaoPronta = false
    private val aguardando = ArrayList<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())
    private val sessoes = HashMap<String, Sessao>()
    private var atual: Sessao? = null
    /** Quando uma página abriu a última caixa de diálogo, que a deixa parada; 0 = nenhuma. */
    private var dialogoEm = 0L
    /** Muda quando o sistema da tela caiu e precisa de uma sessão nova. */
    private var geracao by mutableStateOf(0)
    private val reabrir = FreioReabertura()
    private var avisouExtensao = false

    /** Apaga cookies, cache e dados do Gecko só dos hosts deste sistema, e recarrega a sessão dele na próxima abertura. */
    fun limparSistema(item: AppItem) {
        listOf(item.id, "popup:" + item.id).forEach { sessoes.remove(it)?.session?.close() }
        if (runtime == null) { item.hosts().forEach(::limparDepois); return }
        item.hosts().forEach { limparHost(it) }
    }

    // ---- limpeza: roda em segundo plano no Gecko; a página nova espera, senão disputa com ela e pode perder a conexão.
    private var limpezas = 0
    private val aposLimpeza = ArrayList<() -> Unit>()

    private fun acompanhar(r: GeckoResult<Void>) {
        limpezas++
        var acabou = false
        fun fim() {
            if (acabou) return
            acabou = true
            if (--limpezas > 0) return
            val l = ArrayList(aposLimpeza); aposLimpeza.clear(); l.forEach { it() }
        }
        r.accept({ fim() }, { fim() })
        main.postDelayed({ fim() }, 15_000)
    }

    private fun semLimpeza(acao: () -> Unit) { if (limpezas == 0) acao() else aposLimpeza += acao }

    // Pedida com o motor parado: os dados estão no disco, e a limpeza é feita assim que ele iniciar ("*" = tudo).
    private fun arquivoLimpar(ctx: Context) = java.io.File(ctx.filesDir, "gecko-limpar")
    private fun limparDepois(host: String) {
        val ctx = activity ?: return
        if (disponivel && host.isNotEmpty()) runCatching { arquivoLimpar(ctx).appendText(host + "\n") }
    }
    private fun limparPendentes(ctx: Context) {
        val f = arquivoLimpar(ctx)
        val hosts = runCatching { f.readLines() }.getOrNull()?.filter { it.isNotBlank() }?.distinct().orEmpty()
        if (hosts.isEmpty()) return
        if ("*" in hosts) limparDados() else hosts.forEach { limparHost(it) }
        f.delete()
    }

    /** Apaga os dados de [host] no Gecko, em todas as sessões; false = o motor ainda não foi iniciado. */
    fun limparHost(host: String): Boolean {
        val rt = runtime ?: return false
        if (host.isNotEmpty()) acompanhar(rt.storageController.clearDataFromHost(host, org.mozilla.geckoview.StorageController.ClearFlags.ALL))
        return true
    }

    /** O colaborador saiu: as sessões que receberam valores dele são fechadas. */
    fun descartarInjetados() {
        sessoes.filterValues { it.injeta }.keys.toList().forEach { sessoes.remove(it)?.session?.close() }
    }

    /** Apaga cookies, cache e dados de todos os sites do Gecko e fecha as páginas que ficaram abertas. */
    fun limparDados() {
        sessoes.values.forEach { it.session.close() }
        sessoes.clear()
        val rt = runtime ?: return limparDepois("*")
        acompanhar(rt.storageController.clearData(org.mozilla.geckoview.StorageController.ClearFlags.ALL))
    }

    /** Quantas páginas estão abertas na memória. */
    val paginas: Int get() = sessoes.size

    /** Fecha as páginas guardadas; logins e dados ficam no disco. */
    fun fecharPaginas() {
        sessoes.values.forEach { it.session.close() }
        sessoes.clear()
        atual = null
    }

    /** Só os arquivos em cache: cookies e dados dos sistemas ficam. */
    fun limparCache() {
        runtime?.let { acompanhar(it.storageController.clearData(org.mozilla.geckoview.StorageController.ClearFlags.ALL_CACHES)) }
    }

    private fun runtime(ctx: Context): GeckoRuntime = runtime ?: run {
        GeckoPacote.vaiAbrir(ctx)
        GeckoRuntime.create(
            ctx.applicationContext,
            GeckoRuntimeSettings.Builder().remoteDebuggingEnabled(BuildConfig.DEBUG).build(),
        )
    }.also { runtime = it; limparPendentes(ctx); Thread { ArquivosWeb.limparUploads(ctx, 0) }.start(); Injetor.pendentesGecko() }

    /** Deixa o motor e a extensão prontos antes de alguém abrir um sistema. */
    fun aquecer(ctx: Context) {
        if (!disponivel || iniciado) return
        comExtensao(ctx) { runtime?.warmUp() }
    }

    private fun aviso(msg: String) {
        activity?.let { a -> a.runOnUiThread { Toast.makeText(a, msg, Toast.LENGTH_LONG).show() } }
    }

    // ---- download: o Gecko entrega o corpo da resposta; o app grava (veja [Downloads]; os cookies do Gecko não existem no Android).
    private fun baixar(item: AppItem, r: WebResponse) {
        val a = activity ?: return
        if (!item.permitirDownload || !runCatching { item.allows(Uri.parse(r.uri)) }.getOrDefault(false)) {
            AppLog.registrar(
                "download_bloqueado", item.nome, "permitirDownload desligado ou URL fora de urlPermitida", r.uri,
                JSONObject().put("tipoConteudo", r.headers["content-type"] ?: JSONObject.NULL)
                    .put("permitirDownload", item.permitirDownload)
                    .put("urlPermitida", runCatching { item.allows(Uri.parse(r.uri)) }.getOrDefault(false)),
            )
            aviso("Download bloqueado"); return
        }
        if (Downloads.precisaPermissao() && !a.hasStoragePermission()) {
            a.runOnUiThread { a.requestStoragePermission() }
            aviso("Autorize o armazenamento e tente de novo"); return
        }
        val cab = r.headers.entries.associate { it.key.lowercase() to it.value }
        val mime = cab["content-type"]?.substringBefore(';')?.trim()?.ifEmpty { null } ?: "application/octet-stream"
        val nome = ArquivosWeb.nomeDownload(r.uri, cab["content-disposition"], mime)
        aviso("Baixando $nome…")
        Thread {
            try {
                r.body?.use { entrada -> Downloads.gravar(a, item.nome, nome, mime, entrada) } ?: throw IllegalStateException("sem conteúdo")
                aviso("Salvo ${Downloads.lugar(Downloads.config())}: $nome")
            } catch (e: Exception) {
                aviso("Falha no download: ${e.message}")
            }
        }.start()
    }

    // ---- upload e caixas de diálogo (alert/confirm/prompt) da página
    private fun prompts(item: AppItem) = object : GeckoSession.PromptDelegate {
        override fun onFilePrompt(session: GeckoSession, p: GeckoSession.PromptDelegate.FilePrompt):
            GeckoResult<GeckoSession.PromptDelegate.PromptResponse>? {
            val a = activity
            if (a == null || !item.permitirUpload) {
                if (a != null) { aviso("Upload bloqueado"); AppLog.registrar("upload_bloqueado", item.nome, "permitirUpload desligado", null, JSONObject().put("motor", "gecko")) }
                return GeckoResult.fromValue(p.dismiss())
            }
            val r = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
            a.runOnUiThread {
                val multiplo = p.type == GeckoSession.PromptDelegate.FilePrompt.Type.MULTIPLE
                a.pickFileGecko(p.mimeTypes ?: emptyArray(), multiplo) { uris ->
                    if (uris == null || uris.isEmpty()) r.complete(p.dismiss())
                    else Thread {
                        val copias = runCatching { ArquivosWeb.copiarParaUpload(a, uris.toList()) }
                        a.runOnUiThread {
                            copias.onSuccess { r.complete(p.confirm(a, it.toTypedArray())) }.onFailure {
                                aviso("Não foi possível enviar o arquivo: ${it.message}")
                                r.complete(p.dismiss())
                            }
                        }
                    }.start()
                }
            }
            return r
        }

        override fun onAlertPrompt(session: GeckoSession, p: GeckoSession.PromptDelegate.AlertPrompt):
            GeckoResult<GeckoSession.PromptDelegate.PromptResponse>? =
            dialogo(p.title, p.message, false, { p.dismiss() }, { p.dismiss() })

        override fun onButtonPrompt(session: GeckoSession, p: GeckoSession.PromptDelegate.ButtonPrompt):
            GeckoResult<GeckoSession.PromptDelegate.PromptResponse>? =
            dialogo(p.title, p.message, true,
                { p.confirm(GeckoSession.PromptDelegate.ButtonPrompt.Type.POSITIVE) },
                { p.confirm(GeckoSession.PromptDelegate.ButtonPrompt.Type.NEGATIVE) })

        override fun onTextPrompt(session: GeckoSession, p: GeckoSession.PromptDelegate.TextPrompt):
            GeckoResult<GeckoSession.PromptDelegate.PromptResponse>? {
            val a = activity ?: return GeckoResult.fromValue(p.dismiss())
            val r = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
            dialogoEm = android.os.SystemClock.elapsedRealtime()
            a.runOnUiThread {
                val campo = EditText(a).apply { setText(p.defaultValue.orEmpty()); setSingleLine() }
                val b = AlertDialog.Builder(a).setMessage(p.message).setView(campo)
                    .setPositiveButton(android.R.string.ok) { _, _ -> r.complete(p.confirm(campo.text.toString())) }
                    .setNegativeButton(android.R.string.cancel) { _, _ -> r.complete(p.dismiss()) }
                    .setOnCancelListener { r.complete(p.dismiss()) }
                if (!p.title.isNullOrEmpty()) b.setTitle(p.title)
                b.show()
            }
            return r
        }
    }

    private fun dialogo(
        titulo: String?, msg: String?, comCancelar: Boolean,
        ok: () -> GeckoSession.PromptDelegate.PromptResponse,
        cancelar: () -> GeckoSession.PromptDelegate.PromptResponse,
    ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
        val a = activity ?: return GeckoResult.fromValue(cancelar())
        dialogoEm = android.os.SystemClock.elapsedRealtime()
        val r = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
        a.runOnUiThread {
            val b = AlertDialog.Builder(a).setMessage(msg).setPositiveButton(android.R.string.ok) { _, _ -> r.complete(ok()) }
            if (!titulo.isNullOrEmpty()) b.setTitle(titulo)
            if (comCancelar) b.setNegativeButton(android.R.string.cancel) { _, _ -> r.complete(cancelar()) }
            b.setOnCancelListener { r.complete(cancelar()) }
            b.show()
        }
        return r
    }

    // ---- câmera (getUserMedia) e permissões do Android pedidas pelo Gecko
    private fun permissoes(item: AppItem) = object : GeckoSession.PermissionDelegate {
        override fun onMediaPermissionRequest(
            session: GeckoSession, uri: String,
            video: Array<GeckoSession.PermissionDelegate.MediaSource>?,
            audio: Array<GeckoSession.PermissionDelegate.MediaSource>?,
            callback: GeckoSession.PermissionDelegate.MediaCallback,
        ) {
            val a = activity
            val cam = video?.firstOrNull { it.source == GeckoSession.PermissionDelegate.MediaSource.SOURCE_CAMERA }
                ?: video?.firstOrNull()
            val liberado = a != null && cam != null && item.permitirCamera &&
                runCatching { item.allows(Uri.parse(uri)) }.getOrDefault(false)
            if (!liberado) { callback.reject(); return }
            a!!.runOnUiThread { a.withCameraPermission { ok -> if (ok) callback.grant(cam, null) else callback.reject() } }
        }

        override fun onAndroidPermissionsRequest(
            session: GeckoSession, perms: Array<String>?, callback: GeckoSession.PermissionDelegate.Callback,
        ) {
            val a = activity
            // Só a câmera é liberada (e só se o sistema tem permitirCamera); o resto é negado.
            if (a == null || perms == null || perms.any { it != android.Manifest.permission.CAMERA } || !item.permitirCamera) {
                callback.reject(); return
            }
            a.runOnUiThread { a.withCameraPermission { ok -> if (ok) callback.grant() else callback.reject() } }
        }

        override fun onContentPermissionRequest(
            session: GeckoSession, perm: GeckoSession.PermissionDelegate.ContentPermission,
        ): GeckoResult<Int>? = GeckoResult.fromValue(GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY)
    }

    /** Instala (uma vez) a extensão interna que detecta o usuário; quem chamar espera ela ficar pronta (ou falhar). */
    private fun comExtensao(ctx: Context, acao: () -> Unit) {
        if (extensaoPronta) { acao(); return }
        val primeira = aguardando.isEmpty()
        aguardando += acao
        if (!primeira) return
        fun liberar() {
            extensaoPronta = true
            GeckoPacote.motorSubiu(ctx)
            val l = ArrayList(aguardando); aguardando.clear(); l.forEach { it() }
        }
        runtime(ctx).webExtensionController
            .ensureBuiltIn("resource://android/assets/hubweb-ext/", "hubweb@hubweb.com.br")
            .accept({ ext -> extensao = ext; if (ext == null) liberar() else liberarSites(ctx, ext) { liberar() } }, { e ->
                AppLog.historico("gecko → a extensão do HubWeb não entrou: ${e?.message}")
                liberar()
            })
    }

    /** O Gecko só dá o acesso aos sites na primeira instalação da extensão; sem ele, ela não roda em nenhuma página. */
    private fun liberarSites(ctx: Context, ext: WebExtension, pronto: () -> Unit) {
        if (TODOS_OS_SITES in ext.metaData.grantedOptionalOrigins) { pronto(); return }
        runtime(ctx).webExtensionController.addOptionalPermissions(ext.id, emptyArray(), arrayOf(TODOS_OS_SITES), emptyArray()).accept(
            { AppLog.historico("gecko → a extensão do HubWeb estava sem acesso aos sites; liberado"); pronto() },
            { e -> AppLog.historico("gecko → a extensão do HubWeb segue sem acesso aos sites: ${e?.message}"); pronto() },
        )
    }

    /** O processo da página acabou: a sessão não serve mais. Se estava na tela, abre outra. */
    private fun caiu(ctx: Context, item: AppItem, s: Sessao) {
        sessoes.values.removeAll { it === s }
        s.abertura.desistir()
        s.etapa = null
        val naTela = atual === s || sessaoAtiva === s
        if (naTela) { if (reabrir.pode(item.id, android.os.SystemClock.elapsedRealtime())) geracao++ else s.caiu = true }
        GeckoQueda.descobrir(ctx.applicationContext) { m, detalhe ->
            // Sem motivo registrado e fora da tela, o mais comum é o app ter sido fechado: fica no histórico, sem virar falha.
            if (m.falha && (naTela || detalhe != null)) AppLog.registrar("motor_crash", item.nome, m.texto, null, JSONObject().put("motor", "gecko").put("tipo", m.tipo).put("naTela", naTela).put("android", detalhe ?: JSONObject.NULL))
            else AppLog.historico("${item.nome} no Gecko → ${m.texto}" + (detalhe?.let { " · $it" } ?: ""))
        }
    }

    // ---- lentidão: quem mede é a extensão (tempo.js); se a medida dela não vier, vale o tempo total visto pelo app.
    private fun medidaDoApp(item: AppItem, tipo: String, url: String, ms: Long, completa: Long = 0) =
        Lentidao.medida(item, "gecko", JSONObject().put("t", tipo).put("url", url).put("terminou", true).put("totalMs", ms).put("completaMs", completa).toString(), 0)

    private fun paginaComecou(item: AppItem, s: Sessao, url: String) {
        s.mediu = false
        s.viuEm = 0L
        s.comecouEm = if (sessaoAtiva === s) android.os.SystemClock.elapsedRealtime() else 0L
        if (url.startsWith("http")) medidaDoApp(item, "inicio", url, 0)
    }

    private fun paginaTerminou(item: AppItem, s: Sessao) {
        val de = s.comecouEm
        val url = s.enderecoAtual ?: return
        if (de == 0L || sessaoAtiva !== s || !url.startsWith("http") || Lentidao.regra() == null) return
        val completa = android.os.SystemClock.elapsedRealtime() - de
        val ms = if (s.viuEm > de) s.viuEm - de else completa
        main.postDelayed({
            if (s.mediu || s.comecouEm != de) return@postDelayed
            medidaDoApp(item, "pagina", url, ms, completa)
            if (!avisouExtensao) {
                avisouExtensao = true
                AppLog.historico("gecko → a extensão do HubWeb " + (if (s.extensaoFalou) "não mandou a medição" else "não respondeu") + " em ${item.nome} (versão ${extensao?.metaData?.version ?: "nenhuma"}); vale só o tempo total")
            }
        }, 3_000)
    }

    private fun delegado(item: AppItem, nova: Sessao) = object : WebExtension.MessageDelegate {
        override fun onConnect(port: WebExtension.Port) {
            val href = port.sender.url
            if (!runCatching { item.allows(Uri.parse(href)) }.getOrDefault(false)) { port.disconnect(); return }
            nova.portas += port
            port.setDelegate(object : WebExtension.PortDelegate {
                override fun onDisconnect(port: WebExtension.Port) { nova.portas.remove(port) }
            })
        }

        override fun onMessage(nativeApp: String, message: Any, sender: WebExtension.MessageSender): GeckoResult<Any>? {
            val m = message as? JSONObject ?: return null
            val href = m.optString("href")
            if (!runCatching { item.allows(Uri.parse(href)) }.getOrDefault(false)) {
                // Fora de `urlPermitida` (ex.: iframe de outro site) a página só recebe o bloqueio de copiar, como no WebView.
                return if (m.optString("t") == "cfg" && !item.permitirCopiarColar) GeckoResult.fromValue("{\"semCopiar\":true}") else null
            }
            nova.extensaoFalou = true
            when (m.optString("t")) {
                "cfg" -> {
                    val arr = JSONArray()
                    item.capturas.filter { it.tipo != "cracha" }.forEach { arr.put(JSONObject(it.json)) }
                    val r = JSONObject().put("cfgs", arr)
                    Lentidao.regra()?.let { r.put("tempo", it.paraScript()) }
                    if (item.imprimir != null) r.put("imp", true)
                    if (!item.permitirCopiarColar) { r.put("semCopiar", true); item.copiaParcial?.let { r.put("copia", it.paraScript()) } }
                    if (m.has("inicioMs")) main.post { Lentidao.inicio(item, m.optDouble("inicioMs", -1.0)) }
                    if (item.acessibilidade != null) r.put("acess", Acessibilidade.paraScript(item))
                    Injetor.paraGecko(item, href, m.optBoolean("topo"), nova.marca, !nova.cookiesEntregues)?.let {
                        if (it.has("cookies")) nova.cookiesEntregues = true
                        r.put("inj", it)
                    }
                    // Em texto: o Gecko não sabe entregar um JSONObject como resposta, e a perde sem avisar.
                    return GeckoResult.fromValue(r.toString())
                }
                "imprimir" -> {
                    if (item.imprimir == null) return null
                    val r = GeckoResult<Any>()
                    main.post { ImpressaoPonte.atender(activity ?: return@post r.complete("{\"ok\":false,\"resultado\":\"o app fechou\"}"), item, m.optString("pedido")) { r.complete(it) } }
                    return r
                }
                "valor" -> Injetor.doGecko(item, m)
                "tempo" -> m.optString("medida").takeIf { it.length in 1..8_000 }?.let { t ->
                    main.post {
                        if (sender.isTopLevel && runCatching { JSONObject(t).optString("t") }.getOrNull() == "pagina") nova.mediu = true
                        Lentidao.medida(item, "gecko", t, dialogoEm)
                    }
                }
                "falhaTempo" -> AppLog.historico("gecko → a extensão do HubWeb falhou em ${item.nome}: ${m.optString("texto").take(160)}")
                "falha" -> AppLog.historico("injeção em ${item.nome} → ${m.optString("texto").take(160)}")
                "report" -> {
                    val idx = m.optInt("idx", -1)
                    val cfg = item.capturas.getOrNull(idx) ?: return null
                    val login = m.optString("user").trim().take(Variaveis.MAXIMO_VALOR)
                    val origem = m.optString("fonte").ifEmpty { cfg.tipo }
                    val novo = m.optBoolean("novo", false)
                    main.post { tracker?.report(item, idx, login, origem, novo) }
                }
            }
            return null
        }
    }

    // O popup (botão flutuante) tem sessão própria: o mesmo sistema pode estar aberto na tela e no popup ao mesmo tempo.
    private fun sessao(ctx: Context, item: AppItem, urlInicial: String, popup: Boolean = false): Sessao =
        sessoes.getOrPut(((if (popup) "popup:" else "") + item.id).also { chave ->
            // A lista mudou o grupo de sessão do sistema: a sessão antiga não serve mais.
            sessoes[chave]?.takeIf { it.perfil != Sessoes.nome(item) || (it.valores.isNotEmpty() && it.valores != Injetor.marca(item)) }?.let { sessoes.remove(chave); it.session.close() }
        }) {
        val settings = GeckoSessionSettings.Builder().apply {
            item.userAgent?.let { userAgentOverride(it) }
            Sessoes.nome(item)?.let { contextId(it) }
        }.build()
        val s = GeckoSession(settings)
        val nova = Sessao(s, Sessoes.nome(item), Injetor.usa(item))
        s.navigationDelegate = object : GeckoSession.NavigationDelegate {
            /**
             * Mesma regra do WebView: a página principal só navega para endereços de `urlPermitida` (e https, salvo
             * `permitirHttp`). O que o próprio app carrega (urlInicial) passa; links que abririam janela nova abrem na
             * mesma tela, se permitidos.
             */
            override fun onLoadRequest(session: GeckoSession, request: GeckoSession.NavigationDelegate.LoadRequest):
                GeckoResult<AllowOrDeny>? {
                if (request.isDirectNavigation || request.uri.startsWith(ERRO_PREFIXO)) return GeckoResult.fromValue(AllowOrDeny.ALLOW)
                val ok = runCatching { item.allows(Uri.parse(request.uri)) }.getOrDefault(false)
                if (!ok) {
                    aviso("Bloqueado: ${request.uri.substringBefore('?').take(120)}")
                    AppLog.registrar(
                        "url_bloqueada", item.nome, "navegação fora de urlPermitida", request.uri,
                        JSONObject().put("motor", "gecko").put("redirecionamento", request.isRedirect)
                            .put("origem", AppLog.limpa(request.triggerUri) ?: JSONObject.NULL),
                    )
                    return GeckoResult.fromValue(AllowOrDeny.DENY)
                }
                if (request.target == GeckoSession.NavigationDelegate.TARGET_WINDOW_NEW) {
                    session.loadUri(request.uri)
                    return GeckoResult.fromValue(AllowOrDeny.DENY)
                }
                return GeckoResult.fromValue(AllowOrDeny.ALLOW)
            }

            override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? = null

            override fun onLocationChange(
                session: GeckoSession, url: String?, perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>, hasUserGesture: Boolean,
            ) {
                nova.enderecoAtual = url
            }

            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
                nova.podeVoltar = canGoBack
            }

            override fun onLoadError(session: GeckoSession, uri: String?, error: org.mozilla.geckoview.WebRequestError):
                GeckoResult<String>? {
                val deRede = error.category == org.mozilla.geckoview.WebRequestError.ERROR_CATEGORY_NETWORK ||
                    error.code == org.mozilla.geckoview.WebRequestError.ERROR_UNKNOWN_HOST
                if (nova.abertura.falhou(deRede)) {
                    nova.etapa = nova.abertura.etapa
                    AppLog.historico("${item.nome} no Gecko → erro ${error.code}; tentando de novo")
                    main.postDelayed({ if (session.isOpen) pedir(nova, nova.pedida) }, 1_500)
                    return GeckoResult.fromValue(paginaErro(item.nome, uri, error.code))
                }
                if (!nova.abertura.terminou) { nova.abertura.desistir(); nova.etapa = null; GeckoPacote.motorSubiu(ctx) } // mostra a página de erro
                AppLog.registrar(
                    "rede", item.nome, "erro ${error.code} (categoria ${error.category})", uri,
                    JSONObject().put("motor", "gecko").put("codigo", error.code).put("categoria", error.category)
                        .put("host", runCatching { Uri.parse(uri).host }.getOrNull() ?: JSONObject.NULL),
                )
                return GeckoResult.fromValue(paginaErro(item.nome, uri, error.code))
            }
        }
        s.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onExternalResponse(session: GeckoSession, response: WebResponse) = baixar(item, response)
            override fun onCrash(session: GeckoSession) = caiu(ctx, item, nova)
            override fun onKill(session: GeckoSession) = caiu(ctx, item, nova)
            override fun onFirstContentfulPaint(session: GeckoSession) { nova.viuEm = android.os.SystemClock.elapsedRealtime(); apareceu(ctx, item, nova) }
        }
        s.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) { nova.abertura.comecou(url); paginaComecou(item, nova, url) }
            override fun onPageStop(session: GeckoSession, success: Boolean) { if (success) { apareceu(ctx, item, nova); paginaTerminou(item, nova) } }
        }
        s.promptDelegate = prompts(item)
        s.permissionDelegate = permissoes(item)
        // Sem isto, o GeckoView põe o menu dele.
        if (!item.permitirCopiarColar) s.selectionActionDelegate = item.copiaParcial?.let { regra -> activity?.let { CopiarEmParte(it, regra) } } ?: SemCopiar
        val rt = runtime(ctx)
        GeckoPacote.vaiAbrir(ctx)
        s.open(rt)
        // Só carrega a página depois que a extensão estiver instalada, para ela valer já na primeira página.
        comExtensao(ctx) {
            extensao?.let { s.webExtensionController.setMessageDelegate(it, delegado(item, nova), "hubweb") }
            nova.abertura.motorPronto()
            nova.etapa = nova.abertura.etapa
            Injetor.preparar(ctx, item) {
                semLimpeza {
                    nova.valores = Injetor.marca(item)
                    if (s.isOpen) pedir(nova, urlInicial)
                }
            }
        }
        nova
    }

    private fun pedir(s: Sessao, url: String) {
        s.pedida = url
        s.abertura.pediuPagina()
        s.etapa = s.abertura.etapa
        s.session.loadUri(url)
    }

    private fun apareceu(ctx: Context, item: AppItem, s: Sessao) {
        val resumo = s.abertura.apareceu() ?: return
        s.etapa = null
        GeckoPacote.abriu(ctx, resumo)
        AppLog.historico("${item.nome} no Gecko → abriu em $resumo")
    }

    // A GeckoView que está na tela agora (a da tela ou a do popup): é nela que o leitor do coletor "digita".
    private var viewAtiva: GeckoView? = null
    private var sessaoAtiva: Sessao? = null
    /** A página por baixo do pop-up: volta a ser a ativa quando ele fecha. */
    private var viewDaTela: GeckoView? = null
    private var sessaoDaTela: Sessao? = null

    /**
     * Digita o texto no campo focado da página, como um teclado (o leitor do coletor entrega o código por Ctrl+V,
     * que o app converte em teclas). Retorna false se não há página do Gecko na tela ou se o texto tem caracteres
     * que o teclado virtual não mapeia.
     */
    fun digitar(texto: String): Boolean {
        val v = viewAtiva ?: return false
        val eventos = android.view.KeyCharacterMap.load(android.view.KeyCharacterMap.VIRTUAL_KEYBOARD)
            .getEvents(texto.toCharArray())
        if (eventos != null) {
            v.requestFocus()
            eventos.forEach { v.dispatchKeyEvent(it) }
            return true
        }
        // Acentos e símbolos que o teclado virtual não mapeia: a extensão grava o texto no campo focado da página.
        val portas = sessaoAtiva?.portas?.takeIf { it.isNotEmpty() } ?: return false
        val msg = JSONObject().put("t", "digitar").put("texto", texto)
        portas.forEach { runCatching { it.postMessage(msg) } }
        return true
    }

    /** Digita o texto e, depois dele, a tecla do `leitorSufixo` do item ("enter", "tab" ou nada). */
    fun digitarComSufixo(texto: String, sufixo: String): Boolean {
        val ok = digitar(texto)
        val tecla = when (sufixo) {
            "enter" -> android.view.KeyEvent.KEYCODE_ENTER
            "tab" -> android.view.KeyEvent.KEYCODE_TAB
            else -> return ok
        }
        val v = viewAtiva ?: return ok
        v.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, tecla))
        v.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, tecla))
        return ok
    }

    private var itemDaTela: AppItem? = null

    /** A escala do texto é uma só para o motor: vale a do sistema que está na frente. */
    private fun escalaTexto(item: AppItem?) {
        val f = (item?.let { Acessibilidade.de(it).escala } ?: 100) / 100f
        runtime?.settings?.let { if (it.fontSizeFactor != f) runCatching { it.setFontSizeFactor(f) } }
    }

    /** O usuário mudou a acessibilidade de [item]: vale já nas páginas abertas dele. */
    fun acessibilidade(item: AppItem) {
        escalaTexto(item)
        val msg = JSONObject().put("t", "acess").put("cfg", Acessibilidade.paraScript(item))
        listOfNotNull(sessoes[item.id], sessoes["popup:" + item.id]).flatMap { it.portas }.forEach { runCatching { it.postMessage(msg) } }
    }

    /** Foto da página na tela; false se não há nenhuma. */
    fun capturar(pronto: (android.graphics.Bitmap?) -> Unit): Boolean {
        val v = viewAtiva?.takeIf { it.isShown } ?: return false
        v.capturePixels().accept({ pronto(it) }, { pronto(null) })
        return true
    }

    /** Endereço da página na tela; null se não há. */
    fun endereco(): String? = atual?.enderecoAtual

    /** Volta uma página; false se não houver para onde voltar (aí o app fecha o sistema). */
    fun voltar(): Boolean {
        val a = atual ?: return false
        if (!a.podeVoltar) return false
        a.session.goBack()
        return true
    }

    /** Atualização automática: recarrega a sessão aberta (ou carrega [url], se vier). false se não há sessão na tela. */
    fun recarregar(url: String?): Boolean {
        val a = atual ?: return false
        if (url != null) a.session.loadUri(url) else a.session.reload()
        return true
    }

    /** Popup do botão flutuante no Gecko: Voltar navega para trás e só fecha sem histórico. */
    @Composable
    fun Popup(
        item: AppItem, urlInicial: String, onClose: () -> Unit,
        onScan: (() -> Unit)? = null, onUser: (() -> Unit)? = null,
    ) {
        val ctx = LocalContext.current
        val s = remember(item.id, geracao) { sessao(ctx, item, urlInicial, popup = true) }
        DisposableEffect(s) {
            escalaTexto(item)
            onDispose { escalaTexto(itemDaTela) }
        }
        Dialog(
            onDismissRequest = { if (s.podeVoltar) s.session.goBack() else onClose() },
            properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
        ) {
            Surface(Modifier.fillMaxWidth(0.96f).fillMaxHeight(0.9f), shape = RoundedCornerShape(12.dp), tonalElevation = 6.dp) {
                Column(Modifier.fillMaxSize()) {
                    Row(
                        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).height(44.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(item.nome, Modifier.weight(1f).padding(start = 12.dp), maxLines = 1,
                            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                        val (principais, outros) = Barra.dividir(
                            listOfNotNull(
                                if (item.barraAtualizar) botaoAtualizar { s.session.reload() } else null,
                                if (item.barraInicio) botaoInicio { s.session.loadUri(urlInicial) } else null,
                                botaoTeclado(item), botaoAcessibilidade(item), botaoConversa(),
                                onScan?.let { botaoLeitor(it) }, onUser?.let { botaoUsuario(it) },
                            ),
                            item.barraPrincipais,
                        ) { it.id }
                        principais.forEach { BotaoNaBarra(it) }
                        MaisOpcoes(outros)
                        IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Fechar") }
                    }
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                    key(s) { AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { c -> HubGeckoView(c, item).apply { setSession(s.session); viewAtiva = this; sessaoAtiva = s; setOnTouchListener { _, ev -> RegistroUso.atual?.toque(ev); false } } },
                        onRelease = { if (viewAtiva === it) { viewAtiva = viewDaTela; sessaoAtiva = sessaoDaTela }; it.releaseSession() },
                    ) }
                    s.etapa?.let { GeckoCarregando(item.nome, it) }
                    if (s.caiu) GeckoCaiu(item.nome) { geracao++ }
                    }
                }
            }
        }
    }

    @Composable
    fun Tela(
        item: AppItem, urlInicial: String, onLauncher: () -> Unit,
        onScan: (() -> Unit)? = null, onUser: (() -> Unit)? = null, onAuto: AutoBotao? = null,
    ) {
        val ctx = LocalContext.current
        val s = remember(item.id, geracao) { sessao(ctx, item, urlInicial) }
        DisposableEffect(s) {
            atual = s
            itemDaTela = item
            escalaTexto(item)
            onDispose { if (atual === s) { atual = null; itemDaTela = null; escalaTexto(null) } }
        }
        // A mesma barra do WebView (posição, botões e visibilidade vêm do item).
        TelaComBarra(
            item = item,
            onLauncher = onLauncher,
            onBack = { if (s.podeVoltar) s.session.goBack() },
            onReload = { s.session.reload() },
            onHome = { s.session.loadUri(urlInicial) },
            onScan = onScan,
            onUser = onUser,
            onAuto = onAuto,
        ) {
            key(s) { AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { c -> HubGeckoView(c, item).apply { setSession(s.session); viewAtiva = this; sessaoAtiva = s; viewDaTela = this; sessaoDaTela = s; setOnTouchListener { _, ev -> RegistroUso.atual?.toque(ev); false } } },
                onRelease = { if (viewDaTela === it) { viewDaTela = null; sessaoDaTela = null }; if (viewAtiva === it) { viewAtiva = null; sessaoAtiva = null }; it.releaseSession() }, // a sessão continua viva para quando o sistema for aberto de novo
            ) }
            s.etapa?.let { GeckoCarregando(item.nome, it) }
            if (s.caiu) GeckoCaiu(item.nome) { geracao++ }
        }
    }
}

/** `permitirCopiarColar: false`: sem o menu de copiar e colar da seleção, e a página não lê a área de transferência. */
private object SemCopiar : GeckoSession.SelectionActionDelegate {
    override fun onShowClipboardPermissionRequest(
        session: GeckoSession, perm: GeckoSession.SelectionActionDelegate.ClipboardPermission,
    ): GeckoResult<AllowOrDeny>? = GeckoResult.deny()
}

/** `permitirCopiarColar` em parte: o menu da seleção só com o que a regra libera; os campos quem confere é o hubweb_copiar.js. */
private class CopiarEmParte(a: android.app.Activity, private val regra: RegraCopia) : org.mozilla.geckoview.BasicSelectionActionDelegate(a) {
    override fun isActionAvailable(id: String): Boolean = super.isActionAvailable(id) && when (id) {
        GeckoSession.SelectionActionDelegate.ACTION_COPY, GeckoSession.SelectionActionDelegate.ACTION_CUT -> regra.copiar
        GeckoSession.SelectionActionDelegate.ACTION_PASTE, GeckoSession.SelectionActionDelegate.ACTION_PASTE_AS_PLAIN_TEXT -> regra.colar
        else -> true
    }

    override fun onShowClipboardPermissionRequest(
        session: GeckoSession, perm: GeckoSession.SelectionActionDelegate.ClipboardPermission,
    ): GeckoResult<AllowOrDeny>? = if (regra.colaLivre()) super.onShowClipboardPermissionRequest(session, perm) else GeckoResult.deny()
}

/**
 * `permitirCopiarColar: false`: copiar, recortar e colar pedidos pelo teclado do Android. O GeckoView os faz direto no texto do
 * campo, sem os eventos "copy" e "paste" que o hubweb_copiar.js bloqueia na página. Aqui não dá para saber o campo: com `campos`
 * na regra, por este caminho fica tudo bloqueado.
 */
private class ConexaoSemCopiar(original: android.view.inputmethod.InputConnection, private val regra: RegraCopia?) :
    android.view.inputmethod.InputConnectionWrapper(original, false) {
    override fun performContextMenuAction(id: Int): Boolean = when (id) {
        android.R.id.copy, android.R.id.cut -> regra?.copiaLivre() != true || super.performContextMenuAction(id)
        android.R.id.paste, android.R.id.pasteAsPlainText -> regra?.colaLivre() != true || super.performContextMenuAction(id)
        else -> super.performContextMenuAction(id)
    }
}

/**
 * GeckoView de um sistema, com o teclado conforme o item. O Gecko sempre monta a sua conexão (é ela que trata as teclas
 * físicas); no modo bloqueado o Android só não a recebe.
 */
private class HubGeckoView(context: android.content.Context, private val item: AppItem) : GeckoView(context) {
    init {
        Teclado.vigiar(this) { Teclado.modo(item) }
    }

    override fun onKeyPreIme(keyCode: Int, event: android.view.KeyEvent): Boolean =
        Teclado.antesDoTeclado(item, event) || super.onKeyPreIme(keyCode, event)

    override fun onCreateInputConnection(outAttrs: android.view.inputmethod.EditorInfo): android.view.inputmethod.InputConnection? {
        val original = super.onCreateInputConnection(outAttrs)?.let { if (item.permitirCopiarColar) it else ConexaoSemCopiar(it, item.copiaParcial) }
        return Teclado.conexao(this, Teclado.modo(item), item.tecladoBloqueio, outAttrs) { original }
    }
}
