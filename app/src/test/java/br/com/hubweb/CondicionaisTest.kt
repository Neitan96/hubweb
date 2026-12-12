package br.com.hubweb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Expressões e condições das notificações. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CondicionaisTest {
    private val valores = mapOf("bateria" to "15", "carregando" to "false", "ssid" to "Loja 01", "usuario" to "", "hora" to "18:05")
    private val variavel = { n: String -> valores.keys.firstOrNull { it.equals(n, true) } }

    private fun vale(e: String) = Expressao.compilar(e, variavel).verdadeira { n, _ -> valores.getValue(n) }

    @Test fun expressoes() {
        for (e in listOf(
            "bateria < 20 && !carregando", "bateria < 20 e nao carregando", "{bateria} >= 15", "ssid contem 'loja'",
            "ssid == \"loja 01\"", "bateria + 10 == 25", "bateria * 2 > 20 + 5", "-bateria < 0", "usuario == ''",
            "hora >= '17:50'", "false || (true && bateria != 20)", "{usuario:ERP|x} == ''",
        )) assertTrue(e, vale(e))
        for (e in listOf("bateria > 20", "carregando", "usuario < 5", "usuario >= 0", "bateria / 0 > 1", "ssid contem ''")) assertFalse(e, vale(e))
    }

    @Test fun expressaoInvalida() {
        for (e in listOf("", "bateria <", "naoExiste > 1", "(bateria > 1", "bateria > 1 2", "bateria # 2")) {
            assertTrue(e, runCatching { Expressao.compilar(e, variavel) }.exceptionOrNull() is IllegalArgumentException)
        }
    }

    @Test fun respostaDoServidor_separaAsCondicionais() {
        val r = NotificacoesParser.parse(
            """{"popups":[{"id":"a","quando":"bateria < 20","titulo":"Bateria {bateria}%"},
                          {"id":"b","quando":"nada > 1","titulo":"x"},
                          {"id":"d","ate":"carregando","titulo":"sem quando"},
                          {"id":"e","titulo":"comum"}],
                "alertas":[{"id":"c","quando":"bateria < 20","mensagem":"m"}]}""",
        )
        assertEquals(listOf("e"), r.popups.map { it.id })
        assertTrue(r.alertas.isEmpty())
        assertEquals(listOf("cond:a", "cond:c"), r.condicionais.map { it.chave })
        assertEquals(2, r.erros.size)
        val popup = r.condicionais[0].montar { it.replace("{bateria}", "15") }.popups.single()
        assertEquals("cond:a", popup.id)
        assertEquals("Bateria 15%", popup.titulo)
        assertEquals(0, r.condicionais[1].montar { it }.alertas.single().duracaoSegundos)
    }

    @Test fun estado_duraRepeteEEncerra() {
        val e = EstadoCondicional()
        assertFalse(e.avaliar(0, true, null, 10_000))
        assertTrue(e.avaliar(10_000, true, null, 10_000))
        assertTrue(e.deveMostrar(10_000, 60_000))
        e.mostrar()
        assertFalse(e.deveMostrar(20_000, 60_000))
        e.fechar(20_000)
        assertFalse(e.deveMostrar(79_000, 60_000))
        assertTrue(e.deveMostrar(80_000, 60_000))
        assertFalse(e.deveMostrar(80_000, 0))
        assertFalse(e.avaliar(90_000, false, null, 10_000))
        assertTrue(e.avaliar(100_000, true, null, 0))
        assertTrue(e.deveMostrar(100_000, 0))
    }

    @Test fun estado_comAte_temFolga() {
        val e = EstadoCondicional()
        assertTrue(e.avaliar(0, true, false, 0))
        assertTrue(e.avaliar(1, false, false, 0))
        assertFalse(e.avaliar(2, false, true, 0))
        assertFalse(e.avaliar(3, true, true, 0))
    }
}
