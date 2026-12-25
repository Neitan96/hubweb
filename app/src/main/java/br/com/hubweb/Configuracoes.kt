package br.com.hubweb

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val ABAS = listOf("Resumo", "Conexão", "Segurança", "Sistemas", "Variáveis", "Suporte")

/** Ações das Configurações que só a tela principal sabe fazer. */
class AcoesConfiguracoes(
    val salvar: () -> Unit,
    val atualizar: () -> Unit,
    val fechar: () -> Unit,
    val encerrar: () -> Unit,
    val reiniciar: () -> Unit,
    /** Abre a câmera e entrega o código lido. */
    val lerCodigo: ((String) -> Unit) -> Unit,
    val limparSistema: (AppItem) -> Unit,
    val limparTudo: () -> Unit,
)

@Composable
fun SettingsScreen(
    prefs: Prefs,
    repo: ConfigRepo,
    telemetry: Telemetry,
    tracker: Variaveis,
    tips: TipsRepo,
    updater: AppUpdater,
    notif: Notificacoes,
    guarda: Guarda,
    acesso: AcessoConfiguracoes,
    gerencia: GerenciaServico,
    acoes: AcoesConfiguracoes,
) {
    var aba by remember { mutableIntStateOf(0) }
    var url by remember { mutableStateOf(prefs.configUrl) }
    var token by remember { mutableStateOf(prefs.token) }
    var nome by remember { mutableStateOf(prefs.nomeLocal) }
    var chave by remember { mutableStateOf(prefs.chaveLista) }
    var redeIlegivel by remember { mutableStateOf(prefs.redeIlegivelBloqueia) }
    var semLocalizacao by remember { mutableStateOf(prefs.semLocalizacaoBloqueia) }
    var kiosk by remember { mutableStateOf(prefs.kioskLocal) }
    var descartar by remember { mutableStateOf(false) }

    val urlOk = url.isBlank() || url.startsWith("https://", true) || url.startsWith("http://", true)
    val alterado = url != prefs.configUrl || token != prefs.token || nome != prefs.nomeLocal || chave != prefs.chaveLista ||
        redeIlegivel != prefs.redeIlegivelBloqueia || semLocalizacao != prefs.semLocalizacaoBloqueia || kiosk != prefs.kioskLocal
    fun sair() {
        if (alterado) descartar = true else acoes.fechar()
    }
    BackHandler { sair() }

    fun salvar() {
        if (!prefs.urlGerenciada) prefs.configUrl = url // o valor do MDM não vira cópia local
        if (!prefs.tokenGerenciado) prefs.token = token
        prefs.chaveLista = chave
        prefs.redeIlegivelBloqueia = redeIlegivel
        prefs.semLocalizacaoBloqueia = semLocalizacao
        if (prefs.nomeLista.isEmpty()) prefs.nomeLocal = nome
        prefs.kioskLocal = kiosk
        acoes.salvar()
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Surface(color = MaterialTheme.colorScheme.primaryContainer) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { sair() }) { Icon(Icons.Default.ArrowBack, "Voltar") }
                Column(Modifier.weight(1f)) {
                    Text("Configurações", style = MaterialTheme.typography.titleLarge)
                    Text("HubWeb ${updater.versaoInstalada} · ${DeviceInfo.name(LocalContext.current)}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        ScrollableTabRow(selectedTabIndex = aba, edgePadding = 8.dp) {
            ABAS.forEachIndexed { i, titulo -> Tab(selected = aba == i, onClick = { aba = i }, text = { Text(titulo) }) }
        }
        // Cada aba tem a sua rolagem.
        val rolagem = remember(aba) { androidx.compose.foundation.ScrollState(0) }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rolagem).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (aba) {
                0 -> AbaResumo(prefs, repo, telemetry, tips, updater, notif, guarda, acoes)
                1 -> {
                    CartaoFonte(prefs, repo, acesso, acoes.lerCodigo)
                    AbaConexao(
                        prefs, url, { url = it }, urlOk, token, { token = it }, chave, { chave = it }, nome, { nome = it }, acoes,
                    )
                }
                2 -> {
                    AbaSeguranca(
                        prefs, repo, guarda, acesso, redeIlegivel, { redeIlegivel = it }, semLocalizacao, { semLocalizacao = it }, kiosk, { kiosk = it },
                    )
                    CartaoTotp(prefs, repo, acesso)
                }
                3 -> AbaSistemas(repo, acoes)
                4 -> AbaVariaveis(repo, tracker)
                else -> {
                    AbaSuporte(repo, telemetry, updater, acoes)
                    CartaoLentidao()
                    CartaoGecko(prefs, repo)
                    CartaoGerencia(prefs, repo, gerencia)
                    CartaoApk(prefs, repo, acesso)
                }
            }
        }
        // Só aparece quando há o que salvar, em qualquer aba.
        if (alterado) Surface(tonalElevation = 6.dp) {
            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = acoes.fechar, Modifier.weight(1f)) { Text("Descartar") }
                Button(onClick = { salvar() }, enabled = urlOk, modifier = Modifier.weight(2f)) { Text("Salvar e atualizar") }
            }
        }
    }

    if (descartar) Confirmacao(
        "Descartar alterações?", "Há alterações que ainda não foram salvas.", "Descartar",
        onOk = { descartar = false; acoes.fechar() }, onCancel = { descartar = false },
    )
}

