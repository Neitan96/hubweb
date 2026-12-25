package br.com.hubweb

import org.json.JSONArray
import org.json.JSONObject

/** O chat para quem está na mesma rede: a página (`/`), a escolha do canal, a entrada e as mensagens. */
class ServidorConversa(
    private val config: ConversaConfig,
    /** Os canais da rede local, na ordem da lista. */
    private val canais: List<Pair<CanalConfig, ConversaCore>>,
    private val pagina: () -> ByteArray,
    /** Valor de uma variável que pode sair do aparelho; null = não mostrar. */
    private val variavel: (String) -> String? = { null },
    /** Imagem de uma referência da aparência ("logo" ou "fundo") e o CSS do canal. */
    private val imagem: (String?) -> RespostaHttp = { RespostaHttp.erro(404, "Imagem indisponível.") },
    private val css: (AparenciaPagina) -> String = { "" },
    private val aoReceber: (CanalConfig, Mensagem) -> Unit,
) {
    private val http = ServidorHttp("conversa", extras = { cors(it["origin"]) }, responder = ::responder)

    fun iniciar(porta: Int = config.porta): Int = http.iniciar(porta)

    /** Na porta da lista ou, se estiver ocupada, na primeira livre de `portasAlternativas`. */
    fun iniciarNaLivre(): Int = http.iniciar(listOf(config.porta) + config.portasAlternativas)

    fun parar() = http.parar()

    private fun cors(origem: String?): Map<String, String> {
        val liberada = config.origemLiberada(origem) ?: return mapOf("Vary" to "Origin")
        return mapOf(
            "Access-Control-Allow-Origin" to liberada,
            "Access-Control-Allow-Headers" to "Content-Type, X-Sessao",
            "Access-Control-Allow-Methods" to "GET, POST, OPTIONS",
            // O Chrome pede quando uma página pública chama um endereço da rede privada.
            "Access-Control-Allow-Private-Network" to "true",
            "Access-Control-Max-Age" to "600", "Vary" to "Origin",
        )
    }

    /** O canal pedido; sem `canal`, o primeiro (é o que os programas feitos antes dos canais esperam). */
    private fun canal(id: String?) = if (id.isNullOrEmpty()) canais.first() else canais.firstOrNull { it.first.id == id }

    private fun responder(p: PedidoHttp): RespostaHttp {
        val sessao = p.cabecalhos["x-sessao"]
        val pedido = { runCatching { JSONObject(p.texto(MAXIMO_CORPO).orEmpty()) }.getOrDefault(JSONObject()) }
        if (p.tamanho > MAXIMO_CORPO) return RespostaHttp.erro(413, "Grande demais.")
        return when ("${p.metodo} ${p.rota}") {
            "GET /" -> RespostaHttp.html(pagina(), CSP)
            "GET /api/info" -> {
                val (c, _) = canal(p.parametros["canal"]) ?: return semCanal()
                RespostaHttp.json(
                    200,
                    JSONObject().put("titulo", if (canais.size == 1) c.nome else config.titulo).put("senha", !c.semSenha)
                        .put("aparencia", (if (p.parametros["canal"].isNullOrEmpty() && canais.size > 1) config.aparencia else c.aparencia).json())
                        .put("canais", JSONArray(canais.map { (x, _) -> JSONObject().put("id", x.id).put("nome", x.nome).put("senha", !x.semSenha).put("logo", x.aparencia.logo != null) })),
                )
            }
            "GET /imagem" -> {
                val a = aparencia(p) ?: return semCanal()
                imagem(if (p.parametros["tipo"] == "fundo") a.imagemFundo else a.logo)
            }
            "GET /visual.css" -> RespostaHttp(200, "text/css; charset=utf-8", css(aparencia(p) ?: return semCanal()).toByteArray(Charsets.UTF_8))
            "POST /api/entrar" -> {
                val o = pedido()
                val (c, core) = canal(o.optString("canal")) ?: return semCanal()
                when (val r = core.entrar(c.senhaSha256, p.origem, o.optString("nome"), o.optString("senha"), c::ehGeral)) {
                    is ConversaCore.Entrada.Ok -> {
                        AppLog.historico("conversa (${c.nome}) → ${o.optString("nome").trim().take(40)} entrou (${p.origem})")
                        RespostaHttp.json(200, JSONObject().put("sessao", r.sessao).put("canal", c.id))
                    }
                    is ConversaCore.Entrada.Recusada -> {
                        AppLog.historico("conversa (${c.nome}) → entrada recusada (${p.origem})")
                        RespostaHttp.erro(r.status, r.motivo)
                    }
                }
            }
            "POST /api/enviar" -> {
                val (c, core) = daSessao(sessao) ?: return semSessao()
                val m = core.doVisitante(sessao, pedido().optString("texto")) ?: return semSessao()
                aoReceber(c, m)
                RespostaHttp.json(200, JSONObject().put("ok", true))
            }
            "GET /api/mensagens" -> {
                val (c, core) = daSessao(sessao) ?: return semSessao()
                val novas = core.novas(sessao, p.parametros["desde"]?.toLongOrNull() ?: 0) ?: return semSessao()
                RespostaHttp.json(
                    200,
                    JSONObject().put(
                        "mensagens",
                        JSONArray(novas.map { JSONObject().put("n", it.n).put("de", it.de).put("texto", it.texto).put("hora", it.hora).put("coletor", it.doColetor).put("chamado", it.chamado) }),
                    ).put(
                        "variaveis",
                        JSONArray(c.variaveis.mapNotNull { nome ->
                            variavel(nome)?.takeIf { it.isNotEmpty() }?.let { JSONObject().put("nome", nome).put("valor", it) }
                        }),
                    ).apply { if (c.mostrarPresentes) put("presentes", JSONArray(core.presentes())) },
                )
            }
            else -> RespostaHttp.erro(404, "Não encontrado.")
        }
    }

    private fun aparencia(p: PedidoHttp): AparenciaPagina? =
        if (p.parametros["canal"].isNullOrEmpty() && canais.size > 1) config.aparencia else canal(p.parametros["canal"])?.first?.aparencia

    private fun daSessao(sessao: String?) = canais.firstOrNull { it.second.conhece(sessao) }

    private fun semCanal() = RespostaHttp.erro(404, "Canal não encontrado.")

    private fun semSessao() = RespostaHttp.erro(401, "Entre de novo.")

    private companion object {
        const val MAXIMO_CORPO = 4_096
        const val CSP = "default-src 'none'; script-src 'unsafe-inline'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; connect-src 'self'; worker-src blob:; frame-ancestors 'none'; base-uri 'none'; form-action 'none'"
    }
}
