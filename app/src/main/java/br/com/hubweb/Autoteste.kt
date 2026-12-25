package br.com.hubweb

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject

/** Bloco `autoteste`: o que o teste do aparelho confere, em Configurações > Suporte e no comando `autoteste`. */
data class AutotesteConfig(val itens: List<Autoteste.Item> = Autoteste.Item.entries, val evento: Boolean = false) {
    companion object {
        /** null = desligado (`false` ou `ativo: false`); sem o bloco, vale tudo. */
        fun parse(v: Any?): AutotesteConfig? {
            if (v == false) return null
            val o = v as? JSONObject ?: return AutotesteConfig()
            if (!o.isNull("ativo") && !o.optBoolean("ativo", true)) return null
            val itens = o.optJSONArray("itens")?.let { a -> (0 until a.length()).mapNotNull { i -> Autoteste.Item.entries.firstOrNull { it.chave.equals(a.optString(i).trim(), true) } }.distinct() }
            return AutotesteConfig(itens?.takeIf { it.isNotEmpty() } ?: Autoteste.Item.entries, o.optBoolean("evento", false))
        }
    }
}

/** Confere as peças do aparelho. Usar na thread principal; os resultados voltam nela. */
class Autoteste(private val ctx: Context) {
    /** [pergunta]: só a pessoa sabe se funcionou; null = o app confere sozinho. */
    enum class Item(val chave: String, val titulo: String, val pergunta: String? = null) {
        BATERIA("bateria", "Bateria"), WIFI("wifi", "Wi-Fi"), GPS("gps", "GPS"), CAMERA("camera", "Câmera"),
        LANTERNA("lanterna", "Lanterna", "A lanterna acendeu?"), SOM("som", "Som", "Você ouviu o som?"),
        LEITOR("leitor", "Leitor de código", ""), TOQUE("toque", "Toque na tela", "");

        val sozinho: Boolean get() = pergunta == null
    }

    enum class Nota(val chave: String) { BOM("ok"), ATENCAO("atencao"), RUIM("falhou") }

    class Resultado(val nota: Nota, val detalhe: String)

    private val main = Handler(Looper.getMainLooper())
    private fun tem(p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED

    /** Os itens em que o app não precisa de ninguém, um de cada vez. */
    fun sozinho(itens: List<Item>, cada: (Item, Resultado) -> Unit, fim: () -> Unit) {
        val fila = ArrayDeque(itens.filter { it.sozinho })
        fun proximo() {
            val i = fila.removeFirstOrNull() ?: return fim()
            conferir(i) { cada(i, it); proximo() }
        }
        proximo()
    }

    private fun conferir(i: Item, fim: (Resultado) -> Unit) {
        var respondeu = false
        fun uma(r: Resultado) { if (!respondeu) { respondeu = true; fim(r) } }
        runCatching {
            when (i) {
                Item.BATERIA -> uma(medirBateria())
                Item.WIFI -> uma(medirWifi())
                Item.GPS -> medirGps(::uma)
                Item.CAMERA -> abrirCamera(::uma)
                else -> uma(Resultado(Nota.ATENCAO, "precisa de alguém no aparelho"))
            }
        }.onFailure { uma(Resultado(Nota.RUIM, it.message ?: it.javaClass.simpleName)) }
    }

    private fun medirBateria(): Resultado {
        val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return Resultado(Nota.ATENCAO, "o Android não informou")
        val nivel = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) * 100 / i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        return bateria(nivel, i.getIntExtra(BatteryManager.EXTRA_HEALTH, 0), i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0)
    }

    @Suppress("DEPRECATION")
    private fun medirWifi(): Resultado {
        val wm = ctx.applicationContext.getSystemService(WifiManager::class.java)
        if (!wm.isWifiEnabled) return Resultado(Nota.RUIM, "desligado")
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val c = cm.getNetworkCapabilities(cm.activeNetwork)
        if (c?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) != true) return Resultado(Nota.ATENCAO, "ligado, mas sem rede")
        return wifi(wm.connectionInfo?.rssi ?: -127, c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
    }

