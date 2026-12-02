package br.com.hubweb

import androidx.compose.runtime.Composable

/**
 * Substituto vazio do motor GeckoView: esta build do HubWeb não o inclui (é a build compilada com -PsemGecko).
 * Os itens com "motor": "gecko" abrem no WebView normal.
 */
object MotorGecko {
    const val disponivel = false
    var tracker: UserTracker? = null
    var activity: MainActivity? = null

    @Composable
    fun Popup(
        item: AppItem, urlInicial: String, onClose: () -> Unit,
        onScan: (() -> Unit)? = null, onUser: (() -> Unit)? = null,
    ) {
    }

    @Composable
    fun Tela(
        item: AppItem, urlInicial: String, onLauncher: () -> Unit,
        onScan: (() -> Unit)? = null, onUser: (() -> Unit)? = null, onAuto: AutoBotao? = null,
    ) {
    }

    /** Volta uma página; false se não houver para onde voltar (aí o app fecha o sistema). */
    fun voltar(): Boolean = false

    fun recarregar(url: String?): Boolean = false

    fun digitar(texto: String): Boolean = false

    fun digitarComSufixo(texto: String, sufixo: String): Boolean = false

    fun limparDados() {}

    fun limparSistema(item: AppItem) {}
}
