package br.com.hubweb

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.json.JSONObject

/** Bloco `aviso` do chat (geral e por canal): o visual da faixa de mensagem nova. O que faltar fica com o visual padrão. */
data class AvisoConversa(
    /** Um dos [PRONTOS], [LOGO] ou uma imagem ([Recursos.referencia]); null = sem ícone. */
    val icone: String? = null,
    val cores: Map<String, Int> = emptyMap(),
) {
    /** As cores da faixa sobre [fundoPadrao], trocadas por preto ou branco se não derem para ler. */
    fun paleta(fundoPadrao: Int): Cor {
        val fundo = cores["fundo"] ?: fundoPadrao
        val texto = Cores.legivel(fundo, cores["texto"])
        return Cor(fundo, texto, Cores.legivel(fundo, cores["icone"] ?: texto), Cores.legivel(fundo, cores["botao"] ?: texto))
    }

    data class Cor(val fundo: Int, val texto: Int, val icone: Int, val botao: Int)

    companion object {
        const val LOGO = "logo"
        private const val SEM = "sem"
        val PRONTOS = setOf("envelope", "sino", "alerta")
        private val CORES = listOf("fundo", "texto", "icone", "botao")

        /** Lê o bloco; o que ele não define vem de [base]. `icone: "sem"` tira o ícone herdado. */
        fun parse(o: JSONObject?, base: AvisoConversa = AvisoConversa()): AvisoConversa {
            if (o == null) return base
            val texto = if (o.isNull("icone")) "" else o.optString("icone").trim()
            val nome = texto.lowercase()
            val cores = o.optJSONObject("cores")
            return AvisoConversa(
                icone = if (nome == SEM) null else nome.takeIf { it in PRONTOS || it == LOGO } ?: Recursos.referencia(texto) ?: base.icone,
                cores = base.cores + CORES.mapNotNull { k -> Cores.ler(cores?.optString(k))?.let { k to it } },
            )
        }
    }
}

/**
 * Mensagem nova: faixa no topo, por cima do sistema aberto. Não é uma janela e nada nela aceita foco, para a leitura do
 * leitor de códigos (e o Enter dele) continuar indo para o sistema. Tocar na faixa abre o chat.
 */
@Composable
fun ConversaFaixa(conversa: Conversa, meuNome: String, modifier: Modifier = Modifier) {
    if (conversa.config == null) return
    val (canal, m) = conversa.aviso ?: return
    if (conversa.aberta && conversa.canal === canal) return
    // Canal com senha no app: a faixa avisa, sem mostrar o que foi dito nem deixar responder.
    val fechado = canal.config.senhaAppSha256 != null && !canal.liberado
    val visual = canal.config.aviso
    val p = visual.paleta(MaterialTheme.colorScheme.primaryContainer.toArgb() and 0xffffff)
    Surface(
        modifier = modifier.fillMaxWidth().padding(8.dp),
        shape = RoundedCornerShape(12.dp),
        color = cor(p.fundo), contentColor = cor(p.texto),
        shadowElevation = 6.dp,
    ) {
        Column(Modifier.padding(start = 16.dp, end = 4.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconeAviso(visual.icone, canal.config.aparencia.logo, p.icone)
                Column(Modifier.weight(1f).semFoco().clickable { conversa.abrir(canal) }.padding(vertical = 8.dp)) {
                    Text(
                        (if (fechado) "Mensagem nova" else "Mensagem de ${m.de}") + (if (conversa.canais.size > 1) " em ${canal.config.nome}" else "") +
                            if (canal.naoLidas > 1) " (${canal.naoLidas} novas)" else "",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(if (fechado) "Toque para abrir com a senha do canal." else m.texto, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { conversa.dispensarAviso() }, modifier = Modifier.semFoco()) { Icon(Icons.Default.Close, "Fechar") }
            }
            if (!fechado && conversa.config?.tela?.botoes != "sem") Rapidas(canal.config.respostasRapidas, cor(p.botao)) { conversa.responder(canal, meuNome, it) }
        }
    }
}

/** Uma imagem que não carrega (sem rede, apagada) vira o envelope. */
@Composable
private fun IconeAviso(icone: String?, logo: String?, corIcone: Int) {
    if (icone == null) return
    val m = Modifier.padding(end = 12.dp).size(32.dp)
    val img = rememberImagem((if (icone == AvisoConversa.LOGO) logo else icone).takeIf { it !in AvisoConversa.PRONTOS })
    if (img != null) return Image(img, null, m, contentScale = ContentScale.Fit)
    val desenho = when (icone) { "sino" -> Icons.Default.Notifications; "alerta" -> Icons.Default.Warning; else -> Icons.Default.Email }
    Icon(desenho, null, m, tint = cor(corIcone))
}
