package br.com.hubweb

import org.json.JSONObject

/**
 * Bloco `atualizacao.gecko` da lista: o motor Gecko baixado à parte (app padrão). [instalar]: true = o aparelho baixa sozinho e
 * mantém; false = não pode ter (se tiver, remove); null = quem decide é o administrador, no aparelho ou por comando.
 * [espacoMinimoMb] é a memória livre exigida para baixar, se o aparelho não tiver a sua; [url] é um endereço alternativo do mesmo pacote (`{versao}` vira a
 * versão do Gecko); [somenteWifi] vale para o download que começa sozinho. [versao] pede um Gecko mais novo que o da build (veja
 * [GeckoVersoes]), nos [percentual] % dos aparelhos. O SHA-256 dele vem sempre da Mozilla, nunca da lista.
 */
data class RegraGecko(
    val instalar: Boolean? = null, val espacoMinimoMb: Int? = null, val url: String? = null, val somenteWifi: Boolean = true,
    val versao: String? = null, val percentual: Int = 100,
) {
    enum class Passo { NADA, BAIXAR, REMOVER }

    /** O que fazer sozinho agora. [querido] = alguém mandou instalar neste aparelho e não removeu depois. */
    fun passo(querido: Boolean, instalado: Boolean): Passo = when {
        instalado -> if (instalar == false) Passo.REMOVER else Passo.NADA
        instalar ?: querido -> Passo.BAIXAR
        else -> Passo.NADA
    }

    /** Memória livre exigida, em bytes: a do aparelho (0 = não definida), senão a da lista, nunca menos que o [necessario] para instalar. */
    fun espacoMinimo(aparelhoMb: Int, necessario: Long): Long =
        maxOf(necessario, (if (aparelhoMb > 0) aparelhoMb else espacoMinimoMb ?: 0) * GeckoPacote.MB)

    fun endereco(padrao: String, versao: String): String = url?.replace("{versao}", versao) ?: padrao

    companion object {
        const val ESPACO_MAXIMO_MB = 100_000

        fun parse(o: JSONObject?): RegraGecko {
            if (o == null) return RegraGecko()
            return RegraGecko(
                instalar = o.opt("instalar") as? Boolean,
                espacoMinimoMb = (o.opt("espacoMinimoMb") as? Number)?.toInt()?.coerceIn(0, ESPACO_MAXIMO_MB),
                url = (o.opt("url") as? String)?.trim()?.takeIf { it.startsWith("https://", true) || it.startsWith("http://", true) },
                somenteWifi = o.opt("somenteWifi") as? Boolean ?: true,
                versao = (o.opt("versao") as? String)?.trim()?.take(40)?.ifEmpty { null },
                percentual = o.optInt("percentual", 100).coerceIn(0, 100),
            )
        }
    }
}
