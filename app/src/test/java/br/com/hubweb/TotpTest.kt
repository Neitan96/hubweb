package br.com.hubweb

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
class TotpTest {
    private val chaveRfc = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ" // "12345678901234567890", a chave dos exemplos da RFC 6238

    private fun cfg(extra: String = "") =
        TotpConfig.parse(JSONObject("""{"chaves": [{"nome": "Ana", "segredo": "$chaveRfc"}] $extra}"""))!!

    @Test fun codigos_daRfc6238() {
        val k = Totp.chave(chaveRfc)!!
        // Os exemplos da RFC têm 8 dígitos; os 6 finais são o código de 6.
        mapOf(59L to "287082", 1111111109L to "081804", 1234567890L to "005924", 20000000000L to "353130")
            .forEach { (s, esperado) -> assertEquals(esperado, Totp.codigo(k, s / 30)) }
    }

    @Test fun chave_aceitaEspacosEMinusculas_recusaInvalida() {
        assertTrue(Totp.chave(chaveRfc)!!.contentEquals(Totp.chave("gezd gnbv gy3t qojq gezd gnbv gy3t qojq")!!))
        assertNull(Totp.chave("GEZD"))
        assertNull(Totp.chave("0189GEZDGNBVGY3TQOJQ"))
        assertNotNull(Totp.chave(Totp.gerarChave()))
    }

    @Test fun tolerancia_anteriorVale_antigoNao_eRepetidoNao() {
        val c = cfg()
        val k = Totp.chave(chaveRfc)!!
        val agora = 1_000_000_000L * 1000
        val passo = agora / 1000 / 30
        fun conferir(p: Long, usados: List<String> = emptyList()) = c.conferir(Totp.codigo(k, p), agora, usados, emptyList())
        val ok = conferir(passo) as TotpConfig.Resposta.Codigo
        assertEquals("Ana", ok.nome)
        assertTrue(conferir(passo - 1) is TotpConfig.Resposta.Codigo)
        assertTrue(conferir(passo + 1) is TotpConfig.Resposta.Codigo)
        assertTrue(conferir(passo - 2) is TotpConfig.Resposta.Recusado)
        assertTrue(conferir(passo, listOf(ok.uso)) is TotpConfig.Resposta.Repetido)
    }

    @Test fun codigoDeReserva_valeUmaVez() {
        val c = cfg(""", "codigosReservaSha256": ["${sha256Hex("RESERVA-1")}"]""")
        val r = c.conferir("RESERVA-1", 0, emptyList(), emptyList()) as TotpConfig.Resposta.Reserva
        assertTrue(c.conferir("RESERVA-1", 0, emptyList(), listOf(r.hash)) is TotpConfig.Resposta.Recusado)
    }

    @Test fun parse_limitesEPadroes() {
        val p = cfg()
        assertEquals(30, p.periodo); assertEquals(1, p.tolerancia); assertEquals(false, p.junto)
        val q = cfg(""", "periodoSegundos": 5, "tolerancia": 99, "modo": "junto", "painel": true""")
        assertEquals(15, q.periodo); assertEquals(10, q.tolerancia); assertTrue(q.junto); assertTrue(q.painel)
        assertNull(TotpConfig.parse(JSONObject("""{"ativo": false, "chaves": [{"segredo": "$chaveRfc"}]}""")))
        assertNull("sem chave válida não liga (trancaria o aparelho)", TotpConfig.parse(JSONObject("""{"chaves": [{"segredo": "x"}]}""")))
    }

    @Test fun endereco_doAutenticador() {
        val e = Totp.endereco("Hub Web", "Ana: TI", chaveRfc, 60)
        assertTrue(e, e.startsWith("otpauth://totp/Hub%20Web:Ana%3A%20TI?secret=$chaveRfc&issuer=Hub%20Web"))
        assertTrue(e.endsWith("&period=60"))
    }
}
