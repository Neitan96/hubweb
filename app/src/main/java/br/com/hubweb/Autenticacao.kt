package br.com.hubweb

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread
import org.json.JSONObject

// ===================================================================================================================
// Autenticação: o colaborador se identifica (matrícula ou crachá) para usar o app ou certos sistemas
// ===================================================================================================================

/**
 * Bloco `autenticacao` da lista. [app] pede a identificação ao abrir o app (antes do hub); [sistemas] (e `autenticar: true`
 * no item) pedem só ao abrir aquele sistema. O código digitado/lido é conferido em [url] (POST) ou em [codigos]; sem nenhum dos
 * dois, qualquer código vale (só identifica).
 */
class AutenticacaoConfig(
    val app: Boolean,
    /** Nomes (minúsculos) dos sistemas que exigem identificação. */
    val sistemas: Set<String>,
    val url: String?,
    val token: String?,
    /** Código -> nome do colaborador, para conferir sem servidor. Vazio = não confere por aqui. */
    val codigos: Map<String, String>,
    /** Servidor fora do ar ou sem rede: "negar" (padrão) ou "permitir" (aceita o código). */
    val semRede: String,
    /** A identificação vale por este tempo (0 = até sair ou até o app fechar). */
    val sessaoMinutos: Int,
    /** Sai sozinho depois de tanto tempo sem toque (0 = não sai). */
    val inatividadeMinutos: Int,
    val tentativasMaximas: Int,
    val bloqueioMinutos: Int,
    /** Texto na tela de entrada; null = o padrão. */
    val mensagem: String?,
    /** Textos e opções da tela de entrada. */
    val titulo: String = "Identificação",
    val rotulo: String = "Matrícula ou crachá",
    val textoEntrar: String = "Entrar",
    val textoCamera: String = "Ler crachá com a câmera",
    val textoSair: String = "Sair",
    /** Mostra o botão de ler o crachá pela câmera. */
    val botaoCamera: Boolean = true,
    /** Mostra o nome do colaborador no cabeçalho do hub. */
    val mostrarNome: Boolean = true,
    /** Mostra o botão Sair no cabeçalho do hub. */
    val permitirSair: Boolean = true,
    /** Teclado do campo: "texto" (padrão) ou "numerico" (matrículas só com números). */
    val teclado: String = "texto",
    /** Lembrar o colaborador entre fechar e abrir o app (padrão de todos; o item pode mudar com `lembrarColaborador`). */
    val lembrar: Boolean = false,
    /** Ao reabrir com a identificação lembrada, conferir o código de novo na `url` (recusado = pede a identificação outra vez; servidor fora do ar = mantém). */
    val lembrarRevalidar: Boolean = false,
    /** Pede senha além do código. Só vale com `url` ou `codigos`, que são quem pode conferi-la. */
    val senha: Boolean = false,
    val rotuloSenha: String = "Senha",
    /** Código -> SHA-256 da senha, para conferir sem servidor. */
    val senhas: Map<String, String> = emptyMap(),
    /** Nome da variável -> caminho do valor na resposta da `url` (ex.: "token_api" -> "token"). */
    val variaveis: Map<String, String> = emptyMap(),
    /** Código -> sistemas que ele pode usar (minúsculos), para `atalhos.porColaborador`; sem o código aqui, todos. */
    val sistemasDe: Map<String, Set<String>> = emptyMap(),
) {
    val pedeSenha: Boolean get() = senha && (url != null || codigos.isNotEmpty())

    fun exige(item: AppItem): Boolean = app || item.autenticar || item.nome.lowercase() in sistemas

    companion object {
        fun parse(o: JSONObject?): AutenticacaoConfig? {
            if (o == null) return null
            fun str(k: String) = if (o.isNull(k)) null else o.optString(k).trim().takeIf { it.isNotEmpty() }
            val sist = o.optJSONArray("sistemas")?.let { a -> (0 until a.length()).mapNotNull { a.optString(it).trim().lowercase().takeIf { s -> s.isNotEmpty() } }.toSet() }.orEmpty()
            val codigos = LinkedHashMap<String, String>()
            val senhas = HashMap<String, String>()
            val sistemasDe = HashMap<String, Set<String>>()
            o.optJSONArray("codigos")?.let { a ->
                for (i in 0 until a.length()) {
                    val c = a.optJSONObject(i) ?: continue
                    val cod = c.optString("codigo").trim().takeIf { it.isNotEmpty() } ?: continue
                    codigos[cod] = c.optString("nome").trim().ifEmpty { cod }
                    c.optString("senhaSha256").trim().lowercase().takeIf { it.length == 64 }?.let { senhas[cod] = it }
                    sistemas(c)?.let { sistemasDe[cod] = it }
                }
            }
            val variaveis = LinkedHashMap<String, String>()
            o.optJSONObject("variaveis")?.let { v ->
                for (k in v.keys()) {
                    val nome = Variaveis.nomeValido(k) ?: continue
                    v.optString(k).trim().takeIf { it.isNotEmpty() && !v.isNull(k) }?.let { variaveis[nome] = it }
                }
            }
            return AutenticacaoConfig(
                app = if (o.isNull("app")) false else o.optBoolean("app", false),
                sistemas = sist,
                url = str("url")?.takeIf { it.startsWith("https://", true) || it.startsWith("http://", true) },
                token = str("token"),
                codigos = codigos,
                semRede = if (str("semRede")?.lowercase() == "permitir") "permitir" else "negar",
                sessaoMinutos = o.optInt("sessaoMinutos", 0).coerceIn(0, 1440),
                inatividadeMinutos = o.optInt("inatividadeMinutos", 0).coerceIn(0, 1440),
                tentativasMaximas = o.optInt("tentativasMaximas", 5).coerceIn(1, 50),
                bloqueioMinutos = o.optInt("bloqueioMinutos", 5).coerceIn(1, 1440),
                mensagem = str("mensagem")?.take(300),
                titulo = str("titulo")?.take(60) ?: "Identificação",
                rotulo = str("rotulo")?.take(60) ?: "Matrícula ou crachá",
                textoEntrar = str("textoEntrar")?.take(30) ?: "Entrar",
                textoCamera = str("textoCamera")?.take(60) ?: "Ler crachá com a câmera",
                textoSair = str("textoSair")?.take(30) ?: "Sair",
                botaoCamera = if (o.isNull("botaoCamera")) true else o.optBoolean("botaoCamera", true),
                mostrarNome = if (o.isNull("mostrarNome")) true else o.optBoolean("mostrarNome", true),
                permitirSair = if (o.isNull("permitirSair")) true else o.optBoolean("permitirSair", true),
                teclado = if (str("teclado")?.lowercase() in listOf("numerico", "numérico", "numero")) "numerico" else "texto",
                lembrar = if (o.isNull("lembrar")) false else o.optBoolean("lembrar", false),
                lembrarRevalidar = if (o.isNull("lembrarRevalidar")) false else o.optBoolean("lembrarRevalidar", false),
                senha = if (o.isNull("pedirSenha")) false else o.optBoolean("pedirSenha", false),
                rotuloSenha = str("rotuloSenha")?.take(60) ?: "Senha",
                senhas = senhas,
                variaveis = variaveis,
                sistemasDe = sistemasDe,
            )
        }

        /** `sistemas` de um código ou da resposta da `url`: os nomes que o colaborador pode usar; null = não diz (todos). */
        internal fun sistemas(o: JSONObject?): Set<String>? =
            o?.optJSONArray("sistemas")?.let { a -> (0 until a.length()).map { a.optString(it).trim().lowercase() }.filter { it.isNotEmpty() }.toSet() }
    }
}

