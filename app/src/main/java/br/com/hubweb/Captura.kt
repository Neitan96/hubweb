package br.com.hubweb

import android.app.Activity
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy

/** Foto da tela do app (nunca de outros apps, nem das janelas por cima dela). Chamar na thread principal. */
object Captura {
    fun tirar(a: Activity, noGecko: Boolean, pronto: (Bitmap?, String?) -> Unit) {
        // O Gecko desenha numa superfície à parte, que não entra na foto da janela.
        if (noGecko && MotorGecko.capturar { b -> pronto(b, if (b == null) "O motor Gecko não entregou a imagem." else null) }) return
        val v = a.window.decorView
        if (v.width <= 0 || v.height <= 0) return pronto(null, "O app não está na tela.")
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        PixelCopy.request(a.window, b, { r -> if (r == PixelCopy.SUCCESS) pronto(b, null) else pronto(null, "O Android não entregou a imagem ($r).") }, Handler(Looper.getMainLooper()))
    }
}
