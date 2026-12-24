package br.com.hubweb

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LentidaoTest {
    private fun lista(bloco: String) = ConfigRepo.parseConfig(
        """{"monitoramento":{$bloco},"apps":[{"nome":"ERP","urlInicial":"https://erp.exemplo.com/inicio","urlPermitida":"erp.exemplo.com/*"}]}""",
    )
    private val erp = lista("").items.first()
    private val avisos = ArrayList<Triple<String, String, JSONObject>>()

    private fun ligar(cfg: LentidaoConfig?) {
        Lentidao.regra = { cfg }
        Lentidao.enviar = { s, t, d -> avisos += Triple(s, t, d) }
        Lentidao.retirar()
    }

    @After fun limpar() { Lentidao.regra = { null }; Lentidao.enviar = null }

    @Test fun leOBloco() {
        assertNull("sem o bloco, nada é medido", lista("").lentidao)
        assertEquals("bloco vazio liga com o padrão", LentidaoConfig(), lista("\"lentidao\":{}").lentidao)
        assertNull(lista("\"lentidao\":{\"ativo\":false}").lentidao)
        val c = lista("\"lentidao\":{\"paginaSegundos\":2.5,\"chamadaSegundos\":0,\"travamentoSegundos\":0.01,\"repetirMinutos\":-3,\"maximoPorHora\":9999,\"ignorarChamadas\":[\" /Espera \",\"\"]}").lentidao!!
        assertEquals(2_500L, c.paginaMs)
        assertEquals("0 = nunca avisa", 0L, c.chamadaMs)
        assertEquals(500L, c.travamentoMs)
        assertEquals(0, c.repetirMinutos)
        assertEquals(200, c.maximoPorHora)
        assertEquals(listOf("/espera"), c.ignorarChamadas)
        assertTrue(lista("\"lentidao\":{\"ativo\":true}").chavesDesconhecidas.isEmpty())
    }

    @Test fun paginaLentaViraEventoEResumo() {
        ligar(LentidaoConfig())
        fun pagina(ms: Int, servidor: Int, url: String = "https://erp.exemplo.com/lento-$ms?cpf=123") =
            Lentidao.medida(erp, "webview", """{"t":"pagina","url":"$url","terminou":true,"totalMs":$ms,"redeMs":300,"servidorMs":$servidor,"arquivosMs":100,"telaMs":100}""", 0)
        pagina(1_000, 200); pagina(2_000, 900); pagina(12_000, 11_000)
        pagina(90_000, 1, "https://outro.site.com/x")
        assertEquals("só a que passou do limite, e só do endereço do sistema", 1, avisos.size)
        val (sistema, tipo, d) = avisos.first()
        assertEquals("ERP" to "pagina", sistema to tipo)
        assertEquals("servidor", d.getString("etapaMaisLenta"))
        assertEquals("sem parâmetros", "https://erp.exemplo.com/lento-12000", d.getString("url"))
        val r = Lentidao.retirar()!!.json(0).getJSONArray("sistemas").getJSONObject(0)
        assertEquals(3, r.getInt("paginas")); assertEquals(1, r.getInt("paginasLentas"))
        assertEquals(2_000L, r.getLong("tipicoMs")); assertEquals(12_000L, r.getLong("piorMs"))
        assertEquals("o resumo recomeça a cada envio", 0, Lentidao.retirar()!!.sistemas.size)
    }

    @Test fun chamadasETravamentos() {
        ligar(LentidaoConfig())
        Lentidao.medida(erp, "gecko", """{"t":"chamadas","url":"https://erp.exemplo.com/pedidos","n":10,"somaMs":12000,"piorMs":7000,"quantasLentas":1,
            "lentas":[{"url":"https://api.exemplo.com/salvar?t=1","totalMs":7000,"servidorMs":6500,"redeMs":500},{"url":"https://api.exemplo.com/rapida","totalMs":10}]}""", 0)
        assertEquals(1, avisos.size)
        assertEquals("https://api.exemplo.com/salvar", avisos[0].third.getString("url"))
        assertEquals("servidor", avisos[0].third.getString("etapaMaisLenta"))
        val travou = """{"t":"travou","url":"https://erp.exemplo.com/pedidos","ms":4000}"""
        Lentidao.medida(erp, "webview", travou, android.os.SystemClock.elapsedRealtime())
        assertEquals("um alert() aberto não é travamento", 1, avisos.size)
        Lentidao.medida(erp, "webview", travou, 0)
        assertEquals("pagina_travada", avisos[1].second)
        val m = Lentidao.retirar()!!.sistemas["ERP"]!!
        assertEquals(10, m.chamadas); assertEquals(1, m.chamadasLentas); assertEquals(1, m.travamentos)
    }

    @Test fun sistemaAbertoSemMedidaAparece() {
        ligar(LentidaoConfig())
        val antes = Lentidao.sessao()!!.sistemas.remove(erp.nome)
        Lentidao.medida(erp, "gecko", """{"t":"inicio","url":"https://erp.exemplo.com/"}""", 0)
        assertTrue(Lentidao.linhas().any { it.startsWith(erp.nome + ": aberto") })
        Lentidao.medida(erp, "gecko", """{"t":"pagina","url":"https://erp.exemplo.com/","totalMs":900}""", 0)
        assertTrue(Lentidao.linhas().any { it.startsWith(erp.nome + ": páginas em 0,9 s") })
        if (antes != null) Lentidao.sessao()!!.sistemas[erp.nome] = antes
    }

    @Test fun textoRuimNaoDerruba() {
        ligar(LentidaoConfig())
        for (t in listOf("", "x", "[]", "{}", """{"t":"pagina","url":"https://erp.exemplo.com/","totalMs":"NaN","redeMs":-5}""", """{"t":"chamadas","url":"https://erp.exemplo.com/","n":-1,"lentas":[1,null]}""", """{"t":"pagina","url":"https://erp.exemplo.com/a","totalMs":1e300}"""))
            Lentidao.medida(erp, "webview", t, 0)
        assertEquals("números com teto", 600_000L, Lentidao.retirar()!!.sistemas["ERP"]!!.piorPagina)
    }

    @Test fun semEventosSoResumo() {
        ligar(LentidaoConfig(eventos = false))
        Lentidao.abriuApp(9_000); Lentidao.travouApp(5_000, "a\nb")
        assertTrue(avisos.isEmpty())
        val app = Lentidao.retirar()!!.json(0).getJSONObject("app")
        assertEquals(9_000L, app.getLong("aberturaMs")); assertEquals(1, app.getInt("travamentos"))
        ligar(null)
        Lentidao.abriuApp(9_000)
        assertNull(Lentidao.retirar()); assertNull(Lentidao.sessao())
    }

    @Test fun naoRepeteOMesmoAviso() {
        val f = FreioLentidao(); val c = LentidaoConfig(repetirMinutos = 30, maximoPorHora = 3); val min = 60_000L
        assertEquals(0, f.passa("a", c, 0))
        assertNull(f.passa("a", c, 10 * min)); assertNull(f.passa("a", c, 20 * min))
        assertEquals("diz quantos segurou", 2, f.passa("a", c, 31 * min))
        assertEquals(0, f.passa("b", c, 32 * min))
        assertNull("teto por hora", f.passa("c", c, 33 * min))
        assertNotNull(f.passa("c", c, 61 * min))
    }

    @Test fun envioQueFalhouVoltaParaOProximo() {
        val velho = ResumoLentidao(1_000).apply { de("ERP").pagina(9_000, longArrayOf(1, 2, 3, 4), true); aberturaApp = 5 }
        val novo = ResumoLentidao(5_000).apply { de("ERP").pagina(1_000, longArrayOf(1, 0, 0, 0), false); travouApp(4_000) }
        val r = novo.devolver(velho)
        assertEquals(1_000L, r.desde); assertEquals(5L, r.aberturaApp); assertEquals(1, r.travamentosApp)
        assertEquals(2, r.sistemas["ERP"]!!.paginas); assertEquals(1, r.sistemas["ERP"]!!.paginasLentas); assertEquals(9_000L, r.sistemas["ERP"]!!.piorPagina)
    }

    @Test fun motivosDeEncerramento() {
        assertEquals("travou", VigiaApp.motivo(6, 400, 0))
        assertEquals("falta de memória", VigiaApp.motivo(3, 100, 0))
        assertNull("fora da tela é normal", VigiaApp.motivo(3, 400, 0))
        assertNull("o usuário fechou", VigiaApp.motivo(10, 100, 0))
        assertFalse("falha comum já vai como erro", VigiaApp.motivo(4, 100, 0) != null)
    }
}
