package br.com.hubweb

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.concurrent.thread

/**
 * Envia um POST JSON periódico (config "telemetria" da lista) com dados do aparelho, rede, bateria e
 * localização. Roda com o app em primeiro plano (entre onResume e onPause) e, se a lista pedir (`segundoPlano`), também
 * enquanto o [ServicoGerencia] mantém o aparelho acordado. Com o app fechado, quem envia é o [TelemetriaWorker].
 */
class Telemetry(
    private val ctx: Context,
    private val prefs: Prefs,
    private val repo: ConfigRepo,
    /** Pede a permissão de localização (a Activity abre o diálogo do sistema). */
    private val askLocation: () -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val lm = ctx.getSystemService(LocationManager::class.java)
    private var running = false
        set(v) { field = v; emAndamento = v }
    private var foraDaTela = false // rodando sem o app na tela
    private var posicaoPedidaEm = 0L
    private var sentSinceStart = false // já enviou nesta entrada no app
    private var lastSendAt = 0L // SystemClock.elapsedRealtime() do último envio
    private var askedPermission = false
    private var esperouUrmobo = false // a espera pela 1ª resposta do Urmobo acontece só uma vez por abertura do app
    private var listeningEvery = 0 // 0 = sem escuta de localização
    private var best: Location? = null

    /** Usuários identificados por sistema; entram no payload e geram eventos. */
    var tracker: Variaveis? = null

    /**
     * Estado do app para a telemetria (sistema aberto, sistemas na memória, erros, lista e dicas); quem monta é a
     * MainActivity, que conhece essas partes. Cada chave do objeto vira uma chave do payload ("app", "lista", "dicas").
     */
    var estadoApp: (() -> JSONObject)? = null

    /** Colaborador identificado agora (cracha, nome, login, desde); null = ninguém. Vai em todo evento e na telemetria. */
    var colaborador: (() -> JSONObject?)? = null

    /** Medição da conexão com o servidor da telemetria (feita em segundo plano a cada envio; vai no envio seguinte). */
    private class Sonda(val latenciaMs: Long?, val falhas: Int, val total: Int, val em: Long)
    @Volatile private var sonda: Sonda? = null
    private var sondando = false

    /** Recebe o corpo da resposta de cada telemetria que deu certo (na thread principal). */
    var aoResponder: ((String) -> Unit)? = null

    /** Resultado do último envio, para mostrar nas configurações. */
    var status by mutableStateOf<String?>(null); private set

    /** O JSON da última telemetria enviada (identado, sem o token), para ver nas configurações; só vale até o app fechar. */
    var ultimoEnvio by mutableStateOf<String?>(null); private set

    /** Envia uma telemetria agora (botão das configurações), sem esperar o intervalo. */
    fun enviarAgora() {
        handler.post {
            val cfg = repo.telemetria
            if (cfg == null) status = "telemetria desligada (a lista não define \"telemetria\")" else send(cfg, completo = true)
        }
    }

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            if (better(location)) best = location
        }

        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}

        // Necessário nas APIs antigas (sem implementação padrão na interface).
        @Deprecated("Só para APIs antigas")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            // Primeira vez com o Urmobo instalado e sem resposta guardada: espera por ela (até 10 s) antes de enviar.
            if (!esperouUrmobo) {
                esperouUrmobo = true
                if (UrmoboInfo.deveEsperar(ctx)) {
                    UrmoboInfo.aoResponder = {
                        handler.removeCallbacks(this)
                        handler.post(this)
                    }
                    handler.postDelayed(this, ESPERA_URMOBO_MS)
                    return
                }
            }
            UrmoboInfo.aoResponder = null
            reenviarFila()
            val cfg = repo.telemetria
            var delayMs = 30_000L
            if (cfg != null) {
                delayMs = cfg.frequenciaSegundos * 1000L
                if (foraDaTela) {
                    if (cfg.localizacao) pedirPosicao { if (running && foraDaTela) send(cfg) } else send(cfg)
                } else {
                    if (cfg.localizacao) ensureLocation(cfg.frequenciaSegundos) else stopLocation()
                    send(cfg)
                }
            } else {
                stopLocation()
            }
            handler.postDelayed(this, delayMs)
        }
    }

    /**
     * Ao entrar no app (abrir ou voltar a ele) já envia uma telemetria na hora, sem esperar o intervalo; a localização
     * vai com a última posição conhecida do aparelho. Entradas seguidas em menos de 10 s (voltar do leitor de
     * código ou de um diálogo de permissão) não repetem o envio: o primeiro tick espera o resto desse intervalo.
     */
    fun start() {
        running = true
        foraDaTela = false
        sentSinceStart = false
        handler.removeCallbacks(tick)
        val espera = (MIN_ENTRE_ENVIOS_MS - (SystemClock.elapsedRealtime() - lastSendAt)).coerceAtLeast(0)
        handler.postDelayed(tick, espera)
    }

    /**
     * Sem o app na tela: [acordado] = o aparelho não vai dormir agora. Continua na mesma frequência, contada do último
     * envio, ou para. Pode ser chamada à vontade.
     */
    fun foraDaTela(acordado: Boolean) {
        val cfg = repo.telemetria
        if (!acordado || cfg == null || !cfg.segundoPlano) { if (running) stop(); return }
        if (running && foraDaTela) return
        stop()
        running = true
        foraDaTela = true
        handler.postDelayed(tick, (cfg.frequenciaSegundos * 1000L - (SystemClock.elapsedRealtime() - lastSendAt)).coerceAtLeast(0))
    }

    /**
     * A lista (com o bloco "telemetria") chegou. Se o app já está aberto e ainda não enviou nada nesta entrada, o que
     * acontece na primeira abertura, sem lista em cache, envia agora em vez de esperar a próxima checagem.
     */
    fun onConfigApplied() {
        handler.post {
            if (running && !sentSinceStart && repo.telemetria != null) {
                handler.removeCallbacks(tick)
                handler.post(tick)
            }
        }
    }

    fun stop() {
        running = false
        foraDaTela = false
        handler.removeCallbacks(tick)
        stopLocation()
    }

    /** Chamado depois que o usuário responde ao pedido de permissão. */
    fun kick() {
        handler.post {
            repo.telemetria?.takeIf { it.localizacao }?.let { ensureLocation(it.frequenciaSegundos) }
        }
    }

    // ------------------------------------------------------------ localização

    private fun hasPermission() =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun better(l: Location): Boolean {
        val b = best ?: return true
        val newer = l.time - b.time
        return newer >= 0 && (l.accuracy <= b.accuracy || newer > 60_000)
    }

    private fun ensureLocation(everySec: Int) {
        if (!hasPermission()) {
            if (!askedPermission) {
                askedPermission = true
                askLocation()
            }
            return
        }
        if (listeningEvery == everySec) return
        stopLocation()
        var any = false
        for (p in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            try {
                if (lm.isProviderEnabled(p)) {
                    lm.requestLocationUpdates(p, everySec * 1000L, 0f, listener, Looper.getMainLooper())
                    lm.getLastKnownLocation(p)?.let { if (better(it)) best = it }
                    any = true
                }
            } catch (_: SecurityException) { // GPS exige permissão precisa; a rede funciona só com a aproximada
            } catch (_: IllegalArgumentException) {
            }
        }
        if (any) listeningEvery = everySec
    }

    /**
     * Fora da tela o GPS não fica ligado: uma leitura nova no máximo a cada 5 minutos, com até 20 s de espera. Entre elas
     * vai a última posição, com a idade dela.
     */
    @android.annotation.SuppressLint("MissingPermission") // hasPermission() confere antes
    private fun pedirPosicao(depois: () -> Unit) {
        val agora = SystemClock.elapsedRealtime()
        if (!hasPermission() || posicaoPedidaEm > 0 && agora - posicaoPedidaEm < POSICAO_A_CADA_MS) { depois(); return }
        posicaoPedidaEm = agora
        val fontes = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
        val cancelar = android.os.CancellationSignal()
        var faltam = fontes.size
        var pronto = false
        fun fim() { if (!pronto) { pronto = true; cancelar.cancel(); depois() } }
        if (fontes.isEmpty()) { fim(); return }
        handler.postDelayed({ fim() }, ESPERA_POSICAO_MS)
        for (p in fontes) {
            runCatching {
                androidx.core.location.LocationManagerCompat.getCurrentLocation(lm, p, cancelar, ContextCompat.getMainExecutor(ctx)) { l: Location? ->
                    if (l != null && better(l)) best = l
                    faltam--
                    if (faltam <= 0 || l != null && p == LocationManager.GPS_PROVIDER) fim()
                }
            }.onFailure { faltam--; if (faltam <= 0) fim() } // sem a permissão precisa, o GPS recusa
        }
    }

    private fun stopLocation() {
        try { lm.removeUpdates(listener) } catch (_: Exception) {}
        listeningEvery = 0
    }

    // ------------------------------------------------------------ envio

    private val delta = TelemetriaDelta()
    @Volatile private var recusouGzip = false

    private fun send(cfg: TelemetriaConfig, completo: Boolean = false) {
        sentSinceStart = true
        lastSendAt = SystemClock.elapsedRealtime()
        if (!cfg.url.startsWith("https://", ignoreCase = true)) {
            status = "URL precisa ser https"
            return
        }
        val uso = AppStats.retirarUso() // uso por sistema desde o último envio; volta se este envio falhar
        val lentidao = Lentidao.retirar() // idem, com as medidas de lentidão
        var envio: TelemetriaDelta.Envio? = null
        val body = try {
            val p = payload(cfg, uso, lentidao).apply { if (foraDaTela) put("origem", "segundoPlano") }
            if (cfg.delta) envelopeDelta(delta.montar(p, cfg.completoMinutos, SystemClock.elapsedRealtime(), completo).also { envio = it })
            else { delta.esquecer(); envelope("telemetria", p) }
        } catch (e: Exception) {
            AppStats.devolverUso(uso); Lentidao.devolver(lentidao)
            status = "erro ao montar: ${e.message}"
            return
        }
        sondar(cfg.url)
        ultimoEnvio = runCatching { JSONObject(body).toString(2) }.getOrDefault(body)
        var resposta = ""
        val bytes = body.toByteArray(Charsets.UTF_8).size
        post(cfg.url, tokenFor(cfg.url, cfg.token), body, { resposta = it }, cfg.compactar) { result ->
            envio?.let { delta.terminou(it, result == "OK", SystemClock.elapsedRealtime()) }
            if (cfg.delta && TelemetriaDelta.pediuCompleta(resposta)) delta.esquecer()
            if (result == "OK") prefs.telemetriaOkEm = System.currentTimeMillis() else { AppStats.devolverUso(uso); Lentidao.devolver(lentidao) }
            val hora = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
            status = "$hora · $result" + (if (cfg.delta || cfg.compactar) " · ${envio?.modo ?: TelemetriaDelta.COMPLETO}, $bytes bytes" + (if (cfg.compactar && !recusouGzip) " antes do gzip" else "") else "")
            if (result == "OK" && cfg.resposta.ativo) aoResponder?.invoke(resposta)
        }
    }

    /**
     * Uma telemetria com o app fechado (bloqueia a thread; devolve "OK", "HTTP nnn" ou "erro: ..."): logo depois de
     * atualizado ([origem] "atualizacao") ou pelo agendamento do Android ("agendado"). Vai sem os blocos que só o app aberto conhece (estado, usuários,
     * variáveis e uso), para o servidor não os ler como vazios.
     */
    @android.annotation.SuppressLint("MissingPermission") // hasPermission() confere antes
    fun enviarFechado(cfg: TelemetriaConfig, origem: String, aoLer: ((String) -> Unit)? = null): String {
        // No agendado, sem posição: com o app fechado o Android exige a permissão "o tempo todo", que o app não pede.
        val comPosicao = cfg.localizacao && origem != AGENDADO
        if (comPosicao && hasPermission()) {
            for (p in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
                runCatching { lm.getLastKnownLocation(p)?.let { if (better(it)) best = it } }
            }
        }
        val body = try {
            val p = payload(cfg, null).put("origem", origem).apply { if (!comPosicao && has("localizacao")) put("localizacao", JSONObject.NULL) }
            // Com o app fechado vai sempre completo: a base do delta só vive enquanto o app está aberto.
            if (cfg.delta) envelopeDelta(delta.montar(p, cfg.completoMinutos, SystemClock.elapsedRealtime(), completo = true)) else envelope("telemetria", p)
        } catch (e: Exception) {
            return "erro: ${e.message}"
        }
        val r = postBloqueante(cfg.url, tokenFor(cfg.url, cfg.token), body, aoLer, cfg.compactar)
        if (r == "OK") prefs.telemetriaOkEm = System.currentTimeMillis()
        return r
    }

    /** A falha de atualização guardada, como vai no payload; null se não houver. */
    private fun falhaAtualizacao(): JSONObject? = runCatching {
        val o = JSONObject(prefs.appFalhaJson)
        JSONObject().put("versao", o.optString("versao")).put("erro", o.optString("erro")).put("quando", isoAt(o.optLong("em")))
    }.getOrNull()

    /**
     * Mede a conexão com o servidor da telemetria: 5 conexões TCP seguidas (limite de 3 s cada), de onde saem a latência
     * (mediana) e as falhas. O resultado entra no próximo envio, para a medição não atrasar este.
     */
    private fun sondar(url: String) {
        if (sondando) return
        val u = runCatching { URL(url) }.getOrNull() ?: return
        val host = u.host
        val porta = if (u.port > 0) u.port else 443
        sondando = true
        thread(name = "hubweb-sonda") {
            val tempos = ArrayList<Long>()
            var falhas = 0
            val total = 5
            repeat(total) {
                try {
                    val t0 = SystemClock.elapsedRealtime()
                    Socket().use { it.connect(InetSocketAddress(host, porta), 3_000) }
                    tempos += SystemClock.elapsedRealtime() - t0
                } catch (_: Exception) {
                    falhas++
                }
            }
            sonda = Sonda(tempos.sorted().let { if (it.isEmpty()) null else it[it.size / 2] }, falhas, total, System.currentTimeMillis())
            handler.post { sondando = false }
        }
    }

    /** Token próprio do bloco; senão o da lista, se a URL for do mesmo servidor. */
    private fun tokenFor(url: String, own: String?): String? =
        own ?: prefs.token.takeIf { it.isNotBlank() && sameHost(url, prefs.configUrl) }

    /**
     * Evento de login/logout/troca de usuário (detecções por evento): vai na hora para o endpoint
     * **"eventos"** da lista, que é diferente do da telemetria. Sem esse bloco no JSON, nada é enviado.
     */
    fun sendEvent(
        evento: String, sistema: String, login: String, fonte: String, anterior: String?, erro: JSONObject? = null, extra: JSONObject? = null,
        dados: JSONObject? = null, variaveis: JSONArray? = null,
    ) {
        if (evento != "erro" && evento != "alerta") { // os dois já avisam por conta própria, no AppLog
            Webhooks.avisar(evento, null, JSONObject().put("sistema", sistema.ifEmpty { null } ?: JSONObject.NULL).put("usuario", login.ifEmpty { null } ?: JSONObject.NULL).put("fonte", fonte)
                .apply { if (dados != null) put("dados", dados); if (erro != null) put("resultado", erro) })
        }
        val ev = repo.eventos
        val resumo = "$evento · $sistema" + (if (login.isNotEmpty()) " · $login" else "") + (if (anterior != null) " (era $anterior)" else "") + " · $fonte"
        val usuario = evento == "login" || evento == "logout" || evento == "troca" // erro, alerta e comando já entram no histórico
        if (ev != null && !ev.ativo) { if (usuario) AppLog.historico("$resumo → não enviado (eventos desligados)"); return }
        val tel = repo.telemetria
        // Endpoint próprio ("eventos.url") ou, sem ele, o mesmo da telemetria; o envelope "tipo" diferencia.
        val url = ev?.url ?: tel?.url
        if (url == null || !url.startsWith("https://", ignoreCase = true)) {
            if (usuario) AppLog.historico("$resumo → não enviado (sem endpoint https)")
            return
        }
        val body = try {
            envelope("evento", JSONObject().apply {
                put("evento", evento)
                put("timestamp", isoNow())
                put("dispositivo", deviceJson())
                put("sistema", sistema.ifEmpty { null } ?: JSONObject.NULL)
                put("usuario", login.ifEmpty { null } ?: JSONObject.NULL)
                put("fonte", fonte)
                put("usuarioAnterior", anterior ?: JSONObject.NULL)
                if (erro != null) put("erro", erro)
                if (extra != null) put("notificacao", extra)
                if (dados != null) put("dados", dados)
                if (variaveis != null) put("variaveis", variaveis)
                // Colaborador identificado agora (autenticação por crachá), ou null.
                put("colaborador", runCatching { colaborador?.invoke() }.getOrNull() ?: JSONObject.NULL)
            })
        } catch (_: Exception) {
            return
        }
        // Token: o do endpoint próprio; se for o mesmo da telemetria, o dela; senão o da lista (mesmo servidor).
        val own = ev?.token ?: if (ev?.url == null) tel?.token else null
        val token = tokenFor(url, own)
        post(url, token, body) { r ->
            // Sem rede ou servidor fora do ar: guarda e reenvia depois. Erro 4xx (recusado) não adianta repetir.
            if (usuario) AppLog.historico("$resumo → " + if (r == "OK") "enviado" else if (r.startsWith("HTTP 4")) "recusado ($r)" else "na fila ($r)")
            if (r == "OK") reenviarFila() else if (!r.startsWith("HTTP 4")) enfileirar(url, token, body)
        }
    }

    /**
     * POST de um envelope `{tipo, payload}` a um endpoint qualquer (retorno de uma notificação). Sem rede, entra na mesma fila
     * dos eventos e é reenviado depois. O token só viaja por HTTPS. `resumo` é a linha do histórico do aparelho.
     */
    fun enviarPayload(url: String, token: String?, tipo: String, payload: JSONObject, resumo: String) {
        val tk = token?.takeIf { it.isNotBlank() && url.startsWith("https://", true) }
        val body = envelope(tipo, payload)
        post(url, tk, body) { r ->
            AppLog.historico("$resumo → " + if (r == "OK") "enviado" else if (r.startsWith("HTTP 4")) "recusado ($r)" else "na fila ($r)")
            if (r == "OK") reenviarFila() else if (!r.startsWith("HTTP 4")) enfileirar(url, tk, body)
        }
    }

    /** Aviso a um webhook (`tipo: "webhook"`), com quem é o aparelho; sem rede, entra na fila dos eventos. */
    fun enviarWebhook(w: WebhookConfig, corpo: JSONObject) {
        val p = JSONObject(corpo.toString()).put("timestamp", isoNow()).put("dispositivo", deviceJson())
        handler.post { enviarPayload(w.url, w.token, "webhook", p, "webhook ${corpo.optString("evento")}") }
    }

    /**
     * POST do registro de uso (`tipo: "uso"`), sem a fila dos eventos: quem chama guarda os registros até a confirmação.
     * Destino: `uso.url`, senão o da telemetria, senão o dos eventos. `onDone(null)` = o servidor recebeu.
     */
    fun enviarUso(cfg: UsoConfig, registros: JSONArray, onDone: (String?) -> Unit) {
        val tel = repo.telemetria
        val url = cfg.url ?: tel?.url ?: repo.eventos?.url
        if (url == null || !url.startsWith("https://", ignoreCase = true)) {
            handler.post { onDone("sem endpoint https") }
            return
        }
        val own = cfg.token ?: tel?.takeIf { it.url == url }?.token ?: repo.eventos?.takeIf { it.url == url }?.token
        val body = envelope("uso", JSONObject().put("timestamp", isoNow()).put("dispositivo", deviceJson()).put("registros", registros))
        post(url, tokenFor(url, own), body) { r -> onDone(if (r == "OK") null else r) }
    }

    /** Pontos onde o Wi-Fi falhou (`tipo: "cobertura"`); a fila é de quem chama. `onDone(null)` = o servidor recebeu. */
    fun enviarCobertura(cfg: CoberturaConfig, pontos: JSONArray, onDone: (String?) -> Unit) {
        val tel = repo.telemetria
        val url = cfg.url ?: tel?.url
        if (url == null || !url.startsWith("https://", ignoreCase = true)) { onDone("sem endpoint https"); return }
        val body = envelope("cobertura", JSONObject().put("timestamp", isoNow()).put("dispositivo", deviceJson()).put("pontos", pontos))
        post(url, tokenFor(url, cfg.token ?: tel?.takeIf { it.url == url }?.token), body) { r -> onDone(if (r == "OK") null else r) }
    }

    // ------------------------------------------------------------ fila de eventos (sem rede)

    private val fila = java.io.File(ctx.filesDir, "eventos.fila")
    private var reenviando = false
    private var filaFalhas = 0
    private var filaAte = 0L

    /** A fila não saiu: espera um tempo sorteado, cada vez maior, para a frota não tentar toda junta quando a rede volta. */
    private fun filaFalhou() {
        val maximo = (repo.eventos?.esperaMaximaSegundos ?: EventosConfig.ESPERA_MAXIMA) * 1000L
        filaAte = SystemClock.elapsedRealtime() + Reenvio.esperaMs(++filaFalhas, 30_000, maximo)
    }

    private fun lerFila(): MutableList<String> =
        runCatching { fila.readLines().filter { it.isNotBlank() }.toMutableList() }.getOrDefault(mutableListOf())

    /** Guarda o evento que não saiu (no máximo 200; os mais antigos caem). Chamar na thread principal. */
    private fun enfileirar(url: String, token: String?, body: String) {
        synchronized(fila) {
            val l = lerFila()
            l += JSONObject().put("u", url).put("t", token.orEmpty()).put("b", body).toString()
            while (l.size > 200) l.removeAt(0)
            runCatching { fila.writeText(l.joinToString("\n")) }
        }
        if (filaFalhas == 0) filaFalhou()
    }

    /** Tenta enviar os eventos guardados, do mais antigo ao mais novo; para no primeiro que falhar por falta de rede. */
    fun reenviarFila() {
        if (reenviando || SystemClock.elapsedRealtime() < filaAte || !fila.exists()) return
        reenviando = true
        var parou = false
        thread(name = "hubweb-fila") {
            try {
                while (true) {
                    val linha = synchronized(fila) { lerFila().firstOrNull() } ?: break
                    val o = runCatching { JSONObject(linha) }.getOrNull()
                    val r = if (o == null) "HTTP 400" else postBloqueante(o.optString("u"), o.optString("t").ifEmpty { null }, o.optString("b"))
                    if (r != "OK" && !r.startsWith("HTTP 4")) { parou = true; break }
                    synchronized(fila) {
                        val l = lerFila()
                        if (l.isNotEmpty()) l.removeAt(0)
                        runCatching { if (l.isEmpty()) fila.delete() else fila.writeText(l.joinToString("\n")) }
                    }
                }
            } finally {
                handler.post { reenviando = false; if (parou) filaFalhou() else { filaFalhas = 0; filaAte = 0 } }
            }
        }
    }

    /** Lê tudo, ou null se passar de [limite] bytes. */
    private fun lerAte(ins: java.io.InputStream, limite: Int): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8_192)
        while (true) {
            val n = ins.read(buf)
            if (n < 0) return out.toByteArray()
            if (out.size() + n > limite) return null
            out.write(buf, 0, n)
        }
    }

    /** Todo POST do app tem só duas chaves: `tipo` ("telemetria", "evento") e `payload` (o conteúdo). */
    private fun envelope(tipo: String, payload: JSONObject): String =
        JSONObject().put("tipo", tipo).put("payload", payload).toString()

    /** No modo delta o envelope diz também o que é o conteúdo (`modo`), o número deste envio e, no pedaço, a base dele. */
    private fun envelopeDelta(e: TelemetriaDelta.Envio): String =
        JSONObject().put("tipo", "telemetria").put("modo", e.modo).put("envio", e.id).apply { if (e.base != null) put("base", e.base) }.put("payload", e.payload).toString()

    /** POST JSON em outra thread; `onDone` recebe "OK", "HTTP nnn" ou "erro: ..." na thread principal. */
    private fun post(url: String, token: String?, body: String, aoLer: ((String) -> Unit)? = null, gzip: Boolean = false, onDone: (String) -> Unit) {
        thread(name = "hubweb-telemetria") {
            val result = postBloqueante(url, token, body, aoLer, gzip)
            handler.post { onDone(result) }
        }
    }

    /** O POST em si (bloqueia a thread): devolve "OK", "HTTP nnn" ou "erro: ...". [aoLer] recebe o corpo da resposta 2xx. */
    private fun postBloqueante(url: String, token: String?, body: String, aoLer: ((String) -> Unit)? = null, gzip: Boolean = false): String {
        if (!gzip || recusouGzip) return enviarCorpo(url, token, body, aoLer, false)
        val r = enviarCorpo(url, token, body, aoLer, true)
        if (r != "HTTP 400" && r != "HTTP 415") return r
        // O servidor pode não entender gzip: tenta sem ele e, se der certo, segue assim até o app fechar.
        val sem = enviarCorpo(url, token, body, aoLer, false)
        if (sem == "OK") { recusouGzip = true; AppLog.historico("telemetria → o servidor não aceitou gzip ($r); segue sem comprimir") }
        return sem
    }

    private fun enviarCorpo(url: String, token: String?, body: String, aoLer: ((String) -> Unit)?, gzip: Boolean): String = try {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            if (!token.isNullOrBlank()) conn.setRequestProperty("Authorization", "Bearer $token")
            val corpo = body.toByteArray(Charsets.UTF_8).let { if (gzip) TelemetriaDelta.gzip(it) else it }
            if (gzip) conn.setRequestProperty("Content-Encoding", "gzip")
            conn.setFixedLengthStreamingMode(corpo.size)
            val t0 = System.currentTimeMillis()
            conn.outputStream.use { it.write(corpo) }
            val code = conn.responseCode
            val tel = repo.telemetria
            if (code in 200..299 && tel?.ajustarRelogio == true && url == tel.url) {
                Relogio.atualizar(conn.getHeaderFieldDate("Date", 0L), t0, System.currentTimeMillis())
            }
            if (code in 200..299 && aoLer != null) {
                // O envio já valeu: uma resposta cortada ou grande demais só é ignorada.
                runCatching { conn.inputStream.use { lerAte(it, RespostaLida.MAX_BYTES) } }.getOrNull()?.let { aoLer(String(it, Charsets.UTF_8)) }
            } else {
                (if (code in 200..299) conn.inputStream else conn.errorStream)?.use { it.readBytes() }
            }
            if (code in 200..299) "OK" else "HTTP $code"
        } finally {
            conn.disconnect()
        }
    } catch (e: Exception) {
        "erro: ${e.message ?: e.javaClass.simpleName}"
    }

    private fun sameHost(a: String, b: String) =
        runCatching { URL(a).host.equals(URL(b).host, ignoreCase = true) }.getOrDefault(false)

    // ------------------------------------------------------------ payload

    /** [uso] null = envio com o app fechado: sem os blocos que só o app aberto conhece. */
    private fun payload(cfg: TelemetriaConfig, uso: Uso?, lentidao: ResumoLentidao? = null): JSONObject {
        return JSONObject().apply {
            put("timestamp", isoNow())
            put("dispositivo", deviceJson())
            put("rede", network())
            put("bateria", battery())
            put("localizacao", if (cfg.localizacao) location() else JSONObject.NULL)
            put("hardware", DeviceStats.hardware(ctx))
            put("seguranca", DeviceStats.seguranca(ctx, prefs.kiosk))
            if (uso != null) put("uso", usoJson(uso))
            if (lentidao != null) put("lentidao", lentidao.json(SystemClock.elapsedRealtime()))
            put("falhaAtualizacao", falhaAtualizacao() ?: JSONObject.NULL)
            // O que o aparelho já buscou por aviso do servidor: ele pode comparar e responder só o que mudou.
            put("resposta", JSONObject().put("ativo", cfg.resposta.ativo).put("periodica", cfg.resposta.periodica.chave).put("comandos", cfg.resposta.comandos)
                .put("atualizadoEm", JSONObject().apply { for (i in ItemAvisado.entries) put(i.chave, prefs.respostaTelemetria.atendido(i) ?: JSONObject.NULL) }))
            // Estado do app: chaves "app", "lista" e "dicas" (veja MainActivity).
            runCatching { estadoApp?.invoke() }.getOrNull()?.let { e -> e.keys().forEach { k -> put(k, e.get(k)) } }
            put("colaborador", runCatching { colaborador?.invoke() }.getOrNull() ?: JSONObject.NULL)
            // Quem está logado em cada sistema (sistema -> login), e o identificado mais recentemente.
            val t = tracker
            put("usuarios", JSONArray().apply {
                t?.states?.values?.filter { it.variavel == Variaveis.USUARIO && it.enviavel }?.sortedBy { it.sistema }?.forEach {
                    put(
                        JSONObject().put("sistema", it.sistema).put("login", it.valor)
                            .put("desde", isoAt(it.desde)).put("fonte", it.fonte)
                            .put("modo", if (it.envio == CapturaConfig.IMEDIATO) "evento" else "continuo"),
                    )
                }
            })
            put(
                "usuarioAtual",
                t?.usuarioAtual()?.let { JSONObject().put("sistema", it.sistema).put("login", it.valor) } ?: JSONObject.NULL,
            )
            put("variaveis", JSONArray().apply {
                t?.states?.values?.filter { it.enviavel }?.sortedBy { it.variavel }?.forEach {
                    put(
                        JSONObject().put("nome", it.variavel).put("valor", it.valor)
                            .put("sistema", it.sistema.ifEmpty { null } ?: JSONObject.NULL)
                            .put("fonte", it.fonte).put("desde", isoAt(it.desde)),
                    )
                }
            })
            if (uso == null) for (k in listOf("colaborador", "usuarios", "usuarioAtual", "variaveis")) remove(k)
            // `telemetria.excluir`: o administrador tira os blocos que não quer receber (menos o timestamp e o dispositivo).
            for (k in cfg.excluir) if (k != "timestamp" && k != "dispositivo") remove(k)
        }
    }

    private fun usoJson(u: Uso) = JSONObject().apply {
        put("periodoSegundos", u.periodoMs / 1000)
        put("sistemas", JSONArray().apply {
            (u.ms.keys + u.aberturas.keys).distinct().sorted().forEach { nome ->
                put(
                    JSONObject().put("sistema", nome).put("segundos", (u.ms[nome] ?: 0L) / 1000)
                        .put("aberturas", u.aberturas[nome] ?: 0),
                )
            }
        })
    }

    private fun isoAt(millis: Long): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
            .format(Date(millis))

    private fun isoNow() = isoAt(System.currentTimeMillis())

    private fun deviceJson() = JSONObject().apply {
        put("nome", DeviceInfo.name(ctx))
        put("nomeApp", DeviceInfo.nomeApp(ctx) ?: JSONObject.NULL)
        put("id", DeviceInfo.androidId(ctx))
        put("serial", DeviceInfo.serial(ctx))
        put("modelo", DeviceInfo.model())
        put("android", Build.VERSION.RELEASE.orEmpty())
        put("app", appVersion())
        put("webview", Motor.versaoWebView(ctx).ifEmpty { null } ?: JSONObject.NULL)
        put("gecko", GeckoPacote.versaoPronta ?: JSONObject.NULL)
        runCatching { UrmoboInfo.acrescentar(ctx, this) } // urmobo_* se o Urmobo respondeu
    }

    @Suppress("DEPRECATION")
    private fun appVersion(): String =
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull().orEmpty()

    fun network(): JSONObject {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        val tipo = when {
            caps == null -> "nenhuma"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "celular"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
            else -> "outra"
        }
        return JSONObject().apply {
            put("tipo", tipo)
            put("ip", DeviceInfo.ipv4() ?: JSONObject.NULL)
            if (tipo == "wifi") {
                @Suppress("DEPRECATION")
                val info = runCatching {
                    ctx.applicationContext.getSystemService(WifiManager::class.java).connectionInfo
                }.getOrNull()
                val rssi = info?.rssi
                if (rssi != null && rssi > -127) {
                    put("sinalDbm", rssi)
                    put("sinalNivel", level(rssi))
                }
                info?.linkSpeed?.takeIf { it > 0 }?.let { put("velocidadeMbps", it) }
                // O nome da rede só vem com a permissão de localização; sem ela o Android devolve "<unknown ssid>".
                if (hasPermission()) {
                    info?.ssid?.removeSurrounding("\"")?.takeIf { it.isNotBlank() && it != "<unknown ssid>" }
                        ?.let { put("ssid", it) }
                }
            } else if (Build.VERSION.SDK_INT >= 29) {
                // Para celular o valor depende do aparelho/versão; pode vir ausente.
                caps?.signalStrength?.takeIf { it != Int.MIN_VALUE }?.let { put("sinalDbm", it) }
            }
            // Conexão com o servidor da telemetria (medida no envio anterior): latência mediana e falhas de conexão.
            sonda?.let { s ->
                put(
                    "servidor",
                    JSONObject().put("latenciaMs", s.latenciaMs ?: JSONObject.NULL)
                        .put("perdaPct", s.falhas * 100 / s.total).put("tentativas", s.total)
                        .put("medidoEm", DeviceStats.iso(s.em)),
                )
            }
        }
    }

    /** 0 (sem sinal) a 4 (excelente), a partir do RSSI em dBm. */
    private fun level(dbm: Int) = when {
        dbm >= -55 -> 4
        dbm >= -66 -> 3
        dbm >= -77 -> 2
        dbm >= -88 -> 1
        else -> 0
    }

    private fun battery(): JSONObject {
        val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        return JSONObject().apply {
            val level = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            put("nivel", if (level >= 0 && scale > 0) level * 100 / scale else JSONObject.NULL)
            val status = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            put("carregando", status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL)
            put(
                "fonte",
                when (i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) {
                    BatteryManager.BATTERY_PLUGGED_AC -> "tomada"
                    BatteryManager.BATTERY_PLUGGED_USB -> "usb"
                    BatteryManager.BATTERY_PLUGGED_WIRELESS -> "sem fio"
                    else -> JSONObject.NULL
                },
            )
            i?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)?.takeIf { it != Int.MIN_VALUE }
                ?.let { put("temperaturaC", it / 10.0) }
            // Saúde, tensão e ciclos (a contagem de ciclos só existe no Android 14+ e nem todo aparelho informa).
            when (i?.getIntExtra(BatteryManager.EXTRA_HEALTH, -1)) {
                BatteryManager.BATTERY_HEALTH_GOOD -> "boa"
                BatteryManager.BATTERY_HEALTH_OVERHEAT -> "superaquecida"
                BatteryManager.BATTERY_HEALTH_DEAD -> "ruim"
                BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "sobretensao"
                BatteryManager.BATTERY_HEALTH_COLD -> "fria"
                BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "falha"
                else -> null
            }?.let { put("saude", it) }
            i?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)?.takeIf { it > 0 }?.let { put("tensaoMv", it) }
            if (Build.VERSION.SDK_INT >= 34) {
                i?.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT, 0)?.takeIf { it > 0 }?.let { put("ciclos", it) }
            }
        }
    }

    private fun location(): JSONObject {
        if (!hasPermission()) return JSONObject().put("status", "sem_permissao")
        val l = best ?: return JSONObject().put("status", "sem_fix")
        return JSONObject().apply {
            put("status", "ok")
            put("lat", l.latitude)
            put("lon", l.longitude)
            put("precisaoM", l.accuracy.toDouble())
            put("idadeSegundos", ((System.currentTimeMillis() - l.time) / 1000).coerceAtLeast(0))
            put("provedor", l.provider ?: JSONObject.NULL)
        }
    }

    companion object {
        const val AGENDADO = "agendado"
        /** O app já está enviando por conta própria: o envio agendado não repete. */
        @Volatile var emAndamento = false; private set
        /** Intervalo mínimo entre o envio ao entrar no app e o anterior. */
        private const val MIN_ENTRE_ENVIOS_MS = 10_000L
        private const val ESPERA_URMOBO_MS = 10_000L
        private const val POSICAO_A_CADA_MS = 300_000L
        private const val ESPERA_POSICAO_MS = 20_000L
    }
}
