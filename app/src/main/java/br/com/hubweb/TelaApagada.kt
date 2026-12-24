package br.com.hubweb

import java.util.Calendar
import org.json.JSONObject

/** Se o aparelho fica acordado com a tela apagada, ou por que não. */
enum class Vigilia(val nome: String) {
    ATIVA("ativa"),
    /** Fora de todas as janelas de `telaApagadaHorarios`. */
    HORARIO("horario"),
    /** Abaixo de `telaApagadaBateriaMinima`. */
    BATERIA("bateria"),
}

/** Quando `gerencia.localizar.telaApagada` vale. Quem aplica é o [ServicoGerencia]. */
class RegrasTelaApagada(
    /** Vazia = o dia todo. */
    val horarios: List<Horario>,
    /** No carregador, vale a qualquer hora e com qualquer bateria. */
    val noCarregador: Boolean,
    /** Percentual; 0 = não olha a bateria. */
    val bateriaMinima: Int,
) {
    private fun noHorario(agora: Long) = horarios.isEmpty() || horarios.any { it.vale(agora) }

    /** [nivel] null = o Android não informou: não dá para dizer que está baixa. */
    fun estado(agora: Long, nivel: Int?, noCarregadorAgora: Boolean): Vigilia = when {
        noCarregador && noCarregadorAgora -> Vigilia.ATIVA
        nivel != null && nivel < bateriaMinima -> Vigilia.BATERIA
        !noHorario(agora) -> Vigilia.HORARIO
        else -> Vigilia.ATIVA
    }

    /** Quando as janelas começam ou deixam de valer, olhando 8 dias à frente; null = nada muda nesse tempo. */
    fun proximaMudanca(agora: Long): Long? {
        if (horarios.isEmpty()) return null
        val limites = sortedSetOf<Long>()
        for (dia in 0..8) for (minuto in horarios.flatMap { listOf(0, it.inicioMin, it.fimMin) }.filterNotNull().distinct()) {
            limites += Calendar.getInstance().apply {
                timeInMillis = agora
                add(Calendar.DAY_OF_YEAR, dia)
                set(Calendar.HOUR_OF_DAY, minuto / 60); set(Calendar.MINUTE, minuto % 60); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }.timeInMillis
        }
        horarios.forEach { h -> h.de?.let { limites += it }; h.ate?.let { limites += it + 1 } }
        val hoje = noHorario(agora)
        return limites.firstOrNull { it > agora && it - agora <= OITO_DIAS && noHorario(it) != hoje }
    }

    companion object {
        private const val OITO_DIAS = 8 * 86_400_000L
        const val BATERIA_PADRAO = 15

        fun parse(o: JSONObject?) = RegrasTelaApagada(
            horarios = LeitorLista.parseHorarios(o?.opt("telaApagadaHorarios")),
            noCarregador = o == null || o.isNull("telaApagadaNoCarregador") || o.optBoolean("telaApagadaNoCarregador", true),
            bateriaMinima = (o?.optInt("telaApagadaBateriaMinima", BATERIA_PADRAO) ?: BATERIA_PADRAO).coerceIn(0, 90),
        )
    }
}
