package br.com.hubweb

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.BufferedInputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject

/**
 * Bloco `conversa`. Dois modos, que podem valer juntos: **rede local** (`redeLocal`: quem está na mesma rede abre o endereço
 * do coletor no navegador) e **servidor** (`servidor.url` e `token`: o coletor se conecta ao contêiner de `servidor-conversa/`).
 */
data class ConversaConfig(
    val porta: Int,
    /** null = sem o modo local. */
    val senhaSha256: String?,
    /** Endereço do WebSocket do servidor; null = sem o modo servidor. */
    val url: String?,
    val token: String?,
    val titulo: String,
    val respostasRapidas: List<String>,
    val som: Boolean,
    val vibrar: Boolean,
    /** Motivos do "Chamar": um toque manda a mensagem como chamado. Lista vazia esconde. */
    val chamados: List<String>,
    /** Nomes das variáveis do coletor mostradas a quem está conectado pela rede local. */
    val variaveis: List<String> = emptyList(),
    /** Origens de páginas web (CORS) que podem chamar a API local; `*` = qualquer uma; vazia = nenhuma. */
    val origensPermitidas: List<String> = emptyList(),
    /** Ícone flutuante do chat: "sem" (só o envelope do topo), "opcional" (o usuário liga) ou "obrigatorio". */
    val flutuante: String = "sem",
    /** Com o ícone opcional: ligado enquanto o usuário não escolher. */
    val flutuanteInicial: Boolean = false,
    val flutuanteTravado: Boolean = false,
    val flutuantePosicao: PosicaoFab? = null,
) {
    /** O valor de `Access-Control-Allow-Origin` para quem veio de [origem]; null = sem CORS. */
    fun origemLiberada(origem: String?): String? = origem?.takeIf { o -> origensPermitidas.any { it == "*" || it.equals(o, ignoreCase = true) } }

    /** true = a rede local não pede senha (`redeLocal.senhaSha256` em branco). */
    val semSenha: Boolean get() = senhaSha256 == SENHA_EM_BRANCO

    companion object {
        private val SENHA_EM_BRANCO = sha256Hex("")
        const val PORTA_PADRAO = 8765

        /** null = desligada: sem o bloco, com `ativo: false` ou sem nenhum dos dois modos completo. */
        fun parse(o: JSONObject?): ConversaConfig? {
            if (o == null || (!o.isNull("ativo") && !o.optBoolean("ativo", true))) return null
            fun str(k: String) = if (o.isNull(k)) null else o.optString(k).trim().takeIf { it.isNotEmpty() }
            val local = o.optJSONObject("redeLocal")
            val remoto = o.optJSONObject("servidor")
            fun de(b: JSONObject?, k: String) = b?.takeIf { !it.isNull(k) }?.optString(k)?.trim()?.takeIf { it.isNotEmpty() }
            // Escrita em branco ("") = sem senha; ausente, null ou inválida = sem o modo local.
            val emBranco = (local?.opt("senhaSha256") as? String)?.isBlank() == true
            val senha = if (emBranco) SENHA_EM_BRANCO
                else de(local, "senhaSha256")?.lowercase()?.takeIf { s -> s.length == 64 && s.all { it in '0'..'9' || it in 'a'..'f' } }
            // O token e as mensagens só saem criptografados.
            val url = de(remoto, "url")?.takeIf { it.startsWith("https://", true) || it.startsWith("wss://", true) }
            val token = de(remoto, "token")
            val servidor = url != null && token != null
            if (senha == null && !servidor) return null
            fun textos(k: String) = o.optJSONArray(k)?.let { a ->
                (0 until a.length()).map { a.optString(it).trim().take(80) }.filter { it.isNotEmpty() }.take(8)
            }
            val fab = o.optJSONObject("flutuante")
            return ConversaConfig(
                porta = (local?.optInt("porta", PORTA_PADRAO) ?: PORTA_PADRAO).takeIf { it in 1024..65535 } ?: PORTA_PADRAO,
                senhaSha256 = senha,
                url = url.takeIf { servidor },
                token = token.takeIf { servidor },
                titulo = str("titulo")?.take(60) ?: "Conversa",
                respostasRapidas = textos("respostasRapidas") ?: listOf("Ok", "Já vou", "Não entendi"),
                som = if (o.isNull("som")) true else o.optBoolean("som", true),
                vibrar = if (o.isNull("vibrar")) true else o.optBoolean("vibrar", true),
                chamados = textos("chamados") ?: listOf("Preciso de ajuda", "Problema no sistema", "Pode vir aqui?"),
                variaveis = local?.optJSONArray("variaveis")?.let { a ->
                    (0 until a.length()).map { a.optString(it).trim().lowercase() }.filter { it.isNotEmpty() }.distinct().take(10)
                }.orEmpty(),
                origensPermitidas = local?.optJSONArray("origensPermitidas")?.let { a ->
                    (0 until a.length()).map { a.optString(it).trim().trimEnd('/') }.filter { it.isNotEmpty() }.distinct().take(10)
                }.orEmpty(),
                flutuante = de(fab, "modo")?.lowercase()?.takeIf { it == "opcional" || it == "obrigatorio" } ?: "sem",
                flutuanteInicial = fab?.optBoolean("inicial", false) ?: false,
                flutuanteTravado = fab?.optBoolean("travado", false) ?: false,
                flutuantePosicao = fab?.let { ConfigRepo.parsePosicao(it.opt("posicao")) },
            )
        }
    }
}

