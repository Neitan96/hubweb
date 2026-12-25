package br.com.hubweb

import android.app.Application
import android.content.Context

/** Roda em todos os processos do app, inclusive os que o Gecko abre: é aqui que cada um sabe onde o Gecko está. */
class HubWebApp : Application() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        VigiaApp.processo()
        if (BuildConfig.GECKO_SEPARADO) {
            // Só o processo principal troca de versão: os que o Gecko abre precisam usar a mesma que ele.
            if (principal(base)) GeckoPacote.comecar(base)
            GeckoExterno.pasta = GeckoPacote.pasta(base).takeIf { GeckoPacote.completo(it) }
        }
    }

    private fun principal(base: Context) =
        runCatching { java.io.File("/proc/self/cmdline").readText().substringBefore('\u0000').trim() }.getOrNull() == base.packageName
}
