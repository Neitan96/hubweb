package br.com.hubweb

import java.security.SecureRandom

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
    private var apagadoAte = 0L
    /** O que o coletor escreveu sem ninguém conectado: vai para o primeiro que entrar. */
    private val pendentes = LinkedHashSet<Long>()
    private val sorteio = SecureRandom()

    sealed class Entrada {
        class Ok(val sessao: String) : Entrada()
        class Recusada(val status: Int, val motivo: String) : Entrada()
    }

    /** [esperada] é o hash da senha do canal (null = o canal não atende na rede local); [tambem] aceita outra senha, a geral. */
    @Synchronized
    fun entrar(esperada: String?, origem: String, nome: String, senha: String, tambem: (String) -> Boolean = { false }): Entrada {
        if (esperada == null) return Entrada.Recusada(401, "Chat local desligado.")
        val t = agora()
        val (tentativas, ate) = falhas[origem] ?: (0 to 0L)
        if (ate > t) return Entrada.Recusada(429, "Muitas tentativas. Espere alguns minutos.")
        if (!Senhas.confere(senha, esperada) && !tambem(senha)) {
            val n = tentativas + 1
            falhas[origem] = if (n >= MAXIMO_TENTATIVAS) 0 to t + BLOQUEIO_MS else n to 0L
            return Entrada.Recusada(401, "Senha incorreta.")
        }
        val limpo = nome.trim().take(40)
        if (limpo.isEmpty()) return Entrada.Recusada(400, "Informe seu nome.")
        falhas.remove(origem)
        falhas.entries.removeAll { it.value.second in 1 until t }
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

    /** A sessão é deste canal? */
    @Synchronized
    fun conhece(sessao: String?): Boolean = visitante(sessao) != null

    /** O que o coletor mostra: sem o que ele apagou, o que venceu e o que passou do limite. */
    @Synchronized
    fun todas(limpeza: LimpezaConversa = LimpezaConversa()): List<Mensagem> {
        val desde = if (limpeza.aposMinutos > 0) agora() - limpeza.aposMinutos * 60_000L else Long.MIN_VALUE
        return mensagens.filter { it.n > apagadoAte && it.hora >= desde }.takeLast(limpeza.maximoMensagens)
    }

    /** Apaga só no coletor: quem está no navegador continua com a conversa e com a sessão. */
    @Synchronized
    fun apagarNoColetor() { apagadoAte = ultima }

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
        const val MAXIMO_MENSAGENS = 200
        private const val MAXIMO_VISITANTES = 10
        private const val MAXIMO_TENTATIVAS = 5
        private const val BLOQUEIO_MS = 5 * 60_000L
        private const val SESSAO_MS = 8 * 3_600_000L
        private const val PRESENTE_MS = 10_000L
    }
}
