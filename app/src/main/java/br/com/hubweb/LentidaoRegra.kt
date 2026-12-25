package br.com.hubweb

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** Bloco `monitoramento.lentidao`: o que é lento e quando avisar. Limite 0 = conta no resumo, mas nunca é "lento". */
data class LentidaoConfig(
    val paginaMs: Long = 8_000, val chamadaMs: Long = 5_000, val travamentoMs: Long = 3_000, val aberturaAppMs: Long = 6_000,
    val encerramentos: Boolean = true, val eventos: Boolean = true, val repetirMinutos: Int = 30, val maximoPorHora: Int = 20,
    val ignorarChamadas: List<String> = emptyList(),
) {
    /** O que o script da página precisa saber. */
    fun paraScript(): JSONObject = JSONObject().put("paginaMs", paginaMs).put("chamadaMs", chamadaMs).put("travaMs", travamentoMs).put("ignorar", JSONArray(ignorarChamadas))

    companion object {
        fun parse(o: JSONObject?): LentidaoConfig? {
            if (o == null || !(o.opt("ativo") as? Boolean ?: true)) return null
            val p = LentidaoConfig()
            fun ms(k: String, padrao: Long, minimo: Long): Long {
                val s = if (o.isNull(k)) return padrao else o.optDouble(k, padrao / 1000.0)
                return if (s <= 0) 0 else (s * 1000).toLong().coerceIn(minimo, 600_000)
            }
            return LentidaoConfig(
                paginaMs = ms("paginaSegundos", p.paginaMs, 500), chamadaMs = ms("chamadaSegundos", p.chamadaMs, 200),
                travamentoMs = ms("travamentoSegundos", p.travamentoMs, 500), aberturaAppMs = ms("aberturaAppSegundos", p.aberturaAppMs, 500),
                encerramentos = o.optBoolean("encerramentos", true), eventos = o.optBoolean("eventos", true),
                repetirMinutos = o.optInt("repetirMinutos", p.repetirMinutos).coerceIn(0, 1440),
                maximoPorHora = o.optInt("maximoPorHora", p.maximoPorHora).coerceIn(1, 200),
                ignorarChamadas = o.optJSONArray("ignorarChamadas")?.let { a -> (0 until a.length()).map { a.optString(it).trim().lowercase() } }.orEmpty().filter { it.isNotEmpty() }.distinct().take(50),
            )
        }
    }
}

/** Onde o tempo de uma página foi gasto. */
enum class EtapaLenta(val chave: String, val texto: String) {
    REDE("rede", "rede"), SERVIDOR("servidor", "servidor"), ARQUIVOS("arquivos", "arquivos da página"), TELA("tela", "aparelho");

    companion object {
        /** A etapa que mais demorou; null se nenhuma foi medida. */
        fun maior(ms: LongArray): EtapaLenta? = entries.maxByOrNull { ms[it.ordinal] }?.takeIf { ms[it.ordinal] > 0 }
    }
}

/** O que foi medido em um sistema. */
class MedidasSistema {
    /** Alguma página abriu com a medição ligada (só para mostrar que ainda não há medida). */
    var abriu = false
    var paginas = 0; var paginasLentas = 0; var piorPagina = 0L
    val etapas = LongArray(EtapaLenta.entries.size)
    private val amostras = ArrayList<Long>()
    var chamadas = 0; var chamadasMs = 0L; var chamadasLentas = 0; var piorChamada = 0L
    var travamentos = 0; var piorTravamento = 0L
    /** Os scripts que o app põe no começo de cada documento: quantos mediram e quanto levaram. */
    var inicios = 0; var iniciosMs = 0.0; var piorInicio = 0.0

    fun inicio(ms: Double) { inicios++; iniciosMs += ms; piorInicio = maxOf(piorInicio, ms) }

    fun pagina(ms: Long, partes: LongArray, lenta: Boolean) {
        paginas++
        if (lenta) paginasLentas++
        piorPagina = maxOf(piorPagina, ms)
        partes.forEachIndexed { i, v -> etapas[i] += v }
        amostras += ms
        if (amostras.size > 300) amostras.removeAt(0)
    }

    fun travou(ms: Long) { travamentos++; piorTravamento = maxOf(piorTravamento, ms) }

    /** O tempo do meio: metade das páginas foi mais rápida que isto. */
    fun tipico(): Long? = amostras.sorted().let { if (it.isEmpty()) null else it[it.size / 2] }

    fun somar(o: MedidasSistema) {
        paginas += o.paginas; paginasLentas += o.paginasLentas; piorPagina = maxOf(piorPagina, o.piorPagina)
        o.etapas.forEachIndexed { i, v -> etapas[i] += v }
        amostras.addAll(0, o.amostras)
        while (amostras.size > 300) amostras.removeAt(0)
        chamadas += o.chamadas; chamadasMs += o.chamadasMs; chamadasLentas += o.chamadasLentas; piorChamada = maxOf(piorChamada, o.piorChamada)
        travamentos += o.travamentos; piorTravamento = maxOf(piorTravamento, o.piorTravamento)
        inicios += o.inicios; iniciosMs += o.iniciosMs; piorInicio = maxOf(piorInicio, o.piorInicio)
    }

