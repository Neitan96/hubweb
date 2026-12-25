package br.com.hubweb

import android.content.Intent
import android.graphics.Rect
import android.view.KeyEvent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File

/** Usa o app como uma pessoa usaria: abre com uma lista, toca, digita e lê a tela. */
class Robo {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx = inst.targetContext
    private val pacote = ctx.packageName
    private val http = OkHttpClient()
    val tela: UiDevice = UiDevice.getInstance(inst)

    /** Abre o app já com esta lista no modo Local. */
    fun abrirCom(lista: String) {
        tela.wakeUp()
        inst.runOnMainSync {
            val prefs = Prefs(ctx)
            prefs.permsAsked = true // no primeiro uso, o pedido de permissões do Android cobriria a tela
            val erro = ConfigRepo(ctx, prefs).salvarLocal(lista)
            check(erro == null) { "$erro" }
        }
        ctx.startActivity(
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
        achar(By.desc("Atualizar lista"))
    }

    fun existe(s: BySelector, ms: Long = 1_000) = tela.wait(Until.hasObject(s), ms) == true

    fun achar(s: BySelector, ms: Long = 15_000): UiObject2 =
        procurar(s, ms) ?: throw AssertionError("Não apareceu na tela: $s. ${naFrente()}").also { fotografar() }

    /** O que está na tela no lugar do esperado. De outro aplicativo sai só o nome do pacote: o aparelho pode ser o de uma pessoa. */
    private fun naFrente(): String = runCatching {
        val frente = tela.currentPackageName
        val bloqueado = ctx.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked
        val textos = tela.findObjects(By.pkg(pacote)).mapNotNull { o -> runCatching { o.text ?: o.contentDescription }.getOrNull() }
        "Na frente: $frente; tela ligada: ${tela.isScreenOn}; bloqueado: $bloqueado; no HubWeb: ${textos.filter { it.isNotBlank() }.take(15)}"
    }.getOrElse { "Não deu para ler a tela: $it" }

    /** O Android às vezes entrega uma cópia antiga da tela, e uma espera longa nunca vê o que mudou: esvazia a cópia e tenta de novo. */
    private fun procurar(s: BySelector, ms: Long): UiObject2? {
        val limite = System.currentTimeMillis() + ms
        do {
            tela.wait(Until.findObject(s), 1_500)?.let { return it }
            esvaziarCopia()
        } while (System.currentTimeMillis() < limite)
        return null
    }

    private fun esvaziarCopia() {
        if (android.os.Build.VERSION.SDK_INT >= 34) inst.uiAutomation.clearCache()
    }

    fun tocar(s: BySelector) = achar(s).click()

    /** O teclado ao abrir move o que está na tela: cada campo é procurado de novo antes de ser usado. */
    fun preencher(indice: Int, texto: String) {
        campo(indice).click()
        tela.waitForIdle(2_000)
        campo(indice).text = texto
        esperar("o texto entrar no campo") { campo(indice).text.orEmpty().length == texto.length }
    }

    /**
     * Preenche o formulário de uma página como um teclado de verdade: toca no primeiro campo, digita, Tab, digita, Enter.
     * Depois do toque não consulta os campos: com o teclado abrindo, o WebView às vezes some com eles para o teste.
     *
     * Na primeira página, o Gecko informa a posição dos campos sem contar a barra do app, e o toque cai fora: o teclado não
     * abre. Aí o texto é gravado direto em cada campo ([preencher]), o que não depende da posição.
     */
    fun enviarFormulario(primeiro: String, segundo: String, resposta: BySelector) {
        campo(0).click()
        val fim = System.currentTimeMillis() + 5_000
        while (!tecladoAberto() && System.currentTimeMillis() < fim) Thread.sleep(200)
        if (tecladoAberto()) {
            acalmarTeclado()
            tela.executeShellCommand("input text $primeiro")
            proximoCampo()
            tela.executeShellCommand("input text $segundo")
        } else {
            preencher(0, primeiro)
            preencher(1, segundo)
        }
        // O teclado do Android pode ficar com o Enter enquanto troca de campo: aperta de novo se nada mudou.
        repeat(3) {
            tela.pressEnter()
            if (procurar(resposta, 5_000) != null) return
        }
        achar(resposta)
    }

    private fun proximoCampo() {
        tela.pressKeyCode(KeyEvent.KEYCODE_TAB)
        acalmarTeclado()
    }

    /** Enquanto abre ou troca de campo, o teclado do Android engole as teclas: espera ele terminar. */
    private fun acalmarTeclado() {
        tela.waitForIdle(2_000)
        Thread.sleep(1_000)
    }

    /**
     * Deixa [codigo] na área de transferência, como um leitor que cola, tenta copiar o primeiro campo da página por cima
     * (Ctrl+A, Ctrl+C) e manda Ctrl+V no segundo. Com a cópia bloqueada, chega o [codigo].
     */
    fun copiarEColarNoSegundo(codigo: String) {
        inst.runOnMainSync {
            ctx.getSystemService(android.content.ClipboardManager::class.java)
                .setPrimaryClip(android.content.ClipData.newPlainText("", codigo))
        }
        campo(0).click()
        esperar("o teclado abrir no primeiro campo") { tecladoAberto() }
        acalmarTeclado()
        tela.pressKeyCode(KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)
        tela.pressKeyCode(KeyEvent.KEYCODE_C, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)
        proximoCampo()
        tela.pressKeyCode(KeyEvent.KEYCODE_V, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)
    }

    private fun campo(indice: Int): UiObject2 {
        val s = By.clazz("android.widget.EditText")
        esperar("o campo ${indice + 1}") { tela.findObjects(s).size > indice }
        return tela.findObjects(s)[indice]
    }

    fun posicao(s: BySelector): Rect = achar(s).visibleBounds

    fun tecladoAberto() = tela.executeShellCommand("dumpsys input_method").contains("mInputShown=true")

    fun esperar(oQue: String, ms: Long = 15_000, condicao: () -> Boolean) {
        val fim = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < fim) {
            if (runCatching(condicao).getOrDefault(false)) return
            esvaziarCopia() // como em [procurar]: sem isso, a cópia antiga da tela pode durar a espera toda
            Thread.sleep(200)
        }
        fotografar()
        throw AssertionError("Não aconteceu: $oQue. ${naFrente()}")
    }

    /** Chama uma API do próprio aparelho (chat ou painel). Devolve o código HTTP e o corpo. */
    fun chamar(url: String, corpo: JSONObject? = null, sessao: String? = null): Pair<Int, JSONObject> {
        val r = Request.Builder().url(url)
        if (corpo != null) r.post(corpo.toString().toRequestBody("application/json".toMediaType()))
        if (sessao != null) r.header("X-Sessao", sessao)
        return http.newCall(r.build()).execute().use { it.code to JSONObject(it.body!!.string()) }
    }

    /** Guarda a tela em Android/data/<pacote>/files. */
    fun fotografar(nome: String = "falha-${System.currentTimeMillis()}") {
        runCatching { tela.takeScreenshot(File(ctx.getExternalFilesDir(null), "$nome.png")) }
    }
}
