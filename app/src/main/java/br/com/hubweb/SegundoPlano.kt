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
    private const val TELEMETRIA = "hubweb-telemetria-periodica"
    private const val ATUALIZOU = "hubweb-telemetria-atualizou"

    private val comRede = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** Liga (ou ajusta) a busca periódica; 0 hora desliga. Pode ser chamada à vontade: não reinicia o relógio. */
    fun agendar(ctx: Context, horas: Int) {
        val wm = runCatching { WorkManager.getInstance(ctx.applicationContext) }.getOrNull() ?: return
        if (horas <= 0) { wm.cancelUniqueWork(PERIODICO); return }
        val pedido = PeriodicWorkRequestBuilder<ListaWorker>(horas.toLong(), TimeUnit.HOURS)
            .setConstraints(comRede).build()
        wm.enqueueUniquePeriodicWork(PERIODICO, ExistingPeriodicWorkPolicy.UPDATE, pedido)
    }

    /** Liga, ajusta ou desliga a telemetria com o app fechado (`telemetria.segundoPlano.minutos`). Não reinicia o relógio. */
    fun agendarTelemetria(ctx: Context, cfg: TelemetriaConfig?) {
        val wm = runCatching { WorkManager.getInstance(ctx.applicationContext) }.getOrNull() ?: return
        val minutos = cfg?.takeIf { it.segundoPlano }?.segundoPlanoMinutos ?: 0
        if (minutos <= 0) { wm.cancelUniqueWork(TELEMETRIA); return }
        val pedido = PeriodicWorkRequestBuilder<TelemetriaWorker>(minutos.toLong(), TimeUnit.MINUTES)
            .setConstraints(comRede).build()
        wm.enqueueUniquePeriodicWork(TELEMETRIA, ExistingPeriodicWorkPolicy.UPDATE, pedido)
    }

    /** Busca a lista assim que houver rede (ao ligar o aparelho e depois de atualizar o app). */
    fun buscarJa(ctx: Context) {
        val wm = runCatching { WorkManager.getInstance(ctx.applicationContext) }.getOrNull() ?: return
        wm.enqueueUniqueWork(AGORA, ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<ListaWorker>().setConstraints(comRede).build())
    }

    /** Telemetria depois de atualizar o app. Espera 30 s: se o app reabrir e enviar antes, o worker não repete. */
    fun telemetriaAposAtualizar(ctx: Context) {
        val wm = runCatching { WorkManager.getInstance(ctx.applicationContext) }.getOrNull() ?: return
        val pedido = OneTimeWorkRequestBuilder<AtualizouWorker>()
            .setConstraints(comRede).setInitialDelay(30, TimeUnit.SECONDS).build()
        wm.enqueueUniqueWork(ATUALIZOU, ExistingWorkPolicy.REPLACE, pedido)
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
        if (prefs.modoLocal || prefs.configUrl.isBlank()) return Result.success() // o modo Local não busca a lista
        AppLog.arquivo = File(app.filesDir, "historico.log")
        // O app aberto (ou outra busca) acabou de buscar: não precisa de outra.
        if (System.currentTimeMillis() - prefs.listaTentativaEm in 0 until 60_000) return Result.success()
        val repo = ConfigRepo(app, prefs)
        repo.loadCache()
        if (repo.atualizacao.lista.segundoPlanoEfetivo <= 0) return Result.success()
        // A lista nova pode ligar, mudar ou desligar a telemetria com o app fechado.
        if (buscarListaFechado(prefs, repo)) ConfigRepo(app, prefs).also { it.loadCache() }.let { SegundoPlano.agendarTelemetria(app, it.telemetria) }
        return Result.success()
    }
}

/** Busca e guarda a lista com o app fechado, esperando o fim (bloqueia a thread); true = atualizada. */
private fun buscarListaFechado(prefs: Prefs, repo: ConfigRepo): Boolean {
    val antes = prefs.listaOkEm
    repo.refresh(force = true)
    // O refresh trabalha em outra thread: espera o fim (lista guardada ou erro), no máximo 45 s.
    val limite = SystemClock.elapsedRealtime() + 45_000
    while (SystemClock.elapsedRealtime() < limite) {
        Thread.sleep(500)
        if (prefs.listaOkEm != antes || repo.error != null) break
    }
    val ok = prefs.listaOkEm != antes
    val resultado = if (ok) "atualizada" else "falhou: ${repo.error ?: "sem resposta"}"
    prefs.segundoPlanoEm = System.currentTimeMillis()
    prefs.segundoPlanoResultado = resultado
    AppLog.historico("lista (segundo plano) → $resultado")
    return ok
}

/** Envia a telemetria com o app fechado, depois de atualizado (`telemetria.aposAtualizar`), usando a lista guardada. */
class AtualizouWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        val app = applicationContext
        val prefs = Prefs(app)
        Relogio.iniciar(prefs)
        if (!prefs.temFonte) return Result.success()
        AppLog.arquivo = File(app.filesDir, "historico.log")
        val repo = ConfigRepo(app, prefs)
        repo.loadCache()
        val cfg = repo.telemetria ?: return Result.success()
        if (!cfg.aposAtualizar || !cfg.url.startsWith("https://", ignoreCase = true)) return Result.success()
        // O app reabriu e já enviou com a versão nova.
        val atualizadoEm = app.packageManager.getPackageInfo(app.packageName, 0).lastUpdateTime
        if (prefs.telemetriaOkEm >= atualizadoEm) return Result.success()
        val r = Telemetry(app, prefs, repo, askLocation = {}).enviarFechado(cfg, "atualizacao")
        AppLog.historico("telemetria após atualizar → $r")
        // Sem rede ou servidor fora do ar: tenta mais algumas vezes. Recusado (4xx) não adianta repetir.
        return if (r != "OK" && !r.startsWith("HTTP 4") && runAttemptCount < 5) Result.retry() else Result.success()
    }
}

/**
 * Telemetria com o app fechado, de tempos em tempos (`telemetria.segundoPlano`), usando a lista guardada. O que falha é
 * descartado, como na telemetria normal: o próximo traz o estado novo.
 */
class TelemetriaWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        val app = applicationContext
        val prefs = Prefs(app)
        Relogio.iniciar(prefs)
        if (!prefs.temFonte || Telemetry.emAndamento) return Result.success()
        if (System.currentTimeMillis() - prefs.telemetriaOkEm in 0 until 600_000) return Result.success() // acabou de enviar
        AppLog.arquivo = File(app.filesDir, "historico.log")
        val repo = ConfigRepo(app, prefs)
        repo.loadCache()
        val cfg = repo.telemetria ?: return Result.success()
        if (!cfg.segundoPlano || !cfg.url.startsWith("https://", ignoreCase = true)) return Result.success()
        var resposta = ""
        val r = Telemetry(app, prefs, repo, askLocation = {}).enviarFechado(cfg, Telemetry.AGENDADO) { resposta = it }
        AppLog.historico("telemetria (segundo plano) → $r")
        val regra = repo.atualizacao.lista
        if (r == "OK" && !prefs.modoLocal && regra.ativo && !regra.somenteConfiguracoes) {
            RespostaTelemetria.listaNova(resposta, prefs, cfg.resposta)?.let { valor ->
                if (buscarListaFechado(prefs, repo)) prefs.respostaTelemetria.atendeu(ItemAvisado.LISTA, valor)
            }
        }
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