// ---------------------------------------------------------------- abas

@Composable
private fun AbaResumo(
    prefs: Prefs, repo: ConfigRepo, telemetry: Telemetry, tips: TipsRepo, updater: AppUpdater, notif: Notificacoes, guarda: Guarda,
    acoes: AcoesConfiguracoes,
) {
    if (repo.motivoBloqueio == "seguranca" || repo.motivoBloqueio == "versao") {
        Cartao("Sistemas bloqueados") { Nota(repo.mensagemBloqueio, erro = true) }
    }
    if (repo.chavesDesconhecidas.isNotEmpty()) {
        Cartao("Chaves não reconhecidas na lista") {
            Nota("O app ignora estas chaves; confira a grafia e o bloco em que estão.", erro = true)
            repo.chavesDesconhecidas.forEach { Nota("• $it") }
        }
    }
    Cartao("Estado") {
        val erro = repo.error
        Estado(
            when {
                !prefs.temFonte -> Nivel.ERRO
                erro != null -> if (repo.lastUpdate > 0) Nivel.ATENCAO else Nivel.ERRO
                repo.lastUpdate > 0 -> Nivel.OK
                else -> Nivel.ATENCAO
            },
            "Lista",
            when {
                !prefs.temFonte -> "Informe a URL na aba Conexão."
                repo.loading -> "Atualizando…"
                else -> (if (prefs.modoLocal) "JSON deste aparelho. " else "") + (if (repo.lastUpdate > 0) "Atualizada em ${quando(repo.lastUpdate)} · ${repo.items.size} sistema(s)" else "Ainda sem cache") +
                    (erro?.let { "\nÚltimo erro: $it" } ?: "")
            },
        )
        val tel = repo.telemetria
        Estado(
            if (tel == null) Nivel.NEUTRO else Nivel.OK, "Telemetria",
            if (tel == null) "Desligada" else
                "A cada ${tel.frequenciaSegundos} s para ${tel.url.substringAfter("://").substringBefore('/')}\n" +
                    (telemetry.status ?: "Aguardando o primeiro envio") + resumoResposta(tel, prefs),
        )
        Cobertura.resumo?.let { Estado(Nivel.OK, "Mapa de falhas do Wi-Fi", it) }
        val n = repo.notificacoes
        Estado(
            if (n?.url != null && n.ativo) Nivel.OK else Nivel.NEUTRO, "Notificações",
            if (n?.url != null && n.ativo) "A cada ${n.frequenciaSegundos} s\n${notif.status ?: "Aguardando a primeira consulta"}" else "Desligadas",
        )
        val conversa = repo.conversa
        if (conversa == null) Estado(Nivel.NEUTRO, "Conversa", "Desligada")
        else {
            fun canais(quais: List<CanalConfig>) = if (conversa.canais.size > 1) "\nCanais: ${quais.joinToString(", ") { it.nome }}" else ""
            val locais = conversa.canais.filter { it.local }
            Estado(
                if (locais.isEmpty()) Nivel.NEUTRO else if (Conversa.atual?.erro != null) Nivel.ATENCAO else Nivel.OK, "Conversa na rede local",
                if (locais.isEmpty()) "Desligada" else (Conversa.atual?.erro ?: DeviceInfo.ipv4()?.let { ip -> "http://$ip:${Conversa.atual?.portaReal ?: conversa.porta}" } ?: "Sem rede") + canais(locais),
            )
            val remotos = conversa.canais.filter { it.servidor != "nao" }
            Estado(
                if (remotos.isEmpty()) Nivel.NEUTRO else if (Conversa.atual?.servidorConectado == true) Nivel.OK else Nivel.ATENCAO, "Conversa pelo servidor",
                if (remotos.isEmpty()) "Desligada" else (Conversa.atual?.estadoServidor?.removePrefix("Servidor: ") ?: "Sem conexão") + canais(remotos),
            )
        }
        if (notif.errosCondicionais.isNotEmpty()) Nota(notif.errosCondicionais.joinToString("\n") { "Condicional ignorada: $it" }, erro = true)
        if (!prefs.modoLocal && prefs.configUrl.isNotBlank() && prefs.chaveLista.isEmpty()) {
            Estado(
                Nivel.ATENCAO, "Assinatura da lista",
                "Desligada: o aparelho aceita qualquer lista que chegue da URL. Defina a chave de assinatura (Conexão) para recusar listas adulteradas.",
            )
        }
        Estado(
            if (updater.disponivel) Nivel.ATENCAO else Nivel.OK, "Aplicativo",
            "Versão ${updater.versaoInstalada} (código ${updater.codigoInstalado}), ${AppUpdater.nomeVariante(updater.geckoInstalado)}\n" +
                updater.resumo() + (UpdateStatus.mensagem?.let { "\n$it" + if (updater.baixando && updater.progresso >= 0) " ${updater.progresso}%" else "" } ?: ""),
        )
        if (repo.seguranca?.adulterado != null) {
            Estado(
                if (guarda.achados.isEmpty()) Nivel.OK else Nivel.ERRO, "Integridade do aparelho",
                if (guarda.achados.isEmpty()) "Nada suspeito" else guarda.achados.joinToString(", "),
            )
        }
        Nota(Relogio.resumo())
    }
    Cartao("Ações rápidas") {
        Acao("Atualizar lista e dicas", !repo.loading && !tips.loading) { acoes.atualizar() }
        if (updater.disponivel) Acao("Atualizar o app agora", !updater.baixando) { updater.instalar() }
        if (updater.ativo || updater.urgente) {
            Acao("Verificar atualização do app", !updater.verificando && !updater.baixando) { updater.verificar(force = true) }
        }
        if (repo.telemetria != null) Acao("Enviar telemetria agora") { telemetry.enviarAgora() }
    }
    Cartao("Regras em vigor") {
        Nota("Atualização automática. Lista: ${regraTexto(repo.atualizacao.lista, true)}. Dicas: ${regraTexto(repo.atualizacao.dicas)}. App: ${regraTexto(repo.atualizacao.app)}.")
        Nota("Inatividade: " + (if (repo.timeoutMin > 0) "volta ao hub após ${repo.timeoutMin} min" else "desligada") + " (sistemas.inatividadeMinutos).")
        Nota("Sistemas mantidos abertos: ${repo.sistemasAbertos} (RAM: ${repo.ramMb} MB; sistemas.abertos).")
        Nota(
            "Dicas: " + if (repo.dicas == null) "desligadas"
            else (if (tips.lastUpdate > 0) "${tips.dicas.size}, atualizadas em ${quando(tips.lastUpdate)}" else "nunca baixadas") + ". " + tips.resumo(),
        )
    }
}

