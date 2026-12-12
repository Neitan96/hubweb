package br.com.hubweb

import android.content.Context
import android.text.InputType
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.webkit.WebView
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.json.JSONObject

/**
 * Teclado da tela nos sistemas (`teclado` e `tecladoBotao` do item). `livre`: o Android decide; `bloqueado`: o teclado
 * não aparece (teclado físico e leitor continuam digitando); `fixado`: fica sempre na tela enquanto o sistema está aberto.
 */
object Teclado {
    const val LIVRE = "livre"
    const val BLOQUEADO = "bloqueado"
    const val FIXADO = "fixado"
    val MODOS = listOf(LIVRE, BLOQUEADO, FIXADO) // também a ordem em que o botão alterna

    private var prefs: Prefs? = null
    private val escolhas = mutableStateMapOf<String, String>()

    fun iniciar(p: Prefs) {
        prefs = p
        escolhas.clear()
        runCatching {
            val o = JSONObject(p.tecladoJson.ifEmpty { "{}" })
            for (k in o.keys()) o.optString(k).takeIf { it in MODOS }?.let { escolhas[k] = it }
        }
    }

    /** O modo em uso: o que o usuário escolheu pelo botão ou, sem botão, o da lista. */
    fun modo(item: AppItem): String = if (item.tecladoBotao) escolhas[item.id] ?: item.teclado else item.teclado

    /** Passa ao próximo modo, lembra a escolha e a devolve. */
    fun alternar(item: AppItem): String {
        val novo = MODOS[(MODOS.indexOf(modo(item)) + 1) % MODOS.size]
        escolhas[item.id] = novo
        prefs?.tecladoJson = JSONObject(escolhas.toMap() as Map<*, *>).toString()
        return novo
    }

    /**
     * Conexão de entrada da página, conforme o modo. `bloqueado` não entrega nenhuma (o teclado não abre, mas as teclas
     * físicas continuam chegando à página); `fixado` entrega uma mesmo sem campo focado, para o teclado poder ficar.
     */
    fun conexao(view: View, modo: String, info: EditorInfo, original: () -> InputConnection?): InputConnection? = when (modo) {
        BLOQUEADO -> null
        FIXADO -> original() ?: run {
            info.inputType = InputType.TYPE_CLASS_TEXT
            info.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
            BaseInputConnection(view, false) // sem editor: o que for digitado vira tecla
        }
        else -> original()
    }

    /** Enquanto [view] está na tela, mantém o teclado aberto ou fechado conforme [modo]. */
    fun vigiar(view: View, modo: () -> String) {
        val imm = view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        var anterior = LIVRE
        val ronda = object : Runnable {
            override fun run() {
                if (!view.isAttachedToWindow) return
                val atual = modo()
                // Com uma janela por cima (PIN, identificação) o teclado é dela.
                if (view.isShown && view.hasWindowFocus()) {
                    val aberto = ViewCompat.getRootWindowInsets(view)?.isVisible(WindowInsetsCompat.Type.ime()) == true
                    if (atual != anterior) {
                        if (atual != FIXADO) imm.hideSoftInputFromWindow(view.windowToken, 0)
                        view.requestFocus()
                        imm.restartInput(view)
                        anterior = atual
                    }
                    if (atual == FIXADO && !aberto) {
                        view.requestFocus()
                        imm.showSoftInput(view, 0)
                    } else if (atual == BLOQUEADO && aberto && view.hasFocus()) {
                        imm.hideSoftInputFromWindow(view.windowToken, 0)
                    }
                }
                view.postDelayed(this, 400)
            }
        }
        view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                v.post(ronda)
            }

            override fun onViewDetachedFromWindow(v: View) {
                v.removeCallbacks(ronda)
                if (modo() != LIVRE) imm.hideSoftInputFromWindow(v.windowToken, 0) // o hub não herda o teclado
            }
        })
    }
}

/** WebView de um sistema, com o teclado conforme o item. */
class HubWebView(context: Context, private val item: AppItem) : WebView(context) {
    init {
        Teclado.vigiar(this) { Teclado.modo(item) }
    }

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? =
        Teclado.conexao(this, Teclado.modo(item), outAttrs) { super.onCreateInputConnection(outAttrs) }

    override fun onCheckIsTextEditor(): Boolean = when (Teclado.modo(item)) {
        Teclado.BLOQUEADO -> false
        Teclado.FIXADO -> true
        else -> super.onCheckIsTextEditor()
    }
}

/** Botão da barra que alterna o teclado (só em item com `tecladoBotao`). */
@Composable
fun BotaoTeclado(item: AppItem) {
    if (!item.tecladoBotao) return
    val ctx = LocalContext.current
    val modo = Teclado.modo(item)
    IconButton(onClick = {
        val novo = Teclado.alternar(item)
        android.widget.Toast.makeText(ctx, "Teclado $novo", android.widget.Toast.LENGTH_SHORT).show()
    }) {
        Icon(
            painterResource(if (modo == Teclado.BLOQUEADO) R.drawable.ic_keyboard_off else R.drawable.ic_keyboard),
            "Teclado $modo (toque para mudar)",
            tint = if (modo == Teclado.FIXADO) MaterialTheme.colorScheme.primary else LocalContentColor.current,
        )
    }
}
