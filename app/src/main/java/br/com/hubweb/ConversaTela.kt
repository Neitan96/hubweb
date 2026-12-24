package br.com.hubweb

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

/** A tela do chat; o aviso de mensagem nova é a [ConversaFaixa]. [meuNome] assina as respostas. */
@Composable
fun ConversaTela(conversa: Conversa, meuNome: String) {
    val cfg = conversa.config ?: return
    if (!conversa.aberta) return
    val canal = conversa.canal
    JanelaCheia({ if (canal != null && conversa.canais.size > 1) conversa.voltarAosCanais() else conversa.fechar() }) {
        when {
            canal == null -> Canais(conversa, cfg)
            canal.config.senhaAppSha256 != null && !canal.liberado -> SenhaDoCanal(conversa, canal)
            else -> Chat(conversa, cfg, canal, meuNome)
        }
    }
}

internal fun cor(c: Int) = Color(0xff000000 or c.toLong())

@Composable
private fun paletaDe(a: AparenciaPagina): Paleta = a.paleta(a.tema == "escuro" || (a.tema == "auto" && isSystemInDarkTheme()))

internal fun Modifier.semFoco() = focusProperties { canFocus = false }

/** Envelope com o número de não lidas, para o topo do hub (nas barras dos sistemas: [botaoConversa]); some se o chat estiver desligado. */
@Composable
fun BotaoConversa() {
    botaoConversa()?.let { BotaoNaBarra(it) }
}

