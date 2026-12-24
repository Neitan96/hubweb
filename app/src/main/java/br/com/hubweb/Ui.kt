package br.com.hubweb

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Base64
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.DialogProperties
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ---------------------------------------------------------------- Senha

@Composable
fun PasswordDialog(title: String, verify: (String) -> String?, onOk: () -> Unit, onDismiss: () -> Unit) {
    var pw by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        // Tocar fora não fecha: quem abriu pelo segredo (vários toques no título) costuma continuar tocando e,
        // sem isto, os toques que sobram caem fora da caixa e a fecham sem querer. Voltar e "Cancelar" fecham.
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = pw,
                onValueChange = { pw = it; err = null },
                label = { Text(err ?: "Senha") },
                isError = err != null,
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            )
        },
        confirmButton = {
            TextButton(onClick = {
                val r = verify(pw)
                if (r == null) onOk() else { err = r; pw = "" }
            }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

// ---------------------------------------------------------------- Launcher

@Composable
fun LauncherScreen(
    repo: ConfigRepo,
    tips: TipsRepo,
    acesso: AcessoConfiguracoes,
    floatingOn: Boolean,
    onFloating: () -> Unit,
    onOpen: (AppItem) -> Unit,
    onLimparCache: (AppItem) -> Unit = {},
    onRefresh: () -> Unit,
    onSettings: () -> Unit,
    /** Colaborador identificado (bloco `autenticacao`) e a saída dele; null = ninguém / sem autenticação. */
    colaborador: String? = null,
    onSair: (() -> Unit)? = null,
    textoSair: String = "Sair",
) {
    var askPassword by remember { mutableStateOf(false) }
    val ap = repo.aparencia
    val logo = repo.logo
    // Sem senha ainda (a lista não trouxe uma), as configurações abrem direto para o primeiro setup.
    val openSettings = { if (acesso.pede) askPassword = true else onSettings() }
    // Segredo para abrir as configurações com a engrenagem oculta: vários toques rápidos no título ou na logo.
    var taps by remember { mutableStateOf(0) }
    var lastTap by remember { mutableStateOf(0L) }
    // O hub mostra só os itens com hub = true; os apenas-flutuantes não viram cartão.
    val hubItems = remember(repo.items) { repo.items.filter { it.hub } }
    // Uma pasta vale um cartão: na ordem, nas páginas e nos grupos.
    val (cartoes, pastas) = remember(hubItems) { agruparPastas(hubItems) }
    var pastaAberta by remember { mutableStateOf<String?>(null) }
    val paginas = remember(cartoes, ap.itensPorPagina) { dividirPaginas(cartoes, ap.itensPorPagina) }
    val linhasPorPagina = remember(paginas) { paginas.map { buildRows(it) } }
    // Tamanho do nome nos cartões: recomeça quando muda a lista, o número de colunas ou a largura da tela.
    val larguraTela = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
    val ajusteNome = remember(hubItems, ap.colunas, larguraTela) { AjusteNome() }

    Box(Modifier.fillMaxSize()) {
    // Fundo centralizado; só reduz se for maior que a tela, nunca amplia.
    repo.background?.takeIf { !repo.bloqueado }?.let {
        Image(it, null, Modifier.fillMaxSize(), alignment = Alignment.Center, contentScale = ContentScale.Inside)
    }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.8f))
                .padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.weight(1f).padding(vertical = 8.dp).clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) {
                    if (askPassword) return@clickable // a caixa de senha já está aberta: não conta mais toques
                    val now = System.currentTimeMillis()
                    taps = if (now - lastTap < 1500) taps + 1 else 1
                    lastTap = now
                    if (taps >= ap.toquesSecreto) { taps = 0; openSettings() }
                },
                contentAlignment = Alignment.CenterStart,
            ) {
                if (logo != null) {
                    // A logo substitui o nome; a altura vem do JSON e a largura acompanha a proporção da imagem.
                    Image(
                        logo, ap.nome ?: "HubWeb",
                        Modifier.height(ap.logoAltura.dp).aspectRatio(logo.width.toFloat() / logo.height.toFloat()),
                        alignment = Alignment.CenterStart, contentScale = ContentScale.Fit,
                    )
                } else {
                    Text(ap.nome ?: "HubWeb", style = MaterialTheme.typography.titleLarge)
                }
            }
            if (colaborador != null) {
                Text(colaborador, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 140.dp))
                if (onSair != null) TextButton(onClick = onSair) { Text(textoSair) }
            }
            BotaoConversa()
            // Escolha dos botões flutuantes (calculadora e URLs da lista); aceso = há algum ligado.
            IconButton(onClick = onFloating) {
                Icon(
                    painterResource(R.drawable.ic_calculate),
                    "Botões flutuantes",
                    tint = if (floatingOn) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                )
            }
            if (!ap.ocultarAtualizar) {
                if (repo.loading) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    if (repo.atualizacao.lista.let { it.botaoNoHub ?: !it.somenteConfiguracoes }) IconButton(onClick = onRefresh) { Icon(Icons.Default.Refresh, "Atualizar lista") }
                }
            }
            if (!ap.ocultarConfiguracoes) {
                IconButton(onClick = openSettings) { Icon(Icons.Default.Settings, "Configurações") }
            }
        }
        StatusLine(repo)
        if (hubItems.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(
                    if (repo.bloqueado) repo.mensagemBloqueio
                    else if (repo.removido) "Aparelho removido.\nPara usar de novo, abra as configurações e informe a URL do JSON."
                    else if (ap.ocultarConfiguracoes) "Nenhum sistema na lista."
                    else "Nenhum sistema na lista.\nAbra as configurações (engrenagem) e informe a URL do JSON.",
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            if (paginas.size <= 1) {
                HubGrade(linhasPorPagina.firstOrNull().orEmpty(), ap.colunas, ajusteNome, pastas, { pastaAberta = it }, onOpen, onLimparCache, Modifier.weight(1f))
            } else {
                // Várias páginas: o usuário troca deslizando para os lados; as bolinhas mostram em qual está.
                val pager = rememberPagerState(pageCount = { paginas.size })
                HorizontalPager(pager, Modifier.weight(1f)) { i ->
                    HubGrade(linhasPorPagina[i], ap.colunas, ajusteNome, pastas, { pastaAberta = it }, onOpen, onLimparCache, Modifier.fillMaxSize())
                }
                if (ap.indicadorPaginas) Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.Center) {
                    repeat(paginas.size) { i ->
                        Box(
                            Modifier.padding(horizontal = 4.dp).size(if (i == pager.currentPage) 10.dp else 7.dp).clip(CircleShape)
                                .background(
                                    if (i == pager.currentPage) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f),
                                ),
                        )
                    }
                }
            }
        }
        TipBanner(tips) // caixa de dica logo acima do rodapé
        DeviceFooter(repo.rodape, repo.lastUpdate)
    }
    // Se a lista mudar e a pasta sumir, ela fecha sozinha.
    pastaAberta?.let { id ->
        val itens = pastas[id] ?: return@let
        PastaAberta(
            cartoes.first { it.id == id }.nome, itens, ajusteNome,
            onFechar = { pastaAberta = null },
            onOpen = { pastaAberta = null; onOpen(it) },
            onLimparCache = onLimparCache,
        )
    }
    }

    if (askPassword) {
        AcessoDialog(acesso, etiqueta = true, onOk = { askPassword = false; onSettings() }, onDismiss = { askPassword = false })
    }
}