@Composable
private fun AbaConexao(
    prefs: Prefs,
    url: String, onUrl: (String) -> Unit, urlOk: Boolean,
    token: String, onToken: (String) -> Unit,
    chave: String, onChave: (String) -> Unit,
    nome: String, onNome: (String) -> Unit,
    acoes: AcoesConfiguracoes,
) {
    val ctx = LocalContext.current
    var mostrar by remember { mutableStateOf(false) }
    val escondido = if (mostrar) VisualTransformation.None else PasswordVisualTransformation()
    Cartao("Lista de sistemas") {
        if (prefs.urlGerenciada || prefs.tokenGerenciado) {
            Nota(
                "Definido pelo MDM: " + listOfNotNull("URL".takeIf { prefs.urlGerenciada }, "token".takeIf { prefs.tokenGerenciado }).joinToString(" e ") +
                    ". Para mudar, altere a configuração do app no MDM.",
            )
        }
        OutlinedTextField(
            url, onUrl, Modifier.fillMaxWidth(), enabled = !prefs.urlGerenciada,
            label = { Text(if (urlOk) "URL do JSON" else "Use http:// ou https://") },
            isError = !urlOk, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        )
        if (!prefs.urlGerenciada) Acao("Ler a URL de um QR Code") { acoes.lerCodigo { onUrl(it.trim()) } }
        OutlinedTextField(
            token, onToken, Modifier.fillMaxWidth(), enabled = !prefs.tokenGerenciado,
            label = { Text("Token (opcional; só vai em https)") }, singleLine = true, visualTransformation = escondido,
        )
        if (!prefs.tokenGerenciado) Acao("Ler o token de um QR Code") { acoes.lerCodigo { onToken(it.trim()) } }
        OutlinedTextField(
            chave, onChave, Modifier.fillMaxWidth(),
            label = { Text("Chave de assinatura da lista (opcional)") }, singleLine = true, visualTransformation = escondido,
        )
        if (chave.isNotEmpty()) Nota("Com a chave, só vale a lista cujo cabeçalho X-HubWeb-Assinatura traz o HMAC-SHA256 (hex) do corpo.")
        TextButton(onClick = { mostrar = !mostrar }) { Text(if (mostrar) "Esconder token e chave" else "Mostrar token e chave") }
    }
    Cartao("Este aparelho") {
        val daLista = prefs.nomeLista
        OutlinedTextField(
            if (daLista.isNotEmpty()) daLista else nome, { onNome(it.take(60)) }, Modifier.fillMaxWidth(), enabled = daLista.isEmpty(),
            label = { Text(if (daLista.isNotEmpty()) "Nome (definido pela lista)" else "Nome no app (vazio = ${DeviceInfo.name(ctx)})") },
            singleLine = true,
        )
    }
}

