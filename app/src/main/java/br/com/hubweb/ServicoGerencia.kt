package br.com.hubweb

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * Mantém o app e a rede acordados com a tela apagada, para o painel ainda alcançar o aparelho
 * (`gerencia.localizar.telaApagada`). O atendimento continua no processo; aqui só fica o que impede o Android de dormir.
 *
 * Fora do horário ou com a bateria baixa ([RegrasTelaApagada]), o serviço continua, mas solta o que segura e o aparelho
 * dorme. Ele não pode parar e voltar depois: com o app fora da tela, o Android não deixa começar um serviço destes.
 */
class ServicoGerencia : Service() {
    private var cpu: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null

    /** O despertador marcado (ms do relógio do aparelho). */
    private var marcado: Long? = null

    private val mudancas = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) = avaliar()
    }

    override fun onCreate() {
        super.onCreate()
        instancia = this
        ContextCompat.registerReceiver(this, mudancas, IntentFilter(Intent.ACTION_BATTERY_CHANGED).apply {
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val tipo = tipoAgora(this)
        try {
            ServiceCompat.startForeground(this, AVISO, notificacao(), tipo)
        } catch (e: Exception) { // o Android recusa se o app não estiver na tela
            recusadoEm = SystemClock.elapsedRealtime()
            AppLog.historico("gerência → não ficou ativa com a tela apagada: ${e.message ?: e.javaClass.simpleName}")
            stopSelf()
            return START_NOT_STICKY
        }
        tipoEmUso = tipo
        avaliar()
        // Sem a tela do app não há quem atenda: se o Android encerrar o processo, não adianta voltar só o serviço.
        return START_NOT_STICKY
    }

    @SuppressLint("WakelockTimeout") // fica enquanto a lista pedir; é o que o recurso promete
    private fun segurar() {
        if (cpu == null) cpu = runCatching {
            getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "hubweb:gerencia").apply { setReferenceCounted(false); acquire() }
        }.getOrNull()
        @Suppress("DEPRECATION")
        if (wifi == null) wifi = runCatching {
            applicationContext.getSystemService(WifiManager::class.java).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "hubweb:gerencia").apply { setReferenceCounted(false); acquire() }
        }.getOrNull()
    }

    private fun soltar() {
        runCatching { cpu?.release() }
        runCatching { wifi?.release() }
        cpu = null
        wifi = null
    }

    /** Segura ou solta conforme a hora, o carregador e a bateria de agora, e marca a próxima mudança de horário. */
    private fun avaliar() {
        if (tipoEmUso == null) return // ainda não começou, ou foi recusado
        val b = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val escala = b?.getIntExtra(BatteryManager.EXTRA_SCALE, 100)?.takeIf { it > 0 } ?: 100
        val nivel = b?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)?.takeIf { it >= 0 }?.let { it * 100 / escala }
        val nova = regras.estado(Relogio.agora(), nivel, (b?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0)
        if (nova == Vigilia.ATIVA) segurar() else soltar()
        marcar()
        if (nova == estado) return
        val primeira = estado == null
        estado = nova
        runCatching { getSystemService(NotificationManager::class.java).notify(AVISO, notificacao()) }
        if (!primeira || nova != Vigilia.ATIVA) AppLog.historico("gerência com a tela apagada → " + when (nova) {
            Vigilia.ATIVA -> "ativa"
            Vigilia.HORARIO -> "em espera, fora do horário"
            Vigilia.BATERIA -> "em espera, bateria em $nivel%"
        })
        aoMudar?.invoke()
    }

    /** O despertador do Android toca mesmo com o aparelho dormindo. O horário é o do servidor, se o app já o conhece. */
    private fun marcar() {
        val agora = System.currentTimeMillis()
        val proxima = regras.proximaMudanca(Relogio.agora())
        val quando = when {
            regras.horarios.isEmpty() -> null
            proxima != null -> proxima - Relogio.desvioMs
            else -> marcado?.takeIf { it > agora } ?: (agora + 7 * 86_400_000L) // nada muda tão cedo: olha de novo depois
        }
        val antes = marcado
        // O desvio do relógio varia alguns milissegundos a cada conta: não remarca por isso.
        if (quando == antes || quando != null && antes != null && kotlin.math.abs(antes - quando) < 2_000) return
        val alarme = getSystemService(AlarmManager::class.java)
        alarme.cancel(despertador())
        marcado = quando
        if (quando == null) return
        val exato = Build.VERSION.SDK_INT < 31 || alarme.canScheduleExactAlarms()
        runCatching {
            if (exato) alarme.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, quando + 300, despertador())
            else alarme.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, quando + 300, despertador())
        }.onFailure { AppLog.historico("gerência com a tela apagada → o horário não foi marcado: ${it.message ?: it.javaClass.simpleName}") }
    }

    private fun despertador() = PendingIntent.getBroadcast(this, 0, Intent(this, DespertadorGerencia::class.java), PendingIntent.FLAG_IMMUTABLE)

    override fun onDestroy() {
        runCatching { unregisterReceiver(mudancas) }
        runCatching { getSystemService(AlarmManager::class.java).cancel(despertador()) }
        soltar()
        if (instancia === this) instancia = null
        estado = null
        tipoEmUso = null
        super.onDestroy()
    }

    private fun notificacao(): Notification {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CANAL, "Gerência com a tela apagada", NotificationManager.IMPORTANCE_LOW))
        val abrir = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val (titulo, texto) = when (estado) {
            Vigilia.HORARIO -> "Gerência em espera" to "Fora do horário de localizar com a tela apagada."
            Vigilia.BATERIA -> "Gerência em espera" to "Bateria baixa: coloque no carregador."
            else -> "Gerência ativa" to "A administração consegue localizar este aparelho."
        }
        return NotificationCompat.Builder(this, CANAL).setSmallIcon(R.drawable.ic_gerencia).setContentTitle(titulo)
            .setContentText(texto).setContentIntent(abrir).setOngoing(true).setSilent(true).build()
    }

    companion object {
        private const val AVISO = 41
        private const val CANAL = "gerencia"
        @Volatile private var tipoEmUso: Int? = null
        @Volatile private var recusadoEm = 0L
        @SuppressLint("StaticFieldLeak") // vive só enquanto o serviço vive
        private var instancia: ServicoGerencia? = null
        private var regras = RegrasTelaApagada.parse(null)
        /** null = o serviço não está rodando. */
        @Volatile var estado: Vigilia? = null; private set
        /** Chamado na thread principal quando [estado] muda. */
        var aoMudar: (() -> Unit)? = null
        val ativo get() = tipoEmUso != null
        /** O painel alcança o aparelho com a tela apagada agora. */
        val acordado get() = estado == Vigilia.ATIVA

        /** Quando o horário volta a valer ("2026-12-31T07:00"); null se não é por horário que está em espera. */
        fun volta(): String? = if (estado != Vigilia.HORARIO) null else regras.proximaMudanca(Relogio.agora())
            ?.let { java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm", java.util.Locale.US).format(java.util.Date(it)) }

        /** Confere de novo, sem começar o serviço. */
        fun conferir(novas: RegrasTelaApagada = regras) { regras = novas; instancia?.avaliar() }

        internal fun despertou() { instancia?.let { it.marcado = null; it.avaliar() } }

        /** O tipo "localização" (GPS com a tela apagada) só pode ser usado com a permissão já dada. */
        private fun tipoAgora(ctx: Context): Int {
            val local = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                .any { ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }
            return (if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0) or
                (if (local && Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0)
        }

        /** Chamar com o app na tela: fora dela o Android não deixa começar. */
        fun ligar(ctx: Context, novas: RegrasTelaApagada) {
            conferir(novas)
            if (tipoEmUso == tipoAgora(ctx)) return
            if (recusadoEm > 0 && SystemClock.elapsedRealtime() - recusadoEm < 600_000) return // não insiste a cada conferência
            runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, ServicoGerencia::class.java)) }
                .onFailure { recusadoEm = SystemClock.elapsedRealtime(); AppLog.historico("gerência → não ficou ativa com a tela apagada: ${it.message ?: it.javaClass.simpleName}") }
        }

        fun desligar(ctx: Context) { if (ativo) ctx.stopService(Intent(ctx, ServicoGerencia::class.java)) }
    }
}

/** O horário de `telaApagadaHorarios` começou ou acabou. */
class DespertadorGerencia : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) = ServicoGerencia.despertou()
}
