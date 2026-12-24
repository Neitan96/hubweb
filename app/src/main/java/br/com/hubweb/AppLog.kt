package br.com.hubweb

import org.json.JSONObject

/**
 * Registro de falhas do app (rede, certificado, URL bloqueada, upload/download bloqueado, crash, motor): cada uma vai
 * como evento `erro` para o mesmo endpoint dos eventos de usuário (bloco `eventos` da lista; `eventos.erros: false` desliga).
 * Sem rede os eventos ficam numa fila e saem depois (veja Telemetry). Para não inundar o servidor, a mesma falha no mesmo sistema só se repete a cada
 * 10 minutos e há um teto de 40 por hora.
 */
object AppLog {
    var telemetry: Telemetry? = null
    var repo: ConfigRepo? = null

    /** Monta o bloco `contexto` dos eventos de erro (app, tela, rede, bateria...); quem sabe é a MainActivity. */
    var contexto: ((String?) -> JSONObject)? = null

    /** Arquivo do histórico do aparelho (eventos, erros, alertas e comandos); definido pela MainActivity. */
    @Volatile var arquivo: java.io.File? = null

    private val ultimas = HashMap<String, Long>()
    private val repeticoes = HashMap<String, Int>()
    private var total = 0
    private var janelaInicio = 0L
    private var naJanela = 0

    private const val REPETE_MS = 10 * 60_000L
    private const val JANELA_MS = 60 * 60_000L
    private const val TETO = 40
    private const val MAX_BYTES = 96_000L
    private const val LINHAS_APOS_PODA = 400

    /** Tira a query (pode ter token, CPF...) do endereço antes de enviar. */
    fun limpa(url: String?): String? = url?.substringBefore('?')?.substringBefore('#')?.take(200)

    // ------------------------------------------------------------ histórico no aparelho

