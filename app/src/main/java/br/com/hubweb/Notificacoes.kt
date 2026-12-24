package br.com.hubweb

import android.content.Context
import android.media.RingtoneManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

// ===================================================================================================================
// Modelo
// ===================================================================================================================

/**
 * De onde vêm as notificações (pop-up e alerta): o app faz POST nesta URL a cada [frequenciaSegundos] (mínimo 15) com os dados
 * do aparelho e mostra o que o servidor devolver. Vem do bloco `notificacoes` da lista ou das Configurações do app.
 */
class NotificacoesConfig(
    val url: String?,
    val token: String? = null,
    val frequenciaSegundos: Int = 60,
    val ativo: Boolean = true,
    /** Espaço máximo (MB) dos áudios guardados no aparelho para tocar sem rede; 0 = não guarda nada (sempre pela rede). */
    val audioCacheMb: Int = CACHE_PADRAO_MB,
) {
    companion object {
        const val MINIMO_SEGUNDOS = 15
        const val CACHE_PADRAO_MB = 50
    }
}

/**
 * Um botão do pop-up. [acao]: "nada" (só fecha) ou "abrirSistema" ([sistema] da lista do HubWeb, em [urlSistema] se houver).
 * [enviar] liga o retorno do clique para [enviarPara] (ou, sem ele, para a `url` do pop-up). [exigirTexto]: só vale com o campo
 * de texto preenchido.
 */
class BotaoNotificacao(
    val texto: String,
    val estilo: String,
    val acao: String,
    val sistema: String?,
    val urlSistema: String?,
    val enviar: Boolean,
    val enviarPara: String?,
    val exigirTexto: Boolean,
    /** Este botão é a confirmação de que a pessoa viu/ouviu: o retorno leva `visto: true` e `vistoEm`. */
    val confirma: Boolean = false,
)

/** Áudio que toca junto com o pop-up ou o alerta: [url] (http/https), [volume] 0 a 100 (do volume de notificação do aparelho), [repeticoes] (0 = repete até fechar). */
class AudioNotificacao(
    val url: String, val volume: Int, val repeticoes: Int, val canal: String = "notificacao",
    /** Baixa o áudio para o aparelho assim que a notificação chega, para tocá-lo sem rede (veja `notificacoes.audioCacheMb`). */
    val guardar: Boolean = true,
)

class CampoTexto(val rotulo: String, val obrigatorio: Boolean, val dica: String?, val multilinha: Boolean)

/** Pop-up: janela por cima do que estiver aberto, com título, mensagem, campo de texto opcional e botões. */
class PopupNotificacao(
    val id: String,
    val titulo: String,
    val mensagem: String,
    /** true = sem X, e tocar fora ou o Voltar não fecham: só um botão (ou o tempo, se houver `fecharEmSegundos`). */
    val fecharSomenteComBotao: Boolean,
    /** Fecha sozinho depois deste tempo (0 = fica até alguém fechar). */
    val fecharEmSegundos: Int,
    val campo: CampoTexto?,
    /** Endpoint que recebe o retorno dos cliques (cada botão pode trocar ou desligar). */
    val url: String?,
    /** Avisar a url também quando o pop-up for fechado sem botão (X, fora, Voltar ou tempo). */
    val enviarAoFechar: Boolean,
    /** Registrar o clique também no endpoint de `eventos` da lista (evento "notificacao"). */
    val registrarEvento: Boolean,
    val botoes: List<BotaoNotificacao>,
    val inicio: Long?,
    val fim: Long?,
    val audio: AudioNotificacao? = null,
)

/** Alerta: faixa no próprio app, como uma notificação do celular, que aparece sozinha nas datas e no intervalo configurados. */
class AlertaNotificacao(
    val id: String,
    val titulo: String?,
    val mensagem: String,
    val inicio: Long?,
    val fim: Long?,
    /** Tempo entre o início de uma exibição e a próxima (0 = aparece uma vez só). */
    val intervaloSegundos: Int,
    /** Tempo na tela (0 = fica até o usuário fechar, ou até o `fim`). */
    val duracaoSegundos: Int,
    val som: Boolean,
    val corFundo: Int?,
    val corTexto: Int?,
    val topo: Boolean,
    /** true = a tela do app diminui (a faixa não cobre nada); false = a faixa fica por cima. */
    val reduzir: Boolean,
    val fechavel: Boolean,
    /** Registrar no endpoint de `eventos` quando o alerta aparece e quando sai (evento "notificacao", `acao` exibido/fechado/tempo/fim). */
    val registrarEvento: Boolean = false,
    val audio: AudioNotificacao? = null,
) {
    fun vale(agora: Long) = (inicio == null || agora >= inicio) && (fim == null || agora <= fim)
}

/** [condicionais]: os itens que vieram com `quando`; [erros]: os com condição que o app não conseguiu ler. */
class RespostaNotificacoes(
    val popups: List<PopupNotificacao>,
    val alertas: List<AlertaNotificacao>,
    val condicionais: List<NotificacaoCondicional> = emptyList(),
    val erros: List<String> = emptyList(),
)

// ===================================================================================================================
// Leitura da resposta do servidor
// ===================================================================================================================

object NotificacoesParser {
    private val VAZIA = RespostaNotificacoes(emptyList(), emptyList())

