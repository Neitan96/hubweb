package br.com.hubweb

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TIPO_APK = "application/vnd.android.package-archive"
private fun pastaApk(ctx: Context) = File(ctx.cacheDir, "apk-configurado")

/** O APK compartilhado leva o token: não fica no aparelho além do uso. */
fun limparApkCompartilhado(ctx: Context) { pastaApk(ctx).deleteRecursively() }

/** Configurações > Suporte: gera um APK do próprio HubWeb com a configuração deste aparelho. */
@Composable
fun CartaoApk(prefs: Prefs, repo: ConfigRepo, acesso: AcessoConfiguracoes) {
    val regra = repo.regraApk
    if (regra == RegraApk.BLOQUEAR || !prefs.temFonte) return
    val ctx = LocalContext.current
    val escopo = rememberCoroutineScope()
    var comToken by remember { mutableStateOf(false) }
    /** "salvar" ou "enviar": esperando a senha (quando há uma) e a confirmação. */
    var destino by remember { mutableStateOf<String?>(null) }
    var liberado by remember { mutableStateOf(false) }
    var gerando by remember { mutableStateOf(false) }
    var aviso by remember { mutableStateOf<String?>(null) }
    var erro by remember { mutableStateOf<String?>(null) }
    val temToken = prefs.token.isNotEmpty() || prefs.chaveLista.isNotEmpty()
    val leva = comToken && regra == RegraApk.PERMITIR

    fun gerar(pronto: String, escrever: (Fluxo) -> Unit, depois: () -> Unit = {}) {
        gerando = true; aviso = "Gerando…"; erro = null
        escopo.launch {
            val r = withContext(Dispatchers.IO) { runCatching { escrever(ApkInicial.gerar(ctx, prefs, repo, leva)) } }
            gerando = false
            aviso = if (r.isSuccess) pronto else null
            r.onSuccess {
                AppLog.historico("APK com a configuração → gerado ${if (leva) "com" else "sem"} o token")
                depois()
            }.onFailure { erro = "Não foi possível gerar: ${it.message ?: it.javaClass.simpleName}" }
        }
    }

    val salvar = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(TIPO_APK)) { uri ->
        if (uri != null) gerar("APK salvo.", { f -> ctx.contentResolver.openOutputStream(uri, "wt")!!.use { f.escrever(it) } })
    }
    fun enviar() {
        val arquivo = File(pastaApk(ctx), ApkInicial.nomeArquivo(ctx))
        gerar("APK pronto.", { f ->
            limparApkCompartilhado(ctx)
            arquivo.parentFile!!.mkdirs()
            check(arquivo.parentFile!!.usableSpace > f.tamanho + 50_000_000) { "falta espaço no aparelho" }
            arquivo.outputStream().use { f.escrever(it) }
        }) {
            runCatching {
                val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.arquivos", arquivo)
                val i = Intent(Intent.ACTION_SEND).setType(TIPO_APK).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                i.clipData = ClipData.newRawUri(null, uri)
                ctx.startActivity(Intent.createChooser(i, "Enviar o APK"))
            }.onFailure { aviso = null; erro = "Este aparelho não abriu a tela de compartilhar." }
        }
    }

    Cartao("APK com esta configuração") {
        Nota("Gera o instalador do HubWeb já com " + (if (prefs.modoLocal) "o JSON deste aparelho" else "o endereço da lista") + ". Vale na primeira abertura, em aparelho sem configuração.")
        if (temToken && regra == RegraApk.PERMITIR) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(comToken, { comToken = it }, enabled = !gerando)
            Text("Incluir o token e a chave de assinatura", Modifier.weight(1f))
        }
        if (temToken && regra == RegraApk.SEM_TOKEN) Nota("A lista não permite incluir o token: será preciso digitá-lo no outro aparelho.")
        if (ApkInicial.tokenNoApp) Nota("Este é o app da empresa: o endereço e o token dela vão no APK mesmo sem marcar a opção.", erro = true)
        Acao("Salvar o APK", !gerando) { destino = "salvar"; liberado = !acesso.pede }
        Acao("Compartilhar o APK", !gerando) { destino = "enviar"; liberado = !acesso.pede }
        aviso?.let { Nota(it) }
        erro?.let { Nota(it, erro = true) }
    }

    val d = destino
    if (d != null && !liberado) AcessoDialog(acesso, "Gerar o APK", onOk = { liberado = true }, onDismiss = { destino = null })
    if (d != null && liberado) Confirmacao(
        "Gerar o APK?",
        (if (leva) "Quem tiver o arquivo consegue ler o token e a chave de assinatura. " else "O token e a chave de assinatura das Configurações não vão junto. ") +
            (if (prefs.modoLocal) "O JSON vai inteiro, com as senhas e os tokens escritos nele. " else "") + "Envie só por um caminho de confiança.",
        "Gerar",
        onOk = {
            destino = null
            if (d == "enviar") enviar()
            else runCatching { salvar.launch(ApkInicial.nomeArquivo(ctx)) }.onFailure { erro = "Este aparelho não abriu o seletor de arquivos. Use o painel de gerência." }
        },
        onCancel = { destino = null },
    )
}

/** Primeira abertura de um APK gerado: mostra de onde vem a configuração antes de usá-la. */
@Composable
fun OfertaApkDialog(c: ConfigInicial, onUsar: () -> String?, onRecusar: () -> Unit) {
    var erro by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = {},
        title = { Text("Usar a configuração deste APK?") },
        text = {
            Column(Modifier.rolavel(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (c.textoLocal != null) {
                    val n = remember(c) { runCatching { LeitorLista.parseConfig(c.textoLocal).items.size }.getOrNull() }
                    Text("JSON próprio (modo Local)" + (n?.let { ", com $it sistema(s)" } ?: ""))
                }
                if (c.url.isNotEmpty()) Text("Endereço da lista:\n${c.url}")
                if (c.token.isNotEmpty()) Text("Inclui o token de acesso.")
                if (c.origem.isNotEmpty()) Nota("Gerado em ${c.origem}.")
                Nota("Quem define a lista controla os sistemas deste aparelho. Só use se reconhecer a origem.")
                erro?.let { Nota(it, erro = true) }
            }
        },
        confirmButton = { TextButton(onClick = { erro = onUsar() }) { Text("Usar") } },
        dismissButton = { TextButton(onClick = onRecusar) { Text("Não usar") } },
    )
}
