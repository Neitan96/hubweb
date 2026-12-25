package br.com.hubweb

import android.Manifest
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.By
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

/**
 * O app de verdade, em um Android de verdade: emulador ou aparelho. As páginas são servidas pelo próprio teste, sem internet.
 * Só roda no app de prova (`-Pprova`), porque troca a lista e as senhas do aparelho.
 */
@RunWith(AndroidJUnit4::class)
class TelasTest {
    @get:Rule val permissoes: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.CAMERA)

    private val robo = Robo()
    private val site = MockWebServer()

    @Before fun preparar() {
        assumeTrue("use -Pprova", BuildConfig.PROVA)
        site.dispatcher = Paginas
        site.start()
    }

    @After fun terminar() { runCatching { site.shutdown() } }

    @Test fun senhaDasConfiguracoes() {
        robo.abrirCom(lista(""""seguranca": {"telaConfiguracoes": {"senhaSha256": "${resumo("abre-te")}"}}"""))
        robo.tocar(By.desc("Configurações"))
        robo.achar(By.text("Ler com a câmera"))
        robo.preencher(0, "errada")
        robo.tocar(By.text("OK"))
        robo.achar(By.textStartsWith("Senha incorreta"))
        robo.preencher(0, "abre-te")
        robo.tocar(By.text("OK"))
        robo.achar(By.text("Conexão"))
    }

    /** O campo de mensagem não pode ficar atrás da barra do Android nem do teclado (era o corte do Android 15). */
    @Test fun campoDoChatInteiroNaTela() {
        robo.abrirCom(lista(CHAT))
        robo.tocar(CONVERSA)
        robo.tocar(By.text("Geral"))
        val campo = By.clazz("android.widget.EditText")
        val fechado = robo.posicao(campo)
        assertTrue("$fechado", fechado.height() > 60 && fechado.bottom < robo.tela.displayHeight - 20)
        robo.tocar(campo)
        robo.esperar("o teclado abrir") { robo.tecladoAberto() }
        robo.esperar("o campo subir com o teclado") { robo.posicao(campo).bottom < fechado.bottom - 200 }
        assertTrue(robo.posicao(By.desc("Enviar")).height() > 30)
    }

    @Test fun canaisNaoSeMisturam() {
        robo.abrirCom(lista(CHAT))
        val api = "http://127.0.0.1:18765/api"
        robo.esperar("o chat ligar") { robo.chamar("$api/info").first == 200 }
        fun entrar(canal: String, senha: String) =
            robo.chamar("$api/entrar", JSONObject().put("nome", "Ana").put("senha", senha).put("canal", canal))
        assertEquals("a senha de um canal não abre outro", 401, entrar("chefia", "s-geral").first)
        val sessoes = listOf("geral" to "s-geral", "chefia" to "s-chefia").associate { (c, s) -> c to entrar(c, s).second.getString("sessao") }
        robo.tocar(CONVERSA) // antes de enviar: o aviso de mensagem nova cobre o botão por alguns segundos
        robo.achar(By.text("Pede senha"))
        sessoes.forEach { (c, s) -> robo.chamar("$api/enviar", JSONObject().put("texto", "para $c"), s) }
        sessoes.forEach { (c, s) ->
            val m = robo.chamar("$api/mensagens?desde=0", sessao = s).second.getJSONArray("mensagens")
            val textos = (0 until m.length()).map { m.getJSONObject(it).getString("texto") }.filter { it.startsWith("para ") }.toSet()
            assertEquals(setOf("para $c"), textos)
        }
        robo.achar(By.text("Ana: para geral"))
        robo.achar(By.text("Pede senha"))
        assertTrue("canal com senha não mostra a mensagem", !robo.existe(By.textContains("para chefia")))
    }

    @Test fun senhaGeralEAvisoDoCanal() {
        robo.abrirCom(lista(CHAT))
        val api = "http://127.0.0.1:18765/api"
        robo.esperar("o chat ligar") { robo.chamar("$api/info").first == 200 }
        val entrada = robo.chamar("$api/entrar", JSONObject().put("nome", "Ana").put("senha", "s-mestra").put("canal", "chefia"))
        assertEquals("a geral abre pelo navegador", 200, entrada.first)
        robo.chamar("$api/enviar", JSONObject().put("texto", "segredo"), entrada.second.getString("sessao"))
        robo.achar(By.text("Mensagem nova em Chefia"))
        robo.fotografar("aviso")
        assertTrue("o aviso de canal com senha não mostra a mensagem", !robo.existe(By.textContains("segredo")))
        val geral = robo.chamar("$api/entrar", JSONObject().put("nome", "Ana").put("senha", "s-mestra").put("canal", "geral")).second.getString("sessao")
        robo.chamar("$api/enviar", JSONObject().put("texto", "bom dia"), geral)
        robo.achar(By.text("Mensagem de Ana em Geral"))
        robo.fotografar("aviso-imagem")
        robo.tocar(By.desc("Fechar"))
        robo.tocar(CONVERSA)
        robo.tocar(By.text("Chefia"))
        robo.preencher(0, "s-mestra")
        robo.tocar(By.text("Abrir"))
        robo.achar(By.text("segredo"))
    }

    @Test fun sistemaNoWebView() = sistema("webview")

    @Test fun sistemaNoGecko() {
        assumeTrue("sem Gecko para este aparelho (emulador: -PgeckoAbi=x86_64)", GeckoPacote.disponivel)
        sistema("gecko")
    }

    /** Valor injetado, cookie, usuário detectado só no login aceito e página lenta anotada, tudo pelo mesmo motor. */
    private fun sistema(motor: String) {
        val base = "http://127.0.0.1:${site.port}"
        Paginas.copiou = null
        Paginas.segundoCampo = null
        robo.abrirCom(
            lista(
                """"variaveis": {"filial": "012"}, "monitoramento": {"lentidao": {"paginaSegundos": 1}}, $PAINEL""",
                """{"nome": "Entrada", "urlInicial": "$base/login", "motor": "$motor", "permitirHttp": true,
                    "armazenamento": [{"chave": "filial", "origem": {"tipo": "variavel", "variavel": "filial"}}],
                    "cookies": [{"nome": "loja", "valor": "7"}],
                    "capturas": [{"variavel": "usuario", "tipo": "formulario", "seletor": "#u", "envio": "imediato",
                        "sucesso": {"tipo": "url", "regex": "/dentro", "espera": 10}}]},
                   {"nome": "Demorada", "urlInicial": "$base/lenta", "motor": "$motor", "permitirHttp": true}""",
            ),
        )
        val sessao = entrarNoPainel()
        robo.tocar(By.text("Entrada"))
        robo.achar(By.textContains("guardado=012"), 40_000)
        robo.achar(By.textContains("loja=7"))

        robo.enviarFormulario("ninguem", "x", By.textContains("recusado"))
        robo.enviarFormulario("maria", "x", By.textContains("bem-vinda"))
        robo.esperar("a página tentar copiar") { Paginas.copiou != null }
        assertEquals("permitirCopiarColar é false por padrão", "bloqueado", Paginas.copiou)
        robo.esperar("o usuário ser reconhecido") { "login · Entrada · maria" in historico(sessao) }
        assertTrue("login recusado não conta", "ninguem" !in historico(sessao))
        // O Ctrl+V dos leitores que colam vale mesmo com o bloqueio (MainActivity.colarDoLeitor); copiar da página, não.
        robo.copiarEColarNoSegundo("lido")
        robo.esperar("o código do leitor chegar ao segundo campo") { Paginas.segundoCampo != null }
        assertEquals("o Ctrl+C na página não pode trocar o que estava na área de transferência", "lido", Paginas.segundoCampo)

        robo.tocar(By.desc("Launcher"))
        robo.tocar(By.text("Demorada"))
        // Só pelo histórico: o Android nem sempre entrega ao teste o texto de uma segunda página do Gecko.
        robo.esperar("a lentidão ser anotada", 30_000) { "lentidão · pagina · Demorada" in historico(sessao) }
    }

    @Test fun faixaDoPainelPodeSerDesligada() {
        val faixa = By.textStartsWith("Administração conectada")
        robo.abrirCom(lista(PAINEL))
        entrarNoPainel()
        robo.achar(faixa)
        robo.abrirCom(lista(PAINEL.replace(""""ativo": true,""", """"ativo": true, "avisarNaTela": false,""")))
        entrarNoPainel()
        // A tela anterior, com a lista antiga, ainda pode responder e mostrar a faixa por um instante.
        robo.esperar("a faixa da tela anterior sumir") { !robo.existe(faixa, 0) }
        assertTrue("avisarNaTela: false esconde a faixa", !robo.existe(faixa, 4_000))
    }

    @Test fun painelPedeSenha() {
        robo.abrirCom(lista(PAINEL))
        val sessao = entrarNoPainel()
        assertEquals(401, robo.chamar("$PAINEL_API/estado").first)
        assertEquals(401, robo.chamar("$PAINEL_API/entrar", credencial("")).first)
        assertEquals(200, robo.chamar("$PAINEL_API/estado", sessao = sessao).first)
        val id = "t-${System.nanoTime()}"
        val comando = JSONObject("""{"id": "$id", "tipo": "definirVariavel", "variavel": "turno", "valor": "noite"}""")
        robo.chamar("$PAINEL_API/comandos", comando, sessao)
        robo.esperar("o comando ser feito") { "$id · definirVariavel → ok" in historico(sessao) }
    }

    private fun entrarNoPainel(): String {
        robo.esperar("o painel ligar") { robo.chamar("$PAINEL_API/info").first == 200 }
        return robo.chamar("$PAINEL_API/entrar", credencial("s-painel")).second.getString("sessao")
    }

    private fun credencial(senha: String) = JSONObject().put("usuario", "admin").put("senha", senha)
    private fun historico(sessao: String) = robo.chamar("$PAINEL_API/historico?n=60", sessao = sessao).second.toString()

    private object Paginas : Dispatcher() {
        @Volatile var copiou: String? = null
        @Volatile var segundoCampo: String? = null

        override fun dispatch(request: RecordedRequest): MockResponse {
            val r = MockResponse().setHeader("Content-Type", "text/html; charset=utf-8")
            return when (request.requestUrl!!.encodedPath) {
                "/login" -> r.setBody(LOGIN.replace("AVISO", if (request.requestUrl!!.query == "erro") "recusado" else "")
                    .replace("COOKIE", request.getHeader("Cookie").orEmpty())) // o cookie injetado é HttpOnly: só o servidor o vê
                "/entrar" -> r.setResponseCode(302).setHeader("Location", if (request.body.readUtf8().startsWith("u=maria")) "/dentro" else "/login?erro")
                "/copiar" -> r.also { copiou = request.requestUrl!!.query }
                "/segundo" -> r.also { segundoCampo = request.requestUrl!!.query }
                "/dentro" -> r.setBody(DENTRO)
                "/lenta" -> r.setBody("<title>Lenta</title><p>cheguei</p>").setHeadersDelay(2, TimeUnit.SECONDS)
                else -> MockResponse().setResponseCode(404)
            }
        }
    }

    private companion object {
        /** Com mensagens, o botão diz também quantas: "Conversa, 2 não lidas". */
        val CONVERSA: androidx.test.uiautomator.BySelector = By.descStartsWith("Conversa")

        const val IMAGEM = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAADAAAAAwBAMAAAClLOS0AAAAHlBMVEUunlsAAAD///8AAAAAAAAAAAAAAAAAAAAAAAAAAADA14IHAAAACHRSTlP/AP8AAAAAAHVo/4sAAAB+SURBVHja3ZRBEoAgDAPTH9QfOP7/kaIoLZQ4ynAyx+6kB0iKhQgvAJIkAkVWC1AkFVAD8MDPL4JmUVmGaMgWREO2wAxb0losMIMD8gw0ApwAHSBDQHsAQ+CemQ4q/wET32riD/KUfA8czy5NO+8HbRTvIG0t7zm/DPyWtNoBaoI2u6iSadUAAAAASUVORK5CYII="
        const val PAINEL_API = "http://127.0.0.1:18780/api/v1"
        const val LOGIN = """<!doctype html><meta name="viewport" content="width=device-width"><title>Entrada</title><p>AVISO</p>
            <form method="post" action="/entrar"><p><label for="u">Pessoa</label><br><input id="u" name="u"></p>
            <p><label for="s">Segredo</label><br><input id="s" name="s" type="password"></p><button>Entrar</button></form>
            <p>cookie: COOKIE</p><p id="v"></p>
            <script>document.getElementById('v').textContent = 'guardado=' + localStorage.getItem('filial')</script>"""

        /** Tenta copiar e conta ao servidor do teste se o app deixou. */
        const val DENTRO = """<!doctype html><meta name="viewport" content="width=device-width"><title>Dentro</title><p>bem-vinda</p>
            <p><input value="origem"></p><p><input id="b"></p><script>var espera
            document.getElementById('b').oninput = function () { // só o valor final: um aviso por letra pode chegar fora de ordem
                clearTimeout(espera); espera = setTimeout(function () { fetch('/segundo?' + document.getElementById('b').value) }, 500) }
            setTimeout(function () {
            var livre = document.body.dispatchEvent(new Event('copy', {bubbles: true, cancelable: true}))
            fetch('/copiar?' + (livre ? 'liberado' : 'bloqueado')) }, 1000)</script>"""

        fun resumo(senha: String) = java.security.MessageDigest.getInstance("SHA-256").digest(senha.toByteArray()).joinToString("") { "%02x".format(it) }

        // A senha do painel vai no formato pbkdf2$: o Android recusava derivar a senha vazia, e a lista inteira caía junto.
        val PAINEL = """"gerencia": {"ativo": true, "porta": 18780, "https": false,
            "usuarios": [{"usuario": "admin", "senhaSha256": "${Senhas.gerar("s-painel", ByteArray(16) { 7 })}", "perfil": "administrador"}]}"""
        val CHAT = """"conversa": {"ativo": true, "senhaGeralSha256": "${resumo("s-mestra")}",
            "aviso": {"icone": "alerta", "cores": {"fundo": "#7c2d12", "icone": "#ffd54f"}}, "redeLocal": {"porta": 18765, "canais": [
            {"id": "geral", "nome": "Geral", "senhaSha256": "${resumo("s-geral")}", "aviso": {"icone": "$IMAGEM"}},
            {"id": "chefia", "nome": "Chefia", "senhaSha256": "${resumo("s-chefia")}", "senhaAppSha256": "${resumo("s-chefia")}"}]}}"""

        fun lista(blocos: String, sistemas: String = "") =
            """{"aparencia": {"nome": "Teste"}, "atualizacao": {"app": {"ativo": false}}, $blocos, "apps": [$sistemas]}"""
    }
}
