package br.com.hubweb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Leitura da lista (JSON) → Config. Robolectric só fornece o org.json e o Uri do Android. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ConfigParseTest {
    private fun app(extra: String = "") =
        """{"nome":"ERP","urlInicial":"https://erp.exemplo.com/login"${if (extra.isEmpty()) "" else ",$extra"}}"""

    private fun lista(raiz: String = "", app: String = app()) =
        ConfigRepo.parseConfig("""{${if (raiz.isEmpty()) "" else "$raiz,"}"apps":[$app]}""")

    @Test fun listaSimples_eArrayDireto() {
        assertEquals(1, lista().items.size)
        assertEquals(1, ConfigRepo.parseConfig("[${app()}]").items.size)
    }

    @Test fun itensSemNomeOuUrl_saoIgnorados() {
        val c = ConfigRepo.parseConfig("""{"apps":[{"nome":"","urlInicial":"https://a.com"},{"nome":"x"},${app()}]}""")
        assertEquals(1, c.items.size)
    }

    @Test fun urlPermitida_padraoEoHostDaUrlInicial() {
        val i = lista().items[0]
        assertEquals(listOf("erp.exemplo.com/*"), i.urlPermitida)
    }

    @Test fun desativado_remover_e_mensagem() {
        val c = lista("\"desativado\":true,\"mensagemDesativado\":\"  Aparelho devolvido  \",\"remover\":true,\"removerSerial\":\"ABC\"")
        assertTrue(c.desativado)
        assertTrue(c.remover)
        assertEquals("Aparelho devolvido", c.mensagemDesativado)
        assertEquals("ABC", c.removerSerial)
        val padrao = lista()
        assertFalse(padrao.desativado)
        assertFalse(padrao.remover)
        assertNull(padrao.mensagemDesativado)
    }

    @Test fun desativarSemListaHoras_limitado() {
        assertEquals(48, lista("\"desativarSemListaHoras\":48").desativarSemListaHoras)
        assertEquals(0, lista("\"desativarSemListaHoras\":-5").desativarSemListaHoras)
        assertNull(lista().desativarSemListaHoras)
    }

    @Test fun nomeDispositivo() {
        assertEquals("COLETOR-07", lista("\"nomeDispositivo\":\" COLETOR-07 \"").nomeDispositivo)
        assertNull(lista("\"nomeDispositivo\":\"  \"").nomeDispositivo)
    }

    @Test fun horarios_dias_e_horas() {
        val i = lista(app = app("\"horarios\":{\"dias\":\"seg-sex\",\"horaInicio\":\"08:00\",\"horaFim\":\"18:00\"}")).items[0]
        assertEquals(1, i.horarios.size)
        val h = i.horarios[0]
        assertEquals(480, h.inicioMin)
        assertEquals(1080, h.fimMin)
        assertEquals(setOf(2, 3, 4, 5, 6), h.dias) // Calendar: segunda..sexta
    }

    @Test fun horarios_dias_numerados_1_e_segunda_7_e_domingo() {
        val h = lista(app = app("\"horarios\":[{\"dias\":[1,7]}]")).items[0].horarios[0]
        assertEquals(setOf(2, 1), h.dias)
    }

    @Test fun horarios_janelaSemLimiteValido_eIgnorada() {
        val i = lista(app = app("\"horarios\":[{\"horaInicio\":\"abc\"}]")).items[0]
        assertTrue(i.horarios.isEmpty())
        assertTrue(i.disponivel(0))
    }

    @Test fun pin_textoViraHash_eHashEhAceito() {
        assertEquals(sha256Hex("1234"), lista(app = app("\"pin\":\"1234\"")).items[0].pinSha256)
        val hash = sha256Hex("9999")
        assertEquals(hash, lista(app = app("\"pinSha256\":\"$hash\",\"pinValidadeMinutos\":10")).items[0].pinSha256)
        assertEquals(10, lista(app = app("\"pinSha256\":\"$hash\",\"pinValidadeMinutos\":10")).items[0].pinValidadeMin)
        assertNull(lista().items[0].pinSha256)
    }

    @Test fun comandos_validos_semDuplicadosNemTiposDesconhecidos() {
        val c = lista(
            "\"comandos\":[{\"id\":\"c1\",\"tipo\":\"reiniciarApp\"},{\"id\":\"c1\",\"tipo\":\"voltarAoHub\"}," +
                "{\"id\":\"c2\",\"tipo\":\"formatarTudo\"},{\"tipo\":\"limparDados\"}," +
                "{\"id\":\"c3\",\"tipo\":\"limparDados\",\"sistema\":\"ERP\",\"alvo\":\"COLETOR-07\"}]",
        ).comandos
        assertEquals(listOf("c1", "c3"), c.map { it.id })
        assertEquals("ERP", c[1].sistema)
        assertEquals("COLETOR-07", c[1].alvo)
    }

    @Test fun orientacao() {
        fun o(v: String) = lista(app = app("\"orientacao\":\"$v\"")).items[0].orientacao
        assertEquals("retrato", o("retrato"))
        assertEquals("paisagem", o("landscape"))
        assertEquals("retrato-sensor", o("retrato-sensor"))
        assertEquals("auto", o("qualquer"))
    }

    @Test fun atualizacao_versaoMaxima_rollout_e_segundoPlano() {
        val c = lista(
            "\"atualizacao\":{\"app\":{\"versaoMaxima\":\"v1.0.30\",\"rollout\":{\"percentual\":25,\"somente\":[\"COLETOR-07\"]}}," +
                "\"lista\":{\"segundoPlanoHoras\":2}}",
        )
        val app = c.atualizacao!!.app
        assertEquals("1.0.30", app.versaoMaxima)
        assertEquals(25, app.rollout!!.percentual)
        assertEquals(setOf("COLETOR-07"), app.rollout!!.somente)
        assertEquals(2, c.atualizacao!!.lista.segundoPlanoHoras)
    }

    @Test fun atualizacao_versaoMaximaInvalida_eIgnorada() {
        assertNull(lista("\"atualizacao\":{\"app\":{\"versaoMaxima\":\"abc\"}}").atualizacao!!.app.versaoMaxima)
    }

    @Test fun segundoPlano_padrao6h_e_limites() {
        assertEquals(6, lista("\"atualizacao\":{\"lista\":{}}").atualizacao!!.lista.segundoPlanoHoras)
        assertEquals(0, lista("\"atualizacao\":{\"lista\":{\"segundoPlanoHoras\":0}}").atualizacao!!.lista.segundoPlanoHoras)
        assertEquals(168, lista("\"atualizacao\":{\"lista\":{\"segundoPlanoHoras\":9999}}").atualizacao!!.lista.segundoPlanoHoras)
    }

    @Test fun botaoNoHub_naoDefinido_eDefinido() {
        val c = lista("\"atualizacao\":{\"lista\":{\"somenteConfiguracoes\":true,\"botaoNoHub\":true},\"dicas\":{\"botaoNoHub\":false}}")
        assertEquals(true, c.atualizacao!!.lista.botaoNoHub)
        assertEquals(false, c.atualizacao!!.dicas.botaoNoHub)
        assertNull(lista("\"atualizacao\":{\"lista\":{\"somenteConfiguracoes\":true}}").atualizacao!!.lista.botaoNoHub)
    }

    @Test fun somenteConfiguracoes_porRegra_eSegundoPlanoEfetivo() {
        val c = lista("\"atualizacao\":{\"lista\":{\"somenteConfiguracoes\":true},\"app\":{\"somenteConfiguracoes\":true}}")
        assertTrue(c.atualizacao!!.lista.somenteConfiguracoes)
        assertTrue(c.atualizacao!!.app.somenteConfiguracoes)
        assertFalse(c.atualizacao!!.dicas.somenteConfiguracoes)
        assertEquals(0, c.atualizacao!!.lista.segundoPlanoEfetivo)   // sem busca automática, nem em segundo plano
        assertEquals(6, lista("\"atualizacao\":{\"lista\":{}}").atualizacao!!.lista.segundoPlanoEfetivo)
        assertEquals(0, lista("\"atualizacao\":{\"lista\":{\"ativo\":false}}").atualizacao!!.lista.segundoPlanoEfetivo)
    }

    @Test fun notificacoes_bloco_e_limites() {
        val n = lista("\"notificacoes\":{\"url\":\"https://api.exemplo.com/n\",\"token\":\"t\",\"frequenciaSegundos\":3}").notificacoes!!
        assertEquals("https://api.exemplo.com/n", n.url)
        assertEquals("t", n.token)
        assertEquals(15, n.frequenciaSegundos) // mínimo
        assertTrue(n.ativo)
        assertNull(lista("\"notificacoes\":{\"url\":\"ftp://x\"}").notificacoes!!.url)
        assertFalse(lista("\"notificacoes\":{\"ativo\":false}").notificacoes!!.ativo)
        assertNull(lista().notificacoes)
    }

    @Test fun versaoMinima_e_bloquearCaptura() {
        val c = lista("\"atualizacao\":{\"app\":{\"versaoMinima\":\"v1.0.20\",\"versaoMaxima\":\"1.0.30\"}}", app = app("\"bloquearCaptura\":true"))
        assertEquals("1.0.20", c.atualizacao!!.app.versaoMinima)
        assertEquals("1.0.30", c.atualizacao!!.app.versaoMaxima)
        assertTrue(c.items[0].bloquearCaptura)
        assertFalse(lista().items[0].bloquearCaptura)
        assertNull(lista("\"atualizacao\":{\"app\":{\"versaoMinima\":\"nova\"}}").atualizacao!!.app.versaoMinima)
    }

    @Test fun seguranca_entraNaLista() {
        assertNull(lista().seguranca)
        val s = lista("\"seguranca\":{\"bloquearCapturaTela\":true,\"redes\":{\"permitidas\":[\"X\"]}}").seguranca!!
        assertTrue(s.bloquearCapturaTela)
        assertEquals(1, s.redes!!.permitidas.size)
    }

    @Test fun alertas_semLimiteNaoViraBloco() {
        assertNull(lista("\"alertas\":{\"bateriaPercentual\":0}").alertas)
        assertEquals(15, lista("\"alertas\":{\"bateriaPercentual\":15}").alertas!!.bateriaPercentual)
    }

    @Test fun permitirLimparCache_eOcultarAvisoLista() {
        assertTrue(lista(app = app("\"permitirLimparCache\":true")).items[0].permitirLimparCache)
        assertFalse(lista().items[0].permitirLimparCache)
        assertTrue(lista("\"aparencia\":{\"ocultarAvisoLista\":true}").aparencia!!.ocultarAvisoLista)
    }

    @Test(expected = Exception::class) fun jsonInvalido_lancaExcecao() {
        ConfigRepo.parseConfig("isto não é json")
    }
}
