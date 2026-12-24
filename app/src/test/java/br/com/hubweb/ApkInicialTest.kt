package br.com.hubweb

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ApkInicialTest {
    @get:Rule val pasta = TemporaryFolder()

    private fun zip(): ByteArray = ByteArrayOutputStream().also { s ->
        ZipOutputStream(s).use { z -> z.putNextEntry(ZipEntry("a.txt")); z.write(ByteArray(5_000) { (it % 91).toByte() }); z.closeEntry() }
    }.toByteArray()

    private fun indice(b: ByteArray) = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).getInt(b.size - 6)

    /** Um zip com um bloco de assinatura de mentira (id 0x7109871a), como num APK v2. */
    private fun apk(assinatura: ByteArray = ByteArray(700) { 7 }): File {
        val z = zip()
        val cd = indice(z)
        val total = 32 + 12 + assinatura.size
        val b = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
        b.putLong(total - 8L).putLong(assinatura.size + 4L).putInt(0x7109871a).put(assinatura).putLong(total - 8L).put("APK Sig Block 42".toByteArray())
        val eocd = z.copyOfRange(z.size - 22, z.size)
        ByteBuffer.wrap(eocd).order(ByteOrder.LITTLE_ENDIAN).putInt(16, cd + total)
        return pasta.newFile().apply { writeBytes(z.copyOfRange(0, cd) + b.array() + z.copyOfRange(cd, z.size - 22) + eocd) }
    }

    private fun gravar(f: Fluxo) = pasta.newFile().also { a -> a.outputStream().use { f.escrever(it) }; assertEquals(f.tamanho, a.length()) }

    @Test fun grava_le_e_troca_sem_mexer_no_resto() {
        val original = apk()
        assertNull(BlocoApk.ler(original))
        for (n in listOf(1, 100, 3_300, 3_340, 3_350, 4_096, 50_000)) {
            val dados = ByteArray(n) { (it * 31).toByte() }
            val novo = gravar(BlocoApk.com(original, dados))
            assertArrayEquals(dados, BlocoApk.ler(novo))
            val b = novo.readBytes()
            val antes = original.readBytes()
            val fim = indice(antes) - (32 + 12 + 700)
            assertArrayEquals("os arquivos não mudam", antes.copyOfRange(0, fim), b.copyOfRange(0, fim))
            assertArrayEquals("nem o índice", antes.copyOfRange(indice(antes), antes.size - 22), b.copyOfRange(indice(b), b.size - 22))
            assertEquals(0, (indice(b) - fim) % 4096)
            ZipFile(novo).use { z -> assertEquals(5_000, z.getInputStream(z.getEntry("a.txt")).readBytes().size) }
            // Gerar a partir de um APK gerado troca a configuração em vez de somar.
            val outro = gravar(BlocoApk.com(novo, "x".toByteArray()))
            assertArrayEquals("x".toByteArray(), BlocoApk.ler(outro))
            assertEquals(gravar(BlocoApk.com(original, "x".toByteArray())).readBytes().toList(), outro.readBytes().toList())
        }
    }

    @Test fun arquivo_que_nao_serve() {
        val semAssinatura = pasta.newFile().apply { writeBytes(zip()) }
        val lixo = pasta.newFile().apply { writeBytes(ByteArray(50)) }
        listOf(semAssinatura, lixo).forEach { f ->
            assertNull(BlocoApk.ler(f))
            assertThrows(IllegalStateException::class.java) { BlocoApk.com(f, ByteArray(1)) }
        }
    }

    @Test fun configuracao_vai_e_volta() {
        val c = ApkInicial.desempacotar(ApkInicial.empacotar(ConfigInicial("https://exemplo.com/lista", "t", "k", null, "COLETOR-07")))!!
        assertEquals(listOf("https://exemplo.com/lista", "t", "k", null, "COLETOR-07"), listOf(c.url, c.token, c.chaveLista, c.textoLocal, c.origem))
        assertEquals("{\"apps\":[]}", ApkInicial.desempacotar(ApkInicial.empacotar(ConfigInicial("", "", "", "{\"apps\":[]}", "")))!!.textoLocal)
        assertNull(ApkInicial.desempacotar("lixo".toByteArray()))
        assertNull(ConfigInicial.ler("""{"url":"javascript:x"}"""))
        assertNull(ConfigInicial.ler("{}"))
    }

    @Test fun regra_da_lista() {
        fun regra(json: String) = SegurancaConfig.parse(JSONObject(json))!!.gerarApk
        assertEquals(RegraApk.PERMITIR, regra("{}"))
        assertEquals(RegraApk.PERMITIR, regra("""{"gerarApk":true}"""))
        assertEquals(RegraApk.SEM_TOKEN, regra("""{"gerarApk":"semtoken"}"""))
        assertEquals(RegraApk.BLOQUEAR, regra("""{"gerarApk":false}"""))
        assertEquals("escrito errado não solta o token", RegraApk.BLOQUEAR, regra("""{"gerarApk":"sem token"}"""))
        assertNotNull(LeitorLista.parseConfig("""{"seguranca":{"gerarApk":"bloquear"},"apps":[]}""").seguranca)
        assertTrue(ChavesConhecidas.desconhecidas("""{"seguranca":{"gerarApk":"bloquear"},"apps":[]}""").isEmpty())
    }

    @Test fun usar_troca_a_fonte_e_nao_leva_token_antigo() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val prefs = Prefs(ctx)
        val repo = ConfigRepo(ctx, prefs)
        prefs.token = "antigo"
        assertNull(ApkInicial.usar(ConfigInicial("https://exemplo.com/l", "", "", null, ""), prefs, repo))
        assertEquals("https://exemplo.com/l" to "", prefs.configUrl to prefs.token)
        assertNotNull(ApkInicial.usar(ConfigInicial("https://outro.exemplo.com", "x", "", "{ruim", ""), prefs, repo))
        assertEquals("JSON inválido não muda nada", "https://exemplo.com/l" to "", prefs.configUrl to prefs.token)
        assertNull(ApkInicial.usar(ConfigInicial("", "", "", "{\"apps\":[]}", ""), prefs, repo))
        assertTrue(prefs.modoLocal)
    }
}
