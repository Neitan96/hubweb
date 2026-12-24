package br.com.hubweb

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.view.ViewGroup
import android.webkit.DownloadListener
import android.webkit.PermissionRequest
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import android.webkit.WebViewClient
import android.net.http.SslError
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Um WebView vivo e o último erro de carregamento da página principal. */
class Entry(val item: AppItem) {
    lateinit var webView: WebView
    var error by mutableStateOf<String?>(null)

    /** Uma página (documento principal) está carregando; alimenta a tela de dicas. */
    var loading by mutableStateOf(false)

    /** A primeira página já terminou de carregar desde que este sistema foi aberto. */
    var firstLoadDone by mutableStateOf(false)

    /** A urlInicial (só variáveis estáveis) no último carregamento; mudou = volta à página inicial. */
    var chave: String? = null

    /** Os valores injetados na última abertura (veja [Injetor.marca]). */
    var injetado: String = ""

    /** Quando a página abriu a última caixa de diálogo (alert, confirm, prompt); 0 = nenhuma. */
    var dialogoEm = 0L

    @Volatile var destruido = false
}

/**
 * Mantém até `prefs.maxAlive` WebViews vivos (o menos recente é descartado primeiro).
 * Compartilham o mesmo CookieManager, então as sessões valem entre os sistemas, salvo os de grupo separado (veja [Sessoes]).
 */