    /**
     * Aceita: vazio, `{}` ou 204 (nada); um objeto de notificação (`tipo` "popup", o padrão, ou "alerta"); uma lista delas;
     * ou `{"popups": [...], "alertas": [...], "notificacoes": [...]}`. Itens inválidos são ignorados. Lança exceção se não for JSON.
     */
    fun parse(texto: String): RespostaNotificacoes {
        val t = texto.trim().removePrefix("\uFEFF")
        if (t.isEmpty()) return VAZIA
        val popups = ArrayList<PopupNotificacao>()
        val alertas = ArrayList<AlertaNotificacao>()
        val condicionais = ArrayList<NotificacaoCondicional>()
        val erros = ArrayList<String>()
        fun item(o: JSONObject, forcado: String?) {
            if (Condicionais.tem(o)) { // com condição nunca aparece direto: se não der para ler, fica de fora
                if (condicionais.size >= Condicionais.MAXIMO) return
                try {
                    condicionais += Condicionais.regra(o, forcado, UrlVars::canonico)
                } catch (e: Exception) {
                    erros += "${o.optString("id").ifEmpty { "sem id" }.take(100)}: ${e.message ?: e.javaClass.simpleName}"
                }
                return
            }
            val tipo = (forcado ?: o.optString("tipo")).trim().lowercase()
            when (tipo) {
                "alerta" -> parseAlerta(o)?.let { alertas += it }
                // Áudio: com `confirmarVisto` vira um pop-up que só fecha no botão "Visto"; sem, um alerta que só toca e mostra a faixa.
                "audio" -> parseAudio(o.opt("audio"))?.let { a ->
                    if (o.bool("confirmarVisto", false)) parsePopup(o, a, true)?.let { popups += it } else parseAlerta(o, a)?.let { alertas += it }
                }
                else -> parsePopup(o)?.let { popups += it }
            }
        }
        fun lista(a: JSONArray?, forcado: String?) {
            if (a == null) return
            for (i in 0 until a.length()) a.optJSONObject(i)?.let { item(it, forcado) }
        }
        if (t.startsWith("[")) {
            lista(JSONArray(t), null)
        } else {
            val raiz = JSONObject(t)
            val agrupado = raiz.has("popups") || raiz.has("alertas") || raiz.has("notificacoes")
            if (agrupado) {
                lista(raiz.optJSONArray("popups"), "popup")
                lista(raiz.optJSONArray("alertas"), "alerta")
                lista(raiz.optJSONArray("notificacoes"), null)
            } else if (raiz.has("mensagem") || raiz.has("titulo") || raiz.has("audio")) {
                item(raiz, null)
            }
        }
        return RespostaNotificacoes(popups.distinctBy { it.id }, alertas.distinctBy { it.id }, condicionais.distinctBy { it.chave }, erros)
    }

    private fun JSONObject.str(k: String): String? = if (isNull(k)) null else optString(k).trim().takeIf { it.isNotEmpty() }
    private fun JSONObject.bool(k: String, def: Boolean) = if (isNull(k)) def else optBoolean(k, def)
    private fun http(v: String?) = v?.takeIf { it.startsWith("https://", true) || it.startsWith("http://", true) }

    private fun idDe(o: JSONObject, titulo: String, mensagem: String) =
        o.str("id")?.take(120) ?: ("auto-" + sha256Hex("$titulo|$mensagem").take(12))

    /** "audio": "https://.../aviso.mp3" ou {"url", "volume" (0-100, padrão 100), "repetir" (true = até fechar; número = vezes; padrão 1)}. */
    internal fun parseAudio(v: Any?): AudioNotificacao? {
        val canal = when ((v as? JSONObject)?.str("canal")?.lowercase()) { "alarme" -> "alarme"; "midia" -> "midia"; else -> "notificacao" }
        val (url, vol, rep) = when (v) {
            is String -> Triple(v, 100, 1)
            is JSONObject -> Triple(
                v.str("url").orEmpty(), v.optInt("volume", 100).coerceIn(0, 100),
                when (val r = v.opt("repetir")) { true -> 0; is Number -> r.toInt().coerceIn(1, 20); else -> 1 },
            )
            else -> return null
        }
        val guardar = (v as? JSONObject)?.bool("guardar", true) ?: true
        return http(url.trim().takeIf { it.isNotEmpty() })?.let { AudioNotificacao(it, vol, rep, canal, guardar) }
    }

    private fun parsePopup(o: JSONObject, audioForcado: AudioNotificacao? = null, visto: Boolean = false): PopupNotificacao? {
        val audio = audioForcado ?: parseAudio(o.opt("audio"))
        val titulo = o.str("titulo").orEmpty().take(120)
        val mensagem = o.str("mensagem").orEmpty().take(2000).ifEmpty { if (audio != null && titulo.isEmpty()) "Mensagem de áudio" else "" }
        if (titulo.isEmpty() && mensagem.isEmpty()) return null
        val campo = o.optJSONObject("campoTexto")?.let {
            CampoTexto(it.str("rotulo")?.take(80) ?: "Resposta", it.bool("obrigatorio", false), it.str("dica")?.take(80), it.bool("multilinha", false))
        }
        val botoes = o.optJSONArray("botoes")?.let { a ->
            (0 until a.length()).mapNotNull { i ->
                val b = a.optJSONObject(i) ?: return@mapNotNull null
                val texto = b.str("texto")?.take(40) ?: return@mapNotNull null
                val enviar = b.bool("enviar", true)
                BotaoNotificacao(
                    texto = texto,
                    estilo = when (b.str("estilo")?.lowercase()) { "primario", "principal" -> "primario"; "perigo" -> "perigo"; else -> "normal" },
                    acao = if (b.str("acao")?.equals("abrirSistema", true) == true && b.str("sistema") != null) "abrirSistema" else "nada",
                    sistema = b.str("sistema"),
                    urlSistema = http(b.str("urlSistema")),
                    enviar = enviar,
                    enviarPara = http(b.str("enviarPara")),
                    exigirTexto = b.bool("exigirTexto", campo?.obrigatorio == true && enviar),
                    confirma = b.bool("confirma", false),
                )
            }
        }.orEmpty().ifEmpty {
            if (visto) listOf(BotaoNotificacao(o.str("textoBotao")?.take(40) ?: "Visto", "primario", "nada", null, null, true, null, false, confirma = true))
            else listOf(BotaoNotificacao(o.str("textoBotao")?.take(40) ?: "OK", "primario", "nada", null, null, true, null, campo?.obrigatorio == true))
        }
        return PopupNotificacao(
            id = idDe(o, titulo, mensagem), titulo = titulo, mensagem = mensagem,
            fecharSomenteComBotao = o.bool("fecharSomenteComBotao", visto),
            fecharEmSegundos = o.optInt("fecharEmSegundos", 0).coerceIn(0, 86_400),
            campo = campo, url = http(o.str("url")),
            enviarAoFechar = o.bool("enviarAoFechar", true),
            registrarEvento = o.bool("registrarEvento", false),
            botoes = botoes,
            inicio = LeitorLista.parseData(o.str("inicio"), false), fim = LeitorLista.parseData(o.str("fim"), true),
            audio = audio,
        )
    }

