package br.com.hubweb

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

private const val MAXIMO_ARQUIVO = 10_000_000

/** Escolha da fonte da configuração (Servidor ou Local) e, no modo Local, a edição do JSON do aparelho. */
@Composable
fun CartaoFonte(prefs: Prefs, repo: ConfigRepo, acesso: AcessoConfiguracoes, lerCodigo: ((String) -> Unit) -> Unit) {
    val ctx = LocalContext.current
    var local by remember { mutableStateOf(prefs.modoLocal) }
    var editor by remember { mutableStateOf<String?>(null) }
    var aviso by remember { mutableStateOf<String?>(null) }
    var erro by remember { mutableStateOf<String?>(null) }
    var confirmarServidor by remember { mutableStateOf(false) }
    var definirSenha by remember { mutableStateOf(false) }
    /** "arquivo" ou "qr": exportação esperando a senha (quando há uma) e o aviso de segredos. */
    var exportar by remember { mutableStateOf<String?>(null) }
    var liberado by remember { mutableStateOf(false) }
    var qr by remember { mutableStateOf<String?>(null) }

    fun aplicar(texto: String): Boolean {
        erro = repo.salvarLocal(texto)
        if (erro == null) { local = prefs.modoLocal; aviso = "Configuração aplicada: ${repo.items.size} sistema(s)." }
        return erro == null
    }

    fun receber(texto: String) {
        aviso = null
        when (val e = EntradaLocal.ler(texto)) {
            is EntradaLocal.Json -> aplicar(e.texto)
            is EntradaLocal.Endereco -> {
                aviso = "Baixando…"
                repo.baixarUmaVez(e.url) { t, falha ->
                    aviso = null
                    if (t == null) erro = "Não foi possível baixar: $falha" else aplicar(t)
                }
            }
            EntradaLocal.Invalida -> erro = "Não é um JSON nem um endereço http(s)."
        }
    }

    val abrir = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching {
            ctx.contentResolver.openInputStream(uri)!!.use { e ->
                val b = e.readBytes()
                require(b.size <= MAXIMO_ARQUIVO) { "arquivo grande demais" }
                String(b, Charsets.UTF_8)
            }
        }.onSuccess(::receber).onFailure { erro = "Não foi possível ler o arquivo: ${it.message}" }
    }
    val salvar = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) runCatching {
            ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(repo.textoAtual().toByteArray(Charsets.UTF_8)) }
        }.onSuccess { aviso = "Configuração exportada."; erro = null }.onFailure { erro = "Não foi possível gravar: ${it.message}" }
    }
    // O modo kiosk travado não deixa abrir o seletor de arquivos do Android.
    fun arquivos(acao: () -> Unit) = runCatching(acao).onFailure { erro = "Este aparelho não abriu o seletor de arquivos. Use o QR Code ou o texto." }

    Cartao("Fonte da configuração") {
        if (prefs.urlGerenciada) { Nota("A URL vem do MDM: a fonte é sempre o servidor."); return@Cartao }
        Row(verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = !local, onClick = { if (local) confirmarServidor = true })
            Text("Servidor", Modifier.padding(end = 16.dp))
            RadioButton(selected = local, onClick = { if (!local) editor = repo.textoAtual().ifEmpty { EdicaoLocal.MODELO } })
            Text("Local")
        }
        Nota(
            if (local) "O aparelho usa o próprio JSON. Não há busca periódica, e o prazo sem lista, a desativação e a remoção não valem."
            else "A lista vem da URL abaixo. Em Local, o aparelho usa um JSON próprio, sem servidor.",
        )
        Acao(if (local) "Editar o JSON" else "Montar o JSON local") { editor = repo.textoAtual().ifEmpty { EdicaoLocal.MODELO } }
        Acao("Importar um arquivo .json") { arquivos { abrir.launch(arrayOf("application/json", "text/*", "application/octet-stream")) } }
        Acao("Ler um QR Code (JSON ou endereço)") { lerCodigo(::receber) }
        if (local) Acao(if (prefs.hasPassword) "Trocar ou tirar a senha" else "Definir uma senha") { definirSenha = true }
        if (repo.textoAtual().isNotEmpty()) {
            Acao("Exportar para um arquivo") { exportar = "arquivo"; liberado = !acesso.pede }
            Acao("Exportar por QR Code") { exportar = "qr"; liberado = !acesso.pede }
        }
        aviso?.let { Nota(it) }
        erro?.let { Nota(it, erro = true) }
    }

    editor?.let { inicial ->
        EditorJson(inicial, prefs.modoLocal, onFechar = { editor = null }) { texto ->
            if (EntradaLocal.ler(texto) is EntradaLocal.Endereco) { receber(texto); editor = null; null }
            else if (aplicar(texto)) { editor = null; null } else erro
        }
    }
    if (confirmarServidor) Confirmacao(
        "Usar o servidor?",
        "O aparelho volta à lista da URL e o JSON local fica guardado. " +
            if (prefs.configUrl.isBlank()) "Ainda não há URL: informe-a abaixo e salve." else "A última lista recebida vale até a nova chegar.",
        "Usar o servidor",
        onOk = { confirmarServidor = false; repo.usarServidor(); local = false; aviso = null; erro = null },
        onCancel = { confirmarServidor = false },
    )
    if (definirSenha) SenhaLocal(prefs.hasPassword, onFechar = { definirSenha = false }) { nova ->
        val texto = runCatching { EdicaoLocal.comSenha(repo.textoAtual().ifEmpty { EdicaoLocal.MODELO }, nova) }.getOrNull()
        if (texto != null && aplicar(texto)) aviso = if (nova.isEmpty()) "Senha retirada." else "Senha definida."
        definirSenha = false
    }
    val forma = exportar
    if (forma != null && !liberado) AcessoDialog(acesso, "Exportar a configuração", onOk = { liberado = true }, onDismiss = { exportar = null })
    if (forma != null && liberado) Confirmacao(
        "Exportar a configuração?", "O JSON pode conter tokens, senhas e chaves. Guarde e envie com cuidado.", "Exportar",
        onOk = {
            exportar = null
            if (forma == "arquivo") arquivos { salvar.launch("hubweb-config.json") }
            else {
                qr = EdicaoLocal.paraQr(repo.textoAtual())
                erro = if (qr == null) "O JSON é grande demais para um QR Code (o limite é de uns 2 KB). Exporte por arquivo." else null
            }
        },
        onCancel = { exportar = null },
    )
    qr?.let { QrCodeDialog("Configuração", it, "No outro aparelho: Configurações → Conexão → Ler um QR Code.") { qr = null } }
}

