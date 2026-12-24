package br.com.hubweb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GeckoAberturaTest {
    private var agora = 1_000L
    private fun nova() = GeckoAbertura { agora }

    @Test fun contaOTempoDeCadaEtapa() {
        val a = nova()
        agora += 1_200; a.motorPronto()
        assertEquals(GeckoAbertura.Etapa.DADOS, a.etapa)
        agora += 300; a.pediuPagina()
        a.comecou("about:blank")
        assertNull("a página vazia não conta", a.apareceu())
        a.comecou("https://x/")
        agora += 8_000
        assertEquals("9,5 s (navegador 1,2 s, dados 0,3 s, página 8,0 s)", a.apareceu())
        assertNull("só a primeira vez", a.apareceu())
        assertFalse("depois de aparecer, falha é da navegação", a.falhou(true))
    }

    @Test fun tentaDeNovoSoUmaVez() {
        val a = nova()
        a.motorPronto(); a.pediuPagina(); a.comecou("https://x/")
        assertTrue(a.falhou(true))
        assertEquals(GeckoAbertura.Etapa.DE_NOVO, a.etapa)
        a.comecou("data:erro")
        assertNull("a página de erro não é o sistema", a.apareceu())
        a.pediuPagina(); a.comecou("https://x/")
        assertTrue(a.apareceu()!!.endsWith(", com nova tentativa)"))

        val b = nova()
        b.motorPronto(); b.pediuPagina()
        assertFalse("certificado, endereço inválido: não adianta repetir", b.falhou(false))
        assertTrue(b.falhou(true))
        b.pediuPagina()
        assertFalse(b.falhou(true))
    }

    @Test fun quandoPreparar() {
        assertTrue(GeckoAbertura.preparar(null, 2_700, false))
        assertFalse(GeckoAbertura.preparar(null, 1_800, false))
        assertTrue(GeckoAbertura.preparar(true, 1_800, false))
        assertFalse(GeckoAbertura.preparar(false, 8_000, false))
        assertFalse("não pode derrubar o app a cada abertura", GeckoAbertura.preparar(true, 8_000, true))
        fun lida(s: String) = ConfigRepo.parseConfig("""{"sistemas":{$s},"apps":[{"nome":"ERP","urlInicial":"https://erp.exemplo.com"}]}""").prepararGecko
        assertEquals(false, lida("\"prepararGecko\":false"))
        assertNull(lida(""))
    }
}
