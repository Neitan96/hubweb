package br.com.hubweb

import android.os.Looper
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBuild

/** O download que a lista manda fazer, do começo ao fim, com um arquivo que não é o da Mozilla. Só no app padrão (sem `-Pcompleto`). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GeckoSozinhoTest {
    /** Remover com o motor em uso encerra o processo logo depois: a escolha precisa já estar no disco, ou o Gecko volta sozinho. */
    @Test fun remocaoFicaGravadaNaHora() {
        assumeTrue(BuildConfig.GECKO_SEPARADO)
        val ctx = RuntimeEnvironment.getApplication()
        val prefs = Prefs(ctx)
        val disco = java.io.File(ctx.dataDir, "shared_prefs/hubweb.xml")
        GeckoPacote.ligar(ctx, prefs)
        prefs.geckoQuerido = true
        assertTrue("name=\"geckoQuerido\" value=\"true\"" in disco.readText())
        assertTrue(GeckoPacote.remover(ctx, emUso = true))
        assertTrue("name=\"geckoQuerido\" value=\"false\"" in disco.readText())

        prefs.geckoTentativaEm = 12345L // gravado com apply()
        prefs.gravarJa()
        assertTrue("value=\"12345\"" in disco.readText())
    }

    @Test fun baixaRecusaEEspera() {
        assumeTrue(BuildConfig.GECKO_SEPARADO)
        ShadowBuild.setSupportedAbis(arrayOf("arm64-v8a"))
        val ctx = RuntimeEnvironment.getApplication()
        val prefs = Prefs(ctx)
        MockWebServer().use { s ->
            repeat(3) { s.enqueue(MockResponse().setBody("não é o Gecko")) }
            var regra = RegraGecko(instalar = true, url = s.url("/").toString() + "{versao}.aar", somenteWifi = false)
            GeckoPacote.ligar(ctx, prefs)
            GeckoPacote.regra = { regra }
            val fins = mutableListOf<String>()
            fun tick(agora: Long) {
                assertFalse(GeckoPacote.verificar(ctx, 0, agora) { fins += it })
                val limite = System.currentTimeMillis() + 10_000
                while (GeckoPacote.progresso >= 0 && System.currentTimeMillis() < limite) { Thread.sleep(20); shadowOf(Looper.getMainLooper()).idle() }
            }
            val t = 10_000_000_000L
            tick(t)
            assertEquals(1, fins.size)
            assertTrue(fins[0], "SHA-256" in fins[0])
            assertEquals("/${BuildConfig.GECKO_VERSAO}.aar", s.takeRequest().path)
            val e = GeckoPacote.estadoJson(ctx)
            assertFalse(e.getBoolean("instalado"))
            assertTrue(e.isNull("versao"))
            assertEquals(fins[0], e.getString("erro"))
            assertEquals(0L, GeckoPacote.ocupa(ctx)) // nada do arquivo recusado fica no aparelho

            tick(t + 60_000)
            assertEquals("espera antes de tentar de novo", 1, s.requestCount)
            tick(t + 31 * 60_000)
            assertEquals(2, s.requestCount)
            regra = regra.copy(espacoMinimoMb = 0)
            tick(t + 32 * 60_000)
            assertEquals("a lista mudou: tenta na hora", 3, s.requestCount)

            regra = RegraGecko(espacoMinimoMb = RegraGecko.ESPACO_MAXIMO_MB * 100, url = regra.url)
            assertTrue("Memória insuficiente" in GeckoPacote.instalar(ctx))
            regra = RegraGecko(instalar = false)
            assertTrue("não permite" in GeckoPacote.instalar(ctx))
            assertEquals(3, s.requestCount)
        }
        GeckoPacote.regra = { RegraGecko() }
    }
}
