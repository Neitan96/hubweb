package br.com.hubweb

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ComandosAparelhoTest {
    private fun ler(json: String) = Comando.parse(JSONObject(json), "x")

    @Test fun camposNovos() {
        assertEquals(100, ler("""{"tipo":"ajustarVolume","nivel":250}""")!!.nivel)
        assertEquals(30, ler("""{"tipo":"ajustarBrilho","nivel":"30"}""")!!.nivel)
        assertNull(ler("""{"tipo":"ajustarBrilho"}""")!!.nivel)
        assertNull("volume sem nível é recusado", ler("""{"tipo":"ajustarVolume"}"""))
        assertNull("áudio só por http(s)", ler("""{"tipo":"tocarAudio","url":"file:///data/x"}"""))
        assertNull(ler("""{"tipo":"falarTexto"}"""))
        assertTrue(Comando.TIPOS.keys.containsAll(Comando.SO_ADMINISTRADOR))
    }

    @Test fun testeDeConexaoNaoMandaDados() {
        val a = ComandosAparelho.alvosDoTeste(
            "https://lista.exemplo.com/x?chave=1",
            listOf("ERP" to "https://ana:senha@erp.exemplo.com:8443/a?u=ana", "Outro" to "https://lista.exemplo.com/y", "Torto" to "nada"),
        )
        assertEquals(listOf("lista" to "https://lista.exemplo.com/", "ERP" to "https://erp.exemplo.com:8443/"), a)
        assertEquals("ok: a: 5 ms", ComandosAparelho.resumoDoTeste(listOf("a" to (true to "5 ms"))))
        assertEquals("1 de 2 sem resposta: b: não respondeu a tempo · a: 5 ms", ComandosAparelho.resumoDoTeste(listOf("a" to (true to "5 ms"), "b" to (false to "não respondeu a tempo"))))
    }

    /** Pela tela de verdade, com as peças ligadas. */
    @Test fun executaNaTela() {
        val app = RuntimeEnvironment.getApplication()
        val prefs = Prefs(app)
        prefs.permsAsked = true
        fun lista(nome: String) = """{"apps":[{"nome":"$nome","urlInicial":"https://exemplo.com/"}]}"""
        ConfigRepo(app, prefs).apply { salvarLocal(lista("Um")); salvarLocal(lista("Dois")) }
        val tela = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            fun <T> campo(n: String): T {
                @Suppress("UNCHECKED_CAST")
                return MainActivity::class.java.getDeclaredField(n).apply { isAccessible = true }.get(tela.get()) as T
            }
            val repo = campo<ConfigRepo>("repo")
            val comandos = campo<Comandos>("comandos")
            fun rodar(json: String) = comandos.executar(ler(json)!!)
            fun nomes() = repo.items.joinToString { it.nome }

            assertEquals("ok", rodar("""{"tipo":"desativarSistemas","texto":"Em manutenção"}"""))
            assertEquals("", nomes())
            assertEquals("Em manutenção", repo.mensagemBloqueio)
            assertTrue("vale depois de reabrir", ConfigRepo(app, prefs).apply { loadCache() }.bloqueado)
            assertEquals("ok", rodar("""{"tipo":"reativarSistemas"}"""))
            assertEquals("Dois", nomes())

            assertTrue(rodar("""{"tipo":"voltarConfiguracao"}""").startsWith("ok"))
            assertEquals("Um", nomes())
            assertEquals("já usa a configuração Local", rodar("""{"tipo":"usarLocal"}"""))
            assertEquals("sem a URL da lista", rodar("""{"tipo":"usarServidor"}"""))

            repeat(5) { prefs.tentarAcesso({ "x" }) { false } }
            assertTrue(prefs.senhaBloqueadaAte > 0)
            assertEquals("ok", rodar("""{"tipo":"liberarConfiguracoes"}"""))
            assertEquals(0L, prefs.senhaBloqueadaAte)

            assertEquals("ok", rodar("""{"tipo":"definirVariavel","variavel":"turno","valor":"noite"}"""))
            assertEquals("ok: 1 apagadas", rodar("""{"tipo":"apagarVariaveis"}"""))
            assertEquals("ok", rodar("""{"tipo":"ajustarBrilho","nivel":0}"""))
            assertEquals(0.05f, tela.get().window.attributes.screenBrightness, 0.001f)
            assertEquals("ok", rodar("""{"tipo":"ajustarBrilho"}"""))
            assertEquals(-1f, tela.get().window.attributes.screenBrightness, 0.001f)
            assertEquals("ok", rodar("""{"tipo":"ajustarVolume","nivel":50}"""))
            assertTrue(rodar("""{"tipo":"apagarBaixados"}""").startsWith("ok"))
            assertEquals("o chat está desligado", rodar("""{"tipo":"apagarConversa"}"""))
            assertEquals("o sistema não estava aberto", rodar("""{"tipo":"fecharSistema","sistema":"um"}"""))
            assertEquals("a lista não tem notificacoes com url", rodar("""{"tipo":"consultarNotificacoes"}"""))
            assertTrue(rodar("""{"tipo":"reiniciarAparelho"}""").contains("device owner"))
            assertEquals("aguardando leitura", rodar("""{"tipo":"mensagem","texto":"oi"}"""))
            assertEquals("ok", rodar("""{"tipo":"fecharAvisos"}"""))
            assertEquals("nenhum aviso na tela", rodar("""{"tipo":"fecharAvisos"}"""))
            assertFalse(repo.bloqueado)
        } finally {
            tela.pause().stop().destroy()
        }
    }
}