/** Uma página do hub: grupos com cabeçalho e os cartões em grade. */
@Composable
private fun HubGrade(
    rows: List<Any>, colunas: Int, ajusteNome: AjusteNome, pastas: Map<String, List<AppItem>>, onPasta: (String) -> Unit,
    onOpen: (AppItem) -> Unit, onLimparCache: (AppItem) -> Unit, modifier: Modifier,
) {
    LazyVerticalGrid(
        modifier = modifier,
        columns = if (colunas > 0) GridCells.Fixed(colunas) else GridCells.Adaptive(104.dp),
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        rows.forEach { r ->
            when (r) {
                is String -> item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(r, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 8.dp))
                }
                is AppItem -> item {
                    val dentro = pastas[r.id]
                    if (dentro != null) PastaTile(r.nome, dentro, ajusteNome) { onPasta(r.id) }
                    else AppTile(r, ajusteNome, onHold = if (r.permitirLimparCache) ({ onLimparCache(r) }) else null) { onOpen(r) }
                }
            }
        }
    }
}

/** Cartão de uma pasta: miniaturas dos 4 primeiros sistemas e o nome dela. */
@Composable
private fun PastaTile(nome: String, itens: List<AppItem>, ajuste: AjusteNome, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.9f))
            .clickable(onClick = onClick)
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            Modifier.size(56.dp).clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f)).padding(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            itens.take(4).chunked(2).forEach { linha ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { linha.forEach { IconeSistema(it, 22.dp) } }
            }
        }
        Spacer(Modifier.height(8.dp))
        NomeCartao(nome, ajuste)
    }
}

