package br.com.hubweb

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.WindowManager
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/** Comandos que mexem no aparelho (som, brilho, voz, rede, reinício), sem depender da tela aberta. Usar na thread principal. */
class ComandosAparelho(private val tela: Activity, private val prefs: Prefs, private val repo: ConfigRepo) {
    private val main = Handler(Looper.getMainLooper())

    /** Todos os volumes do Android, em % do máximo de cada um. */
    fun volume(nivel: Int?): String {
        if (nivel == null) return SEM_NIVEL
        val am = tela.getSystemService(AudioManager::class.java)
        val recusados = CANAIS.count { canal ->
            // Com "Não perturbe" ligado, o Android não deixa mudar o toque e as notificações.
            runCatching { am.setStreamVolume(canal, Math.round(am.getStreamMaxVolume(canal) * nivel / 100f), 0) }.isFailure
        }
        return if (recusados == 0) Comandos.OK else "ok, menos $recusados de ${CANAIS.size} volumes (Não perturbe ligado?)"
    }

    private val sinais by lazy { Sinais(tela.applicationContext) }

    fun pararSinais() = sinais.parar()

    /** Chama atenção até o prazo, até alguém tocar na tela ou até `pararLocalizar`. */
    fun localizar(c: Comando, avisos: AvisosTela): String {
        val segundos = (c.segundos.takeIf { it > 0 } ?: 15).coerceAtMost(120)
        // Mostra o aviso por cima da tela de bloqueio do Android, só enquanto chama.
        if (android.os.Build.VERSION.SDK_INT >= 27) runCatching { tela.setShowWhenLocked(true) }
        avisos.localizar(segundos, Sinal.TELA in c.sinais) { sinais.parar() }
        return sinais.ligar(segundos, c.sinais, c.volumeMaximo) {
            avisos.pararDeLocalizar()
            if (android.os.Build.VERSION.SDK_INT >= 27) runCatching { tela.setShowWhenLocked(false) }
        }
    }

    /** Brilho da tela enquanto o HubWeb está nela; null = volta ao do Android. Continua depois de reabrir o app. */
    fun brilho(nivel: Int?): String {
        prefs.brilho = nivel ?: -1
        aplicarBrilho()
        return Comandos.OK
    }

    fun aplicarBrilho() {
        val n = prefs.brilho
        val a = tela.window.attributes
        val novo = if (n < 0) WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE else n.coerceAtLeast(5) / 100f // 0 deixaria a tela preta
        if (a.screenBrightness == novo) return
        a.screenBrightness = novo
        tela.window.attributes = a
    }

    private var voz: TextToSpeech? = null

