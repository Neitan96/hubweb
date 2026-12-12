package br.com.hubweb

/**
 * Junta o que um leitor de códigos em modo teclado "digita" quando não há campo para receber: os caracteres até o Enter
 * (ou Tab). Uma pausa longa joga fora o que sobrou. Usado para o código que abre as Configurações pelo hub.
 */
class LeituraTeclado(private val pausaMs: Long = 3_000) {
    private val texto = StringBuilder()
    private var ultima = 0L

    /** Acrescenta [s]; se ele já traz o fim de linha, devolve a leitura completa. */
    fun caracteres(s: String, agora: Long): String? {
        if (agora - ultima > pausaMs) texto.setLength(0)
        ultima = agora
        texto.append(s)
        if (texto.length > MAXIMO) texto.setLength(0)
        return if (s.endsWith('\n') || s.endsWith('\r')) fim(agora) else null
    }

    /** Enter: devolve o que foi lido (null = nada) e recomeça. */
    fun fim(agora: Long): String? {
        val lido = if (agora - ultima > pausaMs) "" else texto.toString().trim()
        limpar()
        return lido.ifEmpty { null }
    }

    fun limpar() = run { texto.setLength(0) }

    private companion object {
        const val MAXIMO = 200
    }
}