/** Quem está identificado: o código lido/digitado, o nome e o login (se o servidor mandou) e quando entrou (hora do servidor). */
class Colaborador(
    val codigo: String, val nome: String, val login: String?, val desde: Long,
    /** Quando o token que o servidor mandou vence (`expiraEmSegundos`); 0 = não vence. */
    val expira: Long = 0,
    /** Os sistemas que pode usar (minúsculos); null = todos. */
    val sistemas: Set<String>? = null,
)

/**
 * Controle da identificação. A entrada é conferida no servidor (se `url`), na lista local (`codigos`) ou aceita direto. O
 * colaborador acompanha a telemetria, os eventos e as variáveis `{colaborador}` e `{cracha}`. Por padrão fica só na memória (ao
 * fechar o app, a identificação some); com `lembrar` (global ou por sistema, `lembrarColaborador`) ela é gravada no aparelho e
 * volta ao reabrir, dentro dos prazos `sessaoMinutos` e `inatividadeMinutos`.
 */
class Autenticacao(
    private val ctx: Context,
    private val prefs: Prefs,
    private val repo: ConfigRepo,
    private val telemetry: Telemetry,
    private val variaveis: Variaveis,
) {
    /** Código lido pela câmera quando ainda falta a senha: o campo o mostra e espera a senha. */
    var codigoLido by mutableStateOf("")

    val pedeSenha: Boolean get() = config?.pedeSenha == true

    private val main = Handler(Looper.getMainLooper())

    var colaborador by mutableStateOf<Colaborador?>(null); private set
    var validando by mutableStateOf(false); private set
    var erro by mutableStateOf<String?>(null); private set

    /** A identificação atual veio da lembrança (reabriu o app), não de uma entrada nesta abertura. */
    private var restaurada = false
    private var restaurando = false

    init {
        Autenticacao.atual = null
        // Sem colaborador lembrado, o que a entrada anterior gravou (token) não vale mais.
        if (prefs.colaboradorLembrado.isEmpty()) variaveis.limparAutenticacao()
        Injetor.saiu() // o que a entrada anterior gravou nos sistemas não sobrevive ao reinício do app
    }

    /** Chamado quando o colaborador deixa de estar identificado: quem ouve descarta os sistemas dele e chama [Injetor.saiu]. */
    var aoSair: (() -> Unit)? = null

    private fun esquecer() {
        variaveis.limparAutenticacao()
        aoSair?.invoke() ?: Injetor.saiu()
    }

    val config: AutenticacaoConfig? get() = repo.autenticacao

    /** O app inteiro está esperando a identificação? (nada aparece antes dela) */
    fun exigeApp(): Boolean = config?.app == true && !repo.bloqueado && colaborador == null

    /** Este sistema espera a identificação? */
    fun exige(item: AppItem): Boolean = config?.exige(item) == true && colaborador == null

    fun limparErro() { erro = null }

    /**
     * Confere o [codigo] e, se valer, identifica o colaborador. [sistema] só entra no evento (null = entrada no app).
     * [aoTerminar] roda na tela principal com `true` se entrou.
     */
    fun entrar(codigo: String, sistema: String?, senha: String = "", aoTerminar: (Boolean) -> Unit = {}) {
        val c = config
        val cod = codigo.trim()
        if (c == null || cod.isEmpty() || validando) { aoTerminar(false); return }
        val agora = Relogio.agora()
        if (agora < prefs.authBloqueadoAte) {
            erro = "Muitas tentativas. Aguarde ${(prefs.authBloqueadoAte - agora) / 60_000 + 1} min."
            aoTerminar(false); return
        }
        if (c.pedeSenha && senha.isEmpty()) { erro = "Digite a senha."; aoTerminar(false); return }
        // A senha nunca sai sem criptografia.
        if (c.pedeSenha && c.url != null && !c.url.startsWith("https://", true)) {
            erro = "A senha exige um endereço https."; aoTerminar(false); return
        }
        erro = null
        validando = true
        val senhaConfere = c.senhas[cod]?.let { it == sha256Hex(senha) } == true
        when {
            c.url != null -> thread(name = "hubweb-autenticacao") {
                val r = consultar(c, c.url, cod, sistema, senha.takeIf { c.pedeSenha })
                main.post { concluir(c, cod, sistema, r, senhaConfere, aoTerminar) }
            }
            c.codigos.isNotEmpty() -> {
                val nome = c.codigos[cod]
                val ok = nome != null && (!c.pedeSenha || senhaConfere)
                val recusa = if (c.pedeSenha) "Código ou senha não reconhecidos." else "Código não reconhecido."
                concluir(c, cod, sistema, if (ok) Resultado.Aceito(nome!!, null) else Resultado.Recusado(recusa), senhaConfere, aoTerminar)
            }
            else -> concluir(c, cod, sistema, Resultado.Aceito(cod, null), senhaConfere, aoTerminar)
        }
    }

    private sealed class Resultado {
        class Aceito(val nome: String, val login: String?, val resposta: JSONObject? = null) : Resultado()
        class Recusado(val mensagem: String) : Resultado()
        class Falha(val motivo: String) : Resultado()
    }

    private fun concluir(c: AutenticacaoConfig, codigo: String, sistema: String?, r: Resultado, senhaConfere: Boolean, aoTerminar: (Boolean) -> Unit) {
        validando = false
        // Com senha, `semRede: permitir` só vale para quem tem o hash em `codigos`: senão qualquer senha passaria sem rede.
        val liberaSemRede = c.semRede == "permitir" && (!c.pedeSenha || senhaConfere)
        val resultado = if (r is Resultado.Falha && liberaSemRede) Resultado.Aceito(c.codigos[codigo] ?: codigo, null) else r
        when (resultado) {
            is Resultado.Aceito -> {
                prefs.authFalhas = 0
                val col = Colaborador(codigo, resultado.nome.take(80), resultado.login?.take(80), Relogio.agora(), expiraEm(resultado.resposta),
                    AutenticacaoConfig.sistemas(resultado.resposta) ?: c.sistemasDe[codigo])
                colaborador = col
                atual = col
                restaurada = false
                guardarLembranca(c, col, sistema)
                variaveis.limparAutenticacao()
                gravarVariaveis(c, resultado.resposta, deveLembrar(c, sistema))
                Injetor.entrou(ctx, resultado.resposta)
                AppLog.historico("autenticação → entrou: ${col.nome} ($codigo)" + (if (sistema != null) " em $sistema" else ""))
                telemetry.sendEvent("entrada", sistema.orEmpty(), col.login ?: codigo, "autenticacao", null, null, null, dadosEvento(col))
                aoTerminar(true)
            }
            is Resultado.Recusado, is Resultado.Falha -> {
                val msg = if (resultado is Resultado.Recusado) resultado.mensagem else "Sem conexão com o servidor. Tente de novo."
                val falhas = prefs.authFalhas + 1
                if (resultado is Resultado.Recusado) {
                    if (falhas >= c.tentativasMaximas) {
                        prefs.authFalhas = 0
                        prefs.authBloqueadoAte = Relogio.agora() + c.bloqueioMinutos * 60_000L
                        erro = "$msg Bloqueado por ${c.bloqueioMinutos} min."
                        AppLog.alerta("autenticacao_bloqueada", "${c.tentativasMaximas} códigos recusados: bloqueado por ${c.bloqueioMinutos} min")
                    } else {
                        prefs.authFalhas = falhas
                        erro = "$msg ($falhas/${c.tentativasMaximas})"
                    }
                } else {
                    erro = msg
                }
                AppLog.historico("autenticação → recusada ($codigo): ${if (resultado is Resultado.Falha) resultado.motivo else msg}")
                telemetry.sendEvent(
                    "entrada_recusada", sistema.orEmpty(), "", "autenticacao", null, null, null,
                    JSONObject().put("codigo", codigo).put("motivo", if (resultado is Resultado.Falha) "sem_servidor" else "recusado"),
                )
                aoTerminar(false)
            }
        }
    }

    /** POST na `url` com os dados do aparelho e o `codigo`; resposta `{"ok": true, "nome": "...", "login": "..."}` ou `{"ok": false, "mensagem": "..."}`. */
    private fun consultar(c: AutenticacaoConfig, url: String, codigo: String, sistema: String?, senha: String?, revalidacao: Boolean = false): Resultado = try {
        val corpo = runCatching { JSONObject(String(DeviceInfo.corpoPost(ctx), Charsets.UTF_8)) }.getOrDefault(JSONObject())
        corpo.put("codigo", codigo)
        if (sistema != null) corpo.put("sistema", sistema)
        if (senha != null) corpo.put("senha", senha)
        if (revalidacao) corpo.put("revalidacao", true)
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
            val texto = runCatching { (if (code in 200..299) conn.inputStream else conn.errorStream)?.use { String(it.readBytes().take(100_000).toByteArray(), Charsets.UTF_8) } }.getOrNull().orEmpty()
            val json = runCatching { JSONObject(texto) }.getOrNull()
            val mensagem = json?.optString("mensagem")?.trim()?.takeIf { it.isNotEmpty() } ?: "Código não reconhecido."
            when {
                code in 200..299 -> {
                    if (json != null && json.has("ok") && !json.optBoolean("ok", true)) Resultado.Recusado(mensagem)
                    else Resultado.Aceito(
                        json?.optString("nome")?.trim()?.takeIf { it.isNotEmpty() } ?: codigo,
                        json?.optString("login")?.trim()?.takeIf { it.isNotEmpty() },
                        json,
                    )
                }
                code in 400..499 -> Resultado.Recusado(mensagem)
                else -> Resultado.Falha("HTTP $code")
            }
        } finally {
            conn.disconnect()
        }
    } catch (e: Exception) {
        Resultado.Falha(e.message ?: e.javaClass.simpleName)
    }

    /** Grava nas variáveis de `autenticacao.variaveis` o que veio na resposta (ex.: o token). Nunca saem do aparelho. */
    private fun gravarVariaveis(c: AutenticacaoConfig, resposta: JSONObject?, manter: Boolean) {
        if (resposta == null) return
        c.variaveis.forEach { (nome, caminho) -> campo(resposta, caminho)?.let { variaveis.daAutenticacao(nome, it, manter) } }
    }

    private fun expiraEm(resposta: JSONObject?): Long {
        val segundos = resposta?.optLong("expiraEmSegundos", 0) ?: 0
        return if (segundos > 0) Relogio.agora() + segundos * 1000 else 0
    }

    /** Esta entrada deve ser lembrada? Entrada num sistema: vale o `lembrarColaborador` dele, senão o `lembrar` global. */
    private fun deveLembrar(c: AutenticacaoConfig, sistema: String?): Boolean {
        val item = sistema?.let { s -> repo.items.firstOrNull { it.nome.equals(s, true) } }
        return item?.lembrarColaborador ?: c.lembrar
    }

    /** Alguma regra da lista ainda permite lembrar? (o global ou algum sistema) */
    private fun lembrancaPermitida(c: AutenticacaoConfig) = c.lembrar || repo.items.any { it.lembrarColaborador == true }

    private fun guardarLembranca(c: AutenticacaoConfig, col: Colaborador, sistema: String?) {
        prefs.colaboradorLembrado = if (deveLembrar(c, sistema)) {
            JSONObject().put("codigo", col.codigo).put("nome", col.nome).put("login", col.login ?: JSONObject.NULL).put("desde", col.desde).put("expira", col.expira)
                .put("sistemas", col.sistemas?.let { org.json.JSONArray(it) } ?: JSONObject.NULL).toString()
        } else ""
    }

    /**
     * Ao abrir o app: se há um colaborador lembrado e a lista ainda permite, volta a identificá-lo sem pedir de novo (se a sessão
     * não venceu). Com `lembrarRevalidar` e `url`, confere o código outra vez antes. Chamado na abertura e a cada tick (a lista
     * pode chegar depois).
     */
    fun restaurar() {
        if (colaborador != null || restaurando) return
        val guardado = prefs.colaboradorLembrado.takeIf { it.isNotEmpty() } ?: return
        val c = config ?: return
        val o = runCatching { JSONObject(guardado) }.getOrNull()
        val cod = o?.optString("codigo")?.takeIf { it.isNotEmpty() }
        if (o == null || cod == null || !lembrancaPermitida(c) ||
            (c.sessaoMinutos > 0 && Relogio.agora() - o.optLong("desde") >= c.sessaoMinutos * 60_000L) ||
            (o.optLong("expira") > 0 && Relogio.agora() >= o.optLong("expira"))
        ) { prefs.colaboradorLembrado = ""; variaveis.limparAutenticacao(); return }
        val col = Colaborador(cod, o.optString("nome").ifEmpty { cod }, o.optString("login").takeIf { it.isNotEmpty() && !o.isNull("login") }, o.optLong("desde"), o.optLong("expira"), AutenticacaoConfig.sistemas(o))
        if (c.lembrarRevalidar && c.url != null) {
            restaurando = true
            thread(name = "hubweb-autenticacao") {
                val r = consultar(c, c.url, cod, null, null, revalidacao = true)
                main.post {
                    restaurando = false
                    when (r) {
                        is Resultado.Recusado -> { prefs.colaboradorLembrado = ""; variaveis.limparAutenticacao(); AppLog.historico("autenticação → lembrança recusada pelo servidor ($cod)") }
                        is Resultado.Aceito -> {
                            gravarVariaveis(c, r.resposta, true) // token novo, se o servidor mandou
                            injetar = r.resposta
                            aplicarLembranca(Colaborador(cod, r.nome.take(80), r.login?.take(80), col.desde, expiraEm(r.resposta).takeIf { it > 0 } ?: col.expira, AutenticacaoConfig.sistemas(r.resposta) ?: col.sistemas), true)
                        }
                        is Resultado.Falha -> aplicarLembranca(col, false) // servidor fora do ar: não tira o acesso de quem já estava identificado
                    }
                }
            }
        } else aplicarLembranca(col, false)
    }

    /** Resposta da revalidação, à espera de o colaborador lembrado voltar a valer. */
    private var injetar: JSONObject? = null

    private fun aplicarLembranca(col: Colaborador, revalidado: Boolean) {
        if (colaborador != null) return
        colaborador = col
        atual = col
        Injetor.entrou(ctx, injetar)
        injetar = null
        restaurada = true
        AppLog.historico("autenticação → lembrado: ${col.nome} (${col.codigo})" + if (revalidado) ", conferido no servidor" else "")
        telemetry.sendEvent("entrada", "", col.login ?: col.codigo, "autenticacao", null, null, null, dadosEvento(col).put("lembrado", true).put("revalidado", revalidado))
    }

    /** Sai (o colaborador some). [motivo]: "manual", "sessao" ou "inatividade". */
    fun sair(motivo: String) {
        val col = colaborador ?: return
        colaborador = null
        atual = null
        erro = null
        restaurada = false
        prefs.colaboradorLembrado = "" // saiu: não lembra mais
        esquecer()
        AppLog.historico("autenticação → saiu: ${col.nome} ($motivo)")
        telemetry.sendEvent("saida", "", col.login ?: col.codigo, "autenticacao", null, null, null, dadosEvento(col).put("motivo", motivo))
    }

    /** Confere o prazo da sessão e a inatividade (a cada tick). Devolve true se acabou de sair. */
    fun verificar(parado: Long): Boolean {
        if (colaborador == null) { restaurar(); return false }
        val col = colaborador ?: return false
        val c = config
        if (c == null) { colaborador = null; atual = null; esquecer(); return false } // a lista tirou o bloco: ninguém mais é exigido
        if (col.expira > 0 && Relogio.agora() >= col.expira) { sair("token_vencido"); return true }
        if (c.sessaoMinutos > 0 && Relogio.agora() - col.desde >= c.sessaoMinutos * 60_000L) { sair("sessao"); return true }
        if (c.inatividadeMinutos > 0 && parado >= c.inatividadeMinutos * 60_000L) { sair("inatividade"); return true }
        return false
    }

    private fun dadosEvento(col: Colaborador) = JSONObject().put("codigo", col.codigo).put("nome", col.nome).put("login", col.login ?: JSONObject.NULL)

    /** Para a telemetria e os eventos (`colaborador`); null = ninguém identificado. */
    fun json(): JSONObject? = colaborador?.let {
        JSONObject().put("codigo", it.codigo).put("nome", it.nome).put("login", it.login ?: JSONObject.NULL).put("desde", DeviceStats.iso(it.desde))
    }

    /** Estado para a telemetria (bloco `autenticacao`). */
    fun estadoJson(): JSONObject {
        val nulo = JSONObject.NULL
        val c = config
        return JSONObject().apply {
            put("ativa", c != null)
            put("app", c?.app ?: false)
            put("sistemas", org.json.JSONArray(c?.sistemas?.toList().orEmpty()))
            put("identificado", colaborador != null)
            put("lembrar", c?.lembrar ?: false)
            put("lembrado", restaurada)
            put("tentativasErradas", prefs.authFalhas)
            put("bloqueadaAte", if (prefs.authBloqueadoAte > Relogio.agora()) DeviceStats.iso(prefs.authBloqueadoAte) else nulo)
        }
    }

    companion object {
        /** Valor de "a.b.c" no JSON; null se não existe ou é um objeto/lista. */
        internal fun campo(o: JSONObject, caminho: String): String? {
            var atual: Any? = o
            for (parte in caminho.split('.')) atual = (atual as? JSONObject)?.opt(parte) ?: return null
            return atual.takeIf { it != JSONObject.NULL && it !is JSONObject && it !is org.json.JSONArray }?.toString()
        }

        /** Colaborador identificado agora, para as variáveis `{colaborador}` e `{cracha}` (UrlVars). */
        @Volatile var atual: Colaborador? = null
    }
}

