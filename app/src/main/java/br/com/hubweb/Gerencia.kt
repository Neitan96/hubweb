package br.com.hubweb

import java.net.InetAddress
import java.security.SecureRandom
import org.json.JSONArray
import org.json.JSONObject

/** O que cada um pode na gerência: cada perfil inclui os anteriores. */
enum class Perfil(val nome: String) {
    LEITURA("leitura"), OPERADOR("operador"), ADMINISTRADOR("administrador");

    companion object {
        fun de(v: String?): Perfil? = values().firstOrNull { it.nome.equals(v?.trim(), true) }
    }
}

class UsuarioGerencia(val usuario: String, val senhaSha256: String, val perfil: Perfil)

/** Token da API: [hash] é o SHA-256 dele; [ate] é quando vence (null = nunca). */
class TokenGerencia(val nome: String, val hash: String, val perfil: Perfil, val ate: Long?) {
    fun json(): JSONObject = JSONObject().put("nome", nome).put("tokenSha256", hash).put("perfil", perfil.nome).put("ateMs", ate ?: JSONObject.NULL)
}

/** Um endereço, uma faixa (`10.0.0.0/24`) ou um começo (`192.168.0.*`) de `gerencia.ipsPermitidos`. */
class FaixaIp private constructor(private val base: ByteArray, private val bits: Int) {
    fun contem(a: InetAddress): Boolean {
        val b = a.address
        if (b.size != base.size) return false
        return (0 until bits).all { i -> (b[i / 8].toInt() shr (7 - i % 8)) and 1 == (base[i / 8].toInt() shr (7 - i % 8)) and 1 }
    }

    companion object {
        private val NUMERICO = Regex("[0-9a-fA-F:.]+")

        fun ler(v: String): FaixaIp? {
            val t = v.trim()
            if (t.endsWith(".*")) {
                val partes = t.removeSuffix(".*").split('.')
                if (partes.size !in 1..3) return null
                return ler((partes + List(4 - partes.size) { "0" }).joinToString(".") + "/" + partes.size * 8)
            }
            val ip = t.substringBefore('/')
            // Só números: um nome aqui faria uma consulta de DNS.
            if (!NUMERICO.matches(ip) || ('.' !in ip && ':' !in ip)) return null
            if (':' !in ip && ip.split('.').let { p -> p.size != 4 || p.any { (it.toIntOrNull() ?: 256) !in 0..255 } }) return null
            val base = runCatching { InetAddress.getByName(ip).address }.getOrNull() ?: return null
            val bits = if ('/' in t) t.substringAfter('/').toIntOrNull()?.takeIf { it in 0..base.size * 8 } ?: return null else base.size * 8
            return FaixaIp(base, bits)
        }
    }
}

/** Bloco `gerencia.localizar`: achar o aparelho pelo painel. */
class LocalizarConfig(
    val ativo: Boolean,
    /** Mostra a posição a quem opera o painel. */
    val posicao: Boolean,
    /** A lista trouxe o bloco: o app pode pedir a permissão de localização. */
    val pedirPermissao: Boolean,
    /** Continua atendendo o painel com a tela apagada. */
    val telaApagada: Boolean,
    val regrasApagada: RegrasTelaApagada,
) {
    companion object {
        fun parse(o: JSONObject?): LocalizarConfig {
            fun sim(k: String, padrao: Boolean) = if (o == null || o.isNull(k)) padrao else o.optBoolean(k, padrao)
            val ativo = sim("ativo", true)
            val posicao = ativo && sim("posicao", true)
            return LocalizarConfig(ativo, posicao, o != null && posicao, ativo && sim("telaApagada", false), RegrasTelaApagada.parse(o))
        }
    }
}

