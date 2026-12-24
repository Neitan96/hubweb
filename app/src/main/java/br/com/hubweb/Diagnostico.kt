package br.com.hubweb

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.StatFs
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Texto do diagnóstico: o que o suporte precisa saber do aparelho sem ir até ele. */
private fun relatorio(ctx: Context, repo: ConfigRepo, telemetry: Telemetry, updater: AppUpdater): String {
    val fmt = { ms: Long -> if (ms > 0) SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault()).format(Date(ms)) else "nunca" }
    val bat = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    val nivel = bat?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val escala = bat?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
    val ligado = (bat?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
    val livreMb = runCatching { StatFs(ctx.filesDir.path).availableBytes / (1024 * 1024) }.getOrDefault(-1L)
    val wv = Motor.versaoWebView(ctx).ifEmpty { "não identificada" }
    val prefs = Prefs(ctx)
    return buildString {
        appendLine("APARELHO")
        appendLine("Nome no Android: ${DeviceInfo.name(ctx)}")
        DeviceInfo.nomeApp(ctx)?.let { appendLine("Nome no app: $it") }
        appendLine("Modelo: ${DeviceInfo.model()} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        appendLine("Serial do HubWeb: ${DeviceInfo.serial(ctx)}")
        appendLine("ID Android: ${DeviceInfo.androidId(ctx)}")
        appendLine("Bateria: ${if (nivel >= 0) "${nivel * 100 / escala}%" else "?"}${if (ligado) " (carregando)" else ""}")
        appendLine("RAM: ${repo.ramMb} MB · armazenamento livre: ${if (livreMb >= 0) "$livreMb MB" else "?"}")
        appendLine()
        appendLine("APP")
        appendLine("Versão: ${updater.versaoInstalada} (código ${updater.codigoInstalado})")
        appendLine("WebView: $wv (mínimo para o motor auto: ${Motor.MINIMO_PADRAO})")
        appendLine("Gecko: ${GeckoPacote.versaoPronta?.let { "$it (${if (BuildConfig.GECKO) "embutido" else "baixado"})" } ?: if (GeckoPacote.compativel) "não instalado" else "não funciona neste aparelho (não é arm64)"}")
        appendLine("Atualização: ${updater.resumo()}")
        appendLine()
        appendLine("LISTA")
        appendLine("URL: ${prefs.configUrl.substringAfter("://").substringBefore('/').ifEmpty { "(não definida)" }}")
        appendLine("Última aplicada: ${fmt(repo.lastUpdate)}${repo.versaoLista?.let { " · versão $it" } ?: ""}")
        appendLine("Erro: ${repo.error ?: "nenhum"}")
        appendLine("Assinatura: ${if (prefs.chaveLista.isNotEmpty()) "exigida" else "não exigida"}")
        appendLine("Sistemas disponíveis agora: ${repo.items.size}")
        appendLine("Estado: ${repo.motivoBloqueio?.let { "BLOQUEADO ($it)" } ?: "em uso"}")
        appendLine("Telemetria: ${telemetry.status ?: "sem envio ainda"}")
        appendLine()
        Lentidao.linhas().takeIf { it.isNotEmpty() }?.let { l -> appendLine("LENTIDÃO (desde que o app abriu)"); l.forEach { appendLine(it) }; appendLine() }
        appendLine("HISTÓRICO DO APARELHO (eventos, erros, alertas e comandos; os 40 últimos)")
        val h = AppLog.lerHistorico(40)
        if (h.isEmpty()) appendLine("(vazio)") else h.forEach { appendLine(it) }
    }
}

/** Diagnóstico do aparelho + teste do leitor de código (o que o leitor digita no campo aparece abaixo dele). */
@Composable
fun DiagnosticoDialog(repo: ConfigRepo, telemetry: Telemetry, updater: AppUpdater, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val texto = remember { relatorio(ctx, repo, telemetry, updater) }
    var teste by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Diagnóstico") },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                Text(texto, style = MaterialTheme.typography.bodySmall)
                Text("TESTE DO LEITOR DE CÓDIGO", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
                Text("Toque no campo e leia um código: o que o leitor digitar deve aparecer aqui.", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(teste, { teste = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Código lido") })
                if (teste.isNotEmpty()) Text("${teste.length} caractere(s)", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fechar") } },
    )
}
