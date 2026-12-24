package br.com.hubweb

import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ConversaTest {
    private var relogio = 1_000_000L
    private val core = ConversaCore { relogio }
    private fun local(senha: String, porta: Int? = null) =
        JSONObject().put("redeLocal", JSONObject().put("senhaSha256", senha).apply { porta?.let { put("porta", it) } })

    private val cfg = ConversaConfig.parse(local(sha256Hex("abc")))!!

    private fun entrar(senha: String = "abc", nome: String = "Ana", origem: String = "10.0.0.2") = core.entrar(cfg.canais[0].senhaSha256, origem, nome, senha)

    @Test fun semSenhaValida_ficaDesligada() {
        assertNull(ConversaConfig.parse(null))
        assertNull(ConversaConfig.parse(JSONObject()))
        assertNull(ConversaConfig.parse(local("123")))
        assertNull(ConversaConfig.parse(local(sha256Hex("x")).put("ativo", false)))
        assertEquals(ConversaConfig.PORTA_PADRAO, ConversaConfig.parse(local(sha256Hex("x"), 80))!!.porta)
    }

    @Test fun respostasRapidas_vaziaEsconde_ausenteUsaPadrao() {
        fun ler(extra: (JSONObject) -> Unit) = ConversaConfig.parse(local(sha256Hex("x")).also(extra))!!
        val vazia = ler { it.put("respostasRapidas", org.json.JSONArray()).put("chamados", org.json.JSONArray()) }
        assertEquals(emptyList<String>(), vazia.canais[0].respostasRapidas)
        assertEquals(emptyList<String>(), vazia.canais[0].chamados)
        val ausente = ler { }
        assertEquals(listOf("Ok", "Já vou", "Não entendi"), ausente.canais[0].respostasRapidas)
        // Só vazios ou em branco também escondem.
        assertEquals(emptyList<String>(), ler { it.put("respostasRapidas", org.json.JSONArray().put("").put("  ")) }.canais[0].respostasRapidas)
    }

    @Test fun modoServidor_exigeHttpsEToken() {
        fun ler(url: String, token: String? = "t") =
            ConversaConfig.parse(JSONObject().put("servidor", JSONObject().put("url", url).put("token", token ?: JSONObject.NULL)))
        assertEquals("https://a.com/ws", ler("https://a.com/ws")!!.url)
        assertNull(ler("https://a.com/ws")!!.canais.single().senhaSha256)
        assertNull(ler("http://a.com/ws"))
        assertNull(ler("https://a.com/ws", null))
    }

    @Test fun mensagemDoServidor_naoApareceNaRedeLocal() {
        val s = (entrar() as ConversaCore.Entrada.Ok).sessao
        core.doServidor("Maria", "do painel")
        core.doColetor("Coletor", "resposta")
        assertEquals(listOf("resposta"), core.novas(s, 0)!!.map { it.texto })
        assertEquals(2, core.todas().size)
    }

    @Test fun cliente_entraEnviaAFilaERecebe() {
        val servidor = MockWebServer()
        val doColetor = LinkedBlockingQueue<JSONObject>()
        servidor.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                val o = JSONObject(text)
                doColetor.put(o)
                if (o.getString("tipo") == "entrar") webSocket.send("""{"tipo":"ok"}""")
                if (o.getString("tipo") == "msg") {
                    webSocket.send("""{"tipo":"recebida","ref":"${o.getString("ref")}"}""")
                    webSocket.send("""{"tipo":"msg","id":7,"de":"Maria","texto":"já vou","hora":1}""")
                }
            }
        }))
        servidor.start()
        val tela = Executors.newSingleThreadExecutor() // faz o papel da thread principal
        val fila = FilaConversa().apply { nova("r1", "ajuda", "João", true) }
        val recebidas = LinkedBlockingQueue<String>()
        val cliente = ClienteConversa(
            servidor.url("/ws").toString(), "tok", "a1", "Coletor 07", fila,
            naTela = { acao -> tela.execute(acao) }, depois = { _, _ -> },
            aoReceber = { canal, de, texto -> recebidas.put("$canal$de: $texto") }, aoMudar = {},
        )
        try {
            tela.execute { cliente.iniciar() }
            fun proxima() = doColetor.poll(5, TimeUnit.SECONDS)!!
            assertEquals("tok", proxima().getString("token"))
            assertEquals("ajuda", proxima().getString("texto"))
            assertEquals("Maria: já vou", recebidas.poll(5, TimeUnit.SECONDS))
            assertEquals("entregue", proxima().getString("tipo"))
            assertTrue(fila.pendentes.isEmpty())
        } finally {
            tela.execute { cliente.parar() }
            tela.shutdown()
            runCatching { servidor.shutdown() }
        }
    }

    @Test fun quemEntra_soVeOQueVeioDepois() {
        entrar(nome = "Bia")
        core.doColetor("Coletor", "antiga")
        val s = (entrar() as ConversaCore.Entrada.Ok).sessao
        core.doColetor("Coletor", "nova")
        core.doVisitante(s, "  oi  ")
        assertEquals(listOf("nova", "oi"), core.novas(s, 0)!!.map { it.texto })
        assertNull(core.novas("outra", 0))
        assertNull(core.doVisitante(null, "oi"))
    }

    @Test fun semNinguem_oChamadoEsperaOPrimeiroQueEntrar() {
        core.doColetor("Coletor", "ajuda", chamado = true)
        val primeiro = (entrar() as ConversaCore.Entrada.Ok).sessao
        val segundo = (entrar(nome = "Bia") as ConversaCore.Entrada.Ok).sessao
        assertEquals(listOf("ajuda"), core.novas(primeiro, 0)!!.map { it.texto })
        assertTrue(core.novas(primeiro, 0)!!.single().chamado)
        assertTrue(core.novas(segundo, 0)!!.isEmpty())
    }

    @Test fun cincoSenhasErradas_bloqueiamOEndereco() {
        repeat(5) { assertTrue(entrar("errada") is ConversaCore.Entrada.Recusada) }
        assertEquals(429, (entrar() as ConversaCore.Entrada.Recusada).status)
        assertTrue(entrar(origem = "10.0.0.3") is ConversaCore.Entrada.Ok)
        relogio += 5 * 60_000L + 1
        assertTrue(entrar() is ConversaCore.Entrada.Ok)
    }

    @Test fun senhaEmBranco_entraSemSenha() {
        fun ler(local: String) = ConversaConfig.parse(JSONObject("""{"redeLocal":$local}"""))
        val livre = ler("""{"senhaSha256":"","variaveis":[" Filial ","filial",""]}""")!!
        assertTrue(livre.canais[0].semSenha)
        assertEquals(listOf("filial"), livre.canais[0].variaveis)
        assertTrue(ConversaCore().entrar(livre.canais[0].senhaSha256, "10.0.0.2", "Ana", "") is ConversaCore.Entrada.Ok)
        assertEquals(null, ler("""{"senhaSha256":null}"""))
        assertEquals(null, ler("""{"porta":8765}"""))
        assertEquals(null, ler("""{"senhaSha256":"abc"}"""))
    }

    @Test fun servidor_corsSoParaAOrigemListada() {
        val c = ConversaConfig.parse(JSONObject("""{"redeLocal":{"senhaSha256":"","origensPermitidas":["https://app.exemplo.com/"]}}"""))!!
        val servidor = ServidorConversa(c, listOf(c.canais[0] to core), { "<html>".toByteArray() }) { _, _ -> }
        val porta = servidor.iniciar(0)
        // Socket direto: o HttpURLConnection descarta o cabeçalho Origin.
        fun preflight(origem: String) = java.net.Socket("127.0.0.1", porta).use { s ->
            s.getOutputStream().write("OPTIONS /api/enviar HTTP/1.1\r\nOrigin: $origem\r\n\r\n".toByteArray())
            s.getInputStream().bufferedReader().readText()
        }
        try {
            val sim = preflight("https://app.exemplo.com")
            assertTrue(sim.startsWith("HTTP/1.1 204"))
            assertTrue(sim.contains("Access-Control-Allow-Origin: https://app.exemplo.com\r\n"))
            val nao = preflight("https://outro.exemplo.com")
            assertTrue(nao.startsWith("HTTP/1.1 204"))
            assertTrue(!nao.contains("Access-Control-Allow-Origin"))
        } finally {
            servidor.parar()
        }
    }

    @Test fun iconeFlutuante_modos() {
        fun ler(fab: String) = ConversaConfig.parse(JSONObject("""{"redeLocal":{"senhaSha256":""},"flutuante":$fab}"""))!!
        assertEquals("sem", ler("null").flutuante)
        assertEquals("sem", ler("""{"modo":"qualquer"}""").flutuante)
        assertEquals("obrigatorio", ler("""{"modo":"Obrigatorio"}""").flutuante)
        val c = ler("""{"modo":"opcional","inicial":true,"travado":true,"posicao":"superior-esquerda"}""")
        assertTrue(c.flutuanteInicial && c.flutuanteTravado)
        assertEquals(PosicaoFab(canto = "superior-esquerda"), c.flutuantePosicao)
    }

    @Test fun servidor_entraEnviaERecebe() {
        val recebidas = mutableListOf<String>()
        val servidor = ServidorConversa(cfg, listOf(cfg.canais[0] to core), { "<html>".toByteArray() }) { _, m -> recebidas.add(m.texto) }
        val porta = servidor.iniciar(0)
        fun chamar(caminho: String, corpo: String? = null, sessao: String? = null): Pair<Int, String> {
            val c = URL("http://127.0.0.1:$porta$caminho").openConnection() as HttpURLConnection
            sessao?.let { c.setRequestProperty("X-Sessao", it) }
            if (corpo != null) {
                c.doOutput = true
                c.requestMethod = "POST"
                c.outputStream.use { it.write(corpo.toByteArray()) }
            }
            val status = c.responseCode
            return status to (if (status < 400) c.inputStream else c.errorStream).bufferedReader().readText()
        }
        try {
            assertEquals("<html>", chamar("/").second)
            assertEquals(401, chamar("/api/mensagens").first)
            val s = JSONObject(chamar("/api/entrar", """{"nome":"Ana","senha":"abc"}""").second).getString("sessao")
            assertNotNull(s)
            assertEquals(200, chamar("/api/enviar", """{"texto":"olá"}""", s).first)
            assertTrue(chamar("/api/mensagens?desde=0", sessao = s).second.contains("olá"))
            assertEquals(listOf("olá"), recebidas)
        } finally {
            servidor.parar()
        }
    }

    private fun dois() = ConversaConfig.parse(JSONObject("""{
        "redeLocal": {"senhaSha256": "${sha256Hex("abc")}", "canais": [
            {"nome": "Doca 1", "senhaAppSha256": "navegador"},
            {"id": "ti", "nome": "TI", "senhaSha256": "", "respostasRapidas": [], "limpeza": {"maximoMensagens": 2}},
            {"id": "ti", "nome": "repetido"}, {"id": "semnome"}]},
        "servidor": {"url": "https://a.com/ws", "token": "t", "canais": [{"id": "avisos", "nome": "Avisos"}]},
        "limpeza": {"aposMinutos": 5}, "aparencia": {"cores": {"topo": "#ffffff", "topoTexto": "#eeeeee", "fundo": "vermelho"}}}"""))!!

    @Test fun canais_locaisDiretoECompartilhados() {
        val c = dois()
        assertEquals(listOf("doca-1", "ti", "geral", "avisos"), c.canais.map { it.id })
        assertEquals(listOf("nao", "nao", "direto", "compartilhado"), c.canais.map { it.servidor })
        assertEquals(c.canais[0].senhaSha256, c.canais[0].senhaAppSha256)
        assertTrue(c.canais[1].semSenha && c.canais[1].respostasRapidas.isEmpty())
        assertEquals(LimpezaConversa(aposMinutos = 5, maximoMensagens = 2), c.canais[1].limpeza)
        // `direto: false` tira a conversa direta; um lado desligado não leva o outro.
        val so = ConversaConfig.parse(JSONObject("""{"redeLocal":{"ativo":false,"senhaSha256":""},"servidor":{"url":"https://a.com/ws","token":"t","direto":false,"canais":[{"nome":"Avisos"}]}}"""))!!
        assertEquals(listOf("avisos"), so.canais.map { it.id })
        assertTrue(!so.local)
    }

    @Test fun aparencia_corInvalidaCaiNoPadraoETextoSempreLegivel() {
        val p = dois().canais[0].aparencia.paleta(false)
        assertEquals(0xffffff, p.topo)
        assertEquals(0x111111, p.topoTexto)
        assertEquals(AparenciaPagina().paleta(false).fundo, p.fundo)
        for (escuro in listOf(true, false)) AparenciaPagina().paleta(escuro).let {
            assertTrue(Cores.contraste(it.fundo, it.texto) >= 4.5 && Cores.contraste(it.botao, it.botaoTexto) >= 4.5)
        }
    }

    @Test fun limpeza_soNoColetor() {
        val s = (entrar() as ConversaCore.Entrada.Ok).sessao
        repeat(3) { core.doColetor("Coletor", "m$it") }
        assertEquals(listOf("m1", "m2"), core.todas(LimpezaConversa(maximoMensagens = 2)).map { it.texto })
        relogio += 6 * 60_000
        core.doColetor("Coletor", "nova")
        assertEquals(listOf("nova"), core.todas(LimpezaConversa(aposMinutos = 5)).map { it.texto })
        core.apagarNoColetor()
        assertTrue(core.todas().isEmpty())
        assertEquals(4, core.novas(s, 0)!!.size)
    }

    @Test fun limpeza_porHorario() {
        val l = LimpezaConversa.parse(JSONObject("""{"horarios":["06:00","xx","22:30"]}"""))
        assertEquals(listOf(360, 1350), l.horarios)
        fun em(dia: Int, h: Int, m: Int) = java.util.Calendar.getInstance().apply { set(2026, 5, dia, h, m, 0) }.timeInMillis
        assertTrue(l.passouHorario(em(10, 5, 59), em(10, 6, 1)))
        assertTrue(!l.passouHorario(em(10, 6, 2), em(10, 6, 3)))
        assertTrue(l.passouHorario(em(10, 22, 0), em(11, 0, 10)))
    }

    private fun conversa() = Conversa({ ByteArray(0) }, { it() }, { _, _ -> }, {})

    @Test fun conversa_limpezaPorVariavelEColaborador() {
        val c = conversa()
        val cfg = ConversaConfig.parse(JSONObject("""{"redeLocal":{"senhaSha256":"","canais":[
            {"nome":"A","limpeza":{"variaveis":["filial"]}},{"nome":"B","limpeza":{"aoTrocarColaborador":true}}]}}"""))!!
        c.aplicar(cfg, false, "id", "nome")
        val (a, b) = c.canais
        c.responder(a, "x", "1"); c.responder(b, "x", "2")
        c.limpar({ "10" }, "ana")
        assertEquals(1, a.mensagens.size)
        c.limpar({ "11" }, "ana")
        assertTrue(a.mensagens.isEmpty())
        assertEquals(1, b.mensagens.size)
        c.limpar({ "11" }, null)
        assertTrue(b.mensagens.isEmpty())
        // Lista relida sem mudança no canal: a conversa continua.
        c.responder(a, "x", "3")
        c.aplicar(cfg.copy(titulo = "Outro"), false, "id", "nome")
        assertEquals(1, c.canais[0].mensagens.size)
    }

    @Test fun portaOcupadaTentaDeNovoSemSoltarOServidor() {
        val c = conversa()
        val ocupante = java.net.ServerSocket(0)
        val cfg = ConversaConfig.parse(JSONObject("""{"redeLocal":{"senhaSha256":"","canais":[{"nome":"A"}]}}"""))!!
            .copy(porta = ocupante.localPort, url = "wss://127.0.0.1:9/", token = "t")
        try {
            c.aplicar(cfg, true, "id", "nome")
            assertTrue(c.erro != null)
            ocupante.close()
            c.aplicar(cfg, true, "id", "nome")
            assertNull(c.erro)
            assertTrue(c.conectado(c.canais[0]))
        } finally {
            ocupante.close()
            c.parar()
        }
    }

    @Test fun canal_senhaNoApp() {
        val c = Canal(dois().canais[0])
        repeat(5) { assertEquals("Senha incorreta.", c.entrar("x")) }
        assertTrue(c.entrar("abc")!!.startsWith("Muitas"))
        val d = Canal(dois().canais[0])
        assertNull(d.entrar("abc"))
        assertTrue(d.liberado)
    }

    @Test fun senhaGeral_abreQualquerCanal() {
        fun ler(extra: String) = ConversaConfig.parse(JSONObject("""{$extra, "redeLocal": {"canais": [
            {"nome": "A", "senhaSha256": "${sha256Hex("a")}", "senhaAppSha256": "navegador"}, {"nome": "B", "senhaAppSha256": "${sha256Hex("b")}"}]}}"""))
        val cfg = ler(""""senhaGeralSha256": "${sha256Hex("mestra")}"""")!!
        assertEquals("sem senha própria, o canal atende com a geral", listOf("a", "b"), cfg.canais.map { it.id })
        fun entra(canal: Int, senha: String) = cfg.canais[canal].let { ConversaCore().entrar(it.senhaSha256, "ip", "Ana", senha, it::ehGeral) is ConversaCore.Entrada.Ok }
        assertEquals(listOf(true, true, false, false), listOf(entra(0, "a"), entra(0, "mestra"), entra(0, "b"), entra(0, "")))
        assertEquals(listOf(true, false), listOf(entra(1, "mestra"), entra(1, "a")))
        // No coletor: a do canal abre só ele; a geral abre todos, até fechar o chat.
        val c = conversa()
        c.aplicar(cfg, false, "id", "nome")
        val (a, b) = c.canais
        assertNull(c.entrar(a, "a"))
        assertEquals(listOf(true, false), listOf(a.liberado, b.liberado))
        assertNull(c.entrar(b, "mestra"))
        c.fechar()
        assertNull(c.entrar(b, "mestra"))
        assertEquals(listOf(true, true), listOf(a.liberado, b.liberado))
        // Trocar a geral derruba o acesso de quem entrou com a antiga.
        c.aplicar(ler(""""senhaGeralSha256": "${sha256Hex("nova")}""""), false, "id", "nome")
        assertTrue(c.canais.none { it.liberado || it === a })
        // Em branco abriria tudo a qualquer um: é ignorada, em qualquer formato.
        listOf("", sha256Hex("")).forEach { v -> assertEquals(listOf("a"), ler(""""senhaGeralSha256": "$v"""")!!.canais.map { it.id }) }
        val vazia = ler(""""senhaGeralSha256": "${Senhas.gerar("", ByteArray(16), 1000)}"""")!!
        assertTrue(vazia.canais.none { it.ehGeral("") })
    }

    @Test fun aviso_herdaDoGeralETextoSempreLegivel() {
        fun ler(geral: String, canal: String) = ConversaConfig.parse(JSONObject("""{"aviso": $geral, "redeLocal": {"senhaSha256": "", "canais": [{"nome": "A", "aviso": $canal}]}}"""))!!.canais[0].aviso
        val geral = """{"icone": "Sino", "cores": {"fundo": "#000000", "texto": "#111111", "icone": "#ffff00"}}"""
        val a = ler(geral, """{"cores": {"fundo": "#ffffff"}}""")
        assertEquals("sino", a.icone)
        assertEquals("amarelo no branco não se lê: vira o do texto padrão", AvisoConversa.Cor(0xffffff, 0x111111, 0x111111, 0x111111), a.paleta(0))
        assertEquals(AvisoConversa.Cor(0, 0xffffff, 0xffff00, 0xffffff), ler(geral, "null").paleta(0xffffff))
        assertNull(ler(geral, """{"icone": "sem"}""").icone)
        assertEquals("inválido fica com o geral", "sino", ler(geral, """{"icone": "javascript:x"}""").icone)
        assertEquals("https://a.com/X.png", ler("null", """{"icone": "https://a.com/X.png"}""").icone)
        assertEquals("sem o bloco, o visual de sempre", AvisoConversa(), ler("null", "null"))
    }

    @Test fun servidorHttp_sessaoValeSoNoSeuCanal() {
        val c = dois()
        val nucleos = c.canais.filter { it.local }.map { it to ConversaCore() }
        val chegaram = mutableListOf<String>()
        val servidor = ServidorConversa(c, nucleos, { ByteArray(0) }) { canal, m -> chegaram.add("${canal.id}:${m.texto}") }
        val porta = servidor.iniciar(0)
        fun chamar(metodo: String, caminho: String, corpo: String = "", sessao: String = "") = java.net.Socket("127.0.0.1", porta).use { s ->
            s.getOutputStream().write("$metodo $caminho HTTP/1.1\r\nX-Sessao: $sessao\r\nContent-Length: ${corpo.length}\r\n\r\n$corpo".toByteArray())
            s.getInputStream().bufferedReader().readText()
        }
        try {
            assertTrue(chamar("POST", "/api/entrar", """{"nome":"Ana","senha":"","canal":"doca-1"}""").startsWith("HTTP/1.1 401"))
            assertTrue(chamar("POST", "/api/entrar", """{"nome":"Ana","canal":"geral"}""").startsWith("HTTP/1.1 404"))
            val s = JSONObject(chamar("POST", "/api/entrar", """{"nome":"Ana","canal":"ti"}""").substringAfter("\r\n\r\n")).getString("sessao")
            assertTrue(chamar("POST", "/api/enviar", """{"texto":"oi"}""", s).startsWith("HTTP/1.1 200"))
            assertEquals(listOf("ti:oi"), chegaram)
            assertTrue(chamar("GET", "/api/info").contains("\"canais\":[{"))
        } finally {
            servidor.parar()
        }
    }
}
