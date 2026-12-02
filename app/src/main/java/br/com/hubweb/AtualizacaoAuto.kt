package br.com.hubweb

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject

/**
 * Atualização automática de um sistema (`atualizacaoAuto` no item de `apps`, ou `atualizacaoAutoPadrao` na raiz da lista
 * para todos): recarrega a página sozinha de tempos em tempos. Tudo é opcional; sem o bloco, nada muda.
 *
 * Forma curta: `"atualizacaoAuto": 15` (liga, a cada 15 min), `true` / `false` (liga com o padrão / desliga).
 */
data class AtualizacaoAutoConfig(
    /** Ligada por padrão neste sistema. */
    val ativo: Boolean = false,
    /** Intervalo, em minutos, desde o último carregamento da página (1 a 1440). */
    val minutos: Int = 30,
    /** Só recarrega se o aparelho estiver sem toque (nem tecla nem leitor) há `ociosoSegundos`. */
    val somenteOcioso: Boolean = true,
    val ociosoSegundos: Int = 60,
    /** true = volta à `urlInicial`; false = recarrega a página em que o usuário está. */
    val paginaInicial: Boolean = false,
    /** Não recarrega enquanto o foco está num campo de texto da página (só WebView; o Gecko não informa). */
    val naoSeEditando: Boolean = true,
    /** Também recarrega os sistemas que estão na memória mas não na tela (só WebView). */
    val segundoPlano: Boolean = false,
    /** O usuário pode ligar, desligar e escolher o intervalo (botão na barra do sistema). A escolha dele vale sobre `ativo` e `minutos`. */
    val usuarioPode: Boolean = false,
    /** Intervalos oferecidos ao usuário, em minutos. */
    val opcoesMinutos: List<Int> = OPCOES_PADRAO,
    val titulo: String = "Atualização automática",
    val rotulo: String = "Atualizar sozinho",
    /** `{min}` vira o número de minutos. */
    val textoOpcao: String = "A cada {min} min",
    val textoFechar: String = "Fechar",
) {
    companion object {
        val OPCOES_PADRAO = listOf(5, 10, 15, 30, 60)

        /** Lê um bloco `atualizacaoAuto` (objeto, número ou booleano) por cima de [base] (o `atualizacaoAutoPadrao` da raiz). */
        fun parse(v: Any?, base: AtualizacaoAutoConfig = AtualizacaoAutoConfig()): AtualizacaoAutoConfig = when (v) {
            is Boolean -> base.copy(ativo = v)
            is Number -> base.copy(ativo = true, minutos = v.toInt().coerceIn(1, 1440))
            is JSONObject -> {
                fun str(k: String, d: String) = if (v.isNull(k)) d else v.optString(k).trim().take(80).ifEmpty { d }
                fun bool(k: String, d: Boolean) = if (v.isNull(k)) d else v.optBoolean(k, d)
                base.copy(
                    ativo = bool("ativo", base.ativo),
                    minutos = if (v.has("minutos")) v.optInt("minutos", base.minutos).coerceIn(1, 1440) else base.minutos,
                    somenteOcioso = bool("somenteOcioso", base.somenteOcioso),
                    ociosoSegundos = if (v.has("ociosoSegundos")) v.optInt("ociosoSegundos", base.ociosoSegundos).coerceIn(0, 3600) else base.ociosoSegundos,
                    paginaInicial = bool("paginaInicial", base.paginaInicial),
                    naoSeEditando = bool("naoSeEditando", base.naoSeEditando),
                    segundoPlano = bool("segundoPlano", base.segundoPlano),
                    usuarioPode = bool("usuarioPode", base.usuarioPode),
                    opcoesMinutos = opcoes(v.opt("opcoesMinutos")) ?: base.opcoesMinutos,
                    titulo = str("titulo", base.titulo),
                    rotulo = str("rotulo", base.rotulo),
                    textoOpcao = str("textoOpcao", base.textoOpcao),
                    textoFechar = str("textoFechar", base.textoFechar),
                )
            }
            else -> base
        }

        private fun opcoes(v: Any?): List<Int>? {
            val arr = v as? JSONArray ?: return null
            val l = (0 until arr.length()).mapNotNull { arr.optInt(it, 0).takeIf { n -> n in 1..1440 } }.distinct().sorted().take(12)
            return l.ifEmpty { null }
        }

        /**
         * Já é hora de recarregar? [desde]: instante do último carregamento; [ocioMs]: tempo sem toque.
         * Fora da tela só vale com `segundoPlano`; o ocioso só conta para o sistema da tela.
         */
        fun deveAtualizar(cfg: AtualizacaoAutoConfig, minutos: Int, desde: Long, agora: Long, ocioMs: Long, naTela: Boolean): Boolean {
            if (minutos <= 0) return false
            if (!naTela && !cfg.segundoPlano) return false
            if (agora - desde < minutos * 60_000L) return false
            if (naTela && cfg.somenteOcioso && ocioMs < cfg.ociosoSegundos * 1000L) return false
            return true
        }
    }
}

