package br.com.hubweb

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.MotionEvent
import android.webkit.JavascriptInterface
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.math.sqrt

/**
 * Registra cada período de uso (bloco `uso` da lista): abre um registro quando algo vai para a tela, grava o andamento no
 * aparelho a cada batimento, encerra na troca e envia ao servidor. Nunca guarda o que é digitado, só que houve digitação.
 * Tudo roda na thread principal.
 */
class RegistroUso(
    ctx: Context,
    private val config: () -> UsoConfig?,
    private val itemConfig: (String) -> UsoItem,
    /** Usuário detectado no sistema e colaborador identificado, agora. */
    private val quem: (Janela) -> Pair<String?, JSONObject?>,
    /** Envia o lote; chama `onDone(null)` se o servidor recebeu, ou `onDone(erro)`. */
    private val enviar: (UsoConfig, JSONArray, (String?) -> Unit) -> Unit,
) {
    private val diario = UsoDiario(ctx.filesDir)
    private val handler = Handler(Looper.getMainLooper())
    private val power = ctx.getSystemService(PowerManager::class.java)
    private val sensores = ctx.getSystemService(SensorManager::class.java)
    private val acelerometro: Sensor? = sensores?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private var sessao: Sessao? = null
    private var visivel = false
    /** App do aparelho aberto pelo hub: o período continua com o HubWeb fora da tela. */
    private var externo: Janela? = null
    private var externoPreparado: Janela? = null
    /** A próxima saída é uma tela auxiliar do próprio sistema (leitor, seletor de arquivo): o período continua. */
    private var segurando = false

    private var ultimaInteracao: Long? = null
    private var ultimoMovimento: Long? = null
    private var ultimoToque = 0L
    private var ultimaRolagem = 0L
    private var ultimoBatimento = 0L
    private var ultimaTentativa = 0L
    /** Depois de uma falha: um atraso sorteado a mais, para a frota não tentar toda junta. */
    private var atraso = 0L
    private var enviando = false
    private var ultimoEnvioEm = 0L
    private var erro: String? = null
    private var escutando = false

    init {
        diario.recuperar() // o app foi encerrado com um período em andamento
    }

    private fun agoraT() = SystemClock.elapsedRealtime()

    // ------------------------------------------------------------ janelas

    /** O que está na tela mudou (ou o app voltou a aparecer). */
    fun janela(j: Janela) {
        if (!visivel) return
        trocar(permitida(j), "trocou")
    }

    fun voltou(j: Janela) {
        visivel = true
        segurando = false
        if (externo != null) {
            externo = null
            encerrar("voltou")
        }
        externoPreparado = null
        trocar(permitida(j), "trocou")
        handler.postDelayed({ enviarPendentes(forcar = true) }, 3_000) // ao abrir o app, manda o que ficou
    }

    fun saiu() {
        visivel = false
        val app = externoPreparado
        externoPreparado = null
        if (app != null && power?.isInteractive != false) {
            externo = app
            trocar(permitida(app), "trocou")
            return
        }
        if (segurando && power?.isInteractive != false) {
            sessao?.let { gravar(it) }
            return
        }
        encerrar(if (power?.isInteractive == false) "tela_apagada" else "saiu_do_app")
    }

    /** Vai abrir um app do aparelho. */
    fun prepararExterno(nome: String, pacote: String) {
        externoPreparado = Janela("app", nome, pacote)
    }

    fun cancelarExterno() {
        externoPreparado = null
    }

    /** Vai abrir o leitor de código ou o seletor de arquivos: não encerra o período. */
    fun segurar() {
        segurando = true
    }

    private fun permitida(j: Janela): Janela? {
        val c = config()?.takeIf { it.ativo } ?: return null
        if (j.tipo == "hub" && !c.hub) return null
        if (j.sistema != null && !itemConfig(j.sistema).ativo) return null
        return j
    }

    private fun trocar(j: Janela?, motivo: String) {
        val atual = sessao
        if (atual != null && atual.janela == j) return
        encerrar(motivo)
        if (j != null) abrir(j)
    }

    private fun abrir(j: Janela) {
        val c = config() ?: return
        val item = j.sistema?.let(itemConfig) ?: UsoItem()
        val medeMovimento = c.movimento && item.movimento != false && acelerometro != null && j.tipo != "app"
        val t = agoraT()
        val (usuario, colaborador) = quem(j)
        sessao = Sessao(
            id = UUID.randomUUID().toString().replace("-", ""),
            janela = j,
            inicio = Relogio.agora(),
            inicioT = t,
            ociosoMs = (item.ociosoSegundos ?: c.ociosoSegundos) * 1000L,
            paradoMs = c.paradoSegundos * 1000L,
            medeInteracao = j.tipo != "app",
            medeMovimento = medeMovimento,
            ultimaInteracao = ultimaInteracao,
            ultimoMovimento = ultimoMovimento ?: t, // até se provar o contrário, não está parado
            usuario = usuario,
            colaborador = colaborador,
        ).also { gravar(it) }
        ouvirMovimento(medeMovimento)
        ultimoBatimento = t
        handler.removeCallbacks(batimento)
        handler.postDelayed(batimento, c.batimentoSegundos * 1000L)
    }

    private fun gravar(s: Sessao) {
        s.avancar(agoraT())
        runCatching { diario.gravarAberto(s.json(true, null, DeviceStats::iso)) }
    }

    private fun encerrar(motivo: String, ate: Long = agoraT()) {
        val s = sessao ?: return
        sessao = null
        s.avancar(ate)
        // Menos de 1 s é só passagem (troca de tela em cadeia): não vira registro.
        runCatching { if (s.duracaoMs >= 1000) diario.fechar(s.json(false, motivo, DeviceStats::iso)) else diario.descartarAberto() }
        ouvirMovimento(false)
    }

    private val batimento = object : Runnable {
        override fun run() {
            val c = config()?.takeIf { it.ativo }
            if (c == null) { // a lista desligou o registro
                encerrar("desligado")
                return
            }
            val t = agoraT()
            val passo = c.batimentoSegundos * 1000L
            // O aparelho dormiu entre dois batimentos: o período acaba no último, sem contar o sono.
            val dormiu = ultimoBatimento > 0 && t - ultimoBatimento > passo * 3 + 5_000
            val apagada = power?.isInteractive == false
            val s = sessao
            if (s != null && (dormiu || apagada)) {
                encerrar(if (apagada) "tela_apagada" else "suspenso", if (dormiu) ultimoBatimento else t)
            } else if (s != null) {
                val (usuario, colaborador) = quem(s.janela)
                if (usuario != s.usuario || colaborador?.optString("codigo") != s.colaborador?.optString("codigo")) {
                    val j = s.janela
                    encerrar("trocou_usuario")
                    abrir(j)
                    return // abrir() já agendou o próximo batimento
                }
                gravar(s)
            } else if (externo != null && !apagada) {
                permitida(externo!!)?.let { abrir(it); return }
            }
            ultimoBatimento = t
            enviarPendentes(forcar = false)
            if (sessao != null || externo != null) handler.postDelayed(this, passo)
        }
    }

    // ------------------------------------------------------------ interação e movimento

    fun toque(ev: MotionEvent) {
        val t = agoraT()
        when (ev.actionMasked) {
            // O mesmo toque pode chegar pela tela e pela página: conta uma vez só.
            MotionEvent.ACTION_DOWN -> if (t - ultimoToque > 80) {
                ultimoToque = t
                interacao("toque")
            }
            MotionEvent.ACTION_MOVE -> if (t - ultimaRolagem > 1_000) {
                ultimaRolagem = t
                interacao("rolagem")
            }
        }
    }

    fun interacao(tipo: String, n: Int = 1) {
        val t = agoraT()
        ultimaInteracao = t
        sessao?.interacao(t, tipo, n)
    }

    private val ouvinte = object : SensorEventListener {
        private var antes: FloatArray? = null

        override fun onSensorChanged(e: SensorEvent) {
            val a = antes
            antes = e.values.copyOf(3)
            if (a == null) return
            val dx = e.values[0] - a[0]
            val dy = e.values[1] - a[1]
            val dz = e.values[2] - a[2]
            if (sqrt(dx * dx + dy * dy + dz * dz) < LIMIAR_MOVIMENTO) return
            val t = agoraT()
            if (t - (ultimoMovimento ?: 0L) < 1_000) return
            ultimoMovimento = t
            sessao?.movimento(t)
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    private fun ouvirMovimento(ligar: Boolean) {
        if (ligar == escutando) return
        escutando = ligar
        if (ligar) sensores?.registerListener(ouvinte, acelerometro, SensorManager.SENSOR_DELAY_NORMAL, handler)
        else sensores?.unregisterListener(ouvinte)
    }

    // ------------------------------------------------------------ envio

    private fun enviarPendentes(forcar: Boolean) {
        val c = config()?.takeIf { it.ativo } ?: return
        val t = agoraT()
        if (enviando) return
        if (ultimaTentativa != 0L && t - ultimaTentativa < (if (forcar) 15_000L else c.envioSegundos * 1000L) + atraso) return
        diario.podar(Relogio.agora() - c.retencaoDias * 86_400_000L)
        val fechados = diario.pendentes(LOTE)
        val lote = JSONArray()
        fechados.forEach { lote.put(JSONObject(it.toString()).apply { remove("inicioMs") }) }
        // O período em andamento vai junto, com o tempo até agora; o servidor o atualiza pelo mesmo id.
        sessao?.let { s ->
            s.avancar(t)
            lote.put(s.json(true, null, DeviceStats::iso).apply { remove("inicioMs") })
        }
        if (lote.length() == 0) return
        ultimaTentativa = t
        enviando = true
        enviar(c, lote) { falha ->
            enviando = false
            erro = falha
            atraso = if (falha != null) Reenvio.espalhar(c.envioSegundos * 1000L) - c.envioSegundos * 1000L else 0L
            if (falha != null) return@enviar
            ultimoEnvioEm = Relogio.agora()
            diario.confirmar(fechados.map { it.optString("id") }.toSet())
            if (fechados.size == LOTE) { // ainda há mais na fila
                ultimaTentativa = 0L
                enviarPendentes(forcar = true)
            }
        }
    }

    /** Estado para a telemetria (bloco `registroUso`). */
    fun estadoJson(): JSONObject = JSONObject()
        .put("ativo", config()?.ativo == true)
        .put("pendentes", diario.quantos())
        .put("ultimoEnvioEm", if (ultimoEnvioEm > 0) DeviceStats.iso(ultimoEnvioEm) else JSONObject.NULL)
        .put("erro", erro ?: JSONObject.NULL)

    /** Remoção do aparelho: apaga o que está guardado. */
    fun apagar() {
        handler.removeCallbacks(batimento)
        visivel = false
        sessao = null
        externo = null
        ouvirMovimento(false)
        diario.apagar()
    }

    companion object {
        private const val LOTE = 500
        /** Variação entre duas leituras do acelerômetro (m/s²) que conta como movimento; parado, o ruído fica bem abaixo. */
        private const val LIMIAR_MOVIMENTO = 0.35f

        /** O registro da tela aberta, para os pontos que não passam pela Activity (popup, Gecko, página). */
        var atual: RegistroUso? = null

        /** Avisa, na própria página, que houve digitação (o teclado da tela não passa pelo app). Só a quantidade. */
        const val ENTRADA_JS = """(function(){if(window.__hwUso)return;window.__hwUso=true;var n=0,t=null;
document.addEventListener('input',function(e){if(!e.isTrusted)return;n++;if(t)return;
t=setTimeout(function(){t=null;var q=n;n=0;try{if(window.HubWebUso)window.HubWebUso.digitou(q);}catch(x){}},1000);},true);})();"""
    }

    /** Ponte da página: só recebe a quantidade de alterações em campos, nunca o conteúdo. */
    class Ponte(private val main: Handler) {
        @JavascriptInterface
        fun digitou(n: Int) {
            main.post { atual?.interacao("digitacao", n.coerceIn(1, 1000)) }
        }
    }
}
