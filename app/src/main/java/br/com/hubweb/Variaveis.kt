package br.com.hubweb

import android.net.Uri
import android.os.Handler
import android.os.SystemClock
import android.webkit.JavascriptInterface
import androidx.compose.runtime.mutableStateMapOf
import org.json.JSONArray
import org.json.JSONObject

/** O valor que uma captura (ou um comando) gravou numa variável. [sistema] fica vazio no que veio de comando. */
class ValorVariavel(
    val variavel: String,
    val sistema: String,
    val valor: String,
    val desde: Long,
    val fonte: String,
    /** Veja [CapturaConfig.envio]. */
    val envio: String,
    val envioSegundos: Int,
    val manter: Boolean,
) {
    /** false = o valor fica só no app: não vai em evento, telemetria nem registro de uso. */
    val enviavel: Boolean get() = envio != CapturaConfig.LOCAL

    fun json() = JSONObject().put("variavel", variavel).put("sistema", sistema).put("valor", valor).put("desde", desde)
        .put("fonte", fonte).put("envio", envio).put("envioSegundos", envioSegundos).put("manter", manter)
}

/**
 * Variáveis do app, globais: cada captura de um item (e o comando `definirVariavel`) grava um valor; vale o último,
 * de qualquer sistema. Sem nenhum valor gravado, vale o fixo da lista (bloco `variaveis`). Os valores duram até o
 * aparelho reiniciar, salvo os de `manter`. A variável `usuario` é quem está logado em cada sistema.
 */
class Variaveis(private val prefs: Prefs) {
    /** Chave = "<id do item>#<índice da captura>" ou "cmd#<variável>". Observável pela interface. */
    val states = mutableStateMapOf<String, ValorVariavel>()

    var telemetry: Telemetry? = null

    /** Valores escritos na lista. */
    var fixas: () -> Map<String, String> = { emptyMap() }

    private val enviadoEm = HashMap<String, Long>()

    init {
        ler(prefs.usersJson).forEach { (k, v) -> states[k] = v }
    }

    private fun key(item: AppItem, idx: Int) = "${item.id}#$idx"

    fun get(item: AppItem, idx: Int): ValorVariavel? = states[key(item, idx)]

    /** O valor mais recente de [nome]; com [sistema], só o que aquele sistema gravou. */
    fun estado(nome: String, sistema: String? = null): ValorVariavel? {
        val n = nome.trim().lowercase()
        return states.values.filter { it.variavel == n && (sistema == null || it.sistema.equals(sistema.trim(), ignoreCase = true)) }
            .maxByOrNull { it.desde }
    }

    /** O valor de [nome] como os sistemas o veem: o último gravado ou, sem nenhum, o fixo da lista; "" se não houver. */
    fun valor(nome: String, sistema: String? = null): String =
        estado(nome, sistema)?.valor ?: if (sistema == null) fixas()[nome.trim().lowercase()].orEmpty() else ""

    /** Como [valor], mas só o que pode sair do aparelho: valores locais (como o token) devolvem null. */
    fun valorExposto(nome: String): String? {
        val v = estado(nome)
        return if (v == null) fixas()[nome.trim().lowercase()] else v.valor.takeIf { v.enviavel }
    }

    /** O usuário identificado mais recentemente, entre os que podem sair do aparelho. */
    fun usuarioAtual(): ValorVariavel? = states.values.filter { it.variavel == USUARIO && it.enviavel }.maxByOrNull { it.desde }

    /** O login do sistema [sistema] que pode sair do aparelho (telemetria, registro de uso). */
    fun login(sistema: String): String? =
        states.values.filter { it.variavel == USUARIO && it.enviavel && it.sistema == sistema }.maxByOrNull { it.desde }?.valor

    /**
     * [valor] vazio = a captura não vê nada (ex.: ninguém logado). `idx` é a posição da captura em `item.capturas`.
     * [novo] = uma ação confirmada (login): vale mesmo com o valor de antes. Chamar na thread principal.
     */
    fun report(item: AppItem, idx: Int, valor: String, fonte: String, novo: Boolean = false) {
        val cfg = item.capturas.getOrNull(idx) ?: return
        val k = key(item, idx)
        val prev = states[k]
        val texto = valor.take(MAXIMO_VALOR)
        if (texto.isEmpty()) {
            if (prev != null) remover(k, fonte)
            return
        }
        // Mesmo valor de novo só conta numa ação confirmada: renova o "desde" e avisa outra vez (sem isso, logout e
        // login do mesmo usuário nunca chegariam ao servidor).
        if (prev?.valor == texto && !novo) return
        if (!cabe(cfg.variavel)) return
        val atual = ValorVariavel(cfg.variavel, item.nome, texto, System.currentTimeMillis(), fonte, cfg.envio, cfg.envioSegundos, cfg.manter)
        states[k] = atual
        save()
        avisar(atual, prev?.valor)
    }