/** O botão da barra do sistema que abre as opções de atualização automática. */
class AutoBotao(val ativo: Boolean, val descricao: String, val aoClicar: () -> Unit)

/**
 * Estado da atualização automática: quando cada sistema carregou a última vez e a escolha do usuário (nas Prefs).
 * A decisão de recarregar é feita pelo `WebPool` (WebView) e pela MainActivity (Gecko), a cada tick de 15 s.
 */
class AtualizacaoAuto(private val prefs: Prefs) {
    private val ultimo = HashMap<String, Long>()
    private val pendentes = HashSet<String>()

    /** Intervalo em minutos que vale agora para o sistema (0 = desligada): a escolha do usuário, se ele pode escolher, senão a da lista. */
    fun minutos(item: AppItem): Int {
        val c = item.atualizacaoAuto
        if (c.usuarioPode) prefs.autoEscolha(item.id)?.let { return it }
        return if (c.ativo) c.minutos else 0
    }

    fun marcar(id: String, agora: Long = android.os.SystemClock.elapsedRealtime()) { ultimo[id] = agora; pendentes.remove(id) }

    fun desde(id: String, agora: Long = android.os.SystemClock.elapsedRealtime()): Long = ultimo.getOrPut(id) { agora }

    /** Evita pedir duas vezes o mesmo recarregamento enquanto a checagem de "editando" responde. */
    fun reservar(id: String): Boolean = pendentes.add(id)
    fun liberar(id: String) { pendentes.remove(id) }

    fun escolher(item: AppItem, minutos: Int) = prefs.setAutoEscolha(item.id, minutos)

    /** Botão da barra: só para sistemas em que o usuário pode escolher. */
    fun botao(item: AppItem, abrir: () -> Unit): AutoBotao? =
        if (item.atualizacaoAuto.usuarioPode) AutoBotao(minutos(item) > 0, item.atualizacaoAuto.titulo, abrir) else null
}

/** Diálogo do usuário: liga/desliga e escolhe o intervalo entre as `opcoesMinutos` do sistema. */
@Composable
fun AutoAtualizarDialog(item: AppItem, minutosAtual: Int, onEscolher: (Int) -> Unit, onFechar: () -> Unit) {
    val c = item.atualizacaoAuto
    val opcoes = (c.opcoesMinutos + listOfNotNull(minutosAtual.takeIf { it > 0 })).distinct().sorted()
    val padrao = c.minutos.takeIf { it in opcoes } ?: opcoes.first()
    AlertDialog(
        onDismissRequest = onFechar,
        title = { Text("${c.titulo} — ${item.nome}") },
        text = {
            Column {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(c.rotulo, Modifier.weight(1f))
                    Switch(checked = minutosAtual > 0, onCheckedChange = { onEscolher(if (it) padrao else 0) })
                }
                if (minutosAtual > 0) opcoes.forEach { m ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onEscolher(m) }.padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = m == minutosAtual, onClick = { onEscolher(m) })
                        Text(c.textoOpcao.replace("{min}", m.toString()))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onFechar) { Text(c.textoFechar) } },
    )
}