    /** Lê [texto] em voz alta, com a voz do Android. */
    fun falar(texto: String, aoFim: (String) -> Unit): String {
        calar()
        var acabou = false
        var tts: TextToSpeech? = null
        fun fim(r: String) = main.post {
            if (acabou) return@post
            acabou = true
            if (voz === tts) voz = null
            runCatching { tts?.shutdown() }
            aoFim(r)
        }
        tts = TextToSpeech(tela.applicationContext) { estado ->
            main.post {
                val t = tts ?: return@post
                if (estado != TextToSpeech.SUCCESS) { fim("falhou: o aparelho não tem voz instalada"); return@post }
                if (t.setLanguage(Locale("pt", "BR")) < TextToSpeech.LANG_AVAILABLE) { fim("falhou: o aparelho não tem voz em português"); return@post }
                t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) {}
                    override fun onDone(id: String?) { fim(Comandos.OK) }
                    @Deprecated("Deprecated in Java") override fun onError(id: String?) { fim("falhou: a voz não respondeu") }
                    override fun onStop(id: String?, interrupted: Boolean) { fim("interrompido") }
                })
                if (t.speak(texto, TextToSpeech.QUEUE_FLUSH, null, "comando") != TextToSpeech.SUCCESS) fim("falhou: a voz não respondeu")
            }
        }
        voz = tts
        main.postDelayed({ fim("falhou: a voz não respondeu") }, 120_000)
        return FALANDO
    }

    fun calar() { voz?.let { runCatching { it.stop() } } }

    /** O que dá para conferir sem ninguém no aparelho: bateria, Wi-Fi, GPS e câmera. */
    fun autoteste(aoFim: (Map<Autoteste.Item, Autoteste.Resultado>) -> Unit): String {
        val itens = repo.autoteste?.itens ?: return "o autoteste está desligado na lista"
        if (itens.none { it.sozinho }) return "nada para conferir sem alguém no aparelho"
        val r = LinkedHashMap<Autoteste.Item, Autoteste.Resultado>()
        // Depois de o comando ficar registrado como "testando".
        main.post { Autoteste(tela).sozinho(itens, { i, x -> r[i] = x }) { aoFim(r) } }
        return TESTANDO
    }

    /** Mede o servidor da lista e o de cada sistema (só a página raiz, sem mandar nada do aparelho). */
    fun testarConexao(aoFim: (String) -> Unit): String {
        val alvos = alvosDoTeste(prefs.configUrl.takeIf { !prefs.modoLocal }, repo.items.filter { it.urlInicial.isNotBlank() }.map { it.nome to it.startUrl(tela) })
        if (alvos.isEmpty()) return "nada para testar"
        thread(name = "hubweb-conexao") {
            val fila = Executors.newFixedThreadPool(5)
            val medidas = try { fila.invokeAll(alvos.map { (nome, raiz) -> Callable { nome to medir(raiz) } }).map { it.get() } } finally { fila.shutdown() }
            main.post { aoFim(resumoDoTeste(medidas)) }
        }
        return TESTANDO
    }

    /** "120 ms" ou o motivo de não ter respondido. Qualquer resposta HTTP serve: o servidor está no ar. */
    private fun medir(raiz: String): Pair<Boolean, String> = try {
        val t0 = System.nanoTime()
        val c = URL(raiz).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 6_000
            c.readTimeout = 8_000
            c.instanceFollowRedirects = false
            c.responseCode
            true to "${(System.nanoTime() - t0) / 1_000_000} ms"
        } finally { c.disconnect() }
    } catch (e: Exception) {
        false to when (e) {
            is java.net.UnknownHostException -> "endereço não encontrado"
            is java.net.SocketTimeoutException -> "não respondeu a tempo"
            is javax.net.ssl.SSLException -> "falha no certificado"
            is java.net.ConnectException -> "conexão recusada"
            else -> e.javaClass.simpleName
        }
    }

    /** Reinicia o Android; só onde o HubWeb é o administrador do dispositivo. */
    fun reiniciarAparelho(): String {
        val dpm = tela.getSystemService(DevicePolicyManager::class.java)
        if (!dpm.isDeviceOwnerApp(tela.packageName)) return "o HubWeb não é o administrador deste aparelho (device owner)"
        main.postDelayed({
            runCatching { dpm.reboot(ComponentName(tela, AdminReceiver::class.java)) }
                .onFailure { AppLog.historico("reiniciar o aparelho → ${it.message ?: it.javaClass.simpleName}") }
        }, 4_000) // dá tempo de responder a quem pediu
        return "reiniciando"
    }

    /** Áudios de notificação e imagens baixadas; o fundo e a logo são baixados de novo. As imagens enviadas pelo painel ficam. */
    fun apagarBaixados(): String {
        val pastas = listOf(File(tela.filesDir, "audio-notificacoes"), File(tela.cacheDir, "recursos"))
        var bytes = 0L
        for (p in pastas) p.walkBottomUp().filter { it.isFile }.forEach { val n = it.length(); if (it.delete()) bytes += n }
        bytes += repo.baixarImagensDeNovo()
        return "ok: %.1f MB apagados".format(Locale("pt", "BR"), bytes / 1_048_576.0)
    }

    companion object {
        const val FALANDO = "falando"
        const val TESTANDO = "testando"
        private const val SEM_NIVEL = "falta o nivel, de 0 a 100"
        private val CANAIS = listOf(AudioManager.STREAM_MUSIC, AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_RING, AudioManager.STREAM_ALARM)

        /** O servidor da lista e o de cada sistema, uma vez cada, só com `esquema://servidor/`. */
        internal fun alvosDoTeste(lista: String?, sistemas: List<Pair<String, String>>): List<Pair<String, String>> =
            (listOfNotNull(lista?.let { "lista" to it }) + sistemas)
                .mapNotNull { (nome, url) -> runCatching { URL(url) }.getOrNull()?.takeIf { it.host.isNotEmpty() }?.let { nome to "${it.protocol}://${it.authority.substringAfterLast('@')}/" } }
                .distinctBy { it.second }.take(20)

        internal fun resumoDoTeste(medidas: List<Pair<String, Pair<Boolean, String>>>): String {
            val ruins = medidas.count { !it.second.first }
            return ((if (ruins == 0) "ok" else "$ruins de ${medidas.size} sem resposta") + ": " + medidas.sortedBy { it.second.first }.joinToString(" · ") { "${it.first}: ${it.second.second}" }).take(900)
        }
    }
}
