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
) {
    companion object { const val MINIMO_SEGUNDOS = 15 }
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
) {
    fun vale(agora: Long) = (inicio == null || agora >= inicio) && (fim == null || agora <= fim)
}

class RespostaNotificacoes(val popups: List<PopupNotificacao>, val alertas: List<AlertaNotificacao>)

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
        val t = texto.trim().removePrefix("﻿")
        if (t.isEmpty()) return VAZIA
        val popups = ArrayList<PopupNotificacao>()
        val alertas = ArrayList<AlertaNotificacao>()
        fun item(o: JSONObject, forcado: String?) {
            val tipo = (forcado ?: o.optString("tipo")).trim().lowercase()
            if (tipo == "alerta") parseAlerta(o)?.let { alertas += it } else parsePopup(o)?.let { popups += it }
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
            } else if (raiz.has("mensagem") || raiz.has("titulo")) {
                item(raiz, null)
            }
        }
        return RespostaNotificacoes(popups.distinctBy { it.id }, alertas.distinctBy { it.id })
    }

    private fun JSONObject.str(k: String): String? = if (isNull(k)) null else optString(k).trim().takeIf { it.isNotEmpty() }
    private fun JSONObject.bool(k: String, def: Boolean) = if (isNull(k)) def else optBoolean(k, def)
    private fun http(v: String?) = v?.takeIf { it.startsWith("https://", true) || it.startsWith("http://", true) }

    private fun idDe(o: JSONObject, titulo: String, mensagem: String) =
        o.str("id")?.take(120) ?: ("auto-" + sha256Hex("$titulo|$mensagem").take(12))

    private fun parsePopup(o: JSONObject): PopupNotificacao? {
        val titulo = o.str("titulo").orEmpty().take(120)
        val mensagem = o.str("mensagem").orEmpty().take(2000)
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
                )
            }
        }.orEmpty().ifEmpty { listOf(BotaoNotificacao("OK", "primario", "nada", null, null, true, null, campo?.obrigatorio == true)) }
        return PopupNotificacao(
            id = idDe(o, titulo, mensagem), titulo = titulo, mensagem = mensagem,
            fecharSomenteComBotao = o.bool("fecharSomenteComBotao", false),
            fecharEmSegundos = o.optInt("fecharEmSegundos", 0).coerceIn(0, 86_400),
            campo = campo, url = http(o.str("url")),
            enviarAoFechar = o.bool("enviarAoFechar", true),
            registrarEvento = o.bool("registrarEvento", false),
            botoes = botoes,
            inicio = ConfigRepo.parseData(o.str("inicio"), false), fim = ConfigRepo.parseData(o.str("fim"), true),
        )
    }

    private fun cor(v: String?): Int? = v?.let { runCatching { android.graphics.Color.parseColor(it) }.getOrNull() }

    private fun parseAlerta(o: JSONObject): AlertaNotificacao? {
        val mensagem = o.str("mensagem")?.take(500) ?: return null
        val titulo = o.str("titulo")?.take(120)
        val intervalo = o.optInt("intervaloSegundos", 0).coerceIn(0, 86_400).let { if (it in 1..4) 5 else it }
        return AlertaNotificacao(
            id = idDe(o, titulo.orEmpty(), mensagem), titulo = titulo, mensagem = mensagem,
            inicio = ConfigRepo.parseData(o.str("inicio"), false), fim = ConfigRepo.parseData(o.str("fim"), true),
            intervaloSegundos = intervalo,
            duracaoSegundos = o.optInt("duracaoSegundos", 8).coerceIn(0, 3_600),
            som = o.bool("som", false),
            corFundo = cor(o.str("corFundo")), corTexto = cor(o.str("corTexto")),
            topo = o.str("posicao")?.lowercase() != "baixo",
            reduzir = o.str("modo")?.lowercase() == "reduzir",
            fechavel = o.bool("fechavel", true),
        )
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
    private val handler = Handler(Looper.getMainLooper())

    /** Pop-up na tela agora (null = nenhum). */
    var popup by mutableStateOf<PopupNotificacao?>(null); private set
    /** Alerta na tela agora (null = nenhum). */
    var alerta by mutableStateOf<AlertaNotificacao?>(null); private set
    /** Altura da faixa do alerta quando ele reduz a tela do app (0 = não reduz). */
    var alturaReduzida by mutableStateOf(0.dp)
    var status by mutableStateOf<String?>(null); private set

    private val fila = ArrayDeque<PopupNotificacao>()
    private var alertas: List<AlertaNotificacao> = runCatching { NotificacoesParser.parse(prefs.notifAlertasJson).alertas }.getOrDefault(emptyList())
    private val proxima = HashMap<String, Long>()
    private var exibidoEm = 0L
    private var consultando = false
    private var ultimaConsulta = 0L
    private var rodando = false

    /** Configuração em vigor: o bloco `notificacoes` da lista (com `url`) ou o que está nas Configurações do app. */
    fun config(): NotificacoesConfig? {
        val l = repo.notificacoes
        if (l != null && !l.ativo) return null
        if (l?.url != null) return l
        val local = prefs.notifUrl.takeIf { it.isNotBlank() }
        if (local == null || !prefs.notifAtivo) return null
        return NotificacoesConfig(local, prefs.notifToken.ifBlank { null }, prefs.notifFrequencia)
    }

    private val ciclo = object : Runnable {
        override fun run() {
            val c = config()
            if (c != null && !repo.removido) consultar(c)
            handler.postDelayed(this, (c?.frequenciaSegundos ?: 10) * 1000L)
        }
    }

    private val segundo = object : Runnable {
        override fun run() {
            avancarAlertas()
            handler.postDelayed(this, 1000)
        }
    }

    /** Liga a consulta e os alertas (app em primeiro plano). */
    fun iniciar() {
        rodando = true
        handler.removeCallbacks(ciclo); handler.removeCallbacks(segundo)
        handler.post(ciclo); handler.post(segundo)
    }

    fun parar() {
        rodando = false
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
            handler.post { consultando = false; aplicar(r) }
        }
    }

    private fun aplicar(r: Result<String>) {
        val hora = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        val texto = r.getOrElse { status = "Notificações: falha às $hora (${it.message ?: it.javaClass.simpleName})"; return }
        val resp = try { NotificacoesParser.parse(texto) } catch (e: Exception) {
            status = "Notificações: resposta inválida às $hora (${e.message?.take(60)})"
            AppLog.historico("notificações → resposta inválida: ${e.message?.take(100)}")
            return
        }
        // O servidor manda o conjunto de alertas valendo agora: o que não vier mais, sai.
        alertas = resp.alertas
        prefs.notifAlertasJson = if (resp.alertas.isEmpty()) "" else texto
        alerta?.let { a -> if (resp.alertas.none { it.id == a.id }) ocultarAlerta() }
        val vistos = prefs.notifVistos.toSet()
        val agora = Relogio.agora() // hora do servidor
        for (p in resp.popups) {
            if (p.id in vistos || p.id == popup?.id || fila.any { it.id == p.id }) continue
            if ((p.inicio != null && agora < p.inicio) || (p.fim != null && agora > p.fim)) continue
            fila.addLast(p)
        }
        status = "Notificações: consultado às $hora (${resp.popups.size} pop-up, ${resp.alertas.size} alerta)"
        proximoPopup()
    }

    // ---------------------------------------------------------------- pop-up

    private fun proximoPopup() {
        if (popup != null) return
        val p = fila.removeFirstOrNull() ?: return
        popup = p
        AppLog.historico("notificação ${p.id} → pop-up exibido: ${p.titulo.ifEmpty { p.mensagem }.take(60)}")
    }

    /**
     * O usuário clicou num botão ([botao] != null) ou o pop-up fechou sem botão ([motivo] "fechado" ou "tempo").
     * Faz a ação do botão, manda o retorno (se estiver ligado) e passa para o próximo pop-up.
     */
    fun responder(botao: BotaoNotificacao?, texto: String, motivo: String) {
        val p = popup ?: return
        popup = null
        prefs.notifVistos = prefs.notifVistos + p.id
        var resumo = if (botao != null) "botão \"${botao.texto}\"" else if (motivo == "tempo") "fechou por tempo" else "fechado sem botão"
        if (botao?.acao == "abrirSistema") {
            val erro = abrirSistema(botao.sistema.orEmpty(), botao.urlSistema)
            resumo += if (erro == null) " · abriu ${botao.sistema}" else " · não abriu ${botao.sistema}: $erro"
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
            val extra = JSONObject().put("id", p.id).put("titulo", p.titulo).put("acao", if (botao != null) "botao" else motivo)
            if (botao != null) extra.put("botao", botao.texto)
            if (texto.isNotEmpty()) extra.put("texto", texto)
            telemetry.sendEvent("notificacao", botao?.sistema.orEmpty(), "", resumo, null, null, extra)
        }
        proximoPopup()
    }

    private fun payload(p: PopupNotificacao, botao: BotaoNotificacao?, texto: String, motivo: String) = JSONObject().apply {
        put("id", p.id)
        put("tipo", "popup")
        put("titulo", p.titulo)
        put("acao", if (botao != null) "botao" else motivo)
        if (botao != null) put("botao", JSONObject().put("indice", p.botoes.indexOf(botao)).put("texto", botao.texto))
        if (p.campo != null) put("texto", texto)
        put("timestamp", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).format(Date()))
        put("dispositivo", runCatching { JSONObject(String(DeviceInfo.corpoPost(ctx), Charsets.UTF_8)).getJSONObject("dispositivo") }.getOrDefault(JSONObject()))
    }

    // ---------------------------------------------------------------- alertas

    private fun avancarAlertas() {
        val agora = Relogio.agora() // hora do servidor
        val atual = alerta
        if (atual != null) {
            val acabou = (atual.duracaoSegundos > 0 && SystemClock.elapsedRealtime() - exibidoEm >= atual.duracaoSegundos * 1000L) || !atual.vale(agora)
            if (acabou) ocultarAlerta()
            return
        }
        val vistos = prefs.notifVistos
        val a = alertas.firstOrNull { it.vale(agora) && (proxima[it.id] ?: 0L) <= SystemClock.elapsedRealtime() && "alerta:${it.id}" !in vistos } ?: return
        alerta = a
        exibidoEm = SystemClock.elapsedRealtime()
        if (a.intervaloSegundos > 0) {
            proxima[a.id] = exibidoEm + a.intervaloSegundos * 1000L
        } else {
            proxima[a.id] = Long.MAX_VALUE
            prefs.notifVistos = vistos + "alerta:${a.id}" // alerta de uma exibição só: não volta depois de reabrir o app
        }
        if (a.som) runCatching { RingtoneManager.getRingtone(ctx, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))?.play() }
        AppLog.historico("notificação ${a.id} → alerta exibido: ${a.mensagem.take(60)}")
    }

    fun ocultarAlerta() { alerta = null; alturaReduzida = 0.dp }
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
