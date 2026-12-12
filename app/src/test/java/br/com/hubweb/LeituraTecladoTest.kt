package br.com.hubweb

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LeituraTecladoTest {
    private val leitura = LeituraTeclado()

    @Test fun juntaAteOEnter() {
        "ABC1".forEachIndexed { i, c -> assertNull(leitura.caracteres(c.toString(), 1_000L + i)) }
        assertEquals("ABC1", leitura.fim(1_010))
        assertNull(leitura.fim(1_020))
    }

    @Test fun pausaLonga_descartaOQueSobrou() {
        leitura.caracteres("X", 1_000)
        leitura.caracteres("Y", 10_000)
        assertEquals("Y", leitura.fim(10_001))
        leitura.caracteres("Z", 20_000)
        assertNull(leitura.fim(30_000))
    }

    @Test fun textoInteiroComFimDeLinha() {
        assertEquals("ABC", leitura.caracteres("ABC\n", 1_000))
    }

    @Test fun codigoDaLista_soValeSeForHash() {
        fun ler(v: String) = SegurancaConfig.parse(JSONObject().put("configuracoes", JSONObject().put("codigoSha256", v)))!!.configuracoes!!.codigoSha256
        assertEquals(sha256Hex("abc"), ler(sha256Hex("abc").uppercase()))
        assertNull(ler("abc"))
    }
}