    /** Comando `definirVariavel`: grava ou, com [valor] vazio, apaga a variável. Devolve o resultado do comando. */
    fun definir(nome: String, valor: String, manter: Boolean, envio: String, envioSegundos: Int): String {
        val n = nomeValido(nome) ?: return "nome inválido"
        if (valor.isEmpty()) {
            states.filterValues { it.variavel == n }.keys.toList().forEach { remover(it, "comando") }
            return "ok"
        }
        if (!cabe(n)) return "limite de variáveis"
        val anterior = estado(n)?.valor
        val atual = ValorVariavel(n, "", valor.take(MAXIMO_VALOR), System.currentTimeMillis(), "comando", envio, envioSegundos, manter)
        states["cmd#$n"] = atual
        save()
        if (anterior != atual.valor) avisar(atual, anterior)
        return "ok"
    }

    /** Valor vindo da entrada do colaborador (`autenticacao.variaveis`, ex.: token): fica só no aparelho. */
    fun daAutenticacao(nome: String, valor: String, manter: Boolean) {
        if (valor.isEmpty() || !cabe(nome)) return
        // O token não é cortado no limite das capturas: cortado, não serviria.
        states["$PREFIXO_AUTH$nome"] =
            ValorVariavel(nome, "", valor.take(MAXIMO_TOKEN), System.currentTimeMillis(), "autenticacao", CapturaConfig.LOCAL, 300, manter)
        save()
    }

    /** O colaborador saiu: apaga o que a entrada dele gravou. */
    fun limparAutenticacao() {
        val chaves = states.keys.filter { it.startsWith(PREFIXO_AUTH) }
        if (chaves.isEmpty()) return
        chaves.forEach { states.remove(it) }
        save()
    }

    private fun cabe(nome: String) = states.values.any { it.variavel == nome } || states.values.distinctBy { it.variavel }.size < MAXIMO

    private fun remover(k: String, fonte: String) {
        val prev = states.remove(k) ?: return
        enviadoEm.remove(k)
        save()
        if (prev.envio != CapturaConfig.IMEDIATO) return
        if (prev.variavel == USUARIO) telemetry?.sendEvent("logout", prev.sistema, prev.valor, fonte, null)
        else enviarEvento(listOf(Triple(prev, "", prev.valor)), fonte)
    }

    private fun avisar(atual: ValorVariavel, anterior: String?) {
        if (atual.envio != CapturaConfig.IMEDIATO) return
        if (atual.variavel == USUARIO) {
            // Mesmo valor (login repetido) é um novo "login", não uma "troca".
            val troca = anterior != null && anterior != atual.valor
            telemetry?.sendEvent(if (troca) "troca" else "login", atual.sistema, atual.valor, atual.fonte, anterior.takeIf { troca })
        } else {
            enviarEvento(listOf(Triple(atual, atual.valor, anterior)), atual.fonte)
        }
    }

    private fun enviarEvento(mudancas: List<Triple<ValorVariavel, String, String?>>, fonte: String) {
        val lista = JSONArray()
        mudancas.forEach { (v, valor, anterior) ->
            lista.put(
                JSONObject().put("nome", v.variavel).put("valor", valor.ifEmpty { null } ?: JSONObject.NULL)
                    .put("anterior", anterior ?: JSONObject.NULL).put("sistema", v.sistema.ifEmpty { null } ?: JSONObject.NULL)
                    .put("fonte", v.fonte).put("desde", DeviceStats.iso(v.desde)),
            )
        }
        val sistema = mudancas.map { it.first.sistema }.distinct().singleOrNull().orEmpty()
        telemetry?.sendEvent("variaveis", sistema, "", fonte, null, variaveis = lista)
    }

    /** Envia, num evento só, as variáveis de envio periódico cujo intervalo venceu. Chamado a cada 15 s. */
    fun enviarPeriodicos(agora: Long = SystemClock.elapsedRealtime()) {
        val vencidas = states.entries.filter { (k, v) ->
            v.envio == CapturaConfig.PERIODICO && agora - enviadoEm.getOrPut(k) { agora } >= v.envioSegundos * 1000L
        }
        if (vencidas.isEmpty()) return
        vencidas.forEach { enviadoEm[it.key] = agora }
        enviarEvento(vencidas.map { Triple(it.value, it.value.valor, it.value.valor) }, "periodico")
    }

    fun daAutenticacao(nome: String) = states.values.any { it.variavel == nome && it.fonte == "autenticacao" }

