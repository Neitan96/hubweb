package br.com.hubweb

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.StatFs

/**
 * Condições do aparelho que viram o evento `alerta` (bloco `alertas_servidor` da lista): bateria abaixo do limite (e fora do
 * carregador) e pouco armazenamento livre. Cada alerta sai uma vez e só se repete depois que a condição se normalizou.
 */
object Alertas {
    private var bateriaAlertada = false
    private var armazenamentoAlertado = false

    fun verificar(ctx: Context, cfg: AlertasConfig?) {
        if (cfg == null) { bateriaAlertada = false; armazenamentoAlertado = false; return }
        if (cfg.bateriaPercentual > 0) {
            val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val nivel = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val escala = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            val ligado = (i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
            val pct = if (nivel >= 0 && escala > 0) nivel * 100 / escala else -1
            if (pct in 0..cfg.bateriaPercentual && !ligado) {
                if (!bateriaAlertada) { bateriaAlertada = true; AppLog.alerta("bateria_baixa", "$pct% (limite ${cfg.bateriaPercentual}%)") }
            } else if (ligado || pct >= cfg.bateriaPercentual + 5) {
                bateriaAlertada = false
            }
        }
        if (cfg.armazenamentoMb > 0) {
            val livreMb = runCatching { StatFs(ctx.filesDir.path).availableBytes / (1024 * 1024) }.getOrDefault(-1L)
            if (livreMb in 0 until cfg.armazenamentoMb) {
                if (!armazenamentoAlertado) { armazenamentoAlertado = true; AppLog.alerta("armazenamento_baixo", "$livreMb MB livres (limite ${cfg.armazenamentoMb} MB)") }
            } else if (livreMb >= cfg.armazenamentoMb * 12 / 10) {
                armazenamentoAlertado = false
            }
        }
    }
}