class WebPool(
    private val activity: MainActivity,
    private val prefs: Prefs,
    private val tracker: Variaveis,
) {
    private val entries = LinkedHashMap<String, Entry>() // mais antigo primeiro

    /** Atualização automática (`atualizacaoAuto`): quando cada sistema carregou e a escolha do usuário. */
    val auto = AtualizacaoAuto(prefs)
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    /** Script de detecção de usuário (res/raw/hubweb_user.js); o bloco "usuario" do item entra no lugar de __CFG__. */
    private val userScript: String by lazy {
        activity.resources.openRawResource(R.raw.hubweb_user).bufferedReader().use { it.readText() }
    }

    /** A ponte do app (HubWebUser) pode chegar um instante depois do início do documento: espera até 3 s por ela. */
    private fun esperaPonte(js: String) =
        "(function(){var n=0;(function t(){if(window.HubWebUser){$js\n}else if(++n<60)setTimeout(t,50);})();})();"

    /**
     * Abre (ou reaproveita) o sistema. [abrirEm] (opcional, de `abrirAoEntrar.url`) é a página em que ele abre no lugar da
     * `urlInicial`; só vale se o item permitir esse endereço (`urlPermitida`), senão abre na `urlInicial`.
     */
    fun open(item: AppItem, abrirEm: String? = null): Entry {
        var entry = entries.remove(item.id)
        if (entry != null && entry.item.mudouPara(item)) {
            destroy(entry)
            entry = null
        }
        val destino = abrirEm?.let { UrlVars.resolve(it, activity, item) }
            ?.takeIf { u -> runCatching { Uri.parse(u).let { item.allows(it) && item.schemeAllowed(it) } }.getOrDefault(false) }
        val e = entry ?: create(item, destino)
        if (entry != null) {
            // Já estava aberto: os valores a injetar mudaram (outro login)? Grava os novos e abre de novo.
            if (Injetor.usa(item) && Injetor.marca(item) != e.injetado) carregar(e, destino)
            else if (destino != null) e.webView.loadUrl(destino) // vai para a página pedida
        }
        entries[item.id] = e
        while (entries.size > prefs.maxAlive.coerceAtLeast(1)) {
            val oldest = entries.values.first { it !== e }
            entries.remove(oldest.item.id)
            destroy(oldest)
        }
        return e
    }

    /**
     * Para cada sistema com `recarregarAoMudar`: se alguma variável estável da urlInicial mudou (usuário, rede, nome...),
     * volta à urlInicial com os valores novos. Chamado a cada 15 s e ao voltar ao app.
     */
    fun verificarMudancas() {
        (entries.values + popups.values).forEach { e ->
            if (!e.item.recarregarAoMudar) return@forEach
            val nova = UrlVars.chaveEstavel(e.item, activity) ?: return@forEach
            if (nova == e.chave) return@forEach
            e.chave = nova
            val url = e.item.startUrl(activity)
            if (e.item.schemeAllowed(Uri.parse(url))) e.webView.loadUrl(url)
        }
    }

    /**
     * Atualização automática dos sistemas abertos (`atualizacaoAuto`). Chamado a cada 15 s. [frente]: o sistema que está na
     * tela; [ocioMs]: tempo sem toque. O sistema da tela só recarrega parado (`somenteOcioso`) e fora de um campo de texto
     * (`naoSeEditando`); os outros, só com `segundoPlano`.
     */
    fun atualizarAutomatico(frente: Entry?, ocioMs: Long) {
        val agora = android.os.SystemClock.elapsedRealtime()
        entries.values.toList().forEach { e ->
            val cfg = e.item.atualizacaoAuto
            val min = auto.minutos(e.item)
            if (min <= 0 || e.loading) return@forEach
            if (!AtualizacaoAutoConfig.deveAtualizar(cfg, min, auto.desde(e.item.id, agora), agora, ocioMs, e === frente)) return@forEach
            if (!auto.reservar(e.item.id)) return@forEach
            val recarregar = {
                auto.marcar(e.item.id)
                AppLog.historico("${e.item.nome} → atualização automática (a cada $min min)")
                val url = e.item.startUrl(activity)
                if (cfg.paginaInicial || e.error != null || e.webView.url == null) {
                    if (e.item.schemeAllowed(Uri.parse(url))) e.webView.loadUrl(url)
                } else e.webView.reload()
            }
            if (!cfg.naoSeEditando) { recarregar(); return@forEach }
            // Só recarrega se o foco não está num campo de texto (senão o que o usuário digitou se perderia).
            e.webView.evaluateJavascript(EDITANDO_JS) { r ->
                if (r?.trim() == "true") auto.liberar(e.item.id) else recarregar()
            }
        }
    }

    /** Sistemas na memória e o estado de cada um (telemetria): carregando, primeira carga feita e último erro. */
    /** Nome e endereço atual de cada sistema na memória. */
    fun enderecos(): List<Pair<String, String?>> = entries.values.map { it.item.nome to it.webView.url }

    fun resumo(): org.json.JSONArray = org.json.JSONArray().apply {
        entries.values.forEach { e ->
            put(
                org.json.JSONObject().put("sistema", e.item.nome).put("carregando", e.loading)
                    .put("carregado", e.firstLoadDone).put("erro", e.error ?: org.json.JSONObject.NULL)
                    .put("atualizacaoAutoMinutos", auto.minutos(e.item)),
            )
        }
    }

    /** WebViews dos botões flutuantes (popup): separados do limite `maxAlive` dos sistemas. */
    private val popups = LinkedHashMap<String, Entry>()

    fun popup(item: AppItem): Entry {
        var entry = popups[item.id]
        if (entry != null && entry.item.mudouPara(item)) {
            destroy(entry)
            popups.remove(item.id)
            entry = null
        }
        if (entry == null) entry = create(item)
        // Os dos botões flutuantes ficam prontos; os abertos só por atalho seguem o limite de sistemas na memória.
        popups.remove(item.id)
        popups[item.id] = entry
        val soltos = popups.values.filter { !it.item.flutuante }
        soltos.take((soltos.size - prefs.maxAlive.coerceAtLeast(1)).coerceAtLeast(0)).forEach { popups.remove(it.item.id); destroy(it) }
        return entry
    }

    /** O usuário mudou a acessibilidade de [item]: vale já nas páginas abertas dele. */
    fun acessibilidade(item: AppItem) = listOfNotNull(entries[item.id], popups[item.id]).forEach { Acessibilidade.aplicar(it.webView, it.item) }

    fun setPopupActive(active: Entry?) {
        popups.values.forEach { if (it === active) it.webView.onResume() else it.webView.onPause() }
    }

    /** O ativo continua rodando; os demais ficam pausados (economiza bateria, mantém a página). */
    fun setActive(active: Entry?) {
        entries.values.forEach { if (it === active) it.webView.onResume() else it.webView.onPause() }
    }

    /**
     * Apaga o cache HTTP e os dados do sistema (cookies e armazenamento dos hosts dele) e solta o WebView dele da memória;
     * a próxima abertura começa do zero. O cache HTTP do WebView é um só para o app: sai inteiro.
     */
    fun limparSistema(item: AppItem) {
        val vistos = listOfNotNull(entries[item.id], popups[item.id])
        val wv = vistos.firstOrNull()?.webView ?: WebView(activity).also { Sessoes.aplicar(it, item) } // o cache é do perfil
        runCatching { wv.clearCache(true) }
        val cm = Sessoes.cookies(item)
        for (host in item.hosts()) {
            for (esquema in listOf("https", "http")) {
                val base = "$esquema://$host"
                runCatching {
                    cm.getCookie(base)?.split(";")?.map { it.substringBefore('=').trim() }?.filter { it.isNotEmpty() }?.forEach { nome ->
                        cm.setCookie(base, "$nome=; Max-Age=0; Path=/")
                        cm.setCookie(base, "$nome=; Max-Age=0; Path=/; Domain=$host")
                        cm.setCookie(base, "$nome=; Max-Age=0; Path=/; Domain=.$host")
                    }
                }
                runCatching { Sessoes.armazenamento(item).deleteOrigin(base) }
            }
        }
        runCatching { cm.flush() }
        entries.remove(item.id)?.let(::destroy)
        popups.remove(item.id)?.let(::destroy)
        if (vistos.isEmpty()) runCatching { wv.destroy() }
    }

    /** Tira [item] da memória, sem apagar nada dele. */
    fun fechar(item: AppItem): Boolean {
        val abertos = listOfNotNull(entries.remove(item.id), popups.remove(item.id))
        abertos.forEach(::destroy)
        return abertos.isNotEmpty()
    }

    fun pauseAll() {
        setActive(null)
        setPopupActive(null)
    }

    fun destroyAll() {
        entries.values.forEach(::destroy)
        entries.clear()
        popups.values.forEach(::destroy)
        popups.clear()
    }

    /** O colaborador saiu: os sistemas que receberam valores dele não ficam na memória. */
    fun descartarInjetados() {
        entries.values.filter { Injetor.usa(it.item) }.toList().forEach { entries.remove(it.item.id); destroy(it) }
        popups.values.filter { Injetor.usa(it.item) }.toList().forEach { popups.remove(it.item.id); destroy(it) }
    }

    private fun destroy(e: Entry) {
        e.destruido = true
        (e.webView.parent as? ViewGroup)?.removeView(e.webView)
        e.webView.stopLoading()
        e.webView.destroy()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun create(item: AppItem, abrirEm: String? = null): Entry {
        val entry = Entry(item)
        val wv = HubWebView(activity, item)
        Sessoes.aplicar(wv, item) // antes de qualquer outro uso do WebView
        entry.webView = wv

        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            textZoom = Acessibilidade.zoom(item)
            item.userAgent?.let { userAgentString = it }
        }
        Sessoes.cookies(item).setAcceptCookie(true)
        Sessoes.cookies(item).setAcceptThirdPartyCookies(wv, true)

        if (!item.permitirCopiarColar) {
            wv.isLongClickable = false
            wv.setOnLongClickListener { true } // sem seleção de texto / menu de contexto
        }

        // Registro de uso: toques (inclusive no popup, que não passa pela Activity) e digitação pelo teclado da tela.
        @SuppressLint("ClickableViewAccessibility")
        fun escutarToques() = wv.setOnTouchListener { _, ev -> RegistroUso.atual?.toque(ev); false }
        escutarToques()
        wv.addJavascriptInterface(RegistroUso.Ponte(main), "HubWebUso")
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            runCatching { WebViewCompat.addDocumentStartJavaScript(wv, RegistroUso.ENTRADA_JS, setOf("*")) }
        }

        // Identificação do usuário por script na página (todos os tipos, menos "cracha", que é feito pelo app).
        // Um script por detecção (um sistema pode ter várias); cada um carrega o seu bloco e o seu índice.
        val userJs: List<String> = item.capturas.filter { it.tipo != "cracha" }
            .map { esperaPonte(userScript.replace("__CFG__", it.json)) }
        if (userJs.isNotEmpty()) {
            wv.addJavascriptInterface(UserBridge(item, tracker, main), "HubWebUser")
            // No início de cada documento, inclusive de iframes (sistemas embutidos em outra página): os ganchos de
            // fetch/XHR já valem para as primeiras chamadas. Sem suporte do WebView, o script entra ao carregar a
            // página (só no quadro principal), como antes.
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                userJs.forEach { runCatching { WebViewCompat.addDocumentStartJavaScript(wv, it, setOf("*")) } }
            }
        }

        if (item.acessibilidade != null) {
            val js = Acessibilidade.script(activity)
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) runCatching { WebViewCompat.addDocumentStartJavaScript(wv, js, setOf("*")) }
        }

        ImpressaoPonte.ligar(activity, wv, item, main)
        Injetor.observar(wv, item)

        // Lentidão da página (`monitoramento.lentidao`), também dentro de iframes.
        val tempoJs = Lentidao.scriptWebView(activity)
        if (tempoJs != null) {
            wv.addJavascriptInterface(Lentidao.Ponte(item, main) { entry.dialogoEm }, "HubWebTempo")
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                runCatching { WebViewCompat.addDocumentStartJavaScript(wv, tempoJs, setOf("*")) }
            }
        }

        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val ok = item.allows(request.url)
                if (!ok) {
                    toast("Bloqueado: ${request.url.toString().substringBefore('?').take(120)}", long = true)
                    AppLog.registrar(
                        "url_bloqueada", item.nome, "navegação fora de urlPermitida", request.url.toString(),
                        org.json.JSONObject().put("metodo", request.method).put("quadroPrincipal", request.isForMainFrame)
                            .put("redirecionamento", request.isRedirect).put("gestoDoUsuario", request.hasGesture())
                            .put("esquema", request.url.scheme ?: org.json.JSONObject.NULL)
                            .put("origem", AppLog.limpa(view.url) ?: org.json.JSONObject.NULL),
                    )
                }
                return !ok // true = bloqueia
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                entry.error = null
                entry.loading = true
                Injetor.aoComecar(view, url)
                injectNoCopy(view)
            }

            override fun onPageCommitVisible(view: WebView, url: String?) = Acessibilidade.aplicar(view, item)

            override fun onPageFinished(view: WebView, url: String?) {
                if (item.acessibilidade != null && !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) view.evaluateJavascript(Acessibilidade.script(activity), null)
                Acessibilidade.aplicar(view, item)
                entry.loading = false
                entry.firstLoadDone = true
                auto.marcar(item.id) // a atualização automática conta a partir do último carregamento
                injectNoCopy(view)
                view.evaluateJavascript(RegistroUso.ENTRADA_JS, null)
                tempoJs?.let { view.evaluateJavascript(it, null) }
            }

            private fun injectNoCopy(view: WebView) {
                if (!item.permitirCopiarColar) view.evaluateJavascript(NO_COPY_JS, null)
                // Só em páginas permitidas do item (iframes recebem o script no início do documento, quando o WebView permite).
                if (userJs.isNotEmpty() && item.allows(Uri.parse(view.url ?: return))) {
                    userJs.forEach { view.evaluateJavascript(it, null) }
                }
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) {
                    entry.error = error.description?.toString() ?: "Falha ao carregar"
                    entry.loading = false
                    AppLog.registrar(
                        "rede", item.nome, "${error.errorCode} ${error.description}", request.url.toString(),
                        org.json.JSONObject().put("codigo", error.errorCode).put("descricao", error.description?.toString() ?: "")
                            .put("metodo", request.method).put("host", request.url.host ?: org.json.JSONObject.NULL)
                            .put("esquema", request.url.scheme ?: org.json.JSONObject.NULL),
                    )
                }
            }

            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, resp: android.webkit.WebResourceResponse) {
                if (request.isForMainFrame && resp.statusCode >= 400) {
                    AppLog.registrar(
                        "http", item.nome, "HTTP ${resp.statusCode}", request.url.toString(),
                        org.json.JSONObject().put("status", resp.statusCode).put("motivo", resp.reasonPhrase ?: "")
                            .put("metodo", request.method).put("tipoConteudo", resp.mimeType ?: org.json.JSONObject.NULL)
                            .put("host", request.url.host ?: org.json.JSONObject.NULL),
                    )
                }
            }

            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                handler.cancel() // nunca ignora erro de certificado
                if (error.url == view.url || error.url == view.originalUrl) entry.error = "Certificado inválido"
                val nomes = mapOf(
                    SslError.SSL_NOTYETVALID to "ainda não válido", SslError.SSL_EXPIRED to "expirado",
                    SslError.SSL_IDMISMATCH to "nome não confere", SslError.SSL_UNTRUSTED to "emissor não confiável",
                    SslError.SSL_DATE_INVALID to "data inválida", SslError.SSL_INVALID to "inválido",
                )
                val cert = error.certificate
                AppLog.registrar(
                    "certificado", item.nome, "erro SSL ${error.primaryError} (${nomes[error.primaryError] ?: "?"})", error.url,
                    org.json.JSONObject().put("erroPrimario", error.primaryError).put("erro", nomes[error.primaryError] ?: "desconhecido")
                        .put("host", runCatching { Uri.parse(error.url).host }.getOrNull() ?: org.json.JSONObject.NULL)
                        .put("emissor", runCatching { cert.issuedBy.cName }.getOrNull() ?: org.json.JSONObject.NULL)
                        .put("titular", runCatching { cert.issuedTo.cName }.getOrNull() ?: org.json.JSONObject.NULL)
                        .put("validoAte", runCatching { cert.validNotAfterDate?.toString() }.getOrNull() ?: org.json.JSONObject.NULL),
                )
            }
        }

        wv.webChromeClient = object : WebChromeClient() {
            // As caixas são as do próprio WebView (super); aqui só fica a hora, porque elas também deixam a página parada.
            private fun dialogo() { entry.dialogoEm = android.os.SystemClock.elapsedRealtime() }
            override fun onJsAlert(v: WebView?, url: String?, m: String?, r: android.webkit.JsResult?): Boolean { dialogo(); return super.onJsAlert(v, url, m, r) }
            override fun onJsConfirm(v: WebView?, url: String?, m: String?, r: android.webkit.JsResult?): Boolean { dialogo(); return super.onJsConfirm(v, url, m, r) }
            override fun onJsPrompt(v: WebView?, url: String?, m: String?, d: String?, r: android.webkit.JsPromptResult?): Boolean { dialogo(); return super.onJsPrompt(v, url, m, d, r) }

            override fun onPermissionRequest(request: PermissionRequest) {
                activity.runOnUiThread {
                    val wantsCamera = PermissionRequest.RESOURCE_VIDEO_CAPTURE in request.resources
                    if (!item.permitirCamera || !wantsCamera || !item.allows(request.origin)) {
                        request.deny()
                        return@runOnUiThread
                    }
                    activity.withCameraPermission { granted ->
                        if (granted) request.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE))
                        else request.deny()
                    }
                }
            }

            override fun onShowFileChooser(
                webView: WebView,
                callback: ValueCallback<Array<Uri>>,
                params: FileChooserParams,
            ): Boolean {
                if (!item.permitirUpload) {
                    callback.onReceiveValue(null)
                    toast("Upload bloqueado")
                    AppLog.registrar(
                        "upload_bloqueado", item.nome, "permitirUpload desligado", view0(webView),
                        org.json.JSONObject().put("tipos", org.json.JSONArray(params.acceptTypes.toList()))
                            .put("multiplos", params.mode == FileChooserParams.MODE_OPEN_MULTIPLE).put("camera", params.isCaptureEnabled),
                    )
                    return true
                }
                return activity.pickFile(params, callback)
            }
        }

        wv.setDownloadListener(DownloadListener { url, userAgent, contentDisposition, mime, _ ->
            val uri = Uri.parse(url)
            if (!item.permitirDownload || !item.allows(uri)) {
                toast("Download bloqueado")
                AppLog.registrar(
                    "download_bloqueado", item.nome, "permitirDownload desligado ou URL fora de urlPermitida", url,
                    org.json.JSONObject().put("tipoConteudo", mime ?: org.json.JSONObject.NULL)
                        .put("permitirDownload", item.permitirDownload).put("urlPermitida", item.allows(uri))
                        .put("arquivo", android.webkit.URLUtil.guessFileName(url, contentDisposition, mime)),
                )
                return@DownloadListener
            }
            if (Build.VERSION.SDK_INT < 29 && !activity.hasStoragePermission()) {
                activity.requestStoragePermission()
                toast("Autorize o armazenamento e tente de novo")
                return@DownloadListener
            }
            try {
                val req = DownloadManager.Request(uri).apply {
                    setMimeType(mime)
                    addRequestHeader("Cookie", Sessoes.cookies(item).getCookie(url) ?: "")
                    addRequestHeader("User-Agent", userAgent)
                    setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    setDestinationInExternalPublicDir(
                        Environment.DIRECTORY_DOWNLOADS,
                        URLUtil.guessFileName(url, contentDisposition, mime),
                    )
                }
                (activity.getSystemService(android.content.Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
                toast("Baixando…")
            } catch (e: Exception) {
                toast("Falha no download: ${e.message}")
            }
        })

        entry.chave = UrlVars.chaveEstavel(item, activity)
        carregar(entry, abrirEm)
        return entry
    }

    /** Grava os cookies e o localStorage do item, se houver, e abre a página [abrirEm] (ou a `urlInicial`). */
    private fun carregar(entry: Entry, abrirEm: String?) {
        val item = entry.item
        entry.loading = true
        Injetor.preparar(activity, item) {
            if (entry.destruido) return@preparar
            runCatching { Injetor.aplicar(entry.webView, item) }.onFailure { AppLog.historico("injeção em ${item.nome} → ${it.message}") }
            entry.injetado = Injetor.marca(item)
            val startUrl = abrirEm ?: item.startUrl(activity) // aplica {nome}, {ip}, ... da urlInicial
            if (item.schemeAllowed(Uri.parse(startUrl))) entry.webView.loadUrl(startUrl)
            else { entry.loading = false; entry.error = "URL inicial usa HTTP, mas permitirHttp está desligado" }
        }
    }

    private fun view0(w: WebView): String? = w.url

    private fun toast(msg: String, long: Boolean = false) =
        Toast.makeText(activity, msg, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()

    private companion object {
        /** O foco está num campo de texto (ou editável) da página? Botões, caixas de marcar e afins não contam. */
        const val EDITANDO_JS = """(function(){var a=document.activeElement;if(!a)return false;if(a.isContentEditable)return true;
var t=(a.tagName||'').toUpperCase();if(t==='TEXTAREA'||t==='SELECT')return true;
if(t==='INPUT')return !/^(button|submit|reset|checkbox|radio|image|file|range|color)$/i.test(a.type||'');return false;})()"""

        /** Bloqueia seleção, copiar, recortar, colar e menu de contexto (campos de texto continuam editáveis). */
        const val NO_COPY_JS = """(function(){
if(window.__hwNoCopy)return;window.__hwNoCopy=true;
var s=document.createElement('style');
s.textContent='*{-webkit-user-select:none!important;user-select:none!important;-webkit-touch-callout:none!important}input,textarea,[contenteditable=true]{-webkit-user-select:text!important;user-select:text!important}';
(document.head||document.documentElement).appendChild(s);
['copy','cut','paste','contextmenu','dragstart'].forEach(function(t){
document.addEventListener(t,function(e){e.preventDefault();e.stopPropagation();},true);});
})();"""
    }
}
