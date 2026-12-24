package br.com.hubweb

import android.content.Context
import android.webkit.WebView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.json.JSONObject

/** `acessibilidade` do item: o que o botão da barra oferece ao usuário. */
data class AcessibilidadeConfig(
    val escalaTexto: Boolean = true,
    /** Maior escala do texto, em %. */
    val escalaMaxima: Int = 200,
    val altoContraste: Boolean = true,
    /** Tamanho mínimo dos botões e campos, em dp; 0 = não oferece. */
    val alvoMinimoDp: Int = 48,
) {
    /** As escalas que o usuário pode escolher. */
    val escalas: List<Int> get() = if (escalaTexto) ESCALAS.filter { it <= escalaMaxima } else listOf(100)

    companion object {
        private val ESCALAS = listOf(100, 115, 130, 150, 175, 200, 250, 300)

        /** true ou um objeto liga o botão; false tira; ausente segue [padrao] (`sistemas.acessibilidade`). null = sem botão. */
        fun parse(v: Any?, padrao: AcessibilidadeConfig? = null): AcessibilidadeConfig? = when (v) {
            is Boolean -> if (v) padrao ?: AcessibilidadeConfig() else null
            is JSONObject -> {
                fun sim(k: String) = v.isNull(k) || v.optBoolean(k, true)
                AcessibilidadeConfig(
                    sim("escalaTexto"), v.optInt("escalaMaxima", 200).coerceIn(115, 300), sim("altoContraste"),
                    if (v.isNull("alvoMinimoDp")) 48 else v.optInt("alvoMinimoDp", 48).let { if (it <= 0) 0 else it.coerceIn(32, 96) },
                ).takeIf { sim("ativo") && (it.escalaTexto || it.altoContraste || it.alvoMinimoDp > 0) }
            }
            else -> padrao
        }
    }
}

/** O que o usuário escolheu num sistema. */
data class EscolhaAcesso(val escala: Int = 100, val contraste: Boolean = false, val alvo: Boolean = false) {
    val padrao: Boolean get() = this == EscolhaAcesso()
}

/** Escala do texto, alto contraste e alvos maiores, por sistema; a escolha fica guardada no aparelho. */
object Acessibilidade {
    private var prefs: Prefs? = null
    private val escolhas = mutableStateMapOf<String, EscolhaAcesso>()

    /** Avisa quem mostra as páginas que a escolha deste item mudou. */
    var aoMudar: ((AppItem) -> Unit)? = null

    fun iniciar(p: Prefs) {
        prefs = p
        escolhas.clear()
        runCatching {
            val o = JSONObject(p.acessibilidadeJson.ifEmpty { "{}" })
            for (k in o.keys()) o.optJSONObject(k)?.let { escolhas[k] = EscolhaAcesso(it.optInt("escala", 100), it.optBoolean("contraste"), it.optBoolean("alvo")) }
        }
    }

    /** A escolha do usuário, só no que a lista oferece hoje. */
    fun de(item: AppItem): EscolhaAcesso = limitar(item.acessibilidade, escolhas[item.id])

    internal fun limitar(cfg: AcessibilidadeConfig?, e: EscolhaAcesso?): EscolhaAcesso =
        if (cfg == null || e == null) EscolhaAcesso()
        else EscolhaAcesso(cfg.escalas.lastOrNull { it <= e.escala } ?: 100, e.contraste && cfg.altoContraste, e.alvo && cfg.alvoMinimoDp > 0)

    fun escolher(item: AppItem, e: EscolhaAcesso) {
        if (e.padrao) escolhas.remove(item.id) else escolhas[item.id] = e
        prefs?.acessibilidadeJson = JSONObject(escolhas.mapValues { (_, v) -> JSONObject().put("escala", v.escala).put("contraste", v.contraste).put("alvo", v.alvo) } as Map<*, *>).toString()
        aoMudar?.invoke(item)
    }

    /** O que o script da página (res/raw/hubweb_acessibilidade.js) recebe. */
    fun paraScript(item: AppItem): JSONObject = de(item).let { JSONObject().put("contraste", it.contraste).put("alvo", if (it.alvo) item.acessibilidade?.alvoMinimoDp ?: 0 else 0) }

    fun script(ctx: Context): String = ctx.resources.openRawResource(R.raw.hubweb_acessibilidade).bufferedReader().use { it.readText() }

    /** Escala do texto no WebView: a do item (`zoom`) e a do usuário se multiplicam. */
    fun zoom(item: AppItem): Int = (item.zoom * de(item).escala / 100).coerceIn(50, 500)

    fun aplicar(wv: WebView, item: AppItem) {
        if (item.acessibilidade == null) return
        wv.settings.textZoom = zoom(item)
        wv.evaluateJavascript("window.__hwAcess&&window.__hwAcess(${paraScript(item)})", null)
    }
}

/** Botão da barra com as opções de acessibilidade, e a janela delas; null em item sem `acessibilidade`. */
@Composable
fun botaoAcessibilidade(item: AppItem): BotaoBarra? {
    val cfg = item.acessibilidade ?: return null
    var aberto by remember(item.id) { mutableStateOf(false) }
    val e = Acessibilidade.de(item)
    if (aberto) JanelaAcessibilidade(item, cfg, e) { aberto = false }
    return BotaoBarra(
        Barra.ACESSIBILIDADE, "Acessibilidade" + if (e.padrao) "" else ", com ajustes ligados",
        painterResource(R.drawable.ic_accessibility), ativo = !e.padrao,
    ) { aberto = true }
}

@Composable
private fun JanelaAcessibilidade(item: AppItem, cfg: AcessibilidadeConfig, e: EscolhaAcesso, fechar: () -> Unit) {
    AlertDialog(
        onDismissRequest = fechar,
        title = { Text("Acessibilidade") },
        text = {
            Column(Modifier.rolavel(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (cfg.escalaTexto) {
                    val escalas = cfg.escalas
                    val i = escalas.indexOf(e.escala).coerceAtLeast(0)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Texto: ${e.escala}%", Modifier.weight(1f))
                        OutlinedButton({ Acessibilidade.escolher(item, e.copy(escala = escalas[i - 1])) }, Modifier.semantics { contentDescription = "Diminuir o texto" }, enabled = i > 0) { Text("A−") }
                        OutlinedButton({ Acessibilidade.escolher(item, e.copy(escala = escalas[i + 1])) }, Modifier.semantics { contentDescription = "Aumentar o texto" }, enabled = i < escalas.lastIndex) { Text("A+") }
                    }
                }
                if (cfg.altoContraste) Opcao("Alto contraste", e.contraste) { Acessibilidade.escolher(item, e.copy(contraste = it)) }
                if (cfg.alvoMinimoDp > 0) Opcao("Botões maiores, para usar com luva", e.alvo) { Acessibilidade.escolher(item, e.copy(alvo = it)) }
                Text("Vale só para ${item.nome}, neste aparelho.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(fechar) { Text("Pronto") } },
        dismissButton = { TextButton({ Acessibilidade.escolher(item, EscolhaAcesso()) }, enabled = !e.padrao) { Text("Voltar ao normal") } },
    )
}

@Composable
private fun Opcao(texto: String, ligada: Boolean, aoMudar: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(ligada, role = Role.Switch, onValueChange = aoMudar),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(texto, Modifier.weight(1f))
        Switch(ligada, onCheckedChange = null)
    }
}
