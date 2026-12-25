package br.com.hubweb

import android.net.Uri

/**
 * Uma captura de um item (`capturas`, ou o antigo `usuario`): o que ler da página e em qual variável guardar.
 * `json` é o bloco original, repassado ao script da página; as demais propriedades são o que o app nativo precisa saber.
 */
data class CapturaConfig(
    /** Nome da variável, em minúsculas; "usuario" é quem está logado no sistema. */
    val variavel: String,
    /** endpoint, elemento, cookie, storage, js, url, titulo, resposta, formulario, requisicao ou cracha. */
    val tipo: String,
    val json: String,
    /** Apaga o valor quando o timeout de inatividade volta ao launcher (aparelho compartilhado). */
    val limparNoTimeout: Boolean,
    /** cracha: sem identificação não abre o sistema. */
    val crachaObrigatorio: Boolean,
    /** cracha: formato aceito (expressão regular completa), ex.: ^\d{6}$ */
    val regex: String?,
    /**
     * [IMEDIATO] (evento na hora), [PERIODICO] (o valor atual a cada [envioSegundos]), [LOCAL] (não sai do aparelho) ou
     * [TELEMETRIA] (só o `usuario` antigo: vai na telemetria periódica).
     */
    val envio: String,
    val envioSegundos: Int = 300,
    /** O valor sobrevive ao reinício do aparelho. */
    val manter: Boolean = false,
) {
    companion object {
        const val IMEDIATO = "imediato"
        const val PERIODICO = "periodico"
        const val LOCAL = "local"
        const val TELEMETRIA = "telemetria"

        /** `usuario` antigo: tipos que, por padrão, enviam evento; os de consulta contínua vão na telemetria. */
        val EVENTO_PADRAO = setOf("formulario", "requisicao", "resposta", "cracha")

        val TIPOS = setOf(
            "endpoint", "elemento", "cookie", "storage", "js", "url", "titulo",
            "resposta", "formulario", "requisicao", "cracha",
        )
    }
}

/** Uma entrada de `requer`: a variável exigida e a mensagem mostrada quando ela está vazia. */
data class Requisito(val variavel: String, val mensagem: String?)

/**
 * Uma janela em que o sistema funciona (`horarios` do item). Todos os limites são opcionais e valem juntos:
 * [de]/[ate] (ms; período de datas), [dias] (Calendar.DAY_OF_WEEK: 1 = domingo ... 7 = sábado; vazio = todos) e
 * [inicioMin]/[fimMin] (minutos desde 0h; início inclusive, fim exclusive; início maior que o fim atravessa a meia-noite).
 */
data class Horario(
    val de: Long?,
    val ate: Long?,
    val dias: Set<Int>,
    val inicioMin: Int?,
    val fimMin: Int?,
) {
    fun vale(agora: Long): Boolean {
        if (de != null && agora < de) return false
        if (ate != null && agora > ate) return false
        val c = java.util.Calendar.getInstance().apply { timeInMillis = agora }
        val dia = c.get(java.util.Calendar.DAY_OF_WEEK)
        val ontem = if (dia == 1) 7 else dia - 1
        val min = c.get(java.util.Calendar.HOUR_OF_DAY) * 60 + c.get(java.util.Calendar.MINUTE)
        val ini = inicioMin
        val fim = fimMin
        fun diaOk(d: Int) = dias.isEmpty() || d in dias
        return when {
            ini != null && fim != null && ini > fim -> // atravessa a meia-noite: a parte da madrugada é do dia anterior
                (min >= ini && diaOk(dia)) || (min < fim && diaOk(ontem))
            ini != null && fim != null -> min in ini until fim && diaOk(dia)
            ini != null -> min >= ini && diaOk(dia)
            fim != null -> min < fim && diaOk(dia)
            else -> diaOk(dia)
        }
    }
}

/**
 * Onde um botão flutuante travado fica: um `canto` (inferior-direita, inferior-esquerda, superior-direita,
 * superior-esquerda, meio-direita, meio-esquerda) ou uma posição `x`/`y` em fração (0 a 1) da área livre da tela.
 */
data class PosicaoFab(val canto: String? = null, val x: Float? = null, val y: Float? = null) {
    companion object {
        val CANTOS = setOf(
            "inferior-direita", "inferior-esquerda", "superior-direita", "superior-esquerda",
            "meio-direita", "meio-esquerda",
        )
    }
}

