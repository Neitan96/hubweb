package br.com.hubweb

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Peças usadas pelas telas de Configurações. */
internal enum class Nivel { OK, ATENCAO, ERRO, NEUTRO }

@Composable
internal fun Cartao(titulo: String, conteudo: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(titulo, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            conteudo()
        }
    }
}

@Composable
internal fun Nota(texto: String, erro: Boolean = false) {
    Text(
        texto, style = MaterialTheme.typography.bodySmall,
        color = if (erro) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Uma linha de estado: bolinha da cor do nível, o assunto e o que está acontecendo. */
@Composable
internal fun Estado(nivel: Nivel, assunto: String, detalhe: String) {
    val cor = when (nivel) {
        Nivel.OK -> Color(0xFF2E7D32)
        Nivel.ATENCAO -> Color(0xFFB26A00)
        Nivel.ERRO -> MaterialTheme.colorScheme.error
        Nivel.NEUTRO -> MaterialTheme.colorScheme.outline
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(12.dp).background(cor, CircleShape))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(assunto, style = MaterialTheme.typography.bodyLarge)
            Nota(detalhe)
        }
    }
}

@Composable
internal fun Chave(titulo: String, detalhe: String, ligada: Boolean, habilitada: Boolean, aoMudar: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(titulo)
            Nota(detalhe)
        }
        Switch(checked = ligada, onCheckedChange = aoMudar, enabled = habilitada)
    }
}

@Composable
internal fun Acao(texto: String, habilitada: Boolean = true, aoClicar: () -> Unit) {
    OutlinedButton(onClick = aoClicar, Modifier.fillMaxWidth(), enabled = habilitada) { Text(texto) }
}

@Composable
internal fun Confirmacao(titulo: String, texto: String, ok: String, onOk: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(titulo) },
        text = { Text(texto) },
        confirmButton = { TextButton(onClick = onOk) { Text(ok) } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancelar") } },
    )
}

/** Janela com texto longo (histórico, telemetria), com botão de copiar. */
@Composable
internal fun TextoLongo(titulo: String, texto: String, onFechar: () -> Unit) {
    val area = LocalClipboardManager.current
    AlertDialog(
        onDismissRequest = onFechar,
        title = { Text(titulo) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(texto, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
            }
        },
        confirmButton = { TextButton(onClick = onFechar) { Text("Fechar") } },
        dismissButton = { TextButton(onClick = { area.setText(AnnotatedString(texto)) }) { Text("Copiar") } },
    )
}

internal fun quando(ms: Long) = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date(ms))

/** Conteúdo de janela que rola quando não cabe. */
@Composable
internal fun Modifier.rolavel(): Modifier = verticalScroll(rememberScrollState())
