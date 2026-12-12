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

    private fun entrar(senha: String = "abc", nome: String = "Ana", origem: String = "10.0.0.2") = core.entrar(cfg, origem, nome, senha)

    @Test fun semSenhaValida_ficaDesligada() {
        assertNull(ConversaConfig.parse(null))
        assertNull(ConversaConfig.parse(JSONObject()))
        assertNull(ConversaConfig.parse(local("123")))
        assertNull(ConversaConfig.parse(local(sha256Hex("x")).put("ativo", false)))
        assertEquals(ConversaConfig.PORTA_PADRAO, ConversaConfig.parse(local(sha256Hex("x"), 80))!!.porta)
    }

    @Test fun modoServidor_exigeHttpsEToken() {
        fun ler(url: String, token: String? = "t") =
            ConversaConfig.parse(JSONObject().put("servidor", JSONObject().put("url", url).put("token", token ?: JSONObject.NULL)))
        assertEquals("https://a.com/ws", ler("https://a.com/ws")!!.url)
        assertNull(ler("https://a.com/ws")!!.senhaSha256)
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
            aoReceber = { de, texto -> recebidas.put("$de: $texto") }, aoMudar = {},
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
        assertTrue(livre.semSenha)
        assertEquals(listOf("filial"), livre.variaveis)
        assertTrue(ConversaCore().entrar(livre, "10.0.0.2", "Ana", "") is ConversaCore.Entrada.Ok)
        assertEquals(null, ler("""{"senhaSha256":null}"""))
        assertEquals(null, ler("""{"porta":8765}"""))
        assertEquals(null, ler("""{"senhaSha256":"abc"}"""))
    }

    @Test fun servidor_corsSoParaAOrigemListada() {
        val c = ConversaConfig.parse(JSONObject("""{"redeLocal":{"senhaSha256":"","origensPermitidas":["https://app.exemplo.com/"]}}"""))!!
        val servidor = ServidorConversa(c, core, { "<html>".toByteArray() }) { }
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
        val servidor = ServidorConversa(cfg, core, { "<html>".toByteArray() }) { recebidas.add(it.texto) }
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
}
