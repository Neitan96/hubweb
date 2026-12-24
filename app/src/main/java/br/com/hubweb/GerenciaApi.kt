package br.com.hubweb

import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/** O que a gerência precisa do app. As implementações cuidam de ir à thread principal quando for preciso. */
interface PonteGerencia {
    fun nome(): String
    fun versao(): String
    fun totp(): TotpConfig?
    fun conferirTotp(codigo: String): Boolean
    /** Tokens criados pelo painel neste aparelho, e os nomes de tokens (da lista ou não) revogados aqui. */
    var tokensLocais: List<TokenGerencia>
    var revogados: Set<String>
    fun estado(): JSONObject
    fun uso(): JSONObject
    fun historico(n: Int): List<String>
    fun configuracao(): JSONObject
    fun conferirConfiguracao(texto: String): JSONObject
    /** null = aplicada; senão o motivo. */
    fun aplicarConfiguracao(texto: String): String?
    fun versoes(): JSONArray
    fun versao(id: String): String?
    fun mudarFonte(o: JSONObject): String?
    fun variaveis(): JSONArray
    fun comandos(lista: List<Pair<JSONObject, Long>>): JSONArray
    fun registro(): RegistroComandos
    fun rotinas(): JSONObject
    fun salvarRotinas(texto: String): String?
    fun documentos(): List<String>
    fun documento(nome: String): String?
    fun midias(): JSONArray
    fun salvarMidia(nome: String, arquivo: File): String?
    fun apagarMidia(nome: String): Boolean
    /** Imagem da tela do app; o segundo valor é o motivo, se não deu. */
    fun captura(): Pair<ByteArray?, String?>
    fun instalar(arquivo: File): String?
    /** Se dá para gerar o APK com a configuração, e o que iria nele. */
    fun apk(): JSONObject
    /** Lança, com o motivo, se não puder. */
    fun gerarApk(comToken: Boolean): Pair<String, Fluxo>
    /** Situação do aparelho para quem o procura; [comPosicao] liga o GPS por alguns segundos. */
    fun localizacao(comPosicao: Boolean): JSONObject
    fun temporario(nome: String): File
    fun recurso(ref: String?): RespostaHttp
    fun css(a: AparenciaPagina): String
    fun js(cfg: GerenciaConfig): String?
    fun pagina(): String
}