/** Um item do launcher, vindo do JSON remoto. */
data class AppItem(
    val nome: String,
    val urlInicial: String,
    // Globs (ex.: app.exemplo.com/ + asterisco) casados contra host + caminho.
    val urlPermitida: List<String>,
    val icone: String?,
    val permitirCopiarColar: Boolean,
    val permitirHttp: Boolean,
    val ordem: Int,
    val grupo: String?,
    /** "auto", "retrato" ou "paisagem". */
    val orientacao: String,
    val userAgent: String?,
    val zoom: Int,
    val permitirUpload: Boolean,
    val permitirDownload: Boolean,
    val permitirCamera: Boolean,
    /** Como identificar o usuário logado neste sistema; pode haver várias detecções (vazio = não identifica). */
    val capturas: List<CapturaConfig> = emptyList(),
    /** Barra do sistema (launcher, voltar, atualizar, início): aparece já visível ao abrir? E quais botões ela tem. */
    val barraVisivel: Boolean = true,
    val barraVoltar: Boolean = true,
    val barraAtualizar: Boolean = true,
    val barraInicio: Boolean = true,
    /** Botões em destaque na barra; os outros ficam em "Mais opções". null = todos na barra (veja [Barra]). */
    val barraPrincipais: List<String>? = null,
    /** Onde fica a barra: "topo" (padrão) ou "baixo". */
    val barraPosicao: String = "topo",
    /** Barra de atalhos para outros sistemas (`atalhos`); null = sem ela. */
    val atalhos: AtalhosConfig? = null,
    /** Botão flutuante travado: não pode ser arrastado e fica em `flutuantePosicao` (padrão: canto inferior direito). */
    val flutuanteTravado: Boolean = false,
    val flutuantePosicao: PosicaoFab? = null,
    /** Botão flutuante opcional: ligado ou não na primeira vez que o item aparece na lista (depois vale a escolha do usuário). */
    val flutuanteInicial: Boolean = false,
    /** Mostra um botão para ler código de barras/QR pela câmera e digitá-lo no campo focado da página. */
    val leitorCamera: Boolean = false,
    /** O que enviar depois do código: "enter" (padrão), "tab" ou "" (nada). */
    val leitorSufixo: String = "enter",
    /** Aparece como cartão no launcher (hub). */
    val hub: Boolean = true,
    /** Também (ou só) vira um botão flutuante com popup. */
    val flutuante: Boolean = false,
    /** Para itens flutuantes: true = botão sempre ligado (o usuário não pode desligar); false = o usuário escolhe. */
    val obrigatorio: Boolean = false,
    /** Se a urlInicial tem variáveis (usuário, rede, nome do aparelho...), volta à urlInicial quando uma delas muda (as que mudam o tempo todo são ignoradas). */
    val recarregarAoMudar: Boolean = true,
    /** Motor de navegação: "webview" (padrão, o do Android) ou "gecko" (Firefox embutido; só nas builds com GeckoView). */
    val motor: String = "webview",
    /** Com motor "auto": versão principal mínima do WebView; abaixo dela o sistema abre no Gecko. */
    val webviewMinimo: Int = Motor.MINIMO_PADRAO,
    /** Janelas de funcionamento (datas, dias da semana, horas); vazio = sempre disponível. Fora delas o sistema some. */
    val horarios: List<Horario> = emptyList(),
    /** SHA-256 (hex) do PIN pedido ao abrir o sistema; null = sem PIN. */
    val pinSha256: String? = null,
    /** Minutos em que um PIN digitado vale (0 = pede a cada abertura). */
    val pinValidadeMin: Int = 0,
    /** O usuário pode apagar o cache e os dados deste sistema segurando o cartão dele no hub por 3 segundos. */
    val permitirLimparCache: Boolean = false,
    /** Impede captura de tela e gravação enquanto este sistema está aberto (FLAG_SECURE). */
    val bloquearCaptura: Boolean = false,
    /** Grupo de cookies e armazenamento (veja [Sessoes]); null = o cofre comum a todos, "isolada" = só deste sistema. */
    val sessao: String? = null,
    /** Pasta do hub: itens com o mesmo nome de pasta ficam juntos num cartão só. */
    val pasta: String? = null,
    /** Teclado da tela: "livre", "bloqueado" ou "fixado" (veja [Teclado]). */
    val teclado: String = "livre",
    /** A barra ganha um botão para o usuário alternar o modo do teclado. */
    val tecladoBotao: Boolean = false,
    /** Como o modo "bloqueado" esconde o teclado: "fechar" ou "desligar" (veja [Teclado]). */
    val tecladoBloqueio: String = "fechar",
    /** Impressoras que as páginas deste sistema podem usar (`window.HubWebImprimir`); null = nenhuma. */
    val imprimir: ImprimirItem? = null,
    /** O limite que vale para este sistema (`imprimirLimites`, por cima de `impressoras.limites`). */
    val limitesImpressao: LimitesImpressao = LimitesImpressao(),
    /** Botão de acessibilidade na barra; null = sem botão (veja [Acessibilidade]). */
    val acessibilidade: AcessibilidadeConfig? = null,
    /** Variáveis que precisam estar preenchidas para o sistema abrir. */
    val requer: List<Requisito> = emptyList(),
    /** Página do hub (1, 2, 3...) em que o cartão aparece; 0 = automático. Só vale com páginas ligadas (veja `aparencia.itensPorPagina`). */
    val pagina: Int = 0,
    /** Nome do pacote de um app instalado no aparelho (ex.: com.android.chrome): o cartão abre esse app em vez de uma URL. */
    val pacote: String? = null,
    /** Só abre depois de o colaborador se identificar (bloco `autenticacao` da lista). */
    val autenticar: Boolean = false,
    /** Texto do aviso quando o app do `pacote` não está instalado; null = o padrão. */
    val avisoNaoInstalado: String? = null,
    /** Item `pacote`: conta o tempo de uso do app (fora do HubWeb) na telemetria e manda o evento `app_fechado`. */
    val medirTempo: Boolean = true,
    /** Registro de uso deste sistema (bloco `uso` do item). */
    val uso: UsoItem = UsoItem(),
    /** Lembrar o colaborador entre fechar e abrir o app, quando ele se identifica para abrir este sistema; null = vale `autenticacao.lembrar`. */
    val lembrarColaborador: Boolean? = null,
    /** Recarrega a página sozinha de tempos em tempos (bloco `atualizacaoAuto`); desligada por padrão. */
    val atualizacaoAuto: AtualizacaoAutoConfig = AtualizacaoAutoConfig(),
    /** Cookies e chaves do localStorage gravados antes de o sistema abrir (veja [Injetor]). */
    val cookies: List<CookieInjetado> = emptyList(),
    val armazenamento: List<ArmazenamentoInjetado> = emptyList(),
    /** O que continua liberado quando [permitirCopiarColar] é false; null = nada. */
    val copiaParcial: RegraCopia? = null,
) {
    val id: String get() = "$nome|$urlInicial"

    /** A lista mudou algo que pede abrir a página de novo? Os atalhos não: a barra deles já segue a lista em vigor. */
    fun mudouPara(novo: AppItem) = copy(atalhos = null) != novo.copy(atalhos = null)

    /** Hosts do sistema (da urlInicial e das urlPermitida sem curinga no início), para limpar cookies e dados dele. */
    fun hosts(): Set<String> {
        val out = linkedSetOf<String>()
        Uri.parse(urlInicial).host?.let { out += it }
        for (g in urlPermitida) {
            val h = g.trim().replace(SCHEME_PREFIX, "").substringBefore('/').substringBefore(':').removePrefix("*.")
            if (h.isNotEmpty() && '*' !in h && '?' !in h) out += h
        }
        return out
    }

    /** O sistema pode ser usado agora? (sem `horarios`, sempre; com, se alguma janela vale.) */
    fun disponivel(agora: Long): Boolean = horarios.isEmpty() || horarios.any { it.vale(agora) }

    private val matchers: List<Regex> by lazy { urlPermitida.map(::globToRegex) }

    /** O esquema é aceito e o host+caminho casa com algum glob permitido? */
    // Só o host de cada glob (sem esquema nem caminho), para validar a origem de URLs blob:.
    private val hostMatchers: List<Regex> by lazy {
        urlPermitida.map { globToRegex(it.trim().replace(SCHEME_PREFIX, "").substringBefore('/')) }
    }

    fun allows(uri: Uri): Boolean {
        if (uri.scheme.equals("blob", ignoreCase = true)) return allowsBlob(uri)
        if (!schemeAllowed(uri)) return false
        val host = uri.host ?: return false
        val path = uri.encodedPath.orEmpty().ifEmpty { "/" }
        val semPorta = host + path
        val comPorta = if (uri.port != -1) "$host:${uri.port}$path" else semPorta
        return matchers.any { it.matches(semPorta) || it.matches(comPorta) }
    }

    /** blob:https://host/uuid — o caminho é um UUID, então só a origem (host) precisa ser permitida. */
    private fun allowsBlob(uri: Uri): Boolean {
        val inner = Uri.parse(uri.schemeSpecificPart)
        if (!schemeAllowed(inner)) return false
        val host = inner.host ?: return false
        val hostPort = if (inner.port != -1) "$host:${inner.port}" else host
        return hostMatchers.any { it.matches(host) || it.matches(hostPort) }
    }

    fun schemeAllowed(uri: Uri): Boolean {
        val s = uri.scheme?.lowercase()
        return s == "https" || (s == "http" && permitirHttp)
    }
}

private val SCHEME_PREFIX = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://")

/** "*" = qualquer coisa, "?" = um caractere; o resto é literal. Sem diferenciar maiúsculas. */
fun globToRegex(glob: String): Regex {
    val g = glob.trim().replace(SCHEME_PREFIX, "")
    val sb = StringBuilder()
    for (c in g) when (c) {
        '*' -> sb.append(".*")
        '?' -> sb.append('.')
        else -> sb.append(Regex.escape(c.toString()))
    }
    return Regex(sb.toString(), RegexOption.IGNORE_CASE)
}
