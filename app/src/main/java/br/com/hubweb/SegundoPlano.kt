package br.com.hubweb

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Busca da lista com o app fechado. Três gatilhos: periódico (`atualizacao.sistemas.segundoPlanoHoras`, padrão 6 h; o
 * Android escolhe o momento, no mínimo a cada 15 min), ao ligar o aparelho e depois de o app ser atualizado. Só roda com
 * rede. Vale só depois de o app ter sido aberto uma vez (antes disso o Android não entrega nada a um app "parado").
 */
object SegundoPlano {
    private const val PERIODICO = "hubweb-lista-periodica"
    private const val AGORA = "hubweb-lista-agora"

    private val comRede = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** Liga (ou ajusta) a busca periódica; 0 hora desliga. Pode ser chamada à vontade: não reinicia o relógio. */
    fun agendar(ctx: Context, horas: Int) {
        val wm = runCatching { WorkManager.getInstance(ctx.applicationContext) }.getOrNull() ?: return
        if (horas <= 0) { wm.cancelUniqueWork(PERIODICO); return }
        val pedido = PeriodicWorkRequestBuilder<ListaWorker>(horas.toLong(), TimeUnit.HOURS)
            .setConstraints(comRede).build()
        wm.enqueueUniquePeriodicWork(PERIODICO, ExistingPeriodicWorkPolicy.UPDATE, pedido)
    }

    /** Busca a lista assim que houver rede (ao ligar o aparelho e depois de atualizar o app). */
    fun buscarJa(ctx: Context) {
        val wm = runCatching { WorkManager.getInstance(ctx.applicationContext) }.getOrNull() ?: return
        wm.enqueueUniqueWork(AGORA, ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<ListaWorker>().setConstraints(comRede).build())
    }
}

/**
 * Baixa e guarda a lista sem a tela (mesmo caminho do app aberto: [ConfigRepo.refresh], com a assinatura conferida, o cache
 * e o `listaOkEm`). Não executa comandos nem mostra nada: isso fica para a próxima vez que o app abrir. Se o app estiver
 * aberto buscando agora, não duplica.
 */
class ListaWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        val app = applicationContext
        val prefs = Prefs(app)
        Relogio.iniciar(prefs)
        if (prefs.configUrl.isBlank()) return Result.success()
        AppLog.arquivo = File(app.filesDir, "historico.log")
        // O app aberto (ou outra busca) acabou de buscar: não precisa de outra.
        if (System.currentTimeMillis() - prefs.listaTentativaEm in 0 until 60_000) return Result.success()
        val repo = ConfigRepo(app, prefs)
        repo.loadCache()
        if (repo.atualizacao.lista.segundoPlanoEfetivo <= 0) return Result.success()
        val antes = prefs.listaOkEm
        repo.refresh(force = true)
        // O refresh trabalha em outra thread: espera o fim (lista guardada ou erro), no máximo 45 s.
        val limite = SystemClock.elapsedRealtime() + 45_000
        while (SystemClock.elapsedRealtime() < limite) {
            Thread.sleep(500)
            if (prefs.listaOkEm != antes || repo.error != null) break
        }
        val resultado = if (prefs.listaOkEm != antes) "atualizada" else "falhou: ${repo.error ?: "sem resposta"}"
        prefs.segundoPlanoEm = System.currentTimeMillis()
        prefs.segundoPlanoResultado = resultado
        AppLog.historico("lista (segundo plano) → $resultado")
        return Result.success()
    }
}

/** Ao ligar o aparelho: busca a lista logo que houver rede (e religa o agendamento, por garantia). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        runCatching { SegundoPlano.buscarJa(ctx) }
    }
}
