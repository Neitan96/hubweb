package br.com.hubweb

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** O app aberto no hub, sem ninguém tocar, tem de receber a lista nova. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HubParadoTest {
    @Volatile private var nome = "Um"
    @Volatile private var codigo = 200
    private val buscas = AtomicInteger()

    @Volatile private var extra = ""

    private fun lista() = """{$extra"apps":[{"nome":"$nome","urlInicial":"https://exemplo.com/"}]}"""

    private val prefs by lazy { Prefs(RuntimeEnvironment.getApplication()) }

    /**
     * Passam [minutos] desde a última busca: recua a hora guardada (o relógio de parede não anda no teste), deixa a
     * verificação de 15 s rodar e espera a busca, que corre em outra thread.
     */
    private fun passar(minutos: Long) {
        if (prefs.listaTentativaEm != 0L) prefs.listaTentativaEm -= minutos * 60_000L
        repeat(3) { verificar() }
    }

    private fun verificar() {
        ShadowLooper.idleMainLooper(15, java.util.concurrent.TimeUnit.SECONDS)
        repeat(30) { ShadowLooper.idleMainLooper(); Thread.sleep(10) }
    }

    /** Em máquina lenta a resposta pode chegar depois da última verificação de [passar]: continua verificando por até 10 s. */
    private fun ate(condicao: () -> Boolean) {
        val fim = System.nanoTime() + 10_000_000_000L
        while (!condicao() && System.nanoTime() < fim) verificar()
    }

    private fun chega(nome: String, a: MainActivity) {
        ate { naTela(a) == nome }
        assertEquals(nome, naTela(a))
    }

    private fun repo(a: MainActivity) =
        MainActivity::class.java.getDeclaredField("repo").apply { isAccessible = true }.get(a) as ConfigRepo

    private fun naTela(a: MainActivity) = repo(a).items.joinToString { it.nome }

    @Test fun recebeAListaNova() {
        val servidor = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        servidor.createContext("/") { t ->
            t.requestBody.readBytes()
            buscas.incrementAndGet()
            val b = lista().toByteArray()
            t.sendResponseHeaders(codigo, b.size.toLong())
            t.responseBody.use { it.write(b) }
        }
        servidor.start()
        val app = RuntimeEnvironment.getApplication()
        prefs.permsAsked = true
        prefs.configUrl = "http://127.0.0.1:${servidor.address.port}/"
        val tela = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            passar(0)
            chega("Um", tela.get())
            assertEquals(1, buscas.get())

            nome = "Dois"
            passar(10)
            assertEquals("ainda não é hora", 1, buscas.get())
            passar(6)
            chega("Dois", tela.get())

            nome = "Tres"
            codigo = 500 // a busca falha: a próxima vem em 5 min, não em 15
            passar(15)
            assertEquals("Dois", naTela(tela.get()))
            codigo = 200
            passar(6)
            chega("Tres", tela.get())

            // Segundo plano: outra instância guarda a lista; a tela tem de mostrar sem nova busca.
            nome = "Quatro"
            val antes = buscas.get()
            prefs.listaTentativaEm -= 60_000L
            ConfigRepo(app, prefs).apply { loadCache(); refresh(force = true) }
            passar(0)
            chega("Quatro", tela.get())
            assertEquals(antes + 1, buscas.get())
            assertTrue(prefs.listaOkEm > 0)

            // Comando do painel: sem esperar o intervalo nem o sorteio de `espalharSegundos`, e diz como terminou.
            val fins = mutableListOf<String>()
            fun pedir() = repo(tela.get()).buscarAgora { fins += it }
            nome = "Cinco"
            extra = """"atualizacao":{"sistemas":{"espalharSegundos":600}},"""
            passar(16)
            chega("Cinco", tela.get())
            nome = "Seis"
            passar(16) // a busca automática saiu, mas está esperando o sorteio
            assertEquals("Cinco", naTela(tela.get()))
            assertEquals("buscando no servidor", pedir())
            passar(0)
            chega("Seis", tela.get())
            codigo = 500
            prefs.listaTentativaEm -= 60_000L
            pedir()
            passar(0)
            ate { fins.size == 2 }
            assertEquals(listOf("ok", "falhou: HTTP 500"), fins)
        } finally {
            tela.pause().stop().destroy()
            servidor.stop(0)
        }
    }
}
