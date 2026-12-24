package br.com.hubweb

import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import kotlin.random.Random

/** O que o servidor pode avisar que mudou, na resposta da telemetria (`atualizadoEm`). */
enum class ItemAvisado(val chave: String) {
    LISTA("lista"), DICAS("dicas"), NOTIFICACOES("notificacoes"), COMANDOS("comandos"), APP("app")
}

/** O que fazer com as buscas periódicas (`telemetria.resposta.periodica`). */
enum class BuscaPeriodica(val chave: String) {
    SEMPRE("sempre"),
    /** Só enquanto a telemetria não trouxer o valor do item. */
    SEM_VALORES("semValores"),
    NUNCA("nunca"),
}

/** Bloco `monitoramento.telemetria.resposta`: o que o app faz com o que o servidor responde à telemetria. */
class RespostaConfig(
    val ativo: Boolean = true,
    val periodica: BuscaPeriodica = BuscaPeriodica.SEM_VALORES,
    val espalharSegundos: Int = 10,
    /** Aceita comandos na própria resposta. */
    val comandos: Boolean = false,
    /** Só estes tipos; null = todos, menos os que mexem na configuração ou nas travas ([Comando.SO_ADMINISTRADOR]). */
    val tipos: Set<String>? = null,
) {
    fun permite(tipo: String) = comandos && (tipos?.any { it.equals(tipo, true) } ?: (tipo !in Comando.SO_ADMINISTRADOR))

    companion object {
        fun ler(o: JSONObject?): RespostaConfig {
            if (o == null) return RespostaConfig()
            val c = o.opt("comandos")
            val tipos = (c as? JSONArray)?.let { a -> (0 until a.length()).map { a.optString(it).trim() }.filter { it.isNotEmpty() }.toSet() }
            return RespostaConfig(
                ativo = o.isNull("ativo") || o.optBoolean("ativo", true),
                periodica = BuscaPeriodica.entries.firstOrNull { it.chave.equals(o.optString("periodica").trim(), true) } ?: BuscaPeriodica.SEM_VALORES,
                espalharSegundos = o.optInt("espalharSegundos", 10).coerceIn(0, 600),
                comandos = c == true || !tipos.isNullOrEmpty(),
                tipos = tipos,
            )
        }
    }
}

/** A resposta lida: o valor de cada item (data, número ou hash, tanto faz) e os comandos que vieram junto. */
class RespostaLida(val valores: Map<ItemAvisado, String>, val comandos: List<Comando>) {
    companion object {
        const val MAX_BYTES = 262_144
        private const val MAX_COMANDOS = 20

        /** Corpo vazio, que não é JSON ou sem as chaves conhecidas = nada. */
        fun ler(texto: String): RespostaLida {
            val o = runCatching { JSONObject(texto) }.getOrNull() ?: return RespostaLida(emptyMap(), emptyList())
            val em = o.optJSONObject("atualizadoEm")
            val valores = LinkedHashMap<ItemAvisado, String>()
            if (em != null) for (i in ItemAvisado.entries) {
                val v = em.opt(i.chave)
                if (v is String || v is Number) v.toString().trim().take(200).takeIf { it.isNotEmpty() }?.let { valores[i] = it }
            }
            return RespostaLida(valores, LeitorLista.parseComandos(o.opt("comandos")).take(MAX_COMANDOS))
        }
    }
}

/** O que já foi atendido e quando cada item veio pela última vez; guardado no aparelho. */
class EstadoResposta(private val ler: () -> String, private val gravar: (String) -> Unit) {
    private fun tudo() = runCatching { JSONObject(ler()) }.getOrDefault(JSONObject())

    /** O último valor que o aparelho conseguiu buscar; null = nunca. */
    fun atendido(i: ItemAvisado): String? = tudo().optJSONObject(i.chave)?.optString("valor")?.takeIf { it.isNotEmpty() }

    fun recebeu(itens: Set<ItemAvisado>, agora: Long) = mudar(itens) { it.put("em", agora) }
    fun atendeu(i: ItemAvisado, valor: String) = mudar(setOf(i)) { it.put("valor", valor) }

    private fun mudar(itens: Set<ItemAvisado>, f: (JSONObject) -> Unit) {
        if (itens.isEmpty()) return
        val t = tudo()
        for (i in itens) t.put(i.chave, (t.optJSONObject(i.chave) ?: JSONObject()).also(f))
        gravar(t.toString())
    }

    /** O servidor mandou este item há pouco (três envios de tolerância, no mínimo 5 minutos)? */
    fun recebendo(i: ItemAvisado, frequenciaSegundos: Int, agora: Long): Boolean {
        val em = tudo().optJSONObject(i.chave)?.optLong("em") ?: 0L
        return em > 0 && agora - em in 0 until maxOf(300_000L, frequenciaSegundos * 3_000L)
    }