@Composable
private fun EditorJson(inicial: String, local: Boolean, onFechar: () -> Unit, onSalvar: (String) -> String?) {
    var texto by remember { mutableStateOf(inicial) }
    var erro by remember { mutableStateOf<String?>(null) }
    var conferido by remember { mutableStateOf<String?>(null) }
    var descartar by remember { mutableStateOf(false) }
    fun sair() { if (texto != inicial) descartar = true else onFechar() }
    JanelaCheia({ sair() }) {
        Column(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("JSON do aparelho", style = MaterialTheme.typography.titleLarge)
            Nota("Edite ou cole um JSON no formato da lista, ou um endereço de onde baixá-lo uma vez." + if (local) "" else " Ao salvar, o aparelho passa para o modo Local.")
            OutlinedTextField(
                texto, { texto = it; erro = null; conferido = null }, Modifier.weight(1f).fillMaxWidth(),
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), isError = erro != null,
            )
            erro?.let { Nota(it, erro = true) }
            conferido?.let { Nota(it) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { sair() }) { Text("Cancelar") }
                OutlinedButton(onClick = {
                    runCatching { LeitorLista.parseConfig(texto) }.onSuccess { c ->
                        erro = null
                        val fora = ChavesConhecidas.desconhecidas(texto)
                        conferido = "Válido: ${c.items.size} sistema(s)." + if (fora.isEmpty()) "" else " Chaves não reconhecidas: ${fora.joinToString(", ")}."
                    }.onFailure { erro = "JSON inválido: ${it.message}"; conferido = null }
                }) { Text("Conferir") }
                Button(onClick = { erro = onSalvar(texto) }) { Text("Salvar") }
            }
        }
    }
    if (descartar) Confirmacao("Descartar alterações?", "O que foi editado será perdido.", "Descartar", onOk = onFechar, onCancel = { descartar = false })
}

