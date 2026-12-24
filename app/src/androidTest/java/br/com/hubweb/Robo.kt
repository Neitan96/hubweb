package br.com.hubweb

import android.content.Intent
import android.graphics.Rect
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
            if (android.os.Build.VERSION.SDK_INT >= 34) androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation.clearCache()
        } while (System.currentTimeMillis() < limite)
        return null
    }

    fun tocar(s: BySelector) = achar(s).click()

    /** O teclado ao abrir move o que está na tela: cada campo é procurado de novo antes de ser usado. */
    fun preencher(indice: Int, texto: String) {
        campo(indice).click()
        tela.waitForIdle(2_000)
        campo(indice).text = texto
        esperar("o texto entrar no campo") { campo(indice).text.orEmpty().length == texto.length }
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
            Thread.sleep(200)
        }
        fotografar()
        throw AssertionError("Não aconteceu: $oQue")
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
