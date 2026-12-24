package br.com.hubweb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Variante do app (com ou sem Gecko): chave `atualizacao.app.gecko`, anexo do Release e quando instalar. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AtualizacaoVarianteTest {
    private fun gecko(app: String) = ConfigRepo.parseConfig(
        """{"atualizacao":{"app":{$app}},"apps":[{"nome":"ERP","urlInicial":"https://erp.exemplo.com"}]}""",
    ).atualizacao?.app?.gecko

    private fun nova(versao: String, gecko: Boolean) = NovaVersao(versao, "https://x", "0".repeat(64), null, gecko)

    @Test fun chaveGecko() {
        assertEquals(true, gecko("\"gecko\":true"))
        assertEquals(false, gecko("\"gecko\":false"))
        assertNull(gecko("\"ativo\":true"))
        assertNull(gecko("\"gecko\":\"sim\""))
    }

    @Test fun anexoDaVariante() {
        assertTrue(AppUpdater.daVariante("HubWeb-1.1.0.apk", false))
        assertFalse(AppUpdater.daVariante("HubWeb-1.1.0.apk", true))
        assertTrue(AppUpdater.daVariante("HubWeb-1.1.0-completo.apk", true))
        assertFalse(AppUpdater.daVariante("HubWeb-1.1.0-completo.apk", false))
        // Cópia do padrão, só para os aparelhos da antiga variante sem Gecko.
        assertFalse(AppUpdater.daVariante("HubWeb-1.1.0-semgecko.apk.bin", false))
        assertFalse(AppUpdater.daVariante("HubWeb-1.1.0-semgecko.apk.bin", true))
    }

    @Test fun quandoInstalar() {
        // Versão nova, mesma variante.
        assertTrue(AppUpdater.serve(nova("1.0.30", true), "1.0.29", true, true))
        // Mesma versão, mesma variante: nada a fazer.
        assertFalse(AppUpdater.serve(nova("1.0.29", true), "1.0.29", true, true))
        // Mesma versão, trocando de variante.
        assertTrue(AppUpdater.serve(nova("1.0.29", false), "1.0.29", true, false))
        assertTrue(AppUpdater.serve(nova("1.0.29", true), "1.0.29", false, true))
        // Nunca volta de versão, nem para trocar.
        assertFalse(AppUpdater.serve(nova("1.0.28", false), "1.0.29", true, false))
        // Achada antes de a lista mudar a variante: não vale mais.
        assertFalse(AppUpdater.serve(nova("1.0.30", true), "1.0.29", true, false))
    }

    @Test fun chaveAposAtualizar() {
        fun apos(extra: String) = ConfigRepo.parseConfig(
            """{"telemetria":{"url":"https://x.exemplo.com/t"$extra},"apps":[{"nome":"ERP","urlInicial":"https://erp.exemplo.com"}]}""",
        ).telemetria?.aposAtualizar
        assertEquals(true, apos(""))
        assertEquals(false, apos(",\"aposAtualizar\":false"))
    }

    @Test fun telemetriaEmSegundoPlano() {
        fun ler(bloco: String) = ConfigRepo.parseConfig(
            """{"telemetria":{"url":"https://x.exemplo.com/t"$bloco},"apps":[{"nome":"ERP","urlInicial":"https://erp.exemplo.com"}]}""",
        ).telemetria!!.let { it.segundoPlano to it.segundoPlanoMinutos }
        assertEquals(false to 0, ler(""))
        assertEquals(true to 60, ler(",\"segundoPlano\":{}"))
        assertEquals(false to 0, ler(",\"segundoPlano\":{\"ativo\":false,\"minutos\":30}"))
        assertEquals("o Android não aceita menos de 15", true to 15, ler(",\"segundoPlano\":{\"minutos\":1}"))
        assertEquals("só com a tela apagada", true to 0, ler(",\"segundoPlano\":{\"minutos\":0}"))
    }

    @Test fun instalaSempreAMaisNova() {
        fun alvo(guardada: String, consultada: String?) = AppUpdater.paraInstalar(
            nova(guardada, true), consultada?.let { nova(it, true) }, "1.0.3", true, true,
        )?.versao
        // Saiu a 5 depois de o aparelho ter achado a 4: vai direto para a 5.
        assertEquals("1.0.5", alvo("1.0.4", "1.0.5"))
        // Sem resposta do GitHub: fica com a que já tinha.
        assertEquals("1.0.4", alvo("1.0.4", null))
        // A 4 foi retirada e a mais nova voltou a ser a instalada: não instala nada.
        assertNull(alvo("1.0.4", "1.0.3"))
    }
}