/** A pasta aberta, por cima do hub (na própria janela, para o toque continuar contando como uso do aparelho). */
@Composable
private fun PastaAberta(
    nome: String, itens: List<AppItem>, ajuste: AjusteNome, onFechar: () -> Unit, onOpen: (AppItem) -> Unit,
    onLimparCache: (AppItem) -> Unit,
) {
    BackHandler(onBack = onFechar)
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onFechar),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.padding(24.dp).widthIn(max = 420.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.surface)
                // Toque dentro da pasta não fecha.
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(nome, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 8.dp))
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(itens.size) { i ->
                    val item = itens[i]
                    AppTile(item, ajuste, onHold = if (item.permitirLimparCache) ({ onLimparCache(item) }) else null) { onOpen(item) }
                }
            }
        }
    }
}

/**
 * Junta os itens com a mesma `pasta` (sem diferenciar maiúsculas) num cartão só. Devolve os cartões do hub e, pelo id do
 * cartão de cada pasta, os sistemas dela em ordem de `ordem` e nome. A pasta fica com a `ordem` e o `grupo` do primeiro
 * (o de menor `ordem`) e, havendo `pagina`, com a menor delas.
 */
internal fun agruparPastas(items: List<AppItem>): Pair<List<AppItem>, Map<String, List<AppItem>>> {
    val cartoes = items.filter { it.pasta == null }.toMutableList()
    val pastas = LinkedHashMap<String, List<AppItem>>()
    items.filter { it.pasta != null }.groupBy { it.pasta!!.lowercase() }.forEach { (chave, soltos) ->
        val dentro = soltos.sortedWith(compareBy({ it.ordem }, { it.nome.lowercase() }))
        val primeiro = dentro.first()
        val cartao = primeiro.copy(
            nome = primeiro.pasta!!, urlInicial = "pasta:$chave",
            pagina = dentro.map { it.pagina }.filter { it > 0 }.minOrNull() ?: 0,
        )
        cartoes += cartao
        pastas[cartao.id] = dentro
    }
    return cartoes to pastas
}

/**
 * Divide os cartões do hub em páginas. Se algum item tem `pagina`, vale ela (item sem `pagina` vai para a 1); senão, com
 * `aparencia.itensPorPagina`, parte a lista (já em ordem de grupo, `ordem` e nome) em páginas desse tamanho; senão, uma só.
 */
internal fun dividirPaginas(items: List<AppItem>, porPagina: Int): List<List<AppItem>> {
    if (items.any { it.pagina > 0 }) {
        return items.groupBy { if (it.pagina > 0) it.pagina else 1 }.toSortedMap().values.toList()
    }
    if (porPagina <= 0 || items.size <= porPagina) return listOf(items)
    return items.sortedWith(compareBy({ it.grupo ?: "" }, { it.ordem }, { it.nome.lowercase() })).chunked(porPagina)
}

/** Itens sem grupo primeiro; depois cada grupo com seu cabeçalho. Dentro: ordem, depois nome. */
private fun buildRows(items: List<AppItem>): List<Any> {
    val out = ArrayList<Any>()
    var last: String? = null
    items.sortedWith(compareBy({ it.grupo ?: "" }, { it.ordem }, { it.nome.lowercase() })).forEach {
        if (it.grupo != null && it.grupo != last) out += it.grupo
        last = it.grupo
        out += it
    }
    return out
}

