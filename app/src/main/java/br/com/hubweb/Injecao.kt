package br.com.hubweb

import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

/** De onde sai o valor de um cookie ou de uma chave do localStorage injetados num sistema. */
sealed class FonteValor {
    data class Fixa(val valor: String) : FonteValor()
    /** Campo ("a.b.c") da resposta de `autenticacao.url`. */
    data class Autenticacao(val campo: String) : FonteValor()
    /** Outro sistema da lista: um cookie dele ou uma chave do localStorage dele. */
    data class Sistema(val sistema: String, val cookie: String?, val chave: String?) : FonteValor()
    data class Variavel(val nome: String) : FonteValor()
    /** Endereço https consultado com o aparelho e o colaborador; sem [campo], vale o corpo da resposta. */
    data class Endereco(val url: String, val token: String?, val campo: String?) : FonteValor()

    /** O valor é do colaborador identificado: fica só na memória e o que foi gravado no sistema é apagado quando ele sai. */
    val doColaborador: Boolean get() = this is Autenticacao || this is Endereco

    companion object {
        fun parse(o: JSONObject): FonteValor? {
            val g = o.optJSONObject("origem") ?: return if (o.isNull("valor")) null else Fixa(o.opt("valor").toString())
            fun str(k: String) = if (g.isNull(k)) null else g.optString(k).trim().takeIf { it.isNotEmpty() }
            return when (str("tipo")?.lowercase()) {
                "autenticacao" -> str("campo")?.let(::Autenticacao)
                "sistema" -> str("sistema")?.let { s ->
                    val cookie = str("cookie")
                    val chave = str("chave")
                    if (cookie == null && chave == null) null else Sistema(s.lowercase(), cookie, if (cookie != null) null else chave)
                }
                "variavel" -> Variaveis.nomeValido(str("variavel"))?.let(::Variavel)
                "endereco" -> str("url")?.takeIf { it.startsWith("https://", true) }?.let { Endereco(it, str("token"), str("campo")) }
                else -> null
            }
        }
    }
}

/** Um cookie (`cookies` do item) gravado antes de o sistema abrir. */
data class CookieInjetado(
    val nome: String, val fonte: FonteValor,
    /** null = só o endereço da `urlInicial`; senão vale também para os subdomínios. */
    val dominio: String?,
    val caminho: String = "/",
    /** null = conforme o esquema da `urlInicial`. */
    val seguro: Boolean? = null,
    val httpOnly: Boolean = true,
    val sameSite: String? = null,
    /** 0 = cookie de sessão. */
    val expiraEmMinutos: Int = 0,
    val sobrescrever: Boolean = true,
)

/** Uma chave do localStorage (`armazenamento` do item) gravada quando a página do [site] começa a carregar. */
data class ArmazenamentoInjetado(val chave: String, val fonte: FonteValor, val site: String?, val sobrescrever: Boolean = true)

/** Regras da injeção que não dependem do Android em execução. */
object Injecao {
    /** Limite dos navegadores para nome + valor de um cookie. */
    const val MAXIMO_COOKIE = 4096
    const val MAXIMO_ARMAZENAMENTO = 1_000_000
    private const val MAXIMO_ITENS = 50
    private val NOME_COOKIE = Regex("[!#$%&'*+.^_`|~0-9A-Za-z-]{1,200}")
    private val DOMINIO = Regex("[a-z0-9]([a-z0-9.-]*[a-z0-9])?")

    fun cookies(a: JSONArray?): List<CookieInjetado> = a.objetos().mapNotNull { o ->
        val nome = o.optString("nome").trim().takeIf { NOME_COOKIE.matches(it) } ?: return@mapNotNull null
        CookieInjetado(
            nome, FonteValor.parse(o) ?: return@mapNotNull null,
            dominio = o.texto("dominio")?.lowercase()?.removePrefix(".")?.takeIf { DOMINIO.matches(it) },
            caminho = o.texto("caminho")?.takeIf { it.startsWith("/") && it.none { c -> c == ';' || c.isISOControl() } } ?: "/",
            seguro = if (o.isNull("seguro")) null else o.optBoolean("seguro"),
            httpOnly = o.isNull("httpOnly") || o.optBoolean("httpOnly", true),
            sameSite = when (o.texto("sameSite")?.lowercase()) { "lax" -> "Lax"; "strict" -> "Strict"; "none" -> "None"; else -> null },
            expiraEmMinutos = o.optInt("expiraEmMinutos", 0).coerceIn(0, 525_600),
            sobrescrever = o.isNull("sobrescrever") || o.optBoolean("sobrescrever", true),
        )
    }.take(MAXIMO_ITENS)

