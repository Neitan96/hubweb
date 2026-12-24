package br.com.hubweb

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GeckoPacoteTest {
    @get:Rule val pasta = TemporaryFolder()

    private fun pacote(vararg nomes: String) = ByteArrayOutputStream().also { b ->
        ZipOutputStream(b).use { z -> nomes.forEach { z.putNextEntry(ZipEntry(it)); z.write("conteúdo de $it".toByteArray()); z.closeEntry() } }
    }.toByteArray()

    private fun sha(b: ByteArray) = java.security.MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    private fun extrair(b: ByteArray, sha: String = sha(b), limite: Long = 10_000) =
        File(pasta.root, "g").also { GeckoPacote.extrair(ByteArrayInputStream(b), it, sha, limite) }

    private val certo = arrayOf("classes.jar", "assets/omni.ja", "jni/arm64-v8a/libxul.so", "jni/arm64-v8a/libmozglue.so")

    @Test fun extraiSoOQueOGeckoUsa() {
        val d = extrair(pacote(*certo, "jni/arm64-v8a/../../fora.so", "jni/x86/libxul.so", "../fora.txt"))
        assertEquals(listOf("lib/libmozglue.so", "lib/libxul.so", "omni.ja"), d.walk().filter { it.isFile }.map { it.relativeTo(d).invariantSeparatorsPath }.sorted().toList())
        assertEquals("conteúdo de assets/omni.ja", File(d, "omni.ja").readText())
        assertFalse(File(pasta.root, "fora.txt").exists())
    }

    @Test fun arquivoTrocadoCortadoOuGrande_eRecusado() {
        val b = pacote(*certo)
        assertThrows(IOException::class.java) { extrair(b, sha(b + 1)) }
        assertThrows(IOException::class.java) { extrair(b.copyOf(b.size - 5), sha(b)) }
        assertThrows(IOException::class.java) { extrair(b, limite = 20) }
        assertThrows(IOException::class.java) { extrair(pacote("assets/omni.ja")) }
    }

    @Test fun oProgressoContaOPacoteInteiro() {
        val b = pacote(*certo)
        var ultimo = 0L
        GeckoPacote.extrair(ByteArrayInputStream(b), File(pasta.root, "p"), sha(b), 10_000) { ultimo = it }
        assertTrue(ultimo == b.size.toLong())
    }
}
