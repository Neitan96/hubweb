package br.com.hubweb

import kotlin.math.pow
import org.json.JSONObject

/** Contas com cores `0xRRGGBB`. */
object Cores {
    private val HEX = Regex("#([0-9a-fA-F]{3}|[0-9a-fA-F]{6})")

    /** "#RGB" ou "#RRGGBB"; null se não for uma cor. */
    fun ler(v: String?): Int? {
        val h = v?.trim()?.takeIf { HEX.matches(it) }?.drop(1) ?: return null
        return (if (h.length == 3) h.map { "$it$it" }.joinToString("") else h).toInt(16)
    }

    fun texto(c: Int) = "#%06x".format(c and 0xffffff)

    private fun luz(c: Int): Double {
        fun canal(s: Int): Double {
            val v = ((c shr s) and 0xff) / 255.0
            return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * canal(16) + 0.7152 * canal(8) + 0.0722 * canal(0)
    }

    /** Contraste entre duas cores (1 a 21), pela conta do WCAG. */
    fun contraste(a: Int, b: Int): Double {
        val x = luz(a)
        val y = luz(b)
        return (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05)
    }

    /** [preferida], se der para ler sobre [fundo]; senão preto ou branco, o que contrastar mais. */
    fun legivel(fundo: Int, preferida: Int?): Int =
        preferida?.takeIf { contraste(fundo, it) >= 4.5 } ?: if (contraste(fundo, 0x111111) >= contraste(fundo, 0xffffff)) 0x111111 else 0xffffff
}

/** As cores prontas para usar: cada fundo com um texto que se lê sobre ele. */
data class Paleta(
    val topo: Int, val topoTexto: Int, val fundo: Int, val texto: Int, val enviada: Int, val enviadaTexto: Int,
    val recebida: Int, val recebidaTexto: Int, val botao: Int, val botaoTexto: Int,
) {
    fun json(): JSONObject = JSONObject().put("topo", Cores.texto(topo)).put("topo-texto", Cores.texto(topoTexto)).put("fundo", Cores.texto(fundo))
        .put("texto", Cores.texto(texto)).put("enviada", Cores.texto(enviada)).put("enviada-texto", Cores.texto(enviadaTexto))
        .put("recebida", Cores.texto(recebida)).put("recebida-texto", Cores.texto(recebidaTexto)).put("botao", Cores.texto(botao)).put("botao-texto", Cores.texto(botaoTexto))
}

/**
 * Bloco `aparencia` do chat (geral e por canal) e do painel de gerência. Tudo opcional: o que faltar ou for inválido fica com
 * o visual padrão, e o texto é trocado por preto ou branco quando a cor pedida não se lê sobre o fundo.
 */
data class AparenciaPagina(
    val logo: String? = null,
    val titulo: String? = null,
    /** "claro", "escuro" ou "auto" (o do aparelho ou do navegador). */
    val tema: String = "claro",
    val cores: Map<String, Int> = emptyMap(),
    val imagemFundo: String? = null,
    val css: String? = null,
    val cssUrl: String? = null,
    val textoEntrada: String? = null,
    val rodape: String? = null,
) {
    fun paleta(escuro: Boolean): Paleta {
        val fundo = cores["fundo"] ?: if (escuro) 0x111827 else 0xf3f4f6
        val topo = cores["topo"] ?: if (escuro) 0x1f2937 else 0x1f4e79
        val enviada = cores["enviada"] ?: if (escuro) 0x1e3a5f else 0xdbeafe
        val recebida = cores["recebida"] ?: if (escuro) 0x374151 else 0xffffff
        val botao = cores["botao"] ?: if (escuro) 0x3b82c4 else 0x1f4e79
        val t = cores["texto"]
        return Paleta(
            topo, Cores.legivel(topo, cores["topoTexto"] ?: 0xffffff), fundo, Cores.legivel(fundo, t), enviada, Cores.legivel(enviada, t),
            recebida, Cores.legivel(recebida, t), botao, Cores.legivel(botao, cores["botaoTexto"] ?: 0xffffff),
        )
    }

    /** O que a página do navegador precisa saber; as imagens e o CSS são servidos pelo próprio aparelho. */
    fun json(): JSONObject = JSONObject().put("tema", tema).put("claro", paleta(false).json()).put("escuro", paleta(true).json())
        .put("logo", logo != null).put("imagemFundo", imagemFundo != null).put("css", css != null || cssUrl != null)
        .put("titulo", titulo ?: JSONObject.NULL).put("textoEntrada", textoEntrada ?: JSONObject.NULL).put("rodape", rodape ?: JSONObject.NULL)

    fun textoCss(ctx: android.content.Context): String = listOfNotNull(cssUrl?.let { Recursos.bytes(ctx, it)?.toString(Charsets.UTF_8) }, css).joinToString("\n")

    companion object {
        private val CORES = listOf("topo", "topoTexto", "fundo", "texto", "enviada", "recebida", "botao", "botaoTexto")
        private const val MAXIMO_CSS = 100_000

        /** Lê o bloco; o que ele não define vem de [base]. */
        fun parse(o: JSONObject?, base: AparenciaPagina = AparenciaPagina()): AparenciaPagina {
            if (o == null) return base
            fun str(k: String, n: Int) = if (o.isNull(k)) null else o.optString(k).trim().take(n).takeIf { it.isNotEmpty() }
            val cores = o.optJSONObject("cores")
            return AparenciaPagina(
                logo = Recursos.referencia(str("logo", 2_000_000)) ?: base.logo,
                titulo = str("titulo", 60) ?: base.titulo,
                tema = str("tema", 10)?.lowercase()?.takeIf { it in setOf("claro", "escuro", "auto") } ?: base.tema,
                cores = base.cores + CORES.mapNotNull { k -> Cores.ler(cores?.optString(k))?.let { k to it } },
                imagemFundo = Recursos.referencia(str("imagemFundo", 2_000_000)) ?: base.imagemFundo,
                css = str("css", MAXIMO_CSS) ?: base.css,
                cssUrl = str("cssUrl", 2_000)?.takeIf { it.startsWith("https://", true) || it.startsWith("http://", true) } ?: base.cssUrl,
                textoEntrada = str("textoEntrada", 300) ?: base.textoEntrada,
                rodape = str("rodape", 200) ?: base.rodape,
            )
        }
    }
}