/** Descrição curta de uma regra de atualização, para as configurações. */
internal fun regraTexto(r: RegraAtualizacao, repete: Boolean = false): String {
    if (!r.ativo) return "desativada"
    if (r.somenteConfiguracoes) return "só pelas Configurações do app"
    if (r.quando.isEmpty()) return "só pelo botão"
    val quando = r.quando.sorted().joinToString(" e ") { if (it == "hub") "ao voltar ao hub" else "ao abrir o app" }
    val s = r.intervaloSegundos
    val min = if (s < 120) "$s s" else "${s / 60} min"
    val espalhar = if (r.espalharSegundos > 0) ", espalhada em até ${r.espalharSegundos} s" else ""
    val repetir = if (repete && r.repetirEfetivo > 0) "; com o app parado, a cada ${r.repetirEfetivo} min" else ""
    return "$quando, no mínimo a cada $min$espalhar$repetir"
}

@Composable
private fun StatusLine(repo: ConfigRepo) {
    val time = { SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date(repo.lastUpdate)) }
    val (text, isError) = when {
        repo.loading -> "Atualizando lista…" to false
        repo.error != null && repo.aparencia.ocultarAvisoLista -> return
        repo.error != null && repo.items.isNotEmpty() ->
            "Sem acesso à lista — usando cache de ${time()}" to true
        repo.error != null -> "Falha ao carregar a lista: ${repo.error}" to true
        repo.lastUpdate > 0 && !repo.aparencia.ocultarUltimaAtualizacao -> "Lista atualizada em ${time()}" to false
        else -> return
    }
    Text(
        text, style = MaterialTheme.typography.bodySmall,
        color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.8f))
            .padding(horizontal = 16.dp),
    )
}

/**
 * Tamanho do nome nos cartões do hub, compartilhado por todos para ficarem iguais: se algum nome quebra em duas
 * linhas, a fonte de todos diminui (até [MINIMO]); se mesmo assim algum não couber, todos reservam duas linhas,
 * e os cartões ficam com a mesma altura.
 */
private class AjusteNome {
    var tamanho by mutableFloatStateOf(14f)
    var linhas by mutableIntStateOf(1)

    companion object {
        const val MINIMO = 9f
    }
}

@Composable
private fun AppTile(item: AppItem, ajuste: AjusteNome, onHold: (() -> Unit)? = null, onClick: () -> Unit) {
    val atual by androidx.compose.runtime.rememberUpdatedState(onClick)
    val segurado by androidx.compose.runtime.rememberUpdatedState(onHold)
    // Com `permitirLimparCache`: toque curto abre; segurar 3 s apaga o cache do sistema (sem abrir).
    val gesto = if (onHold == null) Modifier.clickable(onClick = onClick)
    else Modifier.pointerInput(item.id) {
        awaitEachGesture {
            awaitFirstDown()
            var cancelado = false
            val soltou = withTimeoutOrNull(3_000L) {
                val r = waitForUpOrCancellation()
                if (r == null) cancelado = true
                r
            }
            if (soltou != null) atual()
            else if (!cancelado) {
                segurado?.invoke()
                waitForUpOrCancellation() // espera soltar, sem abrir o sistema
            }
        }
    }
    Column(
        Modifier.clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.9f))
            .then(gesto)
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        IconeSistema(item, 56.dp)
        Spacer(Modifier.height(8.dp))
        NomeCartao(item.nome, ajuste)
    }
}

/** Ícone do sistema (ou do app instalado); sem ícone, a inicial num círculo. */
@Composable
internal fun IconeSistema(item: AppItem, tamanho: Dp) {
    val ctx = LocalContext.current
    val icon = remember(item.icone, item.pacote) { decodeIcon(item.icone) ?: item.pacote?.let { iconeDoApp(ctx, it) } }
    if (icon != null) {
        Image(icon, null, Modifier.size(tamanho))
    } else {
        Box(Modifier.size(tamanho).clip(CircleShape).background(MaterialTheme.colorScheme.primary), Alignment.Center) {
            Text(item.nome.take(1).uppercase(), color = MaterialTheme.colorScheme.onPrimary,
                style = if (tamanho < 40.dp) MaterialTheme.typography.labelSmall else MaterialTheme.typography.titleLarge)
        }
    }
}

