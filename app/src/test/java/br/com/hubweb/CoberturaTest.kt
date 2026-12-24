package br.com.hubweb

import br.com.hubweb.DetectorCobertura.Passo
import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** `monitoramento.cobertura`: quando conta como falha, a posição escolhida e a fila. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CoberturaTest {
    private val sem = SinalWifi(true, false)
    private fun com(dbm: Int?, rede: String = "Galpao") = SinalWifi(true, true, dbm, rede)

    @Test fun chaves() {
        fun ler(bloco: String) = ConfigRepo.parseConfig("""{"monitoramento":{$bloco},"apps":[]}""").cobertura
        assertNull("desligada por padrão", ler(""))
        assertNull(ler(""""cobertura":{"ativo":false}"""))
        ler(""""cobertura":{}""")!!.let { assertEquals(-80, it.sinalMinimoDbm); assertEquals(500, it.maximoPontos); assertEquals(CoberturaConfig.Destino.AUTO, it.destino) }
        ler(""""cobertura":{"sinalMinimoDbm":-10,"maximoPontos":1,"confirmarSegundos":0,"destino":"Servidor","url":"http://x.exemplo.com"}""")!!.let {
            assertEquals(-40, it.sinalMinimoDbm); assertEquals(10, it.maximoPontos); assertEquals(CoberturaConfig.Destino.SERVIDOR, it.destino)
            assertNull("só https", it.url)
        }
        assertEquals(emptyList<String>(), ChavesConhecidas.desconhecidas("""{"monitoramento":{"cobertura":{"ativo":true,"sinalMinimoDbm":-80,"confirmarSegundos":5,"maximoPontos":9,"destino":"auto","url":"","token":""}}}"""))
    }

    @Test fun quedaContaUmaVezEDizQuantoDurou() {
        val d = DetectorCobertura(-80, 5_000)
        assertEquals(Passo.NADA, d.ler(com(-60), 0))
        assertEquals(Passo.SUSPEITA, d.ler(sem, 10_000))
        assertEquals(Passo.NADA, d.ler(sem, 14_000))
        assertEquals(Passo.FALHOU, d.ler(sem, 15_000))
        assertEquals("Galpao", d.rede)
        assertTrue(d.semRede)
        assertEquals("um ponto só", Passo.NADA, d.ler(sem, 60_000))
        assertEquals(Passo.NADA, d.ler(com(-60), 70_000))
        assertEquals("caiu de novo antes de firmar", Passo.NADA, d.ler(sem, 72_000))
        assertEquals(Passo.NADA, d.ler(com(-60), 80_000))
        assertEquals(Passo.VOLTOU, d.ler(com(-60), 85_000))
        assertEquals(10_000L to 80_000L, d.inicio to d.fim)
        assertFalse(d.falhando)
    }

    @Test fun trocaDeAntenaNaoConta() {
        val d = DetectorCobertura(-80, 5_000)
        d.ler(com(-70), 0)
        d.ler(sem, 1_000)
        assertEquals(Passo.NADA, d.ler(com(-60), 3_000))
        assertEquals("a contagem recomeça", Passo.SUSPEITA, d.ler(sem, 6_500))
    }

    @Test fun sinalFracoQueViraQueda() {
        val d = DetectorCobertura(-80, 0)
        assertEquals(Passo.NADA, d.ler(com(-80), 0))
        assertEquals(Passo.FALHOU, d.ler(com(-84), 1_000))
        assertFalse(d.semRede)
        assertEquals("ainda perto do limite", Passo.NADA, d.ler(com(-78), 2_000))
        d.ler(com(-88), 3_000)
        assertEquals(Passo.PIOROU, d.ler(sem, 4_000))
        assertEquals(-88, d.piorDbm)
        assertEquals(Passo.VOLTOU, d.ler(com(-70), 5_000))
        d.ler(com(-85), 9_000)
        assertFalse("falha nova começa limpa", d.semRede)
        assertEquals(-85, d.piorDbm)
    }

    @Test fun semTerTidoWifiOuDesligadoAMaoNaoConta() {
        val d = DetectorCobertura(-80, 0)
        assertEquals("só dados móveis", Passo.NADA, d.ler(sem, 0))
        d.ler(com(-60), 1_000)
        assertEquals(Passo.NADA, d.ler(SinalWifi(false, false), 2_000))
        assertEquals("ligou de novo, ainda procurando", Passo.NADA, d.ler(sem, 3_000))
        assertEquals("sem o sinal informado, conectado é bom", Passo.NADA, d.ler(com(null), 4_000))
    }

    @Test fun posicaoMaisPertoDaHoraDaFalha() {
        fun l(prec: Float, em: Long) = Leitura(0.0, 0.0, prec, em, "gps")
        val velha = l(10f, 0)
        val boa = l(12f, 101_000)
        assertEquals(boa, Cobertura.maisPerto(velha, boa, 100_000))
        assertEquals("a imprecisa perde", boa, Cobertura.maisPerto(boa, l(60f, 100_000), 100_000))
        assertEquals("quem já andou perde", boa, Cobertura.maisPerto(boa, l(10f, 125_000), 100_000))
    }

    @Test fun filaGuardaLimitaEEspera() {
        val a = File.createTempFile("cobertura", ".fila").apply { delete() }
        fun abrir() = FilaCobertura(a, { f, t -> f.writeText(t) }, { it.readText() })
        val f = abrir()
        for (i in 1..12) f.por(JSONObject().put("id", "p$i"), 10)
        f.por(JSONObject().put("id", "agora").put("aberto", true), 10)
        assertEquals(listOf("p4", "p5"), f.lote(2).map { it.getString("id") })
        assertEquals("o que ainda dura não vai", 9, f.lote(50).size)
        f.tirar(listOf("p4", "p5"))
        assertEquals("o app fechou no meio: vai como está", 8, abrir().lote(50).size)
        f.apagar()
        assertFalse(a.exists())
    }
}