    private fun cor(v: String?): Int? = v?.let { runCatching { android.graphics.Color.parseColor(it) }.getOrNull() }

    private fun parseAlerta(o: JSONObject, audioForcado: AudioNotificacao? = null): AlertaNotificacao? {
        val audio = audioForcado ?: parseAudio(o.opt("audio"))
        val mensagem = (o.str("mensagem") ?: if (audio != null) (o.str("titulo") ?: "Mensagem de áudio") else null)?.take(500) ?: return null
        val titulo = o.str("titulo")?.take(120)
        val intervalo = o.optInt("intervaloSegundos", 0).coerceIn(0, 86_400).let { if (it in 1..4) 5 else it }
        return AlertaNotificacao(
            id = idDe(o, titulo.orEmpty(), mensagem), titulo = titulo, mensagem = mensagem,
            inicio = LeitorLista.parseData(o.str("inicio"), false), fim = LeitorLista.parseData(o.str("fim"), true),
            intervaloSegundos = intervalo,
            duracaoSegundos = o.optInt("duracaoSegundos", 8).coerceIn(0, 3_600),
            som = o.bool("som", false),
            corFundo = cor(o.str("corFundo")), corTexto = cor(o.str("corTexto")),
            topo = o.str("posicao")?.lowercase() != "baixo",
            reduzir = o.str("modo")?.lowercase() == "reduzir",
            fechavel = o.bool("fechavel", true),
            registrarEvento = o.bool("registrarEvento", false),
            audio = audio,
        )
    }
}

/**
 * Áudios das notificações guardados no aparelho (pasta própria do app). O download começa quando a notificação chega, então
 * toca mesmo sem rede e com a tela apagada. Passando de [limiteMb], os menos usados saem primeiro.
 */
class AudioCache(ctx: Context) {
    private val dir = java.io.File(ctx.filesDir, "audio-notificacoes")
    private val baixando = HashSet<String>()
    private val falhouEm = HashMap<String, Long>()

    private fun arquivo(url: String) = java.io.File(dir, sha256Hex(url).take(32) + ".audio")

    /** O arquivo guardado deste endereço, ou null se ainda não há. Marca como usado agora (sai por último na poda). */
    fun local(url: String): java.io.File? = arquivo(url).takeIf { it.isFile && it.length() > 0 }?.also { runCatching { it.setLastModified(System.currentTimeMillis()) } }

    /** Baixa [url] em segundo plano para a pasta (se ainda não está lá), com o limite de tamanho [limiteMb]; erro tenta de novo só depois de 5 min. */
    fun baixar(url: String, cabecalhos: Map<String, String>, limiteMb: Int, aoTerminar: (String?) -> Unit = {}) {
        if (limiteMb <= 0 || local(url) != null) return
        synchronized(this) {
            if (url in baixando) return
            if (System.currentTimeMillis() - (falhouEm[url] ?: 0L) < 300_000L) return
            baixando += url
        }
        thread(name = "hubweb-audio") {
            var erro: String? = null
            val tmp = java.io.File(dir, sha256Hex(url).take(32) + ".tmp")
            try {
                dir.mkdirs()
                val conn = URL(url).openConnection() as HttpURLConnection
                try {
                    conn.connectTimeout = 10_000
                    conn.readTimeout = 30_000
                    cabecalhos.forEach { (k, v) -> conn.setRequestProperty(k, v) }
                    val limite = limiteMb * 1_048_576L
                    if (conn.responseCode !in 200..299) throw IllegalStateException("HTTP ${conn.responseCode}")
                    if (conn.contentLengthLong > limite) throw IllegalStateException("maior que audioCacheMb ($limiteMb MB)")
                    var total = 0L
                    conn.inputStream.use { entrada ->
                        tmp.outputStream().use { saida ->
                            val buf = ByteArray(16_384)
                            while (true) {
                                val n = entrada.read(buf)
                                if (n < 0) break
                                total += n
                                if (total > limite) throw IllegalStateException("maior que audioCacheMb ($limiteMb MB)")
                                saida.write(buf, 0, n)
                            }
                        }
                    }
                    if (total == 0L) throw IllegalStateException("arquivo vazio")
                    if (!tmp.renameTo(arquivo(url))) throw IllegalStateException("não deu para gravar")
                    podar(limite)
                } finally {
                    conn.disconnect()
                }
            } catch (e: Exception) {
                erro = e.message ?: e.javaClass.simpleName
                runCatching { tmp.delete() }
            }
            synchronized(this) { baixando -= url; if (erro != null) falhouEm[url] = System.currentTimeMillis() else falhouEm.remove(url) }
            aoTerminar(erro)
        }
    }

    /** Apaga os menos usados até caber em [limite] bytes. */
    private fun podar(limite: Long) {
        val arqs = dir.listFiles { f -> f.name.endsWith(".audio") }?.sortedBy { it.lastModified() } ?: return
        var total = arqs.sumOf { it.length() }
        for (f in arqs) {
            if (total <= limite) break
            total -= f.length()
            f.delete()
        }
    }

    /** Quantos arquivos e quantos bytes estão guardados (telemetria). */
    fun resumo(): Pair<Int, Long> {
        val arqs = dir.listFiles { f -> f.name.endsWith(".audio") } ?: return 0 to 0L
        return arqs.size to arqs.sumOf { it.length() }
    }
}

/** Toca o áudio de uma notificação (MediaPlayer, em fluxo pela rede). Um de cada vez; [parar] interrompe. */
class AudioNotificacaoPlayer(private val ctx: Context) {
    private var mp: android.media.MediaPlayer? = null
    private var tocadas = 0