@Composable
private fun SenhaLocal(tem: Boolean, onFechar: () -> Unit, onDefinir: (String) -> Unit) {
    var senha by remember { mutableStateOf("") }
    var repete by remember { mutableStateOf("") }
    val confere = senha.length >= 4 && senha == repete
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onFechar,
        title = { Text("Senha das Configurações") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(senha, { senha = it }, label = { Text("Senha (4 caracteres ou mais)") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                OutlinedTextField(repete, { repete = it }, label = { Text("Repita a senha") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                Nota("Sem servidor, não há como recuperar uma senha esquecida: só limpando os dados do app.")
            }
        },
        confirmButton = { TextButton(onClick = { onDefinir(senha) }, enabled = confere) { Text("Definir") } },
        dismissButton = {
            Row {
                if (tem) TextButton(onClick = { onDefinir("") }) { Text("Tirar a senha") }
                TextButton(onClick = onFechar) { Text("Cancelar") }
            }
        },
    )
}

/** Cadastro da senha rotativa no autenticador (Configurações → Segurança): só aparece para quem já entrou. */
@Composable
fun CartaoTotp(prefs: Prefs, repo: ConfigRepo, acesso: AcessoConfiguracoes) {
    var ver by remember { mutableStateOf<ChaveTotp?>(null) }
    var nova by remember { mutableStateOf<ChaveTotp?>(null) }
    var nome by remember { mutableStateOf("") }
    var erro by remember { mutableStateOf<String?>(null) }
    val t = acesso.totp
    Cartao("Senha rotativa (autenticador)") {
        if (t == null) Nota("Desligada. O código de 6 dígitos vem de um aplicativo como o Google ou o Microsoft Authenticator.")
        else {
            Nota(if (t.junto) "O código é pedido junto com a senha." else if (prefs.hasPassword) "Vale a senha ou o código." else "Só o código abre: não há senha definida.")
            Nota("Muda a cada ${t.periodo} s; ${t.tolerancia} código(s) anterior(es) ainda valem. Restam ${t.reserva.count { it !in prefs.totpReservaUsados }} código(s) de reserva.")
            t.chaves.forEach { c -> Acao("QR Code de ${c.nome}") { ver = c } }
        }
        OutlinedTextField(nome, { nome = it.take(60) }, Modifier.fillMaxWidth(), label = { Text("Nome do administrador") }, singleLine = true)
        Acao("Gerar uma chave nova", nome.isNotBlank()) { nova = ChaveTotp(nome.trim(), Totp.gerarChave()); erro = null }
        erro?.let { Nota(it, erro = true) }
    }
    ver?.let { c -> ChaveTotpDialog(c, t?.emissor ?: "HubWeb", t?.periodo ?: 30) { ver = null } }
    nova?.let { c ->
        if (!prefs.modoLocal) ChaveTotpDialog(c, t?.emissor ?: "HubWeb", t?.periodo ?: 30, "Ainda não vale: ponha esta chave em seguranca.telaConfiguracoes.totp.chaves da lista do servidor.") { nova = null }
        else ConfirmarTotp(c, t?.emissor ?: "HubWeb", t?.periodo ?: 30, onFechar = { nova = null }) {
            erro = runCatching { EdicaoLocal.comTotp(repo.textoAtual(), c) }.fold({ repo.salvarLocal(it) }, { it.message })
            nova = null
            nome = ""
        }
    }
}

private fun notaPeriodo(periodo: Int) =
    if (periodo == 30) null else "Atenção: vários autenticadores ignoram o período de $periodo s e sempre usam 30 s. Confira se o código é aceito antes de depender dele."

@Composable
private fun ChaveTotpDialog(c: ChaveTotp, emissor: String, periodo: Int, nota: String? = null, onFechar: () -> Unit) = QrCodeDialog(
    c.nome, Totp.endereco(emissor, c.nome, c.segredo, periodo), listOfNotNull(nota, notaPeriodo(periodo)).joinToString("\n").ifEmpty { null },
    "Chave: ${c.segredo}", onFechar,
)

/** Só liga a chave depois de um código certo: um cadastro errado trancaria o aparelho. */
@Composable
private fun ConfirmarTotp(c: ChaveTotp, emissor: String, periodo: Int, onFechar: () -> Unit, onOk: () -> Unit) {
    var codigo by remember { mutableStateOf("") }
    var erro by remember { mutableStateOf(false) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onFechar,
        title = { Text("Cadastre ${c.nome}") },
        text = {
            Column(Modifier.rolavel(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                QrCode(Totp.endereco(emissor, c.nome, c.segredo, periodo), "QR Code da chave", 200.dp)
                Nota("Chave: ${c.segredo}")
                notaPeriodo(periodo)?.let { Nota(it, erro = true) }
                OutlinedTextField(codigo, { codigo = it.take(10); erro = false }, label = { Text(if (erro) "Código incorreto" else "Código que apareceu") }, isError = erro, singleLine = true)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val teste = TotpConfig(false, periodo, 1, listOf(c), emptyList(), false, emissor, "")
                if (teste.conferir(codigo, Relogio.agora(), emptyList(), emptyList()) is TotpConfig.Resposta.Codigo) onOk() else erro = true
            }) { Text("Conferir e ligar") }
        },
        dismissButton = { TextButton(onClick = onFechar) { Text("Cancelar") } },
    )
}
