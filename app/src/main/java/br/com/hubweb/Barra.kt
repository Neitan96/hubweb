package br.com.hubweb

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject

/** Um botão da barra de um sistema: aparece direto nela ou dentro de "Mais opções". */
class BotaoBarra(
    /** Nome usado em `barra.principais`. */
    val id: String,
    val texto: String,
    val icone: Painter,
    /** Aparece colorido: está com algo ligado. */
    val ativo: Boolean = false,
    /** Número em cima do ícone (mensagens não lidas). */
    val avisos: Int = 0,
    /** false = não recebe o foco, para o Enter do leitor de códigos não o acionar. */
    val foco: Boolean = true,
    val aoClicar: () -> Unit,
)

/** Quais botões ficam na barra e quais vão para "Mais opções" (`barra.maisOpcoes` e `barra.principais`). */
object Barra {
    const val VOLTAR = "voltar"
    const val ATUALIZAR = "atualizar"
    const val INICIO = "inicio"
    const val LEITOR = "leitor"
    const val USUARIO = "usuario"
    const val AUTO = "atualizacaoAuto"
    const val TECLADO = "teclado"
    const val ACESSIBILIDADE = "acessibilidade"
    const val CONVERSA = "conversa"
    const val ESCONDER = "esconder"
    /** O próprio "Mais opções": não é um nome para `barra.principais`. */
    const val MAIS = "maisOpcoes"
    val BOTOES = listOf(VOLTAR, ATUALIZAR, INICIO, LEITOR, USUARIO, AUTO, TECLADO, ACESSIBILIDADE, CONVERSA, ESCONDER)
    val PRINCIPAIS = listOf(VOLTAR, ATUALIZAR)

    /**
     * Altura que a barra embaixo (ou o botão de mostrá-la) ocupa na tela aberta; 0 = nada. Os botões flutuantes
     * param acima dela, para não cobrir "Mais opções".
     */
    var alturaEmbaixo by mutableStateOf(0.dp)

    /** `barra` do item por cima da geral (`sistemas.barra`), chave por chave. */
    fun juntar(item: JSONObject?, geral: JSONObject?): JSONObject {
        val r = JSONObject()
        for (o in listOfNotNull(geral, item)) for (k in o.keys()) if (!o.isNull(k)) r.put(k, o.get(k))
        return r
    }

    /** O número em cima do ícone, que tem pouco espaço. */
    fun contagem(n: Int) = if (n > 99) "99+" else n.toString()

    /** `posicao`: "baixo" (true) ou "topo" (false); null = não veio ou não vale. */
    fun embaixo(posicao: Any?): Boolean? = when ((posicao as? String)?.trim()?.lowercase()) {
        "baixo", "embaixo", "bottom", "inferior" -> true
        "topo", "cima", "top", "superior" -> false
        else -> null
    }

    /** Os botões em destaque, na ordem da lista; null = sem "Mais opções", todos na barra. */
    fun principais(barra: JSONObject): List<String>? {
        if (!barra.optBoolean("maisOpcoes", false)) return null
        val nomes = when (val v = barra.opt("principais")) {
            is JSONArray -> (0 until v.length()).map { v.optString(it) }
            is String -> v.split(',')
            else -> return PRINCIPAIS
        }
        return nomes.mapNotNull { n -> BOTOES.firstOrNull { it.equals(n.trim(), true) } }.distinct()
    }

    /** Separa os da barra (primeiro) dos de "Mais opções". Um só no menu fica na barra: ocupa o mesmo lugar e poupa um toque. */
    fun <T> dividir(botoes: List<T>, principais: List<String>?, id: (T) -> String): Pair<List<T>, List<T>> {
        if (principais == null) return botoes to emptyList()
        val barra = principais.mapNotNull { p -> botoes.firstOrNull { id(it) == p } }
        val menu = botoes.filter { id(it) !in principais }
        return if (menu.size == 1) barra + menu to emptyList() else barra to menu
    }
}

@Composable
fun botaoAtualizar(aoClicar: () -> Unit) = BotaoBarra(Barra.ATUALIZAR, "Atualizar página", rememberVectorPainter(Icons.Default.Refresh), aoClicar = aoClicar)

@Composable
fun botaoInicio(aoClicar: () -> Unit) = BotaoBarra(Barra.INICIO, "Página inicial", rememberVectorPainter(Icons.Default.Home), aoClicar = aoClicar)

@Composable
fun botaoLeitor(aoClicar: () -> Unit) = BotaoBarra(Barra.LEITOR, "Ler código com a câmera", painterResource(R.drawable.ic_qr_scan), aoClicar = aoClicar)

@Composable
fun botaoUsuario(aoClicar: () -> Unit) = BotaoBarra(Barra.USUARIO, "Trocar usuário", rememberVectorPainter(Icons.Default.Person), aoClicar = aoClicar)

/** O chat, com o número de não lidas; null com o chat desligado. */
@Composable
fun botaoConversa(): BotaoBarra? {
    val conversa = Conversa.atual ?: return null
    if (conversa.config == null) return null
    return BotaoBarra(Barra.CONVERSA, "Conversa", rememberVectorPainter(Icons.Default.Email), avisos = conversa.naoLidas, foco = false) { conversa.abrir() }
}

@Composable
private fun IconeBarra(b: BotaoBarra, descricao: String?) {
    BadgedBox(badge = { if (b.avisos > 0) Badge { Text(Barra.contagem(b.avisos)) } }) {
        Icon(b.icone, descricao, tint = if (b.ativo) MaterialTheme.colorScheme.primary else LocalContentColor.current)
    }
}

@Composable
fun BotaoNaBarra(b: BotaoBarra) {
    // "Mais opções" fica na ponta da tela: com "99+", ícone e número recuam mais para caber.
    val recuo = if (b.id != Barra.MAIS || b.avisos == 0) 0.dp else if (b.avisos > 99) 9.dp else 5.dp
    Box {
        IconButton(onClick = b.aoClicar, modifier = if (b.foco) Modifier else Modifier.semFoco()) {
            Icon(
                b.icone, b.texto + if (b.avisos > 0) ", ${b.avisos} não lidas" else "",
                // Os três pontos de "Mais opções" ficam bem onde o número começa: dão lugar a ele.
                Modifier.offset(x = -recuo),
                tint = if (b.ativo) MaterialTheme.colorScheme.primary else LocalContentColor.current,
            )
        }
        // Por fora do botão, que é recortado em círculo e comeria a ponta de um "99+".
        if (b.avisos > 0) Badge(Modifier.align(Alignment.CenterStart).offset(x = if (recuo > 5.dp) 18.dp else 22.dp, y = (-8).dp).clearAndSetSemantics { }) { Text(Barra.contagem(b.avisos)) }
    }
}

/** Botão "Mais opções", com os [botoes] que não estão em destaque; mostra na barra o que eles avisariam. Vazio = nada. */
@Composable
fun MaisOpcoes(botoes: List<BotaoBarra>) {
    if (botoes.isEmpty()) return
    var aberto by remember { mutableStateOf(false) }
    Box {
        val avisos = botoes.sumOf { it.avisos }
        val ativo = botoes.any { it.ativo }
        BotaoNaBarra(BotaoBarra(Barra.MAIS, "Mais opções", rememberVectorPainter(Icons.Default.MoreVert), ativo, avisos, foco = false) { aberto = true })
        DropdownMenu(aberto, { aberto = false }) {
            botoes.forEach { b ->
                DropdownMenuItem(text = { Text(b.texto) }, leadingIcon = { IconeBarra(b, null) }, onClick = { aberto = false; b.aoClicar() })
            }
        }
    }
}
