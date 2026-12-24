package br.com.hubweb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GeckoQuedaTest {
    @Test fun motivoDoAndroid() {
        assertFalse("fechar o app não é falha", GeckoQueda.motivo(10, 0).falha)
        assertTrue(GeckoQueda.motivo(3, 0).texto.contains("pouca memória"))
        assertEquals("crash", GeckoQueda.motivo(5, 11).tipo)
        assertEquals("crash", GeckoQueda.motivo(2, 11).tipo)
        assertEquals("kill", GeckoQueda.motivo(2, 9).tipo)
        assertFalse("sem registro, não inventa o motivo", GeckoQueda.motivo(null, 0).texto.contains("memória"))
    }

    @Test fun reabrePoucasVezes() {
        val f = FreioReabertura()
        assertTrue(f.pode("a", 0)); assertTrue(f.pode("a", 1_000)); assertFalse(f.pode("a", 2_000))
        assertTrue(f.pode("b", 2_000))
        assertTrue(f.pode("a", 200_000))
    }
}
