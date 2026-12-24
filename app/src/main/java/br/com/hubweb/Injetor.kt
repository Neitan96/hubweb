package br.com.hubweb

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread
import org.json.JSONArray
import org.json.JSONObject

/**
 * Grava cookies e localStorage nos sistemas antes de eles abrirem (`cookies` e `armazenamento` do item). Os valores da
 * autenticação e de um endereço são do colaborador: ficam só na memória, e o que foi gravado no navegador é apagado quando
 * ele sai e quando o app reinicia. Falhou algum valor: vai ao histórico (nunca o conteúdo) e o sistema abre assim mesmo.
 * Só para a thread principal, salvo indicação.
 */
object Injetor {
    private val main = Handler(Looper.getMainLooper())
    private var repo: ConfigRepo? = null
    private var prefs: Prefs? = null
    private var tracker: Variaveis? = null

    /** Resposta da última entrada do colaborador. */
    private var resposta: JSONObject? = null
    private val enderecos = HashMap<FonteValor.Endereco, String>()
    /** O que os sistemas de origem mostraram: "sistema|chave" -> valor. */
    private val lidos = HashMap<String, String>()
    private val scripts = java.util.WeakHashMap<WebView, List<ScriptHandler>>()
    /** Muda a cada entrada e saída: uma consulta que volta depois disso não vale mais. */
    private var geracao = 0

    fun ligar(r: ConfigRepo, p: Prefs, t: Variaveis) { repo = r; prefs = p; tracker = t }

    fun desligar() { repo = null; prefs = null; tracker = null }

    /** O colaborador entrou: guarda a resposta e já busca o que vem de endereços, para o sistema abrir sem espera. */
    fun entrou(ctx: Context, r: JSONObject?) {
        geracao++
        resposta = r
        enderecos.clear()
        val app = ctx.applicationContext
        repo?.items?.flatMap { i -> fontes(i) }?.filterIsInstance<FonteValor.Endereco>()?.distinct()?.forEach { f -> buscar(app, f) {} }
    }

    /** O colaborador saiu (ou o app reabriu): esquece os valores e apaga o que eles gravaram nos sistemas. */
    fun saiu() {
        geracao++
        resposta = null
        enderecos.clear()
        val p = prefs ?: return
        val registro = runCatching { JSONArray(p.injetados) }.getOrDefault(JSONArray())
        if (registro.length() == 0) return
        val ficam = JSONArray()
        registro.objetos().forEach { o ->
            val feito = if (o.optBoolean("gecko")) MotorGecko.limparHost(o.optString("host")) else runCatching {
                val perfil = o.optString("perfil").ifEmpty { null }
                val site = o.optString("site")
                if (o.optString("tipo") == "cookie") Sessoes.cookiesDe(perfil).apply {
                    setCookie(site, "${o.optString("nome")}=; Max-Age=0; Path=${o.optString("caminho")}" + (o.optString("dominio").takeIf { it.isNotEmpty() }?.let { "; Domain=$it" } ?: ""))
                    flush()
                } else Sessoes.armazenamentoDe(perfil).deleteOrigin(site)
            }.isSuccess
            if (!feito) ficam.put(o) // o Gecko ainda não foi iniciado: apaga quando iniciar
        }
        p.injetados = if (ficam.length() == 0) "" else ficam.toString()
    }

    private fun anotar(o: JSONObject) {
        val p = prefs ?: return
        val a = runCatching { JSONArray(p.injetados) }.getOrDefault(JSONArray())
        if (a.objetos().none { it.toString() == o.toString() }) p.injetados = a.put(o).toString()
    }

    private fun fontes(item: AppItem) = item.cookies.map { it.fonte } + item.armazenamento.map { it.fonte }

    /** Também é do colaborador a variável que a autenticação preencheu (`autenticacao.variaveis`). */
    private fun doColaborador(f: FonteValor) = f.doColaborador || (f is FonteValor.Variavel && tracker?.daAutenticacao(f.nome) == true)

    fun usa(item: AppItem) = item.cookies.isNotEmpty() || item.armazenamento.isNotEmpty()