    /** Apaga o que o sistema gravou (cache e cookies dele foram limpos): cada usuário vira logout. */
    fun limparItem(item: AppItem, fonte: String) {
        item.capturas.forEachIndexed { idx, _ -> report(item, idx, "", fonte) }
    }

    /** Aparelho parado: apaga as capturas com `limparNoTimeout` (aparelho compartilhado). */
    fun onTimeout(items: List<AppItem>) {
        for (item in items) {
            item.capturas.forEachIndexed { idx, c -> if (c.limparNoTimeout) report(item, idx, "", "timeout") }
        }
    }

    /** Apaga tudo, inclusive o que tem `manter` (comando `limparDados`), sem eventos. */
    fun limparTudo() {
        states.clear()
        enviadoEm.clear()
        save()
    }

    /** Comando `apagarVariaveis`: todas, menos as da identificação do colaborador (essas saem com `encerrarSessao`). */
    fun limparMenosAutenticacao(): Int {
        val chaves = states.keys.filter { !it.startsWith(PREFIXO_AUTH) }
        chaves.forEach { remover(it, "comando") }
        return chaves.size
    }

    private fun save() {
        prefs.usersJson = escrever(states)
    }

    companion object {
        const val USUARIO = "usuario"
        const val MAXIMO = 200
        const val MAXIMO_VALOR = 500
        private const val MAXIMO_TOKEN = 8_000
        private const val PREFIXO_AUTH = "auth#"
        private val NOME = Regex("[a-z0-9_]{1,40}")

        /** O nome em minúsculas, ou null se não serve para variável. */
        fun nomeValido(nome: String?): String? = nome?.trim()?.lowercase()?.takeIf { NOME.matches(it) }

        private fun escrever(estados: Map<String, ValorVariavel>): String {
            val o = JSONObject()
            estados.forEach { (k, v) -> o.put(k, v.json()) }
            return o.toString()
        }

        private fun ler(json: String): Map<String, ValorVariavel> {
            val out = LinkedHashMap<String, ValorVariavel>()
            runCatching {
                val o = JSONObject(json.ifEmpty { "{}" })
                for (k in o.keys()) {
                    if ('#' !in k) continue
                    val v = o.getJSONObject(k)
                    // Formato antigo (só usuários): "login" no lugar de "valor" e "evento" no lugar de "envio".
                    out[k] = ValorVariavel(
                        v.optString("variavel").ifEmpty { USUARIO }, v.optString("sistema"),
                        v.optString("valor").ifEmpty { v.getString("login") }, v.getLong("desde"), v.optString("fonte"),
                        v.optString("envio").ifEmpty { if (v.optBoolean("evento")) CapturaConfig.IMEDIATO else CapturaConfig.TELEMETRIA },
                        v.optInt("envioSegundos", 300), v.optBoolean("manter"),
                    )
                }
            }
            return out
        }

        /** Depois de um reinício do aparelho, só fica o que tem `manter`. */
        fun soAsMantidas(json: String): String = escrever(ler(json).filterValues { it.manter })
    }
}

/**
 * Ponte entre os scripts de captura da página e o app (exposta como `HubWebUser`). Só aceita chamadas
 * de páginas cujo endereço casa com o `urlPermitida` do item. Nunca recebe senha.
 */
class UserBridge(
    private val item: AppItem,
    private val tracker: Variaveis,
    private val main: Handler,
) {
    // Obtido ao criar a ponte (thread principal): os métodos chamados pela página rodam em outra thread.
    private val cookies = Sessoes.cookies(item)

    @JavascriptInterface
    fun report(valor: String?, fonte: String?, href: String?, idx: Int, novo: Boolean) {
        if (!allowed(href)) return
        val cfg = item.capturas.getOrNull(idx) ?: return
        val texto = valor.orEmpty().trim().take(Variaveis.MAXIMO_VALOR)
        val origem = fonte.orEmpty().ifEmpty { cfg.tipo }
        main.post { tracker.report(item, idx, texto, origem, novo) }
    }

    /** O script de um iframe pergunta se a página dele é permitida antes de se instalar. */
    @JavascriptInterface
    fun permitido(href: String?): Boolean = allowed(href)

    /** Valor de um cookie (inclusive HttpOnly, que a página não enxerga) do endereço informado. */
    @JavascriptInterface
    fun cookie(url: String?, name: String?): String {
        if (!allowed(url) || name.isNullOrEmpty()) return ""
        val raw = cookies.getCookie(url) ?: return ""
        val hit = raw.split(";").map { it.trim() }.firstOrNull { it.startsWith("$name=") } ?: return ""
        return Uri.decode(hit.substringAfter("="))
    }

    private fun allowed(href: String?) =
        href != null && runCatching { item.allows(Uri.parse(href)) }.getOrDefault(false)
}
