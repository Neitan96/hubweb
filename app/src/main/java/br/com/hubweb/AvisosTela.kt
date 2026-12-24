package br.com.hubweb

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay

/** O que os comandos `mensagem`, `localizar` e `bloquearTela` põem na tela, por cima de qualquer coisa. */
class AvisosTela {
    class Mensagem(val id: String, val titulo: String, val texto: String, val segundos: Int, val aoFechar: (String) -> Unit)

    /** Na ordem de chegada: a segunda aparece quando a primeira é lida. */
    val mensagens = mutableStateListOf<Mensagem>()
    /** Mensagem da tela bloqueada; null = livre. */
    var bloqueio by mutableStateOf<String?>(null); private set
    /** Até quando o aparelho chama atenção (`localizar`), em `System.currentTimeMillis()`. */
    var localizando by mutableStateOf(0L); private set

    fun mostrar(c: Comando, aoFechar: (String) -> Unit) {
        if (mensagens.size >= 10) mensagens.removeAt(0).aoFechar("não lida: muitas mensagens na fila")
        mensagens.add(Mensagem(c.id, c.titulo.ifEmpty { "Mensagem da administração" }, c.texto, c.segundos, aoFechar))
    }

    fun fechar(m: Mensagem, como: String) { if (mensagens.remove(m)) m.aoFechar(como) }

    /** Comando `fecharAvisos`: a mensagem da vez e o `localizar`; true se havia algo. */
    fun fecharTudo(): Boolean {
        val havia = mensagens.isNotEmpty() || localizando > System.currentTimeMillis()
        mensagens.toList().forEach { fechar(it, "fechada pela administração") }
        pararDeLocalizar()
        return havia
    }

    /** A tela pisca, ou só mostra onde tocar para parar. */
    var piscar = true; private set
    private var aoPararDeLocalizar: () -> Unit = {}

    fun localizar(segundos: Int, piscar: Boolean, aoParar: () -> Unit) {
        this.piscar = piscar
        aoPararDeLocalizar = aoParar
        localizando = System.currentTimeMillis() + segundos * 1000L
    }

    fun pararDeLocalizar() {
        localizando = 0
        aoPararDeLocalizar.also { aoPararDeLocalizar = {} }()
    }

    fun bloquear(texto: String?) { bloqueio = texto?.ifEmpty { null } }
}

@Composable
fun AvisosNaTela(ctx: Context, avisos: AvisosTela, acesso: AcessoConfiguracoes, aoDesbloquear: () -> Unit) {
    avisos.mensagens.firstOrNull()?.let { m ->
        LaunchedEffect(m) { if (m.segundos > 0) { delay(m.segundos * 1000L); avisos.fechar(m, "fechou sem ser lida") } }
        AlertDialog(
            onDismissRequest = {}, // só o botão confirma a leitura
            title = { Text(m.titulo) },
            text = { Text(m.texto, Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) },
            confirmButton = { Button(onClick = { avisos.fechar(m, "lida") }) { Text("Li") } },
        )
    }
    val texto = avisos.bloqueio
    if (texto != null) {
        var pedir by remember { mutableStateOf(false) }
        Dialog(onDismissRequest = {}, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = false, dismissOnClickOutside = false)) {
            BackHandler {}
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.padding(24.dp), Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                    Text(texto, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                    // Sem rede não há como desbloquear pelo painel: a senha das Configurações também serve.
                    if (acesso.pede) OutlinedButton(onClick = { pedir = true }) { Text("Desbloquear com a senha") }
                }
            }
        }
        if (pedir) AcessoDialog(acesso, "Desbloquear", onOk = { pedir = false; aoDesbloquear() }, onDismiss = { pedir = false })
    }
    val ate = avisos.localizando
    if (ate > System.currentTimeMillis()) { // o som, a vibração e a lanterna ficam com [Sinais]
        var aceso by remember { mutableStateOf(false) }
        LaunchedEffect(ate) {
            while (System.currentTimeMillis() < ate) {
                aceso = avisos.piscar && !aceso
                delay(400)
            }
            avisos.pararDeLocalizar()
        }
        Dialog(onDismissRequest = { avisos.pararDeLocalizar() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize().background(if (aceso) Color.Yellow else Color.Red).clickable { avisos.pararDeLocalizar() }, Alignment.Center) {
                Text("Estou aqui!\nToque para parar", color = if (aceso) Color.Black else Color.White, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
            }
        }
    }
}

/** Aviso de que há alguém na gerência (`gerencia.avisarNaTela`). */
@Composable
fun FaixaGerencia(texto: String?, modifier: Modifier = Modifier) {
    if (texto == null) return
    Surface(modifier.padding(4.dp), shape = RoundedCornerShape(12.dp), color = Color(0xCC7A1F1F), contentColor = Color.White) {
        Text(texto, Modifier.padding(horizontal = 10.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall)
    }
}

@Suppress("DEPRECATION")
fun vibrar(ctx: Context, ms: Long) {
    runCatching {
        val v = ctx.getSystemService(android.os.Vibrator::class.java)
        v.vibrate(android.os.VibrationEffect.createOneShot(ms, android.os.VibrationEffect.DEFAULT_AMPLITUDE))
    }
}
