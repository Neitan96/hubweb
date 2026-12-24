package br.com.hubweb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Resposta da telemetria: o que o servidor avisa que mudou, a busca periódica e os comandos que vêm nela. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RespostaTelemetriaTest {
    private fun tel(extra: String = "") = ConfigRepo.parseConfig(
        """{"monitoramento":{"telemetria":{"url":"https://x.exemplo.com/t"$extra}},"sistemas":{"itens":[]},"apps":[{"nome":"ERP","urlInicial":"https://erp.exemplo.com"}]}""",
    ).telemetria!!

    private fun estado(): EstadoResposta { var guardado = ""; return EstadoResposta({ guardado }) { guardado = it } }

    @Test fun padroes() {
        val r = tel().resposta
        assertTrue("sem o bloco, já olha a resposta", r.ativo)
        assertEquals(BuscaPeriodica.SEM_VALORES, r.periodica)
        assertFalse("comandos só com a chave", r.permite("mensagem"))
    }

    @Test fun leAsChaves() {
        val r = tel(""","resposta":{"ativo":false,"periodica":"Nunca","espalharSegundos":9999,"comandos":true}""").resposta
        assertFalse(r.ativo)
        assertEquals(BuscaPeriodica.NUNCA, r.periodica)
        assertEquals(600, r.espalharSegundos)
        assertTrue(r.permite("mensagem"))
        assertFalse("mexe na configuração: só citado", r.permite("voltarConfiguracao"))
        val so = tel(""","resposta":{"comandos":["mensagem","voltarConfiguracao"]}""").resposta
        assertTrue(so.permite("voltarConfiguracao"))
        assertFalse(so.permite("limparDados"))
        assertFalse(tel(""","resposta":{"comandos":[]}""").resposta.permite("mensagem"))
        assertEquals(BuscaPeriodica.SEM_VALORES, tel(""","resposta":{"periodica":"outra"}""").resposta.periodica)
    }

    @Test fun leOCorpo() {
        val r = RespostaLida.ler("""{"atualizadoEm":{"lista":"2026-12-23T10:15:00Z","dicas":7,"notificacoes":null,"app":"","outro":"x","comandos":{"a":1}},
            "comandos":[{"id":"c1","tipo":"mensagem","texto":"Oi"},{"tipo":"mensagem","texto":"sem id"},{"id":"c2","tipo":"naoExiste"}]}""")
        assertEquals(mapOf(ItemAvisado.LISTA to "2026-12-23T10:15:00Z", ItemAvisado.DICAS to "7"), r.valores)
        assertEquals(listOf("c1"), r.comandos.map { it.id })
        for (t in listOf("", "ok", "[]", "{\"ok\":true}", "{\"atualizadoEm\":\"hoje\"}", "<html>")) {
            assertTrue(t, RespostaLida.ler(t).let { it.valores.isEmpty() && it.comandos.isEmpty() })
        }
    }

    @Test fun guardaOAtendido() {
        val e = estado()
        assertNull(e.atendido(ItemAvisado.LISTA))
        e.recebeu(setOf(ItemAvisado.LISTA), 1_000)
        assertNull("receber não é atender", e.atendido(ItemAvisado.LISTA))
        e.atendeu(ItemAvisado.LISTA, "v1")
        e.recebeu(setOf(ItemAvisado.LISTA), 2_000)
        assertEquals("v1", e.atendido(ItemAvisado.LISTA))
        assertNull(e.atendido(ItemAvisado.DICAS))
    }

    /** Do aviso até o "atendido" que segue na telemetria seguinte, com a versão do app. */
    @Test fun avisoDaVersaoSoContaQuandoAConsultaDaCerto() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val prefs = Prefs(ctx)
        val repo = ConfigRepo(ctx, prefs)
        assertNull(repo.salvarLocal("""{"monitoramento":{"telemetria":{"url":"https://x.exemplo.com/t","resposta":{"espalharSegundos":0}}},"apps":[{"nome":"ERP","urlInicial":"https://erp.exemplo.com"}]}"""))
        repo.loadCache()
        val app = ItemAvisado.APP
        var aceita = true
        val fins = mutableListOf<(Boolean) -> Unit>()
        val resposta = RespostaTelemetria(prefs, repo, object : RespostaTelemetria.Acoes {
            override fun buscar(item: ItemAvisado, fim: (Boolean) -> Unit): Boolean { assertEquals(app, item); if (aceita) fins += fim; return aceita }
            override fun executar(comandos: List<Comando>, permite: (String) -> Boolean) = Unit
        })
        fun chega(v: String) {
            resposta.chegou("""{"atualizadoEm":{"app":"$v"}}""")
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
        }
        fun atendido() = Prefs(ctx).respostaTelemetria.atendido(app)

        aceita = false
        chega("v1")
        assertNull("consulta recusada (menos de 5 minutos): tenta na próxima", atendido())
        aceita = true
        chega("v1")
        assertEquals(1, fins.size)
        assertNull("consulta em andamento", atendido())
        fins[0](false)
        assertNull("consulta falhou", atendido())
        chega("v1")
        fins[1](true)
        assertEquals("v1", atendido())
        chega("v1")
        assertEquals("o mesmo valor não consulta de novo", 2, fins.size)
        chega("v2")
        assertEquals(3, fins.size)
    }

    @Test fun quandoAPeriodicaPara() {
        val e = estado()
        val t0 = 10_000_000L
        val padrao = tel()
        val lista = ItemAvisado.LISTA
        assertFalse("nada veio: como sempre", e.suspensa(lista, padrao, t0))
        e.recebeu(setOf(lista), t0)
        assertTrue(e.suspensa(lista, padrao, t0 + 60_000))
        assertFalse("só o item que veio", e.suspensa(ItemAvisado.DICAS, padrao, t0 + 60_000))
        assertFalse("parou de vir: volta", e.suspensa(lista, padrao, t0 + 300_000))
        assertTrue("três envios de tolerância", e.suspensa(lista, tel(""","frequenciaSegundos":600"""), t0 + 1_700_000))
        assertFalse("relógio voltou", e.suspensa(lista, padrao, t0 - 1))
        assertFalse(e.suspensa(lista, tel(""","resposta":{"periodica":"sempre"}"""), t0 + 1))
        assertFalse(e.suspensa(lista, tel(""","resposta":{"ativo":false}"""), t0 + 1))
        assertTrue(e.suspensa(ItemAvisado.DICAS, tel(""","resposta":{"periodica":"nunca"}"""), t0))
        assertFalse("sem telemetria", e.suspensa(lista, null, t0))
    }

    @Test fun chavesConhecidas() {
        val cfg = ConfigRepo.parseConfig(
            """{"monitoramento":{"telemetria":{"url":"https://x.exemplo.com/t","resposta":{"ativo":true,"periodica":"nunca","espalharSegundos":5,"comandos":["mensagem"],"errada":1}}},"apps":[{"nome":"ERP","urlInicial":"https://erp.exemplo.com"}]}""",
        )
        assertEquals(1, cfg.chavesDesconhecidas.size)
        assertTrue(cfg.chavesDesconhecidas.single().contains("errada"))
    }
}