class Mensagem(
    val n: Long, val de: String, val texto: String, val hora: Long, val doColetor: Boolean, val chamado: Boolean = false,
    /** Veio do painel do servidor: não é mostrada a quem está na rede local. */
    val remoto: Boolean = false,
)

/** Sessões e mensagens, só na memória (nada vai para o disco). Sem rede nem tela, para poder ser testada. */
class ConversaCore(private val agora: () -> Long = System::currentTimeMillis) {
    private class Visitante(val nome: String, val desde: Long, var visto: Long, val pendentes: Set<Long>)

    private val mensagens = ArrayList<Mensagem>()
    private val visitantes = HashMap<String, Visitante>()
    private val falhas = HashMap<String, Pair<Int, Long>>() // endereço -> (tentativas, bloqueado até)
    private var ultima = 0L
    /** O que o coletor escreveu sem ninguém conectado: vai para o primeiro que entrar. */
    private val pendentes = LinkedHashSet<Long>()
    private val sorteio = SecureRandom()

    sealed class Entrada {
        class Ok(val sessao: String) : Entrada()
        class Recusada(val status: Int, val motivo: String) : Entrada()
    }

    @Synchronized
    fun entrar(cfg: ConversaConfig, origem: String, nome: String, senha: String): Entrada {
        val esperada = cfg.senhaSha256 ?: return Entrada.Recusada(401, "Chat local desligado.")
        val t = agora()
        val (tentativas, ate) = falhas[origem] ?: (0 to 0L)
        if (ate > t) return Entrada.Recusada(429, "Muitas tentativas. Espere alguns minutos.")
        if (!MessageDigest.isEqual(sha256Hex(senha).toByteArray(), esperada.toByteArray())) {
            val n = tentativas + 1
            falhas[origem] = if (n >= MAXIMO_TENTATIVAS) 0 to t + BLOQUEIO_MS else n to 0L
            return Entrada.Recusada(401, "Senha incorreta.")
        }
        val limpo = nome.trim().take(40)
        if (limpo.isEmpty()) return Entrada.Recusada(400, "Informe seu nome.")
        falhas.remove(origem)
        visitantes.entries.removeAll { t - it.value.visto > SESSAO_MS }
        if (visitantes.size >= MAXIMO_VISITANTES) visitantes.entries.minByOrNull { it.value.visto }?.let { visitantes.remove(it.key) }
        val sessao = ByteArray(24).also { sorteio.nextBytes(it) }.joinToString("") { "%02x".format(it) }
        visitantes[sessao] = Visitante(limpo, ultima, t, pendentes.toSet())
        pendentes.clear()
        return Entrada.Ok(sessao)
    }