    @SuppressLint("MissingPermission")
    private fun medirGps(fim: (Resultado) -> Unit) {
        val lm = ctx.getSystemService(LocationManager::class.java)
        if (LocationManager.GPS_PROVIDER !in lm.allProviders) return fim(Resultado(Nota.RUIM, "o aparelho não tem GPS"))
        if (!tem(Manifest.permission.ACCESS_FINE_LOCATION)) return fim(Resultado(Nota.ATENCAO, "falta a permissão de localização precisa"))
        if (!lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) return fim(Resultado(Nota.RUIM, "desligado no Android"))
        val ouvinte = object : LocationListener {
            override fun onLocationChanged(l: Location) { lm.removeUpdates(this); fim(Resultado(Nota.BOM, "posição com ${l.accuracy.toInt()} m de precisão")) }
            // Android 8 a 10 chamam estes também.
            @Deprecated("Deprecated in Java") override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
            override fun onProviderEnabled(p: String) {}
            override fun onProviderDisabled(p: String) {}
        }
        lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 0L, 0f, ouvinte, Looper.getMainLooper())
        main.postDelayed({
            lm.removeUpdates(ouvinte)
            fim(Resultado(Nota.ATENCAO, "sem posição em ${ESPERA_GPS_MS / 1000} s (dentro de um prédio é comum)"))
        }, ESPERA_GPS_MS)
    }

    @SuppressLint("MissingPermission")
    private fun abrirCamera(fim: (Resultado) -> Unit) {
        val cm = ctx.getSystemService(CameraManager::class.java)
        val ids = cm.cameraIdList
        if (ids.isEmpty()) return fim(Resultado(Nota.RUIM, "o aparelho não tem câmera"))
        if (!tem(Manifest.permission.CAMERA)) return fim(Resultado(Nota.ATENCAO, "falta a permissão da câmera"))
        val id = ids.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK } ?: ids[0]
        cm.openCamera(id, object : CameraDevice.StateCallback() {
            override fun onOpened(c: CameraDevice) { c.close(); fim(Resultado(Nota.BOM, "abriu")) }
            override fun onDisconnected(c: CameraDevice) { c.close(); fim(Resultado(Nota.ATENCAO, "em uso por outro app")) }
            override fun onError(c: CameraDevice, erro: Int) { c.close(); fim(Resultado(Nota.RUIM, "não abriu (erro $erro)")) }
        }, main)
        main.postDelayed({ fim(Resultado(Nota.RUIM, "não respondeu")) }, 8_000)
    }

    /** Acende por 2 segundos; o texto diz por que não deu, null = acendeu. */
    fun acender(): String? = runCatching {
        val cm = ctx.getSystemService(CameraManager::class.java)
        val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true } ?: return "o aparelho não tem lanterna"
        cm.setTorchMode(id, true)
        main.postDelayed({ runCatching { cm.setTorchMode(id, false) } }, 2_000)
        null
    }.getOrElse { it.message ?: "não acendeu" }

    fun tocar(): String? = runCatching {
        val am = ctx.getSystemService(AudioManager::class.java)
        if (am.getStreamVolume(AudioManager.STREAM_MUSIC) == 0) return "o volume de mídia está no zero"
        val t = ToneGenerator(AudioManager.STREAM_MUSIC, 100)
        t.startTone(ToneGenerator.TONE_PROP_BEEP2, 800)
        main.postDelayed({ runCatching { t.release() } }, 1_500)
        null
    }.getOrElse { it.message ?: "não tocou" }

    companion object {
        private const val ESPERA_GPS_MS = 20_000L

        /** Com o teste do leitor aberto, os códigos que chegam por intent vêm para cá em vez de irem ao sistema. */
        var leitura: ((String) -> Unit)? = null

        internal fun bateria(nivel: Int, saude: Int, graus: Double): Resultado {
            val t = "$nivel%, ${String.format(java.util.Locale("pt", "BR"), "%.0f", graus)} °C"
            return when {
                saude == BatteryManager.BATTERY_HEALTH_DEAD || saude == BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE || saude == BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE ->
                    Resultado(Nota.RUIM, "$t; o Android diz que ela está com defeito")
                saude == BatteryManager.BATTERY_HEALTH_OVERHEAT || graus >= 45 -> Resultado(Nota.RUIM, "$t; quente demais")
                nivel in 0..15 -> Resultado(Nota.ATENCAO, "$t; carga baixa")
                else -> Resultado(Nota.BOM, t)
            }
        }

        internal fun wifi(dbm: Int, internet: Boolean): Resultado {
            val t = (if (dbm in -126..0) "sinal de $dbm dBm" else "conectado") + if (internet) "" else "; sem internet (normal em rede interna)"
            return Resultado(if (dbm in -126..-76) Nota.ATENCAO else Nota.BOM, if (dbm in -126..-76) "$t, fraco" else t)
        }

        /** Uma linha: "ok (4 itens)" ou o que não ficou bom. */
        fun resumo(r: Map<Item, Resultado>): String {
            val ruins = r.filterValues { it.nota != Nota.BOM }
            return if (ruins.isEmpty()) "${Comandos.OK} (${r.size} itens)" else ruins.entries.sortedByDescending { it.value.nota }.joinToString("; ") { "${it.key.chave} ${if (it.value.nota == Nota.RUIM) "falhou" else "atenção"}: ${it.value.detalhe}" }
        }

        fun json(r: Map<Item, Resultado>): JSONObject = JSONObject().put("resultado", r.values.maxOfOrNull { it.nota }?.chave ?: JSONObject.NULL)
            .put("itens", JSONArray(r.map { (i, x) -> JSONObject().put("item", i.chave).put("resultado", x.nota.chave).put("detalhe", x.detalhe) }))
    }
}
