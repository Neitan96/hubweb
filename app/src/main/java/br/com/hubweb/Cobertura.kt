package br.com.hubweb

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.math.abs
import org.json.JSONArray
import org.json.JSONObject

/** Bloco `monitoramento.cobertura`: anota onde o Wi-Fi cai ou fica fraco. Sem o bloco, nada é medido nem guardado. */
data class CoberturaConfig(
    /** Abaixo disto o sinal conta como falha, em dBm. */
    val sinalMinimoDbm: Int = -80,
    /** A falha (e a volta) só conta depois de durar isto: a troca de antena leva um ou dois segundos. */
    val confirmarSegundos: Int = 5,
    /** Quantos pontos esperam no aparelho; cheio, os mais antigos saem. */
    val maximoPontos: Int = 500,
    val destino: Destino = Destino.AUTO,
    /** Endpoint próprio (https); null = o da telemetria. */
    val url: String? = null,
    val token: String? = null,
) {
    enum class Destino(val chave: String) {
        /** `url`, se houver; senão o servidor do painel, se a lista o usa; senão a telemetria. */
        AUTO("auto"), SERVIDOR("servidor"), TELEMETRIA("telemetria")
    }

    companion object {
        fun parse(o: JSONObject?): CoberturaConfig? {
            if (o == null || !o.isNull("ativo") && !o.optBoolean("ativo", true)) return null
            fun str(k: String) = if (o.isNull(k)) null else o.optString(k).trim().ifEmpty { null }
            return CoberturaConfig(
                o.optInt("sinalMinimoDbm", -80).coerceIn(-100, -40), o.optInt("confirmarSegundos", 5).coerceIn(0, 120),
                o.optInt("maximoPontos", 500).coerceIn(10, 5_000),
                Destino.entries.firstOrNull { it.chave.equals(str("destino"), true) } ?: Destino.AUTO,
                str("url")?.takeIf { it.startsWith("https://", true) }, str("token"),
            )
        }
    }
}

/** O Wi-Fi num instante; [dbm] null = o Android não informou. */
class SinalWifi(val ligado: Boolean, val conectado: Boolean, val dbm: Int? = null, val rede: String? = null)

/**
 * Decide quando a cobertura falhou e quando voltou. Só vale depois de o aparelho ter estado no Wi-Fi: um que usa só dados
 * móveis não gera nada, nem quem desliga o Wi-Fi à mão. Sem Android aqui: os testes contam o tempo.
 */
class DetectorCobertura(private val limite: Int, private val confirmarMs: Long) {
    enum class Passo { NADA, SUSPEITA, FALHOU, PIOROU, VOLTOU }

    private var teveWifi = false
    private var ruimDesde = -1L
    private var bomDesde = -1L
    var falhando = false; private set
    var semRede = false; private set
    var piorDbm: Int? = null; private set
    /** A última rede em que estava antes de falhar. */
    var rede: String? = null; private set
    var inicio = 0L; private set
    /** Quando o sinal voltou, no passo [Passo.VOLTOU]. */
    var fim = 0L; private set

    fun ler(s: SinalWifi, agora: Long): Passo {
        if (!s.ligado) {
            teveWifi = false; ruimDesde = -1
            return if (falhando) voltar(agora) else Passo.NADA
        }
        if (s.conectado) teveWifi = true
        if (!teveWifi) return Passo.NADA
        // Para voltar, o sinal precisa passar um pouco do limite: bem em cima dele, ficaria indo e voltando.
        val ruim = !s.conectado || s.dbm != null && s.dbm < limite + if (falhando) FOLGA_DB else 0
        if (!ruim) {
            ruimDesde = -1
            if (s.rede != null) rede = s.rede
            if (!falhando) return Passo.NADA
            if (bomDesde < 0) bomDesde = agora
            return if (agora - bomDesde >= confirmarMs) voltar(bomDesde) else Passo.NADA
        }
        bomDesde = -1
        val novo = ruimDesde < 0 && !falhando
        if (novo) { ruimDesde = agora; piorDbm = null; semRede = false; if (s.conectado) rede = s.rede ?: rede }
        if (s.conectado && s.dbm != null) piorDbm = minOf(piorDbm ?: 0, s.dbm)
        val caiuAgora = !s.conectado && !semRede
        if (!s.conectado) semRede = true
        if (falhando) return if (caiuAgora) Passo.PIOROU else Passo.NADA
        if (agora - ruimDesde >= confirmarMs) { falhando = true; inicio = ruimDesde; return Passo.FALHOU }
        return if (novo) Passo.SUSPEITA else Passo.NADA
    }

    private fun voltar(quando: Long): Passo { falhando = false; ruimDesde = -1; bomDesde = -1; fim = quando; return Passo.VOLTOU }