    /** A busca periódica deste item fica parada agora? */
    fun suspensa(i: ItemAvisado, cfg: TelemetriaConfig?, agora: Long): Boolean {
        val r = cfg?.resposta ?: return false
        return when (r.periodica) {
            BuscaPeriodica.NUNCA -> true
            BuscaPeriodica.SEMPRE -> false
            BuscaPeriodica.SEM_VALORES -> r.ativo && recebendo(i, cfg.frequenciaSegundos, agora)
        }
    }
}

/**
 * Aplica a resposta da telemetria: busca só o que tem valor diferente do último atendido e executa os comandos, se a lista
 * deixar. Um valor só conta como atendido quando a busca dá certo; se falhar, a próxima telemetria tenta de novo.
 * Tudo na thread principal.
 */
class RespostaTelemetria(private val prefs: Prefs, private val repo: ConfigRepo, private val acoes: Acoes) {
    /** Cada busca devolve false se não começou, e no fim diz se deu certo. */
    interface Acoes {
        fun buscar(item: ItemAvisado, fim: (Boolean) -> Unit): Boolean
        fun executar(comandos: List<Comando>, permite: (String) -> Boolean)
    }

    private val handler = Handler(Looper.getMainLooper())
    private val estado = prefs.respostaTelemetria
    private val desde = HashMap<ItemAvisado, Long>() // buscas em andamento
    private val ultimo = HashMap<ItemAvisado, String>()

    fun suspensa(i: ItemAvisado) = estado.suspensa(i, repo.telemetria, System.currentTimeMillis())

    fun chegou(texto: String) {
        val cfg = repo.telemetria?.resposta?.takeIf { it.ativo } ?: return
        val r = RespostaLida.ler(texto)
        val agora = System.currentTimeMillis()
        estado.recebeu(r.valores.keys, agora)
        ultimo.putAll(r.valores)
        // O servidor confirmou que a lista daqui é a atual: conta para o prazo de `semListaHoras`.
        r.valores[ItemAvisado.LISTA]?.let { if (it == estado.atendido(ItemAvisado.LISTA)) prefs.listaConfirmadaEm = Relogio.agora() }
        desde.values.removeAll { agora - it !in 0 until PRESA_MS }
        val mudou = r.valores.filter { (i, v) -> estado.atendido(i) != v && i !in desde }.keys
        // Os comandos vêm dentro da lista: uma busca só atende os dois.
        if (LISTA_E_COMANDOS.any { it in mudou } && LISTA_E_COMANDOS.none { it in desde }) buscar(ItemAvisado.LISTA, LISTA_E_COMANDOS.filter { it in r.valores }, cfg)
        for (i in mudou - LISTA_E_COMANDOS) buscar(i, listOf(i), cfg)
        if (r.comandos.isNotEmpty()) acoes.executar(r.comandos, cfg::permite) // por último: um deles pode reiniciar o app
    }

    private fun buscar(item: ItemAvisado, atende: List<ItemAvisado>, cfg: RespostaConfig) {
        for (i in atende) desde[i] = System.currentTimeMillis()
        handler.postDelayed({
            val valores = atende.mapNotNull { i -> ultimo[i]?.let { i to it } }
            val comecou = acoes.buscar(item) { ok ->
                atende.forEach { desde.remove(it) }
                if (ok) {
                    valores.forEach { (i, v) -> estado.atendeu(i, v) }
                    AppLog.historico("resposta da telemetria → ${valores.joinToString { it.first.chave }}: atualizado")
                }
            }
            if (!comecou) atende.forEach { desde.remove(it) }
        }, if (cfg.espalharSegundos > 0) Random.nextLong(cfg.espalharSegundos * 1000L + 1) else 0L)
    }

    companion object {
        private val LISTA_E_COMANDOS = listOf(ItemAvisado.LISTA, ItemAvisado.COMANDOS)
        /** Busca que nunca avisou o fim (mais que o maior sorteio de `espalharSegundos`). */
        private const val PRESA_MS = 25 * 60_000L

        /**
         * A resposta de um envio com o app fechado: o valor novo da lista, se é caso de buscá-la; null = não. O resto (e os
         * comandos) espera o app abrir, porque precisa da tela.
         */
        fun listaNova(texto: String, prefs: Prefs, cfg: RespostaConfig): String? {
            if (!cfg.ativo) return null
            val v = RespostaLida.ler(texto).valores[ItemAvisado.LISTA] ?: return null
            if (v != prefs.respostaTelemetria.atendido(ItemAvisado.LISTA)) return v
            prefs.listaConfirmadaEm = Relogio.agora()
            return null
        }
    }
}
