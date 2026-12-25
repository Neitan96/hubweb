package br.com.hubweb

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A versão do Gecko que a lista pede: o que serve, a troca, a volta atrás e o descarregamento com o aparelho parado. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GeckoVersoesTest {
    @get:Rule val pasta = TemporaryFolder()
    private val build = "162.0.20261218144139"
    private val nova = "162.0.20270105101010"
    private val outra = "162.0.20270201101010"
    private fun versoes() = GeckoVersoes(pasta.root, build)
    private fun baixou(v: String) { File(pasta.root, v).mkdirs(); File(pasta.root, "$v/pronto").writeText("x") }

    @Test fun soAMesmaPrincipalEIgualOuMaisNova() {
        assertTrue(GeckoVersoes.aceita(build, build)); assertTrue(GeckoVersoes.aceita(nova, build))
        for (v in listOf("162.0.20261201000000", "163.0.20270105101010", "162.1.20270105101010", "162", "", "../162.0.20270105101010", "$nova/..")) assertFalse(v, GeckoVersoes.aceita(v, build))
        val v = versoes()
        assertEquals(build, v.alvo(null, true))
        assertEquals(nova, v.alvo(nova, true))
        assertEquals("fora da etapa", build, v.alvo(nova, false))
        assertEquals(build, v.alvo("163.0.20270105101010", true))
    }

    @Test fun trocaSoNoComecoDoProcesso() {
        baixou(build)
        val v = versoes()
        v.proxima = nova
        assertNull("ainda não foi baixada", v.proxima)
        baixou(nova)
        assertEquals(nova, v.proxima)
        assertEquals("o motor carregado continua na antiga", build, v.ativa)
        assertNull(v.comecar(null))
        assertEquals(nova, versoes().ativa)
        assertNull(v.proxima)
        assertFalse("até a nova abrir, a da build fica", v.sobras().any { it.name == build })
        v.abriu()
        assertEquals(listOf(build), v.sobras().map { it.name })
        v.usar(build)
        assertEquals("a lista voltou atrás", build, versoes().ativa)
    }

    @Test fun duasFalhasVoltamParaADaBuild() {
        baixou(build); baixou(nova)
        val v = versoes()
        v.usar(nova)
        assertNull(v.comecar(1000))
        assertNull("a mesma abertura não conta duas vezes", v.comecar(1000))
        assertEquals(nova, v.ativa)
        assertEquals(nova, v.comecar(2000))
        assertEquals(build, v.ativa)
        assertEquals("não tenta a mesma de novo", build, v.alvo(nova, true))
        assertEquals("outra versão pode", outra, v.alvo(outra, true))
    }

    @Test fun abrirZeraAsFalhas() {
        baixou(nova)
        val v = versoes()
        v.usar(nova)
        v.comecar(1000); v.abriu()
        assertNull(v.comecar(2000))
        assertEquals(nova, v.ativa)
    }

    @Test fun falhaDaBuildNaoRecusaNada() {
        baixou(build)
        repeat(4) { assertNull(versoes().comecar(it * 1000L)) }
        assertNull(versoes().recusada)
    }

    @Test fun regraDaLista() {
        val r = RegraGecko.parse(org.json.JSONObject("""{"versao":" $nova ","percentual":150}"""))
        assertEquals(nova, r.versao); assertEquals(100, r.percentual)
        assertNull(RegraGecko.parse(org.json.JSONObject("""{"versao":162}""")).versao)
    }

    @Test fun descarregarComOAparelhoParado() {
        fun lida(v: String?) = ConfigRepo.parseConfig("""{"sistemas":{${v?.let { "\"descarregarGecko\":$it" }.orEmpty()}},"apps":[]}""").descarregarGecko
        assertNull(lida(null)); assertNull(lida("false")); assertNull(lida("""{"ativo":false,"minutos":5}"""))
        assertEquals(GeckoParadoConfig(30, false), lida("true"))
        val c = lida("""{"minutos":10,"modo":"motor"}""")!!
        val m = 60_000L
        assertEquals(GeckoParadoConfig.Passo.NADA, c.passo(true, 9 * m, 1, true, true))
        assertEquals(GeckoParadoConfig.Passo.REINICIAR, c.passo(true, 10 * m, 0, true, true))
        assertEquals("sem poder reiniciar, só fecha", GeckoParadoConfig.Passo.FECHAR_PAGINAS, c.passo(true, 10 * m, 1, true, false))
        assertEquals(GeckoParadoConfig.Passo.NADA, c.passo(false, 99 * m, 1, true, true))
        assertEquals("motor parado", GeckoParadoConfig.Passo.NADA, c.passo(true, 99 * m, 0, false, true))
        assertEquals(GeckoParadoConfig.Passo.NADA, GeckoParadoConfig(10).passo(true, 99 * m, 0, true, true))
    }

    @Test fun autotesteConfigENotas() {
        fun lido(v: String?) = ConfigRepo.parseConfig("""{${v?.let { "\"autoteste\":$it," }.orEmpty()}"apps":[]}""").autoteste
        assertEquals(Autoteste.Item.entries, lido(null)!!.itens)
        assertNull(lido("false")); assertNull(lido("""{"ativo":false}"""))
        assertEquals(listOf(Autoteste.Item.WIFI, Autoteste.Item.GPS), lido("""{"itens":["wifi","GPS","nada","wifi"]}""")!!.itens)
        val bom = Autoteste.bateria(80, 2, 30.0); val fraca = Autoteste.bateria(10, 2, 30.0); val quente = Autoteste.bateria(80, 2, 46.0)
        assertEquals(listOf(Autoteste.Nota.BOM, Autoteste.Nota.ATENCAO, Autoteste.Nota.RUIM), listOf(bom, fraca, quente).map { it.nota })
        assertEquals(Autoteste.Nota.ATENCAO, Autoteste.wifi(-80, true).nota)
        assertEquals(Autoteste.Nota.BOM, Autoteste.wifi(-60, false).nota)
        assertEquals("ok (1 itens)", Autoteste.resumo(mapOf(Autoteste.Item.BATERIA to bom)))
        val r = mapOf(Autoteste.Item.WIFI to Autoteste.wifi(-80, true), Autoteste.Item.BATERIA to quente)
        assertTrue(Autoteste.resumo(r), Autoteste.resumo(r).startsWith("bateria falhou"))
        assertEquals("falhou", Autoteste.json(r).getString("resultado"))
    }
}
