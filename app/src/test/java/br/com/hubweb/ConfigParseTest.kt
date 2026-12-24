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
    @Test fun semAListaDeSistemasOErroDizOQueFalta() {
        val e = runCatching { LeitorLista.parseConfig("""{"sistemas": {}}""") }.exceptionOrNull()
        assertEquals("falta a lista de sistemas (apps)", e?.message)
    }

    private fun app(extra: String = "") =
        """{"nome":"ERP","urlInicial":"https://erp.exemplo.com/login"${if (extra.isEmpty()) "" else ",$extra"}}"""

    private fun lista(raiz: String = "", app: String = app()) =
        ConfigRepo.parseConfig("""{${if (raiz.isEmpty()) "" else "$raiz,"}"apps":[$app]}""")

    @Test fun fundoERodape_emAparencia_ouNaRaiz() {
        val novo = lista("\"aparencia\":{\"fundoUrl\":\"https://a.com/novo.png\",\"rodape\":\"novo\"}")
        assertEquals("https://a.com/novo.png", novo.fundoUrl)
        assertEquals("novo", novo.rodape)
        val antigo = lista("\"fundoUrl\":\"https://a.com/antigo.png\",\"rodape\":\"antigo\",\"aparencia\":{\"nome\":\"X\"}")
        assertEquals("https://a.com/antigo.png", antigo.fundoUrl)
        assertEquals("antigo", antigo.rodape)
        val ambos = lista("\"rodape\":\"antigo\",\"aparencia\":{\"rodape\":\"\"}")
        assertEquals("", ambos.rodape)
        assertNull(lista().fundoUrl)
        assertNull(lista().rodape)
    }

    @Test fun alertasServidor_eNomeAntigo() {
        assertEquals(15, lista("\"alertas_servidor\":{\"bateriaPercentual\":15}").alertas?.bateriaPercentual)
        assertEquals(20, lista("\"alertas\":{\"bateriaPercentual\":20}").alertas?.bateriaPercentual)
    }

    @Test fun desativacaoERemocao_emBlocos_eNomesAntigos() {
        val novo = lista("\"desativacao\":{\"ativo\":true,\"mensagem\":\"m\",\"semConexaoHoras\":72},\"remocao\":{\"ativo\":true,\"serial\":\"S1\"}")
        assertTrue(novo.desativado)
        assertEquals("m", novo.mensagemDesativado)
        assertEquals(72, novo.desativarSemListaHoras)
        assertTrue(novo.remover)
        assertEquals("S1", novo.removerSerial)
        val antigo = lista("\"desativado\":true,\"mensagemDesativado\":\"a\",\"desativarSemListaHoras\":24,\"remover\":true,\"removerSerial\":\"S2\"")
        assertTrue(antigo.desativado)
        assertEquals("a", antigo.mensagemDesativado)
        assertEquals(24, antigo.desativarSemListaHoras)
        assertTrue(antigo.remover)
        assertEquals("S2", antigo.removerSerial)
        assertFalse(lista("\"remover\":true,\"remocao\":{\"ativo\":false}").remover)
    }

    @Test fun ocultarAvisoSemConexao() {
        assertTrue(lista("\"aparencia\":{\"ocultarAvisoSemConexao\":true}").aparencia!!.ocultarAvisoLista)
    }

    @Test fun atualizacaoSistemas_eNomeAntigo() {
        assertEquals(300, lista("\"atualizacao\":{\"sistemas\":{\"intervaloMinimoSegundos\":300}}").atualizacao!!.lista.intervaloSegundos)
        assertEquals(400, lista("\"atualizacao\":{\"lista\":{\"intervaloMinimoSegundos\":400}}").atualizacao!!.lista.intervaloSegundos)
    }

    @Test fun estruturaPorAssunto_valeIgualAoFormatoAntigo() {
        val c = lista(
            """"configuracao":{"versao":7,"novaUrl":"https://a.com/n.json","novoToken":"x"},
               "aparelho":{"nome":"COL-1","desativacao":{"ativo":true}},
               "seguranca":{"kiosk":true,"telaConfiguracoes":{"senhaSha256":"${"a".repeat(64)}","exigirSenha":true},"pinSistemas":{"tentativasMaximas":3}},
               "sistemas":{"inatividadeMinutos":12},
               "aparencia":{"calculadora":{"habilitada":false}},
               "monitoramento":{"alertas":{"bateriaPercentual":15}}""",
        )
        assertEquals(7, c.versaoLista)
        assertEquals("https://a.com/n.json", c.novaConfigUrl)
        assertEquals("COL-1", c.nomeDispositivo)
        assertTrue(c.desativado)
        assertEquals(15, c.alertas?.bateriaPercentual)
    }

    @Test fun servidor_completaUrlEToken_soNoMesmoEndereco() {
        val r = EstruturaLista.normalizar(
            org.json.JSONObject(
                """{"servidor":{"url":"https://api.exemplo.com/hub/","token":"s"},
                    "notificacoes":{"url":"/n"},
                    "monitoramento":{"telemetria":{"url":"https://outro.com/t"},"eventos":{"url":"https://api.exemplo.com/e","token":"proprio"}}}""",
            ),
        )
        assertEquals("https://api.exemplo.com/hub/n", r.getJSONObject("notificacoes").getString("url"))
        assertEquals("s", r.getJSONObject("notificacoes").getString("token"))
        assertFalse(r.getJSONObject("telemetria").has("token"))
        assertEquals("proprio", r.getJSONObject("eventos").getString("token"))
    }

    @Test fun nomesNovos_viramOsQueOLeitorUsa() {
        val r = EstruturaLista.normalizar(
            org.json.JSONObject(
                """{"seguranca":{"integridade":{"acao":"avisar"},"bloquearCaptura":true},
                    "aparencia":{"paginas":{"itens":6,"mostrarIndicador":false}},
                    "monitoramento":{"alertas":{"desvioRelogioMinutos":9}}}""",
            ),
        )
        val seg = r.getJSONObject("seguranca")
        assertTrue(seg.has("adulterado"))
        assertTrue(seg.getBoolean("bloquearCapturaTela"))
        assertEquals(9, seg.getJSONObject("relogio").getInt("alertarDesvioMinutos"))
        assertEquals(6, r.getJSONObject("aparencia").getInt("itensPorPagina"))
        assertFalse(r.getJSONObject("aparencia").getBoolean("indicadorPaginas"))
    }

    @Test fun sessao_agrupaOuIsola() {
        assertEquals("operacao", lista(app = app("\"sessao\":\" Operacao \"")).items.single().sessao)
        assertNull(lista().items.single().sessao)
        assertNull(Sessoes.nome(null, "a"))
        assertEquals("hubweb-grupo-x", Sessoes.nome("x", "a"))
        assertEquals("hubweb-app-a", Sessoes.nome("isolada", "a"))
    }

    @Test fun tecladoBloqueio_padraoDoItemEInvalido() {
        assertEquals("fechar", lista().items.single().tecladoBloqueio)
        assertEquals("desligar", lista("\"sistemas\":{\"tecladoBloqueio\":\"Desligar\"}").items.single().tecladoBloqueio)
        assertEquals("fechar", lista("\"sistemas\":{\"tecladoBloqueio\":\"desligar\"}", app("\"tecladoBloqueio\":\"fechar\"")).items.single().tecladoBloqueio)
        assertEquals("fechar", lista(app = app("\"tecladoBloqueio\":\"xyz\"")).items.single().tecladoBloqueio)
    }

    @Test fun teclado_doItem_ouDoPadrao() {
        val padrao = lista("\"sistemas\":{\"teclado\":\"Bloqueado\",\"tecladoBotao\":true}").items.single()
        assertEquals("bloqueado", padrao.teclado)
        assertTrue(padrao.tecladoBotao)
        val doItem = lista("\"sistemas\":{\"teclado\":\"bloqueado\"}", app("\"teclado\":\"fixado\"")).items.single()
        assertEquals("fixado", doItem.teclado)
        assertEquals("livre", lista(app = app("\"teclado\":\"xyz\"")).items.single().teclado)
    }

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

    @Test fun appDoAparelho_pacote() {
        val c = lista(app = """{"nome":"Chrome","pacote":"com.android.chrome","hub":false}""")
        val i = c.items.single()
        assertEquals("com.android.chrome", i.pacote)
        assertTrue(i.hub); assertFalse(i.flutuante) // sem botão flutuante é sempre cartão do hub
        assertTrue(i.urlPermitida.isEmpty())
        // pacote inválido e sem urlInicial: ignorado
        assertTrue(lista(app = """{"nome":"X","pacote":"chrome"}""").items.isEmpty())
        // item normal não tem pacote
        assertNull(lista().items.single().pacote)
    }

    @Test fun appDoAparelho_flutuante() {
        // só o botão flutuante
        val so = lista(app = """{"nome":"Chrome","pacote":"com.android.chrome","flutuante":true,"hub":false,"flutuanteObrigatorio":true}""").items.single()
        assertTrue(so.flutuante); assertFalse(so.hub); assertTrue(so.obrigatorio)
        // cartão e botão
        val dois = lista(app = """{"nome":"Chrome","pacote":"com.android.chrome","flutuante":true}""").items.single()
        assertTrue(dois.flutuante); assertTrue(dois.hub)
    }

    @Test fun eventos_flutuantes() {
        assertTrue(lista("\"eventos\":{}").eventos!!.flutuantes)
        assertFalse(lista("\"eventos\":{\"flutuantes\":false}").eventos!!.flutuantes)
    }

    @Test fun paginasDoHub_eAutenticarPorItem() {
        val c = lista("\"aparencia\":{\"itensPorPagina\":4}", app("\"pagina\":2,\"autenticar\":true"))
        assertEquals(4, c.aparencia!!.itensPorPagina)
        assertEquals(2, c.items.single().pagina)
        assertTrue(c.items.single().autenticar)
        assertEquals(0, lista("\"aparencia\":{\"itensPorPagina\":-3}").aparencia!!.itensPorPagina)
    }

    @Test fun pastas_viramUmCartaoNaMenorOrdem() {
        val itens = lista().items
        val base = itens.single()
        val (cartoes, pastas) = agruparPastas(
            listOf(
                base.copy(nome = "Solto", ordem = 2),
                base.copy(nome = "B", ordem = 5, pasta = "Fiscal", grupo = "Y"),
                base.copy(nome = "A", ordem = 1, pasta = "fiscal", grupo = "X", pagina = 3),
            ),
        )
        assertEquals(2, cartoes.size)
        val pasta = cartoes.single { it.id in pastas }
        assertEquals("fiscal", pasta.nome)
        assertEquals(1, pasta.ordem)
        assertEquals("X", pasta.grupo)
        assertEquals(3, pasta.pagina)
        assertEquals(listOf("A", "B"), pastas.getValue(pasta.id).map { it.nome })
    }

    @Test fun dividirPaginas_porTamanho_eExplicitas() {
        fun item(n: String, pagina: Int = 0) = lista(app = """{"nome":"$n","urlInicial":"https://a.com/$n","pagina":$pagina}""").items.single()
        val itens = (1..5).map { item("i$it") }
        assertEquals(1, dividirPaginas(itens, 0).size)           // sem tamanho: uma página
        assertEquals(1, dividirPaginas(itens, 5).size)           // cabe tudo
        assertEquals(listOf(2, 2, 1), dividirPaginas(itens, 2).map { it.size })
        val explicitas = listOf(item("a", 2), item("b"), item("c", 2), item("d", 3))
        val p = dividirPaginas(explicitas, 2)                    // `pagina` vale mais que o tamanho; sem `pagina` = 1
        assertEquals(listOf(1, 2, 1), p.map { it.size })
        assertEquals("b", p[0].single().nome)
    }

    @Test fun autenticacao_leitura() {
        val a = AutenticacaoConfig.parse(
            org.json.JSONObject(
                """{"app":true,"sistemas":["ERP"," Wms "],"url":"https://api.exemplo.com/entrada","semRede":"PERMITIR",
                    "sessaoMinutos":480,"inatividadeMinutos":10,"tentativasMaximas":3,"bloqueioMinutos":2,
                    "codigos":[{"codigo":"123","nome":"Maria"},{"codigo":"456"},{"nome":"sem código"}]}""",
            ),
        )!!
        assertTrue(a.app)
        assertEquals(setOf("erp", "wms"), a.sistemas)
        assertEquals("https://api.exemplo.com/entrada", a.url)
        assertEquals("permitir", a.semRede)
        assertEquals(480, a.sessaoMinutos); assertEquals(10, a.inatividadeMinutos)
        assertEquals(3, a.tentativasMaximas); assertEquals(2, a.bloqueioMinutos)
        assertEquals(mapOf("123" to "Maria", "456" to "456"), a.codigos)
        // padrões
        val p = AutenticacaoConfig.parse(org.json.JSONObject("{}"))!!
        assertFalse(p.app); assertEquals("negar", p.semRede); assertEquals(5, p.tentativasMaximas)
        assertNull(AutenticacaoConfig.parse(null))
        // quem exige: app inteiro, item.autenticar ou o nome na lista
        val erp = lista().items.single()
        assertTrue(a.exige(erp))
        assertFalse(p.exige(erp))
        assertTrue(AutenticacaoConfig.parse(org.json.JSONObject("""{"sistemas":["erp"]}"""))!!.exige(erp))
        assertTrue(p.exige(lista(app = app("\"autenticar\":true")).items.single()))
    }

    @Test fun listaTrazAutenticacao() {
        assertNull(lista().autenticacao)
        assertTrue(lista("\"autenticacao\":{\"app\":true}").autenticacao!!.app)
    }

    @Test fun opcoesNovas_vindasDoJson() {
        val c = lista(
            "\"telemetria\":{\"url\":\"https://t.exemplo.com\",\"excluir\":[\"hardware\",\" permissoes \",\"\"]},\"aparencia\":{\"indicadorPaginas\":false}," +
                "\"seguranca\":{\"pin\":{\"tentativasMaximas\":3,\"bloqueioMinutos\":15}}",
            app("\"pacote\":\"com.android.chrome\",\"avisoNaoInstalado\":\"Instale o Chrome\""),
        )
        assertEquals(setOf("hardware", "permissoes"), c.telemetria!!.excluir)
        assertFalse(c.aparencia!!.indicadorPaginas)
        assertEquals(3, c.seguranca!!.pin.tentativasMaximas); assertEquals(15, c.seguranca!!.pin.bloqueioMinutos)
        assertEquals("Instale o Chrome", c.items.single().avisoNaoInstalado)
        // padrões
        val p = lista("\"telemetria\":{\"url\":\"https://t.exemplo.com\"},\"aparencia\":{},\"seguranca\":{\"bloquearCapturaTela\":true}")
        assertTrue(p.telemetria!!.excluir.isEmpty()); assertTrue(p.aparencia!!.indicadorPaginas)
        assertEquals(5, p.seguranca!!.pin.tentativasMaximas); assertEquals(5, p.seguranca!!.pin.bloqueioMinutos)
    }

    @Test fun autenticacao_textosEOpcoes() {
        val a = AutenticacaoConfig.parse(
            org.json.JSONObject(
                """{"titulo":"Quem é você?","rotulo":"Matrícula","textoEntrar":"Ir","botaoCamera":false,"textoCamera":"Câmera",
                    "teclado":"Numérico","mostrarNome":false,"permitirSair":false,"textoSair":"Encerrar"}""",
            ),
        )!!
        assertEquals("Quem é você?", a.titulo); assertEquals("Matrícula", a.rotulo); assertEquals("Ir", a.textoEntrar)
        assertFalse(a.botaoCamera); assertEquals("Câmera", a.textoCamera); assertEquals("numerico", a.teclado)
        assertFalse(a.mostrarNome); assertFalse(a.permitirSair); assertEquals("Encerrar", a.textoSair)
        val p = AutenticacaoConfig.parse(org.json.JSONObject("{}"))!!
        assertEquals("Identificação", p.titulo); assertEquals("Matrícula ou crachá", p.rotulo); assertEquals("Entrar", p.textoEntrar)
        assertTrue(p.botaoCamera && p.mostrarNome && p.permitirSair); assertEquals("texto", p.teclado); assertEquals("Sair", p.textoSair)
    }

    @Test fun atualizacaoAuto_padraoEFormasCurtas() {
        val p = lista().items.single().atualizacaoAuto
        assertFalse(p.ativo); assertEquals(30, p.minutos); assertTrue(p.somenteOcioso); assertEquals(60, p.ociosoSegundos)
        assertFalse(p.paginaInicial); assertTrue(p.naoSeEditando); assertFalse(p.segundoPlano); assertFalse(p.usuarioPode)
        assertEquals(listOf(5, 10, 15, 30, 60), p.opcoesMinutos)
        val n = lista(app = app("\"atualizacaoAuto\":15")).items.single().atualizacaoAuto
        assertTrue(n.ativo); assertEquals(15, n.minutos)
        assertTrue(lista(app = app("\"atualizacaoAuto\":true")).items.single().atualizacaoAuto.ativo)
        assertFalse(lista("\"atualizacaoAutoPadrao\":true", app("\"atualizacaoAuto\":false")).items.single().atualizacaoAuto.ativo)
    }

    @Test fun atualizacaoAuto_objetoEPadraoDaRaiz() {
        val c = lista(
            "\"atualizacaoAutoPadrao\":{\"ativo\":true,\"minutos\":20,\"usuarioPode\":true,\"rotulo\":\"Auto\"}",
            app("\"atualizacaoAuto\":{\"minutos\":99999,\"somenteOcioso\":false,\"ociosoSegundos\":5,\"paginaInicial\":true," +
                "\"naoSeEditando\":false,\"segundoPlano\":true,\"opcoesMinutos\":[30,5,5,0,2000,10],\"titulo\":\"  Atualizar  \",\"textoOpcao\":\"{min} minutos\",\"textoFechar\":\"OK\"}"),
        ).items.single().atualizacaoAuto
        assertTrue(c.ativo); assertEquals(1440, c.minutos) // ativo e usuarioPode vêm da raiz; minutos limitado
        assertTrue(c.usuarioPode); assertEquals("Auto", c.rotulo)
        assertFalse(c.somenteOcioso); assertEquals(5, c.ociosoSegundos); assertTrue(c.paginaInicial)
        assertFalse(c.naoSeEditando); assertTrue(c.segundoPlano)
        assertEquals(listOf(5, 10, 30), c.opcoesMinutos)
        assertEquals("Atualizar", c.titulo); assertEquals("{min} minutos", c.textoOpcao); assertEquals("OK", c.textoFechar)
        // item sem o bloco herda a raiz inteira
        val h = lista("\"atualizacaoAutoPadrao\":10").items.single().atualizacaoAuto
        assertTrue(h.ativo); assertEquals(10, h.minutos)
        // app do celular nunca tem atualização automática
        assertFalse(lista("\"atualizacaoAutoPadrao\":10", "{\"nome\":\"Câmera\",\"pacote\":\"com.android.camera\"}").items.single().atualizacaoAuto.ativo)
    }

    @Test fun atualizacaoAuto_quandoDeveAtualizar() {
        val c = AtualizacaoAutoConfig(ativo = true, minutos = 10, ociosoSegundos = 60)
        val min = 60_000L
        fun dev(cfg: AtualizacaoAutoConfig, desde: Long, agora: Long, ocio: Long, naTela: Boolean = true, m: Int = cfg.minutos) =
            AtualizacaoAutoConfig.deveAtualizar(cfg, m, desde, agora, ocio, naTela)
        assertFalse(dev(c, 0, 9 * min, 999 * min))          // ainda não deu o intervalo
        assertTrue(dev(c, 0, 10 * min, 2 * min))            // deu, e está parado
        assertFalse(dev(c, 0, 10 * min, 30_000))            // deu, mas o usuário mexeu há 30 s
        assertTrue(dev(c.copy(somenteOcioso = false), 0, 10 * min, 0)) // sem exigir ocioso
        assertFalse(dev(c, 0, 10 * min, 2 * min, naTela = false))      // escondido: só com segundoPlano
        assertTrue(dev(c.copy(segundoPlano = true), 0, 10 * min, 0, naTela = false)) // escondido não exige ocioso
        assertFalse(dev(c, 0, 99 * min, 99 * min, m = 0))   // desligada
    }

    @Test fun autenticacao_lembrarColaborador() {
        val p = AutenticacaoConfig.parse(org.json.JSONObject("{}"))!!
        assertFalse(p.lembrar); assertFalse(p.lembrarRevalidar)
        val a = AutenticacaoConfig.parse(org.json.JSONObject("""{"lembrar":true,"lembrarRevalidar":true}"""))!!
        assertTrue(a.lembrar); assertTrue(a.lembrarRevalidar)
        // por sistema: ausente = segue o global (null); true/false vencem
        assertNull(lista().items.single().lembrarColaborador)
        assertEquals(true, lista(app = app("\"lembrarColaborador\":true")).items.single().lembrarColaborador)
        assertEquals(false, lista(app = app("\"lembrarColaborador\":false")).items.single().lembrarColaborador)
    }

    @Test fun medirTempo_eAudioCacheMb() {
        assertTrue(lista().items.single().medirTempo)
        assertFalse(lista(app = app("\"medirTempo\":false")).items.single().medirTempo)
        assertEquals(50, lista("\"notificacoes\":{\"url\":\"https://a.com/n\"}").notificacoes!!.audioCacheMb)
        assertEquals(0, lista("\"notificacoes\":{\"url\":\"https://a.com/n\",\"audioCacheMb\":0}").notificacoes!!.audioCacheMb)
        assertEquals(1000, lista("\"notificacoes\":{\"url\":\"https://a.com/n\",\"audioCacheMb\":99999}").notificacoes!!.audioCacheMb)
        assertEquals(0, lista("\"notificacoes\":{\"url\":\"https://a.com/n\",\"audioCacheMb\":-5}").notificacoes!!.audioCacheMb)
    }

    @Test fun usoExterno_somaOTempoForaDoApp() {
        AppStats.retirarUso() // zera
        AppStats.abrirExterno("Câmera", "com.android.camera")
        val u = AppStats.fecharExterno()!!
        assertEquals("Câmera", u.nome); assertEquals("com.android.camera", u.pacote); assertTrue(u.ms >= 0)
        assertNull(AppStats.fecharExterno()) // já voltou
        val uso = AppStats.retirarUso()
        assertEquals(1, uso.aberturas["Câmera"]); assertTrue(uso.ms.containsKey("Câmera"))
    }
}