// ===================================================================================================================
// Telas
// ===================================================================================================================

/** Campo de matrícula/crachá com leitura pela câmera. O leitor físico do coletor digita o código e manda Enter. */
@Composable
private fun CampoEntrada(auth: Autenticacao, onScan: () -> Unit, onEnviar: (String, String) -> Unit) {
    val cfg = auth.config
    var texto by remember { mutableStateOf("") }
    val foco = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { foco.requestFocus() } }
    var senha by remember { mutableStateOf("") }
    val focoSenha = remember { FocusRequester() }
    val pedeSenha = auth.pedeSenha
    val completo = texto.isNotBlank() && (!pedeSenha || senha.isNotEmpty())
    val enviar = {
        if (completo && !auth.validando) {
            onEnviar(texto.trim(), senha)
            senha = ""
            texto = ""
        } else if (pedeSenha && texto.isNotBlank()) runCatching { focoSenha.requestFocus() }
    }
    // Código lido pela câmera com senha pedida: entra no campo e o foco vai para a senha.
    LaunchedEffect(auth.codigoLido) {
        if (auth.codigoLido.isNotEmpty()) {
            texto = auth.codigoLido
            auth.codigoLido = ""
            runCatching { focoSenha.requestFocus() }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = texto, onValueChange = { texto = it; auth.limparErro() },
            modifier = Modifier.fillMaxWidth().focusRequester(foco), singleLine = true,
            label = { Text(auth.erro ?: cfg?.rotulo ?: "Matrícula ou crachá") }, isError = auth.erro != null,
            keyboardOptions = KeyboardOptions(
                keyboardType = if (cfg?.teclado == "numerico") androidx.compose.ui.text.input.KeyboardType.Number else androidx.compose.ui.text.input.KeyboardType.Text,
                imeAction = if (pedeSenha) ImeAction.Next else ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { enviar() }, onNext = { enviar() }),
        )
        if (pedeSenha) OutlinedTextField(
            value = senha, onValueChange = { senha = it; auth.limparErro() },
            modifier = Modifier.fillMaxWidth().focusRequester(focoSenha), singleLine = true,
            label = { Text(cfg?.rotuloSenha ?: "Senha") },
            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { enviar() }),
        )
        if (cfg?.botaoCamera != false) OutlinedButton(onClick = onScan, modifier = Modifier.fillMaxWidth(), enabled = !auth.validando) {
            Icon(painterResource(R.drawable.ic_qr_scan), null, Modifier.size(18.dp))
            Spacer(Modifier.size(8.dp))
            Text(cfg?.textoCamera ?: "Ler crachá com a câmera")
        }
        if (auth.validando) {
            CircularProgressIndicator(Modifier.size(24.dp).align(Alignment.CenterHorizontally), strokeWidth = 2.dp)
        } else {
            Button(onClick = { enviar() }, enabled = completo, modifier = Modifier.fillMaxWidth()) { Text(cfg?.textoEntrar ?: "Entrar") }
        }
    }
}

