package br.com.hubweb

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Arquivos da aba "Documentação", na ordem do índice do README. */
internal val TOPICOS = listOf(
    "Início" to "README.md",
    "Visão geral" to "docs/0. visao-geral.md",
    "A lista" to "docs/1. lista.md",
    "Sistemas" to "docs/2. sistemas.md",
    "Aparência" to "docs/3. aparencia.md",
    "Usuário" to "docs/4. usuario.md",
    "Segurança" to "docs/5. seguranca.md",
    "Atualização" to "docs/6. atualizacao.md",
    "Comandos" to "docs/7. comandos.md",
    "Telemetria" to "docs/8. telemetria.md",
    "Chaves" to "docs/9. chaves.md",
    "Gerência" to "docs/10. gerencia.md",
    "Desenvolvimento" to "docs/11. desenvolvimento.md",
)

/**
 * Documentação e exemplos de JSON dentro do app (Configurações). Os textos vêm dos assets (`README.md`, `docs/` e os
 * exemplos), copiados do projeto no build, então a documentação do app é sempre a mesma do repositório.
 */
@Composable
fun DocsDialog(initialTab: Int, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var tab by remember { mutableStateOf(initialTab) }
    var copied by remember { mutableStateOf(false) }
    var topico by remember { mutableStateOf(0) }
    val texto = remember(topico) { readAsset(ctx, TOPICOS[topico].second) }
    val example = remember { readAsset(ctx, "exemplo-apps.json") }
    val exemploMinimo = remember { readAsset(ctx, "exemplo-minimo.json") }
    val exemploDicas = remember { readAsset(ctx, "exemplo-dicas.json") }
    val comentado = remember { readAsset(ctx, "exemplo-apps-comentado.json") }
    val dicasComentado = remember { readAsset(ctx, "exemplo-dicas-comentado.json") }
    val blocks = remember(texto) { parseMarkdown(texto) }
    val clipboard = LocalClipboardManager.current
    val vScroll = rememberScrollState()
    val hScroll = rememberScrollState()

    JanelaCheia(onClose) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // As abas rolam na horizontal, para caberem em telas estreitas.
                    Row(
                        Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf("Documentação", "Exemplo de JSON", "Exemplo mínimo", "Exemplo de dicas", "JSON comentado", "Dicas comentado").forEachIndexed { i, nome ->
                            if (tab == i) Button(onClick = { tab = i }) { Text(nome) }
                            else OutlinedButton(onClick = { tab = i }) { Text(nome) }
                        }
                    }
                    TextButton(onClick = onClose) { Text("Fechar") }
                }
                HorizontalDivider()
                if (tab == 0) {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TOPICOS.forEachIndexed { i, (nome, _) ->
                            if (topico == i) Button(onClick = {}) { Text(nome) }
                            else TextButton(onClick = { topico = i }) { Text(nome) }
                        }
                    }
                    // Cada tópico começa do alto.
                    key(topico) {
                        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
                            items(blocks) { MdView(it) }
                        }
                    }
                } else {
                    val jsonAtual = when (tab) { 1 -> example; 2 -> exemploMinimo; 3 -> exemploDicas; 4 -> comentado; else -> dicasComentado }
                    Column(Modifier.fillMaxSize().padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(onClick = { clipboard.setText(AnnotatedString(jsonAtual)); copied = true }) {
                                Text("Copiar JSON")
                            }
                            if (copied) Text("  Copiado!", style = MaterialTheme.typography.bodySmall)
                        }
                        Spacer(Modifier.height(8.dp))
                        Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(vScroll).horizontalScroll(hScroll)) {
                            SelectionContainer {
                                Text(jsonAtual, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

internal fun readAsset(ctx: Context, name: String): String =
    try {
        ctx.assets.open(name).bufferedReader().use { it.readText() }
    } catch (e: Exception) {
        "Não foi possível carregar $name."
    }

// ---------------------------------------------------------------- mini renderizador de Markdown

private sealed interface Md
private class MdHeading(val level: Int, val text: String) : Md
private class MdPara(val text: String) : Md
private class MdBullet(val text: String, val indent: Int) : Md
private class MdCode(val text: String) : Md
private class MdRow(val text: String) : Md
private class MdImage(val alt: String, val arquivo: String) : Md

/** Só o que a documentação usa: títulos, parágrafos, listas, imagens, blocos de código e tabelas (cada linha vira um item). */
private fun parseMarkdown(src: String): List<Md> {
    val out = ArrayList<Md>()
    val code = StringBuilder()
    var inCode = false
    val sep = Regex("^:?-{2,}:?$")
    val numbered = Regex("^\\s*\\d+\\.\\s+")
    for (raw in src.lines()) {
        val line = raw.trimEnd()
        if (line.trimStart().startsWith("```")) {
            if (inCode) {
                out += MdCode(code.toString().trimEnd())
                code.clear()
            }
            inCode = !inCode
            continue
        }
        if (inCode) {
            code.appendLine(line)
            continue
        }
        val t = line.trimStart()
        when {
            line.isBlank() -> {}
            line.startsWith("#") -> {
                val n = line.takeWhile { it == '#' }.length
                out += MdHeading(n, line.drop(n).trim())
            }
            line.startsWith("|") -> {
                // `\|` é uma barra dentro da célula, não separador de coluna.
                val cells = line.trim().trim('|').split(Regex("""(?<!\\)\|""")).map { it.trim().replace("\\|", "|") }
                if (!cells.all { it.isEmpty() || sep.matches(it) }) out += MdRow(cells.filter { it.isNotEmpty() }.joinToString("  —  "))
            }
            t.startsWith("![") -> IMAGEM.find(t)?.let {
                // O caminho é relativo ao arquivo; todas as imagens ficam em docs/imagens.
                out += MdImage(it.groupValues[1], "docs/imagens/" + it.groupValues[2].substringAfterLast('/'))
            }
            t.startsWith("- ") -> out += MdBullet(t.drop(2), (line.length - t.length) / 2)
            numbered.containsMatchIn(line) -> out += MdBullet(t, (line.length - t.length) / 2)
            else -> out += MdPara(line.trim())
        }
    }
    return out
}

/** `**negrito**` e `código` dentro de uma linha; de um link fica só o texto. */
private fun inline(linha: String): AnnotatedString = buildAnnotatedString {
    val text = linha.replace(LINK, "$1")
    var i = 0
    while (i < text.length) {
        if (text.startsWith("**", i)) {
            val e = text.indexOf("**", i + 2)
            if (e > 0) {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(text.substring(i + 2, e)) }
                i = e + 2
                continue
            }
        }
        if (text[i] == '`') {
            val e = text.indexOf('`', i + 1)
            if (e > 0) {
                withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = Color(0x14000000))) {
                    append(text.substring(i + 1, e))
                }
                i = e + 1
                continue
            }
        }
        append(text[i])
        i++
    }
}

