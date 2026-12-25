package br.com.hubweb

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import br.com.hubweb.ImpressoraConfig.Conteudo
import br.com.hubweb.ImpressoraConfig.Conversao
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.charset.Charset
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.math.ceil

/**
 * Imprime o que as páginas e os comandos pedem nas impressoras da lista (`impressoras`): comandos prontos vão como vieram; PDF,
 * imagem e texto são desenhados e mandados na linguagem de cada uma.
 */
object Impressao {
    var regra: () -> List<ImpressoraConfig> = { emptyList() }
    private val freio = FreioImpressao()
    const val IMPRIMINDO = "imprimindo"

    private val main = Handler(Looper.getMainLooper())
    /** Uma fila por impressora: a que está desligada não segura as outras. */
    private val filas = ConcurrentHashMap<String, ThreadPoolExecutor>()
    private const val NA_FILA = 30
    private val pendentes = java.util.concurrent.atomic.AtomicInteger()

    /** Há trabalho na fila ou indo para a impressora. */
    val emAndamento: Boolean get() = pendentes.get() > 0
    private const val MAXIMO_PONTOS = 40_000_000L

    /** As que o sistema [item] pode usar; null = todas (comandos e Configurações). */
    fun disponiveis(item: AppItem?): List<ImpressoraConfig> = regra().filter { item == null || item.imprimir?.pode(it) == true }

    /** [fim] recebe "ok" ou o motivo, na thread principal. */
    fun pedir(ctx: Context, t: Trabalho, item: AppItem?, fim: (String) -> Unit) {
        val todas = disponiveis(item)
        val p = if (t.impressora.isEmpty()) ImpressoraConfig.padraoDe(todas) else todas.firstOrNull { it.id.equals(t.impressora, true) } ?: todas.firstOrNull { it.nome.equals(t.impressora, true) }
        if (p == null) { fim(if (todas.isEmpty()) "nenhuma impressora na lista para este uso" else "impressora não encontrada: ${t.impressora.take(60)}"); return }
        val lim = item?.limitesImpressao ?: LimitesImpressao.SEM
        val recusa = when {
            t.copias > lim.copias -> "passa de ${lim.copias} cópias"
            item != null && !freio.passa(item.id, lim.porMinuto, android.os.SystemClock.elapsedRealtime()) -> "passa de ${lim.porMinuto} impressões por minuto"
            else -> null
        }
        if (recusa != null) { AppLog.registrar("impressao_recusada", item?.nome, "${p.nome}: $recusa"); fim(recusa); return }
        val app = ctx.applicationContext
        val fila = filas.getOrPut(p.id) {
            ThreadPoolExecutor(1, 1, 20, TimeUnit.SECONDS, LinkedBlockingQueue(NA_FILA)) { r -> Thread(r, "hubweb-impressao").apply { isDaemon = true } }.apply { allowCoreThreadTimeOut(true) }
        }
        pendentes.incrementAndGet()
        try {
            fila.execute {
                var tamanho = 0
                val r = try {
                    val dados = t.dados ?: Baixador.bytes(t.url!!, Trabalho.MAXIMO)
                    val b = preparar(app, p, t, dados, lim.paginas)
                    tamanho = b.size
                    ImpressoraEnvio.enviar(app, p, b)
                    Comandos.OK
                } catch (e: OutOfMemoryError) {
                    "não coube na memória do aparelho"
                } catch (e: Exception) {
                    e.message?.take(200) ?: e.javaClass.simpleName
                }
                pendentes.decrementAndGet()
                main.post {
                    if (r == Comandos.OK) AppLog.historico("impressão → ${p.nome}: $tamanho bytes" + (item?.let { " · ${it.nome}" } ?: ""))
                    else AppLog.registrar("impressao_falhou", item?.nome, "${p.nome}: $r")
                    fim(r)
                }
            }
        } catch (_: RejectedExecutionException) {
            pendentes.decrementAndGet()
            fim("há impressões demais esperando em ${p.nome}")
        }
    }

