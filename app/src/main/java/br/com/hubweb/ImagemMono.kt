package br.com.hubweb

import java.io.ByteArrayOutputStream

/** Uma imagem em preto e branco, como as impressoras térmicas recebem: 1 bit por ponto, 1 = preto, linhas em bytes inteiros. */
class ImagemMono(val largura: Int, val altura: Int, val dados: ByteArray) {
    val bytesPorLinha: Int get() = (largura + 7) / 8

    init { require(dados.size == bytesPorLinha * altura) { "tamanho errado" } }

    fun preto(x: Int, y: Int) = dados[y * bytesPorLinha + x / 8].toInt() shr (7 - x % 8) and 1 == 1

    /** Os mesmos pontos com 0 = preto (EPL e TSPL); o que sobra no fim da linha fica branco. */
    private fun invertidos() = ByteArray(dados.size) { (dados[it].toInt().inv() and 0xff).toByte() }

    /** Só o desenho na linguagem [l], com [copias]. [continuo] = papel sem etiquetas: não avança até a próxima. */
    fun para(l: Linguagem, copias: Int, continuo: Boolean, dpi: Int, cortar: Boolean): ByteArray {
        val s = ByteArrayOutputStream(dados.size + 200)
        fun t(x: String) = s.write(x.toByteArray(Charsets.ISO_8859_1))
        when (l) {
            Linguagem.ZPL -> t("^XA^LH0,0^PW$largura^LL$altura^FO0,0^GFA,${dados.size},${dados.size},$bytesPorLinha,${zplComprimido()}^FS^PQ$copias^XZ\n")
            Linguagem.EPL -> { t("\nN\nq$largura\nGW0,0,$bytesPorLinha,$altura,"); s.write(invertidos()); t("\nP$copias\n") }
            Linguagem.TSPL -> {
                fun mm(p: Int) = String.format(java.util.Locale.ROOT, "%.1f", p * 25.4 / dpi)
                t("SIZE ${mm(largura)} mm,${mm(altura)} mm\r\nCLS\r\nBITMAP 0,0,$bytesPorLinha,$altura,0,"); s.write(invertidos()); t("\r\nPRINT 1,$copias\r\n")
            }
            Linguagem.CPCL -> { t("! 0 200 200 $altura $copias\r\nPW $largura\r\nCG $bytesPorLinha $altura 0 0 "); s.write(dados); t("\r\n" + (if (continuo) "" else "FORM\r\n") + "PRINT\r\n") }
            Linguagem.ESCPOS -> repeat(copias) {
                s.write(byteArrayOf(0x1b, 0x40)) // ESC @: volta ao padrão
                var y = 0
                // Em faixas: muitas impressoras não guardam uma imagem alta inteira.
                while (y < altura) {
                    val h = minOf(FAIXA, altura - y)
                    s.write(byteArrayOf(0x1d, 0x76, 0x30, 0, (bytesPorLinha and 0xff).toByte(), (bytesPorLinha shr 8).toByte(), (h and 0xff).toByte(), (h shr 8).toByte()))
                    s.write(dados, y * bytesPorLinha, h * bytesPorLinha)
                    y += h
                }
                s.write(fimEscpos(cortar))
            }
            Linguagem.TEXTO, Linguagem.PDF -> throw IllegalArgumentException("a linguagem ${l.chave} não recebe imagem")
        }
        return s.toByteArray()
    }

    /**
     * O hexadecimal com a compressão do ZPL: G a Y valem 1 a 19 repetições, g a z valem 20 a 400, `,` completa a linha com
     * branco, `!` com preto e `:` repete a linha de cima.
     */
    internal fun zplComprimido(): String {
        val s = StringBuilder()
        var anterior: String? = null
        for (y in 0 until altura) {
            val linha = StringBuilder(bytesPorLinha * 2)
            for (i in 0 until bytesPorLinha) { val b = dados[y * bytesPorLinha + i].toInt() and 0xff; linha.append(HEX[b shr 4]).append(HEX[b and 15]) }
            val h = linha.toString()
            if (h == anterior) { s.append(':'); continue }
            anterior = h
            var i = 0
            while (i < h.length) {
                var j = i
                while (j < h.length && h[j] == h[i]) j++
                if (j == h.length && (h[i] == '0' || h[i] == 'F')) { s.append(if (h[i] == '0') ',' else '!'); break }
                var n = j - i
                while (n >= 400) { s.append('z'); n -= 400 }
                if (n >= 20) { s.append('g' + (n / 20 - 1)); n %= 20 }
                if (n > 1 || n == 1 && j - i > 1) s.append('G' + (n - 1))
                s.append(h[i])
                i = j
            }
        }
        return s.toString()
    }

    companion object {
        private const val HEX = "0123456789ABCDEF"
        private const val FAIXA = 128

        fun fimEscpos(cortar: Boolean): ByteArray = byteArrayOf(0x1b, 0x64, 3) + if (cortar) byteArrayOf(0x1d, 0x56, 66, 0) else ByteArray(0)

        /** De uma imagem colorida (ARGB). O transparente vira branco. [pontilhar] espalha o erro (Floyd–Steinberg) para parecer cinza. */
        fun de(argb: IntArray, largura: Int, altura: Int, limiar: Int, pontilhar: Boolean): ImagemMono {
            val porLinha = (largura + 7) / 8
            val saida = ByteArray(porLinha * altura)
            var erro = IntArray(largura + 2)
            var proximo = IntArray(largura + 2)
            for (y in 0 until altura) {
                for (x in 0 until largura) {
                    val c = argb[y * largura + x]
                    val a = c ushr 24
                    val luz = (299 * (c shr 16 and 255) + 587 * (c shr 8 and 255) + 114 * (c and 255)) / 1000
                    val v = (luz * a + 255 * (255 - a)) / 255 + if (pontilhar) erro[x + 1] / 16 else 0
                    val preto = v < limiar
                    if (preto) saida[y * porLinha + x / 8] = (saida[y * porLinha + x / 8].toInt() or (0x80 shr (x % 8))).toByte()
                    if (pontilhar) {
                        val e = v - if (preto) 0 else 255
                        erro[x + 2] += e * 7; proximo[x] += e * 3; proximo[x + 1] += e * 5; proximo[x + 2] += e
                    }
                }
                val t = erro; erro = proximo; proximo = t; proximo.fill(0)
            }
            return ImagemMono(largura, altura, saida)
        }
    }
}
