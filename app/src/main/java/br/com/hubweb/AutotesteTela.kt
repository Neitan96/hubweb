package br.com.hubweb

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** Configurações > Suporte: confere bateria, rede, GPS, câmera, lanterna, som, leitor e toque. */
@Composable
internal fun CartaoAutoteste(repo: ConfigRepo, telemetry: Telemetry) {
    val cfg = repo.autoteste ?: return
    val ctx = LocalContext.current
    val teste = remember { Autoteste(ctx) }
    val resultados = remember { mutableStateMapOf<Autoteste.Item, Autoteste.Resultado>() }
    var rodando by remember { mutableStateOf(false) }
    /** O item que espera a pessoa. */
    var agora by remember { mutableStateOf<Autoteste.Item?>(null) }
    var lido by remember { mutableStateOf("") }

    fun proximo() {
        agora = cfg.itens.firstOrNull { !it.sozinho && it !in resultados }
        val erro = when (agora) { Autoteste.Item.LANTERNA -> teste.acender(); Autoteste.Item.SOM -> teste.tocar(); else -> null }
        if (erro != null) { resultados[agora!!] = Autoteste.Resultado(Autoteste.Nota.RUIM, erro); proximo(); return }
        if (agora == null) {
            rodando = false
            val r = cfg.itens.mapNotNull { i -> resultados[i]?.let { i to it } }.toMap()
            AppLog.historico("autoteste → ${Autoteste.resumo(r)}")
            if (cfg.evento) telemetry.sendEvent("autoteste", "", "", "configuracoes", null, null, null, Autoteste.json(r))
        }
    }
    fun responder(bom: Boolean, detalhe: String) {
        val i = agora ?: return
        resultados[i] = Autoteste.Resultado(if (bom) Autoteste.Nota.BOM else Autoteste.Nota.RUIM, detalhe)
        proximo()
    }

    Cartao("Teste do aparelho") {
        cfg.itens.forEach { i ->
            val r = resultados[i]
            if (r != null || rodando) Estado(
                when (r?.nota) { Autoteste.Nota.BOM -> Nivel.OK; Autoteste.Nota.ATENCAO -> Nivel.ATENCAO; Autoteste.Nota.RUIM -> Nivel.ERRO; null -> Nivel.NEUTRO },
                i.titulo, r?.detalhe ?: if (i.sozinho || i == agora) "Conferindo…" else "Na fila",
            )
        }
        when (val i = agora) {
            Autoteste.Item.LANTERNA, Autoteste.Item.SOM -> {
                Text(i.pergunta.orEmpty())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { responder(true, "conferido") }) { Text("Sim") }
                    TextButton(onClick = { responder(false, "a pessoa disse que não") }) { Text("Não") }
                    TextButton(onClick = { if (i == Autoteste.Item.SOM) teste.tocar() else teste.acender() }) { Text("Repetir") }
                }
            }
            Autoteste.Item.LEITOR -> {
                val foco = remember { FocusRequester() }
                LaunchedEffect(Unit) { lido = ""; runCatching { foco.requestFocus() } }
                DisposableEffect(Unit) { Autoteste.leitura = { lido = it }; onDispose { Autoteste.leitura = null } }
                Text("Leia qualquer código com o leitor.")
                OutlinedTextField(lido, { lido = it.take(200) }, Modifier.fillMaxWidth().focusRequester(foco), label = { Text("Código lido") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { responder(true, "leu ${lido.length} caracteres") }, enabled = lido.isNotBlank()) { Text("Leu certo") }
                    TextButton(onClick = { responder(false, "não leu") }) { Text("Não leu") }
                }
            }
            Autoteste.Item.TOQUE -> TesteDeToque { faltam ->
                responder(faltam == 0, if (faltam == 0) "toda a tela responde" else "$faltam de ${LINHAS * COLUNAS} partes sem resposta")
            }
            else -> Unit
        }
        Acao(if (resultados.isEmpty()) "Testar o aparelho" else "Testar de novo", !rodando) {
            resultados.clear()
            rodando = true
            teste.sozinho(cfg.itens, { i, r -> resultados[i] = r }) { proximo() }
        }
    }
}

private const val LINHAS = 10
private const val COLUNAS = 6

/** A tela dividida em partes: cada uma fica verde quando o dedo passa. [fim] recebe quantas faltaram. */
@Composable
private fun TesteDeToque(fim: (Int) -> Unit) {
    val feitas = remember { mutableStateListOf<Int>() }
    var acabou by remember { mutableStateOf(false) }
    fun terminar() { if (!acabou) { acabou = true; fim(LINHAS * COLUNAS - feitas.size) } }
    Dialog(onDismissRequest = ::terminar, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Box(
            Modifier.fillMaxSize().background(Color.White).pointerInput(Unit) {
                awaitEachGesture {
                    fun marcar(p: Offset) {
                        val c = (p.x / size.width * COLUNAS).toInt().coerceIn(0, COLUNAS - 1)
                        val n = (p.y / size.height * LINHAS).toInt().coerceIn(0, LINHAS - 1) * COLUNAS + c
                        if (n !in feitas) feitas += n
                        if (feitas.size == LINHAS * COLUNAS) terminar()
                    }
                    marcar(awaitFirstDown(requireUnconsumed = false).position)
                    do {
                        val e = awaitPointerEvent()
                        e.changes.forEach { if (it.pressed) { marcar(it.position); it.consume() } }
                    } while (e.changes.any { it.pressed })
                }
            },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val s = Size(size.width / COLUNAS, size.height / LINHAS)
                for (i in 0 until LINHAS * COLUNAS) drawRect(
                    if (i in feitas) Color(0xFF66BB6A) else Color(0xFFE0E0E0),
                    Offset(i % COLUNAS * s.width + 1, i / COLUNAS * s.height + 1), Size(s.width - 2, s.height - 2),
                )
            }
            Text("Passe o dedo por toda a tela.\nUse Voltar se alguma parte não ficar verde.", color = Color.Black)
        }
    }
}
