package br.com.hubweb

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ChavesConhecidasTest {
    /** Os testes rodam na pasta `app/`; os exemplos ficam um nível acima. */
    @Test fun exemplos_naoTemChaveDesconhecida() {
        for (nome in listOf("exemplo-apps.json", "exemplo-apps-comentado.json", "exemplo-minimo.json")) {
            assertEquals(nome, emptyList<String>(), ChavesConhecidas.desconhecidas(File("../$nome").readText()))
        }
    }

    @Test fun apontaOndeEstaOErro() {
        val json = """{"sistema":{},"sistemas":{"abertoz":2},"apps":[{"nome":"a","urlInicial":"https://a.com","permitirUplod":true}],
            "autenticacao":{"senha":true,"variaveis":{"qualquer_nome":"token"}},"_doc":"x"}"""
        assertEquals(
            listOf("apps[0].permitirUplod", "autenticacao.senha", "sistema", "sistemas.abertoz"),
            ChavesConhecidas.desconhecidas(json).sorted(),
        )
    }

    @Test fun formatoAntigo_continuaAceito() {
        val json = """{"modoKiosk":true,"senha":"1","rodape":"r","alertas":{},"apps":[{"nome":"a","urlInicial":"https://a.com","usuario":{}}]}"""
        assertEquals(emptyList<String>(), ChavesConhecidas.desconhecidas(json))
        assertEquals(emptyList<String>(), ChavesConhecidas.desconhecidas("""[{"nome":"a","urlInicial":"https://a.com"}]"""))
    }
}
