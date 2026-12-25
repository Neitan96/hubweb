package br.com.hubweb

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Um canal na tela: as mensagens dele, as não lidas e se já foi aberto com a senha. */
class Canal(config: CanalConfig) {
    var config by mutableStateOf(config); internal set
    internal val core = ConversaCore()
    val mensagens = mutableStateListOf<Mensagem>()
    var naoLidas by mutableIntStateOf(0); internal set
    /** A senha do canal já foi digitada (vale até o chat fechar). */
    var liberado by mutableStateOf(false); internal set
    private var errosSenha = 0
    private var trancadoAte = 0L

    /** Último valor de cada variável da limpeza. */
    internal val valores = HashMap<String, String>()

    /** null = liberado; senão o motivo. */
    fun entrar(senha: String): String? {
        val agora = Relogio.agora()
        if (agora < trancadoAte) return "Muitas tentativas. Aguarde ${(trancadoAte - agora) / 60_000 + 1} min."
        if (config.ehGeral(senha) || Senhas.confere(senha, config.senhaAppSha256)) { errosSenha = 0; liberado = true; return null }
        if (++errosSenha >= 5) { errosSenha = 0; trancadoAte = agora + 5 * 60_000L }
        return "Senha incorreta."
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
    private val imagem: (String?) -> RespostaHttp = { RespostaHttp.erro(404, "Imagem indisponível.") },
    private val css: (AparenciaPagina) -> String = { "" },
) {
    private var fila = FilaConversa()
    private var servidor: ServidorConversa? = null
    private var cliente: ClienteConversa? = null
    private var aparelho = "" to ""
    private var perfilExterno: Perfil? = null
    private var limpezaEm = 0L
    private var colaborador: String? = null

    var config by mutableStateOf<ConversaConfig?>(null); private set
    val canais = mutableStateListOf<Canal>()
    /** O canal aberto; null = a lista de canais. */
    var canal by mutableStateOf<Canal?>(null); private set
    val naoLidas: Int get() = canais.sumOf { it.naoLidas }
    /** Mensagem que chegou com o canal dela fechado e ainda não foi vista. */
    var aviso by mutableStateOf<Pair<Canal, Mensagem>?>(null); private set
    var aberta by mutableStateOf(false); private set
    var erro by mutableStateOf<String?>(null); private set
    /** A porta aberta de verdade na rede local: a da lista ou uma das alternativas. */
    var portaReal by mutableStateOf<Int?>(null); private set
    /** Estado do modo servidor em palavras; null = a lista não usa servidor. */
    var estadoServidor by mutableStateOf<String?>(null); private set
    var servidorConectado by mutableStateOf(false); private set

    init { atual = this }

    /**
     * [cfg] null = a lista desligou (apaga a conversa); [ligado] false = o app saiu da tela (só para de atender).
     * [externa] atende o painel dos aparelhos pela mesma conexão. [idAparelho] e [nomeAparelho] identificam o coletor no servidor. Pode ser chamada à vontade.
     */
    fun aplicar(cfg: ConversaConfig?, ligado: Boolean, idAparelho: String, nomeAparelho: String, externa: GerenciaExterna? = null) {
        val quem = idAparelho to nomeAparelho
        val rodando = servidor != null || cliente != null
        if (cfg == config && quem == aparelho && perfilExterno == externa?.perfil && rodando == (ligado && cfg != null)) {
            if (rodando && servidor == null && erro != null) ligarLocal(cfg!!) // a porta estava ocupada; a conexão com o servidor continua
            return
        }
        parar()
        if (cfg == null || cfg.url != config?.url) fila = FilaConversa()
        // O canal que continua igual (mesma senha, mesmo modo) mantém a conversa.
        val antigos = canais.associateBy { it.config.id }
        val mesmoServidor = cfg?.url == config?.url
        val novos = cfg?.canais.orEmpty().map { c ->
            antigos[c.id]?.takeIf { a -> a.config.mesmoAcesso(c) && (c.servidor == "nao" || mesmoServidor) }
                ?.also { it.config = c } ?: Canal(c)
        }
        canais.clear()
        canais.addAll(novos)
        if (aviso?.first !in novos) aviso = null
        if (canal !in novos) { canal = null; if (canal == null && antigos.isNotEmpty()) aberta = false }
        config = cfg
        aparelho = quem
        perfilExterno = externa?.perfil
        erro = null
        if (cfg == null || !ligado) { atualizarEstado(); return }
        ligarLocal(cfg)
        if (cfg.url != null && cfg.token != null) {
            cliente = ClienteConversa(
                cfg.url, cfg.token, idAparelho, nomeAparelho, fila, naTela, depois,
                externa = externa,
                canais = cfg.canais.filter { it.servidor == "compartilhado" }.map { it.id to it.nome },
                aoReceber = { id, de, texto ->
                    canais.firstOrNull { if (id.isEmpty()) it.config.servidor == "direto" else it.config.id == id && it.config.servidor == "compartilhado" }
                        ?.let { c -> c.core.doServidor(de, texto)?.let { chegou(c, it) } }
                },
                aoMudar = ::atualizarEstado,
            ).also { it.iniciar() }
        }
        atualizarEstado()
    }

    private fun ligarLocal(cfg: ConversaConfig) {
        val locais = canais.filter { it.config.local }
        if (locais.isEmpty()) return
        val porId = locais.associateBy { it.config.id }
        val s = ServidorConversa(cfg, locais.map { it.config to it.core }, pagina, variavel, imagem, css) { c, m -> naTela { porId[c.id]?.let { chegou(it, m) } } }
        try {
            portaReal = s.iniciarNaLivre()
            if (portaReal != cfg.porta) AppLog.historico("conversa → ligada na porta $portaReal; a ${cfg.porta} estava ocupada")
            servidor = s
            erro = null
        } catch (e: Exception) {
            erro = "A porta ${cfg.porta} não pôde ser aberta: ${e.message}"
        }
    }

    fun parar() {
        servidor?.parar()
        servidor = null
        portaReal = null
        cliente?.parar()
        cliente = null
        atualizarEstado()
    }

    private fun atualizarEstado() {
        val c = cliente
        val espera = fila.pendentes.size
        servidorConectado = c?.conectado == true
        estadoServidor = if (config?.url == null) null else when {
            c?.conectado == true && c.semCanais -> "Servidor: conectado, mas não tem canais (atualize o servidor-conversa)"
            c?.conectado == true -> "Servidor: conectado"
            c?.erro != null -> "Servidor: ${c.erro}"
            else -> "Servidor: sem conexão"
        } + if (espera > 0) " ($espera aguardando envio)" else ""
    }

    /** O canal está com a conexão de que precisa? */
    fun conectado(c: Canal): Boolean = (c.config.local && servidor != null) || (c.config.servidor != "nao" && servidorConectado)

    /** Endereço do modo local; null se ele não vale ou não há rede. */
    fun endereco(c: Canal? = null): String? = config?.takeIf { it.local && (c == null || c.config.local) }?.let { cfg ->
        DeviceInfo.ipv4()?.let { "http://$it:${portaReal ?: cfg.porta}" + if (c != null && canais.count { x -> x.config.local } > 1) "/?canal=${c.config.id}" else "" }
    }

    fun presentes(c: Canal): List<String> = if (!c.config.mostrarPresentes) emptyList() else
        (c.core.presentes() + when (c.config.servidor) {
            "direto" -> cliente?.presentes.orEmpty()
            "compartilhado" -> cliente?.presentesNoCanal?.get(c.config.id).orEmpty()
            else -> emptyList()
        }).distinct()

    fun abrir(c: Canal? = canais.singleOrNull()) {
        aberta = true
        canal = c
        if (c != null && c.config.senhaAppSha256 == null) lido(c)
    }

    /** Abre [c] no coletor com a senha dele; a senha geral abre todos os canais, até o chat fechar. null = aberto. */
    fun entrar(c: Canal, senha: String): String? =
        c.entrar(senha).also { erro -> if (erro == null && c.config.ehGeral(senha)) canais.forEach { it.liberado = true } }

    fun voltarAosCanais() { canal = null }

    /** O canal está à vista: zera as não lidas dele. */
    fun lido(c: Canal) {
        c.naoLidas = 0
        if (aviso?.first === c) aviso = null
    }

    fun fechar() {
        aberta = false
        canal = null
        canais.forEach { it.liberado = false }
    }

    fun dispensarAviso() { aviso = null }

    fun responder(c: Canal, de: String, texto: String, chamado: Boolean = false) {
        val m = c.core.doColetor(de, texto, chamado) ?: return
        if (config?.url != null && c.config.servidor != "nao") {
            fila.nova(java.util.UUID.randomUUID().toString(), m.texto, m.de, chamado, c.config.id.takeIf { c.config.servidor == "compartilhado" })
            cliente?.enviarPendentes()
            atualizarEstado()
        }
        atualizar(c)
        lido(c)
    }

    /** Apaga só o que está no coletor; o navegador e o servidor continuam com a conversa deles. */
    fun apagar(c: Canal) {
        c.core.apagarNoColetor()
        c.mensagens.clear()
        lido(c)
    }

    /** Regras de `limpeza` (a cada tick). [valor] é o valor atual de uma variável; [colab], quem está identificado. */
    fun limpar(valor: (String) -> String, colab: String?, agora: Long = System.currentTimeMillis()) {
        val antes = limpezaEm.takeIf { it in 1..agora } ?: agora
        limpezaEm = agora
        val trocou = colaborador != null && colaborador != colab
        colaborador = colab
        canais.forEach { c ->
            val l = c.config.limpeza
            // Só conta como mudança depois de o valor ter sido visto uma vez.
            val mudou = l.variaveis.count { v -> val novo = valor(v); val velho = c.valores.put(v, novo); velho != null && velho != novo } > 0
            if (mudou || (trocou && l.aoTrocarColaborador) || l.passouHorario(antes, agora)) {
                if (c.mensagens.isNotEmpty()) AppLog.historico("conversa (${c.config.nome}) → apagada pela regra de limpeza")
                apagar(c)
            } else if (l.aposMinutos > 0) atualizar(c)
        }
    }

    private fun chegou(c: Canal, m: Mensagem) {
        atualizar(c)
        val visto = aberta && canal === c && (c.config.senhaAppSha256 == null || c.liberado)
        if (!visto) {
            c.naoLidas++
            aviso = c to m
        }
        config?.let(chamarAtencao)
    }

    private fun atualizar(c: Canal) {
        val novas = c.core.todas(c.config.limpeza)
        if (novas.size == c.mensagens.size && novas.lastOrNull()?.n == c.mensagens.lastOrNull()?.n) return
        c.mensagens.clear()
        c.mensagens.addAll(novas)
        if (c.naoLidas > novas.size) c.naoLidas = novas.size
        if (aviso?.first === c && novas.none { it.n == aviso?.second?.n }) aviso = null
    }

    companion object {
        /** A conversa da tela principal, para o [BotaoConversa] das barras. */
        var atual: Conversa? = null; private set
    }
}