    private fun visitante(sessao: String?): Visitante? {
        val v = visitantes[sessao ?: return null] ?: return null
        val t = agora()
        if (t - v.visto > SESSAO_MS) { visitantes.remove(sessao); return null }
        v.visto = t
        return v
    }

    /** Mensagem de quem está no navegador; null = sessão inválida ou texto vazio. */
    @Synchronized
    fun doVisitante(sessao: String?, texto: String): Mensagem? = visitante(sessao)?.let { guardar(it.nome, texto, false) }

    @Synchronized
    fun doColetor(de: String, texto: String, chamado: Boolean = false): Mensagem? {
        val sozinho = presentes().isEmpty()
        return guardar(de, texto, true, chamado)?.also { if (sozinho) pendentes.add(it.n) }
    }

    @Synchronized
    fun doServidor(de: String, texto: String): Mensagem? = guardar(de, texto, false, remoto = true)

    /** O que o visitante ainda não viu: o que veio depois que entrou e os pendentes. null = sessão inválida. */
    @Synchronized
    fun novas(sessao: String?, depois: Long): List<Mensagem>? {
        val v = visitante(sessao) ?: return null
        return mensagens.filter { !it.remoto && it.n > depois && (it.n > v.desde || it.n in v.pendentes) }
    }

    @Synchronized
    fun todas(): List<Mensagem> = mensagens.toList()

    /** Quem falou ou consultou há pouco. */
    @Synchronized
    fun presentes(): List<String> = visitantes.values.filter { agora() - it.visto < PRESENTE_MS }.map { it.nome }.sorted()

    @Synchronized
    fun limpar() {
        mensagens.clear()
        visitantes.clear()
        pendentes.clear()
    }

    private fun guardar(de: String, texto: String, doColetor: Boolean, chamado: Boolean = false, remoto: Boolean = false): Mensagem? {
        val limpo = texto.trim().take(MAXIMO_TEXTO)
        if (limpo.isEmpty()) return null
        val m = Mensagem(++ultima, de, limpo, agora(), doColetor, chamado, remoto)
        mensagens.add(m)
        while (mensagens.size > MAXIMO_MENSAGENS) mensagens.removeAt(0)
        return m
    }

    companion object {
        const val MAXIMO_TEXTO = 500
        private const val MAXIMO_MENSAGENS = 200
        private const val MAXIMO_VISITANTES = 10
        private const val MAXIMO_TENTATIVAS = 5
        private const val BLOQUEIO_MS = 5 * 60_000L
        private const val SESSAO_MS = 8 * 3_600_000L
        private const val PRESENTE_MS = 10_000L
    }
}

/**
 * Servidor HTTP mínimo para a rede local: a página (`/`), a entrada e as mensagens. Só atende endereços privados.
 * Sem HTTPS: quem consegue escutar a rede lê o que passa.
 */
