package br.com.hubweb

import org.json.JSONArray
import org.json.JSONObject

/** O que a impressora entende. [comandos] = linguagem de comandos própria, que a página também pode mandar pronta. */
enum class Linguagem(val chave: String, val comandos: Boolean = true) {
    ZPL("zpl"), EPL("epl"), TSPL("tspl"), CPCL("cpcl"), ESCPOS("escpos"),
    /** Só texto, sem comandos. */
    TEXTO("texto", false),
    /** Recebe o arquivo PDF direto (impressoras de escritório). */
    PDF("pdf", false),
}

/** Uma impressora do bloco `impressoras`. O que ela não define vem do `modelo` dela. */
class ImpressoraConfig(
    val id: String, val nome: String,
    val bluetooth: Boolean,
    /** IP ou nome na rede; no Bluetooth, o endereço (AA:BB:...) ou o nome com que está pareada. */
    val endereco: String,
    val porta: Int,
    val linguagem: Linguagem,
    val larguraMm: Double,
    /** 0 = papel contínuo: a altura é a do conteúdo. */
    val alturaMm: Double,
    val dpi: Int,
    val padrao: Boolean,
    val conversoes: Map<Conteudo, Conversao>,
    val codificacao: String,
    val girar: Int,
    /** null = as imagens saem pontilhadas (tons de cinza) e o PDF e o texto em preto e branco puro. */
    val pontilhado: Boolean?,
    /** Do 1 (só o preto) ao 254: mais escuro que isto imprime. */
    val limiar: Int,
    val letraMm: Double,
    val cortar: Boolean,
    /** Comandos mandados antes e depois de cada trabalho, como estão escritos. */
    val antes: String, val depois: String,
    val esperaSegundos: Int,
    val tentativas: Int,
) {
    enum class Conteudo(val chave: String) { PDF("pdf"), IMAGEM("imagem"), TEXTO("texto") }

    enum class Conversao(val chave: String) {
        /** O app desenha o conteúdo e o manda na linguagem dela. */
        CONVERTER("converter"),
        /** Vai como veio. */
        NATIVO("nativo"),
        NAO("nao"),
    }

    val larguraPontos: Int get() = Math.floor(larguraMm * dpi / 25.4).toInt()
    val alturaPontos: Int get() = Math.floor(alturaMm * dpi / 25.4).toInt()

    fun conversao(c: Conteudo): Conversao = conversoes[c] ?: when {
        c == Conteudo.PDF && linguagem == Linguagem.PDF -> Conversao.NATIVO
        c == Conteudo.TEXTO && (linguagem == Linguagem.ESCPOS || linguagem == Linguagem.TEXTO) -> Conversao.NATIVO
        linguagem.comandos || linguagem == Linguagem.PDF -> Conversao.CONVERTER
        else -> Conversao.NAO
    }

    /** O que a página fica sabendo dela: nunca o endereço. */
    fun publica(): JSONObject = JSONObject().put("id", id).put("nome", nome).put("linguagem", linguagem.chave).put("padrao", padrao)
        .put("larguraMm", larguraMm).put("alturaMm", if (alturaMm > 0) alturaMm else JSONObject.NULL).put("dpi", dpi)

    companion object {
        private val MAC = Regex("([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}")

        fun ehMac(v: String) = MAC.matches(v)

        /** `impressoras: { itens, modelos }`. Impressora sem `id` ou sem `endereco` é ignorada. */
        fun parse(o: JSONObject?): List<ImpressoraConfig> {
            val modelos = o?.optJSONArray("modelos").objetos().associateBy { it.optString("nome").trim().lowercase() }
            val itens = o?.optJSONArray("itens").objetos()
            val marcada = itens.firstOrNull { it.optBoolean("padrao", false) }
            return itens.mapNotNull { ler(it, modelos[it.optString("modelo").trim().lowercase()], it === marcada) }.distinctBy { it.id }.take(50)
        }

        /** A impressora de quem não escolheu nenhuma: a marcada, ou a primeira. */
        fun padraoDe(l: List<ImpressoraConfig>) = l.firstOrNull { it.padrao } ?: l.firstOrNull()

        private fun ler(o: JSONObject, modelo: JSONObject?, padrao: Boolean): ImpressoraConfig? {
            fun de(k: String): JSONObject = if (!o.isNull(k)) o else modelo?.takeIf { !it.isNull(k) } ?: o
            fun str(k: String) = de(k).let { if (it.isNull(k)) "" else it.optString(k) }
            fun num(k: String, padrao: Double) = de(k).optDouble(k, padrao).let { if (it.isNaN()) padrao else it }
            val id = str("id").trim().take(60).ifEmpty { return null }
            val endereco = str("endereco").trim().take(120).ifEmpty { return null }
            val conversoes = de("conversoes").optJSONObject("conversoes")
            val linguagem = Linguagem.entries.firstOrNull { it.chave.equals(str("linguagem").trim(), true) } ?: Linguagem.ZPL
            val folha = linguagem == Linguagem.PDF // A4
            return ImpressoraConfig(
                id, str("nome").trim().take(60).ifEmpty { id },
                bluetooth = str("conexao").trim().let { if (it.isEmpty()) ehMac(endereco) else it.equals("bluetooth", true) },
                endereco, num("porta", 9100.0).toInt().coerceIn(1, 65_535),
                linguagem,
                larguraMm = num("larguraMm", if (folha) 210.0 else 100.0).coerceIn(10.0, 420.0), alturaMm = num("alturaMm", if (folha) 297.0 else 0.0).let { if (it <= 0) 0.0 else it.coerceIn(5.0, 2_000.0) },
                dpi = num("dpi", 203.0).toInt().coerceIn(100, 600), padrao = padrao,
                conversoes = Conteudo.entries.mapNotNull { c -> Conversao.entries.firstOrNull { it.chave.equals(conversoes?.optString(c.chave)?.trim(), true) }?.let { c to it } }.toMap(),
                codificacao = str("codificacao").trim().ifEmpty { "cp850" },
                girar = (num("girar", 0.0).toInt() / 90 * 90).mod(360), pontilhado = de("pontilhado").opt("pontilhado") as? Boolean,
                limiar = num("limiar", 128.0).toInt().coerceIn(1, 254), letraMm = num("letraMm", 3.5).coerceIn(1.0, 50.0),
                cortar = de("cortar").let { it.isNull("cortar") || it.optBoolean("cortar", true) },
                antes = str("antes").take(4_000), depois = str("depois").take(4_000),
                esperaSegundos = num("esperaSegundos", 10.0).toInt().coerceIn(2, 60), tentativas = num("tentativas", 3.0).toInt().coerceIn(1, 10),
            )
        }
    }
}

