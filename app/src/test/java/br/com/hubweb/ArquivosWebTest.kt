package br.com.hubweb

import android.net.Uri
import java.io.ByteArrayInputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class ArquivosWebTest {
    private val ctx = org.robolectric.RuntimeEnvironment.getApplication()
    private val pasta get() = File(ctx.cacheDir, "upload-gecko")

    private fun conteudo(caminho: String, texto: String): Uri = Uri.parse("content://teste/$caminho").also {
        shadowOf(ctx.contentResolver).registerInputStream(it, ByteArrayInputStream(texto.toByteArray()))
    }

    @Test fun tipoGenericoNaoTrocaAExtensao() {
        assertNull(ArquivosWeb.tipoUtil("Application/Octet-Stream; charset=x"))
        assertNull(ArquivosWeb.tipoUtil(" "))
        assertNull(ArquivosWeb.tipoUtil(null))
        assertEquals("text/plain", ArquivosWeb.tipoUtil("text/plain; charset=utf-8"))
        assertEquals(
            "relatorio.txt",
            ArquivosWeb.nomeDownload("https://exemplo.com/baixar", "attachment; filename=\"relatorio.txt\"", "application/octet-stream"),
        )
    }

    @Test fun nomeSeguroTiraPastasEMantemExtensao() {
        assertEquals("b.txt", ArquivosWeb.nomeSeguro("../a/b.txt"))
        assertEquals("b.txt", ArquivosWeb.nomeSeguro("c:\\a\\b.txt"))
        assertEquals("arquivo", ArquivosWeb.nomeSeguro(".."))
        assertEquals("arquivo", ArquivosWeb.nomeSeguro(null))
        val longo = ArquivosWeb.nomeSeguro("a".repeat(300) + ".pdf")
        assertEquals(100, longo.length)
        assertTrue(longo.endsWith(".pdf"))
    }

    @Test fun uploadViraArquivoComOMesmoConteudo() {
        val r = ArquivosWeb.copiarParaUpload(ctx, listOf(conteudo("a/nota.txt", "um"), conteudo("b/nota.txt", "dois")))
        assertEquals(listOf("file", "file"), r.map { it.scheme })
        assertEquals(listOf("nota.txt", "nota.txt"), r.map { File(it.path!!).name })
        assertNotEquals(r[0], r[1])
        assertEquals(listOf("um", "dois"), r.map { File(it.path!!).readText() })
    }

    @Test fun recusaFileENaoDeixaSobras() {
        val falhou = runCatching {
            ArquivosWeb.copiarParaUpload(ctx, listOf(conteudo("a.txt", "x"), Uri.fromFile(File(ctx.filesDir, "segredo"))))
        }.isFailure
        assertTrue(falhou)
        assertTrue(pasta.listFiles().isNullOrEmpty())
    }

    @Test fun limpaSoAsCopiasAntigas() {
        val velho = File(pasta, "velho").apply { mkdirs(); setLastModified(System.currentTimeMillis() - 25 * 3_600_000L) }
        val novo = File(pasta, "novo").apply { mkdirs() }
        ArquivosWeb.limparUploads(ctx, 24 * 3_600_000L)
        assertFalse(velho.exists())
        assertTrue(novo.exists())
    }
}
