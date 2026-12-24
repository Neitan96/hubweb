package br.com.hubweb

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject

/** Um atalho escrito na lista: o `nome` do sistema e como ele abre. */
data class Atalho(val sistema: String, val popup: Boolean)

/**
 * Barra de atalhos para outros sistemas, ao lado da barra do sistema: `sistemas.atalhos` vale para todos e `apps[].atalhos`
 * muda só as chaves que trouxer (`false` ou `"ativo": false` = este sistema fica sem ela).
 */
data class AtalhosConfig(
    /** Aparece ao abrir o sistema; false = começa oculta, com um botão no canto para mostrar. */
    val visivel: Boolean = true,
    val embaixo: Boolean = true,
    /** Como abre o atalho que não diz: em pop-up (true) ou direto, como no hub. */
    val popup: Boolean = false,
    /** Os atalhos da barra; null = todos os cartões do hub. */
    val itens: List<Atalho>? = null,
    /** Os de "Mais sistemas"; null = todos os cartões do hub que não estão na barra; vazio = sem o botão. */
    val mais: List<Atalho>? = emptyList(),
) {
    /** Os atalhos que existem agora (o sistema está na lista e no horário), prontos para mostrar. */
    fun resolver(atual: AppItem, sistemas: List<AppItem>): Atalhos {
        fun achar(lista: List<Atalho>?) = (
            lista?.mapNotNull { a -> sistemas.firstOrNull { it.nome.equals(a.sistema, true) }?.let { AtalhoPronto(it, a.popup) } }
                ?: sistemas.filter { it.hub }.map { AtalhoPronto(it, popup) }
            ).distinctBy { it.item.id }
        val barra = achar(itens)
        val naBarra = barra.map { it.item.id }.toSet() + atual.id
        return Atalhos(barra, achar(mais).filter { it.item.id !in naBarra }, embaixo)
    }

    companion object {
        fun ler(item: Any?, geral: Any?): AtalhosConfig? {
            val doItem = bloco(item)
            val doGeral = bloco(geral)
            if (doItem == null && doGeral == null) return null
            val o = Barra.juntar(doItem, doGeral)
            if (!o.optBoolean("ativo", true)) return null
            val popup = emPopup(o.opt("abrir")) ?: false
            return AtalhosConfig(
                visivel = o.optBoolean("visivel", true),
                embaixo = Barra.embaixo(o.opt("posicao")) ?: true,
                popup = popup,
                itens = (o.opt("itens") as? JSONArray)?.let { lista(it, popup) },
                mais = when (val m = o.opt("maisSistemas")) {
                    is JSONArray -> lista(m, popup)
                    true -> null
                    else -> emptyList()
                },
            )
        }

        private fun bloco(v: Any?): JSONObject? = when (v) {
            is Boolean -> JSONObject().put("ativo", v)
            is JSONObject -> v
            else -> null
        }

        private fun emPopup(v: Any?): Boolean? = when ((v as? String)?.trim()?.lowercase()) {
            "popup", "pop-up" -> true
            "direto" -> false
            else -> null
        }

        /** `["Estoque", {"sistema": "Consulta", "abrir": "popup"}]`. */
        private fun lista(a: JSONArray, padrao: Boolean): List<Atalho> = (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i)
            val nome = (if (o != null) o.opt("sistema") else a.opt(i)) as? String ?: return@mapNotNull null
            nome.trim().takeIf { it.isNotEmpty() }?.let { Atalho(it, emPopup(o?.opt("abrir")) ?: padrao) }
        }
    }
}

class AtalhoPronto(val item: AppItem, val popup: Boolean)

/** O que mostrar: os [barra] e os do menu "Mais sistemas" ([mais]). */
class Atalhos(val barra: List<AtalhoPronto>, val mais: List<AtalhoPronto>, val embaixo: Boolean = true) {
    /** Há para onde ir a partir de [atual]? Sem nada além dele, a barra não aparece. */
    fun serve(atual: AppItem) = mais.isNotEmpty() || barra.any { it.item.id != atual.id }
}

/** Os sistemas disponíveis agora e como abrir um deles (mesmas regras do hub: PIN, identificação, crachá...). */
class AcoesAtalhos(val sistemas: List<AppItem>, val abrir: (AppItem, popup: Boolean) -> Unit) {
    /**
     * Os atalhos do sistema [aberto], pela lista em vigor: ela pode ter mudado depois que ele abriu, e a tela guarda o item
     * antigo. null = sem a barra.
     */
    fun de(aberto: AppItem): Atalhos? {
        val atual = sistemas.firstOrNull { it.id == aberto.id } ?: return null
        return atual.atalhos?.resolver(atual, sistemas)?.takeIf { it.serve(atual) }
    }
}

/** Quem mostra a tela do sistema preenche; null = sem atalhos. */
val LocalAtalhos = compositionLocalOf<AcoesAtalhos?> { null }

/** Os atalhos da tela de [item]; null = sem a barra. */
@Composable
fun atalhosDe(item: AppItem): Atalhos? {
    val acoes = LocalAtalhos.current ?: return null
    return remember(item.id, acoes) { acoes.de(item) }
}

/** A barra: esconder, os ícones dos sistemas (rolam para o lado se não couberem) e "Mais sistemas". Nada nela recebe o foco. */
@Composable
fun BarraAtalhos(atual: AppItem, atalhos: Atalhos, altura: Dp, onEsconder: () -> Unit) {
    val embaixo = atalhos.embaixo
    val abrir = LocalAtalhos.current?.abrir ?: return
    Box(Modifier.fillMaxWidth().height(altura).background(MaterialTheme.colorScheme.surfaceVariant)) {
        Row(Modifier.fillMaxWidth().height(altura), verticalAlignment = Alignment.CenterVertically) {
            // Na mesma ponta em que fica o botão de mostrar; a outra barra usa a ponta direita.
            IconButton(onClick = onEsconder, modifier = Modifier.semFoco()) {
                Icon(if (embaixo) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowUp, "Esconder atalhos")
            }
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                atalhos.barra.forEach { a ->
                    val aberto = a.item.id == atual.id
                    Box(
                        Modifier.width(maxOf(altura, 48.dp)).fillMaxHeight().semFoco()
                            .clickable(enabled = !aberto) { abrir(a.item, a.popup) }
                            .semantics { contentDescription = a.item.nome; selected = aberto },
                        Alignment.Center,
                    ) {
                        IconeSistema(a.item, 28.dp)
                        // O sistema aberto fica marcado.
                        if (aberto) Box(Modifier.align(Alignment.BottomCenter).width(28.dp).height(3.dp).background(MaterialTheme.colorScheme.primary))
                    }
                }
            }
            MaisSistemas(atalhos.mais, abrir)
        }
        HorizontalDivider(Modifier.align(if (embaixo) Alignment.TopCenter else Alignment.BottomCenter))
    }
}

@Composable
private fun MaisSistemas(sistemas: List<AtalhoPronto>, abrir: (AppItem, Boolean) -> Unit) {
    if (sistemas.isEmpty()) return
    var aberto by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { aberto = true }, modifier = Modifier.semFoco()) { Icon(painterResource(R.drawable.ic_apps), "Mais sistemas") }
        DropdownMenu(aberto, { aberto = false }) {
            sistemas.forEach { a ->
                DropdownMenuItem(
                    text = { Text(a.item.nome) }, leadingIcon = { IconeSistema(a.item, 24.dp) },
                    onClick = { aberto = false; abrir(a.item, a.popup) },
                )
            }
        }
    }
}
