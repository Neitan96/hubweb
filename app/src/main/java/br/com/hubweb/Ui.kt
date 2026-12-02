package br.com.hubweb

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.graphics.BitmapFactory
import android.util.Base64
import android.view.ViewGroup
import android.widget.FrameLayout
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
    verify: (String) -> String?,
    hasPassword: () -> Boolean,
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
    val openSettings = { if (hasPassword()) askPassword = true else onSettings() }
    // Segredo para abrir as configurações com a engrenagem oculta: vários toques rápidos no título ou na logo.
    var taps by remember { mutableStateOf(0) }
    var lastTap by remember { mutableStateOf(0L) }
    // O hub mostra só os itens com hub = true; os apenas-flutuantes não viram cartão.
    val hubItems = remember(repo.items) { repo.items.filter { it.hub } }
    val paginas = remember(hubItems, ap.itensPorPagina) { dividirPaginas(hubItems, ap.itensPorPagina) }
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
                HubGrade(linhasPorPagina.firstOrNull().orEmpty(), ap.colunas, ajusteNome, onOpen, onLimparCache, Modifier.weight(1f))
            } else {
                // Várias páginas: o usuário troca deslizando para os lados; as bolinhas mostram em qual está.
                val pager = rememberPagerState(pageCount = { paginas.size })
                HorizontalPager(pager, Modifier.weight(1f)) { i ->
                    HubGrade(linhasPorPagina[i], ap.colunas, ajusteNome, onOpen, onLimparCache, Modifier.fillMaxSize())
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
    }

    if (askPassword) {
        PasswordDialog(
            title = "Configurações",
            verify = verify,
            onOk = { askPassword = false; onSettings() },
            onDismiss = { askPassword = false },
        )
    }
}

/** Uma página do hub: grupos com cabeçalho e os cartões em grade. */
@Composable
private fun HubGrade(
    rows: List<Any>, colunas: Int, ajusteNome: AjusteNome, onOpen: (AppItem) -> Unit, onLimparCache: (AppItem) -> Unit, modifier: Modifier,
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
                is AppItem -> item { AppTile(r, ajusteNome, onHold = if (r.permitirLimparCache) ({ onLimparCache(r) }) else null) { onOpen(r) } }
            }
        }
    }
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
private fun regraTexto(r: RegraAtualizacao): String {
    if (!r.ativo) return "desativada"
    if (r.somenteConfiguracoes) return "só pelas Configurações do app"
    if (r.quando.isEmpty()) return "só pelo botão"
    val quando = r.quando.sorted().joinToString(" e ") { if (it == "hub") "ao voltar ao hub" else "ao abrir o app" }
    val s = r.intervaloSegundos
    val min = if (s < 120) "$s s" else "${s / 60} min"
    val espalhar = if (r.espalharSegundos > 0) ", espalhada em até ${r.espalharSegundos} s" else ""
    return "$quando, no mínimo a cada $min$espalhar"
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
    val ctx = LocalContext.current
    val icon = remember(item.icone, item.pacote) { decodeIcon(item.icone) ?: item.pacote?.let { iconeDoApp(ctx, it) } }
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
        if (icon != null) {
            Image(icon, null, Modifier.size(56.dp))
        } else {
            Box(Modifier.size(56.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), Alignment.Center) {
                Text(item.nome.take(1).uppercase(), color = MaterialTheme.colorScheme.onPrimary,
                    style = MaterialTheme.typography.titleLarge)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            item.nome, maxLines = 2, minLines = ajuste.linhas, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = ajuste.tamanho.sp),
            onTextLayout = { r ->
                if (r.lineCount > 1) {
                    if (ajuste.tamanho > AjusteNome.MINIMO) ajuste.tamanho = maxOf(AjusteNome.MINIMO, ajuste.tamanho - 1f)
                    else if (ajuste.linhas < 2) ajuste.linhas = 2 // não coube nem no menor tamanho: todos ficam com 2 linhas
                }
            },
        )
    }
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
 * `barra.voltar/atualizar/inicio` e `barra.posicao` ("topo", padrão, ou "baixo"). [conteudo] é a página.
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
    val barra: @Composable () -> Unit = {
        if (barVisible) {
            Row(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).height(44.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onLauncher) { Icon(Icons.Default.Menu, "Launcher") }
                if (item.barraVoltar) IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Voltar") }
                if (item.barraAtualizar) IconButton(onClick = onReload) { Icon(Icons.Default.Refresh, "Atualizar página") }
                if (item.barraInicio) IconButton(onClick = onHome) { Icon(Icons.Default.Home, "Página inicial") }
                onScan?.let { scan ->
                    IconButton(onClick = scan) { Icon(painterResource(R.drawable.ic_qr_scan), "Ler código com a câmera") }
                }
                onUser?.let { user ->
                    IconButton(onClick = user) { Icon(Icons.Default.Person, "Trocar usuário") }
                }
                onAuto?.let { a ->
                    IconButton(onClick = a.aoClicar) {
                        Icon(painterResource(R.drawable.ic_auto_refresh), a.descricao,
                            tint = if (a.ativo) MaterialTheme.colorScheme.primary else LocalContentColor.current)
                    }
                }
                Text(item.nome, Modifier.weight(1f).padding(horizontal = 8.dp), maxLines = 1,
                    overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                IconButton(onClick = { barVisible = false }) {
                    Icon(if (embaixo) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowUp, "Esconder barra")
                }
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        if (!embaixo) barra()
        Box(Modifier.weight(1f).fillMaxWidth()) {
            conteudo()
            if (!barVisible) {
                IconButton(
                    onClick = { barVisible = true },
                    modifier = Modifier.align(if (embaixo) Alignment.BottomEnd else Alignment.TopEnd).size(32.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f), CircleShape),
                ) { Icon(Icons.Default.Menu, "Mostrar barra", Modifier.size(18.dp)) }
            }
        }
        if (embaixo) barra()
    }
}

