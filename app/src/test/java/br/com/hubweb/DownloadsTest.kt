package br.com.hubweb

import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import java.io.ByteArrayInputStream
import java.io.File
import kotlin.random.Random
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class DownloadsTest {
    private val ctx = org.robolectric.RuntimeEnvironment.getApplication()
    private val prefs = Prefs(ctx)
    private var cfg = DownloadsConfig(interno = true)
    private val eventos = ArrayList<JSONObject>()

    @Before fun antes() {
        Downloads.iniciar(prefs)
        Downloads.config = { cfg }
        Downloads.enviar = { _, d -> eventos += d }
    }

    @After fun depois() {
        Downloads.config = { DownloadsConfig() }
        Downloads.enviar = { _, _ -> }
        Downloads.abrir = { _, _, _ -> }
        AreaTransferencia.config = { null }
    }

    private fun baixar(sistema: String, nome: String) =
        Downloads.gravar(ctx, sistema, nome, "application/pdf", ByteArrayInputStream("oi".toByteArray()))

    @Test fun avisaEnquantoOArquivoChega() {
        val durante = ArrayList<Boolean>()
        class Entrada(val falha: Boolean) : java.io.InputStream() {
            var n = 0
            override fun read(): Int { durante += Downloads.emAndamento; if (falha) throw java.io.IOException("caiu"); return if (n++ == 0) 65 else -1 }
        }
        assertFalse(Downloads.emAndamento)
        Downloads.gravar(ctx, "A", "a.pdf", "application/pdf", Entrada(false))
        assertFalse(Downloads.emAndamento)
        org.junit.Assert.assertThrows(Exception::class.java) { Downloads.gravar(ctx, "A", "b.pdf", "application/pdf", Entrada(true)) }
        assertFalse("uma falha não deixa o app preso em ocupado", Downloads.emAndamento)
        assertTrue(durante.isNotEmpty() && durante.all { it })
    }

    @Test fun padroesNaoMudamNada() {
        assertEquals(DownloadsConfig(), DownloadsConfig.parse(null))
        assertEquals(DownloadsConfig(), DownloadsConfig.parse(JSONObject("""{"destino":"nuvem","apagarAoSair":"talvez"}""")))
        assertEquals(DownloadsConfig(), LeitorLista.parseConfig("""{"apps":[]}""").downloads)
        val c = LeitorLista.parseConfig(
            """{"apps":[],"downloads":{"destino":"app","pasta":"../notas","retencaoHoras":999999,"apagarAoSair":"Sistema","abrirAoTerminar":true,"evento":true}}""",
        ).downloads
        assertEquals(DownloadsConfig(true, "notas", 8760, DownloadsConfig.Saida.SISTEMA, true, true), c)
    }

    @Test fun gravaSemSobreporEAnota() {
        cfg = DownloadsConfig(interno = true, pasta = "notas", evento = true)
        baixar("A", "nota.pdf"); baixar("A", "nota.pdf")
        val l = Downloads.todos()
        assertEquals(listOf("nota.pdf", "nota (1).pdf"), l.map { it.nome })
        assertTrue(l.all { File(it.arquivo!!).readText() == "oi" && File(it.arquivo!!).parentFile!!.name == "notas" })
        assertEquals(listOf(true, true), eventos.map { it.getBoolean("ok") })
        assertEquals("a anotação sobrevive ao app", l, Baixado.ler(prefs.baixados))
    }

    @Test fun falhaNoMeioNaoDeixaPedaco() {
        cfg = DownloadsConfig(interno = true, evento = true)
        val quebra = object : java.io.InputStream() { override fun read(): Int = throw java.io.IOException("caiu") }
        assertTrue(runCatching { Downloads.gravar(ctx, "A", "x.pdf", "application/pdf", quebra) }.isFailure)
        assertTrue(Downloads.todos().isEmpty())
        assertFalse(File(ctx.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS), "x.pdf").exists())
        assertEquals("caiu", eventos.single().getString("motivo"))
    }

    @Test fun retencaoApagaSoOsVencidos() {
        baixar("A", "a.pdf"); baixar("B", "b.pdf")
        val l = Downloads.todos()
        val agora = l[0].em
        assertTrue(Downloads.vencidos(l, 0, agora + 900 * 3_600_000L).isEmpty())
        assertTrue(Downloads.vencidos(l, 2, agora + 3_600_000L).isEmpty())
        assertEquals(2, Downloads.vencidos(l, 2, agora + 3 * 3_600_000L).size)
        Downloads.apagar(ctx, listOf(l[0]), "teste")
        assertFalse(File(l[0].arquivo!!).exists())
        assertTrue(File(l[1].arquivo!!).exists())
        assertEquals(listOf("b.pdf"), Baixado.ler(prefs.baixados).map { it.nome })
    }

    @Test fun abreSoAoTerminarENuncaProgramas() {
        val abertos = ArrayList<String>()
        Downloads.abrir = { _, _, nome -> abertos += nome }
        baixar("A", "a.pdf")
        cfg = DownloadsConfig(interno = true, abrirAoTerminar = true)
        baixar("A", "app.apk")
        assertTrue(abertos.isEmpty())
        assertFalse(Downloads.podeAbrir("x", "application/vnd.android.package-archive"))
        assertTrue(Downloads.podeAbrir("nota.pdf", ""))
    }

    @Test fun webviewPedeNoDestinoDaListaEAvisaAoTerminar() {
        cfg = DownloadsConfig(pasta = "notas", evento = true)
        val dm = ctx.getSystemService(DownloadManager::class.java)
        Downloads.pedir(ctx, "A", DownloadManager.Request(android.net.Uri.parse("https://exemplo.com/n.pdf")), "n.pdf", "application/pdf")
        val b = Downloads.todos().single()
        val req = shadowOf(dm).getRequest(b.id)
        assertTrue(shadowOf(req).destination.toString().endsWith("Download/notas/n.pdf"))
        shadowOf(req).setStatus(DownloadManager.STATUS_SUCCESSFUL)
        // Um id que o app não pediu é ignorado.
        ctx.sendBroadcast(android.content.Intent(DownloadManager.ACTION_DOWNLOAD_COMPLETE).putExtra(DownloadManager.EXTRA_DOWNLOAD_ID, b.id + 50))
        ctx.sendBroadcast(android.content.Intent(DownloadManager.ACTION_DOWNLOAD_COMPLETE).putExtra(DownloadManager.EXTRA_DOWNLOAD_ID, b.id))
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(listOf("webview"), eventos.map { it.getString("motor") })
    }

    // ------------------------------------------------------------------------------------------ área de transferência

    private val cm = ctx.getSystemService(ClipboardManager::class.java)
    private fun copiar() = cm.setPrimaryClip(ClipData.newPlainText("", "codigo"))

    @Test fun areaDeTransferenciaPorRegra() {
        assertNull(LimparAreaConfig.parse(null))
        assertNull(LimparAreaConfig.parse(false))
        assertNull(LimparAreaConfig.parse(JSONObject("""{"aposLeitor":false,"aoSair":false}""")))
        assertEquals(LimparAreaConfig(true, true, 0), LimparAreaConfig.parse(true))
        assertEquals(LimparAreaConfig(false, true, 3600), LimparAreaConfig.parse(JSONObject("""{"aposLeitor":false,"aposSegundos":99999}""")))

        copiar()
        AreaTransferencia.leitorEntregou(ctx); AreaTransferencia.saiu(ctx)
        assertTrue("sem a chave nada muda", cm.hasPrimaryClip())
        AreaTransferencia.config = { LimparAreaConfig(true, false, 0) }
        AreaTransferencia.saiu(ctx)
        assertTrue(cm.hasPrimaryClip())
        AreaTransferencia.leitorEntregou(ctx)
        assertFalse(cm.hasPrimaryClip())
    }

    @Test fun areaDeTransferenciaPorTempo() {
        AreaTransferencia.config = { LimparAreaConfig(false, false, 10) }
        AreaTransferencia.vigiar(ctx)
        copiar()
        val tela = shadowOf(android.os.Looper.getMainLooper())
        tela.idleFor(java.time.Duration.ofSeconds(9))
        assertTrue(cm.hasPrimaryClip())
        tela.idleFor(java.time.Duration.ofSeconds(2))
        assertFalse(cm.hasPrimaryClip())
    }

    // ------------------------------------------------------------------------------------------------------- reenvio

    @Test fun reenvioDobraComTetoESorteia() {
        val s = Random(1)
        repeat(200) {
            assertTrue(Reenvio.esperaMs(1, 30_000, 300_000, s) in 15_000..30_000)
            assertTrue(Reenvio.esperaMs(3, 30_000, 300_000, s) in 60_000..120_000)
            assertTrue(Reenvio.esperaMs(99, 30_000, 300_000, s) in 150_000..300_000)
            assertTrue(Reenvio.espalhar(60_000, s) in 60_000..90_000)
        }
        assertTrue((1..50).map { Reenvio.esperaMs(4, 30_000, 300_000, s) }.distinct().size > 10)
        assertEquals(300, EventosConfig(null, null).esperaMaximaSegundos)
    }
}
