package br.com.hubweb

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Debug
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlin.concurrent.thread

/** Mede o próprio HubWeb: quanto demora para abrir, quando a tela trava e por que o Android o fechou. */
object VigiaApp {
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var abertoPelaTela = false
    private var inicio = 0L
    private var desenhou = false
    private var naFrente = false
    @Volatile private var vigia: Thread? = null

    /** O processo começou. Se foi para uma tarefa em segundo plano, a abertura conta a partir da tela, e não daqui. */
    fun processo() {
        val i = ActivityManager.RunningAppProcessInfo()
        runCatching { ActivityManager.getMyMemoryState(i) }
        abertoPelaTela = i.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    }

    fun criouTela() {
        if (inicio != 0L) return
        val agora = SystemClock.elapsedRealtime()
        val processo = android.os.Process.getStartElapsedRealtime()
        inicio = if (abertoPelaTela && agora - processo < 20_000) processo else agora
    }

    /** O primeiro quadro apareceu. */
    fun desenhou() {
        if (desenhou || inicio == 0L) return
        desenhou = true
        Lentidao.abriuApp(SystemClock.elapsedRealtime() - inicio)
        if (naFrente) vigiar()
    }

    fun naFrente(v: Boolean) {
        naFrente = v
        if (!v) vigia = null else if (desenhou) vigiar()
    }

    /** Pergunta à thread principal, a cada segundo, se ela responde. Só com o app na tela. */
    private fun vigiar() {
        if (vigia != null) return
        vigia = thread(name = "hubweb-vigia", isDaemon = true, start = false) {
            val eu = Thread.currentThread()
            while (vigia === eu) {
                val limite = Lentidao.regra()?.travamentoMs ?: 0L
                if (limite > 0 && !Debug.isDebuggerConnected()) esperar(eu, limite)
                SystemClock.sleep(1_000)
            }
        }.also { vigia = it; it.start() }
    }

    private class Resposta { @Volatile var veio = false }

    private fun esperar(eu: Thread, limite: Long) {
        val r = Resposta()
        val t0 = SystemClock.uptimeMillis()
        main.post { r.veio = true }
        var antes = t0
        var pilha: String? = null
        while (!r.veio) {
            SystemClock.sleep(200)
            val agora = SystemClock.uptimeMillis()
            if (vigia !== eu || agora - antes > 5_000) return // saiu da tela, ou o Android congelou o app inteiro
            antes = agora
            if (pilha == null && agora - t0 >= limite) pilha = pilhaPrincipal()
        }
        val p = pilha ?: return
        val ms = SystemClock.uptimeMillis() - t0
        main.post { Lentidao.travouApp(ms, p) }
    }

    private fun pilhaPrincipal() = Looper.getMainLooper().thread.stackTrace.take(14).joinToString("\n") { "$it" }.take(1_500)

    /** O que o Android registrou desde a última vez (Android 11 ou mais). Falha comum do app já vai como evento `erro`. */
    fun encerramentos(ctx: Context, prefs: Prefs) {
        if (Build.VERSION.SDK_INT < 30 || Lentidao.regra()?.encerramentos != true) return
        val vistos = prefs.encerramentosVistosAte
        thread(name = "hubweb-encerramentos") {
            runCatching {
                val todos = ctx.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(ctx.packageName, 0, 10)
                prefs.encerramentosVistosAte = maxOf(vistos, todos.maxOfOrNull { it.timestamp } ?: 0L, 1L)
                if (vistos == 0L) return@runCatching // primeira vez: o que veio antes não conta
                todos.filter { it.timestamp > vistos && it.processName == ctx.packageName }.sortedBy { it.timestamp }.forEach { e ->
                    val motivo = motivo(e.reason, e.importance, e.status) ?: return@forEach
                    val pilha = if (e.reason == ApplicationExitInfo.REASON_ANR) runCatching {
                        e.traceInputStream?.bufferedReader()?.useLines { l -> l.dropWhile { !it.startsWith("\"main\"") }.takeWhile { it.isNotBlank() }.take(18).joinToString("\n") }?.take(1_500)
                    }.getOrNull()?.ifEmpty { null } else null
                    main.post { Lentidao.encerrado(motivo, e.timestamp, pilha) }
                }
            }
        }
    }

    /** null = não interessa: o usuário fechou, o app foi atualizado, ou foi fechado enquanto não estava em uso. */
    fun motivo(razao: Int, importancia: Int, status: Int): String? {
        val emUso = importancia <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE
        return when (razao) {
            6 -> "travou" // REASON_ANR
            5 -> "falha interna" // REASON_CRASH_NATIVE
            7 -> "falha ao iniciar" // REASON_INITIALIZATION_FAILURE
            9 -> "uso excessivo de recursos" // REASON_EXCESSIVE_RESOURCE_USAGE
            3 -> "falta de memória".takeIf { emUso } // REASON_LOW_MEMORY
            2 -> "encerrado pelo sistema".takeIf { emUso && status == 9 } // REASON_SIGNALED: em alguns aparelhos, falta de memória
            else -> null
        }
    }
}