/** Bloco `gerencia`: o painel e a API na rede local. Só existe com pelo menos um usuário ou um token válido. */
class GerenciaConfig(
    val porta: Int,
    /** Tentadas na ordem quando [porta] está ocupada. */
    val portasAlternativas: List<Int>,
    val usuarios: List<UsuarioGerencia>,
    val tokens: List<TokenGerencia>,
    /** null = qualquer endereço da rede privada; vazia = nenhum (a lista só tinha endereços inválidos). */
    val ips: List<FaixaIp>?,
    val sessaoMinutos: Int,
    val tentativasMaximas: Int,
    val bloqueioMinutos: Int,
    /** > 0: não liga sozinha; alguém liga nas Configurações, e ela desliga depois deste tempo. */
    val ligarPorMinutos: Int,
    val avisarNaTela: Boolean,
    val anunciarNaRede: Boolean,
    val https: Boolean,
    val captura: Boolean,
    val aparencia: AparenciaPagina,
    /** Script próprio do painel; null = desligado. */
    val js: String?,
    val jsUrl: String?,
    /** Atende na rede local? Precisa de usuário ou token. */
    val local: Boolean,
    /** O máximo que se aceita pelo servidor do chat (`gerencia.servidor`); null = não atende por ele. */
    val servidor: Perfil?,
    val localizar: LocalizarConfig,
    /** O bloco como veio, para saber se mudou. */
    val texto: String,
) {
    fun aceita(a: InetAddress): Boolean = ips?.any { it.contem(a) } ?: ServidorHttp.daRede(a)

    companion object {
        const val PORTA_PADRAO = 8780

        fun parse(o: JSONObject?): GerenciaConfig? {
            if (o == null || (!o.isNull("ativo") && !o.optBoolean("ativo", true))) return null
            fun str(b: JSONObject, k: String) = if (b.isNull(k)) null else b.optString(k).trim().ifEmpty { null }
            fun sim(k: String, padrao: Boolean) = if (o.isNull(k)) padrao else o.optBoolean(k, padrao)
            val vazia = sha256Hex("")
            val usuarios = o.optJSONArray("usuarios").objetos().mapNotNull { u ->
                val senha = Senhas.normalizar(str(u, "senhaSha256"))?.takeIf { it != vazia && !Senhas.confere("", it) } ?: return@mapNotNull null
                UsuarioGerencia(str(u, "usuario")?.take(60) ?: return@mapNotNull null, senha, Perfil.de(str(u, "perfil")) ?: Perfil.LEITURA)
            }.distinctBy { it.usuario.lowercase() }.take(20)
            val tokens = lerTokens(o.optJSONArray("tokens"))
            val servidor = o.optJSONObject("servidor")?.takeIf { it.isNull("ativo") || it.optBoolean("ativo", true) }?.let { s ->
                // Escrito errado não pode virar acesso total.
                if (s.isNull("perfilMaximo")) Perfil.OPERADOR else Perfil.de(s.optString("perfilMaximo")) ?: Perfil.LEITURA
            }
            val local = sim("local", true) && (usuarios.isNotEmpty() || tokens.isNotEmpty())
            if (!local && servidor == null) return null
            val ips = o.optJSONArray("ipsPermitidos")?.takeIf { it.length() > 0 }?.let { a -> (0 until a.length()).mapNotNull { FaixaIp.ler(a.optString(it)) } }
            val ap = o.optJSONObject("aparencia")
            val script = ap?.optJSONObject("javascript")?.takeIf { it.optBoolean("ativo", false) }
            return GerenciaConfig(
                porta = o.optInt("porta", PORTA_PADRAO).takeIf { it in 1024..65535 } ?: PORTA_PADRAO,
                portasAlternativas = LeitorLista.parsePortas(o.optJSONArray("portasAlternativas")),
                usuarios = usuarios, tokens = tokens, ips = ips,
                sessaoMinutos = o.optInt("sessaoMinutos", 30).coerceIn(1, 1_440),
                tentativasMaximas = o.optInt("tentativasMaximas", 5).coerceIn(1, 50),
                bloqueioMinutos = o.optInt("bloqueioMinutos", 5).coerceIn(1, 1_440),
                ligarPorMinutos = o.optInt("ligarPorMinutos", 0).coerceIn(0, 1_440),
                avisarNaTela = sim("avisarNaTela", true), anunciarNaRede = sim("anunciarNaRede", false),
                https = sim("https", true), captura = sim("capturaDeTela", true),
                aparencia = AparenciaPagina.parse(ap),
                js = script?.let { str(it, "codigo") }?.take(200_000),
                jsUrl = script?.let { str(it, "url") }?.takeIf { it.startsWith("https://", true) },
                local = local, servidor = servidor, localizar = LocalizarConfig.parse(o.optJSONObject("localizar")),
                texto = o.toString(),
            )
        }

        /** Tokens com `tokenSha256` e `validade` ("2027-01-31", vale até o fim do dia). Validade ilegível = token recusado. */
        fun lerTokens(v: JSONArray?): List<TokenGerencia> = v.objetos().mapNotNull { t ->
            val hash = t.optString("tokenSha256").trim().lowercase().takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } && it != sha256Hex("") } ?: return@mapNotNull null
            val nome = t.optString("nome").trim().take(60).ifEmpty { return@mapNotNull null }
            val ate = when {
                !t.isNull("ateMs") -> t.optLong("ateMs")
                !t.isNull("validade") -> LeitorLista.parseData(t.optString("validade"), true) ?: return@mapNotNull null
                else -> null
            }
            TokenGerencia(nome, hash, Perfil.de(t.optString("perfil")) ?: Perfil.LEITURA, ate)
        }.take(50)
    }
}

/** Quem fez o pedido. [sessao] null = veio com token da API. */
class Acessante(val nome: String, val perfil: Perfil, val ip: String, val sessao: String?)