@Composable
private fun AbaSeguranca(
    prefs: Prefs, repo: ConfigRepo, guarda: Guarda, acesso: AcessoConfiguracoes,
    redeIlegivel: Boolean, onRede: (Boolean) -> Unit,
    semLocalizacao: Boolean, onLocalizacao: (Boolean) -> Unit,
    kiosk: Boolean, onKiosk: (Boolean) -> Unit,
) {
    val ctx = LocalContext.current
    var isOwner by remember { mutableStateOf(ctx.getSystemService(DevicePolicyManager::class.java).isDeviceOwnerApp(ctx.packageName)) }
    var confirmar by remember { mutableStateOf(false) }
    val forcado = repo.modoKiosk != null // a lista define o modo kiosk
    Cartao("Modo kiosk") {
        Chave(
            "Modo kiosk",
            "Esconde as barras do sistema e bloqueia o Voltar. " +
                if (forcado) "Definido pela lista (seguranca.kiosk)." else "A lista não define; vale esta escolha.",
            if (forcado) repo.modoKiosk == true else kiosk, !forcado, onKiosk,
        )
        Estado(
            if (isOwner) Nivel.OK else Nivel.ATENCAO, "Device owner",
            if (isOwner) "Ativo: o aparelho fica travado e a única saída é por estas configurações."
            else "Inativo: o gesto de Início ainda sai do app. Para ativar, num aparelho sem contas:\nadb shell dpm set-device-owner ${ctx.packageName}/br.com.hubweb.AdminReceiver",
        )
        Nota("Para sair do kiosk: desligue a chave acima e salve, ou use \"Encerrar o HubWeb\" na aba Suporte. Se a lista define o kiosk, altere a lista.")
        if (isOwner) Acao("Remover device owner (libera a desinstalação)") { confirmar = true }
    }
    val seg = repo.seguranca
    Cartao("Regras da lista") {
        Nota(if (acesso.pede) "A senha destas configurações vem da lista." else "A lista ainda não trouxe senha: as configurações ficam abertas.", erro = !acesso.pede)
        val redes = seg?.redes
        Nota(if (redes == null) "Rede permitida: a lista não define." else "Rede atual: ${guarda.redeTexto}")
        if (redes != null) {
            val travado = redes.semLeitura != null
            Chave(
                "Bloquear se o nome da rede não puder ser lido",
                if (travado) "Definido pela lista: ${redes.semLeitura}." else "O Android só informa o Wi-Fi com a permissão e a localização ligadas.",
                if (travado) redes.semLeitura == "bloquear" else redeIlegivel, !travado, onRede,
            )
        }
        val cerca = seg?.cerca
        if (cerca != null) {
            val travado = cerca.semLocalizacao != null
            Nota(guarda.cercaTexto)
            Chave(
                "Bloquear se a localização não puder ser conferida",
                if (travado) "Definido pela lista: ${cerca.semLocalizacao}." else "Escolha deste aparelho.",
                if (travado) cerca.semLocalizacao == "bloquear" else semLocalizacao, !travado, onLocalizacao,
            )
        }
        val aut = repo.autenticacao
        Nota(
            when {
                aut == null -> "Identificação do colaborador: a lista não define."
                aut.app -> "Identificação do colaborador: ao abrir o app" + (if (aut.pedeSenha) ", com senha." else ".")
                else -> "Identificação do colaborador: em ${aut.sistemas.size} sistema(s) e nos itens com autenticar."
            },
        )
    }
    if (confirmar) Confirmacao(
        "Remover device owner?",
        "O aparelho deixa de ser travado pelo HubWeb e o app poderá ser desinstalado. Para travar de novo será preciso rodar o comando do adb (aparelho sem contas).",
        "Remover", onOk = { liberarDeviceOwner(ctx); isOwner = false; confirmar = false }, onCancel = { confirmar = false },
    )
}

