package br.com.hubweb

import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HorarioTest {
    /** Dia/hora local (mês 1-12). 2026-12-01 é uma terça-feira. */
    private fun em(ano: Int, mes: Int, dia: Int, hora: Int, min: Int = 0): Long =
        Calendar.getInstance().apply { clear(); set(ano, mes - 1, dia, hora, min, 0) }.timeInMillis

    private val segunda = Calendar.MONDAY
    private val terca = Calendar.TUESDAY
    private val sexta = Calendar.FRIDAY

    @Test fun faixaDeHoras_inicioInclusivoFimExclusivo() {
        val h = Horario(null, null, emptySet(), 8 * 60, 18 * 60)
        assertFalse(h.vale(em(2026, 12, 1, 7, 59)))
        assertTrue(h.vale(em(2026, 12, 1, 8, 0)))
        assertTrue(h.vale(em(2026, 12, 1, 17, 59)))
        assertFalse(h.vale(em(2026, 12, 1, 18, 0)))
    }

    @Test fun atravessaMeiaNoite_madrugadaPertenceAoDiaAnterior() {
        // sexta 22:00 → 06:00 do sábado
        val h = Horario(null, null, setOf(sexta), 22 * 60, 6 * 60)
        assertTrue(h.vale(em(2026, 12, 4, 23, 0)))  // sexta à noite
        assertTrue(h.vale(em(2026, 12, 5, 3, 0)))   // sábado de madrugada (ainda é o turno de sexta)
        assertFalse(h.vale(em(2026, 12, 5, 23, 0))) // sábado à noite: não
        assertFalse(h.vale(em(2026, 12, 4, 3, 0)))  // sexta de madrugada: é o turno de quinta
        assertFalse(h.vale(em(2026, 12, 5, 7, 0)))
    }

    @Test fun dias_limitamAosDiasEscolhidos() {
        val h = Horario(null, null, setOf(segunda, terca), null, null)
        assertTrue(h.vale(em(2026, 11, 30, 12)))  // segunda
        assertTrue(h.vale(em(2026, 12, 1, 12)))   // terça
        assertFalse(h.vale(em(2026, 12, 2, 12)))  // quarta
    }

    @Test fun periodoDeDatas() {
        val h = Horario(em(2026, 12, 1, 0), em(2026, 12, 31, 18), emptySet(), null, null)
        assertFalse(h.vale(em(2026, 11, 30, 23, 59)))
        assertTrue(h.vale(em(2026, 12, 15, 12)))
        assertFalse(h.vale(em(2027, 1, 1, 0)))
    }

    @Test fun soInicio_e_soFim() {
        assertTrue(Horario(null, null, emptySet(), 9 * 60, null).vale(em(2026, 12, 1, 23)))
        assertFalse(Horario(null, null, emptySet(), 9 * 60, null).vale(em(2026, 12, 1, 8)))
        assertTrue(Horario(null, null, emptySet(), null, 9 * 60).vale(em(2026, 12, 1, 8)))
        assertFalse(Horario(null, null, emptySet(), null, 9 * 60).vale(em(2026, 12, 1, 9)))
    }

    @Test fun semLimites_sempreVale() {
        assertEquals(true, Horario(null, null, emptySet(), null, null).vale(em(2026, 12, 1, 3)))
    }
}
