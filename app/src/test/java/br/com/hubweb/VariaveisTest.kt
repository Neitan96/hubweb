package br.com.hubweb

import org.robolectric.RuntimeEnvironment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VariaveisTest {
    private fun ler(raiz: String, extra: String) = ConfigRepo.parseConfig(
        """{$raiz"apps":[{"nome":"ERP","urlInicial":"https://erp.exemplo.com",$extra}]}""",
    )

    private fun variaveis() = Variaveis(Prefs(RuntimeEnvironment.getApplication()).also { it.usersJson = "" })

    @Test fun capturas_eOUsuarioAntigo() {
        val itens = ler(
            "",
            """"capturas":[{"variavel":"Filial","tipo":"elemento","seletor":"#f","envio":"periodico","envioSegundos":5}],
               "usuario":{"tipo":"formulario"}""",
        ).items.single()
        assertEquals(listOf("filial", "usuario"), itens.capturas.map { it.variavel })
        assertEquals(CapturaConfig.PERIODICO, itens.capturas[0].envio)
        assertEquals(30, itens.capturas[0].envioSegundos)
        assertEquals(CapturaConfig.IMEDIATO, itens.capturas[1].envio)
        // Com a variável "usuario" em `capturas`, o bloco antigo é ignorado.
        val novo = ler("", """"capturas":[{"variavel":"usuario","tipo":"titulo"}],"usuario":{"tipo":"formulario"}""").items.single()
        assertEquals(listOf("titulo"), novo.capturas.map { it.tipo })
        assertEquals(CapturaConfig.LOCAL, novo.capturas[0].envio)
    }

    @Test fun fixas_requer_eComando() {
        val c = ler(
            """"variaveis":{"Filial":"012","ruim nome":"x"},
               "automacao":{"comandos":[{"id":"1","tipo":"definirVariavel","variavel":"turno","valor":"noite"},
                                        {"id":"2","tipo":"definirVariavel","variavel":"turno"}]},""",
            """"requer":["filial",{"variavel":"usuario","mensagem":"Entre"}]""",
        )
        assertEquals(mapOf("filial" to "012"), c.variaveis)
        assertEquals(listOf("filial", "usuario"), c.items.single().requer.map { it.variavel })
        assertNull(c.items.single().requer[0].mensagem)
        assertEquals(listOf("1"), c.comandos.map { it.id }) // sem `valor` é ignorado
        assertEquals("noite", c.comandos[0].valor)
    }

    @Test fun valorGlobal_porSistema_eFixo() {
        val item = ler("", """"capturas":[{"variavel":"filial","tipo":"titulo"}]""").items.single()
        val v = variaveis()
        v.fixas = { mapOf("filial" to "base") }
        assertEquals("base", v.valor("filial"))
        v.report(item, 0, "007", "titulo")
        assertEquals("007", v.valor("Filial"))
        assertEquals("007", v.valor("filial", "erp"))
        assertEquals("", v.valor("filial", "outro"))
        v.report(item, 0, "", "titulo") // captura vazia: volta o fixo
        assertEquals("base", v.valor("filial"))
        assertEquals("ok", v.definir("filial", "099", false, CapturaConfig.LOCAL, 300))
        assertEquals("099", v.valor("filial"))
        assertEquals("ok", v.definir("filial", "", false, CapturaConfig.LOCAL, 300))
        assertEquals("base", v.valor("filial"))
        assertEquals("nome inválido", v.definir("com espaço", "1", false, CapturaConfig.LOCAL, 300))
    }

    @Test fun autenticacao_senhaTokenEVariaveis() {
        val cfg = ler(
            """"autenticacao":{"app":true,"pedirSenha":true,"codigos":[{"codigo":"1","nome":"A","senhaSha256":"${sha256Hex("x")}"}],
               "variaveis":{"Token_API":"token","setor":"dados.setor"}},""",
            """"ordem":1""",
        ).autenticacao!!
        assertEquals(true, cfg.pedeSenha)
        assertEquals(sha256Hex("x"), cfg.senhas["1"])
        assertEquals(mapOf("token_api" to "token", "setor" to "dados.setor"), cfg.variaveis)
        val resposta = org.json.JSONObject("""{"token":"abc","dados":{"setor":"doca"}}""")
        assertEquals("doca", Autenticacao.campo(resposta, "dados.setor"))
        assertNull(Autenticacao.campo(resposta, "dados"))
        assertNull(Autenticacao.campo(resposta, "token.x"))
        val v = variaveis()
        v.daAutenticacao("token_api", "abc", false)
        assertEquals("abc", v.valor("token_api"))
        v.limparAutenticacao()
        assertEquals("", v.valor("token_api"))
    }

    @Test fun reinicio_soMantemOQuePedir() {
        val prefs = Prefs(RuntimeEnvironment.getApplication()).also { it.usersJson = "" }
        val v = Variaveis(prefs)
        v.definir("a", "1", true, CapturaConfig.LOCAL, 300)
        v.definir("b", "2", false, CapturaConfig.LOCAL, 300)
        prefs.usersJson = Variaveis.soAsMantidas(prefs.usersJson)
        val depois = Variaveis(prefs)
        assertEquals("1", depois.valor("a"))
        assertEquals("", depois.valor("b"))
    }
}