    /** O que vai para a impressora, byte a byte. Lança com o motivo quando ela não imprime aquilo. */
    internal fun preparar(ctx: Context, p: ImpressoraConfig, t: Trabalho, dados: ByteArray, paginas: Int = LimitesImpressao.MAXIMO_PAGINAS, maximo: Long = maximoSaida()): ByteArray {
        if (dados.isEmpty()) throw IOException("não há nada para imprimir")
        val f = if (t.formato == Trabalho.Formato.AUTO) Trabalho.descobrir(dados) else t.formato
        if (f.linguagem != null && f.linguagem != p.linguagem) throw IOException("a impressora ${p.nome} entende ${p.linguagem.chave}, não ${f.linguagem.chave}")
        val s = Saida(maximo)
        s.write(p.antes.toByteArray(Charsets.ISO_8859_1))
        val conversao = f.conteudo?.let { p.conversao(it) }
        // O PDF que vai como veio só é aberto quando há um limite para conferir.
        if (conversao == Conversao.NATIVO && f.conteudo == Conteudo.PDF && paginas < LimitesImpressao.MAXIMO_PAGINAS) comPdf(ctx, dados, paginas) {}
        when {
            conversao == null || conversao == Conversao.NATIVO && f.conteudo != Conteudo.TEXTO -> repeat(t.copias) { s.write(dados) }
            conversao == Conversao.NATIVO -> textoPuro(p, String(dados, Charsets.UTF_8)).let { b -> repeat(t.copias) { s.write(b) } }
            conversao == Conversao.NAO || p.linguagem == Linguagem.TEXTO -> throw IOException("a impressora ${p.nome} não imprime ${f.conteudo.chave}")
            p.linguagem == Linguagem.PDF -> emPdf(p, f.conteudo, dados).let { b -> repeat(t.copias) { s.write(b) } }
            else -> desenhar(ctx, p, f.conteudo, dados, t.copias, paginas, s)
        }
        s.write(p.depois.toByteArray(Charsets.ISO_8859_1))
        return s.toByteArray()
    }

    /** O que se guarda na memória antes de mandar. Passar disto derrubaria o app, e não só a impressão. */
    private fun maximoSaida() = (Runtime.getRuntime().maxMemory() / 4).coerceIn(24_000_000L, 128_000_000L)

    private class Saida(private val maximo: Long) : ByteArrayOutputStream() {
        private fun cabe(n: Int) { if (count.toLong() + n > maximo) throw IOException("grande demais para imprimir: mande menos cópias ou páginas de cada vez") }
        override fun write(b: Int) { cabe(1); super.write(b) }
        override fun write(b: ByteArray, off: Int, len: Int) { cabe(len); super.write(b, off, len) }
    }

    private fun textoPuro(p: ImpressoraConfig, texto: String): ByteArray {
        val limpo = texto.removePrefix("\uFEFF").replace("\r\n", "\n")
        val charset = runCatching { Charset.forName(NOMES[p.codificacao.lowercase()] ?: p.codificacao) }.getOrDefault(Charsets.ISO_8859_1)
        if (p.linguagem != Linguagem.ESCPOS) return (limpo.replace("\n", "\r\n") + "\r\n").toByteArray(charset)
        // ESC t escolhe a tabela de acentos: o número é o de quase todas as marcas (Epson e compatíveis).
        val tabela = TABELAS[p.codificacao.lowercase()]?.let { byteArrayOf(0x1b, 0x74, it.toByte()) } ?: ByteArray(0)
        return byteArrayOf(0x1b, 0x40) + tabela + "$limpo\n".toByteArray(charset) + ImagemMono.fimEscpos(p.cortar)
    }

    private val NOMES = mapOf("cp850" to "IBM850", "cp860" to "IBM860", "cp858" to "IBM00858", "cp437" to "IBM437")
    private val TABELAS = mapOf("cp437" to 0, "cp850" to 2, "cp860" to 3, "windows-1252" to 16, "cp1252" to 16, "cp858" to 19)

    // ---------------------------------------------------------------- desenho

    private fun desenhar(ctx: Context, p: ImpressoraConfig, c: Conteudo, dados: ByteArray, copias: Int, paginas: Int, s: ByteArrayOutputStream) {
        val continuo = p.alturaMm <= 0
        fun mandar(b: Bitmap, n: Int) {
            val px = IntArray(b.width * b.height)
            b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
            val m = ImagemMono.de(px, b.width, b.height, p.limiar, p.pontilhado ?: (c == Conteudo.IMAGEM))
            b.recycle()
            s.write(m.para(p.linguagem, n, continuo, p.dpi, p.cortar))
        }
        when (c) {
            Conteudo.IMAGEM -> mandar(encaixar(p, abrirImagem(dados)), copias)
            Conteudo.TEXTO -> mandar(encaixar(p, desenharTexto(p, String(dados, Charsets.UTF_8)), ampliar = false), copias)
            Conteudo.PDF -> comPdf(ctx, dados, paginas) { pdf ->
                // Com várias páginas, cada cópia sai inteira antes da próxima.
                val vezes = if (pdf.pageCount == 1) 1 else copias
                repeat(vezes) {
                    for (i in 0 until pdf.pageCount) pdf.openPage(i).use { pg ->
                        val (tela, m) = folha(p, pg.width, pg.height, true)
                        pg.render(tela, null, m, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                        mandar(tela, if (vezes == 1) copias else 1)
                    }
                }
            }
        }
    }

    /** A folha em branco e como pôr nela, girado e sem deformar, algo de [w] x [h]. */
    private fun folha(p: ImpressoraConfig, w: Int, h: Int, ampliar: Boolean): Pair<Bitmap, Matrix> {
        val m = Matrix().apply { postRotate(p.girar.toFloat()) }
        val r = RectF(0f, 0f, w.toFloat(), h.toFloat()).also { m.mapRect(it) }
        val largura = p.larguraPontos
        var escala = largura / r.width()
        if (p.alturaPontos > 0) escala = minOf(escala, p.alturaPontos / r.height())
        if (!ampliar) escala = minOf(escala, 1f)
        val altura = if (p.alturaPontos > 0) p.alturaPontos else ceil(r.height() * escala - 0.01f).toInt().coerceAtLeast(1)
        if (largura.toLong() * altura > MAXIMO_PONTOS) throw IOException("grande demais para imprimir")
        m.postTranslate(-r.left, -r.top)
        m.postScale(escala, escala)
        if (ampliar) m.postTranslate((largura - r.width() * escala) / 2, 0f)
        return Bitmap.createBitmap(largura, altura, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) } to m
    }