    fun json(sistema: String): JSONObject {
        val nulo = JSONObject.NULL
        return JSONObject().put("sistema", sistema)
            .put("paginas", paginas).put("paginasLentas", paginasLentas).put("tipicoMs", tipico() ?: nulo).put("piorMs", if (paginas > 0) piorPagina else nulo)
            .put("etapaMaisLenta", EtapaLenta.maior(etapas)?.chave ?: nulo)
            .put("chamadas", chamadas).put("chamadasLentas", chamadasLentas).put("chamadaMediaMs", if (chamadas > 0) chamadasMs / chamadas else nulo).put("piorChamadaMs", if (chamadas > 0) piorChamada else nulo)
            .put("travamentos", travamentos).put("piorTravamentoMs", if (travamentos > 0) piorTravamento else nulo)
            .put("scriptsInicioMs", if (inicios > 0) decimos(iniciosMs / inicios) else nulo).put("scriptsInicioPiorMs", if (inicios > 0) decimos(piorInicio) else nulo)
    }

    private fun decimos(ms: Double) = Math.round(ms * 10) / 10.0

    /** Uma linha para as Configurações e o diagnóstico. */
    fun linha(): String = listOfNotNull(
        tipico()?.let { "páginas em ${segundos(it)} (pior: ${segundos(piorPagina)})" },
        if (paginasLentas > 0) "$paginasLentas de $paginas lentas" + (EtapaLenta.maior(etapas)?.let { ", mais tempo em: ${it.texto}" } ?: "") else null,
        if (chamadasLentas > 0) "$chamadasLentas de $chamadas chamadas lentas (pior: ${segundos(piorChamada)})" else null,
        if (travamentos > 0) "travou $travamentos vez(es) (pior: ${segundos(piorTravamento)})" else null,
        if (paginas > 0 && inicios > 0) "scripts do HubWeb: ${decimos(iniciosMs / inicios)} ms por documento (pior: ${decimos(piorInicio)} ms)" else null,
    ).joinToString("; ").ifEmpty { if (abriu && paginas == 0) "aberto, mas a página ainda não apareceu com a tela aberta" else "" }
}

fun segundos(ms: Long): String = String.format(Locale("pt", "BR"), "%.1f s", ms / 1000.0)

/** O acumulado de um período. */
class ResumoLentidao(val desde: Long) {
    val sistemas = LinkedHashMap<String, MedidasSistema>()
    var aberturaApp: Long? = null
    var travamentosApp = 0; var piorTravamentoApp = 0L
    val encerramentos = ArrayList<JSONObject>()

    fun de(sistema: String) = sistemas.getOrPut(sistema) { MedidasSistema() }

    fun travouApp(ms: Long) { travamentosApp++; piorTravamentoApp = maxOf(piorTravamentoApp, ms) }

    /** Soma o que não pôde ser enviado (mais antigo que este). */
    fun devolver(o: ResumoLentidao): ResumoLentidao {
        val r = ResumoLentidao(minOf(desde, o.desde))
        for (x in listOf(o, this)) {
            x.sistemas.forEach { (k, v) -> r.de(k).somar(v) }
            r.aberturaApp = x.aberturaApp ?: r.aberturaApp
            r.travamentosApp += x.travamentosApp; r.piorTravamentoApp = maxOf(r.piorTravamentoApp, x.piorTravamentoApp)
            r.encerramentos += x.encerramentos
        }
        while (r.encerramentos.size > 10) r.encerramentos.removeAt(0)
        return r
    }

    fun json(agora: Long): JSONObject = JSONObject().put("periodoSegundos", (agora - desde) / 1000)
        .put("sistemas", JSONArray(sistemas.map { (k, v) -> v.json(k) }))
        .put("app", JSONObject().put("aberturaMs", aberturaApp ?: JSONObject.NULL).put("travamentos", travamentosApp)
            .put("piorTravamentoMs", if (travamentosApp > 0) piorTravamentoApp else JSONObject.NULL).put("encerramentos", JSONArray(encerramentos)))
}

/** Segura os avisos repetidos: o mesmo problema volta só depois de `repetirMinutos`, e há um teto por hora. */
class FreioLentidao {
    private val ultimos = HashMap<String, Long>()
    private val omitidos = HashMap<String, Int>()
    private val enviados = ArrayDeque<Long>()

    /** null = não avisar; senão, quantos iguais foram omitidos desde o último aviso. */
    fun passa(chave: String, cfg: LentidaoConfig, agora: Long): Int? {
        while (enviados.isNotEmpty() && agora - enviados.first() >= 3_600_000) enviados.removeFirst()
        val antes = ultimos[chave]
        if ((antes != null && agora - antes < cfg.repetirMinutos * 60_000L) || enviados.size >= cfg.maximoPorHora) {
            if (omitidos.size > 500) omitidos.clear()
            omitidos[chave] = (omitidos[chave] ?: 0) + 1
            return null
        }
        if (ultimos.size > 500) ultimos.clear()
        ultimos[chave] = agora
        enviados.addLast(agora)
        return omitidos.remove(chave) ?: 0
    }
}
