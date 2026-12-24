package br.com.hubweb

import java.util.Locale

/**
 * O que acontece entre o toque no sistema e a página aparecer no Gecko, com o tempo de cada etapa (ms, de um relógio que
 * não volta). Também decide a nova tentativa: só uma, e só enquanto nenhuma página do sistema tiver aparecido.
 */
class GeckoAbertura(private val relogio: () -> Long) {
    enum class Etapa(val texto: String) {
        MOTOR("Preparando o navegador…"), DADOS("Terminando de apagar os dados antigos…"), PAGINA("Carregando a página…"), DE_NOVO("A conexão falhou. Tentando de novo…"),
    }

    private val inicio = relogio()
    private var motorEm = 0L
    private var pedidaEm = 0L
    private var comecou = false
    private var repetiu = false

    var etapa = Etapa.MOTOR; private set
    var terminou = false; private set

    fun motorPronto() { if (motorEm == 0L) motorEm = relogio(); if (etapa == Etapa.MOTOR) etapa = Etapa.DADOS }

    fun pediuPagina() { if (pedidaEm == 0L) pedidaEm = relogio(); comecou = false; etapa = Etapa.PAGINA }

    /** O Gecko começou a carregar [url]; a página vazia que ele abre sozinho não conta. */
    fun comecou(url: String) { if (etapa == Etapa.PAGINA && url != "about:blank") comecou = true }

    /** Deve tentar de novo sozinho? (Falha de rede antes de qualquer página aparecer.) */
    fun falhou(deRede: Boolean): Boolean {
        if (terminou || repetiu || !deRede) return false
        repetiu = true
        comecou = false
        etapa = Etapa.DE_NOVO
        return true
    }

    /** A página apareceu, ou terminou de carregar. Devolve o resumo na primeira vez; null nas outras. */
    fun apareceu(): String? {
        if (terminou || !comecou) return null
        terminou = true
        val fim = relogio()
        fun s(ms: Long) = String.format(Locale("pt", "BR"), "%.1f s", ms.coerceAtLeast(0) / 1000.0)
        return "${s(fim - inicio)} (navegador ${s(motorEm - inicio)}, dados ${s(pedidaEm - motorEm)}, página ${s(fim - pedidaEm)}" + (if (repetiu) ", com nova tentativa" else "") + ")"
    }

    /** O motor caiu ou o Android o encerrou: não há mais o que esperar. */
    fun desistir() { terminou = true }

    companion object {
        /** RAM a partir da qual o motor fica pronto antes do toque, quando a lista não diz (MB; 3 GB aparecem como ~2700). */
        const val RAM_PREPARAR_MB = 2_500L

        fun preparar(regra: Boolean?, ramMb: Long, ultimaTravou: Boolean): Boolean = !ultimaTravou && (regra ?: (ramMb >= RAM_PREPARAR_MB))
    }
}
