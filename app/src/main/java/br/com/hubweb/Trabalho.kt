package br.com.hubweb

import android.util.Base64
import org.json.JSONObject

/** Uma impressão pedida por uma página ou por um comando. */
class Trabalho(
    /** Id ou nome; vazio = a padrão. */
    val impressora: String,
    val formato: Formato,
    /** null = baixar de [url]. */
    val dados: ByteArray?,
    /** Só nos comandos: a página baixa ela mesma, com o login dela. */
    val url: String?,
    val copias: Int,
) {
    /** [conteudo] = o app pode converter; [linguagem] = comandos prontos, que só servem na impressora que os entende. */
    enum class Formato(val chave: String, val linguagem: Linguagem? = null, val conteudo: ImpressoraConfig.Conteudo? = null) {
        /** Descobre pelo começo do conteúdo. */
        AUTO("auto"),
        ZPL("zpl", Linguagem.ZPL), EPL("epl", Linguagem.EPL), TSPL("tspl", Linguagem.TSPL), CPCL("cpcl", Linguagem.CPCL), ESCPOS("escpos", Linguagem.ESCPOS),
        /** Vai como veio, para qualquer impressora. */
        BRUTO("bruto"),
        PDF("pdf", conteudo = ImpressoraConfig.Conteudo.PDF), IMAGEM("imagem", conteudo = ImpressoraConfig.Conteudo.IMAGEM), TEXTO("texto", conteudo = ImpressoraConfig.Conteudo.TEXTO),
    }

    companion object {
        const val MAXIMO = 20_000_000
        const val MAXIMO_COPIAS = 999

        /** null = não há o que imprimir, ou o pedido não faz sentido. */
        fun ler(o: JSONObject, daPagina: Boolean): Trabalho? {
            fun str(k: String) = if (o.isNull(k)) "" else o.optString(k)
            val formato = str("formato").trim().let { f -> if (f.isEmpty()) Formato.AUTO else Formato.entries.firstOrNull { it.chave.equals(f, true) } ?: return null }
            val texto = str("dados").ifEmpty { str("texto") }
            if (texto.length > MAXIMO / 3 * 4 + 200) return null
            val url = str("url").trim().takeIf { !daPagina && texto.isEmpty() && (it.startsWith("https://", true) || it.startsWith("http://", true)) }
            val dados = when {
                texto.isEmpty() -> null
                texto.startsWith("data:", true) && texto.substringBefore(',').endsWith(";base64", true) -> base64(texto.substringAfter(',')) ?: return null
                o.optBoolean("base64", false) -> base64(texto) ?: return null
                else -> texto.toByteArray(Charsets.UTF_8)
            }
            if (dados == null && url == null) return null
            return Trabalho(str("impressora").trim(), formato, dados, url, o.optInt("copias", 1).coerceIn(1, MAXIMO_COPIAS))
        }

        private fun base64(t: String) = runCatching { Base64.decode(t, Base64.DEFAULT) }.getOrNull()?.takeIf { it.isNotEmpty() }

        /** O formato pelo começo do conteúdo; o que não se reconhece é texto se puder ser lido como tal, senão vai como veio. */
        fun descobrir(b: ByteArray): Formato {
            val s = String(b, 0, minOf(b.size, 400), Charsets.ISO_8859_1).trimStart('\uFEFF', '\u00EF', '\u00BB', '\u00BF', ' ', '\r', '\n', '\t')
            return when {
                s.startsWith("%PDF") -> Formato.PDF
                Recursos.tipoImagem(b) != null || s.startsWith("BM") && b.size > 54 && b[5].toInt() == 0 && b[6].toInt() == 0 -> Formato.IMAGEM
                s.startsWith("^XA", true) || s.startsWith("~") || s.startsWith("CT~~") -> Formato.ZPL
                s.startsWith("! 0 ") || s.startsWith("! U1") -> Formato.CPCL
                Regex("^(SIZE|GAP|CLS|DIRECTION|DENSITY)\\b").containsMatchIn(s) -> Formato.TSPL
                b.isNotEmpty() && (b[0].toInt() == 0x1b || b[0].toInt() == 0x1d) -> Formato.ESCPOS
                Regex("^N\\r?\\n(q\\d|Q\\d|A\\d|B\\d|S\\d|D\\d)").containsMatchIn(s) -> Formato.EPL
                b.any { it in 0..8 } -> Formato.BRUTO
                else -> Formato.TEXTO
            }
        }
    }
}
