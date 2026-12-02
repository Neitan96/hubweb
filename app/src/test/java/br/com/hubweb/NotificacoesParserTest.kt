package br.com.hubweb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Resposta do servidor das notificações → pop-ups e alertas. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NotificacoesParserTest {
    private fun parse(s: String) = NotificacoesParser.parse(s)

    @Test fun vazio_chaveVazia_eSemNotificacao_naoMostramNada() {
        for (t in listOf("", "   ", "{}", "[]", """{"outra":1}""")) {
            val r = parse(t)
            assertTrue("'$t'", r.popups.isEmpty() && r.alertas.isEmpty())
        }
    }

    @Test(expected = Exception::class) fun textoQueNaoEJson_lancaExcecao() { parse("<html>erro</html>") }

    @Test fun objetoSimples_ePopupPorPadrao_comBotaoOK() {
        val p = parse("""{"id":"a1","titulo":"Oi","mensagem":"Teste"}""").popups.single()
        assertEquals("a1", p.id)
        assertEquals("Oi", p.titulo)
        assertFalse(p.fecharSomenteComBotao)
        assertEquals(0, p.fecharEmSegundos)
        assertEquals(listOf("OK"), p.botoes.map { it.texto })
        assertTrue(p.botoes[0].enviar)
    }

    @Test fun semId_geraUmIdEstavelDoTexto() {
        val a = parse("""{"titulo":"X","mensagem":"Y"}""").popups.single().id
        val b = parse("""{"titulo":"X","mensagem":"Y"}""").popups.single().id
        val c = parse("""{"titulo":"X","mensagem":"Z"}""").popups.single().id
        assertEquals(a, b)
        assertTrue(a != c)
    }

    @Test fun semTituloNemMensagem_eIgnorado() {
        assertTrue(parse("""{"id":"a","botoes":[{"texto":"x"}]}""").popups.isEmpty())
        assertTrue(parse("""{"popups":[{"id":"a"}]}""").popups.isEmpty())
    }

    @Test fun objetoComTipoAlerta_eLista_eAgrupado() {
        assertEquals(1, parse("""{"tipo":"alerta","mensagem":"Atenção"}""").alertas.size)
        val lista = parse("""[{"mensagem":"p"},{"tipo":"alerta","mensagem":"a"}]""")
        assertEquals(1, lista.popups.size); assertEquals(1, lista.alertas.size)
        val ag = parse("""{"popups":[{"mensagem":"p"}],"alertas":[{"mensagem":"a"}],"notificacoes":[{"tipo":"alerta","id":"z","mensagem":"b"}]}""")
        assertEquals(1, ag.popups.size); assertEquals(2, ag.alertas.size)
    }

    @Test fun idsRepetidos_contamUmaVez() {
        assertEquals(1, parse("""{"popups":[{"id":"a","mensagem":"1"},{"id":"a","mensagem":"2"}]}""").popups.size)
    }

    @Test fun popup_tempo_fechamento_e_limites() {
        val p = parse("""{"mensagem":"m","fecharSomenteComBotao":true,"fecharEmSegundos":999999}""").popups.single()
        assertTrue(p.fecharSomenteComBotao)
        assertEquals(86_400, p.fecharEmSegundos)
        assertEquals(0, parse("""{"mensagem":"m","fecharEmSegundos":-3}""").popups.single().fecharEmSegundos)
    }

    @Test fun botoes_acoes_estilos_eRetornoPorBotao() {
        val p = parse(
            """{"mensagem":"m","url":"https://x.com/r","campoTexto":{"rotulo":"Qtd","obrigatorio":true},"botoes":[
                {"texto":"Agora não","enviar":false},
                {"texto":"Enviar","estilo":"primario"},
                {"texto":"Abrir","acao":"abrirSistema","sistema":"ERP","urlSistema":"https://erp.com/a","enviarPara":"https://y.com/z","exigirTexto":false},
                {"texto":"Sem sistema","acao":"abrirSistema"},
                {"texto":"Apagar","estilo":"perigo"},
                {"sem":"texto"}]}""",
        ).popups.single()
        assertEquals(5, p.botoes.size)
        val (nao, enviar, abrir, semSistema, apagar) = p.botoes
        assertFalse(nao.enviar); assertFalse(nao.exigirTexto)            // não envia, então não exige texto
        assertTrue(enviar.enviar); assertTrue(enviar.exigirTexto)        // campo obrigatório + envia
        assertEquals("primario", enviar.estilo)
        assertEquals("abrirSistema", abrir.acao); assertEquals("ERP", abrir.sistema)
        assertEquals("https://erp.com/a", abrir.urlSistema); assertEquals("https://y.com/z", abrir.enviarPara)
        assertFalse(abrir.exigirTexto)                                    // sobrescrito
        assertEquals("nada", semSistema.acao)                             // abrirSistema sem sistema vira "nada"
        assertEquals("perigo", apagar.estilo)
        assertEquals("https://x.com/r", p.url)
        assertTrue(p.enviarAoFechar)
    }

    @Test fun campoTexto_padroes() {
        val c = parse("""{"mensagem":"m","campoTexto":{}}""").popups.single().campo
        assertNotNull(c)
        assertEquals("Resposta", c!!.rotulo); assertFalse(c.obrigatorio)
        assertNull(parse("""{"mensagem":"m"}""").popups.single().campo)
    }

    @Test fun urlsQueNaoSaoHttp_saoIgnoradas() {
        val p = parse("""{"mensagem":"m","url":"ftp://x.com","botoes":[{"texto":"a","enviarPara":"javascript:alert(1)"}]}""").popups.single()
        assertNull(p.url); assertNull(p.botoes[0].enviarPara)
    }

    @Test fun alerta_padroes() {
        val a = parse("""{"tipo":"alerta","mensagem":"m"}""").alertas.single()
        assertEquals(0, a.intervaloSegundos)
        assertEquals(8, a.duracaoSegundos)
        assertFalse(a.som); assertTrue(a.topo); assertFalse(a.reduzir); assertTrue(a.fechavel)
        assertNull(a.corFundo); assertNull(a.inicio); assertNull(a.fim)
        assertTrue(a.vale(0) && a.vale(Long.MAX_VALUE - 1))
    }

    @Test fun alerta_registrarEvento() {
        assertFalse(parse("""{"tipo":"alerta","mensagem":"m"}""").alertas.single().registrarEvento)
        assertTrue(parse("""{"tipo":"alerta","mensagem":"m","registrarEvento":true}""").alertas.single().registrarEvento)
    }

    @Test fun alerta_configuracoes() {
        val a = parse(
            """{"tipo":"alerta","titulo":"T","mensagem":"m","inicio":"2026-12-01 14:00","fim":"2026-12-01 18:00",
                "intervaloSegundos":2,"duracaoSegundos":0,"som":true,"corFundo":"#B45309","corTexto":"#FFFFFF",
                "posicao":"baixo","modo":"reduzir","fechavel":false}""",
        ).alertas.single()
        assertEquals(5, a.intervaloSegundos)       // mínimo de 5 s entre exibições
        assertEquals(0, a.duracaoSegundos)         // 0 = até fechar
        assertTrue(a.som); assertFalse(a.topo); assertTrue(a.reduzir); assertFalse(a.fechavel)
        assertNotNull(a.corFundo); assertNotNull(a.corTexto)
        assertTrue(a.fim!! > a.inicio!!)
        assertFalse(a.vale(a.inicio!! - 1)); assertTrue(a.vale(a.inicio!!)); assertFalse(a.vale(a.fim!! + 1))
    }

    @Test fun alerta_semMensagem_eIgnorado_corInvalida_viraNula() {
        assertTrue(parse("""{"tipo":"alerta","titulo":"só título"}""").alertas.isEmpty())
        assertNull(parse("""{"tipo":"alerta","mensagem":"m","corFundo":"roxo-bebe"}""").alertas.single().corFundo)
    }

    @Test fun audio_emPopupEAlerta() {
        val p = parse("""{"titulo":"T","mensagem":"m","audio":{"url":"https://a.com/x.mp3","volume":150,"repetir":3}}""").popups.single()
        assertEquals("https://a.com/x.mp3", p.audio!!.url)
        assertEquals(100, p.audio!!.volume)       // limitado a 100
        assertEquals(3, p.audio!!.repeticoes)
        val a = parse("""{"tipo":"alerta","mensagem":"m","audio":"https://a.com/y.mp3"}""").alertas.single()
        assertEquals(100, a.audio!!.volume); assertEquals(1, a.audio!!.repeticoes)
        assertNull(parse("""{"mensagem":"m","audio":"ftp://a.com/x.mp3"}""").popups.single().audio) // só http(s)
        assertEquals(0, parse("""{"mensagem":"m","audio":{"url":"https://a.com/x.mp3","repetir":true}}""").popups.single().audio!!.repeticoes) // até fechar
    }

    @Test fun tipoAudio_comVisto_viraPopupComBotaoVisto() {
        val r = parse("""{"tipo":"audio","audio":"https://a.com/aviso.mp3","confirmarVisto":true}""")
        assertTrue(r.alertas.isEmpty())
        val p = r.popups.single()
        assertTrue(p.fecharSomenteComBotao)       // só fecha confirmando
        assertEquals(1, p.botoes.size)
        assertTrue(p.botoes[0].confirma); assertEquals("Visto", p.botoes[0].texto)
        assertNotNull(p.audio)
    }

    @Test fun tipoAudio_semVisto_viraAlertaQueSoToca() {
        val r = parse("""{"tipo":"audio","titulo":"Aviso","audio":"https://a.com/aviso.mp3"}""")
        assertTrue(r.popups.isEmpty())
        val a = r.alertas.single()
        assertEquals("Aviso", a.mensagem)
        assertNotNull(a.audio)
        // sem URL de áudio válida, o tipo audio não vira nada
        assertTrue(parse("""{"tipo":"audio","mensagem":"m","audio":"nada"}""").let { it.popups.isEmpty() && it.alertas.isEmpty() })
    }

    @Test fun botaoConfirma_epadraoVistoPersonalizado() {
        val p = parse("""{"mensagem":"m","botoes":[{"texto":"Ouvi","confirma":true},{"texto":"Depois"}]}""").popups.single()
        assertTrue(p.botoes[0].confirma); assertFalse(p.botoes[1].confirma)
    }

    @Test fun audio_canal_eTextoDoBotao() {
        assertEquals("alarme", parse("""{"mensagem":"m","audio":{"url":"https://a.com/x.mp3","canal":"ALARME"}}""").popups.single().audio!!.canal)
        assertEquals("midia", parse("""{"mensagem":"m","audio":{"url":"https://a.com/x.mp3","canal":"midia"}}""").popups.single().audio!!.canal)
        assertEquals("notificacao", parse("""{"mensagem":"m","audio":{"url":"https://a.com/x.mp3","canal":"outro"}}""").popups.single().audio!!.canal)
        assertEquals("notificacao", parse("""{"mensagem":"m","audio":"https://a.com/x.mp3"}""").popups.single().audio!!.canal)
        assertEquals("Entendi", parse("""{"tipo":"audio","audio":"https://a.com/x.mp3","confirmarVisto":true,"textoBotao":"Entendi"}""").popups.single().botoes[0].texto)
        assertEquals("Fechar", parse("""{"mensagem":"m","textoBotao":"Fechar"}""").popups.single().botoes[0].texto)
        assertEquals("OK", parse("""{"mensagem":"m"}""").popups.single().botoes[0].texto)
    }

    @Test fun audio_guardar() {
        assertTrue(parse("""{"mensagem":"m","audio":"https://a.com/x.mp3"}""").popups.single().audio!!.guardar)
        assertTrue(parse("""{"mensagem":"m","audio":{"url":"https://a.com/x.mp3"}}""").popups.single().audio!!.guardar)
        assertFalse(parse("""{"mensagem":"m","audio":{"url":"https://a.com/x.mp3","guardar":false}}""").popups.single().audio!!.guardar)
    }
}
