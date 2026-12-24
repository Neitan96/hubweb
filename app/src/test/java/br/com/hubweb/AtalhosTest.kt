package br.com.hubweb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Barra de atalhos para outros sistemas: geral, por sistema, desligada em alguns e o que cada uma mostra. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AtalhosTest {
    private fun app(nome: String, extra: String = "") = """{"nome":"$nome","urlInicial":"https://${nome.lowercase()}.exemplo.com"$extra}"""

    private fun lista(geral: String?, vararg apps: String) =
        """{"sistemas":{${geral?.let { "\"atalhos\":$it" }.orEmpty()}},"apps":[${apps.joinToString()}]}"""

    private fun itens(geral: String?, vararg apps: String) = ConfigRepo.parseConfig(lista(geral, *apps)).items

    private fun List<AppItem>.de(nome: String) = first { it.nome == nome }
    private fun nomes(l: List<AtalhoPronto>) = l.map { it.item.nome + if (it.popup) "*" else "" }

    @Test fun semAChaveNaoHaBarra() {
        assertNull(itens(null, app("ERP")).single().atalhos)
        assertNull(itens("false", app("ERP")).single().atalhos)
        assertNull(itens("""{"ativo":false,"itens":["ERP"]}""", app("ERP")).single().atalhos)
    }

    @Test fun padroes() {
        assertEquals(AtalhosConfig(visivel = true, embaixo = true, popup = false, itens = null, mais = emptyList()), itens("true", app("ERP")).single().atalhos)
        assertFalse(itens("""{"posicao":"topo"}""", app("ERP")).single().atalhos!!.embaixo)
        assertTrue("posição que não vale", itens("""{"posicao":"lado"}""", app("ERP")).single().atalhos!!.embaixo)
    }

    @Test fun geralEPorSistema() {
        val i = itens(
            """{"itens":["ERP",{"sistema":"Consulta","abrir":"popup"}],"posicao":"topo"}""",
            app("ERP"), app("Estoque", ""","atalhos":false"""), app("Consulta", ""","atalhos":{"ativo":false}"""),
            app("RH", ""","atalhos":{"itens":["Consulta"],"abrir":"pop-up","visivel":false}"""),
        )
        assertEquals(listOf(Atalho("ERP", false), Atalho("Consulta", true)), i.de("ERP").atalhos!!.itens)
        assertNull("este fica sem a barra", i.de("Estoque").atalhos)
        assertNull(i.de("Consulta").atalhos)
        i.de("RH").atalhos!!.let {
            assertEquals("a lista do sistema troca a geral", listOf(Atalho("Consulta", true)), it.itens)
            assertFalse(it.visivel)
            assertFalse("o resto vem da geral", it.embaixo)
        }
    }

    @Test fun soEmAlgunsSistemas() {
        val i = itens("""{"ativo":false,"itens":["ERP"]}""", app("ERP"), app("RH", ""","atalhos":true"""), app("CRM", ""","atalhos":{"ativo":true,"itens":["RH"]}"""))
        assertNull(i.de("ERP").atalhos)
        assertEquals("usa os da geral", listOf(Atalho("ERP", false)), i.de("RH").atalhos!!.itens)
        assertEquals(listOf(Atalho("RH", false)), i.de("CRM").atalhos!!.itens)
        val so = itens(null, app("ERP"), app("RH", ""","atalhos":{"itens":["ERP"]}"""))
        assertNull(so.de("ERP").atalhos)
        assertNotNull("sem a geral", so.de("RH").atalhos)
    }

    @Test fun oQueAparece() {
        val i = itens(
            """{"itens":["rh","ERP","Não existe","ERP"],"maisSistemas":true,"abrir":"popup"}""",
            app("ERP"), app("RH"), app("CRM"), app("Oculto", ""","hub":false"""),
        )
        i.de("ERP").let { erp ->
            val a = erp.atalhos!!.resolver(erp, i)
            assertEquals("na ordem da lista, sem repetir", listOf("RH*", "ERP*"), nomes(a.barra))
            assertEquals("o resto do hub", listOf("CRM*"), nomes(a.mais))
        }
        i.de("CRM").let { crm -> assertEquals("sem o próprio", emptyList<String>(), nomes(crm.atalhos!!.resolver(crm, i).mais)) }
        assertEquals("fora do horário ou tirado da lista", listOf("ERP*"), nomes(i.de("ERP").atalhos!!.resolver(i.de("ERP"), i.filter { it.nome != "RH" }).barra))
    }

    @Test fun menuComListaPropria() {
        val i = itens("""{"itens":["RH"],"maisSistemas":[{"sistema":"Oculto","abrir":"popup"},"RH","CRM"]}""",
            app("ERP"), app("RH"), app("CRM"), app("Oculto", ""","hub":false"""))
        val a = i.de("ERP").let { it.atalhos!!.resolver(it, i) }
        assertEquals("item fora do hub vale quando citado; o da barra não repete", listOf("Oculto*", "CRM"), nomes(a.mais))
    }

    @Test fun semParaOndeIrNaoAparece() {
        val i = itens("""{"itens":["ERP"]}""", app("ERP"), app("RH"))
        assertFalse(i.de("ERP").let { it.atalhos!!.resolver(it, i).serve(it) })
        assertTrue(i.de("RH").let { it.atalhos!!.resolver(it, i).serve(it) })
        val todos = itens("true", app("ERP"), app("RH"))
        assertEquals("sem `itens`: os cartões do hub", listOf("ERP", "RH"), nomes(todos.de("ERP").let { it.atalhos!!.resolver(it, todos) }.barra))
    }

    @Test fun sistemaAbertoSegueAListaNova() {
        val apps = arrayOf(app("ERP"), app("RH"), app("CRM"))
        val aberto = itens("""{"itens":["RH"]}""", *apps).de("ERP")
        fun agora(geral: String?, vararg a: String = apps) = AcoesAtalhos(itens(geral, *a)) { _, _ -> }.de(aberto)
        agora("""{"itens":["CRM"],"posicao":"topo"}""")!!.let {
            assertEquals(listOf("CRM"), nomes(it.barra))
            assertFalse(it.embaixo)
        }
        assertNull("a lista tirou a barra", agora(null))
        assertNull("a lista tirou o sistema", agora("true", app("RH")))

        assertFalse("só os atalhos mudaram: a página fica", aberto.mudouPara(itens("""{"itens":["CRM"]}""", *apps).de("ERP")))
        assertTrue(aberto.mudouPara(itens("""{"itens":["RH"]}""", app("ERP", ""","zoom":150""")).de("ERP")))
    }

    @Test fun chaves() {
        val certa = lista("""{"ativo":true,"visivel":true,"posicao":"baixo","abrir":"direto","itens":["ERP",{"sistema":"RH","abrir":"popup"}],"maisSistemas":[{"sistema":"CRM"}]}""",
            app("ERP", ""","atalhos":false"""))
        assertEquals(emptyList<String>(), ChavesConhecidas.desconhecidas(certa))
        val errada = ChavesConhecidas.desconhecidas(lista("""{"itens":[{"sistema":"RH","abre":"popup"}],"maisSistemas":true}""", app("ERP")))
        assertEquals(listOf("sistemas.atalhos.itens[0].abre"), errada)
    }
}