    /** [local]: cópia guardada no aparelho (toca dela, sem rede); null = toca pela rede. */
    fun tocar(a: AudioNotificacao, cabecalhos: Map<String, String>, local: java.io.File? = null, aoComecar: () -> Unit = {}, aoFalhar: (String) -> Unit) {
        parar()
        val p = android.media.MediaPlayer()
        mp = p
        tocadas = 0
        try {
            p.setAudioAttributes(
                android.media.AudioAttributes.Builder()
                    .setUsage(
                        when (a.canal) {
                            "alarme" -> android.media.AudioAttributes.USAGE_ALARM
                            "midia" -> android.media.AudioAttributes.USAGE_MEDIA
                            else -> android.media.AudioAttributes.USAGE_NOTIFICATION
                        },
                    )
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC).build(),
            )
            runCatching { p.setWakeMode(ctx, android.os.PowerManager.PARTIAL_WAKE_LOCK) } // com a tela apagada o áudio não corta
            if (local != null) p.setDataSource(local.absolutePath) else p.setDataSource(ctx, android.net.Uri.parse(a.url), cabecalhos)
            val v = a.volume / 100f
            p.setVolume(v, v)
            p.isLooping = a.repeticoes == 0
            p.setOnPreparedListener { it.start(); aoComecar() }
            p.setOnCompletionListener { m ->
                tocadas++
                if (a.repeticoes > 1 && tocadas < a.repeticoes) m.start() else parar()
            }
            p.setOnErrorListener { _, what, extra -> aoFalhar("erro $what/$extra"); parar(); true }
            p.prepareAsync()
        } catch (e: Exception) {
            aoFalhar(e.message ?: e.javaClass.simpleName)
            parar()
        }
    }

    fun parar() {
        val p = mp ?: return
        mp = null
        runCatching { p.stop() }
        runCatching { p.release() }
    }
}

// ===================================================================================================================
// Controle: consulta o servidor, guarda a fila de pop-ups e agenda os alertas
// ===================================================================================================================