@Composable
private fun AbaSistemas(repo: ConfigRepo, acoes: AcoesConfiguracoes) {
    var busca by remember { mutableStateOf("") }
    var limpar by remember { mutableStateOf<AppItem?>(null) }
    var tudo by remember { mutableStateOf(false) }
    val itens = repo.items.filter { busca.isBlank() || it.nome.contains(busca.trim(), ignoreCase = true) }
    OutlinedTextField(busca, { busca = it }, Modifier.fillMaxWidth(), label = { Text("Procurar sistema") }, singleLine = true)
    if (itens.isEmpty()) Nota(if (repo.items.isEmpty()) "Nenhum sistema na lista (ou estão bloqueados)." else "Nada encontrado.")
    itens.forEach { item ->
        Cartao(item.nome) {
            Nota(
                if (item.pacote != null) "App do aparelho: ${item.pacote}"
                else item.urlInicial.substringAfter("://").substringBefore('?').substringBefore('#'),
            )
            if (item.pacote == null) {
                Nota(
                    listOfNotNull(
                        item.pasta?.let { "pasta $it" },
                        item.sessao?.let { "sessão $it" },
                        "teclado ${Teclado.modo(item)}".takeIf { Teclado.modo(item) != Teclado.LIVRE },
                        "bloqueio ${item.tecladoBloqueio}".takeIf { Teclado.modo(item) == Teclado.BLOQUEADO },
                        "${item.capturas.size} captura(s)".takeIf { item.capturas.isNotEmpty() },
                        "pede PIN".takeIf { item.pinSha256 != null },
                    ).joinToString(" · ").ifEmpty { "Sem opções especiais" },
                )
                Acao("Limpar login e cache") { limpar = item }
            }
        }
    }
    if (repo.items.isNotEmpty()) Acao("Limpar os dados de todos os sistemas") { tudo = true }
    limpar?.let { item ->
        Confirmacao(
            "Limpar ${item.nome}?", "Apaga o login, os cookies e o cache deste sistema. Sistemas do mesmo endereço também perdem o login.",
            "Limpar", onOk = { acoes.limparSistema(item); limpar = null }, onCancel = { limpar = null },
        )
    }
    if (tudo) Confirmacao(
        "Limpar tudo?", "Apaga o login, os cookies, o cache e as variáveis de todos os sistemas.",
        "Limpar tudo", onOk = { acoes.limparTudo(); tudo = false }, onCancel = { tudo = false },
    )
}