    fun armazenamento(a: JSONArray?): List<ArmazenamentoInjetado> = a.objetos().mapNotNull { o ->
        val chave = o.texto("chave")?.take(500) ?: return@mapNotNull null
        ArmazenamentoInjetado(
            chave, FonteValor.parse(o) ?: return@mapNotNull null, o.texto("site")?.let(::site),
            sobrescrever = o.isNull("sobrescrever") || o.optBoolean("sobrescrever", true),
        )
    }.take(MAXIMO_ITENS)

    private fun JSONObject.texto(k: String) = if (isNull(k)) null else optString(k).trim().takeIf { it.isNotEmpty() }

    /** "https://host[:porta]" de um endereço; null se não for http(s). */
    fun site(url: String?): String? = runCatching {
        val u = java.net.URI(url!!.substringBefore('?').substringBefore('#').trim())
        val esquema = u.scheme.lowercase()
        val porta = if (u.port == -1 || (esquema == "https" && u.port == 443) || (esquema == "http" && u.port == 80)) "" else ":${u.port}"
        if (esquema == "https" || esquema == "http") "$esquema://${u.host.lowercase()}$porta" else null
    }.getOrNull()

    /** O cookie só pode ir para um domínio do próprio sistema: o dele, um acima ou um abaixo. */
    fun dominioDoItem(dominio: String, hosts: Collection<String>): Boolean =
        '.' in dominio && hosts.any { h -> h.equals(dominio, true) || h.endsWith(".$dominio", true) || dominio.endsWith(".$h", true) }

    /** Por que o cookie não pode ser gravado com este valor; null = pode. */
    fun problema(c: CookieInjetado, valor: String): String? = when {
        valor.any { it == ';' || it.isISOControl() } -> "o valor tem um caractere que um cookie não aceita (ponto e vírgula ou quebra de linha)"
        c.nome.length + valor.toByteArray(Charsets.UTF_8).size > MAXIMO_COOKIE -> "o valor passa de 4 KB, o limite dos navegadores; use `armazenamento`"
        else -> null
    }

    /** O texto do cabeçalho `Set-Cookie`. */
    fun cabecalho(c: CookieInjetado, valor: String, seguro: Boolean): String = buildString {
        append(c.nome).append('=').append(valor).append("; Path=").append(c.caminho)
        c.dominio?.let { append("; Domain=").append(it) }
        if (seguro) append("; Secure")
        if (c.httpOnly) append("; HttpOnly")
        c.sameSite?.let { append("; SameSite=").append(it) }
        if (c.expiraEmMinutos > 0) append("; Max-Age=").append(c.expiraEmMinutos * 60L)
    }

    /**
     * Script que grava as chaves do [site] uma vez por abertura do sistema ([marca]): o que a página mudar depois (um token
     * renovado, por exemplo) não é desfeito ao navegar.
     */
    fun script(site: String, chaves: List<Triple<String, String, Boolean>>, marca: String): String {
        val lista = JSONArray().apply { chaves.forEach { (k, v, s) -> put(JSONArray().put(k).put(v).put(s)) } }
        // "</" e os separadores de linha do Unicode não podem aparecer crus num script.
        val dados = lista.toString().replace("</", "<\\/").replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")
        return "(function(){try{if(location.origin!==${JSONObject.quote(site)})return;" +
            "var M='__hubweb_inj',I=${JSONObject.quote(marca)};if(sessionStorage.getItem(M)===I)return;" +
            "$dados.forEach(function(c){if(c[2]||localStorage.getItem(c[0])===null)localStorage.setItem(c[0],c[1]);});" +
            "sessionStorage.setItem(M,I);}catch(e){}})();"
    }

    /** Script do sistema de onde outro lê: avisa o app do valor das [chaves] quando mudam. */
    fun scriptLeitura(chaves: Collection<String>): String =
        "(function(){if(window!==window.top)return;var K=${JSONArray(chaves)},A={};function v(){try{K.forEach(function(k){var x=localStorage.getItem(k);" +
            "if(x!==A[k]){A[k]=x;HubWebGuarda.postMessage(JSON.stringify([k,x]));}});}catch(e){}}" +
            "v();setInterval(v,3000);addEventListener('pagehide',v);document.addEventListener('visibilitychange',v);})();"
}