/** Sessões do painel e tentativas erradas, só na memória. */
class SessoesGerencia(private val agora: () -> Long = System::currentTimeMillis) {
    private class Sessao(val usuario: String, val perfil: Perfil, val ip: String, var visto: Long, val ate: Long)

    private val sessoes = HashMap<String, Sessao>()
    private class Erros(var n: Int, var ate: Long, val nomes: MutableSet<String>)
    private val erros = HashMap<String, Erros>() // por endereço
    private val externos = LinkedHashMap<String, Long>()
    private val sorteio = SecureRandom()

    @Synchronized
    fun bloqueado(ip: String): Boolean = (erros[ip]?.ate ?: 0L) > agora()

    /** Anota um erro de [ip] ao tentar entrar como [nome]; true = passou do limite e ficou bloqueado. */
    @Synchronized
    fun errou(ip: String, nome: String, cfg: GerenciaConfig): Boolean {
        if (erros.size > 1_000) erros.entries.removeAll { it.value.ate <= agora() }
        val e = erros.getOrPut(ip) { Erros(0, 0, HashSet()) }
        e.nomes += nome.trim().lowercase().take(60)
        if (++e.n < cfg.tentativasMaximas) return false
        e.n = 0
        e.nomes.clear()
        e.ate = agora() + cfg.bloqueioMinutos * 60_000L
        return true
    }

    @Synchronized
    fun entrou(u: UsuarioGerencia, ip: String, cfg: GerenciaConfig): String {
        // Só esquece os erros da própria conta: quem tem uma conta não zera a contagem para adivinhar a senha de outra.
        if (erros[ip]?.nomes?.all { it == u.usuario.lowercase() } == true) erros.remove(ip)
        val t = agora()
        sessoes.entries.removeAll { t - it.value.visto > cfg.sessaoMinutos * 60_000L || it.value.ate < t }
        if (sessoes.size >= 20) sessoes.entries.minByOrNull { it.value.visto }?.let { sessoes.remove(it.key) }
        val id = ByteArray(32).also { sorteio.nextBytes(it) }.joinToString("") { "%02x".format(it) }
        sessoes[id] = Sessao(u.usuario, u.perfil, ip, t, t + MAXIMO_MS)
        return id
    }

    /** A sessão vale só no endereço em que começou, enquanto for usada, e no máximo por 12 horas. */
    @Synchronized
    fun de(id: String?, ip: String, cfg: GerenciaConfig): Acessante? {
        val s = sessoes[id ?: return null] ?: return null
        val t = agora()
        // O usuário pode ter sido tirado da lista ou mudado de perfil com a sessão aberta.
        val u = cfg.usuarios.firstOrNull { it.usuario == s.usuario && it.perfil == s.perfil }
        if (s.ip != ip) return null
        if (u == null || t - s.visto > cfg.sessaoMinutos * 60_000L || s.ate < t) { sessoes.remove(id); return null }
        s.visto = t
        return Acessante(s.usuario, s.perfil, ip, id)
    }

    @Synchronized
    fun sair(id: String?) { sessoes.remove(id) }

    /** Alguém usou o aparelho pelo servidor (a sessão fica lá). */
    @Synchronized
    fun usouPeloServidor(quem: String) { externos[quem] = agora() }

    @Synchronized
    fun encerrarTodas() = sessoes.clear()

    /** Quem usou o painel no último minuto. */
    @Synchronized
    fun ativos(): List<String> {
        externos.values.removeAll { agora() - it >= 60_000L }
        return sessoes.values.filter { agora() - it.visto < 60_000L }.map { "${it.usuario} (${it.ip})" }.distinct() + externos.keys
    }

    private companion object { const val MAXIMO_MS = 12 * 3_600_000L }
}

/** Registro de quem fez o quê pela gerência, em arquivo próprio (as ~1000 últimas linhas). */
class AuditoriaGerencia(private val arquivo: java.io.File?) {
    @Synchronized
    fun anotar(quem: String, ip: String, oque: String, agora: Long = System.currentTimeMillis()) {
        val hora = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date(agora))
        fun limpo(s: String) = s.map { if (it < ' ') ' ' else it }.joinToString("")
        runCatching {
            val f = arquivo ?: return
            f.appendText("$hora | ${limpo(quem).take(60)} | $ip | ${limpo(oque).take(300)}\n")
            if (f.length() > 200_000) f.writeText(f.readLines().takeLast(1_000).joinToString("\n") + "\n")
        }
    }

    /** Da mais nova à mais antiga. */
    @Synchronized
    fun ler(n: Int): List<String> = runCatching { arquivo?.readLines()?.takeLast(n)?.reversed() }.getOrNull().orEmpty()
}