    /** Chama [pronto] quando os valores do [item] que dependem da rede chegarem (no máximo uns 8 s); sem nenhum, na hora. */
    fun preparar(ctx: Context, item: AppItem, pronto: () -> Unit) {
        val faltam = fontes(item).filterIsInstance<FonteValor.Endereco>().filter { it !in enderecos }.distinct()
        if (faltam.isEmpty()) { pronto(); return }
        var restam = faltam.size
        var feito = false
        fun fim() { if (!feito) { feito = true; pronto() } }
        faltam.forEach { f -> buscar(ctx.applicationContext, f) { if (--restam == 0) fim() } }
        main.postDelayed({ fim() }, 8_000)
    }

    private fun buscar(app: Context, f: FonteValor.Endereco, fim: () -> Unit) {
        val g = geracao
        val codigo = Autenticacao.atual?.codigo
        thread(name = "hubweb-injecao") {
            val r = runCatching { consultar(app, f, codigo) }
            main.post {
                if (g == geracao) r.getOrNull()?.let { enderecos[f] = it }
                r.exceptionOrNull()?.let { AppLog.historico("injeção → ${AppLog.limpa(f.url)}: ${it.message ?: it.javaClass.simpleName}") }
                fim()
            }
        }
    }

    private fun consultar(app: Context, f: FonteValor.Endereco, codigo: String?): String {
        val corpo = runCatching { JSONObject(String(DeviceInfo.corpoPost(app), Charsets.UTF_8)) }.getOrDefault(JSONObject())
        if (codigo != null) corpo.put("codigo", codigo)
        val conn = URL(f.url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 5_000
            conn.readTimeout = 7_000
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.instanceFollowRedirects = false // o token e a resposta não vão a outro endereço
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.setRequestProperty("Accept", "application/json, text/plain")
            f.token?.let { conn.setRequestProperty("Authorization", "Bearer $it") }
            conn.outputStream.use { it.write(corpo.toString().toByteArray(Charsets.UTF_8)) }
            check(conn.responseCode in 200..299) { "HTTP ${conn.responseCode}" }
            val texto = conn.inputStream.use { it.readBytes() }.also { check(it.size <= Injecao.MAXIMO_ARMAZENAMENTO * 2) { "resposta grande demais" } }.toString(Charsets.UTF_8)
            return if (f.campo == null) texto.trim() else Autenticacao.campo(JSONObject(texto), f.campo) ?: error("a resposta não tem o campo ${f.campo}")
        } finally {
            conn.disconnect()
        }
    }

    private fun valor(f: FonteValor): String? = when (f) {
        is FonteValor.Fixa -> f.valor
        is FonteValor.Autenticacao -> resposta?.let { Autenticacao.campo(it, f.campo) }
        is FonteValor.Variavel -> tracker?.valor(f.nome)?.takeIf { it.isNotEmpty() }
        is FonteValor.Endereco -> enderecos[f]
        is FonteValor.Sistema -> origem(f.sistema)?.let { o ->
            if (f.cookie != null) cookieDe(o, f.cookie) ?: lidos["${f.sistema}|cookie|${f.cookie}"] else lidos["${f.sistema}|chave|${f.chave}"]
        }
    }

    private fun origem(sistema: String) = repo?.items?.firstOrNull { it.nome.equals(sistema, true) }

    private fun cookieDe(item: AppItem, nome: String): String? = runCatching {
        Sessoes.cookies(item).getCookie(inicio(item))?.split(";")?.map { it.trim() }?.firstOrNull { it.startsWith("$nome=") }?.substringAfter('=')
    }.getOrNull()?.takeIf { it.isNotEmpty() }

    /** A `urlInicial` sem as variáveis: só o endereço interessa. */
    private fun inicio(item: AppItem) = item.urlInicial.substringBefore('?').substringBefore('#')

    private class Pronto(val cookies: List<Pair<CookieInjetado, String>>, val chaves: Map<String, List<Triple<ArmazenamentoInjetado, String, String>>>)

