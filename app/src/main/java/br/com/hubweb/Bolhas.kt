package br.com.hubweb

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.geometry.Offset

/**
 * Lugar dos botões flutuantes quando a tela encolhe (teclado aberto, barra do sistema embaixo): os que não cabem onde
 * estavam param no limite, um acima do outro, em vez de todos no mesmo ponto. Os que cabem não são mexidos.
 */
object Bolhas {
    /** Onde cada botão visível quer ficar (a posição escolhida, antes do limite). */
    val desejadas = mutableStateMapOf<String, Offset>()

    /** Altura em que o botão [chave] aparece. [tamanho] é o diâmetro e [passo], a distância entre dois empilhados. */
    fun altura(chave: String, todas: Map<String, Offset>, limiteY: Float, tamanho: Float, passo: Float): Float {
        val minha = todas.getValue(chave)
        if (minha.y <= limiteY) return minha.y.coerceAtLeast(0f)
        val (cabem, passaram) = todas.entries.partition { it.value.y <= limiteY }
        val postas = cabem.map { it.value }.toMutableList()
        // De baixo para cima, para a pilha manter a ordem em que os botões estavam.
        for ((k, p) in passaram.sortedWith(compareByDescending<Map.Entry<String, Offset>> { it.value.y }.thenBy { it.key })) {
            var y = limiteY
            while (y > 0f) {
                val embaixo = postas.filter { kotlin.math.abs(it.x - p.x) < tamanho && kotlin.math.abs(it.y - y) < tamanho }
                y = (embaixo.minOfOrNull { it.y } ?: break) - passo
            }
            y = y.coerceAtLeast(0f)
            if (k == chave) return y
            postas += Offset(p.x, y)
        }
        return limiteY
    }
}
