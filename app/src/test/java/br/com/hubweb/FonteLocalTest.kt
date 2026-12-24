package br.com.hubweb

import java.io.File
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class FonteLocalTest {
    private val ctx = org.robolectric.RuntimeEnvironment.getApplication()
    private lateinit var prefs: Prefs
    private lateinit var repo: ConfigRepo

    @Before fun iniciar() {
        prefs = Prefs(ctx)
        Relogio.iniciar(prefs)
        repo = ConfigRepo(ctx, prefs)
    }

    private fun lista(extra: String = "") = """{"apps": [{"nome": "A", "urlInicial": "https://a.exemplo"}] $extra}"""

    private fun esperar(condicao: () -> Boolean) {
        repeat(100) { ShadowLooper.idleMainLooper(); if (condicao()) return; Thread.sleep(50) }
        assertTrue("tempo esgotado", condicao())
    }

    @Test fun invalido_mostraErroEMantemOAnterior() {
        assertNull(repo.salvarLocal(lista()))
        assertNotNull(repo.salvarLocal("{ isto não é json"))
        assertEquals(listOf("A"), repo.items.map { it.nome })
        assertTrue(prefs.modoLocal)
        assertEquals(lista(), repo.textoAtual())
    }

    @Test fun sobreviveAoReinicio_eIgnoraDesativacaoEPrazo() {
        assertNull(repo.salvarLocal(lista(""", "desativacao": {"ativo": true, "semListaHoras": 1}""")))
        prefs.listaOkEm = 1
        val outro = ConfigRepo(ctx, prefs).also { it.loadCache(); it.atualizarRelogio() }
        assertFalse(outro.bloqueado)
        assertEquals(1, outro.items.size)
    }

    @Test fun senhaDoJsonLocal_naoFicaAoTirar() {
        val com = EdicaoLocal.comSenha(lista(), "1234")
        assertNull(repo.salvarLocal(com))
        assertTrue(Senhas.confere("1234", prefs.passSha256))
        assertNull(repo.salvarLocal(EdicaoLocal.comSenha(com, "")))
        assertFalse(prefs.hasPassword)
    }

    @Test fun exigirSenhaSemSenha_naoTrancaNoLocal() {
        assertNull(repo.salvarLocal(lista(""", "seguranca": {"telaConfiguracoes": {"exigirSenha": true}}""")))
        assertFalse(AcessoConfiguracoes(prefs).trancado)
    }

    @Test fun voltarAoServidor_naoLevaASenhaLocal() {
        repo.salvarLocal(EdicaoLocal.comSenha(lista(), "1234"))
        repo.usarServidor()
        assertFalse(prefs.modoLocal)
        assertFalse(prefs.hasPassword)
        assertTrue(repo.items.isEmpty())
    }

    @Test fun novaUrl_passaParaOServidorSoComRespostaValida() {
        MockWebServer().use { s ->
            s.enqueue(MockResponse().setResponseCode(500))
            s.enqueue(MockResponse().setBody("""{"apps": [{"nome": "Do servidor", "urlInicial": "https://b.exemplo"}]}"""))
            s.start()
            val url = s.url("/lista").toString()
            assertNull(repo.salvarLocal(lista(""", "configuracao": {"novaUrl": "$url"}""")))
            prefs.listaTentativaEm = 0
            repo.refresh(force = true)
            esperar { repo.error != null }
            assertTrue(prefs.modoLocal)
            prefs.listaTentativaEm = 0
            repo.refresh(force = true)
            esperar { !prefs.modoLocal }
            assertEquals(url, prefs.configUrl)
            assertEquals(listOf("Do servidor"), repo.items.map { it.nome })
        }
    }

    @Test fun entrada_reconheceJsonEEndereco() {
        assertTrue(EntradaLocal.ler(" [ ] ") is EntradaLocal.Json)
        assertTrue(EntradaLocal.ler("https://x.y/lista.json") is EntradaLocal.Endereco)
        assertTrue(EntradaLocal.ler("javascript:alert(1)") is EntradaLocal.Invalida)
        assertTrue(EntradaLocal.ler("file:///etc/hosts") is EntradaLocal.Invalida)
    }

    @Test fun qr_compactaOuRecusa() {
        assertEquals("""{"apps":[]}""", EdicaoLocal.paraQr(EdicaoLocal.MODELO))
        assertNull(EdicaoLocal.paraQr("""{"apps": [], "rodape": "${"x".repeat(3000)}"}"""))
    }

    @Test fun historico_guardaAsDezUltimasSemRepetir() {
        val h = HistoricoConfig(File(ctx.cacheDir, "h"))
        h.guardar("a", 5); h.guardar("a", 6)
        assertEquals(1, h.versoes().size)
        repeat(12) { h.guardar("v$it", 1) } // relógio atrasado: a ordem se mantém
        assertEquals(10, h.versoes().size)
        assertEquals("v11", h.texto(h.versoes().first().id))
        assertNull(h.texto("../../segredo"))
    }

    @Test fun pbkdf2_daOMesmoResultadoDeOutrasLinguagens() {
        val sal = ByteArray(16) { it.toByte() }
        assertTrue(Senhas.gerar("ação 123", sal, 1000).endsWith("44f398a8e4e951fb1d33e3bfbcbd97a8c33436740cca3ae7c88da8f5673c545c")) // hashlib do Python
    }
}