class Notificacoes(
    private val ctx: Context,
    private val prefs: Prefs,
    private val repo: ConfigRepo,
    private val telemetry: Telemetry,
    /** Abre um sistema da lista (nome, url opcional); devolve o motivo se não deu, ou null. */
    private val abrirSistema: (String, String?) -> String?,
) {
    companion object {
        const val CARREGANDO = "carregando o áudio"
        const val CONSULTANDO = "consultando"
        const val NA_FILA = "aguardando"
        /** Começo do id das que vêm do comando `notificar`. */
        private const val COMANDO = "comando:"
    }

    private val handler = Handler(Looper.getMainLooper())
    private val PREFIXO = Condicionais.PREFIXO
    /** O id como o servidor o conhece (sem o prefixo interno das condicionais). */
    private fun idPublico(id: String) = id.removePrefix(PREFIXO).removePrefix(COMANDO)
    /** Não veio da consulta ao servidor: ele não sabe dela, e ela não entra nas já vistas. */
    private fun interna(id: String) = id.startsWith(PREFIXO) || id.startsWith(COMANDO)

    /** Pop-up na tela agora (null = nenhum). */
    var popup by mutableStateOf<PopupNotificacao?>(null); private set
    /** Alerta na tela agora (null = nenhum). */
    var alerta by mutableStateOf<AlertaNotificacao?>(null); private set
    /** Altura da faixa do alerta quando ele reduz a tela do app (0 = não reduz). */
    var alturaReduzida by mutableStateOf(0.dp)
    var status by mutableStateOf<String?>(null); private set

    private val fila = ArrayDeque<PopupNotificacao>()
    /** A última resposta com alertas ou condições fica guardada: continua valendo sem rede e depois de reabrir o app. */
    private val guardado = runCatching { NotificacoesParser.parse(prefs.notifAlertasJson) }.getOrNull()
    private var alertas: List<AlertaNotificacao> = guardado?.alertas.orEmpty()
    private var regras: List<NotificacaoCondicional> = guardado?.condicionais.orEmpty()
    /** Itens com condição que o app não conseguiu ler, na última resposta. */
    var errosCondicionais by mutableStateOf(guardado?.erros.orEmpty()); private set
    private val proxima = HashMap<String, Long>()
    private var exibidoEm = 0L
    private val player = AudioNotificacaoPlayer(ctx)
    private val cacheAudio = AudioCache(ctx)
    /** Quem está com o áudio ("popup:<id>" ou "alerta:<id>"), para só parar o que é seu. */
    private var audioDono: String? = null
    private var consultando = false
    private var ultimaConsulta = 0L
    /** Estado da consulta, para a telemetria: quando deu certo pela última vez (ms) e o último erro (null = sem erro). */
    private var consultadoEm = 0L
    private var ultimoErro: String? = null
    private var rodando = false

    /** Notificações condicionais: o estado de cada regra e os alertas esperando a vez de aparecer. */
    private val estados = HashMap<String, EstadoCondicional>()
    private val alertasCondicionais = LinkedHashMap<String, AlertaNotificacao>()
    private var segundos = 0

    /** Configuração em vigor: o bloco `notificacoes` da lista (precisa de `url` e de `ativo` ligado); null = não consulta. */
    fun config(): NotificacoesConfig? = repo.notificacoes?.takeIf { it.ativo && it.url != null }

    /** A consulta periódica está parada, à espera do aviso da telemetria? A primeira, ao abrir o app, sai sempre. */
    var suspensa: () -> Boolean = { false }
    private var primeira = true

    private val ciclo = object : Runnable {
        override fun run() {
            val c = config()
            if (c != null && !repo.removido && (primeira || !suspensa())) consultar(c)
            primeira = false
            handler.postDelayed(this, (c?.frequenciaSegundos ?: 10) * 1000L)
        }
    }

    private val segundo = object : Runnable {
        override fun run() {
            if (segundos++ % 5 == 0) avancarCondicionais()
            avancarAlertas()
            handler.postDelayed(this, 1000)
        }
    }

    /** Liga a consulta e os alertas (app em primeiro plano). */
    fun iniciar() {
        rodando = true
        primeira = true
        segundos = 0
        handler.removeCallbacks(ciclo); handler.removeCallbacks(segundo)
        handler.post(ciclo); handler.post(segundo)
    }

    fun parar() {
        rodando = false
        pararAudio(null)
        handler.removeCallbacks(ciclo); handler.removeCallbacks(segundo)
    }

    /** A configuração mudou (Configurações ou lista): consulta já, com o novo endereço e a nova frequência. */
    fun reiniciar() { if (rodando) iniciar() }

    // ---------------------------------------------------------------- consulta

    private fun consultar(c: NotificacoesConfig) {
        val url = c.url ?: return
        val agora = SystemClock.elapsedRealtime()
        if (consultando || agora - ultimaConsulta < 5_000) return
        consultando = true
        ultimaConsulta = agora
        val corpo = runCatching { JSONObject(String(DeviceInfo.corpoPost(ctx), Charsets.UTF_8)) }.getOrDefault(JSONObject())
        prefs.notifVistos.lastOrNull { !it.startsWith("alerta:") }?.let { corpo.put("ultimaNotificacao", it) }
        thread(name = "hubweb-notificacoes") {
            val r: Result<String> = try {
                val conn = URL(url).openConnection() as HttpURLConnection
                try {
                    conn.connectTimeout = 10_000
                    conn.readTimeout = 15_000
                    conn.requestMethod = "POST"
                    conn.doOutput = true
                    conn.setRequestProperty("Accept", "application/json")
                    conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    if (!c.token.isNullOrBlank() && url.startsWith("https://", true)) conn.setRequestProperty("Authorization", "Bearer ${c.token}")
                    val t0 = System.currentTimeMillis()
                    conn.outputStream.use { it.write(corpo.toString().toByteArray(Charsets.UTF_8)) }
                    val code = conn.responseCode
                    if (code in 200..299) Relogio.atualizar(conn.getHeaderFieldDate("Date", 0L), t0, System.currentTimeMillis())
                    when {
                        code == 204 -> Result.success("")
                        code !in 200..299 -> Result.failure(IllegalStateException("HTTP $code"))
                        else -> {
                            val bytes = conn.inputStream.use { it.readBytes() }
                            if (bytes.size > 1_000_000) Result.failure(IllegalStateException("resposta muito grande"))
                            else Result.success(String(bytes, Charsets.UTF_8))
                        }
                    }
                } finally {
                    conn.disconnect()
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
            handler.post {
                consultando = false
                aplicar(r)
                val espera = esperaConsulta
                esperaConsulta = null
                espera?.invoke(ultimoErro?.let { "falhou: $it" } ?: Comandos.OK)
            }
        }
    }

    private fun aplicar(r: Result<String>) {
        val hora = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        val texto = r.getOrElse {
            ultimoErro = it.message ?: it.javaClass.simpleName
            status = "Notificações: falha às $hora ($ultimoErro)"; return
        }
        val resp = try { NotificacoesParser.parse(texto) } catch (e: Exception) {
            ultimoErro = "resposta inválida: ${e.message?.take(60)}"
            status = "Notificações: resposta inválida às $hora (${e.message?.take(60)})"
            AppLog.historico("notificações → resposta inválida: ${e.message?.take(100)}")
            return
        }
        consultadoEm = System.currentTimeMillis()
        ultimoErro = null
        // O servidor manda o conjunto de alertas valendo agora: o que não vier mais, sai.
        alertas = resp.alertas
        regras = resp.condicionais
        if (resp.erros != errosCondicionais) resp.erros.forEach { AppLog.historico("notificação condicional ignorada: ${it.take(150)}") }
        errosCondicionais = resp.erros
        prefs.notifAlertasJson = if (resp.alertas.isEmpty() && resp.condicionais.isEmpty()) "" else texto
        alerta?.let { a -> if (!interna(a.id) && resp.alertas.none { it.id == a.id }) ocultarAlerta() }
        val vistos = prefs.notifVistos.toSet()
        val agora = Relogio.agora() // hora do servidor
        for (p in resp.popups) {
            if (interna(p.id) || p.id in vistos || p.id == popup?.id || fila.any { it.id == p.id }) continue
            if ((p.inicio != null && agora < p.inicio) || (p.fim != null && agora > p.fim)) continue
            fila.addLast(p)
        }
        status = "Notificações: consultado às $hora (${resp.popups.size} pop-up, ${resp.alertas.size} alerta, ${resp.condicionais.size} condicional)"
        guardarAudios(resp)
        avancarCondicionais() // já avalia o que chegou e tira o que o servidor deixou de mandar
    }

    // ---------------------------------------------------------------- áudio

    /** O token da consulta vai também no áudio, se ele estiver no mesmo servidor e por https. */
    private fun cabecalhosAudio(url: String): Map<String, String> {
        val c = config()
        val mesmoServidor = c?.url != null && runCatching { URL(c.url).host.equals(URL(url).host, true) }.getOrDefault(false)
        return if (!c?.token.isNullOrBlank() && url.startsWith("https://", true) && mesmoServidor) mapOf("Authorization" to "Bearer ${c?.token}") else emptyMap()
    }

    /** Baixa para o aparelho os áudios das notificações que chegaram (se `guardar` e `notificacoes.audioCacheMb` > 0). */
    private fun guardarAudios(resp: RespostaNotificacoes) {
        val mb = (repo.notificacoes ?: return).audioCacheMb
        if (mb <= 0) return
        (resp.popups.mapNotNull { it.audio } + resp.alertas.mapNotNull { it.audio } + resp.condicionais.mapNotNull { it.audio }).filter { it.guardar }.distinctBy { it.url }.forEach { a ->
            cacheAudio.baixar(a.url, cabecalhosAudio(a.url), mb) { erro ->
                handler.post { AppLog.historico("áudio de notificação → " + (if (erro == null) "guardado no aparelho" else "não guardado: $erro") + " (${a.url.substringBefore('?').takeLast(60)})") }
            }
        }
    }

    private fun tocarAudio(dono: String, a: AudioNotificacao) {
        responderComando("interrompido")
        audioDono = dono
        val local = if (a.guardar && (repo.notificacoes?.audioCacheMb ?: 0) > 0) cacheAudio.local(a.url) else null
        player.tocar(a, cabecalhosAudio(a.url), local = local) { motivo -> AppLog.historico("notificação $dono → áudio falhou: $motivo") }
    }

    /** Para o áudio de [dono] (null = qualquer um). */
    private fun pararAudio(dono: String?) {
        if (dono == null || audioDono == dono) { player.parar(); audioDono = null; responderComando("interrompido") }
    }

    /** Quem espera o resultado de `tocarAudio`. */
    private var esperaAudio: ((String) -> Unit)? = null
    private fun responderComando(r: String) { val f = esperaAudio; esperaAudio = null; f?.invoke(r) }

    /** Comando `tocarAudio`: toca uma vez, pelo volume de notificação. [aoFim] recebe `ok` quando o som começa. */
    fun tocarComando(url: String, aoFim: (String) -> Unit): String {
        pararAudio(null)
        audioDono = "comando"
        esperaAudio = aoFim
        player.tocar(AudioNotificacao(url, 100, 1), cabecalhosAudio(url), aoComecar = { responderComando(Comandos.OK) }) { responderComando("falhou: $it") }
        // Sem resposta do endereço, o Android fica tentando por minutos.
        handler.postDelayed({ if (esperaAudio === aoFim) { responderComando("falhou: não começou a tocar em 30 s"); pararAudio("comando") } }, 30_000)
        return CARREGANDO
    }

    // ---------------------------------------------------------------- comandos da administração

    private var esperaConsulta: ((String) -> Unit)? = null

    /** Comando `consultarNotificacoes`: pergunta ao servidor sem esperar a frequência. */
    fun consultarAgora(aoFim: (String) -> Unit): String {
        val c = config() ?: return "a lista não tem notificacoes com url"
        if (!rodando) return "o app não está na tela"
        if (!consultando) { ultimaConsulta = 0L; consultar(c) }
        esperaConsulta = aoFim
        return CONSULTANDO
    }

    /** Consulta porque a telemetria avisou que há notificação nova; false = não começou. */
    fun buscarPorAviso(fim: (Boolean) -> Unit): Boolean {
        val c = config() ?: return false
        if (!rodando || consultando || esperaConsulta != null) return false
        ultimaConsulta = 0L
        esperaConsulta = { fim(it == Comandos.OK) }
        consultar(c)
        return true
    }

    /** Quem mandou cada `notificar`, e se é para tocar quando aparecer. */
    private class Pedido(val som: Boolean, val aoFim: (String) -> Unit)
    private val pedidos = HashMap<String, Pedido>()
    private val alertasComando = ArrayDeque<AlertaNotificacao>()

    /**
     * Comando `notificar`: entra na fila e aparece assim que o app estiver na tela. [aoFim] recebe `exibida` (faixa) ou o que
     * a pessoa fez com o pop-up.
     */
    fun notificar(c: Comando, aoFim: (String) -> Unit): String {
        if (pedidos.size >= 20) return "há notificações demais esperando"
        val id = COMANDO + c.id
        pedidos[id] = Pedido(c.som, aoFim)
        if (c.popup) {
            val textos = c.botoes.ifEmpty { listOf(if (c.pedirTexto) "Enviar" else "OK") }
            fila.addLast(PopupNotificacao(
                id = id, titulo = c.titulo, mensagem = c.texto, fecharSomenteComBotao = true, fecharEmSegundos = c.segundos,
                campo = if (c.pedirTexto) CampoTexto("Resposta", false, null, true) else null, url = null, enviarAoFechar = false, registrarEvento = false,
                botoes = textos.mapIndexed { i, t -> BotaoNotificacao(t, if (i == 0) "primario" else "normal", "nada", null, null, false, null, false) },
                inicio = null, fim = null,
            ))
            if (rodando) handler.post { proximoPopup() }
        } else {
            alertasComando.addLast(AlertaNotificacao(
                id = id, titulo = c.titulo.ifEmpty { null }, mensagem = c.texto.take(500), inicio = null, fim = null, intervaloSegundos = 0,
                duracaoSegundos = c.segundos.takeIf { it > 0 } ?: 8, som = c.som, corFundo = null, corTexto = null, topo = true, reduzir = false, fechavel = true,
            ))
        }
        return NA_FILA
    }

    private fun tocarToque() { runCatching { RingtoneManager.getRingtone(ctx, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))?.play() } }

    /** Comando `fecharAvisos`: o pop-up e o alerta da tela, e o áudio. O pop-up conta como fechado sem botão. */
    fun fecharNaTela(): Boolean {
        val havia = popup != null || alerta != null || audioDono != null
        if (alerta != null) ocultarAlerta("fechado")
        pararAudio(null)
        if (popup != null) responder(null, "", "fechado")
        return havia
    }

    // ---------------------------------------------------------------- pop-up

    private fun proximoPopup() {
        if (popup != null) return
        val p = fila.removeFirstOrNull() ?: return
        popup = p
        p.audio?.let { tocarAudio("popup:${p.id}", it) }
        if (pedidos[p.id]?.som == true) tocarToque()
        AppLog.historico("notificação ${p.id} → pop-up exibido: ${p.titulo.ifEmpty { p.mensagem }.take(60)}")
        if (p.registrarEvento) {
            telemetry.sendEvent(
                "notificacao", "", "", "pop-up exibido", null, null,
                JSONObject().put("id", idPublico(p.id)).put("titulo", p.titulo).put("tipo", "popup").put("acao", "exibido"),
            )
        }
    }

    /**
     * O usuário clicou num botão ([botao] != null) ou o pop-up fechou sem botão ([motivo] "fechado" ou "tempo").
     * Faz a ação do botão, manda o retorno (se estiver ligado) e passa para o próximo pop-up.
     */
    fun responder(botao: BotaoNotificacao?, texto: String, motivo: String) {
        val p = popup ?: return
        popup = null
        pararAudio("popup:${p.id}")
        if (p.id.startsWith(PREFIXO)) estados[p.id]?.fechar(SystemClock.elapsedRealtime())
        else if (!interna(p.id)) prefs.notifVistos = prefs.notifVistos + p.id
        var resumo = if (botao != null) "botão \"${botao.texto}\"" else if (motivo == "tempo") "fechou por tempo" else "fechado sem botão"
        if (botao?.acao == "abrirSistema") {
            val erro = abrirSistema(botao.sistema.orEmpty(), botao.urlSistema)
            resumo += if (erro == null) " · abriu ${botao.sistema}" else " · não abriu ${botao.sistema}: $erro"
        }
        if (p.id.startsWith(COMANDO)) {
            val fim = if (botao != null) "respondeu: ${botao.texto}" else if (motivo == "tempo") "fechou sem resposta" else "fechada pela administração"
            pedidos.remove(p.id)?.aoFim?.invoke(fim + if (botao != null && texto.isNotBlank()) " · ${texto.trim().take(500)}" else "")
            proximoPopup()
            return
        }
        val destino = if (botao != null) (if (botao.enviar) botao.enviarPara ?: p.url else null) else if (p.enviarAoFechar) p.url else null
        if (destino != null) {
            val c = config()
            val base = c?.url
            val token = c?.token?.takeIf { base != null && runCatching { URL(base).host.equals(URL(destino).host, true) }.getOrDefault(false) }
            telemetry.enviarPayload(destino, token, "notificacao", payload(p, botao, texto, motivo), "notificação ${p.id} ($resumo)")
        } else {
            AppLog.historico("notificação ${p.id} → $resumo")
        }
        if (p.registrarEvento) {
            val extra = JSONObject().put("id", idPublico(p.id)).put("titulo", p.titulo).put("acao", if (botao != null) "botao" else motivo)
            if (botao != null) extra.put("botao", botao.texto)
            if (botao?.confirma == true) extra.put("visto", true)
            if (texto.isNotEmpty()) extra.put("texto", texto)
            telemetry.sendEvent("notificacao", botao?.sistema.orEmpty(), "", resumo, null, null, extra)
        }
        proximoPopup()
    }

    private fun payload(p: PopupNotificacao, botao: BotaoNotificacao?, texto: String, motivo: String) = JSONObject().apply {
        put("id", idPublico(p.id))
        put("tipo", "popup")
        put("titulo", p.titulo)
        put("acao", if (botao != null) "botao" else motivo)
        if (botao != null) put("botao", JSONObject().put("indice", p.botoes.indexOf(botao)).put("texto", botao.texto))
        if (botao?.confirma == true) {
            put("visto", true) // a pessoa confirmou que viu/ouviu
            put("vistoEm", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(Date()))
        }
        if (p.campo != null) put("texto", texto)
        put("timestamp", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).format(Date()))
        put("dispositivo", runCatching { JSONObject(String(DeviceInfo.corpoPost(ctx), Charsets.UTF_8)).getJSONObject("dispositivo") }.getOrDefault(JSONObject()))
    }

    // ---------------------------------------------------------------- condicionais

    /** Avalia as condições com os valores atuais do aparelho: mostra as que passaram a valer e tira as que deixaram. */
    private fun avancarCondicionais() {
        val valendo = if (repo.removido || config() == null) emptyList() else regras
        UrlVars.amostrarRede(ctx)
        val chaves = valendo.map { it.chave }.toSet()
        estados.keys.filter { it !in chaves }.forEach { estados.remove(it); retirar(it) }
        val valor = { nome: String, arg: String? -> UrlVars.valorAtual(ctx, nome, arg) }
        val agora = Relogio.agora()
        for (r in valendo) {
            val estado = estados.getOrPut(r.chave) { EstadoCondicional() }
            val noPrazo = (r.inicio == null || agora >= r.inicio) && (r.fim == null || agora <= r.fim)
            val relogio = SystemClock.elapsedRealtime()
            val ativa = if (noPrazo) {
                estado.avaliar(relogio, r.quando.verdadeira(valor), r.ate?.verdadeira(valor), r.duranteSegundos * 1000L)
            } else {
                estado.zerar(); false
            }
            if (!ativa) { retirar(r.chave); continue }
            if (!estado.deveMostrar(relogio, r.repetirMinutos * 60_000L)) continue
            val nova = r.montar { UrlVars.expandir(it, ctx, null, paraUrl = false) }
            nova.popups.firstOrNull()?.let { p -> if (popup?.id != p.id && fila.none { it.id == p.id }) fila.addLast(p) }
            nova.alertas.firstOrNull()?.let { alertasCondicionais[it.id] = it }
            estado.mostrar()
        }
        proximoPopup()
    }

    /** A condição deixou de valer (ou a regra saiu da lista): tira a notificação da tela e das filas. */
    private fun retirar(chave: String) {
        fila.removeAll { it.id == chave }
        alertasCondicionais.remove(chave)
        if (alerta?.id == chave) ocultarAlerta("fim")
        val p = popup?.takeIf { it.id == chave } ?: return
        popup = null
        pararAudio("popup:$chave")
        AppLog.historico("notificação $chave → fechada: a condição deixou de valer")
        if (p.registrarEvento) {
            telemetry.sendEvent(
                "notificacao", "", "", "pop-up fim", null, null,
                JSONObject().put("id", idPublico(p.id)).put("titulo", p.titulo).put("tipo", "popup").put("acao", "fim"),
            )
        }
        proximoPopup()
    }

    // ---------------------------------------------------------------- alertas

    private fun avancarAlertas() {
        val agora = Relogio.agora() // hora do servidor
        val atual = alerta
        if (atual != null) {
            val acabou = (atual.duracaoSegundos > 0 && SystemClock.elapsedRealtime() - exibidoEm >= atual.duracaoSegundos * 1000L) || !atual.vale(agora)
            if (acabou) ocultarAlerta(if (atual.vale(agora)) "tempo" else "fim")
            return
        }
        val vistos = prefs.notifVistos
        val doServidor = alertas.firstOrNull { it.vale(agora) && (proxima[it.id] ?: 0L) <= SystemClock.elapsedRealtime() && "alerta:${it.id}" !in vistos }
        val a = alertasComando.removeFirstOrNull() ?: doServidor ?: alertasCondicionais.keys.firstOrNull()?.let { alertasCondicionais.remove(it) } ?: return
        alerta = a
        exibidoEm = SystemClock.elapsedRealtime()
        if (interna(a.id)) {
            // quem decide quando um alerta condicional volta é a regra (avancarCondicionais)
        } else if (a.intervaloSegundos > 0) {
            proxima[a.id] = exibidoEm + a.intervaloSegundos * 1000L
        } else {
            proxima[a.id] = Long.MAX_VALUE
            prefs.notifVistos = vistos + "alerta:${a.id}" // alerta de uma exibição só: não volta depois de reabrir o app
        }
        a.audio?.let { tocarAudio("alerta:${a.id}", it) }
        if (a.som) tocarToque()
        pedidos.remove(a.id)?.aoFim?.invoke("exibida")
        AppLog.historico("notificação ${a.id} → alerta exibido: ${a.mensagem.take(60)}")
        if (a.registrarEvento) registrarAlerta(a, "exibido")
    }

    private fun registrarAlerta(a: AlertaNotificacao, acao: String) {
        telemetry.sendEvent(
            "notificacao", "", "", "alerta $acao", null, null,
            JSONObject().put("id", idPublico(a.id)).put("titulo", a.titulo.orEmpty()).put("tipo", "alerta").put("acao", acao),
        )
    }

    /** Tira o alerta da tela. [motivo]: "fechado" (o usuário), "tempo" (acabou a duração) ou "fim" (passou do `fim`); sem motivo, não registra. */
    fun ocultarAlerta(motivo: String? = null) {
        val a = alerta
        alerta = null; alturaReduzida = 0.dp
        if (a != null) pararAudio("alerta:${a.id}")
        if (a != null && a.id.startsWith(PREFIXO)) estados[a.id]?.fechar(SystemClock.elapsedRealtime())
        if (motivo != null && a != null && a.registrarEvento) registrarAlerta(a, motivo)
    }

    /** Estado para a telemetria (bloco `notificacoes`). */
    fun estadoJson(): JSONObject {
        val nulo = JSONObject.NULL
        val c = repo.notificacoes
        val agora = Relogio.agora()
        return JSONObject().apply {
            put("estado", when {
                c == null || c.url == null -> "sem_bloco"
                !c.ativo -> "desligadas"
                else -> "ligadas"
            })
            put("frequenciaSegundos", if (c?.url != null && c.ativo) c.frequenciaSegundos else nulo)
            put("ultimaConsultaEm", if (consultadoEm > 0) DeviceStats.iso(consultadoEm) else nulo)
            put("erro", ultimoErro ?: nulo)
            put("alertasAtivos", alertas.count { it.vale(agora) })
            put("condicionais", regras.size)
            put("condicionaisAtivas", org.json.JSONArray(estados.filterValues { it.ativa }.keys.map { idPublico(it) }))
            put("condicionaisComErro", org.json.JSONArray(errosCondicionais))
            put("popupNaTela", popup?.id?.let { idPublico(it) } ?: nulo)
            put("popupsNaFila", fila.size)
            val (arqs, bytes) = cacheAudio.resumo()
            put("audioGuardado", JSONObject().put("arquivos", arqs).put("bytes", bytes).put("limiteMb", c?.audioCacheMb ?: NotificacoesConfig.CACHE_PADRAO_MB))
            put("ultimoPopup", prefs.notifVistos.lastOrNull { !it.startsWith("alerta:") } ?: nulo)
        }
    }
}

