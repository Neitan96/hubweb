package br.com.hubweb

import android.Manifest
import android.app.ActivityManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import android.view.MotionEvent
import android.webkit.CookieManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebStorage
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlin.math.abs

enum class Screen { LAUNCHER, BROWSER, GECKO, SETTINGS }

class MainActivity : ComponentActivity() {

    private lateinit var prefs: Prefs
    private lateinit var repo: ConfigRepo
    private lateinit var pool: WebPool
    private lateinit var telemetry: Telemetry
    private lateinit var uso: RegistroUso
    private lateinit var tracker: Variaveis
    private lateinit var notif: Notificacoes
    private lateinit var conversa: Conversa
    private lateinit var comandos: Comandos
    private lateinit var gerencia: GerenciaServico
    private lateinit var cobertura: Cobertura
    private val avisos = AvisosTela()
    /** Entre onStart e onStop: o chat só atende com o HubWeb na tela. */
    private var emPrimeiroPlano by mutableStateOf(false)
    private lateinit var guarda: Guarda
    private lateinit var acesso: AcessoConfiguracoes
    private lateinit var tips: TipsRepo
    private lateinit var auth: Autenticacao
    /** Sistema que espera a identificação do colaborador (item, abrirEm, é popup). */
    private var entradaPendente by mutableStateOf<Triple<AppItem, String?, Boolean>?>(null)
    private lateinit var updater: AppUpdater
    /** FLAG_SECURE ligado agora (para a telemetria). */
    private var capturaBloqueada = false
    private var adiadoVersao by mutableStateOf("") // versão cujo aviso o usuário adiou ("Depois")
    private var autoVersao = "" // versão já tentada sozinha (device owner) nesta execução

    private var screen by mutableStateOf(Screen.LAUNCHER)
    /** A configuração que veio no APK, esperando alguém aceitar ou recusar. */
    private var ofertaApk by mutableStateOf<ConfigInicial?>(null)
    private var current by mutableStateOf<Entry?>(null)
    private var geckoItem by mutableStateOf<AppItem?>(null) // sistema aberto no motor GeckoView (protótipo)
    private var geckoPopup by mutableStateOf<AppItem?>(null) // botão flutuante aberto no GeckoView
    /** Esta abertura foi só para tirar o Gecko da memória. */
    private val geckoDescarregado by lazy { prefs.geckoDescarregado.also { if (it) prefs.geckoDescarregado = false } }
    private val usoAtalhos by lazy { UsoAtalhos(prefs) }
    /** Muda a cada abertura contada: a ordem dos atalhos é refeita. */
    private var aberturas by mutableStateOf(0)
    private val leitorIntent by lazy { LeitorIntent(applicationContext, ::leuPorIntent) }
    private val rotinasEstado by lazy { RotinasEstado(prefs) }
    private var autoItem by mutableStateOf<AppItem?>(null) // sistema cujo diálogo de atualização automática está aberto
    private var autoEscolhas by mutableStateOf(0) // muda quando o usuário escolhe (redesenha o ícone e o diálogo)
    private var calcEnabled by mutableStateOf(false)
    private var fabsOn by mutableStateOf<Set<String>>(emptySet())
    private var chatFab by mutableStateOf<Boolean?>(null)
    /** Muda quando os botões flutuantes são resetados: recria cada um, para esquecer a posição que estava na tela. */
    private var fabGeracao by mutableStateOf(0)
    private var showFabDialog by mutableStateOf(false)
    private var fabsLocked by mutableStateOf(false)
    private var popupEntry by mutableStateOf<Entry?>(null)
    private var crachaItem by mutableStateOf<AppItem?>(null)
    private var crachaError by mutableStateOf<String?>(null)
    private var crachaIdx by mutableStateOf(0) // detecção "cracha" em uso (o item pode ter várias detecções)

    // PIN por sistema (`pinSha256`): o sistema que espera o PIN (item, abrirEm, se é popup) e quando cada um foi liberado.
    private var pinPendente by mutableStateOf<Triple<AppItem, String?, Boolean>?>(null)
    private val pinOkEm = HashMap<String, Long>()
    private var pinFalhas = 0
    private var pinBloqueadoAte = 0L

    private val handler = Handler(Looper.getMainLooper())
    private var autoFeito = false // abrirAoEntrar já abriu o sistema nesta entrada no app
    private var lastInput = SystemClock.elapsedRealtime()

