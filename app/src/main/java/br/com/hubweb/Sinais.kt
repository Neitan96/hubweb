package br.com.hubweb

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import org.json.JSONArray
import org.json.JSONObject

/** Como o aparelho chama atenção no comando `localizar`. */
enum class Sinal(val nome: String) {
    SOM("som"), VIBRAR("vibrar"), TELA("tela"), LANTERNA("lanterna");

    companion object {
        val PADRAO = setOf(SOM, VIBRAR, TELA)

        /** `sinais` do comando: lista ou texto separado por vírgula. Vazio ou só com nomes errados = o padrão. */
        fun ler(o: JSONObject): Set<Sinal> {
            val v = o.opt("sinais")
            val nomes = when (v) {
                is JSONArray -> (0 until v.length()).map { v.optString(it) }
                is String -> v.split(',')
                else -> emptyList()
            }
            return nomes.mapNotNull { n -> entries.firstOrNull { it.nome.equals(n.trim(), true) } }.toSet().ifEmpty { PADRAO }
        }
    }
}

/**
 * Som, vibração, tela e lanterna para achar o aparelho. Não depende da tela do app: funciona com ela apagada, desde que o
 * processo esteja vivo ([ServicoGerencia]). Usar na thread principal.
 */
class Sinais(private val ctx: Context) {
    private val main = Handler(Looper.getMainLooper())
    private var ate = 0L
    private var quais = emptySet<Sinal>()
    private var aceso = false
    private var toque: Ringtone? = null
    private var tom: ToneGenerator? = null
    private var volumeAntes: Int? = null
    private var tela: PowerManager.WakeLock? = null
    private var aoParar: () -> Unit = {}
    private val audio by lazy { ctx.getSystemService(AudioManager::class.java) }
    private val cameras by lazy { ctx.getSystemService(CameraManager::class.java) }
    private val lanterna: String? by lazy {
        runCatching { cameras.cameraIdList.firstOrNull { cameras.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true } }.getOrNull()
    }

    /** Chamar de novo só renova o prazo do que já está ligado. [fim] roda uma vez, quando tudo para. */
    fun ligar(segundos: Int, pedidos: Set<Sinal>, volumeMaximo: Boolean, fim: () -> Unit): String {
        if (ate > 0 && pedidos != quais) desligar()
        val novo = ate == 0L
        quais = pedidos
        ate = System.currentTimeMillis() + segundos * 1000L
        aoParar = fim
        acordar(segundos)
        if (Sinal.SOM in quais) {
            if (volumeMaximo && volumeAntes == null) runCatching {
                volumeAntes = audio.getStreamVolume(AudioManager.STREAM_ALARM)
                audio.setStreamVolume(AudioManager.STREAM_ALARM, audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
            }
            if (novo) tocar()
        }
        if (novo) main.post(passo)
        return if (Sinal.LANTERNA in quais && lanterna == null) "${Comandos.OK}, mas o aparelho não tem lanterna" else Comandos.OK
    }

    fun parar() {
        if (ate == 0L) return
        desligar()
        aoParar()
    }

    private fun desligar() {
        ate = 0
        main.removeCallbacks(passo)
        runCatching { toque?.stop() }
        runCatching { tom?.release() }
        toque = null
        tom = null
        volumeAntes?.let { v -> runCatching { audio.setStreamVolume(AudioManager.STREAM_ALARM, v, 0) } }
        volumeAntes = null
        if (Sinal.LANTERNA in quais) acender(false)
        runCatching { tela?.takeIf { it.isHeld }?.release() }
        tela = null
    }

    private val passo = object : Runnable {
        override fun run() {
            if (System.currentTimeMillis() >= ate) { parar(); return }
            aceso = !aceso
            if (aceso && Sinal.VIBRAR in quais) vibrarComoAlarme()
            if (Sinal.LANTERNA in quais) acender(aceso)
            if (Sinal.SOM in quais) {
                tom?.let { if (aceso) runCatching { it.startTone(ToneGenerator.TONE_CDMA_EMERGENCY_RINGBACK, 350) } }
                // Toque curto não se repete sozinho no Android 8.
                toque?.let { runCatching { if (!it.isPlaying) it.play() } }
            }
            main.postDelayed(this, 400)
        }
    }

    private fun tocar() {
        toque = runCatching {
            (RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE))
                ?.let { RingtoneManager.getRingtone(ctx, it) }?.apply { audioAttributes = ALARME; play() }
        }.getOrNull()
        // Coletor sem nenhum toque instalado: apita com o gerador de tons.
        if (toque == null) tom = runCatching { ToneGenerator(AudioManager.STREAM_ALARM, ToneGenerator.MAX_VOLUME) }.getOrNull()
    }

    /** Como alarme, o Android deixa vibrar com o app fora da tela. */
    @Suppress("DEPRECATION")
    private fun vibrarComoAlarme() {
        runCatching {
            ctx.getSystemService(android.os.Vibrator::class.java)
                .vibrate(android.os.VibrationEffect.createOneShot(300, android.os.VibrationEffect.DEFAULT_AMPLITUDE), ALARME)
        }
    }

    private fun acender(ligada: Boolean) { lanterna?.let { id -> runCatching { cameras.setTorchMode(id, ligada) } } }

    /** Liga a tela, mesmo que só o som tenha sido pedido: é nela que se toca para parar. */
    @Suppress("DEPRECATION")
    private fun acordar(segundos: Int) {
        runCatching {
            tela?.takeIf { it.isHeld }?.release()
            tela = ctx.getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "hubweb:localizar").apply { acquire(segundos * 1000L) }
        }
    }

    private companion object {
        val ALARME: AudioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    }
}
