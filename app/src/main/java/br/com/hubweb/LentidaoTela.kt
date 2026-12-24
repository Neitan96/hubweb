package br.com.hubweb

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/** Resumo da lentidão desde que o app abriu. Só aparece com `monitoramento.lentidao` na lista. */
@Composable
fun CartaoLentidao() {
    if (Lentidao.sessao() == null) return
    var linhas by remember { mutableStateOf(Lentidao.linhas()) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(5_000); linhas = Lentidao.linhas() } }
    Cartao("Lentidão") {
        Text("Desde que o app abriu. O que passa do limite da lista também fica no histórico.", style = MaterialTheme.typography.bodySmall)
        if (linhas.isEmpty()) Text("Nada medido ainda.", style = MaterialTheme.typography.bodyMedium)
        linhas.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
    }
}
