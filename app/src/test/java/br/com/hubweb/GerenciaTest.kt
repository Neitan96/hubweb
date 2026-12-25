package br.com.hubweb

import java.io.File
import java.net.InetAddress
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GerenciaTest {
    private var relogio = 1_800_000_000_000L
    private val pasta = File(System.getProperty("java.io.tmpdir"), "gerencia-${System.nanoTime()}").apply { mkdirs() }

    private inner class Ponte : PonteGerencia {
        var guardado = ""
        val registroTeste = RegistroComandos({ guardado }, { guardado = it })
        var totp: TotpConfig? = null
        val rodados = mutableListOf<String>()
        var instalado: Long = -1
        var texto = "{}"
        override fun nome() = "Coletor 07"
        override fun versao() = "1"
        override fun totp() = totp
        override fun conferirTotp(codigo: String) = codigo == "123456"
        override var tokensLocais: List<TokenGerencia> = emptyList()
        override var revogados: Set<String> = emptySet()
        override fun estado() = JSONObject()
        override fun uso() = JSONObject()
        override fun historico(n: Int) = listOf("a → enviado", "b")
        override fun configuracao() = JSONObject().put("texto", texto)
        override fun conferirConfiguracao(texto: String) = JSONObject()
        override fun aplicarConfiguracao(texto: String): String? = if (texto.startsWith("{")) { this.texto = texto; null } else "JSON inválido"
        override fun versoes() = JSONArray()
        override fun versao(id: String): String? = null
        override fun mudarFonte(o: JSONObject): String? = null
        override fun variaveis() = JSONArray()
        override fun comandos(lista: List<Pair<JSONObject, Long>>) = JSONArray(lista.map { (o, _) -> rodados += o.optString("tipo"); JSONObject().put("tipo", o.optString("tipo")).put("resultado", "ok") })
        override fun registro() = registroTeste
        override fun rotinas() = JSONObject()
        override fun salvarRotinas(texto: String): String? = null
        override fun documentos() = listOf("Início")
        override fun documento(nome: String): String? = "texto".takeIf { nome == "Início" }
        override fun midias() = JSONArray()
        override fun salvarMidia(nome: String, arquivo: File): String? = null
        override fun apagarMidia(nome: String) = false
        override fun captura() = null to "sem tela"
        override fun instalar(arquivo: File): String? { instalado = arquivo.length(); return null }
        override fun temporario(nome: String) = File(pasta, nome)
        override fun localizacao(comPosicao: Boolean) = JSONObject().put("permissao", if (comPosicao) "precisa" else "desligada")
        override fun apk() = JSONObject().put("regra", "permitir")
        override fun gerarApk(comToken: Boolean): Pair<String, Fluxo> {
            check(!comToken) { "sem token aqui" }
            return "HubWeb.apk" to Fluxo(3) { it.write("apk".toByteArray()) }
        }
        override fun recurso(ref: String?) = RespostaHttp.erro(404, "x")
        override fun css(a: AparenciaPagina) = ""
        override fun js(cfg: GerenciaConfig): String? = null
        override fun pagina() = "<script nonce=\"__NONCE__\"></script>"
    }

    /** Ao recriar a tela, a anterior ainda segura a porta: o painel não pode ficar desligado para sempre. */
    @Test fun portaOcupadaTentaDeNovo() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val prefs = Prefs(ctx)
        val ocupante = java.net.ServerSocket(0)
        prefs.gerenciaLocal = """{"ativo": true, "https": false, "anunciarNaRede": false, "porta": ${ocupante.localPort},
            "usuarios": [{"usuario": "ana", "senhaSha256": "${sha256Hex("abc")}"}]}"""
        val g = GerenciaServico(ctx, prefs, ConfigRepo(ctx, prefs), ponte)
        val tela = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
        try {
            g.verificar()
            assertFalse(g.ligada)
            assertNotNull(g.erro)
            tela.idleFor(java.time.Duration.ofSeconds(2))
            assertFalse("ainda ocupada", g.ligada)
            ocupante.close()
            tela.idleFor(java.time.Duration.ofSeconds(4))
            assertTrue(g.erro.orEmpty(), g.ligada)
            assertNull(g.erro)
        } finally {
            ocupante.close()
            g.parar()
        }
        assertEquals(listOf(2_000L, 4_000L, 60_000L, 60_000L), listOf(0, 1, 5, 99).map { GerenciaServico.esperaMs(it) })
    }

    @Test fun portaOcupadaUsaAPrimeiraAlternativaLivre() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val prefs = Prefs(ctx)
        val ocupadas = List(2) { java.net.ServerSocket(0) }
        val livre = java.net.ServerSocket(0).use { it.localPort }
        prefs.gerenciaLocal = """{"ativo": true, "https": false, "porta": ${ocupadas[0].localPort}, "portasAlternativas": [80, ${ocupadas[1].localPort}, $livre],
            "usuarios": [{"usuario": "ana", "senhaSha256": "${sha256Hex("abc")}"}]}"""
        val g = GerenciaServico(ctx, prefs, ConfigRepo(ctx, prefs), ponte)
        try {
            g.verificar()
            assertFalse("na primeira falha só espera", g.ligada)
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2))
            assertTrue(g.erro.orEmpty(), g.ligada)
            assertEquals(livre, g.portaReal)
            assertEquals(listOf(ocupadas[1].localPort, livre), g.config()!!.portasAlternativas)
        } finally {
            ocupadas.forEach { it.close() }
            g.parar()
        }
        assertNull(g.portaReal)
    }

    private val ponte = Ponte()
    private val json = JSONObject("""{"usuarios":[
        {"usuario":"Ana","senhaSha256":"${sha256Hex("abc")}","perfil":"administrador"},
        {"usuario":"leo","senhaSha256":"${sha256Hex("leo")}"},
        {"usuario":"semsenha","senhaSha256":"${sha256Hex("")}","perfil":"administrador"}],
        "tokens":[{"nome":"erp","tokenSha256":"${sha256Hex("tok-operador")}","perfil":"operador","validade":"2027-06-30"},
                  {"nome":"velho","tokenSha256":"${sha256Hex("tok-velho")}","perfil":"administrador","validade":"2020-01-01"},
                  {"nome":"ruim","tokenSha256":"${sha256Hex("tok-ruim")}","validade":"amanhã"}]}""")
    private var cfg: GerenciaConfig? = GerenciaConfig.parse(json)
    private val auditoria = AuditoriaGerencia(File(pasta, "auditoria.log"))
    private val api = GerenciaApi({ cfg }, ponte, SessoesGerencia { relogio }, auditoria) { relogio }
    private val servidor = ServidorHttp("teste", responder = api::responder)
    private var porta = 0

    @Before fun ligar() { porta = servidor.iniciar(0) }

    @After fun desligar() { servidor.parar(); pasta.deleteRecursively() }

    private fun chamar(metodo: String, rota: String, corpo: String = "", sessao: String? = null, token: String? = null): Pair<Int, JSONObject> =
        java.net.Socket("127.0.0.1", porta).use { s ->
            val dados = corpo.toByteArray()
            s.getOutputStream().write(
                ("$metodo /api/v1/$rota HTTP/1.1\r\n" + (sessao?.let { "X-Sessao: $it\r\n" } ?: "") + (token?.let { "Authorization: Bearer $it\r\n" } ?: "") +
                    "Content-Length: ${dados.size}\r\n\r\n").toByteArray() + dados,
            )
            val r = s.getInputStream().bufferedReader().readText()
            r.substringAfter(' ').substringBefore(' ').toInt() to JSONObject(r.substringAfter("\r\n\r\n"))
        }

    private fun entrar(usuario: String, senha: String, codigo: String = "") =
        chamar("POST", "entrar", JSONObject().put("usuario", usuario).put("senha", senha).put("codigo", codigo).toString())

    @Test fun semAcessoValido_naoLiga() {
        assertNull(GerenciaConfig.parse(null))
        assertNull(GerenciaConfig.parse(JSONObject()))
        assertNull(GerenciaConfig.parse(JSONObject("""{"usuarios":[{"usuario":"a","senhaSha256":""}]}""")))
        assertNull(GerenciaConfig.parse(JSONObject(json.toString()).put("ativo", false)))
        assertEquals(listOf("Ana", "leo"), cfg!!.usuarios.map { it.usuario })
        assertEquals(Perfil.LEITURA, cfg!!.usuarios[1].perfil)
        assertEquals(listOf("erp", "velho"), cfg!!.tokens.map { it.nome })
        assertEquals(8780, cfg!!.porta)
    }

    @Test fun ips_faixaComecoEListaInvalidaFechaTudo() {
        fun ip(s: String) = InetAddress.getByName(s)
        val c = GerenciaConfig.parse(JSONObject(json.toString()).put("ipsPermitidos", JSONArray("""["10.0.0.0/24","192.168.5.*","172.16.0.9","100.64.0.0/10"]""")))!!
        assertTrue(c.aceita(ip("10.0.0.200")) && c.aceita(ip("192.168.5.1")) && c.aceita(ip("172.16.0.9")) && c.aceita(ip("100.70.1.1")))
        assertFalse(c.aceita(ip("10.0.1.1")) || c.aceita(ip("192.168.6.1")) || c.aceita(ip("172.16.0.8")))
        val ruim = GerenciaConfig.parse(JSONObject(json.toString()).put("ipsPermitidos", JSONArray("""["servidor.empresa","300.1.1.1","10.0.0.0/99"]""")))!!
        assertFalse(ruim.aceita(ip("10.0.0.1")))
        assertTrue(cfg!!.aceita(ip("10.0.0.1")))
        assertFalse(cfg!!.aceita(ip("8.8.8.8")))
    }

    @Test fun localizacao_exigeOperadorEAnotaUmaVez() {
        val leitor = entrar("leo", "leo").second.getString("sessao")
        assertEquals(403, chamar("GET", "localizacao", sessao = leitor).first)
        val ana = entrar("Ana", "abc").second.getString("sessao")
        repeat(3) { assertEquals("precisa", chamar("GET", "localizacao", sessao = ana).second.getString("permissao")) }
        assertEquals(1, auditoria.ler(50).count { "Ana" in it && "consultou a localização" in it })
    }

    @Test fun localizar_padroesESinais() {
        fun ler(t: String?) = LocalizarConfig.parse(t?.let { JSONObject(it) })
        ler(null).let { assertTrue(it.ativo && it.posicao && !it.pedirPermissao && !it.telaApagada) }
        ler("""{"telaApagada":true}""").let { assertTrue(it.telaApagada && it.pedirPermissao) }
        ler("""{"posicao":false}""").let { assertTrue(it.ativo && !it.posicao && !it.pedirPermissao) }
        ler("""{"ativo":false,"telaApagada":true}""").let { assertTrue(!it.ativo && !it.posicao && !it.telaApagada) }
        fun sinais(t: String) = Comando.parse(JSONObject(t), "x")!!.sinais
        assertEquals(Sinal.PADRAO, sinais("""{"tipo":"localizar"}"""))
        assertEquals(setOf(Sinal.VIBRAR), sinais("""{"tipo":"localizar","sinais":["Vibrar","nada"]}"""))
        assertEquals(setOf(Sinal.SOM, Sinal.LANTERNA), sinais("""{"tipo":"localizar","sinais":"som, lanterna"}"""))
        assertEquals(Sinal.PADRAO, sinais("""{"tipo":"localizar","sinais":["errado"]}"""))
    }

    @Test fun telaApagada_horarioCarregadorEBateria() {
        fun em(t: String) = LeitorLista.parseData(t, false)!!
        fun ler(t: String) = LocalizarConfig.parse(JSONObject(t)).regrasApagada
        val padrao = ler("{}")
        assertEquals(Vigilia.ATIVA, padrao.estado(em("2026-12-21 03:00"), 15, false))
        assertEquals(Vigilia.BATERIA, padrao.estado(em("2026-12-21 03:00"), 14, false))
        assertEquals(Vigilia.ATIVA, padrao.estado(em("2026-12-21 03:00"), 14, true))
        assertEquals("sem saber a bateria, continua", Vigilia.ATIVA, padrao.estado(em("2026-12-21 03:00"), null, false))
        assertEquals(null, padrao.proximaMudanca(em("2026-12-21 03:00")))

        // 21/12/2026 é segunda-feira.
        val turno = ler("""{"telaApagadaHorarios":{"dias":"seg-sex","horaInicio":"07:00","horaFim":"18:00"}}""")
        assertEquals(Vigilia.HORARIO, turno.estado(em("2026-12-21 06:59"), 80, false))
        assertEquals(Vigilia.ATIVA, turno.estado(em("2026-12-21 07:00"), 80, false))
        assertEquals(Vigilia.HORARIO, turno.estado(em("2026-12-21 18:00"), 80, false))
        assertEquals("no carregador, a qualquer hora", Vigilia.ATIVA, turno.estado(em("2026-12-21 22:00"), 5, true))
        assertEquals(em("2026-12-21 07:00"), turno.proximaMudanca(em("2026-12-21 06:59")))
        assertEquals(em("2026-12-21 18:00"), turno.proximaMudanca(em("2026-12-21 07:00")))
        assertEquals("sexta à noite pula o fim de semana", em("2026-12-28 07:00"), turno.proximaMudanca(em("2026-12-25 18:00")))

        val noite = ler("""{"telaApagadaHorarios":[{"horaInicio":"22:00","horaFim":"05:00"},{"horaInicio":"05:00","horaFim":"06:00"}],"telaApagadaNoCarregador":false,"telaApagadaBateriaMinima":0}""")
        assertEquals(Vigilia.ATIVA, noite.estado(em("2026-12-22 02:00"), 1, false))
        assertEquals("o carregador não muda o horário", Vigilia.HORARIO, noite.estado(em("2026-12-22 12:00"), 90, true))
        assertEquals("janelas emendadas não acordam no meio", em("2026-12-22 06:00"), noite.proximaMudanca(em("2026-12-21 23:00")))

        assertEquals("longe demais: olha de novo depois", null, ler("""{"telaApagadaHorarios":{"de":"2027-03-01"}}""").proximaMudanca(em("2026-12-21 12:00")))
    }

    @Test fun notificar_faixaOuPopup() {
        fun ler(t: String) = Comando.parse(JSONObject(t), "x")
        assertEquals("falta o texto", null, ler("""{"tipo":"notificar","titulo":"a"}"""))
        ler("""{"tipo":"notificar","texto":"oi","som":true}""")!!.let { assertTrue(!it.popup && it.som && it.botoes.isEmpty()) }
        ler("""{"tipo":"notificar","texto":"oi","botoes":" Sim, Não,,Sim "}""")!!.let { assertTrue(it.popup); assertEquals(listOf("Sim", "Não"), it.botoes) }
        ler("""{"tipo":"notificar","texto":"oi","botoes":["1","2","3","4","5"]}""")!!.let { assertEquals(4, it.botoes.size) }
        assertTrue(ler("""{"tipo":"notificar","texto":"oi","pedirTexto":true}""")!!.popup)
        assertTrue(ler("""{"tipo":"notificar","texto":"oi","formato":"PopUp"}""")!!.popup)
    }

    @Test fun melhorPosicao() {
        fun l(em: Long, precisao: Float) = Leitura(0.0, 0.0, precisao, em, "x")
        val gps = l(100_000, 5f)
        assertEquals("a rede imprecisa não toma o lugar do GPS recente", gps, Localizador.escolher(gps, l(105_000, 60f)))
        val rede = l(125_000, 60f)
        assertEquals("depois de 20 s, vale a nova", rede, Localizador.escolher(gps, rede))
        val nova = l(101_000, 6f)
        assertEquals(nova, Localizador.escolher(gps, nova))
        assertEquals(gps, Localizador.escolher(gps, l(50_000, 1f)))
    }

    @Test fun apkComAConfiguracao_soAdministrador() {
        val leitor = entrar("leo", "leo").second.getString("sessao")
        assertEquals(403, chamar("POST", "app/gerar", "{}", leitor).first)
        assertEquals(403, chamar("GET", "app", sessao = leitor).first)
        val ana = entrar("Ana", "abc").second.getString("sessao")
        assertEquals("permitir", chamar("GET", "app", sessao = ana).second.getString("regra"))
        assertEquals("sem token aqui", chamar("POST", "app/gerar", """{"incluirToken":true}""", ana).second.getString("erro"))
        assertEquals(404, chamar("POST", "app/outra", "{}", ana).first)
        val bruto = java.net.Socket("127.0.0.1", porta).use { c ->
            c.getOutputStream().write("POST /api/v1/app/gerar HTTP/1.1\r\nX-Sessao: $ana\r\nContent-Length: 2\r\n\r\n{}".toByteArray())
            c.getInputStream().bufferedReader().readText()
        }
        assertTrue(bruto, bruto.startsWith("HTTP/1.1 200") && "Content-Length: 3\r\n" in bruto && "filename=\"HubWeb.apk\"" in bruto && bruto.endsWith("\r\n\r\napk"))
        assertTrue(auditoria.ler(5).any { "gerou um APK com a configuração, sem o token" in it })
    }

    @Test fun perfis_eSessao() {
        assertEquals(401, chamar("GET", "estado").first)
        assertEquals(401, entrar("semsenha", "").first)
        val leitor = entrar("LEO", "leo").second.getString("sessao")
        assertEquals(200, chamar("GET", "estado", sessao = leitor).first)
        assertEquals(403, chamar("POST", "comandos", """{"tipo":"voltarAoHub"}""", leitor).first)
        assertEquals(403, chamar("GET", "configuracao", sessao = leitor).first)
        assertEquals(403, chamar("GET", "captura", sessao = leitor).first)
        val adm = entrar("ana", "abc").second.getString("sessao")
        assertEquals("{}", chamar("GET", "configuracao", sessao = adm).second.getString("texto"))
        assertEquals(422, chamar("POST", "configuracao/aplicar", """{"texto":"x"}""", adm).first)
        assertEquals(200, chamar("POST", "configuracao/aplicar", """{"texto":"{\"apps\":[]}"}""", adm).first)
        assertEquals("texto", chamar("GET", "documentos/In%C3%ADcio", sessao = adm).second.getString("texto"))
        // Tirado da lista: a sessão aberta acaba.
        cfg = GerenciaConfig.parse(JSONObject(json.toString()).put("usuarios", JSONArray().put(json.getJSONArray("usuarios").getJSONObject(1))))
        assertEquals(401, chamar("GET", "estado", sessao = adm).first)
        // Parado além do prazo.
        relogio += 31 * 60_000
        assertEquals(401, chamar("GET", "estado", sessao = leitor).first)
        assertTrue(auditoria.ler(50).any { "sem permissão" in it } && auditoria.ler(50).any { "aplicou" in it })
    }

    @Test fun tentativasErradas_bloqueiamSenhaEToken() {
        repeat(5) { assertEquals(401, entrar("ana", "x").first) }
        assertEquals(429, entrar("ana", "abc").first)
        assertEquals(429, chamar("GET", "estado", token = "tok-operador").first)
        relogio += 5 * 60_000 + 1
        assertEquals(200, entrar("ana", "abc").first)
    }

    @Test fun contaPropria_naoZeraATentativaDeOutra() {
        repeat(4) { entrar("ana", "x") }
        assertEquals(200, entrar("leo", "leo").first)
        assertEquals(401, entrar("ana", "x").first)
        assertEquals(429, entrar("leo", "leo").first)
        relogio += 5 * 60_000 + 1
        repeat(4) { entrar("leo", "x") }
        assertEquals(200, entrar("leo", "leo").first) // errou a própria senha e acertou: recomeça do zero
        repeat(4) { assertEquals(401, entrar("leo", "x").first) }
    }

    @Test fun peloServidor_perfilDoAparelhoLimitaEAAuditoriaDizQuem() {
        fun parse(s: String) = GerenciaConfig.parse(JSONObject(s))
        assertNull(parse("{\"servidor\":{\"ativo\":false}}"))
        assertEquals(Perfil.OPERADOR, parse("{\"servidor\":{}}")!!.servidor)
        assertEquals(Perfil.LEITURA, parse("{\"servidor\":{\"perfilMaximo\":\"tudo\"}}")!!.servidor)
        assertFalse(parse("{\"servidor\":{}}")!!.local) // sem usuário nem token, a rede local continua fechada
        val so = parse(json.toString().dropLast(1) + ",\"local\":false,\"servidor\":{\"perfilMaximo\":\"administrador\"}}")!!
        assertFalse(so.local)
        assertEquals(Perfil.ADMINISTRADOR, so.servidor)

        fun pedir(metodo: String, rota: String, perfil: Perfil, corpo: String = "") =
            api.externo(PedidoHttp(metodo, "/api/v1/$rota", emptyMap(), emptyMap(), corpo.toByteArray().size.toLong(), "servidor", corpo.byteInputStream()), so, "maria (servidor)", perfil).status
        assertEquals(200, pedir("GET", "estado", Perfil.LEITURA))
        assertEquals(403, pedir("POST", "comandos", Perfil.LEITURA, "{\"tipo\":\"voltarAoHub\"}"))
        assertEquals(200, pedir("POST", "comandos", Perfil.OPERADOR, "{\"tipo\":\"voltarAoHub\"}"))
        assertEquals(403, pedir("GET", "configuracao", Perfil.OPERADOR))
        assertEquals(200, pedir("PUT", "app", Perfil.ADMINISTRADOR, "apk"))
        assertEquals(404, pedir("POST", "entrar", Perfil.ADMINISTRADOR, "{}"))
        assertTrue(auditoria.ler(5).any { "maria (servidor)" in it && "APK" in it })
        assertEquals(listOf("maria (servidor)"), api.sessoes.ativos())
        relogio += 61_000
        assertTrue(api.sessoes.ativos().isEmpty())
    }

    @Test fun peloServidor_enderecoEResumo() {
        val b = "a".repeat(64)
        assertEquals("https://chat.exemplo.com/aparelhos/canal/$b", GerenciaExterna.canal("wss://chat.exemplo.com/ws", b))
        assertEquals("https://exemplo.com/conversa/aparelhos/canal/$b", GerenciaExterna.canal("https://exemplo.com/conversa/ws?x=1", b))
        val r = GerenciaExterna.resumir(JSONObject("{\"versaoApp\":\"1.1.0\",\"aparelho\":{\"modelo\":\"TC21\",\"grupo\":null},\"saude\":{\"bateriaPercentual\":80},\"abertos\":[{\"nome\":\"A\",\"naTela\":false},{\"nome\":\"WMS\",\"naTela\":true}],\"colaborador\":{\"codigo\":\"12\"}}"))
        assertEquals("WMS", r.getString("sistema"))
        assertEquals("12", r.getString("colaborador"))
        assertEquals(80, r.getInt("bateria"))
        assertFalse(r.has("grupo"))
        assertEquals("{\"carregando\":false}", GerenciaExterna.resumir(JSONObject()).toString())
    }

    @Test fun codigoRotativoNoPainel() {
        ponte.totp = TotpConfig.parse(JSONObject("""{"painel":true,"chaves":[{"nome":"a","segredo":"GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"}]}"""))
        assertTrue(chamar("GET", "info").second.getBoolean("pedeCodigo"))
        assertEquals(401, entrar("ana", "abc").first)
        assertEquals(200, entrar("ana", "abc", "123456").first)
    }

    @Test fun tokens_validadeCriacaoERevogacao() {
        assertEquals(200, chamar("POST", "comandos", """{"comandos":[{"tipo":"voltarAoHub"},{"tipo":"limparCache"}]}""", token = "tok-operador").first)
        assertEquals(listOf("voltarAoHub", "limparCache"), ponte.rodados)
        // Os que mexem na configuração ou nas travas são só do administrador, mesmo no meio de outros.
        for (t in Comando.SO_ADMINISTRADOR) assertEquals(403, chamar("POST", "comandos", """{"comandos":[{"tipo":"voltarAoHub"},{"tipo":" ${t.uppercase()} "}]}""", token = "tok-operador").first)
        assertEquals(2, ponte.rodados.size)
        assertEquals(400, chamar("POST", "comandos", """{"tipo":"voltarAoHub","em":"depois"}""", token = "tok-operador").first)
        assertEquals(401, chamar("GET", "estado", token = "tok-velho").first)
        assertEquals(403, chamar("POST", "tokens", "{}", token = "tok-operador").first)
        val adm = entrar("ana", "abc").second.getString("sessao")
        val novo = chamar("POST", "tokens", """{"nome":"script","perfil":"leitura","dias":1}""", adm).second.getString("token")
        assertEquals(200, chamar("GET", "estado", token = novo).first)
        assertFalse(ponte.tokensLocais.single().json().toString().contains(novo))
        assertEquals(200, chamar("DELETE", "tokens/script", sessao = adm).first)
        assertEquals(401, chamar("GET", "estado", token = novo).first)
        assertEquals(200, chamar("DELETE", "tokens/erp", sessao = adm).first)
        assertEquals(401, chamar("GET", "estado", token = "tok-operador").first)
    }

    @Test fun envioDeArquivo_eLimites() {
        val adm = entrar("ana", "abc").second.getString("sessao")
        assertEquals(200, chamar("PUT", "app", "x".repeat(50_000), adm).first)
        assertEquals(50_000L, ponte.instalado)
        assertEquals(0, pasta.listFiles { f -> f.name.startsWith("envio") }!!.size)
        assertEquals(413, chamar("POST", "tokens", "{\"nome\":\"${"x".repeat(5_000)}\"}", adm).first)
        assertEquals(400, chamar("POST", "tokens", "não é json", adm).first)
    }

    @Test fun pagina_comNonceNovoACadaVez() {
        fun abrir() = java.net.URL("http://127.0.0.1:$porta/").openConnection().let { c ->
            c.getInputStream().bufferedReader().readText() to c.getHeaderField("Content-Security-Policy")
        }
        val (a, csp) = abrir()
        val nonce = a.substringAfter("nonce=\"").substringBefore('"')
        assertTrue(csp.contains("'nonce-$nonce'") && !csp.contains("script-src 'unsafe-inline'"))
        assertTrue(abrir().first != a)
    }

    @Test fun comando_parseEAlvo() {
        assertNull(Comando.parse(JSONObject("""{"tipo":"mensagem"}"""), "1"))
        assertNull(Comando.parse(JSONObject("""{"tipo":"navegar","url":"javascript:alert(1)"}"""), "1"))
        assertNull(Comando.parse(JSONObject("""{"tipo":"formatar"}"""), "1"))
        assertNull(Comando.parse(JSONObject("""{"tipo":"definirVariavel","variavel":"a"}"""), "1"))
        assertEquals("oi", Comando.parse(JSONObject("""{"tipo":"MENSAGEM","texto":"oi"}"""), "1")!!.texto)
        fun vale(alvo: String?) = Comando.alcanca(alvo, listOf("COLETOR-07", "abc"), "Expedição", listOf("doca"))
        assertTrue(vale(null) && vale("coletor-07") && vale("grupo:expedição") && vale("etiqueta: DOCA"))
        assertFalse(vale("COLETOR-08") || vale("grupo:doca") || vale("etiqueta:x"))
    }

    @Test fun registro_agendaCancelaESobreviveAReiniciar() {
        var disco = ""
        fun abrir() = RegistroComandos({ disco }, { disco = it })
        val r = abrir()
        r.agendar("a1", "digitar", JSONObject("""{"tipo":"digitar","texto":"segredo"}"""), 2_000, 1_000)
        r.novo("b1", "voltarAoHub", 1_000)
        r.resultado("b1", "ok", 1_000)
        assertFalse(r.de("a1").toString().contains("segredo"))
        val outro = abrir()
        assertEquals("concluido", outro.de("b1")!!.getString("estado"))
        assertTrue(outro.vencidos(1_999).isEmpty())
        assertEquals("segredo", outro.vencidos(2_000).single().comando.getString("texto"))
        outro.resultado("a1", "ok", 2_000)
        assertFalse(disco.contains("segredo"))
        assertFalse(outro.cancelar("a1"))
        outro.agendar("c1", "voltarAoHub", JSONObject(), 9_000, 1_000)
        assertTrue(outro.cancelar("c1"))
        assertNull(outro.de("c1"))
    }

    @Test fun webhooks_soOQueFoiPedidoEFalhaNaoSeRepete() {
        val enviados = mutableListOf<String>()
        val c = WebhookConfig.parse(JSONArray("""[{"url":"https://a.com/x","quando":["bateria_baixa","login","erro"]},{"url":"http://a.com","quando":["*"]},{"url":"https://a.com/y"}]"""))
        assertEquals(1, c.size)
        Webhooks.config = { c }
        Webhooks.enviar = { _, o -> enviados += o.getString("evento") }
        try {
            Webhooks.avisar("alerta", "bateria_baixa", JSONObject())
            Webhooks.avisar("alerta", "cache_limpo", JSONObject())
            Webhooks.avisar("login", null, JSONObject())
            repeat(3) { Webhooks.avisar("erro", "rede", JSONObject().put("sistema", "ERP")) }
            assertEquals(listOf("alerta", "login", "erro"), enviados)
        } finally {
            Webhooks.config = { emptyList() }
            Webhooks.enviar = null
        }
    }

    @Test fun lista_gerenciaGrupoEWebhooks() {
        val c = LeitorLista.parseConfig("""{"aparelho":{"grupo":"Expedição","etiquetas":["doca","doca",""]},"gerencia":$json,
            "monitoramento":{"webhooks":[{"url":"https://a.com","quando":["*"]}]},"apps":[]}""")
        assertNotNull(c.gerencia)
        assertEquals("Expedição", c.grupo)
        assertEquals(listOf("doca"), c.etiquetas)
        assertEquals(1, c.webhooks.size)
        assertFalse(LeitorLista.parseConfig("""{"apps":[]}""").gerenciaNaLista)
        val desligada = LeitorLista.parseConfig("""{"gerencia":{"ativo":false},"apps":[]}""")
        assertTrue(desligada.gerenciaNaLista && desligada.gerencia == null)
    }
}
