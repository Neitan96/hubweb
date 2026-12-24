package br.com.hubweb

import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ArquivoCifradoTest {
    @get:Rule val pasta = TemporaryFolder()
    private val texto = """{"token":"segredo","nome":"ação"}"""
    private val selar = { s: String -> s.reversed() }
    private val abrir = { s: String -> s.reversed() }
    private fun arquivo() = File(pasta.root, "apps.json")

    @Test fun gravaCifrado_eLeDeVolta() {
        val f = arquivo()
        ArquivoCifrado.gravar(f, texto, selar, abrir)
        assertFalse("segredo" in f.readText())
        assertEquals(texto, ArquivoCifrado.ler(f, abrir))
    }

    @Test fun textoComum_continuaLido_eDepoisEProtegido() {
        val f = arquivo().apply { writeText(texto); setLastModified(1_700_000_000_000) }
        assertEquals(texto, ArquivoCifrado.ler(f, abrir))
        ArquivoCifrado.proteger(f, selar, abrir)
        assertFalse("segredo" in f.readText())
        assertEquals(1_700_000_000_000, f.lastModified())
        assertEquals(texto, ArquivoCifrado.ler(f, abrir))
    }

    @Test fun semKeystoreOuComDefeito_ficaEmTexto() {
        ArquivoCifrado.gravar(arquivo(), texto, { null }, abrir)
        assertEquals(texto, arquivo().readText())
        ArquivoCifrado.gravar(arquivo(), texto, selar, { "" })
        assertEquals(texto, arquivo().readText())
    }

    @Test fun chavePerdidaOuArquivoMexido_lanca() {
        val f = arquivo()
        ArquivoCifrado.gravar(f, texto, selar, abrir)
        assertThrows(IOException::class.java) { ArquivoCifrado.ler(f) { "" } }
        val b = f.readBytes()
        f.writeBytes(b.also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() })
        assertThrows(IOException::class.java) { ArquivoCifrado.ler(f, abrir) }
        f.writeBytes(b.copyOf(20))
        assertThrows(IOException::class.java) { ArquivoCifrado.ler(f, abrir) }
        assertTrue(f.exists())
    }
}