    private fun encaixar(p: ImpressoraConfig, b: Bitmap, ampliar: Boolean = true): Bitmap {
        val (tela, m) = folha(p, b.width, b.height, ampliar)
        Canvas(tela).drawBitmap(b, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        b.recycle()
        return tela
    }

    private fun abrirImagem(dados: ByteArray): Bitmap {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(dados, 0, dados.size, o)
        var n = 1
        while (o.outWidth / (n * 2) >= 3_000 || o.outHeight / (n * 2) >= 6_000) n *= 2
        return BitmapFactory.decodeByteArray(dados, 0, dados.size, BitmapFactory.Options().apply { inSampleSize = n }) ?: throw IOException("a imagem não abre")
    }

    /** O texto em letra de largura fixa. Numa etiqueta, diminui até caber. */
    private fun desenharTexto(p: ImpressoraConfig, texto: String): Bitmap {
        val deitado = p.girar % 180 != 0
        val largura = if (deitado && p.alturaPontos > 0) p.alturaPontos else p.larguraPontos
        val altura = if (p.alturaPontos == 0) 0 else if (deitado) p.larguraPontos else p.alturaPontos
        val margem = p.dpi / 25 // 1 mm
        var letra = p.letraMm * p.dpi / 25.4
        while (true) {
            val tinta = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; typeface = Typeface.MONOSPACE; textSize = letra.toFloat() }
            val t = texto.removePrefix("\uFEFF").trimEnd()
            val l = StaticLayout.Builder.obtain(t, 0, t.length, tinta, (largura - 2 * margem).coerceAtLeast(10)).setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).build()
            val h = l.height + 2 * margem
            if (altura == 0 || h <= altura) {
                if (largura.toLong() * h > MAXIMO_PONTOS) throw IOException("o texto é grande demais para imprimir")
                return Bitmap.createBitmap(largura, h, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE); Canvas(this).apply { translate(margem.toFloat(), margem.toFloat()); l.draw(this) } }
            }
            letra *= 0.9
            if (letra < 1.2 * p.dpi / 25.4) throw IOException("o texto não cabe na etiqueta")
        }
    }

    private fun comPdf(ctx: Context, dados: ByteArray, paginas: Int, usar: (PdfRenderer) -> Unit) {
        val f = File.createTempFile("impressao", ".pdf", ctx.cacheDir)
        try {
            f.writeBytes(dados)
            ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                val pdf = try { PdfRenderer(fd) } catch (e: SecurityException) { throw IOException("o PDF tem senha") } catch (e: Exception) { throw IOException("o PDF não abre") }
                pdf.use {
                    if (it.pageCount == 0) throw IOException("o PDF não tem páginas")
                    if (it.pageCount > paginas) throw IOException("o PDF passa de $paginas páginas")
                    usar(it)
                }
            }
        } finally { f.delete() }
    }

    /** Imagem ou texto numa folha PDF, para a impressora que só recebe PDF. */
    private fun emPdf(p: ImpressoraConfig, c: Conteudo, dados: ByteArray): ByteArray {
        val b = if (c == Conteudo.IMAGEM) encaixar(p, abrirImagem(dados)) else encaixar(p, desenharTexto(p, String(dados, Charsets.UTF_8)), ampliar = false)
        val doc = PdfDocument()
        try {
            val w = ceil(p.larguraMm / 25.4 * 72).toInt()
            val h = ceil(b.height * w.toDouble() / b.width).toInt().coerceAtLeast(1)
            val pg = doc.startPage(PdfDocument.PageInfo.Builder(w, h, 1).create())
            pg.canvas.drawBitmap(b, null, RectF(0f, 0f, w.toFloat(), h.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
            doc.finishPage(pg)
            return ByteArrayOutputStream().also { doc.writeTo(it) }.toByteArray()
        } finally { doc.close(); b.recycle() }
    }
}
