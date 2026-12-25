package br.com.hubweb

import android.content.Context
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.webkit.WebView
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
    /** Como o modo bloqueado esconde o teclado (`tecladoBloqueio`): fecha o que o Android abre, ou tira a entrada de texto. */
    const val FECHAR = "fechar"
    const val DESLIGAR = "desligar"
    val BLOQUEIOS = listOf(FECHAR, DESLIGAR)
    val MODOS = listOf(LIVRE, BLOQUEADO, FIXADO) // também a ordem em que o botão alterna

    /** Quem cola na página o código dos leitores que mandam Ctrl+V (MainActivity); devolve true se tratou a tecla. */
    var colarDoLeitor: ((KeyEvent) -> Boolean)? = null

    /**
     * Com `permitirCopiarColar: false`, o Ctrl+V é tratado antes do teclado do Android: alguns (Samsung) ficam com o atalho e
     * colam por conta própria, o que o bloqueio impede, e a leitura se perderia.
     */
    fun antesDoTeclado(item: AppItem, event: KeyEvent): Boolean =
        !item.permitirCopiarColar && event.keyCode == KeyEvent.KEYCODE_V && event.isCtrlPressed && colarDoLeitor?.invoke(event) == true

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
     * Conexão de entrada da página, conforme o modo. `bloqueado` com `fechar` (padrão) mantém a conexão da página: leitores
     * de código que digitam pelo método de entrada precisam dela, e o teclado da tela é fechado por [vigiar]. Com `desligar`
     * (o método antigo) não entrega nenhuma: o teclado nunca abre, mas só teclas físicas chegam à página.
     * `fixado` entrega uma mesmo sem campo focado, para o teclado poder ficar.
     */
    fun conexao(view: View, modo: String, bloqueio: String, info: EditorInfo, original: () -> InputConnection?): InputConnection? = when {
        modo == BLOQUEADO && bloqueio == DESLIGAR -> null // o teclado nunca abre, mas só chegam teclas físicas
        modo == FIXADO -> original() ?: run {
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
                        if (!view.hasFocus()) view.requestFocus() // pedir de novo levaria ao primeiro campo da página
                        imm.restartInput(view)
                        anterior = atual
                    }
                    if (atual == FIXADO && !aberto) {
                        if (!view.hasFocus()) view.requestFocus() // pedir de novo levaria ao primeiro campo da página
                        imm.showSoftInput(view, 0)
                    } else if (atual == BLOQUEADO && aberto && view.hasFocus()) {
                        imm.hideSoftInputFromWindow(view.windowToken, 0)
                    }
                }
                // Bloqueado: o campo focado faz o Android abrir o teclado; fechá-lo logo evita que ele fique na tela.
                view.postDelayed(this, if (atual == BLOQUEADO) 120L else 400L)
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
        Teclado.conexao(this, Teclado.modo(item), item.tecladoBloqueio, outAttrs) { super.onCreateInputConnection(outAttrs) }

    override fun onKeyPreIme(keyCode: Int, event: KeyEvent): Boolean = Teclado.antesDoTeclado(item, event) || super.onKeyPreIme(keyCode, event)

    override fun onCheckIsTextEditor(): Boolean = when {
        Teclado.modo(item) == Teclado.BLOQUEADO && item.tecladoBloqueio == Teclado.DESLIGAR -> false
        Teclado.modo(item) == Teclado.FIXADO -> true
        else -> super.onCheckIsTextEditor()
    }
}

/** Botão da barra que alterna o teclado; null em item sem `tecladoBotao`. */
@Composable
fun botaoTeclado(item: AppItem): BotaoBarra? {
    if (!item.tecladoBotao) return null
    val ctx = LocalContext.current
    val modo = Teclado.modo(item)
    return BotaoBarra(
        Barra.TECLADO, "Teclado $modo (toque para mudar)",
        painterResource(if (modo == Teclado.BLOQUEADO) R.drawable.ic_keyboard_off else R.drawable.ic_keyboard), ativo = modo == Teclado.FIXADO,
    ) {
        val novo = Teclado.alternar(item)
        android.widget.Toast.makeText(ctx, "Teclado $novo", android.widget.Toast.LENGTH_SHORT).show()
    }
}
