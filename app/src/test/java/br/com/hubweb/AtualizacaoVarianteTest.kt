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
        assertTrue(AppUpdater.daVariante("HubWeb-1.0.29.apk", true))
        assertFalse(AppUpdater.daVariante("HubWeb-1.0.29.apk", false))
        assertTrue(AppUpdater.daVariante("HubWeb-1.0.29-semgecko.apk.bin", false))
        assertFalse(AppUpdater.daVariante("HubWeb-1.0.29-semgecko.apk.bin", true))
        // As versões até a 1.0.28 pegam o primeiro ".apk": o sem Gecko não pode terminar assim.
        assertFalse(AppUpdater.SUFIXO_SEM_GECKO.endsWith(".apk"))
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
}
