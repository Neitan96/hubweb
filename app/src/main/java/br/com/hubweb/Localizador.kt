package br.com.hubweb

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import org.json.JSONObject

/** Uma posição; [em] é do relógio que não para (`elapsedRealtime`), em ms. */
class Leitura(val latitude: Double, val longitude: Double, val precisaoM: Float, val em: Long, val provedor: String)

/**
 * A posição do aparelho para quem o procura pelo painel. O GPS só fica ligado enquanto alguém consulta: cada pedido
 * renova o prazo. Usar na thread principal.
 */
class Localizador(private val ctx: Context) {
    private val lm = ctx.getSystemService(LocationManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var melhor: Leitura? = null
    val ultima: Leitura? get() = melhor
    private var ligado = false

    // Nos Androids antigos a interface não tem corpo padrão: sem estes métodos, o app fecharia.
    private val ouvinte = object : LocationListener {
        override fun onLocationChanged(location: Location) = considerar(location)
        @Deprecated("Deprecated in Java") override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }
    private val desligar = Runnable { lm.removeUpdates(ouvinte); ligado = false }

    private fun considerar(l: Location) {
        val nova = Leitura(l.latitude, l.longitude, if (l.hasAccuracy()) l.accuracy else 1_000f, l.elapsedRealtimeNanos / 1_000_000, l.provider.orEmpty())
        melhor = escolher(melhor, nova)
    }

    fun consultar(): JSONObject {
        val permissao = when {
            tem(Manifest.permission.ACCESS_FINE_LOCATION) -> "precisa"
            tem(Manifest.permission.ACCESS_COARSE_LOCATION) -> "aproximada"
            else -> "nao"
        }
        if (permissao != "nao") ligar()
        return JSONObject().put("permissao", permissao).put("localizacaoLigada", LocationManagerCompat.isLocationEnabled(lm))
            .put("posicao", melhor?.json(SystemClock.elapsedRealtime()) ?: JSONObject.NULL)
    }

    private fun tem(p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission") // consultar() confere antes
    private fun ligar() {
        main.removeCallbacks(desligar)
        main.postDelayed(desligar, PRAZO_MS)
        if (ligado) return
        val provedores = listOfNotNull(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.FUSED_PROVIDER.takeIf { Build.VERSION.SDK_INT >= 31 })
        for (p in provedores) runCatching {
            lm.getLastKnownLocation(p)?.let(::considerar)
            // Pede mesmo com o provedor desligado: passa a valer quando alguém ligar.
            lm.requestLocationUpdates(p, 1_000L, 0f, ouvinte, Looper.getMainLooper())
            ligado = true
        }
    }

    companion object {
        private const val PRAZO_MS = 45_000L

        /** A mais nova, a não ser que seja bem pior do que uma ainda recente (a rede erra por dezenas de metros). */
        internal fun escolher(atual: Leitura?, nova: Leitura): Leitura = when {
            atual == null -> nova
            nova.em < atual.em -> if (atual.em - nova.em < 10_000 && nova.precisaoM < atual.precisaoM / 2) nova else atual
            nova.precisaoM > atual.precisaoM * 1.5f && nova.em - atual.em < 20_000 -> atual
            else -> nova
        }

        internal fun Leitura.json(agora: Long): JSONObject = JSONObject().put("latitude", latitude).put("longitude", longitude)
            .put("precisaoM", Math.round(precisaoM)).put("idadeSegundos", ((agora - em) / 1000).coerceAtLeast(0)).put("provedor", provedor)
    }
}
