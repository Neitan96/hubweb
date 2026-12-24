package br.com.hubweb

import java.io.IOException
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Bloco `atualizacao.gecko`: leitura, decisões e o download que continua de onde parou. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GeckoRegraTest {
    private fun regra(gecko: String) = ConfigRepo.parseConfig(
        """{"atualizacao":{"gecko":$gecko},"apps":[{"nome":"ERP","urlInicial":"https://erp.exemplo.com"}]}""",
    ).atualizacao!!.gecko

    @Test fun leitura() {
        assertEquals(RegraGecko(), regra("{}"))
        assertEquals(RegraGecko(true, 800, "https://x/{versao}.aar", false), regra("""{"instalar":true,"espacoMinimoMb":800,"url":"https://x/{versao}.aar","somenteWifi":false}"""))
        assertEquals(RegraGecko(), regra("""{"instalar":"sim","espacoMinimoMb":"800","url":"file:///x"}"""))
        assertEquals("https://x/162.aar", RegraGecko(url = "https://x/{versao}.aar").endereco("padrao", "162"))
        assertEquals("padrao", RegraGecko().endereco("padrao", "162"))
    }

    @Test fun oAparelhoValeMaisQueALista_eNuncaMenosQueONecessario() {
        val mb = GeckoPacote.MB
        assertEquals(250 * mb, RegraGecko().espacoMinimo(0, 250 * mb))
        assertEquals(500 * mb, RegraGecko().espacoMinimo(500, 250 * mb))
        assertEquals("sem valor no aparelho, vale o da lista", 800 * mb, RegraGecko(espacoMinimoMb = 800).espacoMinimo(0, 250 * mb))
        assertEquals("menor que o da lista", 500 * mb, RegraGecko(espacoMinimoMb = 800).espacoMinimo(500, 250 * mb))
        assertEquals("maior que o da lista", 900 * mb, RegraGecko(espacoMinimoMb = 800).espacoMinimo(900, 250 * mb))
        assertEquals(250 * mb, RegraGecko(espacoMinimoMb = 10).espacoMinimo(0, 250 * mb))
        assertEquals(250 * mb, RegraGecko(espacoMinimoMb = 800).espacoMinimo(10, 250 * mb))
    }

    @Test fun arquiteturaDoAparelho() {
        assertEquals(true, GeckoPacote.compativel("arm64-v8a", arrayOf("arm64-v8a", "armeabi-v7a")))
        assertEquals("Intel que só traduz arm64", false, GeckoPacote.compativel("arm64-v8a", arrayOf("x86_64", "arm64-v8a")))
        assertEquals(false, GeckoPacote.compativel("arm64-v8a", arrayOf("armeabi-v7a")))
    }

    @Test fun oQueFazerSozinho() {
        val (nada, baixar, remover) = RegraGecko.Passo.entries
        // Sem regra: só repõe o que alguém tinha instalado (ex.: a atualização do app trocou a versão do Gecko).
        assertEquals(nada, RegraGecko().passo(querido = false, instalado = false))
        assertEquals(baixar, RegraGecko().passo(querido = true, instalado = false))
        assertEquals(nada, RegraGecko().passo(querido = false, instalado = true))
        assertEquals(baixar, RegraGecko(true).passo(querido = false, instalado = false))
        assertEquals(nada, RegraGecko(true).passo(querido = false, instalado = true))
        assertEquals(remover, RegraGecko(false).passo(querido = true, instalado = true))
        assertEquals(nada, RegraGecko(false).passo(querido = true, instalado = false))
    }

    private val dados = ByteArray(300_000) { (it * 31 % 251).toByte() }

    /** Servidor que derruba as [quedas] primeiras respostas no meio. */
    private fun servidor(quedas: Int, aceitaRange: Boolean = true, faixas: MutableList<String?>) = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val faixa = request.getHeader("Range")
                val n = synchronized(faixas) { faixas += faixa; faixas.size }
                val de = if (aceitaRange) faixa?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0 else 0
                return MockResponse().setResponseCode(if (de > 0) 206 else 200).setBody(Buffer().write(dados, de, dados.size - de))
                    .apply { if (n <= quedas) socketPolicy = SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY }
            }
        }
        start()
    }

    @Test fun continuaDeOndeParou() {
        val faixas = mutableListOf<String?>()
        servidor(2, faixas = faixas).use { s ->
            val e = EntradaRetomavel(s.url("/g").toString(), esperas = listOf(1, 1, 1))
            assertArrayEquals(dados, e.use { it.readBytes() })
            assertEquals(dados.size.toLong(), e.total)
        }
        assertEquals(3, faixas.size)
        assertNull(faixas[0])
        assertTrue(faixas.drop(1).all { it!!.startsWith("bytes=") })
    }

    @Test fun desisteQuandoNaoAdianta() {
        val faixas = mutableListOf<String?>()
        // Servidor sem Range: recomeçar do zero estragaria o que já foi lido.
        servidor(1, aceitaRange = false, faixas = faixas).use { s ->
            assertThrows(IOException::class.java) { EntradaRetomavel(s.url("/g").toString(), esperas = listOf(1, 1)).use { it.readBytes() } }
        }
        assertEquals(2, faixas.size)
        MockWebServer().use { s ->
            repeat(3) { s.enqueue(MockResponse().setResponseCode(404)) }
            assertThrows(IOException::class.java) { EntradaRetomavel(s.url("/g").toString(), esperas = listOf(1, 1)).use { it.readBytes() } }
            assertEquals(1, s.requestCount)
        }
        assertThrows(IOException::class.java) { EntradaRetomavel("http://127.0.0.1:1/g", { true }).use { it.readBytes() } }
    }
}
