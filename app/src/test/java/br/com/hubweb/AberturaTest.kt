package br.com.hubweb

import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** Abre a tela principal de verdade: pega erro de ordem no `onCreate` e confere a gerência com as peças do app. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AberturaTest {
    private fun pedir(porta: Int, metodo: String, rota: String, corpo: String?, sessao: String?): Pair<Int, JSONObject> {
        var r: Pair<Int, JSONObject>? = null
        var erro: Throwable? = null
        val t = Thread {
            try {
                val c = URL("http://127.0.0.1:$porta/api/v1/$rota").openConnection() as HttpURLConnection
                c.requestMethod = metodo
                c.connectTimeout = 5_000
                c.readTimeout = 20_000
                sessao?.let { c.setRequestProperty("X-Sessao", it) }
                if (corpo != null) { c.doOutput = true; c.outputStream.use { it.write(corpo.toByteArray()) } }
                val s = c.responseCode
                r = s to JSONObject((if (s < 400) c.inputStream else c.errorStream).bufferedReader().readText())
            } catch (e: Throwable) { erro = e }
        }.apply { start() }
        while (t.isAlive) { ShadowLooper.idleMainLooper(); Thread.sleep(5) } // a API espera a thread principal
        erro?.let { throw it }
        return r!!
    }

    @Test fun abre_eAGerenciaResponde() {
        val porta = java.net.ServerSocket(0).use { it.localPort }
        val prefs = Prefs(RuntimeEnvironment.getApplication())
        prefs.permsAsked = true
        val lista = """{"aparelho":{"grupo":"doca"},"gerencia":{"porta":$porta,"https":false,"usuarios":[{"usuario":"ana","senhaSha256":"${sha256Hex("abc")}","perfil":"administrador"}]},
            "apps":[{"nome":"ERP","urlInicial":"https://erp.exemplo.com/"}]}"""
        ConfigRepo(RuntimeEnvironment.getApplication(), prefs).let { assertEquals(null, it.salvarLocal(lista)) }
        val c = Robolectric.buildActivity(MainActivity::class.java).create()
        try {
            fun p(metodo: String, rota: String, corpo: String? = null, s: String? = null) = pedir(porta, metodo, rota, corpo, s)
            val sessao = p("POST", "entrar", """{"usuario":"ana","senha":"abc"}""").second.getString("sessao")
            val estado = p("GET", "estado", s = sessao)
            assertEquals(estado.second.toString(), 200, estado.first)
            assertEquals("doca", estado.second.getJSONObject("aparelho").getString("grupo"))
            assertEquals("ERP", estado.second.getJSONArray("sistemas").getString(0))
            assertTrue(estado.second.getJSONObject("app").has("permissoes"))
            for (rota in listOf("uso", "historico", "variaveis", "configuracao", "versoes", "rotinas", "documentos", "midias", "tokens", "auditoria", "comandos")) {
                val r = p("GET", rota, s = sessao)
                assertEquals("$rota ${r.second}", 200, r.first)
            }
            val cmd = """{"id":"m1","tipo":"mensagem","texto":"oi"}"""
            assertEquals("aguardando leitura", p("POST", "comandos", cmd, sessao).second.getJSONArray("resultados").getJSONObject(0).getString("resultado"))
            assertTrue(p("POST", "comandos", cmd, sessao).second.getJSONArray("resultados").getJSONObject(0).getBoolean("repetido"))
            assertEquals("ignorado", p("POST", "comandos", """{"tipo":"voltarAoHub","alvo":"grupo:outro"}""", sessao).second.getJSONArray("resultados").getJSONObject(0).getString("estado"))
            assertEquals(422, p("POST", "configuracao/aplicar", """{"texto":"{quebrado"}""", sessao).first)
            assertEquals(200, p("POST", "configuracao/aplicar", JSONObject().put("texto", lista.replace("ERP", "WMS")).toString(), sessao).first)
            assertEquals("WMS", p("GET", "estado", s = sessao).second.getJSONArray("sistemas").getString(0))
            // Trocar o servidor da lista não leva o token junto.
            Prefs(RuntimeEnvironment.getApplication()).apply { configUrl = "https://a.exemplo.com/l"; token = "segredo" }
            assertEquals(200, p("POST", "configuracao/fonte", """{"url":"https://b.exemplo.com/l"}""", sessao).first)
            assertEquals("", Prefs(RuntimeEnvironment.getApplication()).token)
            assertEquals(422, p("PUT", "app", "não é um apk", sessao).first)
            assertEquals(422, p("PUT", "midias/x.png", "não é imagem", sessao).first)
        } finally {
            c.destroy()
        }
    }
}
