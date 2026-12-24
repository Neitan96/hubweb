package br.com.hubweb

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar

/** Leitura do bloco `rotinas` e a regra de quando cada rotina está na hora de rodar. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RotinasTest {
    private fun rotinas(json: String) = LeitorLista.parseRotinas(JSONArray(json))

    private fun t(ano: Int, mes: Int, dia: Int, h: Int, m: Int, s: Int = 0): Long =
        Calendar.getInstance().apply { clear(); set(ano, mes - 1, dia, h, m, s) }.timeInMillis

    private fun rot(
        diario: List<Int> = emptyList(), dias: Set<Int> = emptySet(), em: List<Long> = emptyList(), cada: Int = 0,
        aoIniciar: Boolean = false, tol: Int = 15, ativo: Boolean = true, de: Long? = null, ate: Long? = null,
    ) = Rotina(Comando("r", "limparDados", null, null, null), ativo, diario, dias, em, cada, aoIniciar, de, ate, emptyList(), tol)

    @Test fun leitura_padroesELimites() {
        val r = rotinas("""[{"id":"a","tipo":"limparDados","diario":"23:30"}]""").single()
        assertEquals(listOf(23 * 60 + 30), r.diario); assertTrue(r.ativo); assertEquals(15, r.tolerarMinutos)
        assertFalse(r.somenteOcioso); assertEquals(60, r.ociosoSegundos); assertTrue(r.dias.isEmpty()); assertFalse(r.aoIniciar)
        val x = rotinas(
            """[{"id":"b","tipo":"ABRIRSISTEMA","sistema":"ERP","url":"https://erp.exemplo.com/x","alvo":"COL-1","diario":["18:30","08:00","08:00","25:00","x"],
                "dias":"seg-sex","em":["2026-12-25 08:00","lixo"],"cadaMinutos":99999,"aoIniciar":true,"tolerarMinutos":9999,
                "somenteOcioso":true,"ociosoSegundos":5,"ativo":false,"de":"2026-12-01","ate":"2026-12-31"}]""",
        ).single()
        assertEquals("abrirSistema", x.comando.tipo); assertEquals("ERP", x.comando.sistema); assertEquals("COL-1", x.comando.alvo)
        assertEquals(listOf(480, 1110), x.diario); assertEquals(setOf(2, 3, 4, 5, 6), x.dias)
        assertEquals(1, x.em.size); assertEquals(10_080, x.cadaMinutos); assertTrue(x.aoIniciar); assertEquals(1440, x.tolerarMinutos)
        assertTrue(x.somenteOcioso); assertEquals(5, x.ociosoSegundos); assertFalse(x.ativo)
        assertNotNull(x.de); assertNotNull(x.ate)
    }

    @Test fun leitura_ignoraInvalidas() {
        val l = rotinas(
            """[{"tipo":"limparDados","diario":"08:00"},{"id":"a","tipo":"voar","diario":"08:00"},{"id":"b","tipo":"limparDados"},
                {"id":"c","tipo":"limparDados","em":"nao-e-data"},{"id":"d","tipo":"voltarAoHub","cadaMinutos":30},
                {"id":"d","tipo":"voltarAoHub","cadaMinutos":60}]""",
        )
        assertEquals(listOf("d"), l.map { it.id })
        assertTrue(LeitorLista.parseRotinas(null).isEmpty())
    }

    @Test fun diario_rodaNoHorarioEDentroDaTolerancia() {
        val r = rot(diario = listOf(23 * 60 + 30))
        val vista = t(2026, 12, 1, 8, 0)
        val marca = t(2026, 12, 5, 23, 30)
        assertNull(Agenda.devida(r, marca - 60_000, vista, 0))                    // ainda não é a hora
        assertEquals(marca, Agenda.devida(r, marca + 5_000, vista, 0))             // na hora
        assertEquals(marca, Agenda.devida(r, marca + 14 * 60_000, vista, 0))       // atrasada, dentro da tolerância
        assertNull(Agenda.devida(r, marca + 16 * 60_000, vista, 0))                // passou da tolerância
        assertNull(Agenda.devida(r, marca + 5_000, vista, marca))                  // já executou essa
        assertNull(Agenda.devida(r.copyDe(ativo = false), marca + 5_000, vista, 0))
    }

    @Test fun diario_atravessaAMeiaNoiteEvaleDiasDaSemana() {
        val vista = t(2026, 12, 1, 8, 0)
        val r = rot(diario = listOf(23 * 60 + 55), tol = 30)
        assertEquals(t(2026, 12, 5, 23, 55), Agenda.devida(r, t(2026, 12, 6, 0, 10), vista, 0)) // 00:10 do dia seguinte
        // 5/12/2026 é sábado, 7/12 é segunda
        val soSegunda = rot(diario = listOf(9 * 60), dias = setOf(Calendar.MONDAY))
        assertNull(Agenda.devida(soSegunda, t(2026, 12, 5, 9, 1), vista, 0))
        assertEquals(t(2026, 12, 7, 9, 0), Agenda.devida(soSegunda, t(2026, 12, 7, 9, 1), vista, 0))
    }

    @Test fun naoRodaHorarioAnteriorAoPrimeiroEncontro() {
        val r = rot(diario = listOf(8 * 60))
        val vista = t(2026, 12, 5, 8, 5) // o aparelho só viu a rotina às 08:05
        assertNull(Agenda.devida(r, t(2026, 12, 5, 8, 6), vista, 0))
        assertNotNull(Agenda.devida(r, t(2026, 12, 6, 8, 1), vista, 0))
    }

    @Test fun dataFixa_rodaUmaVez() {
        val quando = t(2026, 12, 25, 8, 0)
        val r = rot(em = listOf(quando))
        val vista = t(2026, 12, 1, 8, 0)
        assertNull(Agenda.devida(r, quando - 1000, vista, 0))
        assertEquals(quando, Agenda.devida(r, quando + 1000, vista, 0))
        assertNull(Agenda.devida(r, quando + 1000, vista, quando)) // já rodou
        assertNull(Agenda.devida(r, quando + 3_600_000, vista, 0))  // perdeu a vez
    }

    @Test fun intervalo_contaDaUltimaExecucao() {
        val vista = t(2026, 12, 1, 8, 0)
        val r = rot(cada = 60)
        assertNull(Agenda.devida(r, vista + 59 * 60_000, vista, 0))
        assertEquals(vista + 60 * 60_000, Agenda.devida(r, vista + 60 * 60_000, vista, 0))
        val ult = vista + 60 * 60_000
        assertNull(Agenda.devida(r, ult + 59 * 60_000, vista, ult))
        assertNotNull(Agenda.devida(r, ult + 60 * 60_000, vista, ult))
        assertEquals(vista + 1000, Agenda.devida(rot(cada = 60, aoIniciar = true), vista + 1000, vista, 0)) // já na primeira vez
    }

    @Test fun periodoDeValidadeEProxima() {
        val vista = t(2026, 12, 1, 8, 0)
        val r = rot(diario = listOf(9 * 60), de = t(2026, 12, 10, 0, 0), ate = t(2026, 12, 12, 23, 59))
        assertNull(Agenda.devida(r, t(2026, 12, 5, 9, 1), vista, 0))   // ainda não começou
        assertNotNull(Agenda.devida(r, t(2026, 12, 11, 9, 1), vista, 0))
        assertNull(Agenda.devida(r, t(2026, 12, 13, 9, 1), vista, 0))  // acabou
        assertEquals(t(2026, 12, 11, 9, 0), Agenda.proxima(rot(diario = listOf(9 * 60)), t(2026, 12, 10, 9, 30), 0, vista))
        assertEquals(vista + 60 * 60_000, Agenda.proxima(rot(cada = 60), vista, 0, vista))
        assertNull(Agenda.proxima(rot(diario = listOf(9 * 60), ativo = false), vista, 0, vista))
    }

    private fun Rotina.copyDe(ativo: Boolean) = Rotina(comando, ativo, diario, dias, em, cadaMinutos, aoIniciar, de, ate, horarios, tolerarMinutos)
}
