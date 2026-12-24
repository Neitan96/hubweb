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

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class AcessoTest {
    private val prefs = Prefs(org.robolectric.RuntimeEnvironment.getApplication()).also { Relogio.iniciar(it) }

    @Test fun leituraPreencheOCampoQueFalta() {
        assertEquals("só senha", CamposAcesso("1234", "", true), CamposAcesso.ler(" 1234\n", "", "", true, false))
        assertEquals("só código", CamposAcesso("", "reserva1", true), CamposAcesso.ler("reserva1", "", "", false, true))
        assertEquals("os dois: falta o código", CamposAcesso("1234", "", false), CamposAcesso.ler("1234", "", "", true, true))
        assertEquals("os dois: código já digitado", CamposAcesso("1234", "123456", true), CamposAcesso.ler("1234", "", "123456", true, true))
        assertEquals("os dois: senha já digitada", CamposAcesso("1234", "reserva1", true), CamposAcesso.ler("reserva1", "1234", "", true, true))
        assertFalse("leitura em branco", CamposAcesso.ler("  ", "", "", true, false).enviar)
    }

    @Test fun senhaLidaAbre_eErradaContaTentativa() {
        prefs.passSha256 = sha256Hex("1234")
        val a = AcessoConfiguracoes(prefs)
        assertTrue("1/" in a.verificar("9999", "").orEmpty())
        assertNull(a.verificar("1234", ""))
    }

    private val segredo = "JBSWY3DPEHPK3PXPJBSWY3DPEHPK3PXP"
    private fun totp(modo: String) { prefs.totpJson = """{"modo": "$modo", "chaves": [{"nome": "TI", "segredo": "$segredo"}]}""" }
    private fun codigoAgora() = Totp.codigo(Totp.chave(segredo)!!, Relogio.agora() / 1000 / 30)

    @Test fun alternativa_valeASenhaOuOCodigo() {
        prefs.passSha256 = sha256Hex("1234")
        totp("alternativa")
        val a = AcessoConfiguracoes(prefs)
        assertTrue(a.umOuOutro)
        assertNull("senha", a.verificar("1234", "1234"))
        assertTrue("a senha não gasta código", prefs.totpUsados.isEmpty())
        val c = codigoAgora()
        assertNull("código", a.verificar(c, c))
        assertTrue("o código não vale de novo", "já foi usado" in a.verificar(c, c).orEmpty())
        assertNotNull("nenhum dos dois", a.verificar("9999", "9999"))
        assertNotNull("vazio", a.verificar("", ""))
    }

    @Test fun junto_continuaPedindoOsDois() {
        prefs.passSha256 = sha256Hex("1234")
        totp("junto")
        val a = AcessoConfiguracoes(prefs)
        assertFalse(a.umOuOutro)
        assertNotNull("só a senha", a.verificar("1234", ""))
        assertNotNull("só o código", a.verificar("", codigoAgora()))
        assertNull("os dois", a.verificar("1234", codigoAgora()))
    }

    @Test fun semSenhaNaLista_soOCodigo() {
        totp("alternativa")
        val a = AcessoConfiguracoes(prefs)
        assertFalse(a.umOuOutro || a.pedeSenha)
        assertNotNull(a.verificar("", ""))
        assertNull(a.verificar("", codigoAgora()))
    }

    @Test fun etiqueta() {
        val a = AcessoConfiguracoes(prefs, { sha256Hex("ETIQUETA-1") })
        assertTrue(a.ehEtiqueta("ETIQUETA-1\n"))
        assertFalse(a.ehEtiqueta("1234"))
        assertFalse("lista sem codigoSha256", AcessoConfiguracoes(prefs).ehEtiqueta("ETIQUETA-1"))
    }

    @Test fun botaoPeloJson() {
        fun botao(json: String) = SegurancaConfig.parse(JSONObject("""{"configuracoes": $json}"""))!!.configuracoes!!.botaoCamera
        assertTrue(botao("{}"))
        assertFalse(botao("""{"botaoCamera": false}"""))
        assertNotNull(AcessoConfiguracoes(prefs, botaoCamera = { true }).leitor)
        assertNull(AcessoConfiguracoes(prefs, botaoCamera = { false }).leitor)
    }
}