class ServidorConversa(
    private val config: ConversaConfig,
    private val core: ConversaCore,
    private val pagina: () -> ByteArray,
    /** Valor de uma variável que pode sair do aparelho; null = não mostrar. */
    private val variavel: (String) -> String? = { null },
    private val aoReceber: (Mensagem) -> Unit,
) {
    private var socket: ServerSocket? = null
    private var atendentes: ThreadPoolExecutor? = null

    /** Devolve a porta em uso, ou lança se não deu para abrir. */
    fun iniciar(porta: Int = config.porta): Int {
        val s = ServerSocket()
        s.reuseAddress = true
        s.bind(InetSocketAddress(porta))
        socket = s
        val pool = ThreadPoolExecutor(4, 4, 10, TimeUnit.SECONDS, ArrayBlockingQueue(32))
        pool.allowCoreThreadTimeOut(true)
        atendentes = pool
        Thread({
            while (!s.isClosed) {
                val cliente = try { s.accept() } catch (_: Exception) { continue }
                if (!daRede(cliente.inetAddress)) { runCatching { cliente.close() }; continue }
                try {
                    pool.execute { runCatching { atender(cliente) }; runCatching { cliente.close() } }
                } catch (_: Exception) { runCatching { cliente.close() } } // fila cheia ou desligando
            }
        }, "hubweb-conversa").apply { isDaemon = true }.start()
        return s.localPort
    }

    fun parar() {
        runCatching { socket?.close() }
        atendentes?.shutdownNow()
        socket = null
        atendentes = null
    }

    private fun atender(cliente: Socket) {
        cliente.soTimeout = 5_000
        val entrada = BufferedInputStream(cliente.getInputStream())
        val partes = linha(entrada)?.split(' ') ?: return
        if (partes.size < 3) return
        val cabecalhos = HashMap<String, String>()
        var lidos = 0
        while (true) {
            val l = linha(entrada) ?: return
            if (l.isEmpty()) break
            if (++lidos > 60) return
            val i = l.indexOf(':')
            if (i > 0) cabecalhos[l.substring(0, i).trim().lowercase()] = l.substring(i + 1).trim()
        }
        val tamanho = cabecalhos["content-length"]?.toIntOrNull() ?: 0
        // Checagem prévia do navegador (CORS): não tem corpo nem chega às rotas.
        val (status, tipo, corpo) = if (partes[0] == "OPTIONS") Triple(204, "text/plain", ByteArray(0)) else if (tamanho !in 0..MAXIMO_CORPO) json(413, erro("Grande demais.")) else {
            val dados = ByteArray(tamanho)
            var n = 0
            while (n < tamanho) {
                val r = entrada.read(dados, n, tamanho - n)
                if (r < 0) return
                n += r
            }
            responder(partes[0], partes[1], cabecalhos, String(dados, Charsets.UTF_8), cliente.inetAddress.hostAddress ?: "?")
        }
        val cabeca = "HTTP/1.1 $status ${RAZOES[status] ?: "Erro"}\r\nContent-Type: $tipo\r\nContent-Length: ${corpo.size}\r\n" +
            "Cache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nX-Frame-Options: DENY\r\n" +
            "Content-Security-Policy: default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; connect-src 'self'; worker-src blob:\r\n" +
            cors(cabecalhos["origin"]) + "Connection: close\r\n\r\n"
        cliente.getOutputStream().apply {
            write(cabeca.toByteArray(Charsets.US_ASCII))
            write(corpo)
            flush()
        }
    }

    private fun cors(origem: String?): String {
        val liberada = config.origemLiberada(origem) ?: return "Vary: Origin\r\n"
        return "Access-Control-Allow-Origin: $liberada\r\n" +
            "Access-Control-Allow-Headers: Content-Type, X-Sessao\r\n" +
            "Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n" +
            // O Chrome pede quando uma página pública chama um endereço da rede privada.
            "Access-Control-Allow-Private-Network: true\r\n" +
            "Access-Control-Max-Age: 600\r\nVary: Origin\r\n"
    }

    private fun responder(metodo: String, caminho: String, cabecalhos: Map<String, String>, corpo: String, origem: String): Triple<Int, String, ByteArray> {
        val rota = caminho.substringBefore('?')
        val sessao = cabecalhos["x-sessao"]
        val pedido = { runCatching { JSONObject(corpo) }.getOrDefault(JSONObject()) }
        return when {
            metodo == "GET" && rota == "/" -> Triple(200, "text/html; charset=utf-8", pagina())
            metodo == "GET" && rota == "/api/info" -> json(200, JSONObject().put("titulo", config.titulo).put("senha", !config.semSenha))
            metodo == "POST" && rota == "/api/entrar" -> {
                val o = pedido()
                when (val r = core.entrar(config, origem, o.optString("nome"), o.optString("senha"))) {
                    is ConversaCore.Entrada.Ok -> {
                        AppLog.historico("conversa → ${o.optString("nome").trim().take(40)} entrou ($origem)")
                        json(200, JSONObject().put("sessao", r.sessao))
                    }
                    is ConversaCore.Entrada.Recusada -> {
                        AppLog.historico("conversa → entrada recusada ($origem)")
                        json(r.status, erro(r.motivo))
                    }
                }
            }
            metodo == "POST" && rota == "/api/enviar" -> {
                val m = core.doVisitante(sessao, pedido().optString("texto"))
                if (m == null) json(401, erro("Entre de novo.")) else { aoReceber(m); json(200, JSONObject().put("ok", true)) }
            }
            metodo == "GET" && rota == "/api/mensagens" -> {
                val depois = caminho.substringAfter("desde=", "0").substringBefore('&').toLongOrNull() ?: 0
                val novas = core.novas(sessao, depois)
                if (novas == null) json(401, erro("Entre de novo.")) else json(
                    200,
                    JSONObject().put(
                        "mensagens",
                        JSONArray(novas.map { JSONObject().put("n", it.n).put("de", it.de).put("texto", it.texto).put("hora", it.hora).put("coletor", it.doColetor).put("chamado", it.chamado) }),
                    ).put(
                        "variaveis",
                        JSONArray(config.variaveis.mapNotNull { nome ->
                            variavel(nome)?.takeIf { it.isNotEmpty() }?.let { JSONObject().put("nome", nome).put("valor", it) }
                        }),
                    ),
                )
            }
            else -> json(404, erro("Não encontrado."))
        }
    }

    private fun erro(motivo: String) = JSONObject().put("erro", motivo)

    private fun json(status: Int, o: JSONObject) = Triple(status, "application/json; charset=utf-8", o.toString().toByteArray(Charsets.UTF_8))

    private fun linha(e: InputStream): String? {
        val b = StringBuilder()
        while (true) {
            val c = e.read()
            if (c < 0) return null
            if (c == '\n'.code) return b.toString().trimEnd('\r')
            if (b.length >= 2_000) return null
            b.append(c.toChar())
        }
    }

    private fun daRede(a: InetAddress) = a.isSiteLocalAddress || a.isLinkLocalAddress || a.isLoopbackAddress

    private companion object {
        const val MAXIMO_CORPO = 4_096
        val RAZOES = mapOf(200 to "OK", 204 to "No Content", 400 to "Bad Request", 401 to "Unauthorized", 404 to "Not Found", 413 to "Payload Too Large", 429 to "Too Many Requests")
    }
}

