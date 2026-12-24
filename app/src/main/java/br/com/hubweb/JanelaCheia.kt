package br.com.hubweb

import android.graphics.Rect
import android.view.View
import android.view.ViewTreeObserver
import android.view.Window
import android.view.WindowManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider

/** Parte da janela que aparece na tela, em pixels: onde começa (a partir do topo da janela) e a altura. */
data class AreaVisivel(val topo: Int, val altura: Int) {
    companion object {
        /**
         * [janelaTopo] e [janelaAltura]: onde a janela está na tela; [livreTopo] e [livreBase]: o que sobra entre as barras do
         * Android e o teclado. null = ainda não dá para saber (a janela não foi desenhada).
         */
        fun calcular(janelaTopo: Int, janelaAltura: Int, livreTopo: Int, livreBase: Int): AreaVisivel? {
            val topo = (livreTopo - janelaTopo).coerceAtLeast(0)
            val base = minOf(janelaAltura, livreBase - janelaTopo)
            return if (base > topo) AreaVisivel(topo, base - topo) else null
        }
    }
}

/**
 * Janela de tela cheia, com o conteúdo sempre entre as barras do Android e o teclado. O `Dialog` do Compose mede o conteúdo
 * pela altura da tela, que no Android 15+ inclui as barras: sem isto o rodapé fica fora da tela.
 * O conteúdo não deve usar `imePadding` nem `safeDrawingPadding`: o desconto já foi feito.
 */
@Composable
fun JanelaCheia(onDismissRequest: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest, DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        val view = LocalView.current
        var area by remember { mutableStateOf<AreaVisivel?>(null) }
        DisposableEffect(view) {
            val janela = (view.parent as? DialogWindowProvider)?.window
            val ouvinte = ViewTreeObserver.OnGlobalLayoutListener {
                janela?.let {
                    redimensionarComTeclado(it)
                    area = areaDe(it.decorView) ?: area
                }
            }
            view.viewTreeObserver.addOnGlobalLayoutListener(ouvinte)
            onDispose { view.viewTreeObserver.removeOnGlobalLayoutListener(ouvinte) }
        }
        // A caixa de fora não muda de tamanho: é por ela que o Compose define o tamanho da janela.
        Box(Modifier.fillMaxSize()) {
            val a = area
            val dentro = if (a == null) Modifier.fillMaxSize()
            else Modifier.offset { IntOffset(0, a.topo) }.fillMaxWidth().height(with(LocalDensity.current) { a.altura.toDp() })
            Box(dentro) { content() }
        }
    }
}

private fun areaDe(decor: View): AreaVisivel? {
    val livre = Rect().also(decor::getWindowVisibleDisplayFrame)
    val local = IntArray(2).also(decor::getLocationOnScreen)
    return AreaVisivel.calcular(local[1], decor.height, livre.top, livre.bottom)
}

/** Sem isto o Android pode empurrar a janela para cima ao abrir o teclado, em vez de avisar o espaço que sobrou. */
@Suppress("DEPRECATION")
private fun redimensionarComTeclado(w: Window) {
    val modo = w.attributes.softInputMode
    val ajuste = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
    if (modo and WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST != ajuste)
        w.setSoftInputMode(modo and WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST.inv() or ajuste)
}
