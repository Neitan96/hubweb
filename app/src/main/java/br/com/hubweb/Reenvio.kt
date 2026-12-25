package br.com.hubweb

import kotlin.random.Random

/** Esperas com sorteio: quando a rede volta, os aparelhos não sobem as filas todos no mesmo instante. */
object Reenvio {
    /** Espera antes da próxima tentativa: dobra a cada falha até [maximoMs], e o valor sai entre a metade e o total. */
    fun esperaMs(falhas: Int, inicialMs: Long, maximoMs: Long, sorteio: Random = Random.Default): Long {
        val teto = (inicialMs shl (falhas - 1).coerceIn(0, 10)).coerceIn(1, maximoMs.coerceAtLeast(1))
        return teto / 2 + sorteio.nextLong(teto / 2 + 1)
    }

    /** [ms] mais até a metade dele. */
    fun espalhar(ms: Long, sorteio: Random = Random.Default): Long = ms + sorteio.nextLong(ms / 2 + 1)
}