    private companion object { const val FOLGA_DB = 4 }
}

/** Os pontos que esperam o envio, cifrados no aparelho: dizem por onde ele passou. */
class FilaCobertura(private val arquivo: File, private val gravar: (File, String) -> Unit, ler: (File) -> String) {
    private val pontos = ArrayList<JSONObject>()

    init {
        if (arquivo.isFile) runCatching { JSONArray(ler(arquivo)).objetos().forEach { it.remove("aberto"); pontos.add(it) } }
    }

    val tamanho get() = pontos.size

    fun por(p: JSONObject, maximo: Int) {
        pontos.add(p)
        while (pontos.size > maximo) pontos.removeAt(0)
        salvar()
    }

    /** Os mais antigos que já terminaram: quem está `aberto` ainda vai saber quanto durou. */
    fun lote(n: Int): List<JSONObject> = pontos.filter { !it.has("aberto") }.take(n)

    fun tirar(ids: Collection<String>) { if (pontos.removeAll { it.optString("id") in ids }) salvar() }

    fun apagar() { pontos.clear(); arquivo.delete() }

    fun salvar() = gravar(arquivo, JSONArray(pontos).toString())
}

/** Vigia o Wi-Fi com o app na tela, anota as falhas e as envia quando a rede volta. Usar na thread principal. */
class Cobertura(
    private val ctx: Context, private val handler: Handler,
    private val regra: () -> CoberturaConfig?,
    private val externa: () -> GerenciaExterna?,
    private val porHttp: (CoberturaConfig, JSONArray, (String?) -> Unit) -> Unit,
) {
    private val gravador = Executors.newSingleThreadExecutor { r -> Thread(r, "hubweb-cobertura").apply { isDaemon = true } }
    private val arquivo = File(ctx.filesDir, "cobertura.fila")
    private var fila: FilaCobertura? = null
    private var cfg: CoberturaConfig? = null
    private var conferiu = false
    private var detector: DetectorCobertura? = null
    private val local by lazy { Localizador(ctx) }
    private var ponto: JSONObject? = null
    private var suspeitaEm = 0L
    private var posicao: Leitura? = null
    private var tentarEm = 0L
    private var esperando: Pair<String, List<String>>? = null

    private val vigia = object : Runnable {
        override fun run() {
            runCatching { passo() }.onFailure { AppLog.historico("cobertura → ${it.javaClass.simpleName}") }
            handler.postDelayed(this, if (cfg == null) 15_000L else A_CADA_MS)
        }
    }

    fun iniciar() { handler.removeCallbacks(vigia); handler.post(vigia) }

    fun parar() {
        handler.removeCallbacks(vigia)
        fechar(SystemClock.elapsedRealtime())
        detector = null
    }

    private fun aplicar(nova: CoberturaConfig?) {
        if (conferiu && nova == cfg && (nova == null || detector != null)) return
        conferiu = true
        cfg = nova
        fechar(SystemClock.elapsedRealtime())
        // Desligou: o que estava guardado também sai.
        if (nova == null) { detector = null; fila = null; esperando = null; resumo = null; gravador.execute { arquivo.delete() }; return }
        detector = DetectorCobertura(nova.sinalMinimoDbm, nova.confirmarSegundos * 1000L)
        if (fila == null) fila = FilaCobertura(arquivo, { a, t -> gravador.execute { runCatching { ArquivoCifrado.gravar(a, t) } } }, { ArquivoCifrado.ler(it) })
    }

    private fun passo() {
        aplicar(regra())
        val c = cfg ?: return
        val d = detector ?: return
        val agora = SystemClock.elapsedRealtime()
        when (d.ler(sinal(), agora)) {
            DetectorCobertura.Passo.SUSPEITA -> { suspeitaEm = agora; posicao = null }
            DetectorCobertura.Passo.FALHOU -> {
                if (posicao == null) suspeitaEm = d.inicio
                ponto = JSONObject().put("id", UUID.randomUUID().toString()).put("em", DeviceStats.iso(Relogio.agora() - (agora - d.inicio))).put("aberto", true)
                descrever(d)
                fila?.por(ponto!!, c.maximoPontos)
                AppLog.historico("cobertura → " + (if (d.semRede) "sem Wi-Fi" else "sinal fraco (${d.piorDbm} dBm)") + (d.rede?.let { " em $it" } ?: ""))
            }
            DetectorCobertura.Passo.PIOROU -> { descrever(d); fila?.salvar() }
            DetectorCobertura.Passo.VOLTOU -> fechar(d.fim)
            DetectorCobertura.Passo.NADA -> {}
        }
        // O GPS só liga na hora da falha, e por pouco tempo.
        if (suspeitaEm > 0 && agora - suspeitaEm < PROCURAR_MS) {
            local.consultar()
            local.ultima?.let { l ->
                val melhor = maisPerto(posicao, l, suspeitaEm)
                if (melhor !== posicao) { posicao = melhor; ponto?.let { situar(it); fila?.salvar() } }
            }
        } else if (ponto == null) suspeitaEm = 0
        enviar(c, d, agora)
        mostrar()
    }

    private fun descrever(d: DetectorCobertura) {
        val p = ponto ?: return
        p.put("tipo", if (d.semRede) "semRede" else "sinalFraco").put("rede", d.rede ?: JSONObject.NULL).put("sinalDbm", d.piorDbm ?: JSONObject.NULL)
        situar(p)
    }

    private fun situar(p: JSONObject) {
        val l = posicao ?: return
        p.put("latitude", l.latitude).put("longitude", l.longitude).put("precisaoM", Math.round(l.precisaoM)).put("posicaoDiferencaSegundos", abs(l.em - suspeitaEm) / 1000)
    }

    /** A falha acabou (ou o app saiu da tela, e não dá mais para saber). */
    private fun fechar(quando: Long) {
        val p = ponto ?: return
        ponto = null
        suspeitaEm = 0
        p.remove("aberto")
        detector?.let { p.put("segundos", ((quando - it.inicio) / 1000).coerceAtLeast(0)).put("sinalDbm", it.piorDbm ?: JSONObject.NULL) }
        fila?.salvar()
    }

    private fun enviar(c: CoberturaConfig, d: DetectorCobertura, agora: Long) {
        val f = fila ?: return
        if (d.falhando || agora < tentarEm) return
        val lote = f.lote(POR_LOTE).ifEmpty { return }
        val ids = lote.map { it.optString("id") }
        tentarEm = agora + Reenvio.espalhar(DE_NOVO_MS)
        val servidor = externa()
        if (c.destino == CoberturaConfig.Destino.SERVIDOR || c.destino == CoberturaConfig.Destino.AUTO && c.url == null && servidor != null) {
            val id = UUID.randomUUID().toString()
            servidor?.aoConfirmarCobertura = { lote -> esperando?.takeIf { it.first == lote }?.let { fila?.tirar(it.second); esperando = null; tentarEm = 0; mostrar() } }
            // Sem resposta (servidor antigo, conexão que caiu), o lote vai de novo; o servidor descarta o repetido.
            if (servidor?.mandar(JSONObject().put("tipo", "cobertura").put("lote", id).put("pontos", JSONArray(lote))) == true) esperando = id to ids
            return
        }
        porHttp(c, JSONArray(lote)) { erro ->
            if (erro == null) { fila?.tirar(ids); tentarEm = 0 } else if (erro.startsWith("HTTP 4")) tentarEm = SystemClock.elapsedRealtime() + Reenvio.espalhar(5 * DE_NOVO_MS)
            mostrar()
        }
    }

    private fun mostrar() {
        val f = fila ?: return
        val r = (if (detector?.falhando == true) "Em falha agora. " else "") + (if (f.tamanho == 0) "Nada esperando envio" else "${f.tamanho} ponto(s) esperando envio")
        if (r != resumo) resumo = r
    }

    private fun sinal(): SinalWifi {
        val wm = ctx.applicationContext.getSystemService(WifiManager::class.java)
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        // A rede ativa pode ser a do celular com o Wi-Fi ainda ligado: olha todas.
        @Suppress("DEPRECATION")
        val conectado = cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true }
        @Suppress("DEPRECATION")
        val i = if (conectado) runCatching { wm.connectionInfo }.getOrNull() else null
        return SinalWifi(wm.isWifiEnabled, conectado, i?.rssi?.takeIf { it > -127 && it < 0 }, i?.ssid?.removeSurrounding("\"")?.takeIf { it.isNotBlank() && it != "<unknown ssid>" })
    }

    companion object {
        private const val A_CADA_MS = 2_000L
        private const val PROCURAR_MS = 30_000L
        private const val DE_NOVO_MS = 60_000L
        /** Cabe numa mensagem do servidor-conversa (8 KB). */
        private const val POR_LOTE = 20

        /** O estado em palavras, para as Configurações; null = desligada. */
        var resumo by mutableStateOf<String?>(null); private set

        /** A leitura que melhor diz onde o aparelho estava em [quando]: cada segundo de diferença vale um metro andado. */
        internal fun maisPerto(atual: Leitura?, nova: Leitura, quando: Long): Leitura {
            fun erro(l: Leitura) = l.precisaoM + abs(l.em - quando) / 1000f
            return if (atual == null || erro(nova) < erro(atual)) nova else atual
        }
    }
}
