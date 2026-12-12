package br.com.hubweb

import androidx.compose.foundation.Image
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Email
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.BarcodeEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

/** A tela do chat; o aviso de mensagem nova é a [ConversaFaixa]. [meuNome] assina as respostas. */
@Composable
fun ConversaTela(conversa: Conversa, meuNome: String) {
    val cfg = conversa.config ?: return
    if (conversa.aberta) Chat(conversa, cfg, meuNome)
}

/**
 * Mensagem nova: faixa no topo, por cima do sistema aberto. Não é uma janela e nada nela aceita foco, para a leitura do
 * leitor de códigos (e o Enter dele) continuar indo para o sistema. Tocar na faixa abre o chat.
 */
@Composable
fun ConversaFaixa(conversa: Conversa, meuNome: String, modifier: Modifier = Modifier) {
    val cfg = conversa.config ?: return
    val m = conversa.aviso ?: return
    if (conversa.aberta) return
    Surface(
        modifier = modifier.fillMaxWidth().padding(8.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        shadowElevation = 6.dp,
    ) {
        Column(Modifier.padding(start = 16.dp, end = 4.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).semFoco().clickable { conversa.abrir() }.padding(vertical = 8.dp)) {
                    Text(
                        "Mensagem de ${m.de}" + if (conversa.naoLidas > 1) " (${conversa.naoLidas} novas)" else "",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(m.texto, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { conversa.dispensarAviso() }, modifier = Modifier.semFoco()) { Icon(Icons.Default.Close, "Fechar") }
            }
            Rapidas(cfg) { conversa.responder(meuNome, it) }
        }
    }
}

private fun Modifier.semFoco() = focusProperties { canFocus = false }

/** Envelope com o número de não lidas, para o topo do hub e as barras dos sistemas; some se o chat estiver desligado. */
@Composable
fun BotaoConversa() {
    val conversa = Conversa.atual ?: return
    if (conversa.config == null) return
    IconButton(onClick = { conversa.abrir() }, modifier = Modifier.semFoco()) {
        BadgedBox(badge = { if (conversa.naoLidas > 0) Badge { Text(conversa.naoLidas.toString()) } }) {
            Icon(Icons.Default.Email, "Conversa")
        }
    }
}

/** Ícone flutuante do chat, com o número de não lidas. */
@Composable
fun ConversaFab(prefs: Prefs, conversa: Conversa, slot: Int, userLocked: Boolean) {
    val cfg = conversa.config ?: return
    FloatingButton(
        prefs, "chat", slot, onClick = { conversa.abrir() },
        travado = cfg.flutuanteTravado, posicao = cfg.flutuantePosicao, userLocked = userLocked,
    ) {
        BadgedBox(badge = { if (conversa.naoLidas > 0) Badge { Text(conversa.naoLidas.toString()) } }) {
            Icon(Icons.Default.Email, "Conversa", tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
    }
}

@Composable
private fun Rapidas(cfg: ConversaConfig, aoEscolher: (String) -> Unit) {
    if (cfg.respostasRapidas.isEmpty()) return
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        cfg.respostasRapidas.forEach { r -> OutlinedButton(onClick = { aoEscolher(r) }, modifier = Modifier.semFoco()) { Text(r) } }
    }
}

@Composable
private fun Chat(conversa: Conversa, cfg: ConversaConfig, meuNome: String) {
    var texto by remember { mutableStateOf("") }
    var presentes by remember { mutableStateOf(emptyList<String>()) }
    var endereco by remember { mutableStateOf(conversa.endereco()) }
    var verQr by remember { mutableStateOf(false) }
    val lista = rememberLazyListState()
    LaunchedEffect(Unit) {
        while (true) {
            presentes = conversa.presentes()
            endereco = conversa.endereco()
            delay(3000)
        }
    }
    LaunchedEffect(conversa.mensagens.size) {
        if (conversa.mensagens.isNotEmpty()) lista.scrollToItem(conversa.mensagens.size - 1)
    }
    fun enviar() {
        conversa.responder(meuNome, texto)
        texto = ""
    }
    Dialog(onDismissRequest = { conversa.fechar() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize().imePadding()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(cfg.titulo, style = MaterialTheme.typography.titleLarge)
                        conversa.erro?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                        if (cfg.senhaSha256 != null && conversa.erro == null) {
                            Text(endereco?.let { "Abrir no navegador: $it" } ?: "Sem rede.", style = MaterialTheme.typography.bodySmall)
                        }
                        conversa.estadoServidor?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        Text(
                            if (presentes.isEmpty()) "Ninguém conectado" else "Conectado: ${presentes.joinToString(", ")}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    IconButton(onClick = { conversa.fechar() }) { Icon(Icons.Default.Close, "Fechar") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (endereco != null && conversa.erro == null) TextButton(onClick = { verQr = true }) { Text("Mostrar QR Code") }
                    if (conversa.mensagens.isNotEmpty()) TextButton(onClick = { conversa.apagar() }) { Text("Apagar conversa") }
                }
                if (cfg.chamados.isNotEmpty()) {
                    Text(
                        if (presentes.isEmpty()) "Chamar (ninguém conectado: quem entrar primeiro verá)" else "Chamar",
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        cfg.chamados.forEach { c -> Button(onClick = { conversa.responder(meuNome, c, chamado = true) }) { Text(c) } }
                    }
                }
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = lista, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(conversa.mensagens, key = { it.n }) { m ->
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = if (m.doColetor) Alignment.End else Alignment.Start) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (m.doColetor) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                            ) {
                                Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                    Text("${m.de} · ${SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(m.hora))}", style = MaterialTheme.typography.labelSmall)
                                    Text(m.texto)
                                }
                            }
                        }
                    }
                }
                Rapidas(cfg) { conversa.responder(meuNome, it) }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        texto, { texto = it.take(ConversaCore.MAXIMO_TEXTO) }, Modifier.weight(1f),
                        label = { Text("Mensagem") }, maxLines = 4,
                    )
                    Button(onClick = { enviar() }, enabled = texto.isNotBlank()) { Text("Enviar") }
                }
            }
        }
    }
    val url = endereco
    if (verQr && url != null) {
        val imagem = remember(url) {
            runCatching { BarcodeEncoder().encodeBitmap(url, BarcodeFormat.QR_CODE, 500, 500).asImageBitmap() }.getOrNull()
        }
        AlertDialog(
            onDismissRequest = { verQr = false },
            title = { Text(url) },
            text = { imagem?.let { Image(it, "QR Code do endereço", Modifier.size(260.dp)) } },
            confirmButton = { TextButton(onClick = { verQr = false }) { Text("Fechar") } },
        )
    }
}
