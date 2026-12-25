package br.com.hubweb

import android.content.Intent
import java.time.Duration
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** Copiar e colar em parte, leitor por intent e o pacote único de scripts da página. */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class EntradaPaginaTest {
    private val ctx = org.robolectric.RuntimeEnvironment.getApplication()

    private fun item(valor: String?) = LeitorLista.parseConfig(
        """{"apps":[{"nome":"A","urlInicial":"https://a.exemplo.com"${valor?.let { ",\"permitirCopiarColar\":$it" }.orEmpty()}}]}""",
    ).items.single()

    @Test fun copiarColarAntigoContinuaValendo() {
        for ((v, livre) in listOf(null to false, "false" to false, "true" to true, "\"true\"" to true, "null" to false, "{}" to false, """{"copiar":true,"colar":true}""" to true)) {
            assertEquals("$v", livre, item(v).permitirCopiarColar)
            assertNull("$v", item(v).copiaParcial)
        }
    }

    @Test fun copiarColarEmParte() {
        assertEquals(RegraCopia(false, true), item("""{"colar":true}""").copiaParcial)
        assertFalse(item("""{"colar":true}""").permitirCopiarColar)
        assertEquals("só campos: libera os dois neles", RegraCopia(true, true, listOf("#obs")), item("""{"campos":["#obs"," ","#obs"]}""").copiaParcial)
        assertNull("nada liberado", item("""{"copiar":false,"campos":["#obs"]}""").copiaParcial)
        val r = RegraCopia(true, false, listOf("a[title=\"*/\"]"))
        assertFalse(r.copiaLivre())
        val js = ScriptsInicio.copiar("/* __REGRA__ */(function(r){})(__REGRA__)\n", r)
        assertTrue(js, js.startsWith("/* __REGRA__ */") && js.endsWith("(${r.paraScript()})"))
        assertTrue(ScriptsInicio.copiar("(__REGRA__)", null).endsWith("(null)"))
    }

    @Test fun pacoteLevaCadaParteUmaVezEIsolada() {
        val p = ScriptsInicio.montar(listOf("a()", "b() // fim"), medir = true)
        assertTrue(p, "try{a()\n;}catch(e){}try{b() // fim\n;}catch(e){}" in p)
        assertTrue("HubWebTempo.inicio" in p)
        assertFalse("HubWebTempo" in ScriptsInicio.montar(listOf("a()"), medir = false))
        // O arquivo de verdade: o código entra uma vez, com os dois blocos.
        val js = ctx.resources.openRawResource(R.raw.hubweb_user).bufferedReader().readText()
        val u = ScriptsInicio.usuario(js, listOf("""{"__idx":0}""", """{"__idx":1}"""))
        assertEquals(1, Regex("function dig\\(").findAll(u).count())
        assertTrue("""cs=[{"__idx":0},{"__idx":1}]""" in u)
        ScriptsInicio.copiar(ctx.resources.openRawResource(R.raw.hubweb_copiar).bufferedReader().readText(), null)
    }

    @Test fun medidaDosScriptsVaiNoResumo() {
        val m = MedidasSistema()
        assertTrue(m.json("A").isNull("scriptsInicioMs"))
        m.inicio(1.0); m.inicio(4.0)
        assertEquals(2.5, m.json("A").getDouble("scriptsInicioMs"), 0.0)
        assertEquals(4.0, MedidasSistema().apply { somar(m) }.json("A").getDouble("scriptsInicioPiorMs"), 0.0)
    }

    private fun leitor(t: String) = LeitorIntentConfig.parse(JSONObject("""{"intent":$t}"""))

    @Test fun leitorIntentSoComAcaoPropria() {
        assertNull(LeitorIntentConfig.parse(null))
        assertNull(leitor("{}"))
        assertNull(leitor("""{"acao":"android.intent.action.VIEW"}"""))
        assertNull(leitor("""{"acao":"com.exemplo.LEITURA","ativo":false}"""))
        assertEquals(LeitorIntentConfig("com.exemplo.LEITURA"), leitor("""{"acao":"com.exemplo.LEITURA"}"""))
        assertEquals(
            LeitorIntentConfig("com.exemplo.LEITURA", listOf("a", "b"), "", "com.exemplo.LER"),
            leitor("""{"acao":"com.exemplo.LEITURA","extra":["a","b"],"sufixo":"nenhum","permissao":"com.exemplo.LER"}"""),
        )
    }

    @Test fun codigoDoIntentVemLimpo() {
        val ex = listOf("a", "b")
        assertEquals("123", LeitorIntent.codigo(Intent().putExtra("b", " 1\u00002\n3 "), ex))
        assertEquals("ção", LeitorIntent.codigo(Intent().putExtra("a", "ção".toByteArray()), ex))
        assertNull(LeitorIntent.codigo(Intent(), ex))
        assertNull(LeitorIntent.codigo(Intent().putExtra("a", 5).putExtra("b", "x".repeat(5_000)), ex))
    }

    @Test fun ouveSoAAcaoDaListaEParaAoSairDaTela() {
        val lidos = ArrayList<Pair<String, String?>>()
        val l = LeitorIntent(ctx) { c, s -> lidos += c to s }
        fun mandar(acao: String) {
            ctx.sendBroadcast(Intent(acao).putExtra("a", "77"))
            shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
        }
        val cfg = LeitorIntentConfig("com.exemplo.LEITURA", listOf("a"), "tab")
        l.aplicar(cfg); l.aplicar(cfg)
        mandar("com.exemplo.LEITURA"); mandar("com.exemplo.OUTRA")
        assertEquals(listOf<Pair<String, String?>>("77" to "tab"), lidos)
        l.aplicar(null)
        mandar("com.exemplo.LEITURA")
        assertEquals(1, lidos.size)
    }
}
