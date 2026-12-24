package br.com.hubweb

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject

/** Liga a [GerenciaApi] às partes do app. Os métodos são chamados pelos atendentes do servidor; o que mexe em estado vai à tela. */
class GerenciaPonte(
    private val ctx: Context,
    private val prefs: Prefs,
    private val repo: ConfigRepo,
    private val tracker: Variaveis,
    private val telemetry: Telemetry,
    private val updater: AppUpdater,
    private val acesso: AcessoConfiguracoes,
    private val comandos: Comandos,
    /** Os sistemas na memória e o que está na tela. */
    private val abertos: () -> JSONArray,
    private val pegarTela: ((Bitmap?, String?) -> Unit) -> Unit,
) : PonteGerencia {
    private val main = Handler(Looper.getMainLooper())

    private fun <T> naTela(acao: () -> T): T {
        if (Looper.myLooper() == Looper.getMainLooper()) return acao()
        val t = FutureTask(acao)
        main.post(t)
        return try { t.get(15, TimeUnit.SECONDS) } catch (e: java.util.concurrent.ExecutionException) { throw e.cause ?: e }
    }

    override fun nome() = DeviceInfo.nomeApp(ctx) ?: DeviceInfo.name(ctx)

    override fun versao() = updater.versaoInstalada

    override fun totp() = acesso.totp

    override fun conferirTotp(codigo: String): Boolean = naTela {
        val r = acesso.totp?.conferir(codigo, Relogio.agora(), prefs.totpUsados, prefs.totpReservaUsados)
        (r is TotpConfig.Resposta.Codigo || r is TotpConfig.Resposta.Reserva).also { if (it) acesso.gastar(r!!) }
    }

    override var tokensLocais: List<TokenGerencia>
        get() = runCatching { GerenciaConfig.lerTokens(JSONArray(prefs.gerenciaTokens)) }.getOrDefault(emptyList())
        set(v) { prefs.gerenciaTokens = JSONArray(v.map { it.json() }).toString() }

    override var revogados: Set<String>
        get() = prefs.gerenciaRevogados
        set(v) { prefs.gerenciaRevogados = v }

    override fun estado(): JSONObject = naTela {
        val nulo = JSONObject.NULL
        JSONObject().apply {
            put("aparelho", JSONObject().put("nome", nome()).put("id", DeviceInfo.androidId(ctx)).put("serial", DeviceInfo.serial(ctx))
                .put("modelo", DeviceInfo.model()).put("android", "${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})")
                .put("webview", Motor.versaoWebView(ctx).ifEmpty { null } ?: nulo).put("gecko", GeckoPacote.estadoJson(ctx))
                .put("grupo", repo.grupo ?: nulo).put("etiquetas", JSONArray(repo.etiquetas)))
            put("saude", DeviceStats.hardware(ctx).apply {
                put("rede", runCatching { telemetry.network() }.getOrNull() ?: nulo)
                put("ip", DeviceInfo.ipv4() ?: nulo)
                runCatching {
                    val b = ctx.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
                    val n = b?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) ?: -1
                    val e = b?.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100) ?: 100
                    if (n >= 0) put("bateriaPercentual", n * 100 / e)
                    put("carregando", (b?.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0)
                }
                put("hora", DeviceStats.iso(Relogio.agora())).put("desvioRelogioSegundos", Relogio.desvioMs / 1000)
            })
            put("fonte", JSONObject().put("modo", if (prefs.modoLocal) "local" else "servidor").put("url", AppLog.limpa(prefs.configUrl) ?: nulo)
                .put("temToken", prefs.token.isNotEmpty()).put("aplicadaEm", if (repo.lastUpdate > 0) DeviceStats.iso(repo.lastUpdate) else nulo)
                .put("erro", repo.error ?: nulo).put("chavesDesconhecidas", JSONArray(repo.chavesDesconhecidas)))
            put("sistemas", JSONArray(repo.items.map { it.nome }))
            put("abertos", abertos())
            put("telaBloqueada", prefs.telaBloqueada.isNotEmpty())
            put("colaborador", runCatching { telemetry.colaborador?.invoke() }.getOrNull() ?: nulo)
            put("app", runCatching { telemetry.estadoApp?.invoke() }.getOrNull() ?: nulo)
        }
    }

    override fun uso(): JSONObject = naTela {
        val u = AppStats.verUso()
        JSONObject().put("desdeSegundos", u.periodoMs / 1000).put(
            "sistemas",
            JSONArray((u.ms.keys + u.aberturas.keys).distinct().map { JSONObject().put("nome", it).put("segundos", (u.ms[it] ?: 0L) / 1000).put("aberturas", u.aberturas[it] ?: 0) }),
        ).put("usuarios", JSONArray(tracker.states.values.filter { it.variavel == Variaveis.USUARIO && it.enviavel }.map {
            JSONObject().put("sistema", it.sistema).put("usuario", it.valor).put("desde", DeviceStats.iso(it.desde))
        })).put("falhaAtualizacao", runCatching { JSONObject(prefs.appFalhaJson) }.getOrNull() ?: JSONObject.NULL)
            .put("lentidao", Lentidao.sessao()?.json(android.os.SystemClock.elapsedRealtime()) ?: JSONObject.NULL)
    }

    override fun historico(n: Int) = AppLog.lerHistorico(n)

    // ------------------------------------------------------------ configuração

    override fun configuracao(): JSONObject = JSONObject().put("texto", repo.textoAtual()).put("modo", if (prefs.modoLocal) "local" else "servidor")
        .put("url", prefs.configUrl).put("temToken", prefs.token.isNotEmpty()).put("nome", prefs.nomeLocal).put("nomeDaLista", prefs.nomeLista)
        .put("gerenciadaPeloMdm", prefs.urlGerenciada).put("chavesDesconhecidas", JSONArray(repo.chavesDesconhecidas))

    override fun conferirConfiguracao(texto: String): JSONObject = try {
        val c = LeitorLista.parseConfig(texto)
        JSONObject().put("valida", true).put("sistemas", c.items.size).put("chavesDesconhecidas", JSONArray(c.chavesDesconhecidas))
            // Aplicar uma lista sem este bloco (ou com outro) pode desligar o painel que está sendo usado.
            .put("mantemGerencia", c.gerencia?.local == true || !c.gerenciaNaLista && GerenciaConfig.parse(runCatching { JSONObject(prefs.gerenciaLocal) }.getOrNull()) != null)
            .put("mantemServidor", c.gerencia?.servidor != null && c.conversa?.url != null)
    } catch (e: Exception) {
        JSONObject().put("valida", false).put("motivo", e.message ?: e.javaClass.simpleName)
    }

    override fun aplicarConfiguracao(texto: String): String? = naTela { repo.salvarLocal(texto) }

    override fun versoes() = JSONArray(repo.historico.versoes().map { JSONObject().put("id", it.id).put("em", DeviceStats.iso(it.quando)).put("bytes", it.bytes) })

    override fun versao(id: String) = repo.historico.texto(id)

    override fun mudarFonte(o: JSONObject): String? = naTela {
        val url = if (o.isNull("url")) null else o.optString("url").trim()
        when {
            url != null && url.isNotEmpty() && !url.startsWith("https://", true) && !url.startsWith("http://", true) -> "A URL precisa começar com https:// ou http://."
            url != null && prefs.urlGerenciada -> "A URL da lista é definida pelo MDM."
            !o.isNull("token") && prefs.tokenGerenciado -> "O token é definido pelo MDM."
            else -> {
                if (!o.isNull("nome")) prefs.nomeLocal = o.optString("nome").trim().take(60)
                if (url != null) {
                    // O token é do servidor atual: sem isto, trocar a URL bastaria para recebê-lo em outro lugar.
                    if (Injecao.site(url) != Injecao.site(prefs.configUrl) && !prefs.tokenGerenciado) prefs.token = ""
                    prefs.configUrl = url
                }
                if (!o.isNull("token")) prefs.token = o.optString("token").trim()
                when (o.optString("modo").lowercase()) {
                    "servidor" -> if (prefs.modoLocal) { if (prefs.configUrl.isBlank()) return@naTela "Informe a URL da lista." else repo.usarServidor() } else repo.refresh(force = true, config = true)
                    "local" -> if (!prefs.modoLocal) return@naTela repo.salvarLocal(repo.textoAtual().ifEmpty { EdicaoLocal.MODELO })
                    else -> if (url != null || !o.isNull("token")) repo.refresh(force = true, config = true)
                }
                null
            }
        }
    }

    // ------------------------------------------------------------ variáveis, comandos e rotinas

    override fun variaveis(): JSONArray = naTela {
        // O valor das que só ficam no aparelho (o token da autenticação, por exemplo) não aparece no painel.
        JSONArray(
            tracker.states.values.map { JSONObject().put("nome", it.variavel).put("sistema", it.sistema).put("valor", if (it.enviavel) it.valor else JSONObject.NULL).put("fonte", it.fonte).put("desde", DeviceStats.iso(it.desde)) } +
                repo.variaveisFixas.map { (k, v) -> JSONObject().put("nome", k).put("sistema", "").put("valor", v).put("fonte", "lista") },
        )
    }

    override fun comandos(lista: List<Pair<JSONObject, Long>>): JSONArray = naTela { JSONArray(lista.map { (o, em) -> comandos.daGerencia(o, em) }) }

    override fun registro() = comandos.registro

    override fun rotinas(): JSONObject = JSONObject()
        .put("rotinas", runCatching { JSONArray(prefs.gerenciaRotinas) }.getOrDefault(JSONArray()))
        .put("daLista", JSONArray(repo.rotinas.map { it.id }))

    override fun salvarRotinas(texto: String): String? = naTela {
        val a = JSONArray(texto)
        val lidas = LeitorLista.parseRotinas(a)
        when {
            a.length() > 50 -> "São no máximo 50 rotinas."
            lidas.size != a.length() -> "Uma das rotinas está incompleta: confira id (sem repetir), tipo e horário."
            else -> { prefs.gerenciaRotinas = a.toString(); null }
        }
    }

    // ------------------------------------------------------------ documentos e arquivos

    private val textos = TOPICOS.associate { it.first to it.second } + mapOf(
        "Exemplo" to "exemplo-apps.json", "Exemplo comentado" to "exemplo-apps-comentado.json", "Exemplo mínimo" to "exemplo-minimo.json",
    )

    override fun documentos() = textos.keys.toList()

    override fun documento(nome: String) = textos[nome]?.let { readAsset(ctx, it) }

    override fun midias() = JSONArray(Recursos.pasta(ctx).listFiles()?.sortedBy { it.name }.orEmpty().map { JSONObject().put("nome", it.name).put("bytes", it.length()) })

    override fun salvarMidia(nome: String, arquivo: File): String? {
        val n = Recursos.nomeValido(nome) ?: return "Nome inválido: use letras, números, ponto, hífen e sublinhado."
        if (Recursos.tipoImagem(arquivo.readBytes()) == null) return "Só imagens PNG, JPEG, GIF ou WebP."
        val pasta = Recursos.pasta(ctx).apply { mkdirs() }
        val destino = File(pasta, n)
        if (!destino.exists() && (pasta.list()?.size ?: 0) >= 50) return "São no máximo 50 imagens."
        arquivo.copyTo(destino, overwrite = true)
        return null
    }

    override fun apagarMidia(nome: String): Boolean = Recursos.nomeValido(nome)?.let { File(Recursos.pasta(ctx), it).delete() } ?: false

    override fun temporario(nome: String) = File(File(ctx.cacheDir, "gerencia"), nome)

    override fun instalar(arquivo: File): String? = updater.instalarEnviado(arquivo)

    private val localizador by lazy { Localizador(ctx) }

    override fun localizacao(comPosicao: Boolean): JSONObject = naTela {
        val o = if (comPosicao) localizador.consultar() else JSONObject().put("permissao", "desligada").put("posicao", JSONObject.NULL)
        val b = ctx.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
        val nivel = b?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) ?: -1
        o.put("bateriaPercentual", if (nivel < 0) JSONObject.NULL else nivel * 100 / (b?.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100) ?: 100))
            .put("carregando", (b?.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0)
            .put("telaAcesa", ctx.getSystemService(android.os.PowerManager::class.java).isInteractive)
            .put("atendeComTelaApagada", ServicoGerencia.acordado)
            // Por que não atende agora: "horario", "bateria" ou null (atende, ou a lista não liga).
            .put("telaApagadaPausa", ServicoGerencia.estado?.takeIf { it != Vigilia.ATIVA }?.nome ?: JSONObject.NULL)
            .put("telaApagadaVolta", ServicoGerencia.volta() ?: JSONObject.NULL)
            .put("chamandoSegundos", comandos.chamandoSegundos())
            .put("rede", runCatching { telemetry.network() }.getOrNull() ?: JSONObject.NULL)
    }

    override fun apk(): JSONObject = JSONObject().put("regra", repo.regraApk.nome).put("modo", if (prefs.modoLocal) "local" else "servidor").put("url", AppLog.limpa(prefs.configUrl) ?: JSONObject.NULL)
        .put("temToken", prefs.token.isNotEmpty() || prefs.chaveLista.isNotEmpty()).put("tokenNoApp", ApkInicial.tokenNoApp).put("arquivo", ApkInicial.nomeArquivo(ctx))

    override fun gerarApk(comToken: Boolean) = ApkInicial.nomeArquivo(ctx) to ApkInicial.gerar(ctx, prefs, repo, comToken)

    override fun captura(): Pair<ByteArray?, String?> {
        val espera = java.util.concurrent.ArrayBlockingQueue<Pair<Bitmap?, String?>>(1)
        main.post { runCatching { pegarTela { b, motivo -> espera.offer(b to motivo) } }.onFailure { espera.offer(null to (it.message ?: "falhou")) } }
        val (b, motivo) = espera.poll(10, TimeUnit.SECONDS) ?: return null to "O aparelho não respondeu a tempo."
        if (b == null) return null to motivo
        val saida = ByteArrayOutputStream()
        val largura = minOf(b.width, 1080)
        val menor = if (largura == b.width) b else Bitmap.createScaledBitmap(b, largura, b.height * largura / b.width, true)
        menor.compress(Bitmap.CompressFormat.JPEG, 80, saida)
        return saida.toByteArray() to null
    }

    // ------------------------------------------------------------ aparência

    override fun recurso(ref: String?) = Recursos.resposta(ctx, ref)

    override fun css(a: AparenciaPagina) = a.textoCss(ctx)

    override fun js(cfg: GerenciaConfig): String? =
        listOfNotNull(cfg.jsUrl?.let { Recursos.bytes(ctx, it)?.toString(Charsets.UTF_8) }, cfg.js).joinToString("\n;\n").ifEmpty { null }

    override fun pagina() = ctx.resources.openRawResource(R.raw.gerencia).use { it.readBytes().toString(Charsets.UTF_8) }
}
