package br.com.hubweb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JanelaCheiaTest {
    @Test fun janelaAbaixoDaBarraDeStatus() {
        assertEquals("cortada pelo Android", AreaVisivel(0, 1884), AreaVisivel.calcular(76, 1884, 76, 1960))
        assertEquals("sobra para fora da tela", AreaVisivel(0, 1884), AreaVisivel.calcular(76, 2000, 76, 1960))
    }

    @Test fun janelaAtrasDasBarras() = assertEquals(AreaVisivel(76, 1884), AreaVisivel.calcular(0, 2000, 76, 1960))

    @Test fun tecladoAberto() {
        assertEquals("a janela não encolheu", AreaVisivel(0, 1124), AreaVisivel.calcular(76, 1884, 76, 1200))
        assertEquals("a janela encolheu", AreaVisivel(0, 1124), AreaVisivel.calcular(76, 1124, 76, 1200))
    }

    @Test fun semBarras() = assertEquals(AreaVisivel(0, 2000), AreaVisivel.calcular(0, 2000, 0, 2000))

    @Test fun antesDeDesenhar() = assertNull(AreaVisivel.calcular(0, 0, 0, 2000))
}
