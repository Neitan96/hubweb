package br.com.hubweb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Senha, PIN e código de leitor: SHA-256 simples e PBKDF2 com sal. */
class SenhasTest {
    private val sal = ByteArray(16) { (it + 1).toByte() }

    @Test fun sha256SimplesContinuaValendo() {
        val h = sha256Hex("1234")
        assertTrue(Senhas.confere("1234", h))
        assertFalse(Senhas.confere("12345", h))
    }

    @Test fun pbkdf2ConfereSoComASenhaCerta() {
        val v = Senhas.gerar("segredo", sal, 1_000)
        assertTrue(v.startsWith("pbkdf2$1000$"))
        assertTrue(Senhas.confere("segredo", v))
        assertFalse(Senhas.confere("segredo ", v))
        assertFalse(Senhas.confere("", v))
    }

    /** O Android não deriva texto vazio: nada vazio pode chegar lá, e o hash tem de ser o da senha vazia. */
    @Test fun senhaVaziaNaoVaiParaOAndroid() {
        assertEquals(1, Senhas.paraDerivar("").length)
        assertEquals("a b", Senhas.paraDerivar("a b"))
        assertEquals("pbkdf2$1000$0102030405060708090a0b0c0d0e0f10$89cb58d0a4e69bb0e01f12c18dc3f1a20df16e4a8f24e595dd6e35278691f719", Senhas.gerar("", sal, 1_000))
    }

    @Test fun salDiferenteGeraHashDiferente() {
        val a = Senhas.gerar("x", sal, 1_000)
        val b = Senhas.gerar("x", ByteArray(16) { 9 }, 1_000)
        assertFalse(a == b)
        assertTrue(Senhas.confere("x", b))
    }

    @Test fun normalizarAceitaOsDoisFormatosEIgnoraOResto() {
        val v = Senhas.gerar("x", sal, 1_000)
        assertEquals(v, Senhas.normalizar("  " + v.uppercase() + " "))
        assertEquals(sha256Hex("a"), Senhas.normalizar(sha256Hex("a").uppercase()))
        assertNull(Senhas.normalizar("abc"))
        assertNull(Senhas.normalizar("pbkdf2$10$00$00"))
        assertNull(Senhas.normalizar(null))
    }

    @Test fun valorVazioOuInvalidoNuncaConfere() {
        assertFalse(Senhas.confere("", ""))
        assertFalse(Senhas.confere("x", null))
    }
}
