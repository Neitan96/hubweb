package br.com.hubweb

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.SystemClock
import android.webkit.JavascriptInterface
import org.json.JSONObject

/**
 * Lentidão dos sistemas e do app (`monitoramento.lentidao`): recebe as medidas, guarda o resumo que vai na telemetria e manda o
 * evento `lentidao` quando algo passa do limite. Sem o bloco na lista, nada é medido. Sempre na thread principal.
 */
object Lentidao {
    var regra: () -> LentidaoConfig? = { null }
    /** Manda o evento: sistema (vazio = o app), tipo e dados. */
    var enviar: ((String, String, JSONObject) -> Unit)? = null

    private var envio = ResumoLentidao(SystemClock.elapsedRealtime())
    private var sessao = ResumoLentidao(SystemClock.elapsedRealtime())
    private val freio = FreioLentidao()
    private const val MAXIMO_MS = 600_000L

    // ---------------------------------------------------------------- páginas

    private var fonte: String? = null

    /** O script que mede as páginas no WebView; null = medição desligada. */
    fun scriptWebView(ctx: Context): String? {
        val cfg = regra() ?: return null
        val js = fonte ?: ctx.resources.openRawResource(R.raw.hubweb_tempo).bufferedReader().use { it.readText() }.also { fonte = it }
        return "(${js.trim()})(${cfg.paraScript()},function(s){if(window.HubWebTempo)window.HubWebTempo.medida(s);});"
    }

    /** Ponte da página do WebView. [dialogoEm]: quando a página abriu a última caixa de diálogo, que também a deixa parada. */
    class Ponte(private val item: AppItem, private val main: Handler, private val dialogoEm: () -> Long) {
        @JavascriptInterface
        fun medida(texto: String?) {
            if (texto == null || texto.length > 8_000) return
            main.post { medida(item, "webview", texto, dialogoEm()) }
        }

        @JavascriptInterface
        fun inicio(ms: Double) { main.post { inicio(item, ms) } }
    }

    /** Quanto os scripts do app levaram no começo de um documento de [item]. */
    fun inicio(item: AppItem, ms: Double) {
        if (regra() != null && ms in 0.0..60_000.0) cada { it.de(item.nome).inicio(ms) }
    }

    /** Uma medida que veio da página: nada nela é confiável, então os números têm teto e o endereço precisa ser do sistema. */
    fun medida(item: AppItem, motor: String, texto: String, dialogoEm: Long) {
        val cfg = regra() ?: return
        val o = runCatching { JSONObject(texto) }.getOrNull() ?: return
        val url = AppLog.limpa(o.optString("url")).orEmpty()
        if (!runCatching { item.allows(Uri.parse(url)) }.getOrDefault(false)) return
        fun ms(de: JSONObject, k: String) = de.optDouble(k, 0.0).let { if (it.isNaN()) 0L else it.toLong() }.coerceIn(0, MAXIMO_MS)
        when (o.optString("t")) {
            "inicio" -> sessao.de(item.nome).abriu = true
            "pagina" -> {
                val total = ms(o, "totalMs")
                val partes = LongArray(EtapaLenta.entries.size) { ms(o, EtapaLenta.entries[it].chave + "Ms") }
                val lenta = cfg.paginaMs in 1..total
                cada { it.de(item.nome).pagina(total, partes, lenta) }
                if (lenta) avisar(
                    cfg, item.nome, "pagina", url, total, cfg.paginaMs, EtapaLenta.maior(partes),
                    JSONObject().put("motor", motor).put("terminou", o.optBoolean("terminou", true)).put("quadro", o.optBoolean("quadro"))
                        .put("completaMs", ms(o, "completaMs").takeIf { it > 0 } ?: JSONObject.NULL)
                        .put("etapas", if (partes.all { it == 0L }) JSONObject.NULL else JSONObject().apply { EtapaLenta.entries.forEach { put(it.chave + "Ms", partes[it.ordinal]) } }),
                )
            }
            "chamadas" -> {
                val n = o.optInt("n").coerceIn(0, 10_000)
                val lentas = o.optJSONArray("lentas").objetos().take(5)
                val quantas = o.optInt("quantasLentas").coerceIn(0, n)
                val soma = o.optDouble("somaMs", 0.0).let { if (it.isNaN()) 0L else it.toLong() }.coerceIn(0, n * MAXIMO_MS)
                cada { r -> r.de(item.nome).let { it.chamadas += n; it.chamadasMs += soma; it.chamadasLentas += quantas; it.piorChamada = maxOf(it.piorChamada, ms(o, "piorMs")) } }
                lentas.forEach { l ->
                    val total = ms(l, "totalMs")
                    if (cfg.chamadaMs !in 1..total) return@forEach
                    val rede = ms(l, "redeMs"); val servidor = ms(l, "servidorMs")
                    val medida = rede + servidor > 0
                    avisar(
                        cfg, item.nome, "chamada", AppLog.limpa(l.optString("url")).orEmpty(), total, cfg.chamadaMs,
                        if (!medida) null else if (servidor >= rede) EtapaLenta.SERVIDOR else EtapaLenta.REDE,
                        JSONObject().put("motor", motor).put("pagina", url)
                            .put("etapas", if (medida) JSONObject().put("redeMs", rede).put("servidorMs", servidor) else JSONObject.NULL),
                    )
                }
            }
            "travou" -> {
                val total = ms(o, "ms")
                if (cfg.travamentoMs !in 1..total || SystemClock.elapsedRealtime() - dialogoEm < total + 3_000 && dialogoEm > 0) return
                cada { it.de(item.nome).travou(total) }
                avisar(cfg, item.nome, "pagina_travada", url, total, cfg.travamentoMs, EtapaLenta.TELA, JSONObject().put("motor", motor))
            }
        }
    }

