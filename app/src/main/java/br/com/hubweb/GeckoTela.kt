package br.com.hubweb

import android.app.Activity
import android.content.Intent
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType

/** Configurações > Suporte: instalar e remover o motor Gecko e a memória mínima para baixá-lo (só no app padrão). */
@Composable
fun CartaoGecko(prefs: Prefs, repo: ConfigRepo) {
    if (!BuildConfig.GECKO_SEPARADO) return
    val ctx = LocalContext.current
    val regra = repo.atualizacao.gecko
    var remover by remember { mutableStateOf(false) }
    var minimo by remember { mutableStateOf(prefs.geckoEspacoMinimoMb.takeIf { it > 0 }?.toString().orEmpty()) }
    val p = GeckoPacote.progresso
    Cartao("Motor Gecko") {
        // `minimo` entra na conta abaixo: digitar outro valor atualiza o texto na hora.
        val exigido = remember(minimo, regra) { GeckoPacote.espacoNecessario / GeckoPacote.MB }
        Estado(
            if (GeckoPacote.instalado) Nivel.OK else Nivel.NEUTRO, if (GeckoPacote.instalado) "Instalado" else "Não instalado",
            "Versão ${(GeckoPacote.versaoPronta ?: BuildConfig.GECKO_VERSAO).substringBefore('.')}. " +
                if (GeckoPacote.instalado) "Ocupa ${GeckoPacote.ocupa(ctx) / GeckoPacote.MB} MB."
                else "Sem ele, os sistemas abrem no WebView do aparelho. Precisa de $exigido MB livres; há ${GeckoPacote.espacoLivre(ctx) / GeckoPacote.MB} MB.",
        )
        GeckoPacote.mensagem?.let { Nota(it) }
        GeckoPacote.ultimaAbertura(ctx)?.let { Nota(it) }
        when (regra.instalar) {
            true -> Nota("A lista manda manter o Gecko neste aparelho.")
            false -> Nota("A lista não permite o Gecko neste aparelho.")
            null -> Unit
        }
        when {
            p >= 0 -> {
                Nota("Baixando e instalando: $p%")
                LinearProgressIndicator(progress = { p / 100f }, modifier = Modifier.fillMaxWidth())
                Acao("Cancelar") { GeckoPacote.cancelar() }
            }
            GeckoPacote.instalado -> Acao("Remover o Gecko", regra.instalar != true) { remover = true }
            else -> Acao("Baixar e instalar o Gecko (90 MB)", GeckoPacote.compativel && regra.instalar != false) { GeckoPacote.instalar(ctx) }
        }
        OutlinedTextField(
            minimo,
            { t ->
                minimo = t.filter(Char::isDigit).take(6)
                prefs.geckoEspacoMinimoMb = (minimo.toIntOrNull() ?: 0).coerceAtMost(RegraGecko.ESPACO_MAXIMO_MB)
            },
            Modifier.fillMaxWidth(), label = { Text("Memória livre mínima para baixar (MB)") }, singleLine = true,
            supportingText = {
                val vazio = regra.espacoMinimoMb?.let { "vale o da lista ($it MB)" } ?: "só o necessário para instalar"
                Text("O valor daqui vale mais que o da lista. Vazio: $vazio. Um valor menor que o necessário não vale.")
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
    }
    if (remover) Confirmacao(
        "Remover o Gecko?", "Os sistemas passam a abrir no WebView do aparelho. Os logins ficam guardados. O app reinicia se o Gecko estiver em uso.", "Remover",
        onOk = { remover = false; if (GeckoPacote.remover(ctx, MotorGecko.iniciado)) reiniciarProcesso(ctx as? Activity) },
        onCancel = { remover = false },
    )
}

/** O Gecko carregado só sai da memória com o processo. */
internal fun reiniciarProcesso(a: Activity?) {
    val i = a?.packageManager?.getLaunchIntentForPackage(a.packageName)?.component ?: return
    Prefs(a).gravarJa() // o exit descartaria o que ainda não foi para o disco
    a.startActivity(Intent.makeRestartActivityTask(i))
    Runtime.getRuntime().exit(0)
}