    /** Uma linha no histórico do aparelho (arquivo `historico.log`, as ~400 últimas); serve ao suporte e ao diagnóstico. */
    @Synchronized
    fun historico(texto: String) {
        val f = arquivo ?: return
        runCatching {
            val hora = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date())
            f.appendText("$hora | ${texto.replace('\n', ' ').take(300)}\n")
            if (f.length() > MAX_BYTES) f.writeText(f.readLines().takeLast(LINHAS_APOS_PODA).joinToString("\n") + "\n")
        }
    }

    /** As últimas [n] linhas do histórico, da mais nova para a mais antiga. */
    @Synchronized
    fun lerHistorico(n: Int): List<String> =
        runCatching { arquivo?.takeIf { it.exists() }?.readLines()?.filter { it.isNotBlank() }?.takeLast(n)?.reversed() }.getOrNull().orEmpty()

    private fun lembrar(categoria: String, sistema: String?, detalhe: String?) {
        historico(categoria + (if (!sistema.isNullOrEmpty()) " · $sistema" else "") + (if (!detalhe.isNullOrEmpty()) " · ${detalhe.take(160)}" else ""))
    }

    // ------------------------------------------------------------ eventos

    /** Alerta de condição do aparelho (bateria, armazenamento): vai como evento `alerta`; quem chama controla a repetição. */
    fun alerta(categoria: String, detalhe: String) {
        lembrar("alerta:$categoria", null, detalhe)
        Webhooks.avisar("alerta", categoria, JSONObject().put("detalhe", detalhe))
        val t = telemetry ?: return
        val extra = JSONObject().put("categoria", categoria).put("detalhe", detalhe).put("url", JSONObject.NULL)
            .put("contexto", contextoDe(null))
        t.sendEvent("alerta", "", "", categoria, null, extra)
    }

    private fun contextoDe(sistema: String?): JSONObject =
        runCatching { contexto?.invoke(sistema) }.getOrNull() ?: JSONObject()

    /**
     * Falha do app, enviada como evento `erro`. [detalhe] é o resumo; [extra] são os dados técnicos da falha (códigos,
     * método, tipo do conteúdo...), que vão em `erro.detalhes`. O evento leva também `erro.contexto` (versão do app e do
     * WebView, tela e sistema abertos, rede, bateria, memória, última lista) e `erro.repeticoes` (quantas vezes a mesma
     * falha se repetiu e foi omitida desde o último envio). A mesma falha no mesmo sistema só é enviada a cada 10
     * minutos, com teto de 40 por hora; o histórico do aparelho registra todas.
     */
    @Synchronized
    fun registrar(categoria: String, sistema: String?, detalhe: String?, url: String? = null, extra: JSONObject? = null) {
        lembrar(categoria, sistema, detalhe + (if (url != null) " · ${limpa(url)}" else ""))
        Webhooks.avisar("erro", categoria, JSONObject().put("sistema", sistema ?: JSONObject.NULL).put("detalhe", detalhe?.take(300) ?: JSONObject.NULL).put("url", limpa(url) ?: JSONObject.NULL))
        val t = telemetry ?: return
        if (repo?.eventos?.erros == false) return
        val agora = System.currentTimeMillis()
        val chave = "$categoria|$sistema|${limpa(url)}|${detalhe?.take(60)}"
        if (agora - (ultimas[chave] ?: 0L) < REPETE_MS) { repeticoes[chave] = (repeticoes[chave] ?: 0) + 1; return }
        if (agora - janelaInicio > JANELA_MS) { janelaInicio = agora; naJanela = 0 }
        if (naJanela >= TETO) return
        naJanela++
        total++
        ultimas[chave] = agora
        val omitidas = repeticoes.remove(chave) ?: 0
        if (ultimas.size > 200) ultimas.entries.removeAll { agora - it.value > REPETE_MS }
        val erro = JSONObject().put("categoria", categoria).put("detalhe", detalhe?.take(500) ?: JSONObject.NULL)
            .put("url", limpa(url) ?: JSONObject.NULL)
            .put("detalhes", extra ?: JSONObject())
            .put("contexto", contextoDe(sistema))
            .put("repeticoes", omitidas)
            .put("ocorrenciaNaSessao", total)
        t.sendEvent("erro", sistema.orEmpty(), "", categoria, null, erro)
    }

    /** Crash do app (exceção não tratada): guarda para enviar na próxima abertura, pois nessa hora o processo morre. */
    fun instalarCrash(prefs: Prefs) {
        val anterior = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { th, e ->
            runCatching {
                val pilha = e.stackTraceToString().lines().take(14).joinToString("\n").take(1800)
                prefs.crashJson = JSONObject().put("quando", System.currentTimeMillis()).put("thread", th.name)
                    .put("excecao", e.javaClass.name).put("mensagem", e.message ?: JSONObject.NULL)
                    .put("pilha", pilha).toString()
            }
            anterior?.uncaughtException(th, e)
        }
    }

    /** Envia (uma vez) o crash guardado na execução anterior. */
    fun enviarCrashPendente(prefs: Prefs) {
        val bruto = prefs.crashJson.ifEmpty { return }
        prefs.crashJson = ""
        val c = runCatching { JSONObject(bruto) }.getOrNull() ?: return
        val t = telemetry ?: return
        if (repo?.eventos?.erros == false) return
        val extra = JSONObject().put("categoria", "crash").put("detalhe", c.optString("excecao") + ": " + c.optString("mensagem"))
            .put("url", JSONObject.NULL).put("pilha", c.optString("pilha"))
            .put("quando", DeviceStats.iso(c.optLong("quando")))
            .put("thread", c.optString("thread")).put("excecao", c.optString("excecao"))
            .put("detalhes", JSONObject().put("excecao", c.optString("excecao")).put("mensagem", c.optString("mensagem")).put("thread", c.optString("thread")))
            .put("contexto", contextoDe(null))
        t.sendEvent("erro", "", "", "crash", null, extra)
    }
}
