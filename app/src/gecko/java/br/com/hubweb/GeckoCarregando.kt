package br.com.hubweb

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** No lugar da tela branca, enquanto a primeira página do sistema não aparece. */
@Composable
internal fun GeckoCarregando(sistema: String, etapa: GeckoAbertura.Etapa) {
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator()
        Text("Abrindo $sistema", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(etapa.texto, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
    }
}

/** O processo da página caiu várias vezes seguidas: quem decide tentar de novo é o usuário. */
@Composable
internal fun GeckoCaiu(sistema: String, onAbrir: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("$sistema fechou sozinho", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text("Isso aconteceu mais de uma vez. Pode ser falta de memória no aparelho.", style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        Button(onClick = onAbrir) { Text("Abrir de novo") }
    }
}
