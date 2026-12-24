package br.com.hubweb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UtilitariosTest {
    @Test fun sha256_conhecido() {
        assertEquals("5e884898da28047151d0e56f8dc6292773603d0d6aabbdd62a11ef721d1542d8", sha256Hex("password"))
    }

    @Test fun listaAtrasada_depoisDeNHoras() {
        val h = 3_600_000L
        assertFalse(listaAtrasada(1_000, 1_000 + 5 * h, 6))
        assertTrue(listaAtrasada(1_000, 1_000 + 6 * h, 6))
        assertFalse(listaAtrasada(1_000, 1_000 + 99 * h, 0)) // 0 desliga
        assertFalse(listaAtrasada(0, 99 * h, 6)) // nunca buscou: quem trata é a primeira busca
    }

    @Test fun repeteComOAppParado() {
        val m = 60_000L
        assertFalse(deveRepetir(m, 15 * m, 15, false, 60))
        assertTrue(deveRepetir(m, 16 * m, 15, false, 60))
        assertFalse(deveRepetir(m, 999 * m, 0, true, 60)) // 0 desliga
        assertFalse(deveRepetir(m, 5 * m, 15, true, 60)) // falhou: tenta antes, em 5 min
        assertTrue(deveRepetir(m, 6 * m, 15, true, 60))
        assertFalse(deveRepetir(m, 10 * m, 15, true, 600)) // ou no intervalo mínimo, se maior
        assertTrue(deveRepetir(9 * m, m, 15, false, 60)) // relógio voltou
        assertEquals(15, RegraAtualizacao().repetirEfetivo)
        assertEquals(0, RegraAtualizacao(quando = emptySet()).repetirEfetivo)
        assertEquals(0, RegraAtualizacao(somenteConfiguracoes = true).repetirEfetivo)
        assertEquals(0, RegraAtualizacao(ativo = false).repetirEfetivo)
    }

    @Test fun hmac_conhecido() {
        assertEquals(
            "f7bc83f430538424b13298e6aa6fb143ef4d59a14946175997479dbc2d1a3cd8",
            hmacHex("key", "The quick brown fox jumps over the lazy dog".toByteArray()),
        )
    }

    @Test fun versoes_comparamNumeroANumero() {
        assertTrue(AppUpdater.maior("1.0.10", "1.0.9"))
        assertFalse(AppUpdater.maior("1.0.9", "1.0.10"))
        assertFalse(AppUpdater.maior("1.0.9", "1.0.9"))
        assertTrue(AppUpdater.maior("v1.1", "1.0.99"))
        assertTrue(AppUpdater.maior("2", "1.9.9"))
        assertFalse(AppUpdater.maior("1.0", "1.0.0"))
    }

    @Test fun rollout_sorteioFixoPeloSerial() {
        val r = Rollout(percentual = 50)
        val a = r.inclui("ABC123", "id", "nome", 0)
        repeat(5) { assertEquals(a, r.inclui("ABC123", "id", "nome", 0)) }
        // 0% ninguém, 100% todos
        assertFalse(Rollout(percentual = 0).inclui("ABC123", "id", "nome", 0))
        assertTrue(Rollout(percentual = 100).inclui("ABC123", "id", "nome", 0))
    }

    @Test fun rollout_somenteSempreRecebe_eApartirDeEspera() {
        val r = Rollout(percentual = 0, somente = setOf("COLETOR-07"))
        assertTrue(r.inclui("S1", "I1", "coletor-07", 0))
        assertFalse(r.inclui("S1", "I1", "COLETOR-08", 0))
        assertTrue(r.inclui("S1", "I1", "COLETOR-08", 0, nomeApp = "Coletor-07")) // vale também o nome dado no app
        val tarde = Rollout(percentual = 100, apartirDe = 1_000)
        assertFalse(tarde.inclui("S1", "I1", "n", 999))
        assertTrue(tarde.inclui("S1", "I1", "n", 1_000))
    }

    @Test fun rollout_distribuiAproximadamenteOPercentual() {
        val r = Rollout(percentual = 30)
        val dentro = (1..2000).count { r.inclui("SERIAL$it", "", "", 0) }
        assertTrue("esperava ~30%, deu $dentro/2000", dentro in 400..800)
    }
}