    // --- resultados de permissões / seletor de arquivos usados pelos WebViews ---
    private var cameraCb: ((Boolean) -> Unit)? = null
    private val cameraLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            cameraCb?.invoke(it); cameraCb = null
        }
    private val storageLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    // Leitor de códigos (câmera): o resultado é digitado no campo focado do site que pediu.
    private var scanCallback: ((String) -> Unit)? = null
    private val scanLauncher = registerForActivityResult(ScanContract()) { result ->
        val code = result.contents
        val cb = scanCallback
        scanCallback = null
        // Espera o app voltar ao primeiro plano antes de usar o código.
        if (!code.isNullOrEmpty() && cb != null) handler.postDelayed({ uso.interacao("leitura"); cb(code) }, 400)
    }

    /** Lê um código pela câmera e o digita no campo focado do sistema. */
    private fun scanFor(entry: Entry) = startScan { code ->
        try { KeyInjector.type(entry.webView, code, entry.item.leitorSufixo) } catch (_: Exception) {}
    }

    /** Lê um código pela câmera e o digita no campo focado do sistema aberto no Gecko (mais o sufixo do item). */
    private fun scanGecko(item: AppItem) = startScan { code -> runCatching { MotorGecko.digitarComSufixo(code, item.leitorSufixo) } }

    private fun startScan(onCode: (String) -> Unit) {
        scanCallback = onCode
        uso.segurar() // a câmera faz parte do uso do sistema
        scanLauncher.launch(
            ScanOptions()
                .setPrompt("Aponte a câmera para o código")
                .setBeepEnabled(true)
                .setOrientationLocked(false)
                // Lista explícita (1D + QR e outros 2D) em vez de ALL_CODE_TYPES.
                .setDesiredBarcodeFormats(
                    ScanOptions.ONE_D_CODE_TYPES + listOf(
                        ScanOptions.QR_CODE, ScanOptions.DATA_MATRIX, ScanOptions.PDF_417, "AZTEC",
                    ),
                ),
        )
    }

    private val locationLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { telemetry.kick() }
    private var fileCb: ValueCallback<Array<Uri>>? = null
    private val fileLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
            fileCb?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(r.resultCode, r.data))
            fileCb = null
        }

    private var geckoArquivoCb: ((Array<Uri>?) -> Unit)? = null
    private val geckoFileLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
            val cb = geckoArquivoCb
            geckoArquivoCb = null
            val d = r.data
            val uris: Array<Uri>? = if (r.resultCode != RESULT_OK || d == null) null else {
                val c = d.clipData
                if (c != null) Array(c.itemCount) { c.getItemAt(it).uri } else d.data?.let { arrayOf(it) }
            }
            cb?.invoke(uris)
        }

    /** Seletor de arquivos para o motor Gecko (o WebView usa o pickFile). */
    fun pickFileGecko(mimes: Array<String>, multiple: Boolean, cb: (Array<Uri>?) -> Unit) {
        geckoArquivoCb?.invoke(null)
        geckoArquivoCb = cb
        try {
            val tipos = mimes.filter { it.contains('/') }
            val i = Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(if (tipos.size == 1) tipos[0] else "*/*")
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple)
            if (tipos.size > 1) i.putExtra(Intent.EXTRA_MIME_TYPES, tipos.toTypedArray())
            uso.segurar()
            geckoFileLauncher.launch(i)
        } catch (e: Exception) {
            geckoArquivoCb = null
            cb(null)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        VigiaApp.criouTela()
        MotorGecko.activity = this
        prefs = Prefs(this)
        val temCamera = packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_CAMERA_ANY)
        acesso = AcessoConfiguracoes(
            prefs, { repo.seguranca?.configuracoes?.codigoSha256 },
            { temCamera && repo.seguranca?.configuracoes?.botaoCamera != false }, { aoLer -> startScan(aoLer) },
        )
        Relogio.iniciar(prefs) // hora do servidor para as programações
        AppLog.instalarCrash(prefs)
        ManagedConfig.apply(this, prefs) // URL e token vindos do MDM, antes de decidir a tela inicial
        resetSessionIfRebooted()
        GeckoPacote.ligar(this, prefs)
        repo = ConfigRepo(this, prefs).also {
            // A versão de prova já abre com um sistema em cada motor.
            if (BuildConfig.PROVA && !prefs.temFonte && ApkInicial.oferta(this, prefs, false) == null) it.salvarLocal(resources.openRawResource(R.raw.prova).bufferedReader().use { r -> r.readText() })
            it.loadCache()
            SegundoPlano.agendar(this, it.horasFechado)
            SegundoPlano.agendarTelemetria(this, it.telemetria)
            // Lista nova pode ligar/desligar o kiosk na hora (só com a tela em primeiro plano).
            it.onRemover = { removerTudo() }
            it.onApplied = {
                SegundoPlano.agendar(this, repo.horasFechado)
                SegundoPlano.agendarTelemetria(this, repo.telemetria)
                notif.reiniciar() // o bloco "notificacoes" pode ter mudado
                verificarBloqueio()
                if (emPrimeiroPlano) leitorIntent.aplicar(repo.leitorIntent)
                comandos.daLista()
                handler.postDelayed({ // a resposta de quem aplicou pelo painel sai antes de o servidor reiniciar
                    gerencia.verificar()
                    // Já com as regras novas: a tela pode apagar antes do próximo tick.
                    if (emPrimeiroPlano) prepararLocalizar() else gerencia.telaApagada()?.let { r -> ServicoGerencia.conferir(r) }
                }, 800)
                if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) applyKiosk()
                applyFabDefaults() // itens flutuantes novos na lista
                if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) abrirAuto() // 1ª abertura: a lista acabou de chegar
                telemetry.onConfigApplied() // primeira abertura: a lista acabou de chegar, envia a telemetria já
                tips.refresh(gatilho = "config") // o bloco "dicas" pode ter aparecido, mudado de URL ou saído da lista
            }
        }
        GeckoPacote.regra = { repo.atualizacao.gecko }
        Lentidao.regra = { repo.lentidao }
        Impressao.regra = { repo.impressoras }
        AreaTransferencia.config = { repo.seguranca?.limparAreaTransferencia }
        AreaTransferencia.vigiar(this)
        Downloads.iniciar(prefs)
        Downloads.config = { repo.downloads }
        Downloads.enviar = { sistema, dados -> handler.post { telemetry.sendEvent("download", sistema, tracker.login(sistema).orEmpty(), "sistema", null, dados = dados) } }
        Downloads.abrir = { uri, mime, nome -> handler.post { abrirBaixado(uri, mime, nome) } }
        tips = TipsRepo(this, prefs, repo).also { it.loadCache() }
        updater = AppUpdater(this, prefs, repo)
        // O MDM pode mudar a configuração gerenciada com o app aberto: aplica e busca a lista na hora.
        val filtroMdm = android.content.IntentFilter(android.content.Intent.ACTION_APPLICATION_RESTRICTIONS_CHANGED)
        if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(receiverMdm, filtroMdm, android.content.Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(receiverMdm, filtroMdm)
        Teclado.iniciar(prefs)
        Acessibilidade.iniciar(prefs)
        Acessibilidade.aoMudar = { pool.acessibilidade(it); MotorGecko.acessibilidade(it) }
        tracker = Variaveis(prefs)
        tracker.fixas = { repo.variaveisFixas }
        MotorGecko.tracker = tracker
        Injetor.ligar(repo, prefs, tracker)
        UrlVars.ligar(tracker, repo, prefs) // variáveis da urlInicial: {usuario}, {versaoLista}...
        pool = WebPool(this, prefs, tracker)
        telemetry = Telemetry(applicationContext, prefs, repo) {
            locationLauncher.launch(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
            )
        }
        telemetry.tracker = tracker
        notif = Notificacoes(this, prefs, repo, telemetry, ::abrirSistemaDaNotificacao)
        conversa = Conversa(
            pagina = { resources.openRawResource(R.raw.conversa).use { it.readBytes() } },
            naTela = { acao -> handler.post(acao) },
            depois = { ms, acao -> handler.postDelayed(acao, ms) },
            chamarAtencao = ::chamarAtencao,
            variavel = { nome -> tracker.valorExposto(nome) },
            imagem = { ref -> Recursos.resposta(applicationContext, ref) },
            css = { a -> a.textoCss(applicationContext) },
        )
        guarda = Guarda(this, prefs, repo)
        auth = Autenticacao(this, prefs, repo, telemetry, tracker)
        // Depois de a tela sair dos sistemas: com a página ainda aberta, ela gravaria de novo o que foi apagado.
        auth.aoSair = {
            handler.post {
                pool.descartarInjetados()
                MotorGecko.descartarInjetados()
                Injetor.saiu()
                AreaTransferencia.saiu(this)
                Downloads.saiuColaborador(this)
            }
        }
        uso = RegistroUso(
            applicationContext,
            config = { repo.registroUso },
            itemConfig = { nome -> repo.items.firstOrNull { it.nome == nome }?.uso ?: UsoItem() },
            quem = { j ->
                j.sistema?.let { tracker.login(it) } to auth.json()
            },
            enviar = telemetry::enviarUso,
        )
        RegistroUso.atual = uso
        auth.restaurar() // colaborador lembrado de antes de fechar o app (autenticacao.lembrar / lembrarColaborador)
        telemetry.colaborador = { auth.json() }
        AppLog.telemetry = telemetry
        Webhooks.config = { repo.webhooks }
        Webhooks.enviar = telemetry::enviarWebhook
        comandos = Comandos(prefs, repo, telemetry, rotinasEstado, avisos, Acoes())
        avisos.bloquear(prefs.telaBloqueada)
        comandosAparelho.aplicarBrilho()
        telemetry.aoResponder = respostaTelemetria::chegou
        notif.suspensa = { respostaTelemetria.suspensa(ItemAvisado.NOTIFICACOES) }
        gerencia = GerenciaServico(
            applicationContext, prefs, repo,
            GerenciaPonte(applicationContext, prefs, repo, tracker, telemetry, updater, acesso, comandos, ::abertosJson, ::capturarTela),
        )
        gerencia.verificar()
        cobertura = Cobertura(applicationContext, handler, { repo.cobertura.takeUnless { prefs.removido } }, { gerencia.externa() }, telemetry::enviarCobertura)
        AppLog.repo = repo
        AppLog.arquivo = java.io.File(filesDir, "historico.log")
        AppLog.contexto = { sistema -> contextoDeErro(sistema) }
        AppLog.enviarCrashPendente(prefs)
        Lentidao.enviar = { sistema, tipo, dados -> telemetry.sendEvent("lentidao", sistema, "", tipo, null, dados = dados) }
        VigiaApp.encerramentos(applicationContext, prefs)
        telemetry.estadoApp = EstadoApp(
            this, prefs, repo, tips, pool, acesso, guarda, updater, uso, notif, auth, comandos, rotinasEstado,
            tela = { screen.name.lowercase() }, sistemaAberto = { current?.item?.nome }, ultimoToque = { lastInput }, capturaBloqueada = { capturaBloqueada },
        )::json
        tracker.telemetry = telemetry
        calcEnabled = prefs.calcButton
        fabsOn = prefs.fabsOn
        chatFab = prefs.chatFab
        fabsLocked = prefs.fabsLocked
        applyFabDefaults() // lista já em cache
        if (!prefs.permsAsked) {
            prefs.permsAsked = true
            requestAllPermissions()
        }
        // Primeiro uso (sem URL e sem senha da lista): abre direto nas configurações.
        ofertaApk = ApkInicial.oferta(this, prefs, repo.lastUpdate > 0)
        limparApkCompartilhado(this)
        screen = if (ofertaApk == null && !prefs.temFonte && !acesso.pede && !prefs.removido) Screen.SETTINGS else Screen.LAUNCHER

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when (screen) {
                    Screen.BROWSER -> {
                        val wv = current?.webView
                        if (wv != null && wv.canGoBack()) wv.goBack() else closeBrowser()
                    }
                    Screen.GECKO -> if (!MotorGecko.voltar()) closeGecko()
                    Screen.SETTINGS -> screen = Screen.LAUNCHER
                    Screen.LAUNCHER -> if (!prefs.kiosk) finish()
                }
            }
        })

        setContent {
            MaterialTheme(colorScheme = lightColorScheme()) {
                LaunchedEffect(Unit) { repeat(2) { androidx.compose.runtime.withFrameNanos { } }; VigiaApp.desenhou() }
                // Gatilho "hub": toda vez que o launcher aparece (ao abrir o app e ao voltar de um sistema ou das configurações).
                LaunchedEffect(screen) {
                    if (screen == Screen.LAUNCHER) {
                        repo.refresh(gatilho = "hub")
                        tips.refresh(gatilho = "hub")
                    }
                }
                // Deixa o Gecko pronto com o hub parado, se algum sistema o usa: a primeira abertura fica mais rápida.
                LaunchedEffect(screen, repo.items, repo.prepararGecko, GeckoPacote.instalado) {
                    if (screen != Screen.LAUNCHER || repo.items.none { Motor.usaGecko(this@MainActivity, it) }) return@LaunchedEffect
                    kotlinx.coroutines.delay(1_500)
                    if (!geckoDescarregado && GeckoAbertura.preparar(repo.prepararGecko, repo.ramMb, GeckoPacote.travou(this@MainActivity))) runCatching { MotorGecko.aquecer(this@MainActivity) }
                }
                // Registro de uso (bloco `uso`): cada troca do que está na tela encerra um período e abre outro.
                val janela = janelaAtual()
                LaunchedEffect(janela, repo.registroUso) { uso.janela(janela) }
                // Captura de tela e gravação: bloqueadas no app todo (seguranca.bloquearCapturaTela) ou só em certos sistemas.
                LaunchedEffect(screen, current, geckoItem, popupEntry, geckoPopup, repo.seguranca) { aplicarCaptura() }
                // Atualização do app: device owner instala sozinho (no hub, para não derrubar um sistema em uso);
                // nos demais aparelhos o hub mostra o aviso.
                val novo = updater.nova
                // Também quando a lista muda a variante (`atualizacao.app.gecko`).
                LaunchedEffect(screen, updater.geckoPedido) {
                    if (screen == Screen.LAUNCHER) updater.verificar(gatilho = "hub")
                }
                // Versão + variante: a troca de Gecko não muda o número.
                val chaveNovo = novo?.let { "${it.versao}:${it.gecko}" }
                LaunchedEffect(screen, chaveNovo, updater.disponivel) {
                    if (screen == Screen.LAUNCHER && novo != null && updater.disponivel && updater.deviceOwner && (updater.automatico || updater.urgente) &&
                        autoVersao != chaveNovo
                    ) {
                        autoVersao = chaveNovo.orEmpty()
                        updater.instalar()
                    }
                }
                AppUpdateDialog(
                    updater,
                    mostrar = screen == Screen.LAUNCHER && (updater.automatico || updater.urgente) && !updater.deviceOwner && chaveNovo != adiadoVersao,
                    onDepois = { adiadoVersao = chaveNovo ?: "" },
                )
                ofertaApk?.let { c ->
                    OfertaApkDialog(
                        c,
                        onUsar = {
                            ApkInicial.usar(c, prefs, repo).also { erro -> if (erro == null) { ofertaApk = null; acoesConfiguracoes.salvar() } }
                        },
                        onRecusar = {
                            ApkInicial.recusar(this@MainActivity, prefs)
                            ofertaApk = null
                            if (!prefs.temFonte && !acesso.pede) screen = Screen.SETTINGS
                        },
                    )
                }
                val alertaAgora = notif.alerta
                val reduzir = alertaAgora != null && alertaAgora.reduzir
                Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                Surface(
                    Modifier.fillMaxSize().padding(
                        top = if (reduzir && alertaAgora!!.topo) notif.alturaReduzida else 0.dp,
                        bottom = if (reduzir && !alertaAgora!!.topo) notif.alturaReduzida else 0.dp,
                    ),
                ) {
                    val sistemas = repo.items
                    val atalhos = remember(sistemas, auth.colaborador, aberturas) {
                        AcoesAtalhos(sistemas, QuemAtalhos(auth.colaborador?.sistemas, usoAtalhos.de(auth.colaborador?.codigo)), ::recusarAtalho, ::abrirAtalho)
                    }
                    CompositionLocalProvider(LocalAtalhos provides atalhos) { when (screen) {
                        // Com `autenticacao.app`, a tela de entrada fica no lugar do hub até o colaborador se identificar.
                        Screen.LAUNCHER -> if (auth.exigeApp()) EntradaScreen(
                            repo = repo, auth = auth,
                            onScan = { startScan { code -> codigoLido(code) } },
                            onEntrar = ::entrarComCodigo,
                            acesso = acesso,
                            onSettings = ::abrirConfiguracoes,
                        ) else LauncherScreen(
                            repo = repo,
                            tips = tips,
                            acesso = acesso,
                            floatingOn = calcShown() || chatFlutuante() || repo.floating.any { it.obrigatorio || it.id in fabsOn },
                            onFloating = { showFabDialog = true },
                            onOpen = ::openApp,
                            onLimparCache = ::limparCacheSistema,
                            onRefresh = { repo.refresh(force = true, config = true) },
                            onSettings = ::abrirConfiguracoes,
                            colaborador = if (auth.config?.mostrarNome != false) auth.colaborador?.nome else null,
                            onSair = if (auth.colaborador != null && auth.config?.permitirSair != false) ({ auth.sair("manual"); fecharSistemas(); pinOkEm.clear() }) else null,
                            textoSair = auth.config?.textoSair ?: "Sair",
                        )
                        // Um sistema por vez: ao trocar direto por um atalho, dica e barra do anterior não ficam.
                        Screen.BROWSER -> current?.let { e -> key(e.item.id) {
                            BrowserScreen(
                                entry = e,
                                tips = tips,
                                onLauncher = ::closeBrowser,
                                onBack = { if (e.webView.canGoBack()) e.webView.goBack() },
                                onReload = {
                                    if (e.error != null || e.webView.url == null) e.webView.loadUrl(e.item.startUrl(this@MainActivity))
                                    else e.webView.reload()
                                },
                                onHome = { e.webView.loadUrl(e.item.startUrl(this@MainActivity)) },
                                onScan = if (e.item.leitorCamera) ({ scanFor(e) }) else null,
                                onUser = if (crachaIndex(e.item) >= 0) ({ askCracha(e.item) }) else null,
                                onAuto = autoEscolhas.let { _ -> pool.auto.botao(e.item) { autoItem = e.item } },
                            )
                        } }
                        Screen.GECKO -> geckoItem?.let {
                            MotorGecko.Tela(
                                it, it.startUrl(this@MainActivity), ::closeGecko,
                                onScan = if (it.leitorCamera) ({ scanGecko(it) }) else null,
                                onUser = if (crachaIndex(it) >= 0) ({ askCracha(it) }) else null,
                                onAuto = autoEscolhas.let { _ -> pool.auto.botao(it) { autoItem = it } },
                            )
                        }
                        Screen.SETTINGS -> SettingsScreen(
                            prefs = prefs,
                            repo = repo,
                            telemetry = telemetry,
                            tracker = tracker,
                            tips = tips,
                            updater = updater,
                            notif = notif,
                            guarda = guarda,
                            acesso = acesso,
                            gerencia = gerencia,
                            acoes = acoesConfiguracoes,
                        )
                    } }
                    // Botão flutuante da calculadora (escolha do usuário, sem senha); fica sobre o launcher e os sistemas.
                    if (calcShown() && screen != Screen.SETTINGS && !auth.exigeApp()) {
                        key(fabGeracao) {
                            CalculatorFab(
                                prefs = prefs,
                                onAbrir = { flutuanteAberto("calculadora", "Calculadora") },
                                onHide = { changeCalc(false) },
                                canHide = !repo.calculadora.obrigatoria,
                                travada = repo.calculadora.travada,
                                posicao = repo.calculadora.posicao,
                                userLocked = fabsLocked,
                            )
                        }
                    }
                    // URLs da lista como botões flutuantes: "obrigatorio" fica sempre ligado; as demais, por escolha do usuário.
                    if (screen != Screen.SETTINGS && !auth.exigeApp()) {
                        repo.floating.filter { it.obrigatorio || it.id in fabsOn }.forEachIndexed { i, item ->
                            key(item.id, fabGeracao) { ItemFab(prefs, item, slot = i + 1, userLocked = fabsLocked) { popupDeAtalho = null; openPopup(item) } }
                        }
                    }
                    // Ícone flutuante do chat (`conversa.flutuante`).
                    if (screen != Screen.SETTINGS && !auth.exigeApp() && !conversa.aberta && chatFlutuante()) {
                        key(fabGeracao) { ConversaFab(prefs, conversa, slot = repo.floating.size + 1, userLocked = fabsLocked) }
                    }
                    geckoPopup?.let { gi ->
                        MotorGecko.Popup(
                            gi, gi.startUrl(this@MainActivity), onClose = ::closePopup,
                            onScan = if (gi.leitorCamera) ({ scanGecko(gi) }) else null,
                            onUser = if (crachaIndex(gi) >= 0) ({ askCracha(gi) }) else null,
                        )
                    }
                    // Atualização automática: o usuário liga/desliga e escolhe o intervalo (só onde `atualizacaoAuto.usuarioPode`).
                    autoItem?.let { ai ->
                        AutoAtualizarDialog(
                            item = ai,
                            minutosAtual = autoEscolhas.let { pool.auto.minutos(ai) },
                            onEscolher = { m -> pool.auto.escolher(ai, m); pool.auto.marcar(ai.id); autoEscolhas++ },
                            onFechar = { autoItem = null },
                        )
                    }
                    // Identificação do colaborador para abrir um sistema (autenticar / autenticacao.sistemas).
                    entradaPendente?.let { (item, _, _) ->
                        EntradaDialog(
                            sistema = item.nome, auth = auth,
                            onScan = { startScan { code -> codigoLido(code) } },
                            onEntrar = ::entrarComCodigo,
                            onCancel = { entradaPendente = null; auth.limparErro() },
                        )
                    }
                    // PIN do sistema que o usuário tentou abrir.
                    pinPendente?.let { (item, abrirEm, popup) ->
                        PasswordDialog(
                            title = "PIN de ${item.nome}",
                            verify = { pw -> verificarPin(item, pw) },
                            onOk = {
                                pinOkEm[item.id] = SystemClock.elapsedRealtime()
                                pinPendente = null
                                if (popup) openPopup(item, true) else openApp(item, abrirEm, true)
                            },
                            onDismiss = { pinPendente = null },
                        )
                    }
                    avisoRequer?.let { (nome, texto) ->
                        androidx.compose.material3.AlertDialog(
                            onDismissRequest = { avisoRequer = null },
                            title = { androidx.compose.material3.Text(nome) },
                            text = { androidx.compose.material3.Text(texto) },
                            confirmButton = {
                                androidx.compose.material3.TextButton(onClick = { avisoRequer = null }) { androidx.compose.material3.Text("OK") }
                            },
                        )
                    }
                    popupEntry?.let { pe ->
                        PopupBrowser(
                            pe,
                            tips,
                            onClose = ::closePopup,
                            onScan = if (pe.item.leitorCamera) ({ scanFor(pe) }) else null,
                            onUser = if (crachaIndex(pe.item) >= 0) ({ askCracha(pe.item) }) else null,
                            faixa = { ConversaFaixa(conversa, assinaturaConversa()) },
                        )
                    }
                    if (showFabDialog) {
                        FloatingButtonsDialog(
                            calcEnabled = calcEnabled,
                            calcAvailable = repo.calculadora.habilitada,
                            calcForced = repo.calculadora.obrigatoria,
                            onCalc = ::changeCalc,
                            chatAvailable = conversa.config?.flutuante.let { it == "opcional" || it == "obrigatorio" },
                            chatForced = conversa.config?.flutuante == "obrigatorio",
                            chatEnabled = chatFlutuante(),
                            onChat = { chatFab = it; prefs.chatFab = it },
                            items = repo.floating,
                            enabledIds = fabsOn,
                            onToggle = { item, on -> changeFab(item, on) },
                            locked = fabsLocked,
                            onLock = { fabsLocked = it; prefs.fabsLocked = it },
                            onDismiss = { showFabDialog = false },
                        )
                    }
                    // Identificação por crachá (usuario.tipo = "cracha").
                    crachaItem?.let { item ->
                        CrachaDialog(
                            sistema = item.nome,
                            required = item.capturas.getOrNull(crachaIdx)?.crachaObrigatorio == true &&
                                tracker.get(item, crachaIdx) == null,
                            error = crachaError,
                            onSubmit = { submitCracha(item, it) },
                            onScan = { startScan { code -> submitCracha(item, code.trim()) } },
                            onCancel = { cancelCracha(item) },
                        )
                    }
                }
                // Mensagem nova do chat: faixa no topo, sem roubar o foco do sistema.
                ConversaFaixa(conversa, assinaturaConversa(), Modifier.align(Alignment.TopCenter))
                FaixaGerencia(gerencia.aviso, Modifier.align(Alignment.BottomStart))
                // Alerta (faixa no próprio app): por cima do app, ou reduzindo a tela dele (modo "reduzir").
                alertaAgora?.let { a ->
                    key(a.id) {
                        NotificacaoAlerta(
                            a, onFechar = { notif.ocultarAlerta("fechado") }, onAltura = { notif.alturaReduzida = it },
                            modifier = Modifier.align(if (a.topo) Alignment.TopCenter else Alignment.BottomCenter),
                        )
                    }
                }
                }
                // Chat pela rede local (bloco `conversa`): liga e desliga junto com a lista e com o app na tela.
                LaunchedEffect(repo.conversa, repo.gerencia, repo.bloqueado, repo.removido, emPrimeiroPlano) { aplicarConversa() }
                ConversaTela(conversa, assinaturaConversa())
                AvisosNaTela(applicationContext, avisos, acesso) { avisos.bloquear(null); prefs.telaBloqueada = "" }
                // Pop-up de notificação: janela por cima de qualquer tela.
                notif.popup?.let { p ->
                    key(p.id) {
                        NotificacaoPopup(p, onBotao = { b, t -> notif.responder(b, t, "botao") }, onFechar = { notif.responder(null, "", it) })
                    }
                }
            }
        }
    }

    /** Nome que assina as respostas do coletor: o colaborador identificado ou o nome do aparelho. */
    private fun assinaturaConversa() =
        auth.colaborador?.nome ?: prefs.nomeLista.ifEmpty { prefs.nomeLocal.ifEmpty { DeviceInfo.name(this) } }

    private fun aplicarConversa() {
        val nome = prefs.nomeLista.ifEmpty { prefs.nomeLocal.ifEmpty { DeviceInfo.name(this) } }
        conversa.aplicar(
            // Desativado pelo painel, o chat continua: é por ele que o servidor manda reativar.
            repo.conversa.takeIf { (!repo.bloqueado || repo.motivoBloqueio == "painel") && !repo.removido }, emPrimeiroPlano || ServicoGerencia.acordado,
            DeviceInfo.androidId(this).ifEmpty { nome }, nome, gerencia.externa(),
        )
    }

    /** Som e vibração de mensagem nova. */
    private fun chamarAtencao(cfg: ConversaConfig) {
        if (cfg.som) runCatching {
            android.media.RingtoneManager.getRingtone(this, android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION))?.play()
        }
        if (cfg.vibrar) vibrar(this, 400)
    }

    private val receiverMdm = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context, intent: android.content.Intent) {
            if (ManagedConfig.apply(this@MainActivity, prefs)) {
                repo.refresh(force = true, config = true)
                tips.refresh(force = true, config = true)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        emPrimeiroPlano = true
        handler.removeCallbacks(vigiaApagada)
        Teclado.colarDoLeitor = colarNaPagina
        leitorIntent.aplicar(repo.leitorIntent)
        // Com a tela apagada: chegou a hora, entrou no carregador, a bateria caiu...
        ServicoGerencia.aoMudar = { if (!emPrimeiroPlano) { gerencia.verificar(); aplicarConversa(); telemetry.foraDaTela(ServicoGerencia.acordado) } }
        aplicarConversa()
        if (repo.abrirAoEntrar?.quando == "sempre") autoFeito = false // voltou ao app: pode abrir de novo
        if (ManagedConfig.apply(this, prefs)) { // mudou enquanto o app estava parado
            repo.refresh(force = true, config = true)
            tips.refresh(force = true, config = true)
        }
        // Gatilho "abrir": o app foi aberto ou trazido para a frente. Cada busca só acontece se a lista permitir
        // esse gatilho e se o intervalo mínimo (atualizacao.sistemas / atualizacao.dicas) já passou.
        repo.refresh(gatilho = "abrir")
        tips.refresh(gatilho = "abrir")
        updater.verificar(gatilho = "abrir")
    }

    /** Liga ou desliga o que mantém o painel alcançável com a tela apagada, e pede a permissão que a lista quer. */
    private fun prepararLocalizar() {
        if ((gerencia.config()?.localizar?.pedirPermissao == true || repo.cobertura != null) && !pediuLocalizacao &&
            androidx.core.content.ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            pediuLocalizacao = true
            locationLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        } else if (!pediuBluetooth && repo.impressoras.any { it.bluetooth } && ImpressoraEnvio.faltaPermissao(this)) {
            pediuBluetooth = true
            if (android.os.Build.VERSION.SDK_INT >= 31) storageLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
        }
        val regras = gerencia.telaApagada()
        if (regras != null) ServicoGerencia.ligar(this, regras) else ServicoGerencia.desligar(this)
    }

    private var pediuLocalizacao = false
    private var pediuBluetooth = false

    /** Com o app fora da tela o tick não roda: confere aqui se o prazo acabou ou a lista mudou. */
    private val vigiaApagada = object : Runnable {
        override fun run() {
            gerencia.verificar()
            val regras = gerencia.telaApagada()
            if (regras == null) { ServicoGerencia.desligar(this@MainActivity); conversa.parar(); telemetry.foraDaTela(false); return }
            ServicoGerencia.conferir(regras)
            aplicarConversa()
            telemetry.foraDaTela(ServicoGerencia.acordado)
            handler.postDelayed(this, 60_000)
        }
    }

    override fun onStop() {
        emPrimeiroPlano = false
        leitorIntent.aplicar(null)
        if (gerencia.telaApagada() != null && ServicoGerencia.ativo) handler.postDelayed(vigiaApagada, 60_000)
        if (!ServicoGerencia.acordado) conversa.parar()
        telemetry.foraDaTela(gerencia.telaApagada() != null && ServicoGerencia.acordado)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        applyKiosk()
        current?.takeIf { screen == Screen.BROWSER }?.webView?.onResume()
        popupEntry?.webView?.onResume()
        AppStats.visivel(true)
        VigiaApp.naFrente(true)
        uso.voltou(janelaAtual())
        // Voltou de um app do aparelho aberto pelo hub: registra quanto tempo ficou nele.
        AppStats.fecharExterno()?.let { u ->
            AppLog.historico("app do aparelho ${u.nome} (${u.pacote}) → voltou ao HubWeb depois de ${u.ms / 1000} s")
            telemetry.sendEvent("app_fechado", u.nome, "", "pacote", null, null, null,
                org.json.JSONObject().put("pacote", u.pacote).put("segundos", u.ms / 1000))
        }
        UrmoboInfo.pedir(this) // nome/ID/serial do cadastro no Urmobo (se instalado); a resposta chega depois
        abrirAuto()
        telemetry.start()
        cobertura.iniciar()
        notif.iniciar()
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    override fun onPause() {
        handler.removeCallbacks(tick)
        AppStats.visivel(false)
        VigiaApp.naFrente(false)
        uso.saiu()
        telemetry.stop()
        cobertura.parar()
        notif.parar()
        guarda.parar()
        pool.pauseAll()
        CookieManager.getInstance().flush()
        Sessoes.gravar()
        super.onPause()
    }

    /** O que está na tela agora, para o registro de uso. */
    private fun janelaAtual(): Janela {
        val flutuante = popupEntry?.item ?: geckoPopup
        if (flutuante != null) return Janela("flutuante", flutuante.nome)
        val sistema = when (screen) {
            Screen.BROWSER -> current?.item
            Screen.GECKO -> geckoItem
            else -> null
        }
        return when {
            sistema != null -> Janela("sistema", sistema.nome)
            screen == Screen.SETTINGS -> Janela("configuracoes")
            else -> Janela("hub")
        }
    }

    override fun onDestroy() {
        try { unregisterReceiver(receiverMdm) } catch (_: Exception) {}
        UrlVars.limpar()
        Injetor.desligar()
        gerencia.parar()
        handler.removeCallbacks(tick)
        handler.removeCallbacks(vigiaApagada)
        comandosAparelho.pararSinais()
        ServicoGerencia.aoMudar = null
        if (Teclado.colarDoLeitor === colarNaPagina) Teclado.colarDoLeitor = null // a tela recriada já pode ter posto a dela
        telemetry.stop()
        ServicoGerencia.desligar(this)
        pool.destroyAll()
        super.onDestroy()
    }

    // Toques e teclas (inclusive leitor de código de barras em modo teclado) zeram o timeout.
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        lastInput = SystemClock.elapsedRealtime()
        RegistroUso.atual?.toque(ev)
        return super.dispatchTouchEvent(ev)
    }

    @android.annotation.SuppressLint("RestrictedApi") // o método é público no Android; só a cópia do androidx é marcada
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        lastInput = SystemClock.elapsedRealtime()
        if (BuildConfig.DEBUG) {
            android.util.Log.d("HubWebKeys", "key=${KeyEvent.keyCodeToString(event.keyCode)} action=${event.action} " +
                "uni=${event.unicodeChar} chars=${event.characters} dev=${event.deviceId} src=${event.source} " +
                "flags=${event.flags} meta=${event.metaState} rep=${event.repeatCount}")
        }
        if (codigoDasConfiguracoes(event)) return true
        if (leituraColada(event)) return true
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) RegistroUso.atual?.interacao("tecla")
        return super.dispatchKeyEvent(event)
    }

    private fun abrirConfiguracoes() {
        if (acesso.trancado) {
            android.widget.Toast.makeText(this, "Configurações bloqueadas: a lista ainda não trouxe a senha de administração.", android.widget.Toast.LENGTH_LONG).show()
        } else screen = Screen.SETTINGS
    }

    private val leituraNoHub = LeituraTeclado()

    /**
     * Bipar no hub o código de `seguranca.telaConfiguracoes.codigoSha256` abre as Configurações, sem senha. Vale para o
     * leitor em modo teclado (com Enter ou Tab no fim) e para os que colam com Ctrl+V. true = era o código.
     */
    private fun codigoDasConfiguracoes(event: KeyEvent): Boolean {
        val esperado = repo.seguranca?.configuracoes?.codigoSha256
        if (esperado == null || screen != Screen.LAUNCHER || popupEntry != null || geckoPopup != null) {
            leituraNoHub.limpar()
            return false
        }
        val agora = SystemClock.elapsedRealtime()
        val tecla = event.keyCode
        val lido = when {
            @Suppress("DEPRECATION")
            (event.action == KeyEvent.ACTION_MULTIPLE && tecla == KeyEvent.KEYCODE_UNKNOWN) ->
                @Suppress("DEPRECATION") leituraNoHub.caracteres(event.characters.orEmpty(), agora)
            event.action != KeyEvent.ACTION_DOWN -> null
            tecla == KeyEvent.KEYCODE_ENTER || tecla == KeyEvent.KEYCODE_NUMPAD_ENTER || tecla == KeyEvent.KEYCODE_TAB ->
                leituraNoHub.fim(agora)
            tecla == KeyEvent.KEYCODE_V && event.isCtrlPressed -> runCatching {
                getSystemService(android.content.ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text?.toString()?.trim()
            }.getOrNull()
            else -> {
                val c = event.unicodeChar
                if (c != 0 && !event.isCtrlPressed) leituraNoHub.caracteres(c.toChar().toString(), agora) else null
            }
        }
        return lido != null && abrePeloCodigo(lido)
    }

    /** [lido] é o código de `seguranca.telaConfiguracoes.codigoSha256`? Então abre as Configurações. */
    private fun abrePeloCodigo(lido: String): Boolean {
        if (!Senhas.confere(lido.trim(), repo.seguranca?.configuracoes?.codigoSha256)) {
            // Ajuda a achar o motivo: a leitura chegou, mas não é o código (o conteúdo não é registrado).
            AppLog.historico("hub → leitura de ${lido.trim().length} caracteres não confere com o código das configurações")
            return false
        }
        leituraNoHub.limpar()
        AreaTransferencia.leitorEntregou(this)
        AppLog.historico("configurações → abertas pelo código lido no hub")
        screen = Screen.SETTINGS
        return true
    }

    /** Trata o Ctrl+V do leitor, venha pela tela ou pela página antes do teclado do Android ([Teclado.antesDoTeclado]). */
    private fun leituraColada(event: KeyEvent): Boolean {
        if (!colarDoLeitor(event)) return false
        lastInput = SystemClock.elapsedRealtime()
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) RegistroUso.atual?.interacao("leitura")
        return true
    }

    /** Código que chegou por `leitor.intent`: vai para quem espera uma leitura ou, senão, para o campo em foco do sistema. */
    private fun leuPorIntent(codigo: String, sufixo: String?) {
        if (!emPrimeiroPlano) return
        lastInput = SystemClock.elapsedRealtime()
        Autoteste.leitura?.let { it(codigo); return }
        uso.interacao("leitura")
        val cracha = crachaItem
        val item = itemNaTela()
        when {
            cracha != null -> submitCracha(cracha, codigo)
            pinPendente != null || avisoRequer != null -> {} // há uma janela por cima: a página não está em uso
            entradaPendente != null || (screen == Screen.LAUNCHER && auth.exigeApp()) -> codigoLido(codigo)
            item != null -> {
                val e = popupEntry ?: current?.takeIf { screen == Screen.BROWSER && geckoPopup == null }
                val fim = sufixo ?: item.leitorSufixo
                if (e != null) runCatching { KeyInjector.type(e.webView, codigo, fim) } else runCatching { MotorGecko.digitarComSufixo(codigo, fim) }
            }
            screen == Screen.LAUNCHER && repo.seguranca?.configuracoes?.codigoSha256 != null -> abrePeloCodigo(codigo)
        }
    }

    private val colarNaPagina: (KeyEvent) -> Boolean = ::leituraColada

    /**
     * Coletores como o Daishin (MB_BarcodeTray) entregam o código copiando-o e mandando Ctrl+V. O Chrome trata esse atalho,
     * o WebView não: então o app cola o texto da área de transferência no campo focado da página.
     */
    private fun colarDoLeitor(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_V || !event.isCtrlPressed) return false
        val noGecko = screen == Screen.GECKO || geckoPopup != null
        val wv = current?.webView?.takeIf { screen == Screen.BROWSER }
        if (wv == null && !noGecko) return false
        if (event.action != KeyEvent.ACTION_DOWN) return true // o ACTION_UP do mesmo atalho também é engolido
        val texto = runCatching {
            val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
        }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return false
        AreaTransferencia.leitorEntregou(this)
        if (wv != null) { runCatching { KeyInjector.type(wv, texto, "") }; return true }
        return runCatching { MotorGecko.digitar(texto.filterNot { it.isISOControl() }.trim()) }.getOrDefault(false)
    }

    /** A resposta da telemetria: o que buscar quando o servidor avisa que mudou, e os comandos que vêm nela. */
    private val respostaTelemetria by lazy {
        RespostaTelemetria(prefs, repo, object : RespostaTelemetria.Acoes {
            override fun buscar(item: ItemAvisado, fim: (Boolean) -> Unit): Boolean = when (item) {
                ItemAvisado.LISTA, ItemAvisado.COMANDOS -> repo.buscarPorAviso(fim)
                ItemAvisado.DICAS -> tips.buscarPorAviso(fim)
                ItemAvisado.NOTIFICACOES -> notif.buscarPorAviso(fim)
                ItemAvisado.APP -> updater.verificar(gatilho = AppUpdater.GATILHO_AVISO, fim = fim)
            }
            override fun executar(comandos: List<Comando>, permite: (String) -> Boolean) = this@MainActivity.comandos.daTelemetria(comandos, permite)
        })
    }
    /** Última vez que as dicas e a versão do app foram conferidas com o aparelho parado. */
    private var conferidoEm = System.currentTimeMillis()

    /**
     * Aparelho parado: busca a lista de tempos em tempos; no hub, aproveita para conferir as dicas e a versão do app. Cada um
     * para enquanto a telemetria avisa o que mudou (`telemetria.resposta.periodica`).
     */
    private fun conferirParado() {
        val listaParada = respostaTelemetria.suspensa(ItemAvisado.LISTA)
        val buscou = repo.verificarAtraso(listaParada)
        val agora = System.currentTimeMillis()
        if (!buscou && !(listaParada && deveRepetir(conferidoEm, agora, repo.atualizacao.lista.repetirEfetivo, false, 0))) return
        if (screen != Screen.LAUNCHER) return
        conferidoEm = agora
        for (g in listOf("abrir", "hub")) {
            if (!respostaTelemetria.suspensa(ItemAvisado.DICAS)) tips.refresh(gatilho = g)
            if (!respostaTelemetria.suspensa(ItemAvisado.APP)) updater.verificar(gatilho = g)
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            val min = prefs.timeoutMin
            val idleMs = SystemClock.elapsedRealtime() - lastInput
            if (min > 0 && idleMs > min * 60_000L) {
                tracker.onTimeout(repo.items) // aparelho compartilhado: apaga os usuários por crachá e o que pedir limparNoTimeout
                pinOkEm.clear() // e os PINs liberados voltam a ser pedidos
                if (screen == Screen.BROWSER) closeBrowser()
                else if (screen == Screen.GECKO) closeGecko()
                else if (screen == Screen.SETTINGS) screen = Screen.LAUNCHER
            }
            if (auth.verificar(idleMs)) { fecharSistemas(); pinOkEm.clear() } // prazo da identificação do colaborador
            conversa.limpar({ tracker.valor(it) }, auth.colaborador?.codigo) // regras de `conversa.limpeza`
            repo.atualizarRelogio() // prazo de desativarSemListaHoras
            runCatching { guarda.verificar() } // rede permitida, cerca, aparelho adulterado, relógio
            // Configurações abertas e paradas por mais de `trancarAposMinutos`: voltam ao launcher (e pedem a senha de novo).
            val trancar = repo.seguranca?.configuracoes?.trancarAposMinutos ?: 0
            if (trancar > 0 && screen == Screen.SETTINGS && idleMs > trancar * 60_000L) {
                screen = Screen.LAUNCHER
                AppLog.historico("configurações → fechadas por inatividade ($trancar min)")
            }
            runCatching { Alertas.verificar(this@MainActivity, repo.alertas) }
            verificarBloqueio()
            runCatching { tracker.enviarPeriodicos() }
            runCatching { pool.verificarMudancas() } // urlInicial com variáveis que mudaram: volta à página inicial
            runCatching { conferirParado() }
            runCatching { Downloads.limparVencidos(this@MainActivity) }
            runCatching { atualizarAutomatico(idleMs) } // atualizacaoAuto dos sistemas
            runCatching { comandos.daRotina() } // rotinas programadas e comandos agendados pela gerência
            runCatching { gerencia.verificar(); prepararLocalizar() }
            runCatching { verificarGecko(idleMs) } // Gecko à parte: o que a lista manda baixar ou remover
            handler.postDelayed(this, 15_000)
        }
    }

    private fun verificarGecko(idleMs: Long) {
        val remover = GeckoPacote.verificar(this, updater.regra.espalharSegundos, System.currentTimeMillis()) { telemetry.enviarAgora() }
        // Com o motor em uso o app reinicia: só no hub e com o aparelho parado.
        // E sem cortar um arquivo que ainda está baixando ou uma impressão: tenta de novo no próximo tick.
        val ocupado = Downloads.emAndamento || Impressao.emAndamento
        if (remover && (!MotorGecko.iniciado || (screen == Screen.LAUNCHER && idleMs > 60_000 && !ocupado))) { removerGecko(); return }
        if (ocupado) return
        val livre = emPrimeiroPlano && !guardaAberta() && GeckoPacote.progresso < 0
        if (GeckoPacote.esperaReinicio && screen == Screen.LAUNCHER && idleMs > 60_000 && livre) {
            AppLog.historico("gecko → reiniciando para usar a versão nova")
            reiniciarProcesso(this)
            return
        }
        descarregarGecko(idleMs, livre)
    }

    /** Há algo por cima do hub ou uma pessoa identificada, que o reinício perderia? */
    private fun guardaAberta() = popupEntry != null || geckoPopup != null || crachaItem != null || pinPendente != null || entradaPendente != null || auth.colaborador != null

    /** `sistemas.descarregarGecko`. Reiniciar com `abrirAoEntrar` abriria o sistema de novo: aí só fecha as páginas. */
    private fun descarregarGecko(idleMs: Long, livre: Boolean) {
        val c = repo.descarregarGecko ?: return
        when (c.passo(screen == Screen.LAUNCHER && geckoPopup == null, idleMs, MotorGecko.paginas, MotorGecko.iniciado, livre && repo.abrirAoEntrar == null)) {
            GeckoParadoConfig.Passo.NADA -> Unit
            GeckoParadoConfig.Passo.FECHAR_PAGINAS -> {
                AppLog.historico("gecko → ${MotorGecko.paginas} página(s) fechada(s) por falta de uso")
                MotorGecko.fecharPaginas()
            }
            GeckoParadoConfig.Passo.REINICIAR -> {
                AppLog.historico("gecko → fora da memória por falta de uso")
                prefs.geckoDescarregado = true
                reiniciarProcesso(this)
            }
        }
    }

    /** Apaga o Gecko baixado, avisa a telemetria e, se o motor já tinha sido usado, reinicia o app. */
    private fun removerGecko() {
        fecharSistemas()
        val reiniciar = GeckoPacote.remover(this, MotorGecko.iniciado)
        telemetry.enviarAgora()
        if (reiniciar) handler.postDelayed({ reiniciarProcesso(this) }, 1_500) // dá tempo de responder a quem pediu
    }

    /** Atualização automática: WebView pelo pool; o Gecko (só o sistema da tela) por aqui. */
    private fun atualizarAutomatico(idleMs: Long) {
        pool.atualizarAutomatico(if (screen == Screen.BROWSER) current else null, idleMs)
        val gi = geckoItem?.takeIf { screen == Screen.GECKO } ?: return
        val min = pool.auto.minutos(gi)
        val agora = SystemClock.elapsedRealtime()
        if (!AtualizacaoAutoConfig.deveAtualizar(gi.atualizacaoAuto, min, pool.auto.desde(gi.id, agora), agora, idleMs, true)) return
        pool.auto.marcar(gi.id, agora)
        AppLog.historico("${gi.nome} → atualização automática (a cada $min min)")
        MotorGecko.recarregar(if (gi.atualizacaoAuto.paginaInicial) gi.startUrl(this) else null)
    }

    /**
     * `abrirAoEntrar` da lista: abre o sistema escolhido ao entrar no app. Só age no launcher (não tira o usuário das
     * Configurações nem de um sistema), uma vez por entrada, e espera o crachá/primeiro uso resolver (sem lista, sem sistema).
     */
    private fun abrirAuto() {
        val a = repo.abrirAoEntrar ?: return
        if (autoFeito || screen != Screen.LAUNCHER || crachaItem != null) return
        val item = repo.items.firstOrNull { it.nome.equals(a.sistema, ignoreCase = true) } ?: return
        autoFeito = true
        openApp(item, a.url)
    }

    /** O ícone flutuante do chat está ligado? Obrigatório pela lista, ou opcional e escolhido pelo usuário. */
    private fun chatFlutuante(): Boolean {
        val c = conversa.config ?: return false
        return when (c.flutuante) {
            "obrigatorio" -> true
            "opcional" -> chatFab ?: c.flutuanteInicial
            else -> false
        }
    }

    /** A calculadora aparece: a lista a habilita e ela é obrigatória ou o usuário a ligou. */
    private fun calcShown(): Boolean {
        val c = repo.calculadora
        return !repo.bloqueado && c.habilitada && (c.obrigatoria || calcEnabled)
    }

    /** Aparelho desativado (pela lista ou por ficar sem ela): fecha o que estiver aberto e solta os sistemas da memória. */
    private fun verificarBloqueio() {
        verificarHorarios()
        if (!repo.bloqueado) return
        if (screen == Screen.BROWSER) closeBrowser()
        if (screen == Screen.GECKO) closeGecko()
        if (popupEntry != null || geckoPopup != null) closePopup()
        showFabDialog = false
        crachaItem = null
        pool.destroyAll()
    }

    private val acoesConfiguracoes by lazy {
        AcoesConfiguracoes(
            salvar = {
                applyKiosk()
                notif.reiniciar()
                repo.refresh(force = true, config = true)
                screen = Screen.LAUNCHER
            },
            atualizar = {
                repo.refresh(force = true, config = true)
                tips.refresh(force = true, config = true)
            },
            fechar = { screen = Screen.LAUNCHER },
            encerrar = ::exitApp,
            reiniciar = { fecharSistemas(); pool.destroyAll(); handler.post { recreate() } },
            lerCodigo = { aoLer -> startScan(aoLer) },
            limparSistema = ::apagarSistema, // pelas Configurações vale para qualquer item, com ou sem permitirLimparCache
            limparTudo = { fecharSistemas(); limparDadosWeb(); tracker.limparTudo() },
        )
    }

    private fun apagarSistema(item: AppItem) {
        runCatching { pool.limparSistema(item) }
        runCatching { MotorGecko.limparSistema(item) }
        runCatching { tracker.limparItem(item, "limparCache") }
        android.widget.Toast.makeText(this, "Cache de ${item.nome} apagado", android.widget.Toast.LENGTH_LONG).show()
        AppLog.historico("${item.nome}: cache e login apagados")
    }

    /** Segurar o cartão por 3 s (item com `permitirLimparCache`): apaga o cache e os dados do sistema, WebView ou Gecko. */
    private fun limparCacheSistema(item: AppItem) {
        if (!item.permitirLimparCache) return
        if (screen != Screen.LAUNCHER) return
        runCatching { pool.limparSistema(item) }
        runCatching { MotorGecko.limparSistema(item) }
        runCatching { tracker.limparItem(item, "limparCache") }
        runCatching { window.decorView.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS) }
        android.widget.Toast.makeText(this, "Cache de ${item.nome} apagado", android.widget.Toast.LENGTH_LONG).show()
        AppLog.alerta("cache_limpo", "${item.nome} (pelo usuário)")
    }

    private fun precisaPin(item: AppItem): Boolean {
        if (item.pinSha256 == null) return false
        val ok = pinOkEm[item.id] ?: return true
        return item.pinValidadeMin <= 0 || SystemClock.elapsedRealtime() - ok >= item.pinValidadeMin * 60_000L
    }

    /** null se o PIN confere; senão a mensagem de erro. 5 erros bloqueiam os PINs por 5 min. */
    private fun verificarPin(item: AppItem, pw: String): String? {
        val agora = System.currentTimeMillis()
        if (agora < pinBloqueadoAte) return "Muitas tentativas. Aguarde ${(pinBloqueadoAte - agora) / 60_000 + 1} min."
        if (Senhas.confere(pw, item.pinSha256)) {
            pinFalhas = 0
            return null
        }
        pinFalhas++
        val pc = repo.seguranca?.pin ?: PinConfig()
        if (pinFalhas >= pc.tentativasMaximas) {
            pinFalhas = 0
            pinBloqueadoAte = agora + pc.bloqueioMinutos * 60_000L
            return "PIN incorreto. Bloqueado por ${pc.bloqueioMinutos} min."
        }
        return "PIN incorreto ($pinFalhas/${pc.tentativasMaximas})."
    }

    /** FLAG_SECURE: sem captura de tela, gravação nem miniatura nos recentes, no app todo ou no sistema aberto. */
    private fun aplicarCaptura() {
        val aberto = when (screen) {
            Screen.BROWSER -> current?.item
            Screen.GECKO -> geckoItem
            else -> null
        }
        val seguro = repo.seguranca?.bloquearCapturaTela == true || aberto?.bloquearCaptura == true ||
            popupEntry?.item?.bloquearCaptura == true || geckoPopup?.bloquearCaptura == true
        capturaBloqueada = seguro
        if (seguro) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
    }

    /** Botão "abrirSistema" de um pop-up: abre o sistema da lista (pede o PIN, se ele tiver). Devolve o motivo se não deu. */
    private fun abrirSistemaDaNotificacao(nome: String, url: String?): String? {
        val item = repo.items.firstOrNull { it.nome.equals(nome, ignoreCase = true) } ?: return "sistema não encontrado ou fora do horário"
        if (faltaVariavel(item)) return "variável não preenchida"
        openApp(item, url)
        return null
    }

    private val comandosAparelho by lazy { ComandosAparelho(this, prefs, repo) }

    /** O que os comandos (da lista, das rotinas e da gerência) fazem nesta tela. */
    private inner class Acoes : AcoesComando {
        override fun voltarAoHub() = fecharSistemas()
        override fun abrirSistema(nome: String?, url: String?): String {
            val item = repo.items.firstOrNull { it.nome.equals(nome, ignoreCase = true) }
            return when {
                item == null -> "sistema não encontrado ou fora do horário"
                screen != Screen.LAUNCHER -> Comandos.EM_USO
                requisitoPendente(item) != null -> "variável não preenchida"
                else -> { openApp(item, url, pinOk = true); Comandos.OK }
            }
        }
        override fun recarregarPagina(url: String?): String {
            val item = itemNaTela() ?: return "nenhum sistema na tela"
            if (url != null && !item.allows(Uri.parse(url))) return "endereço fora de urlPermitida de ${item.nome}"
            val e = popupEntry ?: current?.takeIf { screen == Screen.BROWSER }
            if (e != null) { if (url != null) e.webView.loadUrl(url) else e.webView.reload(); return Comandos.OK }
            return if (MotorGecko.recarregar(url)) Comandos.OK else "nenhum sistema na tela"
        }
        override fun limparDados() { fecharSistemas(); limparDadosWeb(); tracker.limparTudo() }
        override fun limparSistema(nome: String?): String {
            val item = repo.items.firstOrNull { it.nome.equals(nome, ignoreCase = true) } ?: return "sistema não encontrado ou fora do horário"
            if (itemNaTela()?.id == item.id) fecharSistemas()
            apagarSistema(item)
            return Comandos.OK
        }
        /** Só o cache de arquivos: os logins continuam. */
        override fun limparCache() {
            android.webkit.WebView(this@MainActivity).apply { clearCache(true); destroy() }
            MotorGecko.limparCache()
        }
        override fun encerrarSessao(): String {
            if (auth.colaborador == null) return "ninguém identificado"
            fecharSistemas()
            auth.sair("administracao")
            return Comandos.OK
        }
        override fun definirVariavel(c: Comando) =
            tracker.definir(c.variavel, UrlVars.expandir(c.valor, this@MainActivity, null, paraUrl = false), c.manter, c.envio, c.envioSegundos)
        override fun resetarFlutuantes() = this@MainActivity.resetarFlutuantes()
        override fun atualizarApp(): String {
            updater.verificar(force = true)
            handler.postDelayed({ if (updater.disponivel) updater.instalar() }, 15_000)
            return "verificando"
        }
        override fun instalarGecko(aoFim: (String) -> Unit) =
            GeckoPacote.instalar(this@MainActivity) { aoFim(it); telemetry.enviarAgora() }
        override fun removerGecko(): String = when {
            BuildConfig.GECKO -> "o Gecko faz parte deste app: troque pelo app padrão (atualizacao.app.gecko)"
            GeckoPacote.progresso >= 0 -> { GeckoPacote.cancelar(); "download cancelado" }
            !GeckoPacote.instalado -> "o Gecko não está instalado"
            repo.atualizacao.gecko.instalar == true -> "a lista manda manter o Gecko (atualizacao.gecko.instalar)"
            else -> { this@MainActivity.removerGecko(); Comandos.OK }
        }
        override val aparelho get() = comandosAparelho
        override fun fecharSistema(nome: String?): String {
            val item = repo.items.firstOrNull { it.nome.equals(nome, ignoreCase = true) } ?: return "sistema não encontrado ou fora do horário"
            val naTela = itemNaTela()?.id == item.id
            if (naTela) fecharSistemas()
            return if (pool.fechar(item) || naTela) Comandos.OK else "o sistema não estava aberto"
        }
        override fun desativarSistemas(mensagem: String?): String {
            repo.desativarPeloPainel(mensagem)
            verificarBloqueio()
            return Comandos.OK
        }
        override fun tocarAudio(url: String, aoFim: (String) -> Unit) = notif.tocarComando(url, aoFim)
        override fun imprimir(t: Trabalho, aoFim: (String) -> Unit) {
            // Sempre depois de o comando ficar registrado como "imprimindo".
            handler.post { Impressao.pedir(this@MainActivity, t, null, aoFim) }
        }
        override fun apagarConversa(canal: String): String {
            val alvos = conversa.canais.filter { canal.isEmpty() || it.config.id.equals(canal, true) || it.config.nome.equals(canal, true) }
            if (alvos.isEmpty()) return if (canal.isEmpty()) "o chat está desligado" else "canal não encontrado"
            alvos.forEach(conversa::apagar)
            return Comandos.OK
        }
        override fun apagarVariaveis() = "ok: ${tracker.limparMenosAutenticacao()} apagadas"
        override fun notificar(c: Comando, aoFim: (String) -> Unit) = notif.notificar(c, aoFim)
        override fun consultarNotificacoes(aoFim: (String) -> Unit) = notif.consultarAgora(aoFim)
        override fun fecharAvisos(): String {
            val mensagens = avisos.fecharTudo()
            comandosAparelho.calar()
            return if (notif.fecharNaTela() || mensagens) Comandos.OK else "nenhum aviso na tela"
        }
        /** Configurações, PIN dos sistemas e identificação do colaborador. */
        override fun liberarConfiguracoes(): String {
            prefs.liberarAcesso()
            prefs.authBloqueadoAte = 0
            pinFalhas = 0
            pinBloqueadoAte = 0
            return Comandos.OK
        }
        override fun usarServidor(aoFim: (String) -> Unit): String {
            if (!prefs.modoLocal) return "já usa o servidor"
            if (prefs.configUrl.isBlank()) return "sem a URL da lista"
            repo.usarServidor()
            return repo.buscarAgora(aoFim)
        }
        override fun reiniciarApp() {
            fecharSistemas()
            pool.destroyAll()
            handler.postDelayed({ recreate() }, 800) // dá tempo de a gerência responder a quem pediu
        }
        override fun recarregarLista(aoFim: (String) -> Unit): String {
            tips.refresh(force = true, config = true)
            return repo.buscarAgora(aoFim)
        }
        override fun enviarTelemetria() = telemetry.enviarAgora()
        override fun digitar(texto: String, sufixo: String): String {
            itemNaTela() ?: return "nenhum sistema na tela"
            val e = popupEntry ?: current?.takeIf { screen == Screen.BROWSER }
            if (e != null) { KeyInjector.type(e.webView, texto, sufixo); return Comandos.OK }
            return if (MotorGecko.digitarComSufixo(texto, sufixo)) Comandos.OK else "nenhum campo para digitar"
        }
        override fun ehMeu(c: Comando) = Comando.alcanca(
            c.alvo, listOfNotNull(DeviceInfo.serial(this@MainActivity), DeviceInfo.androidId(this@MainActivity), DeviceInfo.name(this@MainActivity), DeviceInfo.nomeApp(this@MainActivity)),
            repo.grupo, repo.etiquetas,
        )
        override fun ociosoMs() = SystemClock.elapsedRealtime() - lastInput
    }

    /** O sistema na frente (o flutuante, se houver um aberto); null no hub e nas Configurações. */
    private fun itemNaTela(): AppItem? = popupEntry?.item ?: geckoPopup ?: when (screen) {
        Screen.BROWSER -> current?.item
        Screen.GECKO -> geckoItem
        else -> null
    }

    /** Sistemas na memória e o da tela, com o endereço sem a parte que pode ter dados pessoais. */
    private fun abertosJson(): org.json.JSONArray = org.json.JSONArray().apply {
        val frente = itemNaTela()
        val memoria = pool.enderecos()
        memoria.forEach { (nome, url) -> put(org.json.JSONObject().put("nome", nome).put("url", AppLog.limpa(url) ?: org.json.JSONObject.NULL).put("naTela", nome == frente?.nome)) }
        if (frente != null && memoria.none { it.first == frente.nome }) put(
            org.json.JSONObject().put("nome", frente.nome).put("url", AppLog.limpa(popupEntry?.webView?.url ?: MotorGecko.endereco()) ?: org.json.JSONObject.NULL).put("naTela", true),
        )
    }

    private fun capturarTela(pronto: (android.graphics.Bitmap?, String?) -> Unit) {
        when {
            capturaBloqueada -> pronto(null, "A captura está bloqueada pela lista (bloquearCaptura).")
            !emPrimeiroPlano -> pronto(null, "O app não está na tela.")
            screen == Screen.SETTINGS -> pronto(null, "As Configurações estão abertas: a captura mostraria senhas e tokens.")
            else -> Captura.tirar(this, screen == Screen.GECKO || geckoPopup != null) { b, motivo ->
                pronto(b, motivo)
                if (b != null) android.widget.Toast.makeText(this, "A administração capturou esta tela", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }

    /** Bloco `erro.contexto` dos eventos de erro e alerta: onde, em que aparelho e em que condição a falha aconteceu. */
    private fun contextoDeErro(sistema: String?): org.json.JSONObject {
        val nulo = org.json.JSONObject.NULL
        val item = repo.items.firstOrNull { it.nome == sistema }
        return org.json.JSONObject().apply {
            put("app", runCatching { updater.versaoInstalada }.getOrDefault("?"))
            put("webview", Motor.versaoWebView(this@MainActivity).ifEmpty { null } ?: nulo)
            put("android", "${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})")
            put("modelo", DeviceInfo.model())
            put("serial", DeviceInfo.serial(this@MainActivity))
            put("tela", screen.name.lowercase())
            put("sistemaAberto", current?.item?.nome ?: geckoItem?.nome ?: nulo)
            put("motor", item?.let { if (Motor.usaGecko(this@MainActivity, it)) "gecko" else "webview" } ?: nulo)
            put("urlAtual", AppLog.limpa(current?.webView?.url) ?: nulo)
            put("usuario", item?.let { tracker.login(it.nome) } ?: nulo)
            put("rede", runCatching { telemetry.network() }.getOrNull() ?: nulo)
            put("abertoHaSegundos", (SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime()) / 1000)
            put("ultimoToqueHaSegundos", (SystemClock.elapsedRealtime() - lastInput) / 1000)
            put("lista", org.json.JSONObject().put("aplicadaEm", if (repo.lastUpdate > 0) DeviceStats.iso(repo.lastUpdate) else nulo)
                .put("erro", repo.error ?: nulo).put("versao", repo.versaoLista ?: nulo))
            runCatching {
                val bat = registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val n = bat?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val e = bat?.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100) ?: 100
                if (n >= 0) put("bateriaPercentual", n * 100 / e)
                put("carregando", (bat?.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0)
            }
            runCatching {
                val mi = android.app.ActivityManager.MemoryInfo()
                getSystemService(ActivityManager::class.java).getMemoryInfo(mi)
                put("ramLivreMb", mi.availMem / (1024 * 1024)); put("poucaMemoria", mi.lowMemory)
                put("armazenamentoLivreMb", android.os.StatFs(filesDir.path).availableBytes / (1024 * 1024))
            }
        }
    }

    private fun fecharSistemas() {
        runCatching { closePopup() }
        runCatching { if (screen == Screen.BROWSER) closeBrowser() }
        runCatching { if (screen == Screen.GECKO) closeGecko() }
        crachaItem = null
        pinPendente = null
    }

    /** Cookies, armazenamento e cache dos sistemas (WebView e Gecko), com os sistemas fechados. */
    private fun limparDadosWeb() {
        runCatching { pool.destroyAll() }
        runCatching {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
            android.webkit.WebStorage.getInstance().deleteAllData()
            Sessoes.limparSeparados()
            @Suppress("DEPRECATION")
            android.webkit.WebViewDatabase.getInstance(this).apply { clearHttpAuthUsernamePassword(); clearFormData() }
        }
        runCatching { MotorGecko.limparDados() }
    }

    /** Sistema aberto cuja janela de `horarios` acabou: volta ao hub (o item some da lista enquanto estiver fora do horário). */
    private fun verificarHorarios() {
        val ids = repo.items.map { it.id }.toSet()
        if (screen == Screen.BROWSER && current?.item?.id?.let { it !in ids } == true) closeBrowser()
        if (screen == Screen.GECKO && geckoItem?.id?.let { it !in ids } == true) closeGecko()
        if ((popupEntry?.item?.id ?: geckoPopup?.id)?.let { it !in ids } == true) closePopup()
    }

    /**
     * `remover` da lista: volta o app ao estado de recém-instalado. Apaga URL, token, senha, escolhas, cache da lista,
     * imagens, cookies e dados dos sistemas (WebView e Gecko). Mantém só o serial do aparelho. Em seguida recria a tela.
     */
    private fun removerTudo() {
        runCatching { closePopup() }
        runCatching { if (screen == Screen.BROWSER) closeBrowser() }
        runCatching { if (screen == Screen.GECKO) closeGecko() }
        runCatching { pool.destroyAll() }
        Downloads.aoRemover(this)
        prefs.resetar()
        uso.apagar()
        runCatching { filesDir.listFiles()?.forEach { if (it.name != "mozilla" && it.name != "gecko-motor") it.deleteRecursively() } }
        runCatching { cacheDir.listFiles()?.forEach { it.deleteRecursively() } }
        limparDadosWeb()
        recreate()
    }

    /** Volta os botões flutuantes ao que a lista define (`inicial`, `flutuanteInicial` e posições). */
    private fun resetarFlutuantes() {
        prefs.resetarFlutuantes()
        calcEnabled = prefs.calcButton
        fabsOn = prefs.fabsOn
        chatFab = null
        fabsLocked = false
        applyFabDefaults()
        fabGeracao++
    }

    private fun changeCalc(on: Boolean) {
        calcEnabled = on
        prefs.calcButton = on
    }

    /**
     * O Android não pede permissões na instalação; o jeito mais próximo é pedir tudo na primeira abertura:
     * localização (telemetria), câmera (sistemas com câmera) e, no Android 9 ou anterior, armazenamento (downloads).
     * O que for negado continua sendo pedido sob demanda quando o recurso for usado.
     */
    private fun requestAllPermissions() {
        val wanted = buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            add(Manifest.permission.CAMERA)
            if (android.os.Build.VERSION.SDK_INT < 29) add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (wanted.isNotEmpty()) locationLauncher.launch(wanted.toTypedArray())
    }

    /**
     * Botões flutuantes opcionais: na primeira vez que um item aparece na lista, `flutuanteInicial` decide se já vem
     * ligado; depois vale só a escolha do usuário (mudar o JSON não religa nem desliga o que ele escolheu).
     * Idem para a calculadora com `calculadoraInicial`. Itens `obrigatorio` ficam sempre ligados.
     */
    private fun applyFabDefaults() {
        val seen = prefs.fabsSeen
        var novos = seen
        var on = fabsOn
        for (item in repo.floating) {
            if (item.id in novos) continue
            novos = novos + item.id
            if (item.flutuanteInicial && !item.obrigatorio) on = on + item.id
        }
        if (novos != seen) {
            prefs.fabsSeen = novos
            if (on != fabsOn) {
                fabsOn = on
                prefs.fabsOn = on
            }
        }
        val calc = repo.calculadora.inicial
        if (calc != null && !prefs.calcInitialApplied) {
            prefs.calcInitialApplied = true
            changeCalc(calc)
        }
    }

    private fun changeFab(item: AppItem, on: Boolean) {
        fabsOn = if (on) fabsOn + item.id else fabsOn - item.id
        prefs.fabsOn = fabsOn
    }

    /**
     * Um botão flutuante foi aberto: manda o evento `flutuante_aberto` (um por abertura; sem rede entra na fila).
     * [tipo]: `sistema` (popup), `app` (app do aparelho) ou `calculadora`. `eventos.flutuantes: false` desliga.
     */
    private fun flutuanteAberto(tipo: String, nome: String, pacote: String? = null) {
        AppLog.historico("botão flutuante $nome → aberto")
        if (repo.eventos?.flutuantes == false) return
        val login = tracker.login(nome).orEmpty()
        telemetry.sendEvent("flutuante_aberto", nome, login, "flutuante", null, null, null,
            org.json.JSONObject().put("tipo", tipo).put("pacote", pacote ?: org.json.JSONObject.NULL))
    }

    /** Sistema cujo pop-up foi pedido por um atalho: não conta como botão flutuante. */
    private var popupDeAtalho: String? = null

    /** Atalho de [BarraAtalhos]: abre por cima do sistema atual ou no lugar dele, com as mesmas regras do hub. */
    private fun abrirAtalho(item: AppItem, popup: Boolean) {
        AppLog.historico("atalho ${item.nome} → ${if (popup) "pop-up" else "direto"}")
        popupDeAtalho = if (popup) item.id else null
        if (popup) openPopup(item) else openApp(item)
    }

    private fun recusarAtalho(item: AppItem, motivo: String) {
        AppLog.historico("atalho ${item.nome} → fora dos sistemas do colaborador")
        avisoRequer = item.nome to motivo
    }

    /** Conta a abertura para `atalhos.ordem: "uso"`; sem essa ordem na lista, nada é guardado. */
    private fun contarAbertura(item: AppItem) {
        if (repo.items.none { it.atalhos?.porUso == true }) return
        usoAtalhos.abriu(item.nome, auth.colaborador?.codigo)
        aberturas++
    }

    private fun openPopup(item: AppItem, pinOk: Boolean = false) {
        if (pedirEntrada(item, null, true)) return
        if (faltaVariavel(item)) return
        if (!pinOk && precisaPin(item)) { pinPendente = Triple(item, null, true); return }
        contarAbertura(item)
        // App do aparelho: não há como mostrá-lo num popup; o botão é um atalho que abre o app em tela cheia.
        if (item.pacote != null) { if (abrirPacote(item) && popupDeAtalho != item.id) flutuanteAberto("app", item.nome, item.pacote); return }
        // Motor GeckoView (protótipo): o popup também usa o Gecko; sem ele nesta build, abre no WebView.
        if (Motor.usaGecko(this, item)) {
            geckoPopup = item
            if (popupDeAtalho != item.id) flutuanteAberto("sistema", item.nome)
            if (needsCracha(item)) askCracha(item)
            return
        }
        val e = pool.popup(item)
        popupEntry = e
        pool.setPopupActive(e)
        if (popupDeAtalho != item.id) flutuanteAberto("sistema", item.nome)
        if (needsCracha(item)) askCracha(item)
    }

    // --- identificação por crachá ---

    /** Posição da captura "cracha" do item que ainda está vazia ou, com todas preenchidas, da primeira (ou -1). */
    private fun crachaIndex(item: AppItem): Int {
        val crachas = item.capturas.indices.filter { item.capturas[it].tipo == "cracha" }
        return crachas.firstOrNull { tracker.get(item, it) == null } ?: crachas.firstOrNull() ?: -1
    }

    private fun needsCracha(item: AppItem): Boolean {
        val idx = crachaIndex(item)
        return idx >= 0 && tracker.get(item, idx) == null
    }

    private fun askCracha(item: AppItem) {
        crachaError = null
        crachaIdx = crachaIndex(item)
        crachaItem = item
    }

    private fun submitCracha(item: AppItem, code: String) {
        val re = item.capturas.getOrNull(crachaIdx)?.regex
        if (re != null && !runCatching { Regex(re).matches(code) }.getOrDefault(true)) {
            crachaError = "Formato inválido"
            return
        }
        crachaError = null
        crachaItem = null
        tracker.report(item, crachaIdx, code, "cracha", novo = true) // ler o mesmo crachá de novo é um novo login
        if (needsCracha(item)) askCracha(item) // o item pede mais de um código
    }

    private fun cancelCracha(item: AppItem) {
        crachaItem = null
        crachaError = null
        // Identificação obrigatória e ainda sem usuário: não deixa usar o sistema.
        if (item.capturas.getOrNull(crachaIdx)?.crachaObrigatorio == true && tracker.get(item, crachaIdx) == null) {
            if (current?.item?.id == item.id) closeBrowser()
            if (popupEntry?.item?.id == item.id) closePopup()
        }
    }

    private fun closePopup() {
        (popupEntry?.item ?: geckoPopup)?.let(::saiuDoSistema)
        geckoPopup = null
        popupEntry = null
        pool.setPopupActive(null)
    }

    private fun openApp(item: AppItem, abrirEm: String? = null, pinOk: Boolean = false) {
        if (pedirEntrada(item, abrirEm, false)) return
        if (faltaVariavel(item)) return
        if (!pinOk && precisaPin(item)) { pinPendente = Triple(item, abrirEm, false); return }
        contarAbertura(item)
        // App instalado no aparelho (item com "pacote"): sai do HubWeb e abre o app.
        if (item.pacote != null) { abrirPacote(item); return }
        (if (screen == Screen.GECKO) geckoItem else current?.item)?.takeIf { it.id != item.id }?.let(::saiuDoSistema)
        // Motor GeckoView (protótipo): só nas builds que o incluem; nas demais o item abre no WebView normal.
        if (Motor.usaGecko(this, item)) {
            geckoItem = item
            // Veio de outro sistema, por atalho ou notificação: o do WebView fica pausado, como ao voltar ao hub.
            current = null
            pool.setActive(null)
            AppStats.abrirSistema(item.nome)
            screen = Screen.GECKO
            aplicarOrientacao(item)
            if (needsCracha(item)) askCracha(item)
            lastInput = SystemClock.elapsedRealtime()
            return
        }
        val e = pool.open(item, abrirEm)
        current = e
        geckoItem = null
        AppStats.abrirSistema(item.nome)
        screen = Screen.BROWSER
        aplicarOrientacao(item)
        lastInput = SystemClock.elapsedRealtime()
        pool.setActive(e)
        if (needsCracha(item)) askCracha(item)
    }

    /** Sistema que não abriu por falta de variável: (nome, mensagem). */
    private var avisoRequer by mutableStateOf<Pair<String, String>?>(null)

    private val requisitosIgnorados = HashSet<String>()

    /**
     * A primeira variável de `requer` que está vazia (ou null). Exigir uma variável que só o próprio sistema grava o
     * deixaria sem abrir nunca: essa regra é ignorada.
     */
    private fun requisitoPendente(item: AppItem): Requisito? = item.requer.firstOrNull { r ->
        if (tracker.valor(r.variavel).isNotEmpty()) return@firstOrNull false
        fun grava(i: AppItem) = i.capturas.any { it.variavel == r.variavel }
        val soEle = grava(item) && repo.items.none { it.id != item.id && grava(it) } &&
            (repo.comandos + comandos.rotinas().map { it.comando }).none { it.tipo == "definirVariavel" && it.variavel.equals(r.variavel, true) }
        if (soEle && requisitosIgnorados.add("${item.id}|${r.variavel}")) {
            AppLog.historico("${item.nome}: requer '${r.variavel}', que só ele captura → regra ignorada")
        }
        !soEle
    }

    /** Falta variável para abrir o sistema? Mostra a mensagem e devolve true. */
    private fun faltaVariavel(item: AppItem): Boolean {
        val r = requisitoPendente(item) ?: return false
        val texto = r.mensagem?.let { UrlVars.expandir(it, this, item, paraUrl = false) }
            ?: "Abra antes o sistema que informa: ${r.variavel}."
        avisoRequer = item.nome to texto
        AppLog.historico("${item.nome} não abriu: variável '${r.variavel}' vazia")
        return true
    }

    /**
     * O sistema exige a identificação do colaborador e ninguém se identificou? Então pede (a janela de entrada) e devolve true;
     * quando o app inteiro já espera a entrada (`autenticacao.app`), a tela de entrada está na frente e o pedido só é ignorado.
     */
    private fun pedirEntrada(item: AppItem, abrirEm: String?, popup: Boolean): Boolean {
        if (!auth.exige(item)) return false
        if (!auth.exigeApp()) { auth.limparErro(); entradaPendente = Triple(item, abrirEm, popup) }
        return true
    }

    /** Leu/digitou o código na entrada: confere e, se valer, continua o que estava pendente (abrir o sistema). */
    private fun entrarComCodigo(codigo: String, senha: String = "") {
        val pend = entradaPendente
        auth.entrar(codigo, pend?.first?.nome, senha) { ok ->
            if (ok && pend != null) {
                entradaPendente = null
                if (pend.third) openPopup(pend.first) else openApp(pend.first, pend.second)
            }
        }
    }

    /** Crachá lido pela câmera: entra direto ou, se a entrada pede senha, espera por ela. */
    private fun codigoLido(codigo: String) {
        if (auth.pedeSenha) auth.codigoLido = codigo.trim() else entrarComCodigo(codigo)
    }

    /** Abre um app instalado no aparelho (item `pacote` do hub). No kiosk com device owner, libera o pacote para sair do bloqueio. */
    private fun abrirPacote(item: AppItem): Boolean {
        val pacote = item.pacote ?: return false
        val intent = packageManager.getLaunchIntentForPackage(pacote)
        if (intent == null) {
            android.widget.Toast.makeText(this, item.avisoNaoInstalado ?: "${item.nome}: app não instalado neste aparelho.", android.widget.Toast.LENGTH_LONG).show()
            AppLog.historico("app do aparelho ${item.nome} ($pacote) → não instalado")
            return false
        }
        val dpm = getSystemService(DevicePolicyManager::class.java)
        if (dpm.isDeviceOwnerApp(packageName)) {
            runCatching {
                dpm.setLockTaskPackages(ComponentName(this, AdminReceiver::class.java), arrayOf(packageName) + repo.items.mapNotNull { it.pacote })
            }
        }
        AppLog.historico("app do aparelho ${item.nome} ($pacote) → aberto")
        telemetry.sendEvent("app_aberto", item.nome, "", "pacote", null, null, null, org.json.JSONObject().put("pacote", pacote))
        if (item.medirTempo) {
            AppStats.abrirExterno(item.nome, pacote)
            uso.prepararExterno(item.nome, pacote)
        }
        return runCatching { startActivity(intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { AppStats.fecharExterno(); uso.cancelarExterno(); android.widget.Toast.makeText(this, "Não foi possível abrir ${item.nome}.", android.widget.Toast.LENGTH_LONG).show() }.isSuccess
    }

    /**
     * Orientação do sistema aberto: "retrato" e "paisagem" travam a tela (não giram, nem de cabeça para baixo);
     * "retrato-sensor" e "paisagem-sensor" mantêm o eixo mas deixam girar 180° conforme o aparelho; "auto" segue o sistema.
     */
    private fun aplicarOrientacao(item: AppItem) {
        requestedOrientation = when (item.orientacao) {
            "retrato" -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            "paisagem" -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            "retrato-sensor" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            "paisagem-sensor" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    /** Fechou o sistema ou o trocou por outro: o que ele deixou fora da página sai, se a lista manda. */
    private fun saiuDoSistema(item: AppItem) {
        AreaTransferencia.saiu(this)
        Downloads.saiuDoSistema(this, item.nome)
    }

    /** `downloads.abrirAoTerminar`: mostra o arquivo no app do aparelho para o tipo dele. */
    private fun abrirBaixado(uri: Uri, mime: String, nome: String) {
        if (!emPrimeiroPlano) return
        val tipo = mime.takeIf { ArquivosWeb.tipoUtil(it) != null }
            ?: android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(nome.substringAfterLast('.', "").lowercase()) ?: "*/*"
        uso.segurar()
        runCatching { startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, tipo).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }.onFailure {
            android.widget.Toast.makeText(this, "Nenhum app do aparelho abre $nome", android.widget.Toast.LENGTH_LONG).show()
        }
    }

    private fun closeGecko() {
        geckoItem?.let(::saiuDoSistema)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        geckoItem = null
        AppStats.fecharSistema()
        screen = Screen.LAUNCHER
    }

    private fun closeBrowser() {
        current?.item?.let(::saiuDoSistema)
        current = null
        AppStats.fecharSistema()
        screen = Screen.LAUNCHER
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        pool.setActive(null)
    }

    private fun exitApp() {
        try { stopLockTask() } catch (_: Exception) {}
        finishAndRemoveTask()
    }

    /** Fixa o app na tela (kiosk) conforme a configuração. Com device owner não há aviso nem saída pelo sistema. */
    private fun applyKiosk() {
        val am = getSystemService(ActivityManager::class.java)
        val locked = am.lockTaskModeState != ActivityManager.LOCK_TASK_MODE_NONE
        val ctrl = WindowInsetsControllerCompat(window, window.decorView)
        // No Android 15+ o fundo claro do app aparece atrás das barras: relógio e ícones precisam ser escuros.
        if (android.os.Build.VERSION.SDK_INT >= 35) {
            ctrl.isAppearanceLightStatusBars = true
            ctrl.isAppearanceLightNavigationBars = true
        }
        if (prefs.kiosk) {
            // Só fixa a tela como device owner. Sem ele o Android mostraria o aviso de como desafixar,
            // então o kiosk "simples" só esconde as barras e bloqueia o Voltar.
            val dpm = getSystemService(DevicePolicyManager::class.java)
            if (dpm.isDeviceOwnerApp(packageName)) {
                dpm.setLockTaskPackages(ComponentName(this, AdminReceiver::class.java), arrayOf(packageName) + repo.items.mapNotNull { it.pacote })
                if (!locked) try { startLockTask() } catch (_: Exception) {}
            }
            ctrl.hide(WindowInsetsCompat.Type.systemBars())
            ctrl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            if (locked) try { stopLockTask() } catch (_: Exception) {}
            ctrl.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    /** Cookies valem enquanto o aparelho não for reiniciado; no primeiro start após o boot são apagados. */
    private fun resetSessionIfRebooted() {
        val bootCount = Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, -1)
        val bootTime = System.currentTimeMillis() - SystemClock.elapsedRealtime()
        val rebooted = if (bootCount >= 0) bootCount != prefs.bootCount
        else abs(bootTime - prefs.bootTime) > 120_000
        if (rebooted) {
            CookieManager.getInstance().removeAllCookies(null)
            WebStorage.getInstance().deleteAllData()
            Sessoes.limparSeparados()
            prefs.usersJson = Variaveis.soAsMantidas(prefs.usersJson) // as variáveis valem até reiniciar, salvo as de `manter`
            CookieManager.getInstance().flush()
        }
        prefs.bootCount = bootCount
        prefs.bootTime = bootTime
    }

    // --- chamados pelo WebPool ---

    fun withCameraPermission(cb: (Boolean) -> Unit) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            cb(true)
        } else {
            cameraCb = cb
            cameraLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    fun pickFile(params: WebChromeClient.FileChooserParams, cb: ValueCallback<Array<Uri>>): Boolean {
        fileCb?.onReceiveValue(null)
        fileCb = cb
        uso.segurar()
        return try {
            fileLauncher.launch(params.createIntent())
            true
        } catch (e: Exception) {
            fileCb = null
            cb.onReceiveValue(null)
            false
        }
    }

    fun hasStoragePermission() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED

    fun requestStoragePermission() = storageLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
}