    // ---------------------------------------------------------------- app

    fun abriuApp(ms: Long) {
        val cfg = regra() ?: return
        cada { it.aberturaApp = ms }
        if (cfg.aberturaAppMs in 1..ms) avisar(cfg, "", "app_abertura", "", ms, cfg.aberturaAppMs, null, JSONObject())
    }

    /** [pilha]: o que o app fazia quando parou. [tela]: launcher, browser, gecko ou settings. */
    fun travouApp(ms: Long, pilha: String) {
        val cfg = regra() ?: return
        cada { it.travouApp(ms) }
        avisar(cfg, "", "app_travado", "", ms, cfg.travamentoMs, null, JSONObject().put("pilha", pilha), chave = pilha.lineSequence().take(3).joinToString())
    }

    /** O Android fechou o app por travamento, falha ou falta de memória. */
    fun encerrado(motivo: String, em: Long, pilha: String?) {
        val cfg = regra() ?: return
        val o = JSONObject().put("motivo", motivo).put("em", DeviceStats.iso(em))
        cada { it.encerramentos += o; if (it.encerramentos.size > 10) it.encerramentos.removeAt(0) }
        avisar(cfg, "", "app_encerrado", "", 0, 0, null, JSONObject(o.toString()).put("pilha", pilha ?: JSONObject.NULL), chave = motivo)
    }

    // ---------------------------------------------------------------- resumo e aviso

    private inline fun cada(f: (ResumoLentidao) -> Unit) { f(envio); f(sessao) }

    private fun avisar(cfg: LentidaoConfig, sistema: String, tipo: String, url: String, ms: Long, limite: Long, etapa: EtapaLenta?, dados: JSONObject, chave: String = url) {
        if (!cfg.eventos) return
        val omitidos = freio.passa("$tipo|$sistema|$chave", cfg, SystemClock.elapsedRealtime()) ?: return
        val nulo = JSONObject.NULL
        dados.put("tipo", tipo).put("url", url.ifEmpty { null } ?: nulo).put("etapaMaisLenta", etapa?.chave ?: nulo).put("omitidos", omitidos)
        if (limite > 0) dados.put("totalMs", ms).put("limiteMs", limite)
        AppLog.historico("lentidão · $tipo" + (if (sistema.isEmpty()) "" else " · $sistema") + (if (limite > 0) " · ${segundos(ms)}" else " · ${dados.optString("motivo")}") +
            (etapa?.let { " · mais tempo em: ${it.texto}" } ?: "") + if (url.isEmpty()) "" else " · $url")
        // A situação do aparelho na hora, sem quem estava logado nem o endereço aberto.
        val ctx = runCatching { AppLog.contexto?.invoke(sistema.ifEmpty { null }) }.getOrNull()
        dados.put("aparelho", JSONObject().apply { for (k in listOf("app", "webview", "tela", "rede", "ramLivreMb", "poucaMemoria", "bateriaPercentual", "abertoHaSegundos")) ctx?.opt(k)?.let { put(k, it) } })
        enviar?.invoke(sistema, tipo, dados)
    }

    /** Tira o acumulado para a telemetria; null = medição desligada. */
    fun retirar(): ResumoLentidao? {
        val r = envio
        envio = ResumoLentidao(SystemClock.elapsedRealtime())
        return r.takeIf { regra() != null }
    }

    fun devolver(r: ResumoLentidao?) { if (r != null) envio = envio.devolver(r) }

    /** Desde que o app abriu, para o painel e as Configurações; null = desligada. */
    fun sessao(): ResumoLentidao? = sessao.takeIf { regra() != null }

    fun linhas(): List<String> {
        val r = sessao() ?: return emptyList()
        return listOfNotNull(
            r.aberturaApp?.let { "HubWeb: abriu em ${segundos(it)}" + if (r.travamentosApp > 0) "; travou ${r.travamentosApp} vez(es) (pior: ${segundos(r.piorTravamentoApp)})" else "" }
                ?: if (r.travamentosApp > 0) "HubWeb: travou ${r.travamentosApp} vez(es) (pior: ${segundos(r.piorTravamentoApp)})" else null,
        ) + r.encerramentos.map { "HubWeb foi fechado pelo Android: ${it.optString("motivo")} (${it.optString("em")})" } +
            r.sistemas.mapNotNull { (k, v) -> v.linha().ifEmpty { null }?.let { "$k: $it" } }
    }
}