/**
 * O que a tela usa: liga e desliga o servidor local e a conexão com o servidor conforme a lista e o app estar na tela, e
 * guarda o que mostrar. Os métodos são chamados na thread principal.
 */
class Conversa(
    private val pagina: () -> ByteArray,
    private val naTela: (() -> Unit) -> Unit,
    private val depois: (Long, () -> Unit) -> Unit,
    private val chamarAtencao: (ConversaConfig) -> Unit,
    private val variavel: (String) -> String? = { null },
) {
    private val core = ConversaCore()
    private var fila = FilaConversa()
    private var servidor: ServidorConversa? = null
    private var cliente: ClienteConversa? = null
    private var aparelho = "" to ""

    var config by mutableStateOf<ConversaConfig?>(null); private set
    val mensagens = mutableStateListOf<Mensagem>()
    var naoLidas by mutableIntStateOf(0); private set
    /** Mensagem que chegou com o chat fechado e ainda não foi vista. */
    var aviso by mutableStateOf<Mensagem?>(null); private set
    var aberta by mutableStateOf(false); private set
    var erro by mutableStateOf<String?>(null); private set
    /** Estado do modo servidor em palavras; null = a lista não usa servidor. */
    var estadoServidor by mutableStateOf<String?>(null); private set

    init { atual = this }

    /**
     * [cfg] null = a lista desligou (apaga a conversa); [ligado] false = o app saiu da tela (só para de atender).
     * [idAparelho] e [nomeAparelho] identificam o coletor no servidor. Pode ser chamada à vontade.
     */
    fun aplicar(cfg: ConversaConfig?, ligado: Boolean, idAparelho: String, nomeAparelho: String) {
        val quem = idAparelho to nomeAparelho
        val rodando = servidor != null || cliente != null
        if (cfg == config && quem == aparelho && rodando == (ligado && cfg != null)) return
        parar()
        if (cfg == null || cfg.senhaSha256 != config?.senhaSha256 || cfg.url != config?.url) esquecer()
        config = cfg
        aparelho = quem
        erro = null
        if (cfg == null || !ligado) { atualizarEstado(); return }
        if (cfg.senhaSha256 != null) {
            val s = ServidorConversa(cfg, core, pagina, variavel) { m -> naTela { chegou(m) } }
            try {
                s.iniciar()
                servidor = s
            } catch (e: Exception) {
                erro = "A porta ${cfg.porta} não pôde ser aberta: ${e.message}"
            }
        }
        if (cfg.url != null && cfg.token != null) {
            cliente = ClienteConversa(
                cfg.url, cfg.token, idAparelho, nomeAparelho, fila, naTela, depois,
                aoReceber = { de, texto -> core.doServidor(de, texto)?.let { chegou(it) } },
                aoMudar = ::atualizarEstado,
            ).also { it.iniciar() }
        }
        atualizarEstado()
    }

    fun parar() {
        servidor?.parar()
        servidor = null
        cliente?.parar()
        cliente = null
        atualizarEstado()
    }

    private fun atualizarEstado() {
        val c = cliente
        val espera = fila.pendentes.size
        estadoServidor = if (config?.url == null) null else when {
            c?.conectado == true -> "Servidor: conectado"
            c?.erro != null -> "Servidor: ${c.erro}"
            else -> "Servidor: sem conexão"
        } + if (espera > 0) " ($espera aguardando envio)" else ""
    }

    /** Endereço do modo local; null se ele não vale ou não há rede. */
    fun endereco(): String? = config?.takeIf { it.senhaSha256 != null }?.let { c -> DeviceInfo.ipv4()?.let { "http://$it:${c.porta}" } }

    fun presentes(): List<String> = (core.presentes() + cliente?.presentes.orEmpty()).distinct()

    fun abrir() {
        aberta = true
        naoLidas = 0
        aviso = null
    }

    fun fechar() { aberta = false }

    fun dispensarAviso() { aviso = null }

    fun responder(de: String, texto: String, chamado: Boolean = false) {
        val m = core.doColetor(de, texto, chamado) ?: return
        if (config?.url != null) {
            fila.nova(java.util.UUID.randomUUID().toString(), m.texto, m.de, chamado)
            cliente?.enviarPendentes()
            atualizarEstado()
        }
        atualizar()
        naoLidas = 0
        aviso = null
    }

    /** Apaga só o que está no coletor; o histórico do servidor é apagado pelo painel. */
    fun apagar() {
        core.limpar()
        limparTela()
    }

    private fun esquecer() {
        core.limpar()
        fila = FilaConversa()
        limparTela()
        aberta = false
    }

    private fun limparTela() {
        mensagens.clear()
        naoLidas = 0
        aviso = null
    }

    private fun chegou(m: Mensagem) {
        atualizar()
        if (!aberta) {
            naoLidas++
            aviso = m
        }
        config?.let(chamarAtencao)
    }

    private fun atualizar() {
        mensagens.clear()
        mensagens.addAll(core.todas())
    }

    companion object {
        /** A conversa da tela principal, para o [BotaoConversa] das barras. */
        var atual: Conversa? = null; private set
    }
}