private val IMAGEM = Regex("""!\[([^\]]*)]\(([^)\s]+)\)""")
private val LINK = Regex("""\[([^\]\[]+)]\(([^)\s]+)\)""")

@Composable
private fun MdView(b: Md) {
    when (b) {
        is MdHeading -> Text(
            inline(b.text),
            Modifier.padding(top = if (b.level <= 2) 20.dp else 12.dp, bottom = 4.dp),
            style = when (b.level) {
                1 -> MaterialTheme.typography.headlineSmall
                2 -> MaterialTheme.typography.titleLarge
                else -> MaterialTheme.typography.titleMedium
            },
            fontWeight = FontWeight.Bold,
        )
        is MdPara -> Text(inline(b.text), Modifier.padding(vertical = 3.dp), style = MaterialTheme.typography.bodyMedium)
        is MdBullet -> Text(
            inline("• " + b.text),
            Modifier.padding(start = (12 + b.indent * 12).dp, top = 2.dp, bottom = 2.dp),
            style = MaterialTheme.typography.bodyMedium,
        )
        is MdRow -> Text(
            inline(b.text),
            Modifier.fillMaxWidth().padding(start = 8.dp, top = 3.dp, bottom = 3.dp),
            style = MaterialTheme.typography.bodySmall,
        )
        is MdImage -> {
            val ctx = LocalContext.current
            val figura = remember(b.arquivo) {
                runCatching { ctx.assets.open(b.arquivo).use { BitmapFactory.decodeStream(it) }?.asImageBitmap() }.getOrNull()
            }
            // Larga de propósito: num celular, rola para os lados em vez de encolher até não dar para ler.
            if (figura == null) Text(b.alt, style = MaterialTheme.typography.bodySmall)
            else Box(Modifier.fillMaxWidth().padding(vertical = 8.dp).horizontalScroll(rememberScrollState())) {
                Image(figura, b.alt, Modifier.width(860.dp), contentScale = ContentScale.FillWidth)
            }
        }
        is MdCode -> Box(
            Modifier.fillMaxWidth().padding(vertical = 6.dp)
                .background(Color(0x12000000), RoundedCornerShape(6.dp))
                .horizontalScroll(rememberScrollState())
                .padding(8.dp),
        ) {
            SelectionContainer { Text(b.text, fontFamily = FontFamily.Monospace, fontSize = 11.sp) }
        }
    }
}