/**
 * Quanto as páginas de um sistema podem mandar: `impressoras.limites` vale para todos e `imprimirLimites`, no item, muda só o
 * dele. Comandos e o teste das Configurações não passam por aqui.
 */
data class LimitesImpressao(
    /** Pedidos por minuto; 0 = sem limite. Uma impressora de etiquetas comum solta perto de uma por segundo. */
    val porMinuto: Int = 60,
    /** Cópias por pedido. */
    val copias: Int = 100,
    /** Páginas por PDF. */
    val paginas: Int = MAXIMO_PAGINAS,
) {
    companion object {
        const val MAXIMO_PAGINAS = 100
        /** Desligado: sobra só o que o app aguenta. */
        val SEM = LimitesImpressao(0, Trabalho.MAXIMO_COPIAS, MAXIMO_PAGINAS)

        /** `false` ou `ativo: false` = sem limite; 0 numa chave = sem aquele limite; o que falta ou não vale vem do [padrao]. */
        fun parse(v: Any?, padrao: LimitesImpressao = LimitesImpressao()): LimitesImpressao {
            if (v == false) return SEM
            val o = v as? JSONObject ?: return padrao
            if (o.opt("ativo") == false) return SEM
            fun num(k: String, padrao: Int, semLimite: Int, maximo: Int): Int {
                val n = (o.opt(k) as? Number)?.toInt() ?: return padrao
                return if (n < 0) padrao else if (n == 0) semLimite else n.coerceAtMost(maximo)
            }
            return LimitesImpressao(
                num("porMinuto", padrao.porMinuto, SEM.porMinuto, 1_000), num("copias", padrao.copias, SEM.copias, SEM.copias),
                num("paginas", padrao.paginas, SEM.paginas, SEM.paginas),
            )
        }
    }
}

/** Conta os pedidos de cada sistema no último minuto. */
class FreioImpressao {
    private val pedidos = HashMap<String, ArrayDeque<Long>>()

    fun passa(sistema: String, porMinuto: Int, agora: Long): Boolean {
        if (porMinuto <= 0) return true
        val l = pedidos.getOrPut(sistema) { ArrayDeque() }
        while (l.isNotEmpty() && agora - l.first() >= 60_000) l.removeFirst()
        if (l.size >= porMinuto) return false
        l.addLast(agora)
        return true
    }
}

/** `imprimir` do item: em que impressoras as páginas dele podem imprimir. null = em nenhuma (sem a ponte na página). */
class ImprimirItem(private val ids: Set<String>?) {
    fun pode(p: ImpressoraConfig) = ids == null || ids.any { it.equals(p.id, true) }

    companion object {
        fun parse(v: Any?, padrao: ImprimirItem? = null): ImprimirItem? = when (v) {
            is Boolean -> if (v) padrao ?: ImprimirItem(null) else null
            is String -> v.trim().takeIf { it.isNotEmpty() }?.let { ImprimirItem(setOf(it)) }
            is JSONArray -> (0 until v.length()).map { v.optString(it).trim() }.filter { it.isNotEmpty() }.toSet().takeIf { it.isNotEmpty() }?.let { ImprimirItem(it) }
            else -> padrao
        }
    }
}
