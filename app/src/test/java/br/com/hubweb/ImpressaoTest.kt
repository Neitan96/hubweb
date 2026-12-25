package br.com.hubweb

import android.util.Base64
import br.com.hubweb.ImpressoraConfig.Conteudo
import br.com.hubweb.ImpressoraConfig.Conversao
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** `impressoras`: configuração, linguagens, o que vai para a impressora e o envio pela rede (a uma impressora de mentira). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImpressaoTest {
    private val lista = """{"impressoras":{"modelos":[{"nome":"Etiqueta","linguagem":"tspl","larguraMm":50,"alturaMm":30,"dpi":300,"conversoes":{"texto":"nao"}}],
        "itens":[{"id":"doca","nome":"Doca","endereco":"192.0.2.10","modelo":"etiqueta","dpi":203},{"id":"cupom","endereco":"AA:BB:CC:DD:EE:FF","linguagem":"escpos","larguraMm":72,"padrao":true},
        {"id":"escritorio","endereco":"impressora.exemplo.com","linguagem":"pdf"},{"id":"sem-endereco"},{"id":"doca","endereco":"x"}]},
        "sistemas":{"imprimir":["cupom"]},"apps":[{"nome":"A","urlInicial":"https://a.exemplo.com","imprimir":true},{"nome":"B","urlInicial":"https://b.exemplo.com","imprimir":["DOCA"]},{"nome":"C","urlInicial":"https://c.exemplo.com","imprimir":false}]}"""

    @Test fun chaves() {
        val c = ConfigRepo.parseConfig(lista)
        assertEquals(listOf("doca", "cupom", "escritorio"), c.impressoras.map { it.id })
        val (doca, cupom, pdf) = c.impressoras
        assertEquals(Linguagem.TSPL, doca.linguagem)
        assertEquals("o da impressora vale mais que o do modelo", 203, doca.dpi)
        assertEquals(399 to 239, doca.larguraPontos to doca.alturaPontos)
        assertEquals(Conversao.NAO, doca.conversao(Conteudo.TEXTO))
        assertEquals(Conversao.CONVERTER, doca.conversao(Conteudo.PDF))
        assertTrue(cupom.bluetooth); assertFalse(doca.bluetooth)
        assertEquals(Conversao.NATIVO, cupom.conversao(Conteudo.TEXTO))
        assertEquals(Conversao.NATIVO to Conversao.CONVERTER, pdf.conversao(Conteudo.PDF) to pdf.conversao(Conteudo.IMAGEM))
        assertEquals(cupom, ImpressoraConfig.padraoDe(c.impressoras))
        assertFalse("a página não vê o endereço", doca.publica().toString().contains("192.0.2.10"))
        val (a, b, semNada) = c.items
        assertTrue(a.imprimir!!.pode(cupom)); assertFalse("true = o padrão da lista", a.imprimir!!.pode(doca))
        assertTrue(b.imprimir!!.pode(doca))
        assertNull(semNada.imprimir)
        assertEquals(emptyList<String>(), ChavesConhecidas.desconhecidas(lista))
        assertNull(ConfigRepo.parseConfig("""{"apps":[{"nome":"A","urlInicial":"https://a.exemplo.com"}]}""").items.single().imprimir)
    }

    @Test fun limitesDasPaginas() {
        fun lim(geral: String?, item: String? = null): LimitesImpressao {
            val l = """{"impressoras":{${geral?.let { "\"limites\":$it," }.orEmpty()}"itens":[]},"apps":[{"nome":"A","urlInicial":"https://a.exemplo.com"${item?.let { ",\"imprimirLimites\":$it" }.orEmpty()}},{"nome":"B","urlInicial":"https://b.exemplo.com"}]}"""
            assertEquals(emptyList<String>(), ChavesConhecidas.desconhecidas(l))
            val c = ConfigRepo.parseConfig(l)
            assertEquals("o do item não passa para os outros", LimitesImpressao.parse(geral?.let { org.json.JSONTokener(it).nextValue() }), c.items[1].limitesImpressao)
            return c.items[0].limitesImpressao
        }
        val sem = LimitesImpressao(0, 999, 100)
        assertEquals("sem as chaves, o padrão", LimitesImpressao(60, 100, 100), lim(null))
        assertEquals(sem, lim("false")); assertEquals(sem, lim("""{"ativo":false,"copias":5}"""))
        assertEquals("0 = sem aquele limite", LimitesImpressao(0, 999, 20), lim("""{"porMinuto":0,"copias":0,"paginas":20}"""))
        assertEquals("o que não vale fica no padrão", LimitesImpressao(60, 100, 100), lim("""{"porMinuto":-1,"copias":"x","paginas":500}"""))
        assertEquals("o sistema muda só o que diz", LimitesImpressao(10, 7, 100), lim("""{"porMinuto":10,"copias":5}""", """{"copias":7}"""))
        assertEquals(sem, lim("""{"porMinuto":10}""", "false"))
        assertEquals("geral desligado, sistema com limite", LimitesImpressao(10, 999, 100), lim("false", """{"porMinuto":10}"""))
        assertEquals(LimitesImpressao(10, 100, 100), lim("""{"porMinuto":10}""", "true"))
        val f = FreioImpressao()
        assertEquals(listOf(true, true, false), listOf(0L, 10L, 20L).map { f.passa("a", 2, it) })
        assertTrue("cada sistema conta à parte", f.passa("b", 2, 20))
        assertTrue("o mais antigo saiu do minuto", f.passa("a", 2, 60_000))
        assertTrue(f.passa("a", 0, 60_001))
    }

    @Test fun recusaDoSistemaNaoAlcancaOsComandos() {
        val c = ConfigRepo.parseConfig("""{"impressoras":{"itens":[{"id":"x","endereco":"127.0.0.1","porta":9,"linguagem":"zpl","tentativas":1}]},"apps":[{"nome":"A","urlInicial":"https://a.exemplo.com","imprimir":true,"imprimirLimites":{"copias":2}}]}""")
        val antes = Impressao.regra
        Impressao.regra = { c.impressoras }
        try {
            val ctx = RuntimeEnvironment.getApplication()
            fun pedir(copias: Int, item: AppItem?): String? {
                var r: String? = null
                Impressao.pedir(ctx, Trabalho("", Trabalho.Formato.ZPL, "^XA^XZ".toByteArray(), null, copias), item) { r = it }
                return r
            }
            assertEquals("passa de 2 cópias", pedir(3, c.items.single()))
            assertNull("dentro do limite: vai para a fila", pedir(2, c.items.single()))
            assertNull("comando: sem limite", pedir(3, null))
        } finally { Impressao.regra = antes }
    }

    @Test fun copiasDemaisNaoEnchemAMemoria() {
        val doca = ConfigRepo.parseConfig(lista).impressoras.first()
        val t = Trabalho("", Trabalho.Formato.TSPL, null, null, 10)
        val dados = ByteArray(100) { 'A'.code.toByte() }
        assertEquals(1_000, Impressao.preparar(RuntimeEnvironment.getApplication(), doca, t, dados, maximo = 1_000).size)
        val e = org.junit.Assert.assertThrows(java.io.IOException::class.java) { Impressao.preparar(RuntimeEnvironment.getApplication(), doca, t, dados, maximo = 999) }
        assertTrue(e.message!!, "grande demais" in e.message!!)
    }

    // ---------------------------------------------------------------- linguagens

    /** Desenho 20x3: linha toda preta, linha com um ponto no fim, repetida. */
    private fun desenho(): ImagemMono {
        val p = IntArray(60) { i -> if (i < 20 || i == 39 || i == 59) 0xff000000.toInt() else 0xffffffff.toInt() }
        return ImagemMono.de(p, 20, 3, 128, false)
    }

    @Test fun pretoEBranco() {
        val m = desenho()
        assertEquals(3, m.bytesPorLinha)
        assertTrue(m.preto(0, 0) && m.preto(19, 0) && m.preto(19, 1)); assertFalse(m.preto(18, 1))
        assertFalse("o transparente é branco", ImagemMono.de(intArrayOf(0x00000000), 1, 1, 128, false).preto(0, 0))
        val cinza = ImagemMono.de(IntArray(64 * 64) { 0xff808080.toInt() }, 64, 64, 128, true)
        val pretos = (0 until 64).sumOf { y -> (0 until 64).count { cinza.preto(it, y) } }
        assertTrue("cinza médio: metade dos pontos ($pretos)", pretos in 1900..2200)
    }

    /** Desfaz a compressão como a impressora faz. */
    private fun abrirZpl(t: String, porLinha: Int): String {
        val linhas = ArrayList<String>(); var atual = StringBuilder(); var n = 0
        fun fecha() { linhas += atual.toString(); atual = StringBuilder() }
        for (c in t) when (c) {
            ':' -> linhas += linhas.last()
            ',' -> { while (atual.length < porLinha * 2) atual.append('0'); fecha() }
            '!' -> { while (atual.length < porLinha * 2) atual.append('F'); fecha() }
            in 'G'..'Y' -> n += c - 'G' + 1
            in 'g'..'z' -> n += (c - 'g' + 1) * 20
            else -> { repeat(maxOf(n, 1)) { atual.append(c) }; n = 0; if (atual.length == porLinha * 2) fecha() }
        }
        return linhas.joinToString("")
    }

    @Test fun zplComprimidoAbreIgual() {
        val r = java.util.Random(7)
        for (largura in listOf(8, 20, 832, 3400)) {
            // Blocos compridos, para passar por todas as contagens, inclusive acima de 400.
            var cor = 0; var resta = 0
            val p = IntArray(largura * 24) { if (resta-- <= 0) { cor = if (r.nextBoolean()) 0xff000000.toInt() else 0xffffffff.toInt(); resta = r.nextInt(largura) }; cor }
            val m = ImagemMono.de(p, largura, 24, 128, false)
            assertEquals("largura $largura", m.dados.joinToString("") { "%02X".format(it) }, abrirZpl(m.zplComprimido(), m.bytesPorLinha))
        }
        val z = String(desenho().para(Linguagem.ZPL, 2, false, 203, true))
        assertTrue(z, z.startsWith("^XA") && z.contains("^PW20^LL3^FO0,0^GFA,9,9,3,") && z.trim().endsWith("^FS^PQ2^XZ"))
    }

    @Test fun outrasLinguagens() {
        val m = desenho()
        fun s(l: Linguagem, continuo: Boolean = false) = String(m.para(l, 2, continuo, 203, true), Charsets.ISO_8859_1)
        val pretos = "\u00FF\u00FF\u00F0"; val inverso = "\u0000\u0000\u000F"
        assertTrue(s(Linguagem.TSPL).contains("SIZE 2.5 mm,0.4 mm\r\nCLS\r\nBITMAP 0,0,3,3,0,$inverso") && s(Linguagem.TSPL).endsWith("PRINT 1,2\r\n"))
        assertTrue(s(Linguagem.EPL).contains("GW0,0,3,3,$inverso") && s(Linguagem.EPL).endsWith("\nP2\n"))
        assertTrue(s(Linguagem.CPCL).startsWith("! 0 200 200 3 2\r\nPW 20\r\nCG 3 3 0 0 $pretos") && s(Linguagem.CPCL).contains("FORM"))
        assertFalse(s(Linguagem.CPCL, true).contains("FORM"))
        assertEquals(2, Regex("\u001Dv0\u0000\u0003\u0000\u0003\u0000$pretos").findAll(s(Linguagem.ESCPOS)).count())
        val alta = ImagemMono(8, 300, ByteArray(300)).para(Linguagem.ESCPOS, 1, true, 203, false)
        assertEquals("em três faixas", 2 + 3 * 8 + 300 + 3, alta.size)
    }

    // ---------------------------------------------------------------- pedido

    @Test fun descobreOFormato() {
        fun f(t: String) = Trabalho.descobrir(t.toByteArray(Charsets.ISO_8859_1))
        assertEquals(Trabalho.Formato.ZPL, f("\n ^XA^FO10,10^FDOi^FS^XZ"))
        assertEquals(Trabalho.Formato.PDF, f("%PDF-1.4"))
        assertEquals(Trabalho.Formato.CPCL, f("! 0 200 200 210 1\r\n"))
        assertEquals(Trabalho.Formato.TSPL, f("SIZE 50 mm,30 mm"))
        assertEquals(Trabalho.Formato.EPL, f("N\nq400\n"))
        assertEquals(Trabalho.Formato.ESCPOS, f("\u001B@Oi"))
        assertEquals(Trabalho.Formato.TEXTO, f("Nota fiscal 123\nObrigado"))
        assertEquals("palavra comum não é TSPL", Trabalho.Formato.TEXTO, f("SIZEABLE"))
        assertEquals(Trabalho.Formato.IMAGEM, f("\u0089PNG\r\n\u001a\n"))
        assertEquals(Trabalho.Formato.BRUTO, f("\u0001\u0002"))
    }

    @Test fun leOPedido() {
        fun ler(t: String, pagina: Boolean = false) = Trabalho.ler(JSONObject(t), pagina)
        assertNull(ler("{}")); assertNull(ler("""{"formato":"docx","dados":"x"}""")); assertNull(ler("""{"dados":"###","base64":true}"""))
        assertEquals("Olá", String(ler("""{"dados":"T2zDoQ==","base64":true}""")!!.dados!!))
        assertEquals("Olá", String(ler("""{"dados":"data:text/plain;base64,T2zDoQ=="}""")!!.dados!!))
        assertEquals(999, ler("""{"texto":"a","copias":5000}""")!!.copias)
        assertEquals("https://x.exemplo.com/a.pdf", ler("""{"url":"https://x.exemplo.com/a.pdf"}""")!!.url)
        assertNull("a página não manda o app buscar endereços", ler("""{"url":"https://x.exemplo.com/a.pdf"}""", true))
        assertNull(Comando.parse(JSONObject("""{"tipo":"imprimir"}"""), "1"))
        assertEquals("doca", Comando.parse(JSONObject("""{"tipo":"imprimir","impressora":"doca","texto":"^XA^XZ"}"""), "1")!!.trabalho!!.impressora)
    }

    private fun impressora(extra: String) = ImpressoraConfig.parse(JSONObject("""{"itens":[{"id":"p","endereco":"127.0.0.1"$extra}]}""")).single()
    private fun trabalho(t: String) = Trabalho.ler(JSONObject(t), false)!!
    private fun preparar(p: ImpressoraConfig, t: Trabalho) = Impressao.preparar(RuntimeEnvironment.getApplication(), p, t, t.dados!!)
    private fun recusa(p: ImpressoraConfig, t: Trabalho) = runCatching { preparar(p, t) }.exceptionOrNull()?.message.orEmpty()

    @Test fun oQueVaiParaAImpressora() {
        val zpl = impressora(""","antes":"~SD20","larguraMm":50,"alturaMm":25""")
        assertEquals("~SD20^XA^XZ^XA^XZ", String(preparar(zpl, trabalho("""{"dados":"^XA^XZ","copias":2}"""))))
        assertTrue(recusa(impressora(""","linguagem":"tspl""""), trabalho("""{"dados":"^XA^XZ"}""")).contains("entende tspl, não zpl"))
        assertEquals("bruto passa", "^XA^XZ", String(preparar(impressora(""","linguagem":"tspl""""), trabalho("""{"dados":"^XA^XZ","formato":"bruto"}"""))))
        assertTrue("texto vira desenho", String(preparar(zpl, trabalho("""{"texto":"Olá"}"""))).contains("^PW399^LL199^FO0,0^GFA,"))
        val cupom = String(preparar(impressora(""","linguagem":"escpos""""), trabalho("""{"texto":"Olá"}""")), charset("IBM850"))
        assertTrue("tabela de acentos e texto", cupom.contains("\u001Bt\u0002Olá\n"))
        assertTrue(recusa(impressora(""","conversoes":{"texto":"nao"}"""), trabalho("""{"texto":"Olá"}""")).contains("não imprime texto"))
    }

    @Test fun imagemCabeNaEtiqueta() {
        val b = android.graphics.Bitmap.createBitmap(100, 200, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.BLACK) }
        val png = java.io.ByteArrayOutputStream().also { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        fun pedido() = JSONObject().put("dados", Base64.encodeToString(png, Base64.NO_WRAP)).put("base64", true).toString()
        val z = String(preparar(impressora(""","larguraMm":50,"alturaMm":25"""), trabalho(pedido())))
        assertTrue(z.take(60), z.contains("^PW399^LL199^"))
        val rolo = String(preparar(impressora(""","larguraMm":50"""), trabalho(pedido())))
        assertTrue("contínuo: a altura acompanha", rolo.contains("^PW399^LL798^"))
        val girada = String(preparar(impressora(""","larguraMm":50,"girar":90"""), trabalho(pedido())))
        assertTrue(girada.take(60), Regex("\\^LL(199|200)\\^").containsMatchIn(girada))
        assertTrue(recusa(impressora(""), trabalho("""{"dados":"%PDF-quebrado"}""")).contains("PDF"))
    }

    @Test fun enviaPelaRede() {
        val s = java.net.ServerSocket(0, 5, java.net.InetAddress.getByName("127.0.0.1"))
        var chegou = ByteArray(0)
        val t = kotlin.concurrent.thread { s.accept().use { chegou = it.getInputStream().readBytes() } }
        val dados = ByteArray(300_000) { (it % 251).toByte() }
        ImpressoraEnvio.enviar(RuntimeEnvironment.getApplication(), impressora(""","porta":${s.localPort}"""), dados)
        t.join(5_000)
        assertTrue(dados.contentEquals(chegou))
        s.close()
        val e = runCatching { ImpressoraEnvio.enviar(RuntimeEnvironment.getApplication(), impressora(""","porta":${s.localPort},"tentativas":1"""), dados) }.exceptionOrNull()
        assertTrue("$e", e?.message.orEmpty().contains("não respondeu"))
    }
}
