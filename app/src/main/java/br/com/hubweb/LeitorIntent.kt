package br.com.hubweb

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject

/** `leitor.intent`: o leitor do coletor (DataWedge e parecidos) entrega o código por um intent de broadcast. */
data class LeitorIntentConfig(
    val acao: String,
    /** Onde vem o código; vale o primeiro que tiver texto. */
    val extras: List<String> = listOf(EXTRA_PADRAO),
    /** O que digitar depois do código: "enter", "tab" ou "" (nada); null = o `leitorSufixo` do sistema. */
    val sufixo: String? = null,
    /** Permissão que o app do leitor precisa ter para ser ouvido; null = qualquer app do aparelho. */
    val permissao: String? = null,
) {
    companion object {
        const val EXTRA_PADRAO = "com.symbol.datawedge.data_string"
        private val NOME = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+")

        /** null = desligado: sem o bloco, com `ativo: false` ou sem uma `acao` própria (as do Android não valem). */
        fun parse(leitor: JSONObject?): LeitorIntentConfig? {
            val o = leitor?.optJSONObject("intent") ?: return null
            if (!o.isNull("ativo") && !o.optBoolean("ativo", true)) return null
            fun str(k: String) = if (o.isNull(k)) "" else o.optString(k).trim()
            val acao = str("acao").takeIf { NOME.matches(it) && it.length <= 200 && !it.startsWith("android.") } ?: return null
            val extras = when (val e = o.opt("extra")) {
                is JSONArray -> (0 until e.length()).map { e.optString(it).trim() }
                is String -> listOf(e.trim())
                else -> emptyList()
            }.filter { it.isNotEmpty() }.distinct().take(5)
            return LeitorIntentConfig(
                acao, extras.ifEmpty { listOf(EXTRA_PADRAO) },
                if (o.isNull("sufixo")) null else when (str("sufixo").lowercase()) { "enter" -> "enter"; "tab" -> "tab"; else -> "" },
                str("permissao").takeIf { NOME.matches(it) },
            )
        }
    }
}

/**
 * Ouve o intent do leitor enquanto o app está na tela. O Android só entrega broadcast de apps do próprio aparelho; mesmo assim
 * nada nele é confiável: vira texto para o campo em foco, com tamanho limitado e sem caracteres de controle.
 */
class LeitorIntent(private val ctx: Context, private val aoLer: (codigo: String, sufixo: String?) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private var emUso: LeitorIntentConfig? = null
    private var ouvinte: BroadcastReceiver? = null

    /** [cfg] null = para de ouvir. Pode ser chamada à vontade. */
    fun aplicar(cfg: LeitorIntentConfig?) {
        if (cfg == emUso) return
        ouvinte?.let { runCatching { ctx.unregisterReceiver(it) } }
        ouvinte = null
        emUso = cfg
        if (cfg == null) return
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (i.action != cfg.acao) return
                codigo(i, cfg.extras)?.let { aoLer(it, cfg.sufixo) }
            }
        }
        val filtro = IntentFilter(cfg.acao).apply { addCategory(Intent.CATEGORY_DEFAULT) } // o DataWedge pode mandar com ela
        // Quem manda é outro app (o do leitor): sem EXPORTED o Android 13+ não entregaria.
        runCatching { ContextCompat.registerReceiver(ctx, r, filtro, cfg.permissao, main, ContextCompat.RECEIVER_EXPORTED); ouvinte = r }
            .onFailure { emUso = null; AppLog.historico("leitor por intent → não foi possível ouvir: ${it.message}") }
    }

    companion object {
        private const val MAXIMO = 4_096

        /** O código que veio no intent; null = nenhum. Um intent malformado não pode derrubar o app. */
        internal fun codigo(i: Intent, extras: List<String>): String? = extras.firstNotNullOfOrNull { k ->
            @Suppress("DEPRECATION")
            val v = runCatching { i.extras?.get(k) }.getOrNull()
            when (v) {
                is ByteArray -> String(v, Charsets.UTF_8)
                is CharSequence -> v.toString()
                else -> null
            }?.takeIf { it.length <= MAXIMO }?.filterNot { it.isISOControl() }?.trim()?.takeIf { it.isNotEmpty() }
        }
    }
}