    private fun resolver(item: AppItem, registrar: Boolean): Pronto {
        fun falhou(o: String, porque: String) { if (registrar) AppLog.historico("injeção em ${item.nome} → $o: $porque") }
        val cookies = item.cookies.mapNotNull { c ->
            val v = valor(c.fonte)
            val erro = if (v == null) "sem valor agora" else Injecao.problema(c, v)
                ?: "o domínio ${c.dominio} não é deste sistema".takeIf { c.dominio != null && !Injecao.dominioDoItem(c.dominio, item.hosts()) }
            if (erro != null) { falhou("cookie ${c.nome}", erro); null } else c to v!!
        }
        val padrao = Injecao.site(inicio(item))
        val chaves = item.armazenamento.mapNotNull { a ->
            val v = valor(a.fonte)
            val site = a.site ?: padrao
            val erro = when {
                v == null -> "sem valor agora"
                v.length > Injecao.MAXIMO_ARMAZENAMENTO -> "o valor passa de 1 MB"
                site == null || !Injecao.dominioDoItem(Uri.parse(site).host.orEmpty(), item.hosts()) && Uri.parse(site).host !in item.hosts() -> "o site ${a.site} não é deste sistema"
                else -> null
            }
            if (erro != null) { falhou("localStorage ${a.chave}", erro); null } else Triple(a, site!!, v!!)
        }.groupBy { it.second }
        return Pronto(cookies, chaves)
    }

    /** Identifica os valores atuais do [item]: se mudarem com o sistema já aberto, ele é injetado e aberto de novo. */
    fun marca(item: AppItem): String {
        if (!usa(item)) return ""
        val p = resolver(item, registrar = false)
        return sha256Hex(p.cookies.joinToString("\n") { it.first.nome + "=" + it.second } + "\n\n" + p.chaves.values.flatten().joinToString("\n") { it.first.chave + "=" + it.third })
    }

    /** Grava os valores do [item] no WebView dele. Chamar depois de [preparar] e antes de carregar a página. */
    fun aplicar(wv: WebView, item: AppItem) {
        if (!usa(item)) return
        val p = resolver(item, registrar = true)
        val site = Injecao.site(inicio(item)) ?: return
        val perfil = Sessoes.nome(item).orEmpty()
        val cm = Sessoes.cookies(item)
        p.cookies.forEach { (c, v) ->
            val seguro = c.seguro ?: site.startsWith("https")
            val alvo = c.dominio?.let { (if (seguro) "https://" else "http://") + it } ?: site
            if (!c.sobrescrever && cm.getCookie(alvo)?.split(";")?.any { it.trim().startsWith("${c.nome}=") } == true) return@forEach
            cm.setCookie(alvo, Injecao.cabecalho(c, v, seguro))
            if (doColaborador(c.fonte)) anotar(
                JSONObject().put("tipo", "cookie").put("perfil", perfil).put("site", alvo).put("nome", c.nome).put("caminho", c.caminho).put("dominio", c.dominio.orEmpty()),
            )
        }
        if (p.cookies.isNotEmpty()) runCatching { cm.flush() }
        scripts.remove(wv)?.forEach { runCatching { it.remove() } }
        if (p.chaves.isEmpty()) return
        val marca = java.util.UUID.randomUUID().toString()
        val cedo = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        val novos = ArrayList<ScriptHandler>()
        p.chaves.forEach { (s, l) ->
            val js = Injecao.script(s, l.map { Triple(it.first.chave, it.third, it.first.sobrescrever) }, marca)
            // O script só entra nas páginas do próprio site: um iframe de fora não vê os valores.
            if (cedo) runCatching { novos += WebViewCompat.addDocumentStartJavaScript(wv, js, setOf(s)) }
            else tardios.getOrPut(wv) { HashMap() }[s] = js
            if (l.any { doColaborador(it.first.fonte) }) anotar(JSONObject().put("tipo", "armazenamento").put("perfil", perfil).put("site", s))
        }
        scripts[wv] = novos
    }

    /** WebView antigo, sem script no início do documento: o script entra em `onPageStarted`, por site. */
    private val tardios = java.util.WeakHashMap<WebView, HashMap<String, String>>()

    fun aoComecar(wv: WebView, url: String?) {
        tardios[wv]?.get(Injecao.site(url))?.let { wv.evaluateJavascript(it, null) }
    }