// ===================================================================================================================
// Telas
// ===================================================================================================================

/** O pop-up, por cima de tudo (janela própria). */
@Composable
fun NotificacaoPopup(p: PopupNotificacao, onBotao: (BotaoNotificacao, String) -> Unit, onFechar: (String) -> Unit) {
    var texto by remember(p.id) { mutableStateOf("") }
    var faltaTexto by remember(p.id) { mutableStateOf(false) }
    var restante by remember(p.id) { mutableStateOf(p.fecharEmSegundos) }
    LaunchedEffect(p.id) {
        if (p.fecharEmSegundos > 0) {
            while (restante > 0) { delay(1000); restante-- }
            onFechar("tempo")
        }
    }
    val livre = !p.fecharSomenteComBotao
    Dialog(
        onDismissRequest = { if (livre) onFechar("fechado") },
        properties = DialogProperties(dismissOnBackPress = livre, dismissOnClickOutside = livre),
    ) {
        Surface(shape = RoundedCornerShape(16.dp), tonalElevation = 6.dp) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Default.Notifications, null, tint = MaterialTheme.colorScheme.primary)
                    Text(p.titulo, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    if (livre) IconButton(onClick = { onFechar("fechado") }) { Icon(Icons.Default.Close, "Fechar") }
                }
                if (p.mensagem.isNotEmpty()) Text(p.mensagem, style = MaterialTheme.typography.bodyMedium)
                p.campo?.let { c ->
                    OutlinedTextField(
                        value = texto, onValueChange = { texto = it; faltaTexto = false },
                        label = { Text(c.rotulo + if (c.obrigatorio) "" else " (opcional)") },
                        placeholder = if (c.dica != null) ({ Text(c.dica) }) else null,
                        singleLine = !c.multilinha, isError = faltaTexto,
                        supportingText = if (faltaTexto) ({ Text("Preencha este campo antes de continuar.") }) else null,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (p.fecharEmSegundos > 0) {
                    Text("Fecha sozinho em $restante s", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val clique = { b: BotaoNotificacao ->
                    if (b.exigirTexto && texto.isBlank()) faltaTexto = true else onBotao(b, texto.trim())
                }
                if (p.botoes.size > 3) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        p.botoes.forEach { b -> BotaoDoPopup(b, Modifier.fillMaxWidth()) { clique(b) } }
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                        p.botoes.forEach { b -> BotaoDoPopup(b, Modifier) { clique(b) } }
                    }
                }
            }
        }
    }
}

