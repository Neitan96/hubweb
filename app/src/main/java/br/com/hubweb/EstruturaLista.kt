package br.com.hubweb

import java.net.URI
import org.json.JSONObject

/**
 * O JSON é organizado por assunto (`configuracao`, `aparelho`, `seguranca`, `sistemas`, `aparencia`, `automacao`,
 * `monitoramento`...). Aqui ele é passado para as chaves que o leitor usa, que são as do formato antigo (tudo solto na raiz);
 * por isso as listas antigas continuam valendo. Se a mesma informação vier nos dois lugares, vale a do formato novo.
 */
object EstruturaLista {
    /** Blocos que têm `url` e `token` e podem aproveitar o bloco `servidor`. */
    private val COM_SERVIDOR = listOf("dicas", "autenticacao", "notificacoes", "telemetria", "eventos", "uso", "conversa")

    fun normalizar(lista: JSONObject): JSONObject {
        val r = JSONObject(lista.toString())
        fun mover(de: JSONObject?, chave: String, para: String, destino: JSONObject = r) {
            if (de != null && !de.isNull(chave)) destino.put(para, de.get(chave))
        }

        val configuracao = r.optJSONObject("configuracao")
        mover(configuracao, "versao", "versao")
        mover(configuracao, "novaUrl", "novaConfigUrl")
        mover(configuracao, "novoToken", "novoToken")

        val aparelho = r.optJSONObject("aparelho")
        mover(aparelho, "nome", "nomeDispositivo")
        mover(aparelho, "grupo", "grupoDispositivo")
        mover(aparelho, "etiquetas", "etiquetasDispositivo")
        mover(aparelho, "desativacao", "desativacao")
        mover(aparelho, "remocao", "remocao")

        r.optJSONObject("seguranca")?.let { seg ->
            mover(seg, "kiosk", "modoKiosk")
            mover(seg, "pinSistemas", "pin", seg)
            mover(seg, "integridade", "adulterado", seg)
            mover(seg, "bloquearCaptura", "bloquearCapturaTela", seg)
            seg.optJSONObject("telaConfiguracoes")?.let { tela ->
                mover(tela, "senhaSha256", "senhaSha256")
                val protecao = JSONObject(tela.toString()).apply { remove("senhaSha256") }
                if (protecao.length() > 0) seg.put("configuracoes", protecao)
            }
        }

        val sistemas = r.optJSONObject("sistemas")
        mover(sistemas, "motor", "motorPadrao")
        mover(sistemas, "teclado", "tecladoPadrao")
        mover(sistemas, "tecladoBotao", "tecladoBotaoPadrao")
        mover(sistemas, "acessibilidade", "acessibilidadePadrao")
        mover(sistemas, "barra", "barraPadrao")
        mover(sistemas, "atalhos", "atalhosPadrao")
        mover(sistemas, "imprimir", "imprimirPadrao")
        mover(sistemas, "tecladoBloqueio", "tecladoBloqueioPadrao")
        mover(sistemas, "webviewMinimo", "webviewMinimo")
        mover(sistemas, "prepararGecko", "prepararGecko")
        mover(sistemas, "descarregarGecko", "descarregarGecko")
        mover(sistemas, "atualizacaoAuto", "atualizacaoAutoPadrao")
        mover(sistemas, "abrirAoEntrar", "abrirAoEntrar")
        mover(sistemas, "abertos", "sistemasAbertos")
        mover(sistemas, "inatividadeMinutos", "timeoutInatividadeMinutos")

        val aparencia = r.optJSONObject("aparencia")
        mover(aparencia, "calculadora", "calculadora")
        mover(aparencia, "dicas", "dicas")
        aparencia?.optJSONObject("paginas")?.let { paginas ->
            mover(paginas, "itens", "itensPorPagina", aparencia)
            mover(paginas, "mostrarIndicador", "indicadorPaginas", aparencia)
        }

        val automacao = r.optJSONObject("automacao")
        mover(automacao, "comandos", "comandos")
        mover(automacao, "rotinas", "rotinas")

        val monitoramento = r.optJSONObject("monitoramento")
        mover(monitoramento, "telemetria", "telemetria")
        mover(monitoramento, "eventos", "eventos")
        mover(monitoramento, "uso", "uso")
        mover(monitoramento, "webhooks", "webhooks")
        mover(monitoramento, "lentidao", "lentidao")
        mover(monitoramento, "cobertura", "cobertura")
        mover(monitoramento, "alertas", "alertas_servidor")
        // O alerta de relógio desajustado só avisa, por isso fica junto dos outros alertas; o leitor o procura em seguranca.relogio.
        monitoramento?.optJSONObject("alertas")?.takeIf { !it.isNull("desvioRelogioMinutos") }?.let { alertas ->
            val seg = r.optJSONObject("seguranca") ?: JSONObject().also { r.put("seguranca", it) }
            seg.put("relogio", JSONObject().put("alertarDesvioMinutos", alertas.get("desvioRelogioMinutos")))
        }

        r.optJSONObject("servidor")?.let { aplicarServidor(r, it) }
        return r
    }

    /**
     * `url` começando com "/" é um caminho no servidor. O token do servidor só vai para blocos que apontam para ele
     * (mesmo protocolo, nome e porta): nunca para outro endereço.
     */
    private fun aplicarServidor(r: JSONObject, servidor: JSONObject) {
        fun texto(o: JSONObject, k: String) = if (o.isNull(k)) null else o.optString(k).trim().takeIf { it.isNotEmpty() }
        val base = texto(servidor, "url")?.takeIf { origem(it) != null }?.trimEnd('/') ?: return
        val token = texto(servidor, "token")
        for (nome in COM_SERVIDOR) {
            // O chat tem o endereço em `conversa.servidor`.
            val bloco = (if (nome == "conversa") r.optJSONObject(nome)?.optJSONObject("servidor") else r.optJSONObject(nome)) ?: continue
            var url = texto(bloco, "url") ?: continue
            if (url.startsWith("/")) {
                url = base + url
                bloco.put("url", url)
            }
            if (token != null && texto(bloco, "token") == null && origem(url) == origem(base)) bloco.put("token", token)
        }
    }

    private fun origem(url: String): String? = runCatching {
        val u = URI(url.trim())
        val esquema = u.scheme?.lowercase()?.takeIf { it == "http" || it == "https" } ?: return null
        val host = u.host?.lowercase() ?: return null
        val porta = if (u.port >= 0) u.port else if (esquema == "https") 443 else 80
        "$esquema://$host:$porta"
    }.getOrNull()
}
