package br.com.hubweb

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import org.json.JSONObject

/** `seguranca.limparAreaTransferencia`: quando esvaziar o que foi copiado (o código do leitor, por exemplo). */
data class LimparAreaConfig(
    /** Logo depois de o código do leitor ser entregue à página. */
    val aposLeitor: Boolean,
    /** Ao fechar um sistema e quando o colaborador sai ou é trocado. */
    val aoSair: Boolean,
    /** Tanto tempo depois de algo ser copiado com o app na tela; 0 = não. */
    val aposSegundos: Int,
) {
    companion object {
        /** `true` ou `{aposLeitor, aoSair, aposSegundos}`; ausente ou `false` = nunca limpa. */
        fun parse(v: Any?): LimparAreaConfig? = when (v) {
            true -> LimparAreaConfig(true, true, 0)
            is JSONObject -> LimparAreaConfig(
                v.isNull("aposLeitor") || v.optBoolean("aposLeitor", true),
                v.isNull("aoSair") || v.optBoolean("aoSair", true),
                v.optInt("aposSegundos", 0).coerceIn(0, 3_600),
            ).takeIf { it.aposLeitor || it.aoSair || it.aposSegundos > 0 }
            else -> null
        }
    }
}

object AreaTransferencia {
    var config: () -> LimparAreaConfig? = { null }
    private val main = Handler(Looper.getMainLooper())
    private var ouvinte: ClipboardManager.OnPrimaryClipChangedListener? = null

    private fun servico(ctx: Context) = ctx.applicationContext.getSystemService(ClipboardManager::class.java)

    /** O código já foi lido da área de transferência: apagar na hora não atrapalha a leitura seguinte. */
    fun leitorEntregou(ctx: Context) { if (config()?.aposLeitor == true) limpar(ctx) }

    fun saiu(ctx: Context) { if (config()?.aoSair == true) limpar(ctx) }

    /** Vigia o que é copiado enquanto o app está na tela (o Android não avisa os apps em segundo plano). */
    fun vigiar(ctx: Context) {
        val app = ctx.applicationContext
        ouvinte?.let { servico(app).removePrimaryClipChangedListener(it) } // a tela foi recriada
        val limpa = Runnable { limpar(app) }
        val o = ClipboardManager.OnPrimaryClipChangedListener {
            main.removeCallbacks(limpa)
            val s = config()?.aposSegundos ?: 0
            if (s > 0 && runCatching { servico(app).hasPrimaryClip() }.getOrDefault(false)) main.postDelayed(limpa, s * 1000L)
        }
        servico(app).addPrimaryClipChangedListener(o)
        ouvinte = o
    }

    private fun limpar(ctx: Context) {
        runCatching {
            val cm = servico(ctx)
            if (Build.VERSION.SDK_INT >= 28) cm.clearPrimaryClip() else if (cm.hasPrimaryClip()) cm.setPrimaryClip(ClipData.newPlainText("", ""))
        }
    }
}
