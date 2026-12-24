package br.com.hubweb

import java.util.zip.GZIPInputStream
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** `telemetria.modo: "delta"` e `compactar`. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TelemetriaDeltaTest {
    private fun j(t: String) = JSONObject(t)

    /** O que o servidor faz com o pedaço (RFC 7386). */
    private fun aplicar(base: JSONObject, p: JSONObject): JSONObject {
        for (k in p.keys()) {
            val v = p.get(k)
            when {
                p.isNull(k) -> base.remove(k)
                v is JSONObject -> base.put(k, aplicar(base.optJSONObject(k) ?: JSONObject(), v))
                else -> base.put(k, v)
            }
        }
        return base
    }

    private fun ordenado(o: JSONObject): String = o.keys().asSequence().sorted().joinToString(",", "{", "}") { k ->
        k + ":" + ((o.get(k) as? JSONObject)?.let(::ordenado) ?: o.get(k).toString())
    }

    private val a = j("""{"timestamp":"1","bateria":{"nivel":80,"fonte":"usb","tensaoMv":4000},"rede":{"tipo":"wifi","ssid":"A"},"colaborador":{"nome":"X"},"usuarios":[{"s":1}],"uso":{"periodoSegundos":60},"localizacao":null}""")
    private val b = j("""{"timestamp":"2","bateria":{"nivel":79,"fonte":null,"tensaoMv":4000},"rede":{"tipo":"wifi","ssid":"A"},"colaborador":null,"usuarios":[],"uso":{"periodoSegundos":60},"localizacao":{"lat":1.5}}""")

    @Test fun oPedacoReconstroiOEnvioInteiro() {
        val d = TelemetriaDelta()
        val e1 = d.montar(a, 60, 0)
        assertEquals("completo", e1.modo)
        assertNull(e1.base)
        assertTrue("o completo leva os nulos, como sempre", e1.payload.has("localizacao"))
        d.terminou(e1, true, 0)
        val e2 = d.montar(b, 60, 1_000)
        assertEquals("delta", e2.modo)
        assertEquals(e1.id, e2.base)
        assertFalse("rede não mudou", e2.payload.has("rede"))
        assertFalse(e2.payload.getJSONObject("bateria").has("tensaoMv"))
        assertTrue("saiu: vai como null", e2.payload.isNull("colaborador") && e2.payload.has("colaborador"))
        assertTrue("o uso é do período: vai mesmo igual", e2.payload.has("uso"))
        assertEquals(ordenado(TelemetriaDelta.semNulos(b)), ordenado(aplicar(TelemetriaDelta.semNulos(a), e2.payload)))
    }

    @Test fun voltaACompletoQuandoPrecisa() {
        val d = TelemetriaDelta()
        fun certo(agora: Long, completo: Boolean = false) = d.montar(a, 10, agora, completo).also { d.terminou(it, true, agora) }.modo
        assertEquals("completo", certo(0))
        assertEquals("delta", certo(60_000))
        assertEquals("o prazo conta do último completo", "completo", certo(600_000))
        assertEquals("delta", certo(660_000))
        assertEquals("pedido à mão", "completo", certo(670_000, true))
        val falhou = d.montar(b, 10, 680_000)
        assertEquals("delta", falhou.modo)
        d.terminou(falhou, false, 680_000)
        assertEquals("depois de uma falha", "completo", certo(690_000))
        d.montar(b, 10, 700_000) // ainda sem resposta
        assertEquals("com outro no ar", "completo", d.montar(b, 10, 701_000).modo)
        d.esquecer()
        assertEquals("completo", certo(710_000))
        assertEquals("relógio do aparelho voltou", "completo", certo(700_000))
    }

    @Test fun respostaDoServidor() {
        assertTrue(TelemetriaDelta.pediuCompleta("""{"pedirCompleta":true}"""))
        for (t in listOf("", "ok", "[]", "{}", """{"pedirCompleta":false}""")) assertFalse(t, TelemetriaDelta.pediuCompleta(t))
    }

    @Test fun gzipAbreIgual() {
        val t = a.toString().repeat(50).toByteArray()
        val z = TelemetriaDelta.gzip(t)
        assertTrue(z.size < t.size / 3)
        assertEquals(String(t), String(GZIPInputStream(z.inputStream()).readBytes()))
    }

    @Test fun chaves() {
        fun tel(extra: String) = ConfigRepo.parseConfig("""{"monitoramento":{"telemetria":{"url":"https://x.exemplo.com/t"$extra}},"apps":[]}""").telemetria!!
        tel("").let { assertFalse(it.delta); assertFalse(it.compactar); assertEquals(60, it.completoMinutos) }
        tel(""","modo":"Delta","compactar":true,"completoMinutos":1""").let { assertTrue(it.delta); assertTrue(it.compactar); assertEquals(5, it.completoMinutos) }
        assertFalse(tel(""","modo":"outro"""").delta)
    }
}