    /** Chaves do localStorage do [item] que outros sistemas usam: o app acompanha o valor delas enquanto ele está aberto. */
    fun observar(wv: WebView, item: AppItem) {
        val chaves = chavesLidas(item)
        val site = Injecao.site(inicio(item))
        if (chaves.isEmpty() || site == null) return
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) || !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            AppLog.historico("injeção → o WebView deste aparelho é antigo demais para ler o localStorage de ${item.nome}")
            return
        }
        runCatching {
            WebViewCompat.addWebMessageListener(wv, "HubWebGuarda", setOf(site)) { _, msg, _, principal, _ ->
                val a = runCatching { JSONArray(msg.data) }.getOrNull()
                if (principal && a != null) guardar(item, "chave", a.optString(0), if (a.isNull(1)) null else a.optString(1))
            }
            WebViewCompat.addDocumentStartJavaScript(wv, Injecao.scriptLeitura(chaves), setOf(site))
        }.onFailure { AppLog.historico("injeção → não foi possível acompanhar ${item.nome}: ${it.message}") }
    }

    private fun lidosPorOutros(item: AppItem) = repo?.items.orEmpty().flatMap { fontes(it) }.filterIsInstance<FonteValor.Sistema>().filter { it.sistema.equals(item.nome, true) }

    private fun chavesLidas(item: AppItem) = lidosPorOutros(item).mapNotNull { it.chave }.toSet()

    private fun guardar(item: AppItem, tipo: String, nome: String, valor: String?) {
        val k = "${item.nome.lowercase()}|$tipo|$nome"
        if (valor.isNullOrEmpty() || valor.length > Injecao.MAXIMO_ARMAZENAMENTO) lidos.remove(k) else lidos[k] = valor
    }

    // ------------------------------------------------------------ Gecko

    /** O que a extensão deve gravar para a página [href] do [item], e o que deve acompanhar nela; null = nada. */
    fun paraGecko(item: AppItem, href: String, principal: Boolean, marca: String, comCookies: Boolean): JSONObject? {
        val site = Injecao.site(href) ?: return null
        val r = JSONObject()
        if (usa(item)) {
            val p = resolver(item, registrar = principal && comCookies)
            val padrao = Injecao.site(inicio(item)).orEmpty()
            if (principal && comCookies && p.cookies.isNotEmpty()) {
                r.put("cookies", JSONArray().apply {
                    p.cookies.forEach { (c, v) ->
                        val seguro = c.seguro ?: padrao.startsWith("https")
                        val host = c.dominio ?: Uri.parse(padrao).host.orEmpty()
                        put(
                            JSONObject().put("nome", c.nome).put("valor", v).put("url", (if (seguro) "https://" else "http://") + host + c.caminho)
                                .put("dominio", c.dominio ?: JSONObject.NULL).put("caminho", c.caminho).put("seguro", seguro).put("httpOnly", c.httpOnly)
                                .put("sameSite", c.sameSite?.lowercase() ?: JSONObject.NULL).put("segundos", c.expiraEmMinutos * 60L).put("sobrescrever", c.sobrescrever),
                        )
                        if (doColaborador(c.fonte)) anotar(JSONObject().put("gecko", true).put("host", host))
                    }
                })
                r.put("isolada", Sessoes.nome(item) != null)
                r.put("inicio", inicio(item))
            }
            p.chaves[site]?.let { l ->
                r.put("chaves", JSONArray().apply { l.forEach { put(JSONArray().put(it.first.chave).put(it.third).put(it.first.sobrescrever)) } })
                if (l.any { doColaborador(it.first.fonte) }) anotar(JSONObject().put("gecko", true).put("host", Uri.parse(site).host.orEmpty()))
            }
            r.put("marca", marca)
        }
        if (principal && site == Injecao.site(inicio(item))) {
            val outros = lidosPorOutros(item)
            outros.mapNotNull { it.chave }.distinct().takeIf { it.isNotEmpty() }?.let { r.put("lerChaves", JSONArray(it)) }
            outros.mapNotNull { it.cookie }.distinct().takeIf { it.isNotEmpty() }?.let { r.put("lerCookies", JSONArray(it)) }
        }
        return r.takeIf { it.has("cookies") || it.has("chaves") || it.has("lerChaves") || it.has("lerCookies") }
    }

    /** A extensão leu um valor na página de [item]; só vale o que outro sistema da lista pede. */
    fun doGecko(item: AppItem, m: JSONObject) {
        if (Injecao.site(m.optString("href")) != Injecao.site(inicio(item))) return
        val tipo = if (m.optString("tipo") == "cookie") "cookie" else "chave"
        val nome = m.optString("nome")
        if (lidosPorOutros(item).none { (if (tipo == "cookie") it.cookie else it.chave) == nome }) return
        guardar(item, tipo, nome, if (m.isNull("valor")) null else m.optString("valor"))
    }

    /** Hosts do Gecko com dados de um colaborador que já saiu (o motor não estava ligado na hora). */
    fun pendentesGecko() { if (Autenticacao.atual == null) saiu() }
}
