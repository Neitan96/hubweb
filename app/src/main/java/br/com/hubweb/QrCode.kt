package br.com.hubweb

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.journeyapps.barcodescanner.BarcodeEncoder

/** QR Code de [texto]. Não desenha nada se o texto não couber. */
@Composable
fun QrCode(texto: String, descricao: String, tamanho: Dp = 260.dp) {
    val imagem = remember(texto) {
        runCatching {
            val dicas = mapOf(EncodeHintType.CHARACTER_SET to "UTF-8", EncodeHintType.MARGIN to 2)
            BarcodeEncoder().createBitmap(com.google.zxing.MultiFormatWriter().encode(texto, BarcodeFormat.QR_CODE, 700, 700, dicas)).asImageBitmap()
        }.getOrNull()
    }
    if (imagem != null) Image(imagem, descricao, Modifier.size(tamanho)) else Text("O conteúdo não cabe em um QR Code.")
}

@Composable
fun QrCodeDialog(titulo: String, texto: String, nota: String? = null, legivel: String? = null, onFechar: () -> Unit) {
    AlertDialog(
        onDismissRequest = onFechar,
        title = { Text(titulo) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                QrCode(texto, titulo)
                legivel?.let { SelectionContainer { Text(it, style = MaterialTheme.typography.bodyMedium) } }
                nota?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = { TextButton(onClick = onFechar) { Text("Fechar") } },
    )
}