// ---------------------------------------------------------------- Configurações

@Composable
fun SettingsScreen(
    prefs: Prefs,
    repo: ConfigRepo,
    telemetry: Telemetry,
    tracker: UserTracker,
    tips: TipsRepo,
    updater: AppUpdater,
    notif: Notificacoes,
    guarda: Guarda,
    onSaved: () -> Unit,
    onRefresh: () -> Unit,
    onClose: () -> Unit,
    onExitApp: () -> Unit,
) {
    var url by remember { mutableStateOf(prefs.configUrl) }
    var token by remember { mutableStateOf(prefs.token) }
    var nome by remember { mutableStateOf(prefs.nomeLocal) }
    var chave by remember { mutableStateOf(prefs.chaveLista) }
    var redeIlegivel by remember { mutableStateOf(prefs.redeIlegivelBloqueia) }
    var semLocalizacao by remember { mutableStateOf(prefs.semLocalizacaoBloqueia) }
    var verDiagnostico by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    var isOwner by remember { mutableStateOf(ctx.getSystemService(DevicePolicyManager::class.java).isDeviceOwnerApp(ctx.packageName)) }
    var confirmRemoveOwner by remember { mutableStateOf(false) }
    var docsTab by remember { mutableStateOf<Int?>(null) } // 0 = documentação, 1 = exemplo de JSON
    var verTelemetria by remember { mutableStateOf(false) }
    val kioskForced = repo.modoKiosk != null // a lista define o modo kiosk
    var kiosk by remember { mutableStateOf(prefs.kioskLocal) }

    val urlOk = url.isBlank() || url.startsWith("https://", true) || url.startsWith("http://", true)
    val valid = urlOk

    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Configurações", style = MaterialTheme.typography.headlineSmall)
        Text(
            if (prefs.hasPassword) "A senha de administração vem da lista (campo senha ou senhaSha256 do JSON)."
            else "A lista ainda não trouxe senha: estas configurações ficam abertas até ela chegar (campo senha ou senhaSha256 do JSON).",
            style = MaterialTheme.typography.bodySmall,
        )

        if (prefs.urlGerenciada || prefs.tokenGerenciado) {
            Text(
                "Definido pelo MDM (configuração gerenciada): " +
                    listOfNotNull("URL".takeIf { prefs.urlGerenciada }, "token".takeIf { prefs.tokenGerenciado }).joinToString(" e ") +
                    ". Para mudar, altere a configuração do app no MDM.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        OutlinedTextField(
            url, { url = it }, Modifier.fillMaxWidth(), enabled = !prefs.urlGerenciada,
            label = { Text(if (urlOk) "URL do JSON com a lista" else "Use http:// ou https://") },
            isError = !urlOk, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        )
        OutlinedTextField(
            token, { token = it }, Modifier.fillMaxWidth(), enabled = !prefs.tokenGerenciado,
            label = { Text("Token (opcional, enviado como Bearer só em HTTPS)") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
        )
        OutlinedTextField(
            chave, { chave = it }, Modifier.fillMaxWidth(),
            label = { Text("Chave de assinatura da lista (opcional)") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
        )
        if (chave.isNotEmpty()) {
            Text(
                "Com a chave, só vale a lista cujo cabeçalho X-HubWeb-Assinatura traz o HMAC-SHA256 (hex) do corpo.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        val nomeDaLista = prefs.nomeLista
        OutlinedTextField(
            if (nomeDaLista.isNotEmpty()) nomeDaLista else nome, { nome = it.take(60) }, Modifier.fillMaxWidth(),
            enabled = nomeDaLista.isEmpty(),
            label = {
                Text(
                    if (nomeDaLista.isNotEmpty()) "Nome do dispositivo (definido pela lista)"
                    else "Nome do dispositivo no app (vazio = só o do Android: ${DeviceInfo.name(ctx)})",
                )
            },
            singleLine = true,
        )
        // Notificações (pop-up e alerta): só a lista define (bloco notificacoes); aqui fica apenas o estado.
        val nLista = repo.notificacoes
        HorizontalDivider()
        Text("Notificações", style = MaterialTheme.typography.titleSmall)
        Text(
            if (nLista?.url != null && nLista.ativo) "Definidas pela lista: ${nLista.url?.substringAfter("://")?.substringBefore('/')}, a cada ${nLista.frequenciaSegundos} s."
            else if (nLista != null && !nLista.ativo) "Desligadas pela lista (notificacoes.ativo = false)."
            else "A lista não define o bloco notificacoes.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
        )
        Text(notif.status ?: if (notif.config() == null) "Notificações: desligadas." else "Notificações: aguardando a primeira consulta.", style = MaterialTheme.typography.bodySmall)
        val aut = repo.autenticacao
        Text(
            when {
                aut == null -> "Identificação do colaborador: a lista não define."
                aut.app -> "Identificação do colaborador: exigida ao abrir o app" + (if (aut.url != null) " (conferida no servidor)." else ".")
                else -> "Identificação do colaborador: exigida em ${aut.sistemas.size} sistema(s) da lista e nos itens com autenticar."
            },
            style = MaterialTheme.typography.bodySmall,
        )
        HorizontalDivider()
        // Segurança: o que a lista define (seguranca) e as escolhas locais para quando não dá para conferir.
        val seg = repo.seguranca
        Text("Segurança", style = MaterialTheme.typography.titleSmall)
        Text(
            if (seg?.redes == null) "Rede permitida: a lista não define." else "Rede atual: ${guarda.redeTexto}",
            style = MaterialTheme.typography.bodySmall,
        )
        if (seg?.redes != null) {
            val travado = seg.redes.semLeitura != null
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Bloquear se o nome da rede não puder ser lido")
                    Text(
                        if (travado) "Definido pela lista (seguranca.redes.semLeitura): ${seg.redes.semLeitura}."
                        else "O Android só informa o nome do Wi-Fi com a permissão de localização e a localização ligada.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(checked = if (travado) seg.redes.semLeitura == "bloquear" else redeIlegivel, onCheckedChange = { redeIlegivel = it }, enabled = !travado)
            }
        }
        if (seg?.cerca != null) {
            val travado = seg.cerca.semLocalizacao != null
            Text(guarda.cercaTexto, style = MaterialTheme.typography.bodySmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Bloquear se a localização não puder ser conferida")
                    if (travado) Text("Definido pela lista (seguranca.cerca.semLocalizacao): ${seg.cerca.semLocalizacao}.", style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = if (travado) seg.cerca.semLocalizacao == "bloquear" else semLocalizacao, onCheckedChange = { semLocalizacao = it }, enabled = !travado)
            }
        }
        if (seg?.adulterado != null) {
            Text(
                if (guarda.achados.isEmpty()) "Integridade do aparelho: nada suspeito." else "Integridade do aparelho: ${guarda.achados.joinToString(", ")}.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Text(Relogio.resumo(), style = MaterialTheme.typography.bodySmall)
        if (repo.motivoBloqueio == "seguranca" || repo.motivoBloqueio == "versao") {
            Text("Os sistemas estão bloqueados: ${repo.mensagemBloqueio}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        HorizontalDivider()
        val fmt = { ms: Long -> SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault()).format(Date(ms)) }
        Text(
            "Última atualização da lista (configurações): " +
                (if (repo.lastUpdate > 0) "${fmt(repo.lastUpdate)} · ${repo.items.size} sistema(s)" else "nunca (ainda sem cache)") +
                (if (repo.loading) " · atualizando…" else ""),
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            "Última atualização das dicas: " +
                (if (repo.dicas == null) "desligadas (a lista não define \"dicas\")"
                else if (tips.lastUpdate > 0) "${fmt(tips.lastUpdate)} · ${tips.dicas.size} dica(s)" else "nunca") +
                (if (tips.loading) " · atualizando…" else ""),
            style = MaterialTheme.typography.bodySmall,
        )
        OutlinedButton(onClick = onRefresh, enabled = !repo.loading && !tips.loading) {
            Text("Atualizar agora (lista e dicas)")
        }
        OutlinedButton(onClick = { verDiagnostico = true }) { Text("Diagnóstico do aparelho") }
        if (verDiagnostico) DiagnosticoDialog(repo, telemetry, updater) { verDiagnostico = false }
        repo.error?.let { Text("Último erro: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        val tel = repo.telemetria
        Text(
            if (tel == null) "Telemetria: desligada (a lista não define \"telemetria\")."
            else "Telemetria: POST a cada ${tel.frequenciaSegundos} s para " +
                "${tel.url.substringAfter("://").substringBefore('/')} · ${telemetry.status ?: "aguardando o primeiro envio"}",
            style = MaterialTheme.typography.bodySmall,
        )
        if (tel != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { telemetry.enviarAgora() }) { Text("Enviar telemetria agora") }
                OutlinedButton(onClick = { verTelemetria = true }, enabled = telemetry.ultimoEnvio != null) { Text("Ver a última enviada") }
            }
        }
        Text(tips.resumo(), style = MaterialTheme.typography.bodySmall)
        Text(
            "Versão instalada: ${updater.versaoInstalada} (código ${updater.codigoInstalado}), ${AppUpdater.nomeVariante(updater.geckoInstalado)}",
            style = MaterialTheme.typography.bodySmall,
        )
        Text(updater.resumo(), style = MaterialTheme.typography.bodySmall)
        UpdateStatus.mensagem?.let {
            Text(it + if (updater.baixando && updater.progresso >= 0) " ${updater.progresso}%" else "", style = MaterialTheme.typography.bodySmall)
        }
        if (updater.disponivel) {
            OutlinedButton(onClick = { updater.instalar() }, enabled = !updater.baixando) { Text("Atualizar o app agora") }
        } else if (updater.ativo || updater.urgente) {
            OutlinedButton(onClick = { updater.verificar(force = true) }, enabled = !updater.verificando && !updater.baixando) {
                Text("Verificar atualização do app")
            }
        }
        Text(
            "Atualização automática. Lista: ${regraTexto(repo.atualizacao.lista)}. Dicas: ${regraTexto(repo.atualizacao.dicas)}. App: ${regraTexto(repo.atualizacao.app)}.",
            style = MaterialTheme.typography.bodySmall,
        )
        // Quem está logado em cada sistema (diagnóstico da detecção de usuário).
        Text(
            if (tracker.states.isEmpty()) "Usuários identificados: nenhum."
            else "Usuários identificados:\n" + tracker.states.values.sortedBy { it.sistema }
                .joinToString("\n") { "• ${it.sistema}: ${it.login} (${it.fonte})" },
            style = MaterialTheme.typography.bodySmall,
        )

        HorizontalDivider()
        // Estes dois valores vêm da lista (timeoutInatividadeMinutos e sistemasAbertos); aqui só se mostram.
        Text(
            "Timeout de inatividade: " + (if (repo.timeoutMin > 0) "${repo.timeoutMin} min" else "desligado") +
                " (lista: timeoutInatividadeMinutos; padrão 30).",
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            "Sistemas mantidos abertos: ${repo.sistemasAbertos} (RAM do aparelho: ${repo.ramMb} MB; lista: sistemasAbertos; padrão 2).",
            style = MaterialTheme.typography.bodySmall,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Modo kiosk")
                Text(
                    "Esconde as barras do sistema e bloqueia o Voltar. Só trava o aparelho de verdade (sem saída pelo sistema e sem aviso do Android) se o HubWeb for device owner.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    if (kioskForced) "Definido pela lista (modoKiosk): ${if (repo.modoKiosk == true) "ligado" else "desligado"}. Para usar esta opção, remova o campo da lista."
                    else "A última lista recebida não define \"modoKiosk\" (campo exato, na raiz do JSON); vale a escolha acima.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Switch(
                checked = if (kioskForced) repo.modoKiosk == true else kiosk,
                onCheckedChange = { kiosk = it },
                enabled = !kioskForced,
            )
        }

        // Instruções só para o administrador (esta tela exige a senha); o Android não exibe aviso de saída ao usuário.
        Text("Como sair do modo kiosk", style = MaterialTheme.typography.titleSmall)
        Text(
            "• Com a senha: na tela inicial toque na engrenagem, informe a senha e desligue \"Modo kiosk\" (Salvar), " +
                "ou use \"Encerrar o HubWeb\" abaixo.\n" +
                "• Se a lista define \"modoKiosk\", a chave fica travada: altere ou remova o campo na lista e atualize o app.\n" +
                "• Sem device owner o HubWeb não fixa a tela (por isso o Android não mostra aviso): só esconde as barras e " +
                "bloqueia o Voltar, e o gesto de Início ainda sai do app.\n" +
                "• Com device owner o aparelho fica travado e a única saída é por aqui. Para ativar, num aparelho sem contas: " +
                "adb shell dpm set-device-owner br.com.hubweb/.AdminReceiver",
            style = MaterialTheme.typography.bodySmall,
        )
        if (isOwner) {
            OutlinedButton(onClick = { confirmRemoveOwner = true }, Modifier.fillMaxWidth()) {
                Text("Remover device owner (libera a desinstalação)")
            }
        }

        HorizontalDivider()
        Button(
            onClick = {
                if (!prefs.urlGerenciada) prefs.configUrl = url // o valor do MDM não vira cópia local
                if (!prefs.tokenGerenciado) prefs.token = token
                prefs.chaveLista = chave
                prefs.redeIlegivelBloqueia = redeIlegivel
                prefs.semLocalizacaoBloqueia = semLocalizacao
                if (prefs.nomeLista.isEmpty()) prefs.nomeLocal = nome
                prefs.kioskLocal = kiosk
                onSaved()
            },
            enabled = valid, modifier = Modifier.fillMaxWidth(),
        ) { Text("Salvar e atualizar lista") }
        OutlinedButton(onClick = { docsTab = 0 }, Modifier.fillMaxWidth()) { Text("Documentação do JSON e do app") }
        OutlinedButton(onClick = { docsTab = 1 }, Modifier.fillMaxWidth()) { Text("Exemplo de JSON") }
        OutlinedButton(onClick = onClose, Modifier.fillMaxWidth()) { Text("Cancelar") }
        TextButton(onClick = onExitApp, Modifier.fillMaxWidth()) { Text("Encerrar o HubWeb") }
    }

    // Em um diálogo, para as alterações ainda não salvas nesta tela não se perderem ao consultar a documentação.
    docsTab?.let { DocsDialog(initialTab = it, onClose = { docsTab = null }) }

    if (verTelemetria) {
        AlertDialog(
            onDismissRequest = { verTelemetria = false },
            title = { Text("Última telemetria enviada") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(telemetry.status ?: "", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        telemetry.ultimoEnvio ?: "Nada enviado ainda.",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    )
                }
            },
            confirmButton = { TextButton(onClick = { verTelemetria = false }) { Text("Fechar") } },
        )
    }

    if (confirmRemoveOwner) {
        AlertDialog(
            onDismissRequest = { confirmRemoveOwner = false },
            title = { Text("Remover device owner?") },
            text = {
                Text(
                    "O aparelho deixa de ser travado pelo HubWeb e o app poderá ser desinstalado. " +
                        "Para travar de novo será preciso rodar o comando do adb (aparelho sem contas).",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    releaseDeviceOwner(ctx)
                    isOwner = false
                    confirmRemoveOwner = false
                }) { Text("Remover") }
            },
            dismissButton = { TextButton(onClick = { confirmRemoveOwner = false }) { Text("Cancelar") } },
        )
    }
}

/** Sai do lock task e abre mão do device owner (único jeito de desinstalar o app sem restaurar de fábrica). */
@Suppress("DEPRECATION")
private fun releaseDeviceOwner(ctx: Context) {
    try { (ctx as? Activity)?.stopLockTask() } catch (_: Exception) {}
    ctx.getSystemService(DevicePolicyManager::class.java).clearDeviceOwnerApp(ctx.packageName)
}
