package br.com.hubweb

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RegistroUsoTest {
    @get:Rule val pasta = TemporaryFolder()

    private val s = 1000L
    private fun sessao(interacao: Long? = 0L, medeInteracao: Boolean = true, medeMovimento: Boolean = true) = Sessao(
        "a1", Janela("sistema", "WMS"), 1_000_000L, 0L, 60 * s, 30 * s, medeInteracao, medeMovimento, interacao, 0L,
    )
    private fun Sessao.dados() = json(true, null) { it.toString() }

    @Test fun ativo_paraDeContarDepoisDoLimite() {
        val x = sessao()
        x.avancar(200 * s)
        val j = x.dados()
        assertEquals(200, j.getInt("segundos"))
        assertEquals(60, j.getInt("segundosAtivos"))
        assertEquals(200, j.getInt("maiorPausa"))
        assertEquals(170, j.getInt("segundosParado")) // só os 30 s depois do último movimento
    }

    @Test fun interacoes_renovamOAtivo_semContarDuasVezes() {
        val x = sessao()
        x.interacao(10 * s, "toque"); x.interacao(20 * s, "digitacao", 5)
        x.avancar(30 * s)
        x.interacao(300 * s, "leitura"); x.movimento(300 * s)
        x.avancar(330 * s)
        val j = x.dados()
        assertEquals(330, j.getInt("segundos"))
        assertEquals(110, j.getInt("segundosAtivos")) // 0..80 e 300..330
        assertEquals(280, j.getInt("maiorPausa"))     // de 20 s a 300 s
        assertEquals(1, j.getInt("toques")); assertEquals(5, j.getInt("digitacoes")); assertEquals(1, j.getInt("leituras"))
        assertEquals(270, j.getInt("segundosParado"))
    }

    @Test fun appDoAparelho_soDuracao() {
        val x = sessao(medeInteracao = false, medeMovimento = false)
        x.avancar(90 * s)
        val j = x.dados()
        assertEquals(90, j.getInt("segundos"))
        assertTrue(j.isNull("segundosAtivos")); assertTrue(j.isNull("segundosParado")); assertTrue(j.isNull("toques"))
    }

    @Test fun diario_recuperaOInterrompido_eApagaSoOConfirmado() {
        val d = UsoDiario(pasta.root)
        d.fechar(JSONObject().put("id", "1").put("inicioMs", 100L).put("aberto", false))
        d.gravarAberto(JSONObject().put("id", "2").put("inicioMs", 200L).put("aberto", true).put("segundos", 40))
        // o app morreu: ao abrir de novo
        val d2 = UsoDiario(pasta.root)
        assertTrue(d2.recuperar())
        assertFalse(d2.recuperar())
        val p = d2.pendentes()
        assertEquals(listOf("1", "2"), p.map { it.getString("id") })
        assertEquals("interrompido", p[1].getString("motivo")); assertFalse(p[1].getBoolean("aberto")); assertEquals(40, p[1].getInt("segundos"))
        d2.confirmar(setOf("1"))
        assertEquals(listOf("2"), d2.pendentes().map { it.getString("id") })
        d2.podar(300L)
        assertEquals(0, d2.quantos())
    }

    @Test fun config_doJson() {
        assertNull(UsoConfig.parse(null))
        val c = UsoConfig.parse(JSONObject("""{"batimentoSegundos":1,"envioSegundos":5,"movimento":false,"url":null}"""))!!
        assertTrue(c.ativo); assertEquals(5, c.batimentoSegundos); assertEquals(30, c.envioSegundos); assertFalse(c.movimento); assertNull(c.url)
        val cfg = ConfigRepo.parseConfig(
            """{"uso":{"ociosoSegundos":120},"apps":[{"nome":"A","urlInicial":"https://a.com","uso":false},
               {"nome":"B","urlInicial":"https://b.com","uso":{"ociosoSegundos":600,"movimento":false}}]}""",
        )
        assertEquals(120, cfg.registroUso!!.ociosoSegundos)
        assertFalse(cfg.items[0].uso.ativo)
        assertEquals(600, cfg.items[1].uso.ociosoSegundos); assertEquals(false, cfg.items[1].uso.movimento)
    }
}
