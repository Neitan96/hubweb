package br.com.hubweb

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Test

/** Botões flutuantes que não cabem na tela encolhida: empilham em vez de ficar um atrás do outro. */
class BolhasTest {
    private fun alturas(limite: Float, vararg b: Pair<String, Offset>) =
        b.associate { (k, _) -> k to Bolhas.altura(k, b.toMap(), limite, tamanho = 50f, passo = 60f) }

    @Test fun quemCabeFicaOndeEsta() {
        assertEquals(mapOf("a" to 500f, "b" to 440f), alturas(600f, "a" to Offset(300f, 500f), "b" to Offset(300f, 440f)))
        assertEquals("sobrepostos por escolha do usuário", mapOf("a" to 500f, "b" to 490f),
            alturas(600f, "a" to Offset(300f, 500f), "b" to Offset(300f, 490f)))
    }

    @Test fun osQuePassamEmpilhamNaMesmaOrdem() {
        assertEquals(mapOf("a" to 400f, "b" to 340f, "c" to 280f),
            alturas(400f, "a" to Offset(300f, 700f), "b" to Offset(300f, 640f), "c" to Offset(300f, 580f)))
        assertEquals("mesma altura", mapOf("a" to 400f, "b" to 340f), alturas(400f, "a" to Offset(300f, 700f), "b" to Offset(300f, 700f)))
    }

    @Test fun desviaDeQuemJaCabe() {
        assertEquals(mapOf("a" to 320f, "b" to 380f), alturas(400f, "a" to Offset(300f, 700f), "b" to Offset(300f, 380f)))
    }

    @Test fun ladosDiferentesNaoAtrapalham() {
        assertEquals(mapOf("a" to 400f, "b" to 400f), alturas(400f, "a" to Offset(300f, 700f), "b" to Offset(10f, 640f)))
    }

    @Test fun semEspacoNaoSaiDaTela() {
        assertEquals(mapOf("a" to 40f, "b" to 0f, "c" to 0f),
            alturas(40f, "a" to Offset(0f, 700f), "b" to Offset(0f, 640f), "c" to Offset(0f, 580f)))
    }
}