/** As rotas do painel e da API `/api/v1/`. O painel usa a mesma API, com uma sessão no lugar do token. */
class GerenciaApi(
    private val config: () -> GerenciaConfig?,
    private val ponte: PonteGerencia,
    val sessoes: SessoesGerencia,
    private val auditoria: AuditoriaGerencia,
    private val agora: () -> Long = System::currentTimeMillis,
) {
    private val consultas = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private class Recusa(val status: Int, val motivo: String) : Exception(motivo)

    fun responder(p: PedidoHttp): RespostaHttp {
        val cfg = config() ?: return erro(503, "A gerência está desligada.")
        return try {
            when {
                p.rota.startsWith("/api/v1/") -> api(p, cfg, p.rota.removePrefix("/api/v1/").trim('/'))
                p.metodo != "GET" -> erro(405, "Método não aceito.")
                p.rota == "/" -> pagina()
                p.rota == "/imagem" -> ponte.recurso(if (p.parametros["tipo"] == "fundo") cfg.aparencia.imagemFundo else cfg.aparencia.logo)
                p.rota == "/visual.css" -> RespostaHttp(200, "text/css; charset=utf-8", ponte.css(cfg.aparencia).toByteArray())
                p.rota == "/proprio.js" -> ponte.js(cfg)?.let { RespostaHttp(200, "text/javascript; charset=utf-8", it.toByteArray()) } ?: erro(404, "Sem script.")
                else -> erro(404, "Não encontrado.")
            }
        } catch (e: Recusa) {
            erro(e.status, e.motivo)
        }
    }

    /** Um pedido que veio pelo servidor, que já conferiu quem é: só a API, e nunca a entrada da rede local. */
    fun externo(p: PedidoHttp, cfg: GerenciaConfig, quem: String, perfil: Perfil): RespostaHttp = try {
        val rota = p.rota.removePrefix("/api/v1/").trim('/')
        if (rota == "entrar" || rota == "sair") erro(404, "Rota não encontrada.") else {
            sessoes.usouPeloServidor(quem)
            api(p, cfg, rota, Acessante(quem, perfil, p.origem, null))
        }
    } catch (e: Recusa) {
        erro(e.status, e.motivo)
    }

    private fun pagina(): RespostaHttp {
        // Só roda script com o número sorteado para esta resposta: texto injetado na página não executa.
        val nonce = ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        return RespostaHttp.html(
            ponte.pagina().replace("__NONCE__", nonce).toByteArray(),
            "default-src 'none'; script-src 'nonce-$nonce'; style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'",
        )
    }

    private fun erro(status: Int, motivo: String) = RespostaHttp.json(status, JSONObject().put("ok", false).put("erro", motivo))

    private fun certo(o: JSONObject = JSONObject()) = RespostaHttp.json(200, o.put("ok", true))

    private fun PedidoHttp.json(maximo: Int = 256 * 1024): JSONObject {
        if (tamanho > maximo) throw Recusa(413, "Grande demais.")
        val t = texto(maximo) ?: throw Recusa(400, "O pedido chegou incompleto.")
        return runCatching { JSONObject(t) }.getOrElse { throw Recusa(400, "O corpo não é um JSON válido.") }
    }

    private fun entrar(p: PedidoHttp, cfg: GerenciaConfig): RespostaHttp {
        if (sessoes.bloqueado(p.origem)) return erro(429, "Muitas tentativas. Espere alguns minutos.")
        val o = p.json(4_096)
        val u = cfg.usuarios.firstOrNull { it.usuario.equals(o.optString("usuario").trim(), true) }
        // Usuário que não existe também passa por uma conta igual, para o tempo de resposta não o denunciar.
        val senhaOk = Senhas.confere(o.optString("senha"), (u ?: cfg.usuarios.firstOrNull())?.senhaSha256) && u != null
        val pedeCodigo = ponte.totp()?.painel == true
        // O código só é gasto quando a senha está certa.
        if (!senhaOk || (pedeCodigo && !ponte.conferirTotp(o.optString("codigo")))) {
            val bloqueou = sessoes.errou(p.origem, o.optString("usuario"), cfg)
            auditoria.anotar(o.optString("usuario"), p.origem, "entrada recusada" + if (bloqueou) " (bloqueado por ${cfg.bloqueioMinutos} min)" else "")
            if (bloqueou) AppLog.alerta("gerencia_bloqueada", "muitas entradas recusadas de ${p.origem}")
            return erro(401, if (pedeCodigo) "Usuário, senha ou código incorreto." else "Usuário ou senha incorretos.")
        }
        val sessao = sessoes.entrou(u!!, p.origem, cfg)
        auditoria.anotar(u.usuario, p.origem, "entrou (${u.perfil.nome})")
        AppLog.historico("gerência → ${u.usuario} entrou (${p.origem})")
        Webhooks.avisar("gerencia", "gerencia_entrada", JSONObject().put("usuario", u.usuario).put("ip", p.origem))
        return certo(JSONObject().put("sessao", sessao).put("usuario", u.usuario).put("perfil", u.perfil.nome).put("sessaoMinutos", cfg.sessaoMinutos))
    }

    private fun quem(p: PedidoHttp, cfg: GerenciaConfig): Acessante {
        if (sessoes.bloqueado(p.origem)) throw Recusa(429, "Muitas tentativas. Espere alguns minutos.")
        p.cabecalhos["x-sessao"]?.let { return sessoes.de(it, p.origem, cfg) ?: throw Recusa(401, "A sessão terminou. Entre de novo.") }
        val token = p.cabecalhos["authorization"]?.takeIf { it.startsWith("Bearer ", true) }?.substring(7)?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw Recusa(401, "Entre no painel ou mande o token da API.")
        val hash = sha256Hex(token).toByteArray()
        val t = todosOsTokens(cfg).firstOrNull { java.security.MessageDigest.isEqual(it.hash.toByteArray(), hash) }
        if (t == null || t.hash in ponte.revogados || (t.ate != null && t.ate < agora())) {
            val bloqueou = sessoes.errou(p.origem, "(token)", cfg)
            auditoria.anotar(t?.nome ?: "?", p.origem, "token recusado" + if (bloqueou) " (bloqueado por ${cfg.bloqueioMinutos} min)" else "")
            throw Recusa(401, "Token inválido, vencido ou revogado.")
        }
        return Acessante("token ${t.nome}", t.perfil, p.origem, null)
    }

    private fun todosOsTokens(cfg: GerenciaConfig) = cfg.tokens + ponte.tokensLocais

    private fun api(p: PedidoHttp, cfg: GerenciaConfig, rota: String, externo: Acessante? = null): RespostaHttp {
        val chamada = "${p.metodo} $rota"
        if (chamada == "GET info") return certo(
            JSONObject().put("nome", ponte.nome()).put("titulo", cfg.aparencia.titulo ?: "Gerência do HubWeb")
                .put("pedeCodigo", ponte.totp()?.painel == true).put("aparencia", cfg.aparencia.json()).put("javascript", cfg.js != null || cfg.jsUrl != null),
        )
        if (chamada == "POST entrar") return entrar(p, cfg)
        val a = externo ?: quem(p, cfg)
        fun exige(perfil: Perfil) {
            if (a.perfil < perfil) {
                auditoria.anotar(a.nome, a.ip, "sem permissão: $chamada")
                throw Recusa(403, "Seu perfil (${a.perfil.nome}) não permite isso.")
            }
        }
        fun anotar(oque: String) = auditoria.anotar(a.nome, a.ip, oque)
        fun feito(motivo: String?, oque: String): RespostaHttp {
            anotar(oque + if (motivo == null) "" else " → recusado: $motivo")
            return if (motivo == null) certo() else erro(422, motivo)
        }
        val nome = rota.substringAfter('/', "").let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrDefault("") }
        return when (p.metodo + " " + rota.substringBefore('/') + if (nome.isEmpty()) "" else "/*") {
            // ---------------- leitura
            "POST sair" -> { sessoes.sair(a.sessao); anotar("saiu"); certo() }
            "GET eu" -> certo(JSONObject().put("usuario", a.nome).put("perfil", a.perfil.nome))
            "GET estado" -> certo(ponte.estado().put("versaoApp", ponte.versao()))
            "GET uso" -> certo(ponte.uso())
            "GET historico" -> {
                val filtro = p.parametros["filtro"].orEmpty()
                val linhas = ponte.historico(p.parametros["n"]?.toIntOrNull()?.coerceIn(1, 1_000) ?: 200).filter { filtro.isEmpty() || it.contains(filtro, true) }
                certo(JSONObject().put("linhas", JSONArray(linhas)))
            }
            "GET documentos" -> certo(JSONObject().put("documentos", JSONArray(ponte.documentos())))
            "GET documentos/*" -> ponte.documento(nome)?.let { certo(JSONObject().put("nome", nome).put("texto", it)) } ?: erro(404, "Documento não encontrado.")
            "GET comandos" -> certo(JSONObject().put("comandos", JSONArray(ponte.registro().todos())).put("tipos", JSONObject(Comando.TIPOS.mapValues { JSONArray(it.value) })))
            "GET comandos/*" -> ponte.registro().de(nome)?.let { certo(JSONObject().put("comando", it)) } ?: erro(404, "Comando não encontrado.")
            // ---------------- operador
            "GET variaveis" -> { exige(Perfil.OPERADOR); certo(JSONObject().put("variaveis", ponte.variaveis())) }
            "POST comandos" -> { exige(Perfil.OPERADOR); comandos(p.json(), a.perfil, ::anotar) }
            "DELETE comandos/*" -> { exige(Perfil.OPERADOR); anotar("cancelou o comando $nome"); if (ponte.registro().cancelar(nome)) certo() else erro(404, "Não há comando agendado com esse id.") }
            "GET localizacao" -> {
                exige(Perfil.OPERADOR)
                if (!cfg.localizar.ativo) throw Recusa(403, "A localização pelo painel está desligada (gerencia.localizar).")
                // O painel consulta a cada poucos segundos: uma linha por pessoa a cada 10 minutos basta.
                val chave = "${a.nome}@${a.ip}"
                if (agora() - (consultas[chave] ?: 0L) > 600_000L) {
                    if (consultas.size > 200) consultas.clear()
                    consultas[chave] = agora()
                    anotar("consultou a localização")
                }
                certo(ponte.localizacao(cfg.localizar.posicao).put("nome", ponte.nome()))
            }
            "GET captura" -> {
                exige(Perfil.OPERADOR)
                if (!cfg.captura) throw Recusa(403, "A captura de tela está desligada (capturaDeTela).")
                anotar("capturou a tela")
                val (img, motivo) = ponte.captura()
                if (img != null) RespostaHttp(200, "image/jpeg", img) else erro(409, motivo ?: "Não foi possível capturar a tela.")
            }
            // ---------------- administrador
            "GET configuracao" -> { exige(Perfil.ADMINISTRADOR); anotar("leu a configuração"); certo(ponte.configuracao()) }
            "POST configuracao/*" -> {
                exige(Perfil.ADMINISTRADOR)
                val o = p.json(MAXIMO_JSON)
                when (nome) {
                    "conferir" -> certo(ponte.conferirConfiguracao(o.optString("texto")))
                    "aplicar" -> feito(ponte.aplicarConfiguracao(o.optString("texto")), "aplicou uma configuração (modo Local)")
                    "fonte" -> feito(ponte.mudarFonte(o), "mudou a fonte da lista" + (if (!o.isNull("url")) " (url)" else "") + (if (!o.isNull("token")) " (token)" else "") + (if (!o.isNull("nome")) " (nome)" else ""))
                    "voltar" -> {
                        val t = ponte.versao(o.optString("id")) ?: return erro(404, "Versão não encontrada.")
                        feito(ponte.aplicarConfiguracao(t), "voltou a configuração de ${o.optString("id")}")
                    }
                    else -> erro(404, "Rota não encontrada.")
                }
            }
            // PIN digitado no painel: vira hash aqui, porque o navegador só calcula em página com HTTPS.
            "POST resumo" -> { exige(Perfil.ADMINISTRADOR); p.json(4_096).optString("texto").let { if (it.isEmpty()) erro(400, "Mande o texto.") else certo(JSONObject().put("hash", Senhas.nova(it))) } }
            "GET versoes" -> { exige(Perfil.ADMINISTRADOR); certo(JSONObject().put("versoes", ponte.versoes())) }
            "GET versoes/*" -> { exige(Perfil.ADMINISTRADOR); anotar("leu a versão $nome"); ponte.versao(nome)?.let { certo(JSONObject().put("texto", it)) } ?: erro(404, "Versão não encontrada.") }
            "GET rotinas" -> { exige(Perfil.ADMINISTRADOR); certo(ponte.rotinas()) }
            "PUT rotinas" -> { exige(Perfil.ADMINISTRADOR); feito(ponte.salvarRotinas(p.json().optJSONArray("rotinas")?.toString() ?: throw Recusa(400, "Mande \"rotinas\": [ ... ].")), "salvou as rotinas do aparelho") }
            "GET auditoria" -> { exige(Perfil.ADMINISTRADOR); certo(JSONObject().put("linhas", JSONArray(auditoria.ler(500)))) }
            "GET midias" -> { exige(Perfil.ADMINISTRADOR); certo(JSONObject().put("midias", ponte.midias())) }
            "PUT midias/*" -> { exige(Perfil.ADMINISTRADOR); enviarArquivo(p, MAXIMO_MIDIA) { feito(ponte.salvarMidia(nome, it), "enviou a imagem $nome") } }
            "DELETE midias/*" -> { exige(Perfil.ADMINISTRADOR); anotar("apagou a imagem $nome"); if (ponte.apagarMidia(nome)) certo() else erro(404, "Imagem não encontrada.") }
            "PUT app" -> { exige(Perfil.ADMINISTRADOR); enviarArquivo(p, MAXIMO_APK) { feito(ponte.instalar(it), "enviou um APK (${p.tamanho / 1024} KB)") } }
            "GET app" -> { exige(Perfil.ADMINISTRADOR); certo(ponte.apk()) }
            "POST app/*" -> {
                exige(Perfil.ADMINISTRADOR)
                if (nome != "gerar") return erro(404, "Rota não encontrada.")
                val comToken = p.json(4_096).optBoolean("incluirToken", false)
                val oque = "gerou um APK com a configuração, " + if (comToken) "com o token" else "sem o token"
                val (arquivo, fluxo) = try { ponte.gerarApk(comToken) } catch (e: Exception) { return feito(e.message ?: e.javaClass.simpleName, oque) }
                anotar(oque)
                RespostaHttp(200, TIPO_APK, ByteArray(0), mapOf("Content-Disposition" to "attachment; filename=\"$arquivo\""), fluxo)
            }
            "GET tokens" -> {
                exige(Perfil.ADMINISTRADOR)
                fun json(t: TokenGerencia, daLista: Boolean) = JSONObject().put("nome", t.nome).put("perfil", t.perfil.nome).put("daLista", daLista)
                    .put("ate", t.ate?.let { DeviceStats.iso(it) } ?: JSONObject.NULL).put("vencido", t.ate != null && t.ate < agora()).put("revogado", t.hash in ponte.revogados)
                certo(JSONObject().put("tokens", JSONArray(cfg.tokens.map { json(it, true) } + ponte.tokensLocais.map { json(it, false) })))
            }
            "POST tokens" -> { exige(Perfil.ADMINISTRADOR); criarToken(p.json(4_096), cfg, ::anotar) }
            "DELETE tokens/*" -> {
                exige(Perfil.ADMINISTRADOR)
                val alvos = todosOsTokens(cfg).filter { it.nome == nome }
                if (alvos.isEmpty()) return erro(404, "Token não encontrado.")
                anotar("revogou o token $nome")
                val locais = ponte.tokensLocais
                ponte.tokensLocais = locais.filter { it.nome != nome }
                // O da lista continua escrito lá: fica marcado como revogado neste aparelho.
                ponte.revogados = ponte.revogados + cfg.tokens.filter { it.nome == nome }.map { it.hash }
                certo()
            }
            else -> erro(404, "Rota não encontrada.")
        }
    }

    private fun comandos(o: JSONObject, perfil: Perfil, anotar: (String) -> Unit): RespostaHttp {
        val lista = if (o.has("comandos")) o.optJSONArray("comandos").objetos() else listOf(o)
        if (lista.isEmpty() || lista.size > 20) return erro(400, "Mande de 1 a 20 comandos.")
        lista.firstOrNull { c -> perfil < Perfil.ADMINISTRADOR && Comando.SO_ADMINISTRADOR.any { it.equals(c.optString("tipo").trim(), true) } }?.let {
            anotar("sem permissão: comando ${it.optString("tipo").take(40)}")
            return erro(403, "Seu perfil (${perfil.nome}) não permite o comando ${it.optString("tipo").take(40)}.")
        }
        val prontos = lista.map { c ->
            val em = if (c.isNull("em")) 0L else LeitorLista.parseData(c.optString("em"), false)
                ?: return erro(400, "Horário inválido em \"em\": use 2026-12-31T23:00.")
            c to em
        }
        val r = ponte.comandos(prontos)
        r.objetos().forEach { anotar("comando ${it.optString("tipo")} ${it.optString("id")} → ${it.optString("resultado").ifEmpty { it.optString("estado") }}") }
        return certo(JSONObject().put("resultados", r))
    }

    private fun criarToken(o: JSONObject, cfg: GerenciaConfig, anotar: (String) -> Unit): RespostaHttp {
        val nome = o.optString("nome").trim().take(60)
        val perfil = Perfil.de(o.optString("perfil"))
        if (nome.isEmpty() || perfil == null) return erro(400, "Informe o nome e o perfil (leitura, operador ou administrador).")
        if (todosOsTokens(cfg).any { it.nome.equals(nome, true) }) return erro(409, "Já há um token com esse nome.")
        if (ponte.tokensLocais.size >= 50) return erro(409, "Há tokens demais neste aparelho.")
        val dias = o.optInt("dias", 0).coerceIn(0, 3_650)
        val token = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        ponte.tokensLocais = ponte.tokensLocais + TokenGerencia(nome, sha256Hex(token), perfil, if (dias > 0) agora() + dias * 86_400_000L else null)
        anotar("criou o token $nome (${perfil.nome})")
        return certo(JSONObject().put("token", token).put("aviso", "Guarde agora: o aparelho só fica com o hash e não mostra o token de novo."))
    }

    private fun enviarArquivo(p: PedidoHttp, maximo: Long, usar: (File) -> RespostaHttp): RespostaHttp {
        if (p.tamanho <= 0) return erro(400, "Mande o arquivo no corpo do pedido.")
        if (p.tamanho > maximo) return erro(413, "O arquivo passa de ${maximo / (1024 * 1024)} MB.")
        val f = ponte.temporario("envio-${java.util.UUID.randomUUID()}")
        return try {
            f.parentFile?.mkdirs()
            if (f.parentFile?.usableSpace?.let { it < p.tamanho * 2 } == true) return erro(409, "Não há espaço no aparelho.")
            if (!f.outputStream().use { p.copiar(it) }) return erro(400, "O arquivo chegou incompleto.")
            usar(f)
        } finally {
            f.delete()
        }
    }

    private companion object {
        const val TIPO_APK = "application/vnd.android.package-archive"
        const val MAXIMO_JSON = 10_000_000
        const val MAXIMO_MIDIA = 3_000_000L
        const val MAXIMO_APK = 400_000_000L
    }
}
