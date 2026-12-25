package br.com.hubweb

import org.json.JSONObject

/** `sistemas.descarregarGecko`: libera a memória do Gecko com o aparelho parado no hub. */
data class GeckoParadoConfig(
    val minutos: Int = 30,
    /** true = reinicia o app, que é o único jeito de tirar o motor inteiro da memória; false = só fecha as páginas. */
    val motor: Boolean = false,
) {
    enum class Passo { NADA, FECHAR_PAGINAS, REINICIAR }

    /**
     * [livre]: nada aberto por cima nem identificação que o reinício perderia. Sem isso, o modo "motor" só fecha as páginas. Com
     * arquivo baixando ou impressão na fila, quem chama espera: nem as páginas fecham.
     */
    fun passo(noHub: Boolean, paradoMs: Long, paginas: Int, iniciado: Boolean, livre: Boolean): Passo = when {
        !noHub || !iniciado || paradoMs < minutos * 60_000L -> Passo.NADA
        motor && livre -> Passo.REINICIAR
        paginas > 0 -> Passo.FECHAR_PAGINAS
        else -> Passo.NADA
    }

    companion object {
        /** `true` = os padrões; ausente, `false` ou `ativo: false` = nunca. */
        fun parse(v: Any?): GeckoParadoConfig? {
            if (v == true) return GeckoParadoConfig()
            val o = v as? JSONObject ?: return null
            if (!o.isNull("ativo") && !o.optBoolean("ativo", true)) return null
            return GeckoParadoConfig(o.optInt("minutos", 30).coerceIn(1, 1440), (o.opt("modo") as? String)?.trim().equals("motor", true))
        }
    }
}
