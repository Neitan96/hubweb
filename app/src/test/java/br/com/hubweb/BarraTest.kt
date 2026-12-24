package br.com.hubweb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Barra dos sistemas: botões em destaque e "Mais opções". */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BarraTest {
    private fun item(barra: String = "", geral: String = "") = ConfigRepo.parseConfig(
        """{"sistemas":{$geral},"apps":[{"nome":"ERP","urlInicial":"https://erp.exemplo.com"$barra}]}""",
    ).items.single()

    private fun dividir(principais: List<String>?, vararg botoes: String) = Barra.dividir(botoes.toList(), principais) { it }

    @Test fun semAChaveTudoFicaNaBarra() {
        assertNull(item().barraPrincipais)
        assertNull("só com maisOpcoes", item(""","barra":{"principais":["voltar"]}""").barraPrincipais)
        assertEquals(listOf("voltar", "teclado", "esconder") to emptyList<String>(), dividir(null, "voltar", "teclado", "esconder"))
    }

    @Test fun principaisDaLista() {
        assertEquals(listOf("voltar", "atualizar"), item(""","barra":{"maisOpcoes":true}""").barraPrincipais)
        assertEquals("na ordem da lista, sem nome errado nem repetido", listOf("leitor", "atualizacaoAuto", "voltar"),
            item(""","barra":{"maisOpcoes":true,"principais":["Leitor","atualizacaoauto","xyz","voltar","leitor"]}""").barraPrincipais)
        assertEquals("tudo no menu", emptyList<String>(), item(""","barra":{"maisOpcoes":true,"principais":[]}""").barraPrincipais)
    }

    @Test fun padraoGeral() {
        val geral = "\"barra\":{\"maisOpcoes\":true,\"principais\":[\"leitor\"],\"inicio\":false,\"visivel\":false}"
        item("", geral).let {
            assertEquals(listOf("leitor"), it.barraPrincipais)
            assertFalse(it.barraInicio)
            assertFalse(it.barraVisivel)
            assertTrue(it.barraVoltar)
        }
        item(""","barra":{"principais":["voltar"],"visivel":true}""", geral).let {
            assertEquals("o item muda só o que traz", listOf("voltar"), it.barraPrincipais)
            assertTrue(it.barraVisivel)
            assertFalse(it.barraInicio)
        }
        assertNull("o item desliga", item(""","barra":{"maisOpcoes":false}""", geral).barraPrincipais)
        assertEquals(emptyList<String>(), ChavesConhecidas.desconhecidas("""{"sistemas":{$geral},"apps":[]}"""))
    }

    @Test fun botaoFlutuanteFicaAcimaDaBarraEmbaixo() {
        fun y(p: PosicaoFab?, slot: Int, reserva: Float) = posicaoFixa(p, slot, 300f, 600f, passo = 60f, margem = 16f, reserva = reserva).y
        assertEquals("sem barra embaixo, como antes", 584f, y(null, 0, 0f))
        assertEquals(540f, y(null, 0, 44f))
        assertEquals("a pilha mantém o espaço", 480f, y(null, 1, 44f))
        assertEquals("canto de cima não muda", 16f, y(PosicaoFab(canto = "superior-direita"), 0, 44f))
        assertEquals("x/y da lista não muda", 300f, y(PosicaoFab(x = 0.5f, y = 0.5f), 0, 44f))
    }

    @Test fun numeroCabeNoIcone() {
        assertEquals(listOf("1", "99", "99+"), listOf(1, 99, 100).map(Barra::contagem))
    }

    @Test fun divide() {
        assertEquals(listOf("leitor", "voltar") to listOf("teclado", "esconder"), dividir(listOf("leitor", "voltar"), "voltar", "leitor", "teclado", "esconder"))
        assertEquals("botão que o sistema não tem é ignorado", listOf("voltar") to listOf("teclado", "esconder"), dividir(listOf("leitor", "voltar"), "voltar", "teclado", "esconder"))
        assertEquals("um só não precisa de menu", listOf("voltar", "esconder") to emptyList<String>(), dividir(listOf("voltar"), "voltar", "esconder"))
    }
}
