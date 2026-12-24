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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class InjecaoTest {
    private fun item(extra: String) =
        LeitorLista.parseConfig("""{"apps": [{"nome": "ERP", "urlInicial": "https://erp.empresa.com/login", $extra}]}""").items.single()

    @Test fun cookie_padroesELimites() {
        val c = item(""""cookies": [{"nome": "sid", "valor": "abc"}, {"nome": "a b", "valor": "x"}, {"nome": "sem_valor"}]""").cookies.single()
        assertEquals("sid=abc; Path=/; Secure; HttpOnly", Injecao.cabecalho(c, "abc", true))
        assertTrue(c.sobrescrever)
        val d = item(""""cookies": [{"nome": "s", "valor": 1, "dominio": ".Empresa.com", "caminho": "/app", "httpOnly": false, "sameSite": "none", "expiraEmMinutos": 10}]""").cookies.single()
        assertEquals("s=1; Path=/app; Domain=empresa.com; SameSite=None; Max-Age=600", Injecao.cabecalho(d, "1", false))
    }

    @Test fun cookie_naoDeixaInjetarAtributos() {
        val c = item(""""cookies": [{"nome": "sid", "valor": "x", "caminho": "/a; Domain=mal.com"}]""").cookies.single()
        assertEquals("/", c.caminho)
        assertNotNull(Injecao.problema(c, "a; Domain=mal.com"))
        assertNotNull(Injecao.problema(c, "a\r\nb"))
        assertNotNull(Injecao.problema(c, "x".repeat(5000)))
        assertNull(Injecao.problema(c, "x".repeat(4000)))
    }

    @Test fun dominio_soDoProprioSistema() {
        val hosts = setOf("erp.empresa.com")
        assertTrue(Injecao.dominioDoItem("empresa.com", hosts))
        assertTrue(Injecao.dominioDoItem("sub.erp.empresa.com", hosts))
        assertFalse(Injecao.dominioDoItem("com", hosts))
        assertFalse(Injecao.dominioDoItem("outra.com", hosts))
        assertFalse(Injecao.dominioDoItem("presa.com", hosts))
    }

    @Test fun fontes_leitura() {
        val a = item(
            """"armazenamento": [
              {"chave": "t", "origem": {"tipo": "autenticacao", "campo": "dados.token"}},
              {"chave": "u", "origem": {"tipo": "sistema", "sistema": "Portal", "chave": "jwt"}},
              {"chave": "v", "origem": {"tipo": "variavel", "variavel": "Filial"}},
              {"chave": "w", "origem": {"tipo": "endereco", "url": "http://inseguro/x"}},
              {"chave": "x", "valor": "1", "site": "https://SSO.empresa.com:443/caminho"}]""",
        ).armazenamento
        assertEquals(listOf("t", "u", "v", "x"), a.map { it.chave })
        assertEquals(FonteValor.Autenticacao("dados.token"), a[0].fonte)
        assertTrue(a[0].fonte.doColaborador)
        assertEquals(FonteValor.Sistema("portal", null, "jwt"), a[1].fonte)
        assertEquals(FonteValor.Variavel("filial"), a[2].fonte)
        assertEquals("https://sso.empresa.com", a[3].site)
    }

    @Test fun script_escapaOValor() {
        val js = Injecao.script("https://a.com", listOf(Triple("k", "</script>\u2028\"'", true)), "m1")
        assertFalse(js.contains("</script>"))
        assertFalse(js.contains("\u2028"))
    }

    /** A lista é relida a cada busca: um item igual tem de continuar igual, senão o sistema aberto seria recriado. */
    @Test fun itemIgual_continuaIgualAoRelerALista() {
        val extra = """"cookies": [{"nome": "s", "valor": "1"}], "armazenamento": [{"chave": "a", "valor": "b"}],
            "horarios": [{"dias": ["seg"], "inicio": "08:00", "fim": "18:00"}], "requer": ["filial"]"""
        assertEquals(item(extra), item(extra))
    }
}