@Composable
private fun BotaoDoPopup(b: BotaoNotificacao, modifier: Modifier, onClick: () -> Unit) {
    when (b.estilo) {
        "primario" -> Button(onClick, modifier) { Text(b.texto) }
        "perigo" -> Button(
            onClick, modifier,
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
        ) { Text(b.texto) }
        else -> OutlinedButton(onClick, modifier) { Text(b.texto) }
    }
}

/** A faixa do alerta. [onAltura] informa a altura para o app reduzir a tela quando o alerta pede `modo: "reduzir"`. */
@Composable
fun NotificacaoAlerta(a: AlertaNotificacao, onFechar: () -> Unit, onAltura: (Dp) -> Unit, modifier: Modifier = Modifier) {
    val d = LocalDensity.current
    val fundo = a.corFundo?.let { Color(it) } ?: Color(0xFF1E293B)
    val texto = a.corTexto?.let { Color(it) } ?: Color.White
    Row(
        modifier.fillMaxWidth()
            .background(fundo)
            .onSizeChanged { onAltura(if (a.reduzir) with(d) { it.height.toDp() } else 0.dp) }
            .padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = if (a.fechavel) 4.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            if (!a.titulo.isNullOrEmpty()) Text(a.titulo, color = texto, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyMedium)
            Text(a.mensagem, color = texto, style = MaterialTheme.typography.bodyMedium)
        }
        if (a.fechavel) IconButton(onClick = onFechar) { Icon(Icons.Default.Close, "Fechar alerta", tint = texto) }
    }
}
