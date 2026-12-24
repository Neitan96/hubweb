package br.com.hubweb

import android.app.Application
import android.content.Context

/** Roda em todos os processos do app, inclusive os que o Gecko abre: é aqui que cada um sabe onde o Gecko está. */
class HubWebApp : Application() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        VigiaApp.processo()
        if (BuildConfig.GECKO_SEPARADO) GeckoExterno.pasta = GeckoPacote.pasta(base).takeIf { GeckoPacote.completo(it) }
    }
}