/** Nome embaixo do cartão, no tamanho combinado entre todos (veja [AjusteNome]). */
@Composable
private fun NomeCartao(nome: String, ajuste: AjusteNome) {
    Text(
        nome, maxLines = 2, minLines = ajuste.linhas, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodyMedium.copy(fontSize = ajuste.tamanho.sp),
        onTextLayout = { r ->
            if (r.lineCount > 1) {
                if (ajuste.tamanho > AjusteNome.MINIMO) ajuste.tamanho = maxOf(AjusteNome.MINIMO, ajuste.tamanho - 1f)
                else if (ajuste.linhas < 2) ajuste.linhas = 2 // não coube nem no menor tamanho: todos ficam com 2 linhas
            }
        },
    )
}

/** Ícone de um app instalado no aparelho (null se não estiver instalado ou não der para ler). */
internal fun iconeDoApp(ctx: android.content.Context, pacote: String): ImageBitmap? = runCatching {
    val d = ctx.packageManager.getApplicationIcon(pacote)
    val w = d.intrinsicWidth.coerceIn(1, 256)
    val h = d.intrinsicHeight.coerceIn(1, 256)
    val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    d.setBounds(0, 0, w, h)
    d.draw(c)
    bmp.asImageBitmap()
}.getOrNull()

/** Aceita base64 puro ou data URI; reduz a no máx. ~256px para não gastar memória. */
internal fun decodeIcon(b64: String?): ImageBitmap? {
    if (b64.isNullOrBlank()) return null
    return try {
        val bytes = Base64.decode(b64.substringAfter("base64,").trim(), Base64.DEFAULT)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 256) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.asImageBitmap()
    } catch (_: Exception) {
        null
    }
}

// ---------------------------------------------------------------- Navegador

@Composable
fun BrowserScreen(
    entry: Entry,
    tips: TipsRepo,
    onLauncher: () -> Unit,
    onBack: () -> Unit,
    onReload: () -> Unit,
    onHome: () -> Unit,
    /** Não nulo quando o item tem `leitorCamera`: abre o leitor de códigos. */
    onScan: (() -> Unit)? = null,
    /** Não nulo quando o item identifica o usuário por crachá: abre a troca de usuário. */
    onUser: (() -> Unit)? = null,
    /** Não nulo quando o usuário pode escolher a atualização automática deste sistema. */
    onAuto: AutoBotao? = null,
) {
    TelaComBarra(entry.item, onLauncher, onBack, onReload, onHome, onScan, onUser, onAuto) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { FrameLayout(it) },
                update = { frame ->
                    val wv = entry.webView
                    if (frame.childCount != 1 || frame.getChildAt(0) !== wv) {
                        frame.removeAllViews()
                        (wv.parent as? ViewGroup)?.removeView(wv)
                        frame.addView(wv, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    }
                },
            )
            // Dica enquanto o sistema carrega (abaixo do aviso de erro, que sempre vence).
            TipOverlay(tips, entry)
            entry.error?.let { msg ->
                Column(
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("Não foi possível abrir ${entry.item.nome}", style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center)
                    Spacer(Modifier.height(8.dp))
                    Text(msg, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = onReload) { Text("Tentar novamente") }
                    TextButton(onClick = onLauncher) { Text("Voltar ao launcher") }
                }
            }
    }
}

/**
 * Tela de um sistema com a barra do HubWeb (launcher, voltar, atualizar, início, leitor, usuário), igual para o WebView e
 * para o Gecko. A barra segue o item: `barra.visivel` (já abre visível ou oculta; o usuário alterna pelo botão),
 * `barra.voltar/atualizar/inicio`, `barra.maisOpcoes`/`principais` ([Barra]) e `barra.posicao` ("topo", padrão, ou "baixo"). [conteudo] é a página.
 * Os atalhos para outros sistemas ([BarraAtalhos]) ficam no lado que a lista escolher; no mesmo lado, entre esta barra e a página.
 */