@Composable
private fun AbaVariaveis(repo: ConfigRepo, tracker: Variaveis) {
    var nome by remember { mutableStateOf("") }
    var valor by remember { mutableStateOf("") }
    var resultado by remember { mutableStateOf<String?>(null) }
    Cartao("Valores atuais") {
        val estados = tracker.states.values.sortedWith(compareBy({ it.variavel }, { it.sistema }))
        val fixas = repo.variaveisFixas.filterKeys { k -> estados.none { it.variavel == k } }
        if (estados.isEmpty() && fixas.isEmpty()) Nota("Nenhuma variável.")
        estados.forEach { v ->
            val secreto = v.fonte == "autenticacao"
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${v.variavel} = ${if (secreto) "•••" else v.valor.take(80)}", maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Nota("${v.sistema.ifEmpty { v.fonte }} · ${quando(v.desde)}" + (if (v.manter) " · mantida" else ""))
                }
                // O que veio da entrada do colaborador sai quando ele sai.
                if (!secreto) IconButton(onClick = { tracker.definir(v.variavel, "", false, CapturaConfig.LOCAL, 300) }) {
                    Icon(Icons.Default.Delete, "Apagar ${v.variavel}")
                }
            }
            HorizontalDivider()
        }
        fixas.forEach { (k, v) -> Column { Text("$k = ${v.take(80)}"); Nota("fixa na lista") } }
    }
    Cartao("Definir um valor") {
        OutlinedTextField(nome, { nome = it; resultado = null }, Modifier.fillMaxWidth(), label = { Text("Variável") }, singleLine = true)
        OutlinedTextField(valor, { valor = it; resultado = null }, Modifier.fillMaxWidth(), label = { Text("Valor") }, singleLine = true)
        Acao("Gravar", nome.isNotBlank() && valor.isNotEmpty()) {
            resultado = tracker.definir(nome, valor, false, CapturaConfig.LOCAL, 300)
            if (resultado == "ok") { nome = ""; valor = "" }
        }
        resultado?.let { Nota(if (it == "ok") "Gravado." else it, erro = it != "ok") }
        Nota("Fica só neste aparelho, até reiniciar.")
    }
}