/** Tela de entrada do app: aparece no lugar do hub enquanto ninguém se identificou (`autenticacao.app`). */
@Composable
fun EntradaScreen(
    repo: ConfigRepo,
    auth: Autenticacao,
    onScan: () -> Unit,
    onEntrar: (String, String) -> Unit,
    acesso: AcessoConfiguracoes,
    onSettings: () -> Unit,
) {
    var askPassword by remember { mutableStateOf(false) }
    val openSettings = { if (acesso.pede) askPassword = true else onSettings() }
    val ap = repo.aparencia
    val logo = repo.logo
    var taps by remember { mutableStateOf(0) }
    var lastTap by remember { mutableStateOf(0L) }
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        // Logo ou nome; vários toques seguidos abrem as configurações (como no hub, mesmo com a engrenagem oculta).
        Column(
            Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                if (askPassword) return@clickable
                val now = System.currentTimeMillis()
                taps = if (now - lastTap < 1500) taps + 1 else 1
                lastTap = now
                if (taps >= ap.toquesSecreto) { taps = 0; openSettings() }
            },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (logo != null) {
                Image(
                    logo, ap.nome ?: "HubWeb",
                    Modifier.height((ap.logoAltura * 1.5f).dp).aspectRatio(logo.width.toFloat() / logo.height.toFloat()),
                    contentScale = ContentScale.Fit,
                )
            } else {
                Text(ap.nome ?: "HubWeb", style = MaterialTheme.typography.headlineMedium)
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            auth.config?.mensagem ?: "Identifique-se para usar o aplicativo.",
            textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(Modifier.height(16.dp))
        Column(Modifier.fillMaxWidth(0.9f)) { CampoEntrada(auth, onScan, onEntrar) }
        if (!ap.ocultarConfiguracoes) {
            Spacer(Modifier.height(16.dp))
            TextButton(onClick = openSettings) { Text("Configurações") }
        }
    }
    if (askPassword) {
        AcessoDialog(acesso, etiqueta = true, onOk = { askPassword = false; onSettings() }, onDismiss = { askPassword = false })
    }
}

/** Janela de entrada para um sistema que exige identificação (`autenticar` / `autenticacao.sistemas`). */
@Composable
fun EntradaDialog(sistema: String, auth: Autenticacao, onScan: () -> Unit, onEntrar: (String, String) -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(auth.config?.titulo ?: "Identificação") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(auth.config?.mensagem ?: "Para abrir $sistema, digite a matrícula ou leia o crachá.")
                CampoEntrada(auth, onScan, onEntrar)
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancelar") } },
    )
}
