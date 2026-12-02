package br.com.hubweb

import org.json.JSONObject

/**
 * Rotina programada da lista (`rotinas`): um comando (os mesmos tipos de `comandos`) que o aparelho executa sozinho, num
 * horário todo dia ([diario], com [dias] opcionais), numa data e hora fixas ([em]) ou de tempos em tempos ([cadaMinutos]).
 * Os três podem ser combinados na mesma rotina. [comando] leva `id`, `tipo`, `sistema`, `url` e `alvo`.
 */
class Rotina(
    val comando: Comando,
    val ativo: Boolean = true,
    /** Horários do dia, em minutos desde a meia-noite (ex.: 08:30 = 510). */
    val diario: List<Int> = emptyList(),
    /** Dias da semana do [diario] (Calendar: 1 = domingo ... 7 = sábado); vazio = todos. */
    val dias: Set<Int> = emptySet(),
    /** Instantes fixos (data e hora locais), cada um vale uma vez. */
    val em: List<Long> = emptyList(),
    /** Intervalo, em minutos, desde a última execução (0 = sem intervalo). */
    val cadaMinutos: Int = 0,
    /** Com [cadaMinutos]: executa já na primeira vez que o aparelho vê a rotina, em vez de esperar o primeiro intervalo. */
    val aoIniciar: Boolean = false,
    /** A rotina só vale entre estas datas (null = sem limite). */
    val de: Long? = null,
    val ate: Long? = null,
    /** Janelas (iguais às de `horarios` de um sistema) em que a rotina pode rodar; vazio = a qualquer hora. */
    val horarios: List<Horario> = emptyList(),
    /** Quanto tempo depois do horário marcado ainda executa (o app estava fechado ou o aparelho em uso); passou disso, perde a vez. */
    val tolerarMinutos: Int = 15,
    /** Espera o aparelho ficar [ociosoSegundos] sem toque antes de executar (dentro da tolerância). */
    val somenteOcioso: Boolean = false,
    val ociosoSegundos: Int = 60,
) {
    val id: String get() = comando.id
}

/** O que o aparelho lembra de cada rotina: quando a viu pela primeira vez e até que instante já executou. */
class RotinaEstado(val vista: Long, val ultima: Long)

object Agenda {
    /**
     * A rotina está na hora de rodar? Devolve o instante marcado (ou "agora", no intervalo) que será executado, ou null.
     * Horários que já passaram antes de o aparelho ver a rotina, ou além da tolerância, não valem.
     */
    fun devida(r: Rotina, agora: Long, vista: Long, ultima: Long): Long? {
        if (!r.ativo) return null
        if (r.de != null && agora < r.de) return null
        if (r.ate != null && agora > r.ate) return null
        if (r.horarios.isNotEmpty() && r.horarios.none { it.vale(agora) }) return null
        val tol = r.tolerarMinutos * 60_000L
        var melhor: Long? = null
        fun candidato(ocorrencia: Long) {
            if (ocorrencia > agora || agora - ocorrencia > tol || ocorrencia <= ultima || ocorrencia < vista) return
            if (melhor == null || ocorrencia > melhor!!) melhor = ocorrencia
        }
        r.em.forEach(::candidato)
        if (r.diario.isNotEmpty()) {
            val voltar = r.tolerarMinutos / 1440 + 1 // a tolerância pode atravessar a meia-noite
            for (d in 0..voltar) {
                val dia = java.util.Calendar.getInstance().apply {
                    timeInMillis = agora
                    add(java.util.Calendar.DAY_OF_YEAR, -d)
                    set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
                    set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
                }
                if (r.dias.isNotEmpty() && dia.get(java.util.Calendar.DAY_OF_WEEK) !in r.dias) continue
                for (m in r.diario) candidato(dia.timeInMillis + m * 60_000L)
            }
        }
        if (r.cadaMinutos > 0) {
            val primeira = ultima == 0L
            val vence = if (primeira) r.aoIniciar || agora - vista >= r.cadaMinutos * 60_000L else agora - ultima >= r.cadaMinutos * 60_000L
            if (vence && (melhor == null || agora > melhor!!)) melhor = agora
        }
        return melhor
    }

    /**
     * Próxima vez em que a rotina deve rodar a partir de [agora] (para a telemetria); null se não há nenhuma
     * (desativada, só horários passados ou fora das datas). Não considera `horarios`, `somenteOcioso` nem a tolerância.
     */
    fun proxima(r: Rotina, agora: Long, ultima: Long, vista: Long): Long? {
        if (!r.ativo) return null
        val candidatos = ArrayList<Long>()
        r.em.filter { it > agora }.forEach { candidatos += it }
        if (r.diario.isNotEmpty()) {
            for (d in 0..7) {
                val dia = java.util.Calendar.getInstance().apply {
                    timeInMillis = agora
                    add(java.util.Calendar.DAY_OF_YEAR, d)
                    set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
                    set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
                }
                if (r.dias.isNotEmpty() && dia.get(java.util.Calendar.DAY_OF_WEEK) !in r.dias) continue
                for (m in r.diario) (dia.timeInMillis + m * 60_000L).takeIf { it > agora }?.let { candidatos += it }
            }
        }
        if (r.cadaMinutos > 0) candidatos += maxOf(agora, (if (ultima > 0) ultima else vista) + r.cadaMinutos * 60_000L)
        return candidatos.filter { (r.de == null || it >= r.de) && (r.ate == null || it <= r.ate) }.minOrNull()
    }
}

/** Guarda no aparelho (Prefs) o [RotinaEstado] de cada rotina, por `id`. */
class RotinasEstado(private val prefs: Prefs) {
    private fun ler(): JSONObject = runCatching { JSONObject(prefs.rotinasEstado) }.getOrDefault(JSONObject())

    /** O estado da rotina; na primeira vez, anota que ela foi vista agora. */
    fun estado(id: String, agora: Long): RotinaEstado {
        val j = ler()
        val o = j.optJSONObject(id)
        if (o == null) {
            j.put(id, JSONObject().put("vista", agora).put("ultima", 0L))
            prefs.rotinasEstado = j.toString()
            return RotinaEstado(agora, 0L)
        }
        return RotinaEstado(o.optLong("vista", agora), o.optLong("ultima", 0L))
    }

    fun executou(id: String, instante: Long, agora: Long) {
        val j = ler()
        val vista = j.optJSONObject(id)?.optLong("vista", agora) ?: agora
        j.put(id, JSONObject().put("vista", vista).put("ultima", instante))
        prefs.rotinasEstado = j.toString()
    }

    /** Esquece as rotinas que saíram da lista. */
    fun podar(ids: Set<String>) {
        val j = ler()
        val sobra = j.keys().asSequence().filter { it !in ids }.toList()
        if (sobra.isEmpty()) return
        sobra.forEach { j.remove(it) }
        prefs.rotinasEstado = j.toString()
    }
}