@Composable
private fun AbaSuporte(repo: ConfigRepo, telemetry: Telemetry, updater: AppUpdater, acoes: AcoesConfiguracoes) {
    var diagnostico by remember { mutableStateOf(false) }
    var historico by remember { mutableStateOf<String?>(null) }
    var filtro by remember { mutableStateOf("") }
    var ultima by remember { mutableStateOf(false) }
    var docs by remember { mutableStateOf<Int?>(null) }
    var encerrar by remember { mutableStateOf(false) }
    Cartao("Diagnóstico") {
        Acao("Diagnóstico do aparelho") { diagnostico = true }
        OutlinedTextField(filtro, { filtro = it }, Modifier.fillMaxWidth(), label = { Text("Filtrar o histórico (opcional)") }, singleLine = true)
        Acao("Histórico do aparelho") {
            historico = AppLog.lerHistorico(400).filter { filtro.isBlank() || it.contains(filtro.trim(), ignoreCase = true) }
                .joinToString("\n").ifEmpty { "Nada no histórico." }
        }
        if (repo.telemetria != null) Acao("Ver a última telemetria enviada", telemetry.ultimoEnvio != null) { ultima = true }
    }
    CartaoAutoteste(repo, telemetry)
    Cartao("Ajuda") {
        Acao("Documentação do JSON e do app") { docs = 0 }
        Acao("Exemplo de JSON") { docs = 1 }
    }
    if (repo.impressoras.isNotEmpty()) Cartao("Impressoras") {
        val ctx = androidx.compose.ui.platform.LocalContext.current
        val estados = remember { androidx.compose.runtime.mutableStateMapOf<String, String>() }
        repo.impressoras.forEach { p ->
            Nota("${p.nome}: ${p.linguagem.chave}, ${if (p.bluetooth) "Bluetooth" else "rede"} ${p.endereco}" + (estados[p.id]?.let { "\n$it" } ?: ""))
            Acao("Imprimir teste em ${p.nome}", estados[p.id] != Impressao.IMPRIMINDO) {
                estados[p.id] = Impressao.IMPRIMINDO
                val texto = "Teste do HubWeb\n${p.nome}\n${quando(System.currentTimeMillis())}\nÁÉÍÓÚ ãõ ç 0123456789"
                Impressao.pedir(ctx, Trabalho(p.id, Trabalho.Formato.TEXTO, texto.toByteArray(), null, 1), null) { estados[p.id] = if (it == Comandos.OK) "Enviado à impressora" else it }
            }
        }
    }
    Cartao("Aplicativo") {
        Acao("Reiniciar o HubWeb") { acoes.reiniciar() }
        Acao("Encerrar o HubWeb") { encerrar = true }
    }
    if (diagnostico) DiagnosticoDialog(repo, telemetry, updater) { diagnostico = false }
    historico?.let { TextoLongo("Histórico", it) { historico = null } }
    if (ultima) TextoLongo("Última telemetria", (telemetry.status?.plus("\n\n") ?: "") + (telemetry.ultimoEnvio ?: "Nada enviado ainda.")) { ultima = false }
    docs?.let { DocsDialog(initialTab = it, onClose = { docs = null }) }
    if (encerrar) Confirmacao(
        "Encerrar o HubWeb?", "O app fecha e o aparelho sai do modo kiosk até ele ser aberto de novo.",
        "Encerrar", onOk = { encerrar = false; acoes.encerrar() }, onCancel = { encerrar = false },
    )
}

/** O que o servidor vem avisando na resposta da telemetria, e o que isso faz com a busca periódica. */
private fun resumoResposta(tel: TelemetriaConfig, prefs: Prefs): String {
    val r = tel.resposta
    val vindo = if (r.ativo) ItemAvisado.entries.filter { prefs.respostaTelemetria.recebendo(it, tel.frequenciaSegundos, System.currentTimeMillis()) } else emptyList()
    return (if (vindo.isEmpty()) "" else "\nO servidor avisa quando muda: ${vindo.joinToString { it.chave }}") +
        (if (r.periodica == BuscaPeriodica.NUNCA) "\nBusca periódica desligada pela lista" else "")
}

/** Sai do lock task e abre mão do device owner (único jeito de desinstalar o app sem restaurar de fábrica). */
@Suppress("DEPRECATION")
private fun liberarDeviceOwner(ctx: Context) {
    try { (ctx as? Activity)?.stopLockTask() } catch (_: Exception) {}
    ctx.getSystemService(DevicePolicyManager::class.java).clearDeviceOwnerApp(ctx.packageName)
}