@Composable
fun TelaComBarra(
    item: AppItem,
    onLauncher: () -> Unit,
    onBack: () -> Unit,
    onReload: () -> Unit,
    onHome: () -> Unit,
    onScan: (() -> Unit)? = null,
    onUser: (() -> Unit)? = null,
    onAuto: AutoBotao? = null,
    conteudo: @Composable BoxScope.() -> Unit,
) {
    var barVisible by remember(item.id) { mutableStateOf(item.barraVisivel) }
    val embaixo = item.barraPosicao == "baixo"
    val altura = if (Acessibilidade.de(item).alvo) 56.dp else 44.dp
    val atalhos = atalhosDe(item)
    val atalhosEmbaixo = atalhos?.embaixo == true
    var atalhosVisiveis by remember(item.id) { mutableStateOf(item.atalhos?.visivel != false) }
    // O que está embaixo: as barras à mostra e, por cima delas, os botões de mostrar as escondidas.
    val embaixoVisiveis = listOfNotNull(barVisible.takeIf { embaixo }, atalhosVisiveis.takeIf { atalhos != null && atalhosEmbaixo })
    val ocupado = altura * embaixoVisiveis.count { it } + if (false in embaixoVisiveis) 32.dp else 0.dp
    DisposableEffect(ocupado) {
        Barra.alturaEmbaixo = ocupado
        onDispose { Barra.alturaEmbaixo = 0.dp }
    }
    val barra: @Composable () -> Unit = {
        if (barVisible) {
            Row(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).height(altura),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onLauncher) { Icon(Icons.Default.Menu, "Launcher") }
                val esconder = BotaoBarra(
                    Barra.ESCONDER, "Esconder barra",
                    rememberVectorPainter(if (embaixo) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowUp),
                ) { barVisible = false }
                val (principais, outros) = Barra.dividir(
                    listOfNotNull(
                        if (item.barraVoltar) BotaoBarra(Barra.VOLTAR, "Voltar", rememberVectorPainter(Icons.Default.ArrowBack), aoClicar = onBack) else null,
                        if (item.barraAtualizar) botaoAtualizar(onReload) else null,
                        if (item.barraInicio) botaoInicio(onHome) else null,
                        onScan?.let { botaoLeitor(it) },
                        onUser?.let { botaoUsuario(it) },
                        onAuto?.let { BotaoBarra(Barra.AUTO, it.descricao, painterResource(R.drawable.ic_auto_refresh), it.ativo, aoClicar = it.aoClicar) },
                        botaoTeclado(item), botaoAcessibilidade(item), botaoConversa(), esconder,
                    ),
                    item.barraPrincipais,
                ) { it.id }
                // O de esconder fica sempre na ponta.
                principais.forEach { if (it !== esconder) BotaoNaBarra(it) }
                Text(item.nome, Modifier.weight(1f).padding(horizontal = 8.dp), maxLines = 1,
                    overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                MaisOpcoes(outros)
                if (esconder in principais) BotaoNaBarra(esconder)
            }
        }
    }
    val barraAtalhos: @Composable () -> Unit = {
        if (atalhos != null && atalhosVisiveis) BarraAtalhos(item, atalhos, altura) { atalhosVisiveis = false }
    }
    Column(Modifier.fillMaxSize()) {
        if (!embaixo) barra()
        if (!atalhosEmbaixo) barraAtalhos()
        Box(Modifier.weight(1f).fillMaxWidth()) {
            conteudo()
            if (!barVisible) {
                IconButton(
                    onClick = { barVisible = true },
                    modifier = Modifier.align(if (embaixo) Alignment.BottomEnd else Alignment.TopEnd).size(32.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f), CircleShape),
                ) {
                    // O envelope está escondido com a barra: um ponto avisa que há mensagem não lida.
                    val novas = Conversa.atual?.takeIf { it.config != null }?.naoLidas ?: 0
                    Box(Modifier.size(22.dp), Alignment.Center) {
                        Icon(Icons.Default.Menu, "Mostrar barra" + if (novas > 0) ", $novas não lidas" else "", Modifier.size(18.dp))
                        if (novas > 0) Badge(Modifier.align(Alignment.TopEnd).size(9.dp)) // dentro do círculo, para não ser cortado
                    }
                }
            }
            if (atalhos != null && !atalhosVisiveis) {
                // No canto esquerdo: não disputa o lugar com o de cima.
                IconButton(
                    onClick = { atalhosVisiveis = true },
                    modifier = Modifier.align(if (atalhosEmbaixo) Alignment.BottomStart else Alignment.TopStart).size(32.dp).semFoco()
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f), CircleShape),
                ) { Icon(painterResource(R.drawable.ic_apps), "Mostrar atalhos", Modifier.size(18.dp)) }
            }
        }
        if (atalhosEmbaixo) barraAtalhos()
        if (embaixo) barra()
    }
}
