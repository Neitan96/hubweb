package br.com.hubweb

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import org.json.JSONObject

/** `window.HubWebImprimir` nas páginas dos sistemas com `imprimir`. Elas só alcançam as impressoras que a lista lhes dá. */
object ImpressaoPonte {
    /** Decodificar até 20 MB na thread principal travaria a tela; uma thread só mantém a ordem dos pedidos. */
    private val leitura by lazy { java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "hubweb-imprimir").apply { isDaemon = true } } }
    private val main by lazy { Handler(android.os.Looper.getMainLooper()) }
    private const val CANAL = "HubWebImprimirApp"

    /** Atende um pedido da página de [item]; [responder] recebe o JSON da resposta. Na thread principal. */
    fun atender(ctx: Context, item: AppItem, pedido: String, responder: (String) -> Unit) {
        fun nao(motivo: String) = responder(JSONObject().put("ok", false).put("resultado", motivo).toString())
        val o = runCatching { JSONObject(pedido) }.getOrNull() ?: return nao("pedido inválido")
        when (o.optString("t")) {
            "impressoras" -> {
                val l = Impressao.disponiveis(item)
                val padrao = ImpressoraConfig.padraoDe(l)
                responder(JSONObject().put("impressoras", JSONArray(l.map { it.publica().put("padrao", it === padrao) })).toString())
            }
            "imprimir" -> {
                leitura.execute {
                    val t = runCatching { Trabalho.ler(o, daPagina = true) }.getOrNull()
                    main.post {
                        if (t == null) nao("informe o que imprimir (dados ou url) e um formato conhecido")
                        else Impressao.pedir(ctx, t, item) { r -> responder(JSONObject().put("ok", r == Comandos.OK).put("resultado", r).toString()) }
                    }
                }
            }
            else -> nao("pedido desconhecido")
        }
    }

    /** A origem (sem o caminho) é de um endereço que o sistema pode abrir? */
    fun permitida(item: AppItem, origem: String) = runCatching { item.allows(Uri.parse("blob:$origem")) }.getOrDefault(false)

    fun script(ctx: Context): String = ctx.resources.openRawResource(R.raw.hubweb_imprimir).bufferedReader().use { it.readText() }.trim()

    /** Liga a ponte e devolve o script que cria `window.HubWebImprimir`; null = o sistema não imprime. */
    fun ligar(ctx: Context, wv: WebView, item: AppItem, main: Handler): String? {
        if (item.imprimir == null || !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return null
        val moderno = WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)
        if (moderno) runCatching {
            WebViewCompat.addWebMessageListener(wv, CANAL, setOf("*")) { _, mensagem, origem, _, resposta ->
                val m = runCatching { JSONObject(mensagem.data.orEmpty()) }.getOrNull() ?: return@addWebMessageListener
                if (permitida(item, origem.toString())) atender(ctx, item, m.optString("t")) { r -> runCatching { resposta.postMessage(JSONObject().put("n", m.optInt("n")).put("r", r).toString()) } }
            }
        }
        // WebView antigo: a resposta só alcança a página principal, então só ela imprime.
        else wv.addJavascriptInterface(Antiga(ctx, wv, item, main), CANAL)
        val transporte = if (moderno) "function(t){return new Promise(function(ok){$CANAL.onmessage=function(e){var r=JSON.parse(e.data),f=ps[r.n];delete ps[r.n];if(f)f(r.r);};ps[++n]=ok;$CANAL.postMessage(JSON.stringify({n:n,t:t}));});}"
        else "function(t){return new Promise(function(ok){window.__hwImprimiu=function(i,r){var f=ps[i];delete ps[i];if(f)f(r);};ps[++n]=ok;$CANAL.pedir(n,t);});}"
        return "(function(){${if (moderno) "" else "if(window!==window.top)return;"}var ps={},n=0;(${script(ctx)})($transporte);})();"
    }

    private class Antiga(private val ctx: Context, private val wv: WebView, private val item: AppItem, private val main: Handler) {
        @JavascriptInterface
        fun pedir(n: Int, texto: String?) {
            main.post {
                val url = wv.url ?: return@post
                if (texto == null || !runCatching { item.allows(Uri.parse(url)) }.getOrDefault(false)) return@post
                atender(ctx, item, texto) { r -> runCatching { wv.evaluateJavascript("window.__hwImprimiu&&window.__hwImprimiu($n,${JSONObject.quote(r)})", null) } }
            }
        }
    }
}
