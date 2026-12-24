package br.com.hubweb

import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * Grupos de sessão (`sessao` no item de `apps`): sistemas com o mesmo nome compartilham cookies e armazenamento;
 * `isolada` é só daquele sistema; sem a chave, o sistema usa o cofre comum a todos. No WebView cada grupo é um perfil
 * (precisa de um WebView com suporte a vários perfis; sem ele, todos ficam no cofre comum); no Gecko, um `contextId`.
 * Os métodos que tocam em perfis só podem ser chamados na thread principal.
 */
object Sessoes {
    private const val ISOLADA = "isolada"
    private var avisado = false

    /** Nome do perfil do sistema, ou null para o cofre comum. */
    fun nome(sessao: String?, id: String): String? = when {
        sessao.isNullOrBlank() -> null
        sessao == ISOLADA -> "hubweb-app-$id"
        else -> "hubweb-grupo-$sessao"
    }

    fun nome(item: AppItem): String? = nome(item.sessao, item.id)

    private fun suportado() = runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE) }.getOrDefault(false)

    private fun perfil(item: AppItem) = perfil(nome(item))

    /** Põe o WebView no perfil do sistema. Tem de ser a primeira coisa feita com ele. */
    fun aplicar(wv: WebView, item: AppItem) {
        val nome = nome(item) ?: return
        if (suportado()) WebViewCompat.setProfile(wv, nome)
        else if (!avisado) {
            avisado = true
            AppLog.historico("sessão separada: o WebView deste aparelho não tem vários perfis; os sistemas compartilham o login")
        }
    }

    private fun perfil(nome: String?) = nome?.takeIf { suportado() }?.let { ProfileStore.getInstance().getOrCreateProfile(it) }

    fun cookiesDe(perfil: String?): CookieManager = perfil(perfil)?.cookieManager ?: CookieManager.getInstance()

    fun armazenamentoDe(perfil: String?): WebStorage = perfil(perfil)?.webStorage ?: WebStorage.getInstance()

    fun cookies(item: AppItem): CookieManager = perfil(item)?.cookieManager ?: CookieManager.getInstance()

    fun armazenamento(item: AppItem): WebStorage = perfil(item)?.webStorage ?: WebStorage.getInstance()

    private fun separados() = if (!suportado()) emptyList() else
        ProfileStore.getInstance().let { loja -> loja.allProfileNames.filter { it.startsWith("hubweb-") }.mapNotNull { loja.getProfile(it) } }

    /** Apaga cookies e armazenamento dos perfis separados (o comum é apagado por quem chama). */
    fun limparSeparados() {
        runCatching {
            separados().forEach {
                it.cookieManager.removeAllCookies(null)
                it.cookieManager.flush()
                it.webStorage.deleteAllData()
            }
        }
    }

    /** Grava no disco os cookies dos perfis separados. */
    fun gravar() {
        runCatching { separados().forEach { it.cookieManager.flush() } }
    }
}
