package br.com.hubweb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Botão de acessibilidade: a chave por sistema, o padrão geral e a escolha do usuário. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AcessibilidadeTest {
    private fun item(chave: String, geral: String = "") = ConfigRepo.parseConfig(
        """{"sistemas":{$geral},"apps":[{"nome":"ERP","urlInicial":"https://erp.exemplo.com","zoom":110$chave}]}""",
    ).items.single()

    @Test fun chaves() {
        assertNull("sem a chave, sem botão", item("").acessibilidade)
        assertEquals(AcessibilidadeConfig(), item(""","acessibilidade":true""").acessibilidade)
        item(""","acessibilidade":{"escalaTexto":true,"escalaMaxima":150,"altoContraste":false,"alvoMinimoDp":10}""").acessibilidade!!.let {
            assertEquals(listOf(100, 115, 130, 150), it.escalas)
            assertFalse(it.altoContraste)
            assertEquals(32, it.alvoMinimoDp)
        }
        assertNull(item(""","acessibilidade":{"ativo":false}""").acessibilidade)
        assertNull("nada a oferecer", item(""","acessibilidade":{"escalaTexto":false,"altoContraste":false,"alvoMinimoDp":0}""").acessibilidade)
        val geral = "\"acessibilidade\":{\"alvoMinimoDp\":0}"
        assertEquals(0, item("", geral).acessibilidade!!.alvoMinimoDp)
        assertEquals("true no item: as opções do padrão", 0, item(""","acessibilidade":true""", geral).acessibilidade!!.alvoMinimoDp)
        assertNull("o item tira", item(""","acessibilidade":false""", geral).acessibilidade)
    }

    @Test fun escolhaFicaGuardadaERespeitaALista() {
        val p = Prefs(RuntimeEnvironment.getApplication())
        Acessibilidade.iniciar(p)
        val i = item(""","acessibilidade":true""")
        assertEquals(110, Acessibilidade.zoom(i))
        Acessibilidade.escolher(i, EscolhaAcesso(200, contraste = true, alvo = true))
        Acessibilidade.iniciar(p)
        assertEquals(220, Acessibilidade.zoom(i))
        assertEquals(48, Acessibilidade.paraScript(i).getInt("alvo"))
        val menos = item(""","acessibilidade":{"escalaMaxima":130,"altoContraste":false}""")
        assertEquals(EscolhaAcesso(130, contraste = false, alvo = true), Acessibilidade.de(menos))
        assertTrue("sem a chave, tudo normal", Acessibilidade.de(item("")).padrao)
        Acessibilidade.escolher(i, EscolhaAcesso())
        assertEquals("{}", p.acessibilidadeJson)
    }
}