/** Ícone flutuante do chat, com o número de não lidas. */
@Composable
fun ConversaFab(prefs: Prefs, conversa: Conversa, slot: Int, userLocked: Boolean) {
    val cfg = conversa.config ?: return
    FloatingButton(
        prefs, "chat", slot, onClick = { conversa.abrir() },
        travado = cfg.flutuanteTravado, posicao = cfg.flutuantePosicao, userLocked = userLocked,
    ) {
        // "99+" é largo: o conjunto vai para a esquerda para caber no círculo.
        BadgedBox(modifier = Modifier.offset(x = if (conversa.naoLidas > 99) (-5).dp else 0.dp), badge = { if (conversa.naoLidas > 0) Badge { Text(Barra.contagem(conversa.naoLidas)) } }) {
            Icon(Icons.Default.Email, "Conversa", tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
    }
}

@Composable
internal fun Rapidas(textos: List<String>, corTexto: Color?, aoEscolher: (String) -> Unit) {
    if (textos.isEmpty()) return
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        textos.forEach { r ->
            OutlinedButton(
                onClick = { aoEscolher(r) }, modifier = Modifier.semFoco(),
                colors = if (corTexto == null) ButtonDefaults.outlinedButtonColors() else ButtonDefaults.outlinedButtonColors(contentColor = corTexto),
            ) { Text(r) }
        }
    }
}

/** Topo de uma linha: voltar, logo, nome, estado e o que vier à direita. */
@Composable
private fun Topo(titulo: String, logo: String?, p: Paleta, aoVoltar: (() -> Unit)?, estado: Boolean?, acoes: @Composable () -> Unit) {
    val texto = cor(p.topoTexto)
    Row(Modifier.fillMaxWidth().background(cor(p.topo)).heightIn(min = 48.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (aoVoltar != null) IconButton(onClick = aoVoltar) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar aos canais", tint = texto) }
        rememberImagem(logo)?.let { Image(it, null, Modifier.padding(start = 8.dp).size(28.dp), contentScale = ContentScale.Fit) }
        Text(titulo, Modifier.weight(1f).padding(horizontal = 8.dp), color = texto, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (estado != null) Text(
            if (estado) "● conectado" else "● sem conexão", color = texto, maxLines = 1, style = MaterialTheme.typography.labelSmall,
        )
        acoes()
    }
}

@Composable
private fun Canais(conversa: Conversa, cfg: ConversaConfig) {
    val p = paletaDe(cfg.aparencia)
    Surface(Modifier.fillMaxSize(), color = cor(p.fundo), contentColor = cor(p.texto)) {
        Column {
            Topo(cfg.aparencia.titulo ?: cfg.titulo, cfg.aparencia.logo, p, null, null) {
                IconButton(onClick = { conversa.fechar() }) { Icon(Icons.Default.Close, "Fechar", tint = cor(p.topoTexto)) }
            }
            conversa.erro?.let { Text(it, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.error) }
            LazyColumn {
                items(conversa.canais, key = { it.config.id }) { c ->
                    Row(
                        Modifier.fillMaxWidth().clickable { conversa.abrir(c) }.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        val img = rememberImagem(c.config.aparencia.logo)
                        if (img != null) Image(img, null, Modifier.size(32.dp), contentScale = ContentScale.Fit) else Icon(Icons.Default.Email, null, Modifier.size(24.dp))
                        Column(Modifier.weight(1f)) {
                            Text(c.config.nome, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                if (c.config.senhaAppSha256 != null) "Pede senha" else c.mensagens.lastOrNull()?.let { "${it.de}: ${it.texto}" } ?: "Sem mensagens",
                                style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (c.naoLidas > 0) Badge { Text(Barra.contagem(c.naoLidas)) }
                        Box(Modifier.size(8.dp).background(if (conversa.conectado(c)) Color(0xFF2E9E5B) else Color(0xFF9AA0A6), CircleShape))
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun SenhaDoCanal(conversa: Conversa, c: Canal) {
    var senha by remember(c) { mutableStateOf("") }
    var erro by remember(c) { mutableStateOf<String?>(null) }
    val p = paletaDe(c.config.aparencia)
    Surface(Modifier.fillMaxSize(), color = cor(p.fundo), contentColor = cor(p.texto)) {
        Column {
            Topo(c.config.nome, c.config.aparencia.logo, p, if (conversa.canais.size > 1) conversa::voltarAosCanais else null, null) {
                IconButton(onClick = { conversa.fechar() }) { Icon(Icons.Default.Close, "Fechar", tint = cor(p.topoTexto)) }
            }
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                c.config.aparencia.textoEntrada?.let { Text(it) }
                OutlinedTextField(
                    senha, { senha = it.take(100); erro = null }, Modifier.fillMaxWidth(), label = { Text("Senha do canal") }, singleLine = true,
                    isError = erro != null, supportingText = erro?.let { e -> { Text(e) } }, colors = campo(p),
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                Button(onClick = { erro = conversa.entrar(c, senha); if (erro == null) conversa.lido(c) else senha = "" }, enabled = senha.isNotEmpty(), colors = botao(p)) { Text("Abrir") }
            }
        }
    }
}

@Composable
private fun botao(p: Paleta) = ButtonDefaults.buttonColors(containerColor = cor(p.botao), contentColor = cor(p.botaoTexto))

@Composable
private fun campo(p: Paleta) = cor(p.texto).let { t ->
    OutlinedTextFieldDefaults.colors(
        focusedTextColor = t, unfocusedTextColor = t, focusedLabelColor = t, unfocusedLabelColor = t, cursorColor = t,
        focusedPlaceholderColor = t, unfocusedPlaceholderColor = t.copy(alpha = .7f), focusedBorderColor = t, unfocusedBorderColor = t.copy(alpha = .5f),
        focusedContainerColor = cor(p.fundo), unfocusedContainerColor = cor(p.fundo),
    )
}

@Composable
private fun Chat(conversa: Conversa, cfg: ConversaConfig, canal: Canal, meuNome: String) {
    val c = canal.config
    var texto by remember(canal) { mutableStateOf("") }
    var presentes by remember(canal) { mutableStateOf(emptyList<String>()) }
    var endereco by remember(canal) { mutableStateOf(conversa.endereco(canal)) }
    var verQr by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var botoes by remember { mutableStateOf(false) }
    val lista = rememberLazyListState()
    val tela = cfg.tela
    val p = paletaDe(c.aparencia)
    LaunchedEffect(canal) {
        while (true) {
            presentes = conversa.presentes(canal)
            endereco = conversa.endereco(canal)
            delay(3000)
        }
    }
    LaunchedEffect(canal, canal.mensagens.lastOrNull()?.n) {
        if (canal.mensagens.isNotEmpty()) lista.scrollToItem(canal.mensagens.size - 1)
        conversa.lido(canal)
    }
    fun enviar() {
        conversa.responder(canal, meuNome, texto)
        texto = ""
    }
    Surface(Modifier.fillMaxSize(), color = cor(p.fundo), contentColor = cor(p.texto)) {
        Column {
            Topo(c.nome, c.aparencia.logo, p, if (conversa.canais.size > 1) conversa::voltarAosCanais else null, conversa.conectado(canal)) {
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Mais opções", tint = cor(p.topoTexto)) }
                    DropdownMenu(menu, { menu = false }) {
                        if (tela.mostrarEndereco && c.local) DropdownMenuItem(
                            text = { Text(endereco?.let { "Abrir no navegador:\n$it" } ?: "Sem rede") }, onClick = { menu = false }, enabled = false,
                        )
                        if (tela.mostrarQr && endereco != null && conversa.erro == null) DropdownMenuItem(text = { Text("Mostrar QR code") }, onClick = { menu = false; verQr = true })
                        if (tela.mostrarPresentes && c.mostrarPresentes) DropdownMenuItem(
                            text = { Text(if (presentes.isEmpty()) "Ninguém conectado" else "Conectado: ${presentes.joinToString(", ")}") }, onClick = {}, enabled = false,
                        )
                        if (c.servidor != "nao") conversa.estadoServidor?.let { DropdownMenuItem(text = { Text(it) }, onClick = {}, enabled = false) }
                        if (tela.mostrarApagar && canal.mensagens.isNotEmpty()) DropdownMenuItem(text = { Text("Apagar conversa") }, onClick = { menu = false; conversa.apagar(canal) })
                    }
                }
                IconButton(onClick = { conversa.fechar() }) { Icon(Icons.Default.Close, "Fechar", tint = cor(p.topoTexto)) }
            }
            if (c.local) conversa.erro?.let { Text(it, Modifier.padding(8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            if (tela.botoes == "linha" && c.chamados.isNotEmpty()) {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    c.chamados.forEach { t -> Button(onClick = { conversa.responder(canal, meuNome, t, chamado = true) }, colors = botao(p)) { Text(t) } }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                rememberImagem(c.aparencia.imagemFundo, 1024)?.let { Image(it, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop) }
                LazyColumn(Modifier.fillMaxSize().padding(horizontal = 8.dp), state = lista, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(canal.mensagens, key = { it.n }) { m -> Balao(m, p) }
                }
            }
            Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (tela.botoes == "linha") Rapidas(c.respostasRapidas, cor(p.texto)) { conversa.responder(canal, meuNome, it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (tela.botoes == "menu" && (c.chamados.isNotEmpty() || c.respostasRapidas.isNotEmpty())) Box {
                        IconButton(onClick = { botoes = true }) { Icon(Icons.Default.Add, "Mensagens prontas") }
                        DropdownMenu(botoes, { botoes = false }) {
                            c.chamados.forEach { t -> DropdownMenuItem(text = { Text("Chamar: $t") }, onClick = { botoes = false; conversa.responder(canal, meuNome, t, chamado = true) }) }
                            if (c.chamados.isNotEmpty() && c.respostasRapidas.isNotEmpty()) HorizontalDivider()
                            c.respostasRapidas.forEach { t -> DropdownMenuItem(text = { Text(t) }, onClick = { botoes = false; conversa.responder(canal, meuNome, t) }) }
                        }
                    }
                    OutlinedTextField(
                        texto, { texto = it.take(ConversaCore.MAXIMO_TEXTO) }, Modifier.weight(1f),
                        placeholder = { Text("Mensagem") }, maxLines = 4, colors = campo(p),
                    )
                    IconButton(onClick = { enviar() }, enabled = texto.isNotBlank()) { Icon(Icons.AutoMirrored.Filled.Send, "Enviar") }
                }
                c.aparencia.rodape?.let { Text(it, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
    }
    val url = endereco
    if (verQr && url != null) QrCodeDialog(url, url) { verQr = false }
}

@Composable
private fun Balao(m: Mensagem, p: Paleta) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (m.doColetor) Alignment.End else Alignment.Start) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = cor(if (m.doColetor) p.enviada else p.recebida),
            contentColor = cor(if (m.doColetor) p.enviadaTexto else p.recebidaTexto),
        ) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                Text("${m.de} · ${SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(m.hora))}", style = MaterialTheme.typography.labelSmall)
                Text(m.texto)
            }
        }
    }
}
