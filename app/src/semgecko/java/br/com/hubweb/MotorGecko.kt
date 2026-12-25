package br.com.hubweb

import androidx.compose.runtime.Composable

/**
 * Substituto vazio do motor GeckoView: esta build do HubWeb não o inclui (é a build compilada com -PsemGecko).
 * Os itens com "motor": "gecko" abrem no WebView normal.
 */
object MotorGecko {
    const val disponivel = false
    const val iniciado = false
    var tracker: Variaveis? = null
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

    fun capturar(pronto: (android.graphics.Bitmap?) -> Unit): Boolean = false

    fun endereco(): String? = null

    fun recarregar(url: String?): Boolean = false

    fun digitar(texto: String): Boolean = false

    fun digitarComSufixo(texto: String, sufixo: String): Boolean = false

    fun limparDados() {}

    fun aquecer(ctx: android.content.Context) {}

    fun limparCache() {}

    const val paginas = 0

    fun fecharPaginas() {}

    fun acessibilidade(item: AppItem) {}

    fun limparHost(host: String): Boolean = true

    fun descartarInjetados() {}

    fun limparSistema(item: AppItem) {}
}
