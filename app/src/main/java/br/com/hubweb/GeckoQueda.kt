package br.com.hubweb

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlin.concurrent.thread

/**
 * Por que o processo da página do Gecko acabou. O Gecko só diz "caiu" quando tem coletor de falhas (o app não usa): sem ele,
 * tudo chega como "encerrado". O motivo verdadeiro vem do registro do Android (11 ou mais).
 */
object GeckoQueda {
    /** [falha] = false: fechado junto com o app, por quem o usa. [tipo]: crash ou kill. */
    class Motivo(val tipo: String, val texto: String, val falha: Boolean = true)

    /** [razao] e [status] de ApplicationExitInfo; null = o Android não informou. */
    fun motivo(razao: Int?, status: Int): Motivo = when (razao) {
        4, 5, 6, 7 -> Motivo("crash", "o processo do Gecko caiu") // CRASH, CRASH_NATIVE, ANR, INITIALIZATION_FAILURE
        3 -> Motivo("kill", "o Android encerrou o Gecko (pouca memória)") // LOW_MEMORY
        2 -> if (status == 9) Motivo("kill", "o Android encerrou o Gecko (provável falta de memória)") else Motivo("crash", "o processo do Gecko caiu (sinal $status)") // SIGNALED
        9 -> Motivo("kill", "o Android encerrou o Gecko (uso excessivo de recursos)")
        10, 11, 15, 16 -> Motivo("kill", "o Gecko foi fechado junto com o app", falha = false) // USER_REQUESTED, USER_STOPPED, PACKAGE_*
        else -> Motivo("kill", "o processo do Gecko acabou (motivo não informado pelo Android)")
    }

    /** Procura o motivo no registro do Android, que demora um instante para aparecer, e o entrega na thread principal. */
    fun descobrir(ctx: Context, pronto: (Motivo, String?) -> Unit) {
        val main = Handler(Looper.getMainLooper())
        val desde = System.currentTimeMillis() - 5_000
        thread(name = "hubweb-queda-gecko") {
            fun procurar() = if (Build.VERSION.SDK_INT < 30) null else runCatching {
                ctx.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(ctx.packageName, 0, 16)
                    .filter { it.timestamp >= desde && it.processName.substringAfter(':', "").contains("tab", ignoreCase = true) }
                    .maxByOrNull { it.timestamp }
            }.getOrNull()
            SystemClock.sleep(1_200)
            val e = procurar() ?: run { SystemClock.sleep(4_000); procurar() }
            val m = if (Build.VERSION.SDK_INT < 30 || e == null) motivo(null, 0) else motivo(e.reason, e.status)
            val detalhe = if (Build.VERSION.SDK_INT < 30 || e == null) null else "razão ${e.reason}, status ${e.status}" + (e.description?.let { ": ${it.take(120)}" } ?: "")
            main.post { pronto(m, detalhe) }
        }
    }
}

/** Reabre sozinho o sistema que caiu na tela, mas não para sempre: uma página que derruba o motor ficaria em ciclo. */
class FreioReabertura(private val maximo: Int = 2, private val janelaMs: Long = 120_000) {
    private val quedas = HashMap<String, List<Long>>()

    fun pode(id: String, agora: Long): Boolean {
        val l = quedas[id].orEmpty().filter { agora - it < janelaMs } + agora
        quedas[id] = l
        return l.size <= maximo
    }
}
