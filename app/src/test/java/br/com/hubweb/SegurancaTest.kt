package br.com.hubweb

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Bloco `seguranca` da lista, avaliação da rede e da cerca, e a hora do servidor. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SegurancaTest {
    private fun seg(json: String) = SegurancaConfig.parse(JSONObject(json))!!

    // ---------------------------------------------------------------- redes

    @Test fun semBlocoSeguranca_naoHaConfiguracao() {
        assertNull(SegurancaConfig.parse(null))
    }

    @Test fun redes_semNenhumaPermitida_ficaInativo() {
        assertNull(seg("""{"redes":{"permitidas":[]}}""").redes)
        assertNull(seg("""{"redes":{"acao":"bloquear"}}""").redes)
    }

    @Test fun redes_padroes_e_formas_de_escrever() {
        val r = seg("""{"redes":{"permitidas":["EMPRESA", {"ssid":"LOJA","bssid":["AA:BB:CC:*","11:22:33:44:55:66"]}]}}""").redes!!
        assertEquals(2, r.permitidas.size)
        assertEquals("bloquear", r.acao)
        assertEquals(30, r.tolerarSegundos)
        assertFalse(r.dadosMoveis); assertTrue(r.ethernet)
        assertEquals("permitir", r.semRede)
        assertNull(r.semLeitura)                                   // vale a escolha das Configurações
        assertEquals(listOf("aa:bb:cc:*", "11:22:33:44:55:66"), r.permitidas[1].bssid)
    }

    @Test fun redes_limites_e_valores() {
        val r = seg("""{"redes":{"permitidas":["X"],"acao":"avisar","tolerarSegundos":99999,"semLeitura":"BLOQUEAR","semRede":"bloquear","dadosMoveis":true}}""").redes!!
        assertEquals("avisar", r.acao); assertEquals(3600, r.tolerarSegundos)
        assertEquals("bloquear", r.semLeitura); assertEquals("bloquear", r.semRede); assertTrue(r.dadosMoveis)
    }

    private fun redes(json: String) = seg("""{"redes":$json}""").redes!!

    @Test fun avaliar_wifi_porNome() {
        val r = redes("""{"permitidas":["EMPRESA","LOJA-*"]}""")
        assertEquals(Avaliacao.OK, r.avaliar(RedeAtual.Wifi("EMPRESA", null)))
        assertEquals(Avaliacao.OK, r.avaliar(RedeAtual.Wifi("LOJA-02", null)))   // curinga
        assertEquals(Avaliacao.VIOLA, r.avaliar(RedeAtual.Wifi("empresa", null))) // o nome diferencia maiúsculas
        assertEquals(Avaliacao.VIOLA, r.avaliar(RedeAtual.Wifi("CAFE", null)))
        assertEquals(Avaliacao.ILEGIVEL, r.avaliar(RedeAtual.Wifi(null, null)))   // sem permissão de localização
    }

    @Test fun avaliar_wifi_porBssid() {
        val r = redes("""{"permitidas":[{"ssid":"EMPRESA","bssid":["aa:bb:cc:*"]}]}""")
        assertEquals(Avaliacao.OK, r.avaliar(RedeAtual.Wifi("EMPRESA", "aa:bb:cc:01:02:03")))
        assertEquals(Avaliacao.VIOLA, r.avaliar(RedeAtual.Wifi("EMPRESA", "de:ad:be:ef:00:01"))) // ponto de acesso falso
        assertEquals(Avaliacao.ILEGIVEL, r.avaliar(RedeAtual.Wifi("EMPRESA", null)))
    }

    @Test fun avaliar_outrasRedes() {
        val padrao = redes("""{"permitidas":["X"]}""")
        assertEquals(Avaliacao.VIOLA, padrao.avaliar(RedeAtual.Movel))
        assertEquals(Avaliacao.OK, padrao.avaliar(RedeAtual.Cabo))
        assertEquals(Avaliacao.OK, padrao.avaliar(RedeAtual.Nenhuma))
        val rigida = redes("""{"permitidas":["X"],"dadosMoveis":true,"ethernet":false,"semRede":"bloquear"}""")
        assertEquals(Avaliacao.OK, rigida.avaliar(RedeAtual.Movel))
        assertEquals(Avaliacao.VIOLA, rigida.avaliar(RedeAtual.Cabo))
        assertEquals(Avaliacao.VIOLA, rigida.avaliar(RedeAtual.Nenhuma))
    }

    // ---------------------------------------------------------------- cerca

    @Test fun cerca_leitura_e_validacao() {
        val c = seg("""{"cerca":{"locais":[{"nome":"Matriz","latitude":-23.55,"longitude":-46.63,"raioMetros":1},{"latitude":99,"longitude":0},{"latitude":1}]}}""").cerca!!
        assertEquals(1, c.locais.size)                    // as coordenadas inválidas saem
        assertEquals(10, c.locais[0].raioMetros)          // raio mínimo
        assertEquals("bloquear", c.acao); assertEquals(60, c.tolerarSegundos); assertEquals(15, c.idadeMaximaMinutos)
        assertNull(c.semLocalizacao)
        assertNull(seg("""{"cerca":{"locais":[]}}""").cerca)
    }

    @Test fun cerca_dentro_e_fora_comImprecisao() {
        val c = seg("""{"cerca":{"locais":[{"latitude":-23.55052,"longitude":-46.633308,"raioMetros":300}]}}""").cerca!!
        assertTrue(c.dentro(-23.55052, -46.633308, 5f))        // no centro
        assertTrue(c.dentro(-23.5520, -46.633308, 5f))         // ~150 m ao sul
        assertFalse(c.dentro(-23.5600, -46.633308, 5f))        // ~1 km
        assertTrue(c.dentro(-23.5560, -46.633308, 400f))       // ~600 m, mas a imprecisão de 400 m dá o benefício da dúvida
    }

    // ---------------------------------------------------------------- aparelho adulterado

    @Test fun adulterado_padroes_e_filtro() {
        val a = seg("""{"adulterado":{}}""").adulterado!!
        assertEquals("avisar", a.acao)
        assertEquals(AdulteradoConfig.PADRAO, a.verificar)
        val b = seg("""{"adulterado":{"acao":"bloquear","verificar":["vpn","proxy","inexistente"]}}""").adulterado!!
        assertEquals("bloquear", b.acao); assertEquals(setOf("vpn", "proxy"), b.verificar)
        assertNull(a.assinaturaSha256)
        val h = "AB".repeat(32)
        assertEquals(h.lowercase(), seg("""{"adulterado":{"assinaturaSha256":"$h"}}""").adulterado!!.assinaturaSha256)
        assertNull(seg("""{"adulterado":{"assinaturaSha256":"curto"}}""").adulterado!!.assinaturaSha256)
    }

    // ---------------------------------------------------------------- Configurações, relógio, captura

    @Test fun configuracoes_padroes_e_limites() {
        val c = seg("""{"configuracoes":{}}""").configuracoes!!
        assertEquals(5, c.tentativasMaximas); assertEquals(5, c.bloqueioMinutos); assertEquals(0, c.trancarAposMinutos); assertFalse(c.exigirSenha)
        val d = seg("""{"configuracoes":{"tentativasMaximas":0,"bloqueioMinutos":99999,"trancarAposMinutos":10,"exigirSenha":true}}""").configuracoes!!
        assertEquals(1, d.tentativasMaximas); assertEquals(1440, d.bloqueioMinutos); assertEquals(10, d.trancarAposMinutos); assertTrue(d.exigirSenha)
        assertNull(seg("{}").configuracoes)
    }

    @Test fun relogio_e_captura() {
        assertEquals(5, seg("{}").alertarDesvioMinutos)
        assertEquals(0, seg("""{"relogio":{"alertarDesvioMinutos":0}}""").alertarDesvioMinutos)
        assertEquals(1440, seg("""{"relogio":{"alertarDesvioMinutos":99999}}""").alertarDesvioMinutos)
        assertFalse(seg("{}").bloquearCapturaTela)
        assertTrue(seg("""{"bloquearCapturaTela":true}""").bloquearCapturaTela)
    }

    // ---------------------------------------------------------------- hora do servidor

    @Test fun relogio_servidorAdiantado_oAppConsideraAdiantado() {
        val t = System.currentTimeMillis()
        Relogio.atualizar(t + 600_000L, t, t)          // o servidor está 10 min à frente
        val desvio = Relogio.desvioMs
        assertTrue("desvio $desvio", desvio in 598_000L..603_000L)
        assertTrue(Relogio.sincronizado)
        assertTrue(Relogio.resumo().contains("atrás do servidor"))
    }

    @Test fun relogio_servidorAtrasado() {
        val t = System.currentTimeMillis()
        Relogio.atualizar(t - 300_000L, t, t)
        assertTrue(Relogio.desvioMs in -302_000L..-297_000L)
        assertTrue(Relogio.resumo().contains("à frente do servidor"))
    }

    @Test fun relogio_ignoraRespostaSemData() {
        val t = System.currentTimeMillis()
        Relogio.atualizar(t + 60_000L, t, t)
        val antes = Relogio.desvioMs
        Relogio.atualizar(0L, t, t)                    // sem cabeçalho Date
        assertEquals(antes / 1000, Relogio.desvioMs / 1000)
        assertNotNull(Relogio.agora())
    }
}
