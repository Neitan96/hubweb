package br.com.hubweb

import android.app.ActivityManager
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread
import kotlin.random.Random

/** Config "telemetria" da lista: POST periódico enquanto o app está aberto. */
class TelemetriaConfig(
    val url: String,
    val frequenciaSegundos: Int,
    /** Token próprio; se ausente, usa o da lista quando for o mesmo servidor. */
    val token: String?,
    val localizacao: Boolean,
    /** Blocos do payload que NÃO vão no envio (ex.: "hardware", "permissoes"); `timestamp` e `dispositivo` sempre vão. */
    val excluir: Set<String> = emptySet(),
)

/**
 * Config "eventos" da lista: para onde vão, na hora, os logins/logouts das detecções por evento
 * (formulário, requisição, resposta, crachá). Com `url` é um endpoint **próprio**; sem `url`, vai para o mesmo
 * endpoint da telemetria (o envelope `tipo` diferencia). `ativo: false` desliga os eventos.
 */
class EventosConfig(
    val url: String?,
    /** Token do endpoint próprio; se ausente, usa o da telemetria (mesmo endpoint) ou o da lista (mesmo servidor). */
    val token: String?,
    val ativo: Boolean = true,
    /** false = não envia os eventos de erro/falha do app (AppLog). */
    val erros: Boolean = true,
    /** false = não envia o evento `flutuante_aberto` a cada abertura de um botão flutuante. */
    val flutuantes: Boolean = true,
)

/**
 * Config "calculadora" da lista: controla o botão flutuante da calculadora.
 * `habilitada` = o usuário pode ter a calculadora (false esconde o botão e tira da lista de escolha);
 * `obrigatoria` = sempre ligada, o usuário não desliga; `inicial` = ligada ou não na primeira vez que a lista chega
 * (só vale quando é opcional; depois manda a escolha do usuário). `inicial` null = não define (desligada).
 */
class CalculadoraConfig(
    val habilitada: Boolean = true,
    val obrigatoria: Boolean = false,
    val inicial: Boolean? = null,
    /** Botão travado: o usuário não arrasta; fica em `posicao` (padrão: canto inferior direito). */
    val travada: Boolean = false,
    val posicao: PosicaoFab? = null,
)

/**
 * Bloco "aparencia" da lista: personaliza o cabeçalho do hub.
 * `nome` troca o título "HubWeb"; `logoUrl` põe uma imagem no lugar do nome (baixada só quando a URL muda);
 * os `ocultar*` escondem botões e a linha de última atualização; `toquesSecreto` é quantos toques rápidos no
 * título/logo abrem as configurações (o jeito de entrar quando a engrenagem está oculta); `colunas` fixa o número
 * de colunas do grid do hub (0 ou ausente = automático).
 */
class Aparencia(
    val nome: String? = null,
    val logoUrl: String? = null,
    val logoAltura: Int = 32,
    val ocultarAtualizar: Boolean = false,
    val ocultarConfiguracoes: Boolean = false,
    val ocultarUltimaAtualizacao: Boolean = false,
    /** Esconde o aviso de que a lista não pôde ser obtida ("Sem acesso à lista", "Falha ao carregar"). */
    val ocultarAvisoLista: Boolean = false,
    val toquesSecreto: Int = 7,
    /** Colunas do grid do hub (1 a 8); 0 = automático, conforme a largura da tela. */
    val colunas: Int = 0,
    /** Mostra as bolinhas que indicam a página do hub (só com páginas). */
    val indicadorPaginas: Boolean = true,
    /** Quantos cartões por página do hub; 0 = tudo numa tela só. Com páginas, o usuário troca deslizando para os lados. */
    val itensPorPagina: Int = 0,
)

/**
 * Quando e com que frequência buscar um JSON (a lista ou as dicas).
 * `intervaloSegundos` é o mínimo entre duas buscas automáticas (10 a 86400); `quando` diz o que dispara uma busca:
 * `abrir` (o app foi aberto ou trazido para a frente) e/ou `hub` (o usuário voltou ao launcher); vazio = só pelo botão;
 * `espalharSegundos` adia cada busca automática por um tempo aleatório de 0 a N s, para centenas de aparelhos não
 * baterem no servidor ao mesmo tempo.
 */
class RegraAtualizacao(
    val intervaloSegundos: Int = 60,
    val quando: Set<String> = setOf("abrir"),
    val espalharSegundos: Int = 0,
    /** false desliga a verificação automática (lista e dicas: o botão ainda busca; app: nenhuma verificação). */
    val ativo: Boolean = true,
    /** Liberação em etapas da versão nova do app (só vale em `atualizacao.app`); null = todos já. */
    val rollout: Rollout? = null,
    /** Só na regra da lista: de quantas em quantas horas buscar a lista com o app fechado (0 = não busca; padrão 6). */
    val segundoPlanoHoras: Int = 6,
    /**
     * true = esta regra só atualiza pelas Configurações do app (botão "Atualizar agora" / Salvar): nenhuma busca automática,
     * nem em segundo plano, e o botão de atualizar do hub some. Sem lista em cache a primeira busca acontece mesmo assim.
     */
    val somenteConfiguracoes: Boolean = false,
    /**
     * Seta de atualizar no hub (só vale em `atualizacao.sistemas`): true mostra, false esconde; null = segue [somenteConfiguracoes]
     * (esconde quando a lista só atualiza pelas Configurações). `aparencia.ocultarAtualizar` esconde de qualquer jeito.
     * A seta sempre busca na hora, mesmo com `somenteConfiguracoes`.
     */
    val botaoNoHub: Boolean? = null,
    /** Só atualiza até esta versão (inclusive), ex.: "1.0.30"; null = sempre a mais nova (só vale em `atualizacao.app`). */
    val versaoMaxima: String? = null,
    /** Versão mínima permitida: abaixo dela o aparelho bloqueia os sistemas até atualizar (só vale em `atualizacao.app`). */
    val versaoMinima: String? = null,
    /** Variante do app: true = com Gecko, false = sem; null = a que está instalada (só vale em `atualizacao.app`). */
    val gecko: Boolean? = null,
)

/**
 * Quem recebe a versão nova do app: [somente] (nomes, ids ou seriais; sempre recebem), os [percentual] % dos aparelhos
 * (sorteio fixo pelo serial) e só depois de [apartirDe] (ms; null = já).
 */
/** A regra deixa a busca em segundo plano (app fechado) ligada? */
val RegraAtualizacao.segundoPlanoEfetivo: Int get() = if (!ativo || somenteConfiguracoes) 0 else segundoPlanoHoras

class Rollout(val percentual: Int = 100, val apartirDe: Long? = null, val somente: Set<String> = emptySet()) {
    fun inclui(serial: String, id: String, nome: String, agora: Long, nomeApp: String? = null): Boolean {
        if (apartirDe != null && agora < apartirDe) return false
        if (somente.isNotEmpty() && somente.any { it.equals(serial, true) || it.equals(id, true) || it.equals(nome, true) || (nomeApp != null && it.equals(nomeApp, true)) }) return true
        if (percentual >= 100) return true
        val balde = (serial.fold(7L) { a, c -> a * 31 + c.code }.mod(100L)).toInt()
        return balde < percentual
    }
}

/** Bloco "atualizacao" da lista: uma regra para a lista, outra para as dicas e outra para a verificação do app. */
class Atualizacao(
    val lista: RegraAtualizacao = RegraAtualizacao(),
    val dicas: RegraAtualizacao = RegraAtualizacao(),
    /** Verificação de versão nova do app (GitHub Releases): padrão a cada 6 h, ao abrir o app e ao voltar ao hub. */
    val app: RegraAtualizacao = REGRA_APP_PADRAO,
)

val REGRA_APP_PADRAO = RegraAtualizacao(intervaloSegundos = 21_600, quando = setOf("abrir", "hub"))

/**
 * `abrirAoEntrar`: abre um sistema sozinho ao entrar no app. [url] (opcional) é a página em que ele abre, no lugar da
 * `urlInicial`; [quando] é `"iniciar"` (só ao abrir o app) ou `"sempre"` (toda vez que o app volta ao primeiro plano).
 */
class AbrirAoEntrar(val sistema: String, val url: String?, val quando: String)

/** Limites que geram o evento `alerta` (bateria baixa, pouco armazenamento); 0 = não avisa. */
class AlertasConfig(val bateriaPercentual: Int = 0, val armazenamentoMb: Long = 0)

/**
 * Comando remoto da lista (`comandos`): executado uma vez por [id] neste aparelho. [tipo]: reiniciarApp, limparDados,
 * atualizarApp, abrirSistema (com [sistema] e [url] opcional) ou voltarAoHub. [alvo] (opcional) restringe a um aparelho
 * (nome, id ou serial). `definirVariavel` usa [variavel], [valor] ("" apaga), [manter], [envio] e [envioSegundos].
 */
class Comando(
    val id: String, val tipo: String, val sistema: String?, val url: String?, val alvo: String?,
    val variavel: String = "", val valor: String = "", val manter: Boolean = false,
    val envio: String = CapturaConfig.LOCAL, val envioSegundos: Int = 300,
)

/** Uma faixa de `sistemasAbertos`: a partir de [ramMinimaMb] de RAM, mantém [quantidade] sistemas abertos. */
class FaixaRam(val ramMinimaMb: Long, val quantidade: Int)

class Config(
    val items: List<AppItem>,
    val fundoUrl: String?,
    val senhaSha256: String?,
    /** null = a lista não define; o app usa a configuração local. */
    val modoKiosk: Boolean?,
    /** Texto do rodapé do launcher; null ou vazio = não mostra. */
    val rodape: String? = null,
    val telemetria: TelemetriaConfig? = null,
    val eventos: EventosConfig? = null,
    /** Controle da calculadora flutuante; null = não define (disponível, opcional, desligada). */
    val calculadora: CalculadoraConfig? = null,
    val aparencia: Aparencia? = null,
    val dicas: DicasConfig? = null,
    val atualizacao: Atualizacao? = null,
    /** Minutos sem toque/tecla até voltar ao launcher (0 = desligado); null = a lista não define (vale 30). */
    val timeoutInatividadeMin: Int? = null,
    /** Faixas de RAM para a quantidade de sistemas abertos; null = a lista não define (vale 2). */
    val sistemasAbertos: List<FaixaRam>? = null,
    /** Nova URL da lista (http/https); null = não troca. */
    val novaConfigUrl: String? = null,
    /** Novo token da lista; null = não troca, "" = apaga o token. */
    val novoToken: String? = null,
    /** "versao" do JSON da lista (informativa; vai na telemetria); null = não informada. */
    val versaoLista: Int? = null,
    /** Sistema a abrir sozinho ao entrar no app; null = não abre (fica no launcher). */
    val abrirAoEntrar: AbrirAoEntrar? = null,
    /** Desativa o aparelho: some a logo e todos os sistemas, e nada abre (a lista continua sendo consultada). */
    val desativado: Boolean = false,
    /** Texto mostrado no lugar dos sistemas quando o aparelho está desativado. */
    val mensagemDesativado: String? = null,
    /** Remoção completa: o app apaga URL, token e tudo o que guardou, e volta ao estado de recém-instalado. */
    val remover: Boolean = false,
    /** Horas sem conseguir baixar a lista até o app se desativar sozinho; null/0 = não desativa. */
    val desativarSemListaHoras: Int? = null,
    /** Nome do aparelho definido pela lista (vale mais que o digitado nas Configurações); null = não define. */
    val nomeDispositivo: String? = null,
    val alertas: AlertasConfig? = null,
    val comandos: List<Comando> = emptyList(),
    /** Só o aparelho com este nome, id ou serial obedece ao `remover`; null = todos. */
    val removerSerial: String? = null,
    /** Consulta periódica de notificações (pop-up e alerta); null = a lista não define (vale o que está nas Configurações). */
    val notificacoes: NotificacoesConfig? = null,
    /** Bloco `seguranca` (rede permitida, cerca, aparelho adulterado, Configurações, captura de tela); null = a lista não define. */
    val seguranca: SegurancaConfig? = null,
    /** Bloco `autenticacao`: o colaborador se identifica (matrícula/crachá) para usar o app ou certos sistemas; null = não exige. */
    val autenticacao: AutenticacaoConfig? = null,
    /** Bloco `rotinas`: comandos que o aparelho executa sozinho em horários programados; vazio = nenhuma. */
    val rotinas: List<Rotina> = emptyList(),
    /** Bloco `uso`: registro detalhado dos períodos de uso; null = a lista não pede. */
    val registroUso: UsoConfig? = null,
    /** Bloco `variaveis`: valores fixos escritos na lista. */
    val variaveis: Map<String, String> = emptyMap(),
    /** Bloco `conversa`: chat pela rede local; null = desligado. */
    val conversa: ConversaConfig? = null,
    /** Chaves do JSON que o app não lê (veja [ChavesConhecidas]). */
    val chavesDesconhecidas: List<String> = emptyList(),
)

/**
 * Busca o JSON da lista em segundo plano e guarda em cache (filesDir/apps.json).
 * Se a URL estiver indisponível ou o JSON for inválido, o último cache válido continua valendo.
 * A imagem de fundo (`fundoUrl`) só é baixada de novo quando a URL muda.
 */
class ConfigRepo(private val ctx: Context, private val prefs: Prefs) {
    private val file = File(ctx.filesDir, "apps.json")
    private val bgFile = File(ctx.filesDir, "fundo.img")
    private val logoFile = File(ctx.filesDir, "logo.img")
    private var logoLoading = false
    private val main = Handler(Looper.getMainLooper())
    private var agendado = false // há uma busca esperando o atraso aleatório (espalharSegundos)
    private var bgLoading = false

    private var listaItens by mutableStateOf<List<AppItem>>(emptyList())
    private var listaFloating by mutableStateOf<List<AppItem>>(emptyList())
    private var listaLogo by mutableStateOf<ImageBitmap?>(null)

    /** Aparelho desativado pela lista (`desativado`) ou por ficar tempo demais sem ela (`desativarSemListaHoras`). */
    private var desativadoLista by mutableStateOf(false)
    private var mensagemLista by mutableStateOf<String?>(null)
    private var semListaHoras by mutableStateOf<Int?>(null)
    private var relogio by mutableLongStateOf(Relogio.agora())
    /** Motivo de bloqueio por segurança (rede, área, aparelho adulterado), definido pela [Guarda]; null = liberado. */
    private var bloqueioSeguranca by mutableStateOf<String?>(null)
    private val versaoInstalada: String =
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "0"

    var alertas by mutableStateOf<AlertasConfig?>(null); private set
    var notificacoes by mutableStateOf<NotificacoesConfig?>(null); private set
    var autenticacao by mutableStateOf<AutenticacaoConfig?>(null); private set
    var conversa by mutableStateOf<ConversaConfig?>(null); private set
    var chavesDesconhecidas by mutableStateOf<List<String>>(emptyList()); private set
    var seguranca by mutableStateOf<SegurancaConfig?>(null); private set
    var comandos: List<Comando> = emptyList(); private set
    var rotinas: List<Rotina> = emptyList(); private set
    var variaveisFixas: Map<String, String> = emptyMap(); private set
    /** Bloco `uso` em vigor (null = não registra). */
    var registroUso by mutableStateOf<UsoConfig?>(null); private set

    /** Chamado na thread principal quando a lista manda remover o aparelho (`remover`). */
    var onRemover: (() -> Unit)? = null

    /** "desativado", "semLista" ou null (em uso). Recalcula com [atualizarRelogio]. */
    val motivoBloqueio: String?
        get() {
            if (desativadoLista) return "desativado"
            if (versaoAbaixoDoMinimo) return "versao"
            if (bloqueioSeguranca != null) return "seguranca"
            val h = semListaHoras ?: return null
            val ref = prefs.listaOkEm.takeIf { it > 0 } ?: file.lastModified().takeIf { it > 0 } ?: return null
            return if (relogio >= ref && relogio - ref > h * 3_600_000L) "semLista" else null
        }
    val bloqueado: Boolean get() = motivoBloqueio != null
    val mensagemBloqueio: String
        get() = when (motivoBloqueio) {
            "desativado" -> mensagemLista ?: "Aparelho desativado."
            "versao" -> "A versão $versaoInstalada do HubWeb não é mais permitida (mínima: ${atualizacao.app.versaoMinima}). Atualize o app nas Configurações."
            "seguranca" -> bloqueioSeguranca.orEmpty()
            "semLista" -> "Este aparelho ficou ${semListaHoras} h sem acessar a lista e foi desativado. Conecte-o à rede para reativar."
            else -> ""
        }

    /** A versão instalada é mais velha que `atualizacao.app.versaoMinima`: os sistemas ficam bloqueados até atualizar. */
    val versaoAbaixoDoMinimo: Boolean
        get() = atualizacao.app.versaoMinima?.let { AppUpdater.maior(it, versaoInstalada) } == true

    /** A [Guarda] informa (a cada 15 s) o bloqueio por segurança em vigor, ou null. */
    fun definirBloqueioSeguranca(mensagem: String?) { if (bloqueioSeguranca != mensagem) bloqueioSeguranca = mensagem }

    /** O aparelho foi removido pela lista e ainda não recebeu uma URL nova. */
    val removido: Boolean get() = prefs.removido

    /** Chamar de tempos em tempos (o launcher faz a cada 15 s): reavalia o prazo de `desativarSemListaHoras`. */
    fun atualizarRelogio() { relogio = Relogio.agora() }

    /** Sistemas e botões flutuantes da lista; vazios com o aparelho desativado. */
    val items: List<AppItem> get() = if (bloqueado) emptyList() else listaItens.filter { it.disponivel(relogio) }
    val floating: List<AppItem> get() = if (bloqueado) emptyList() else listaFloating.filter { it.disponivel(relogio) }
    var rodape by mutableStateOf<String?>(null); private set
    var telemetria by mutableStateOf<TelemetriaConfig?>(null); private set
    var eventos by mutableStateOf<EventosConfig?>(null); private set
    var calculadora by mutableStateOf(CalculadoraConfig()); private set
    var lastUpdate by mutableStateOf(0L); private set
    var loading by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var background by mutableStateOf<ImageBitmap?>(null); private set
    val logo: ImageBitmap? get() = if (bloqueado) null else listaLogo
    var aparencia by mutableStateOf(Aparencia()); private set
    var dicas by mutableStateOf<DicasConfig?>(null); private set
    var atualizacao by mutableStateOf(Atualizacao()); private set

    /** RAM total do aparelho em MB, como o Android informa (fica um pouco abaixo do valor nominal: 4 GB aparece como ~3700). */
    val ramMb: Long = run {
        val info = ActivityManager.MemoryInfo()
        ctx.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
        info.totalMem / (1024 * 1024)
    }

    /** Valores em uso, vindos da lista (ou o padrão): timeout de inatividade e sistemas mantidos abertos. */
    var timeoutMin by mutableStateOf(prefs.timeoutMin); private set
    var versaoLista by mutableStateOf<Int?>(null); private set
    var abrirAoEntrar by mutableStateOf<AbrirAoEntrar?>(null); private set
    var sistemasAbertos by mutableStateOf(prefs.maxAlive); private set

    /** `modoKiosk` da última lista aplicada (null = a lista não define). Observável pela UI. */
    var modoKiosk by mutableStateOf(prefs.kioskRemote.let { if (it < 0) null else it == 1 }); private set

    /** Chamado na thread principal depois que uma lista nova foi aplicada. */
    var onApplied: (() -> Unit)? = null

    /**
     * Timeout de inatividade e quantidade de sistemas abertos vêm da lista. A quantidade sai da faixa de RAM de maior
     * `ramMinimaMb` que o aparelho atinge (menos RAM que todas as faixas = 1). A lista sem estas chaves vale 30 min e 2.
     * Os valores ficam em [Prefs], de onde o WebPool e a tela os leem.
     */
    private fun aplicarLimites(cfg: Config) {
        val timeout = cfg.timeoutInatividadeMin ?: 30
        val faixas = cfg.sistemasAbertos
        val abertos = if (faixas.isNullOrEmpty()) 2
        else faixas.filter { it.ramMinimaMb <= ramMb }.maxByOrNull { it.ramMinimaMb }?.quantidade ?: 1
        versaoLista = cfg.versaoLista
        abrirAoEntrar = cfg.abrirAoEntrar
        desativadoLista = cfg.desativado
        alertas = cfg.alertas
        notificacoes = cfg.notificacoes
        autenticacao = cfg.autenticacao
        seguranca = cfg.seguranca
        cfg.seguranca?.configuracoes.let { c ->
            prefs.senhaMaxTentativas = c?.tentativasMaximas ?: 5
            prefs.senhaBloqueioMin = c?.bloqueioMinutos ?: 5
            prefs.exigirSenha = c?.exigirSenha == true
        }
        comandos = cfg.comandos
        rotinas = cfg.rotinas
        variaveisFixas = cfg.variaveis
        conversa = cfg.conversa
        if (cfg.chavesDesconhecidas != chavesDesconhecidas && cfg.chavesDesconhecidas.isNotEmpty()) {
            AppLog.historico("lista → chaves desconhecidas (ignoradas): ${cfg.chavesDesconhecidas.joinToString()}")
        }
        chavesDesconhecidas = cfg.chavesDesconhecidas
        registroUso = cfg.registroUso
        prefs.nomeLista = cfg.nomeDispositivo.orEmpty()
        mensagemLista = cfg.mensagemDesativado
        semListaHoras = cfg.desativarSemListaHoras?.takeIf { it > 0 }
        relogio = Relogio.agora()
        prefs.timeoutMin = timeout
        prefs.maxAlive = abertos
        timeoutMin = timeout
        sistemasAbertos = abertos
    }

    fun loadCache() {
        if (!file.exists()) return
        try {
            val cfg = parseConfig(file.readText())
            listaItens = cfg.items
            listaFloating = cfg.items.filter { it.flutuante }
            rodape = cfg.rodape
            telemetria = cfg.telemetria
            eventos = cfg.eventos
            calculadora = cfg.calculadora ?: CalculadoraConfig()
            aparencia = cfg.aparencia ?: Aparencia()
            dicas = cfg.dicas
            atualizacao = cfg.atualizacao ?: Atualizacao()
            aplicarLimites(cfg)
            lastUpdate = file.lastModified()
            cfg.senhaSha256?.let { prefs.passSha256 = it }
            prefs.kioskRemote = cfg.modoKiosk?.let { if (it) 1 else 0 } ?: -1
            modoKiosk = cfg.modoKiosk
            syncBackground(cfg.fundoUrl)
            syncLogo(cfg.aparencia?.logoUrl)
        } catch (_: Exception) {
        }
    }

    /**
     * Busca a lista no servidor. `force` é uma ação do usuário (botão de atualizar, salvar configurações): ignora o
     * intervalo mínimo e os gatilhos (só segura um segundo toque em menos de 5 s). Sem `force`, `gatilho` diz o que
     * provocou a busca, `"abrir"` (o app foi aberto) ou `"hub"` (voltou ao launcher), e ela só acontece se a lista
     * permitir esse gatilho (`atualizacao.sistemas.quando`) e se já passou o intervalo mínimo desde a última tentativa
     * (guardada no aparelho, então fechar e abrir o app não zera). Sem lista em cache, busca em qualquer gatilho.
     */
    fun refresh(force: Boolean = false, gatilho: String = "abrir", config: Boolean = false) {
        val url = prefs.configUrl
        if (url.isBlank() || loading || agendado) return
        val now = System.currentTimeMillis()
        val last = prefs.listaTentativaEm
        val regra = atualizacao.lista
        val semCache = !file.exists()
        // "somenteConfiguracoes": só o que vem das Configurações do app busca (config = true); a 1ª lista sempre busca.
        if (regra.somenteConfiguracoes && !config && !semCache) return
        fun recente(ms: Long) = last != 0L && (now - last) in 0 until ms // relógio atrasado = não é recente
        if (force) {
            if (recente(5_000)) return
        } else if (semCache) {
            if (recente(regra.intervaloSegundos * 1000L)) return // servidor fora do ar: respeita o intervalo
        } else {
            if (!regra.ativo || gatilho !in regra.quando) return
            if (recente(regra.intervaloSegundos * 1000L)) return
        }
        prefs.listaTentativaEm = now
        // Espalha a carga: cada aparelho espera um tempo aleatório antes de buscar (não vale para o botão).
        val atraso = if (force || semCache || regra.espalharSegundos <= 0) 0L
        else Random.nextLong(regra.espalharSegundos * 1000L + 1)
        agendado = true
        val token = prefs.token
        thread(name = "hubweb-config") {
            if (atraso > 0) try { Thread.sleep(atraso) } catch (_: InterruptedException) {}
            main.post { agendado = false; loading = true }
            try {
                var text = fetch(url, token)
                var cfg = parseConfig(text) // lança exceção se inválido: o cache antigo fica
                // A lista pode mandar trocar a URL e/ou o token: só vale se a lista nova abrir com os valores novos.
                val troca = tentarTroca(cfg, url, token)
                if (troca != null) { text = troca.text; cfg = troca.cfg }
                // Remoção completa: só na segunda busca seguida com `remover` (uma lista errada não apaga a frota de uma vez)
                // e, se a lista trouxer `removerSerial`, só no aparelho citado.
                val alvo = cfg.removerSerial
                val meu = alvo == null || alvo.equals(DeviceInfo.serial(ctx), true) ||
                    alvo.equals(DeviceInfo.androidId(ctx), true) || DeviceInfo.ehMeuNome(alvo, ctx)
                val vezes = if (cfg.remover && meu) prefs.removerVistas + 1 else 0
                prefs.removerVistas = vezes
                if (vezes >= 2) { // a lista com `remover` não é guardada
                    main.post { loading = false; error = null; onRemover?.invoke() }
                    return@thread
                }
                val tmp = File(file.parentFile, "apps.json.tmp")
                tmp.writeText(text)
                if (!tmp.renameTo(file)) {
                    file.delete(); tmp.renameTo(file)
                }
                val novaCfg = cfg
                main.post {
                    if (troca != null) {
                        prefs.configUrl = troca.url
                        prefs.token = troca.token
                    }
                    val cfg = novaCfg
                    listaItens = cfg.items
                    listaFloating = cfg.items.filter { it.flutuante }
                    rodape = cfg.rodape
                    telemetria = cfg.telemetria
                    eventos = cfg.eventos
                    calculadora = cfg.calculadora ?: CalculadoraConfig()
                    aparencia = cfg.aparencia ?: Aparencia()
                    dicas = cfg.dicas
                    atualizacao = cfg.atualizacao ?: Atualizacao()
                    aplicarLimites(cfg)
                    lastUpdate = System.currentTimeMillis()
                    prefs.listaOkEm = Relogio.agora() // hora do servidor (ver Relogio)
                    error = null
                    loading = false
                    // Sem senha no JSON, mantém a última: uma lista incompleta não destrava as configurações.
                    cfg.senhaSha256?.let { prefs.passSha256 = it }
                    // Lista sem "modoKiosk" devolve o controle para a configuração do app.
                    prefs.kioskRemote = cfg.modoKiosk?.let { if (it) 1 else 0 } ?: -1
                    modoKiosk = cfg.modoKiosk
                    syncBackground(cfg.fundoUrl)
                    syncLogo(cfg.aparencia?.logoUrl)
                    onApplied?.invoke()
                }
            } catch (e: Exception) {
                AppLog.historico("lista → erro: ${e.message ?: e.javaClass.simpleName}")
                main.post {
                    error = e.message ?: e.javaClass.simpleName
                    loading = false
                }
            }
        }
    }
    private class Troca(val url: String, val token: String, val text: String, val cfg: Config)

    /**
     * `novaConfigUrl` e `novoToken` da lista: trocam a URL e/ou o token guardados no aparelho. Antes de adotar, busca a
     * lista com os valores novos; se não abrir (ou não for um JSON válido), nada muda e o aparelho segue com os atuais
     * (evita perder o acesso por um valor errado). Valores vindos do MDM não são trocados. Retorna null sem troca.
     */
    private fun tentarTroca(cfg: Config, url: String, token: String): Troca? {
        val nu = if (prefs.urlGerenciada) url else cfg.novaConfigUrl ?: url
        val nt = if (prefs.tokenGerenciado) token else cfg.novoToken ?: token
        if (nu == url && nt == token) return null
        return try {
            val t = fetch(nu, nt)
            Troca(nu, nt, t, parseConfig(t))
        } catch (_: Exception) {
            null
        }
    }

    private fun fetch(url: String, token: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("Accept", "application/json")
            // POST com os dados do aparelho: o servidor pode devolver uma lista por aparelho na mesma URL.
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            // O token só viaja por HTTPS.
            if (token.isNotBlank() && url.startsWith("https://", ignoreCase = true)) {
                conn.setRequestProperty("Authorization", "Bearer $token")
            }
            val t0 = System.currentTimeMillis()
            conn.outputStream.use { it.write(DeviceInfo.corpoPost(ctx)) }
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            Relogio.atualizar(conn.getHeaderFieldDate("Date", 0L), t0, System.currentTimeMillis()) // hora do servidor
            if (conn.contentLengthLong > MAX_BYTES) throw IllegalStateException("JSON muito grande")
            val bytes = conn.inputStream.use { it.readBytes() }
            if (bytes.size > MAX_BYTES) throw IllegalStateException("JSON muito grande")
            // Com chave configurada, só vale a lista assinada (HMAC-SHA256 hex do corpo no cabeçalho X-HubWeb-Assinatura).
            val chave = prefs.chaveLista
            if (chave.isNotEmpty()) {
                val ass = conn.getHeaderField("X-HubWeb-Assinatura")?.trim()?.lowercase().orEmpty()
                if (!java.security.MessageDigest.isEqual(ass.toByteArray(), hmacHex(chave, bytes).toByteArray())) {
                    throw IllegalStateException("assinatura da lista inválida ou ausente")
                }
            }
            return String(bytes, Charsets.UTF_8)
        } finally {
            conn.disconnect()
        }
    }

    // ------------------------------------------------------------ imagem de fundo

    /** Chamar na thread principal. Baixa só se a URL difere da que já está salva em disco. */
    private fun syncBackground(url: String?) {
        if (url == null) {
            bgFile.delete()
            prefs.fundoUrl = ""
            background = null
            return
        }
        // Enquanto a nova não chega (ou se o download falhar), continua a imagem anterior.
        if (background == null && bgFile.exists()) background = decodeBackground()
        if (url == prefs.fundoUrl && bgFile.exists()) return
        if (bgLoading) return
        bgLoading = true
        val token = prefs.token
        val configHost = runCatching { URL(prefs.configUrl).host }.getOrNull()
        thread(name = "hubweb-fundo") {
            try {
                val tmp = File(bgFile.parentFile, "fundo.img.tmp")
                downloadImage(url, token, configHost, tmp)
                if (!tmp.renameTo(bgFile)) {
                    bgFile.delete(); tmp.renameTo(bgFile)
                }
                val bmp = decodeBackground()
                main.post {
                    prefs.fundoUrl = url
                    background = bmp
                    bgLoading = false
                }
            } catch (_: Exception) {
                main.post { bgLoading = false } // tenta de novo no próximo refresh
            }
        }
    }

    private fun downloadImage(url: String, token: String, configHost: String?, to: File) {
        val u = URL(url)
        val conn = u.openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 20_000
            // O token só vai se a imagem estiver no mesmo servidor da lista e por HTTPS.
            if (token.isNotBlank() && u.protocol == "https" && u.host.equals(configHost, ignoreCase = true)) {
                conn.setRequestProperty("Authorization", "Bearer $token")
            }
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            if (conn.contentLengthLong > MAX_IMAGE) throw IllegalStateException("Imagem muito grande")
            conn.inputStream.use { input ->
                to.outputStream().use { out ->
                    val buf = ByteArray(16 * 1024)
                    var total = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > MAX_IMAGE) throw IllegalStateException("Imagem muito grande")
                        out.write(buf, 0, n)
                    }
                }
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(to.path, bounds)
            if (bounds.outWidth <= 0) {
                to.delete()
                throw IllegalStateException("Imagem inválida")
            }
        } finally {
            conn.disconnect()
        }
    }

    /** Reduz para no máx. ~2048px no maior lado, para não estourar a memória. */
    private fun decodeBackground(): ImageBitmap? = decodeImage(bgFile, 2048)

    private fun decodeImage(file: File, maxPx: Int): ImageBitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxPx) sample *= 2
        BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?.asImageBitmap()
    } catch (_: Throwable) {
        null
    }

    // ------------------------------------------------------------ logo do cabeçalho

    /** Igual ao fundo: chamar na thread principal; só baixa de novo se a URL mudar. Sem URL, remove a logo. */
    private fun syncLogo(url: String?) {
        if (url == null) {
            logoFile.delete()
            prefs.logoUrl = ""
            listaLogo = null
            return
        }
        if (listaLogo == null && logoFile.exists()) listaLogo = decodeImage(logoFile, 512)
        if (url == prefs.logoUrl && logoFile.exists()) return
        if (logoLoading) return
        logoLoading = true
        val token = prefs.token
        val configHost = runCatching { URL(prefs.configUrl).host }.getOrNull()
        thread(name = "hubweb-logo") {
            try {
                val tmp = File(logoFile.parentFile, "logo.img.tmp")
                downloadImage(url, token, configHost, tmp)
                if (!tmp.renameTo(logoFile)) {
                    logoFile.delete(); tmp.renameTo(logoFile)
                }
                val bmp = decodeImage(logoFile, 512)
                main.post {
                    prefs.logoUrl = url
                    listaLogo = bmp
                    logoLoading = false
                }
            } catch (_: Exception) {
                main.post { logoLoading = false } // tenta de novo no próximo refresh
            }
        }
    }

    companion object {
        private const val MAX_BYTES = 10_000_000
        private const val MAX_IMAGE = 15_000_000L

        /** Aceita `{"fundoUrl":"...","apps":[...]}` ou diretamente `[...]` (sem fundo). */
        fun parseConfig(text: String): Config {
            val t = text.trim().removePrefix("﻿")
            val root = if (t.startsWith("[")) null else EstruturaLista.normalizar(JSONObject(t))
            // "motorPadrao" (raiz): motor de todos os apps que não definem "motor" ("webview" ou "gecko").
            // Padrões de teclado para os itens que não definem.
            val tecladoPadrao = root?.str("tecladoPadrao")?.trim()?.lowercase()?.takeIf { it in Teclado.MODOS } ?: Teclado.LIVRE
            val tecladoBotaoPadrao = root?.bool("tecladoBotaoPadrao", false) ?: false
            val motorPadrao = when (root?.str("motorPadrao")?.trim()?.lowercase()) { "gecko" -> "gecko"; "auto" -> "auto"; else -> "webview" }
            val webviewMin = (root?.optInt("webviewMinimo", Motor.MINIMO_PADRAO) ?: Motor.MINIMO_PADRAO).coerceAtLeast(1)
            // "atualizacaoAutoPadrao" (raiz): atualização automática de todos os apps que não definem "atualizacaoAuto".
            val autoPadrao = AtualizacaoAutoConfig.parse(root?.opt("atualizacaoAutoPadrao"))
            val apps = parseApps(root?.getJSONArray("apps") ?: JSONArray(t), motorPadrao = motorPadrao, webviewMinimo = webviewMin, autoPadrao = autoPadrao, tecladoPadrao = tecladoPadrao, tecladoBotaoPadrao = tecladoBotaoPadrao)
            // Formato antigo: array "flutuantes" na raiz (itens só flutuantes). Ainda aceito.
            val legados = root?.optJSONArray("flutuantes")?.let { parseApps(it, legado = true, motorPadrao = motorPadrao, webviewMinimo = webviewMin, autoPadrao = autoPadrao, tecladoPadrao = tecladoPadrao, tecladoBotaoPadrao = tecladoBotaoPadrao) }.orEmpty()
            return finishConfig(root, (apps + legados).distinctBy { it.id }, ChavesConhecidas.desconhecidas(t))
        }

        /**
         * Itens de "apps". Cada um aparece no hub (`hub`, padrão true) e/ou como botão flutuante
         * (`flutuante`, padrão false); `flutuanteObrigatorio` trava o botão ligado.
         */
        private fun parseApps(
            arr: JSONArray, legado: Boolean = false, motorPadrao: String = "webview", webviewMinimo: Int = Motor.MINIMO_PADRAO,
            tecladoPadrao: String = Teclado.LIVRE, tecladoBotaoPadrao: Boolean = false,
            autoPadrao: AtualizacaoAutoConfig = AtualizacaoAutoConfig(),
        ): List<AppItem> {
            val out = ArrayList<AppItem>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val nome = o.str("nome")?.trim().orEmpty()
                // "pacote": abre um app instalado no aparelho (sem URL). A urlInicial interna é só um marcador.
                val pacote = o.str("pacote")?.trim()?.takeIf { PACOTE.matches(it) }
                val url = if (pacote != null) "pacote://$pacote" else o.str("urlInicial")?.trim().orEmpty()
                if (nome.isEmpty() || url.isEmpty()) continue
                val host = Uri.parse(url).host ?: continue
                val orient = when (o.str("orientacao")?.trim()?.lowercase()) {
                    "retrato", "portrait" -> "retrato"
                    "paisagem", "landscape" -> "paisagem"
                    "retrato-sensor", "portrait-sensor" -> "retrato-sensor"
                    "paisagem-sensor", "landscape-sensor" -> "paisagem-sensor"
                    else -> "auto"
                }
                out += AppItem(
                    nome = nome,
                    urlInicial = url,
                    urlPermitida = if (pacote != null) emptyList() else o.globs("urlPermitida").ifEmpty { listOf("$host/*") },
                    icone = o.str("icone")?.takeIf { it.isNotBlank() },
                    permitirCopiarColar = o.bool("permitirCopiarColar", false),
                    permitirHttp = o.bool("permitirHttp", false),
                    ordem = o.optInt("ordem", 0),
                    grupo = o.str("grupo")?.trim()?.takeIf { it.isNotEmpty() },
                    pasta = o.str("pasta")?.trim()?.take(40)?.takeIf { it.isNotEmpty() },
                    requer = parseRequer(o.opt("requer")),
                    teclado = o.str("teclado")?.trim()?.lowercase()?.takeIf { it in Teclado.MODOS } ?: tecladoPadrao,
                    tecladoBotao = o.bool("tecladoBotao", tecladoBotaoPadrao),
                    orientacao = orient,
                    userAgent = o.str("userAgent")?.takeIf { it.isNotBlank() },
                    zoom = o.optInt("zoom", 100).coerceIn(50, 300),
                    permitirUpload = o.bool("permitirUpload", false),
                    permitirDownload = o.bool("permitirDownload", false),
                    permitirCamera = o.bool("permitirCamera", false),
                    capturas = parseCapturas(o.opt("capturas"), o.opt("usuario")),
                    // "barra": {"visivel": true, "voltar": true, "atualizar": true, "inicio": true}
                    barraVisivel = o.optJSONObject("barra")?.bool("visivel", true) ?: true,
                    barraVoltar = o.optJSONObject("barra")?.bool("voltar", true) ?: true,
                    barraAtualizar = o.optJSONObject("barra")?.bool("atualizar", true) ?: true,
                    barraInicio = o.optJSONObject("barra")?.bool("inicio", true) ?: true,
                    barraPosicao = when (o.optJSONObject("barra")?.str("posicao")?.trim()?.lowercase()) {
                        "baixo", "embaixo", "bottom", "inferior" -> "baixo"
                        else -> "topo"
                    },
                    flutuanteInicial = o.bool("flutuanteInicial", false),
                    flutuanteTravado = o.bool("flutuanteTravado", false),
                    flutuantePosicao = parsePosicao(o.opt("flutuantePosicao")),
                    leitorCamera = o.bool("leitorCamera", false),
                    leitorSufixo = when (o.str("leitorSufixo")?.trim()?.lowercase()) {
                        "tab" -> "tab"
                        "", "nenhum", "none" -> ""
                        else -> "enter"
                    },
                    // App do aparelho sem botão flutuante é sempre cartão do hub, para não ficar sem como abrir.
                    hub = (!legado && o.bool("hub", true)) || (pacote != null && !legado && !o.bool("flutuante", false)),
                    flutuante = legado || o.bool("flutuante", false),
                    obrigatorio = o.bool("flutuanteObrigatorio", o.bool("obrigatorio", false)),
                    recarregarAoMudar = o.bool("recarregarAoMudar", true),
                    // O "motor" do app vale mais que o "motorPadrao" da raiz.
                    motor = when (o.str("motor")?.trim()?.lowercase()) {
                        "gecko" -> "gecko"
                        "webview" -> "webview"
                        "auto" -> "auto"
                        else -> motorPadrao
                    },
                    webviewMinimo = webviewMinimo,
                    horarios = parseHorarios(o.opt("horarios")),
                    // "pinSha256" (hex, recomendado) ou "pin" (texto; o app só guarda o hash).
                    pinSha256 = o.str("pinSha256")?.trim()?.lowercase()?.takeIf { Regex("[0-9a-f]{64}").matches(it) }
                        ?: o.str("pin")?.takeIf { it.isNotEmpty() }?.let(::sha256Hex),
                    pinValidadeMin = o.optInt("pinValidadeMinutos", 0).coerceIn(0, 1440),
                    permitirLimparCache = o.bool("permitirLimparCache", false),
                    bloquearCaptura = o.bool("bloquearCaptura", false),
                    sessao = o.str("sessao")?.trim()?.lowercase()?.take(40)?.takeIf { it.isNotEmpty() },
                    pagina = o.optInt("pagina", 0).coerceIn(0, 50),
                    pacote = pacote,
                    autenticar = o.bool("autenticar", false),
                    avisoNaoInstalado = o.str("avisoNaoInstalado")?.trim()?.take(200)?.takeIf { it.isNotEmpty() },
                    medirTempo = o.bool("medirTempo", true),
                    uso = UsoItem.parse(o.opt("uso")),
                    lembrarColaborador = if (o.isNull("lembrarColaborador")) null else o.optBoolean("lembrarColaborador", false),
                    atualizacaoAuto = if (pacote != null) AtualizacaoAutoConfig() else AtualizacaoAutoConfig.parse(o.opt("atualizacaoAuto"), autoPadrao),
                )
            }
            return out.distinctBy { it.id }
        }

        /** Nome de pacote Android: partes separadas por ponto (ex.: com.android.chrome). */
        private val PACOTE = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+")

        private val TIPOS_COMANDO = setOf("reiniciarApp", "limparDados", "atualizarApp", "abrirSistema", "voltarAoHub", "definirVariavel", "resetarFlutuantes")

        /** "comandos": [{"id": "c1", "tipo": "limparDados", "sistema": "...", "url": "...", "alvo": "COLETOR-07"}]. */
        private fun parseComandos(v: Any?): List<Comando> {
            val arr = v as? JSONArray ?: return emptyList()
            return (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = o.str("id")?.trim().orEmpty()
                if (id.isEmpty()) return@mapNotNull null
                parseComando(o, id.take(80))
            }.distinctBy { it.id }
        }

        /**
         * "rotinas": comandos programados, executados pelo próprio aparelho (veja `Rotina`):
         * `[{"id": "limpar-noite", "tipo": "limparDados", "diario": "23:30", "dias": "seg-sex"}, ...]`. Rotina sem `id`, com `tipo`
         * desconhecido ou sem nenhum horário (`diario`, `em`, `cadaMinutos`) é ignorada.
         */
        internal fun parseRotinas(v: Any?): List<Rotina> {
            val arr = v as? JSONArray ?: return emptyList()
            return (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = o.str("id")?.trim().orEmpty().take(80)
                val comando = parseComando(o, id)
                if (id.isEmpty() || comando == null) return@mapNotNull null
                fun lista(k: String): List<String> = when (val x = o.opt(k)) {
                    is JSONArray -> (0 until x.length()).map { x.opt(it).toString() }
                    is String -> listOf(x)
                    else -> emptyList()
                }
                val diario = lista("diario").mapNotNull { parseHora(it) }.filter { it < 24 * 60 }.distinct().sorted()
                val em = lista("em").mapNotNull { parseData(it, false) }.distinct().sorted()
                val cada = o.optInt("cadaMinutos", 0).coerceIn(0, 10_080)
                if (diario.isEmpty() && em.isEmpty() && cada == 0) return@mapNotNull null
                Rotina(
                    comando = comando,
                    ativo = o.bool("ativo", true),
                    diario = diario,
                    dias = parseDias(o.opt("dias")),
                    em = em,
                    cadaMinutos = cada,
                    aoIniciar = o.bool("aoIniciar", false),
                    de = parseData(o.str("de"), false),
                    ate = parseData(o.str("ate"), true),
                    horarios = parseHorarios(o.opt("horarios")),
                    tolerarMinutos = o.optInt("tolerarMinutos", 15).coerceIn(0, 1440),
                    somenteOcioso = o.bool("somenteOcioso", false),
                    ociosoSegundos = o.optInt("ociosoSegundos", 60).coerceIn(0, 3600),
                )
            }.distinctBy { it.id }
        }

        private val DIAS = mapOf(
            "dom" to 1, "domingo" to 1, "seg" to 2, "segunda" to 2, "ter" to 3, "terca" to 3, "terça" to 3,
            "qua" to 4, "quarta" to 4, "qui" to 5, "quinta" to 5, "sex" to 6, "sexta" to 6, "sab" to 7, "sabado" to 7, "sábado" to 7,
        )

        /** "dias": lista ou texto ("seg,ter" ou "seg-sex"); aceita 1 a 7 (1 = segunda). Entradas inválidas são ignoradas. */
        private fun parseDias(v: Any?): Set<Int> {
            val itens: List<String> = when (v) {
                is JSONArray -> (0 until v.length()).map { v.opt(it).toString() }
                is String -> v.split(Regex("[,;\\s]+"))
                else -> emptyList()
            }.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
            val out = HashSet<Int>()
            for (t in itens) {
                if ('-' in t) { // faixa: seg-sex (pode dar a volta: sex-seg)
                    val (a, b) = t.split('-', limit = 2).map { DIAS[it.trim()] }.let { it[0] to it[1] }
                    if (a != null && b != null) {
                        var d: Int = a
                        while (true) { out += d; if (d == b) break; d = if (d == 7) 1 else d + 1 }
                    }
                    continue
                }
                val n = t.toIntOrNull()
                if (n != null) { if (n in 1..7) out += if (n == 7) 1 else n + 1 } // número: 1 = segunda ... 7 = domingo
                else DIAS[t]?.let { out += it }
            }
            return out
        }

        private fun parseHora(v: String?): Int? {
            val m = Regex("^(\\d{1,2}):(\\d{2})$").find(v?.trim().orEmpty()) ?: return null
            val h = m.groupValues[1].toInt(); val mi = m.groupValues[2].toInt()
            return if (h in 0..24 && mi in 0..59) minOf(h * 60 + mi, 24 * 60) else null
        }

        /** "2026-12-31" ou "2026-12-31 18:30" (hora local). Sem hora: [fimDoDia] decide entre 23:59:59 e 00:00. */
        internal fun parseData(v: String?, fimDoDia: Boolean): Long? {
            val t = v?.trim()?.replace('T', ' ').orEmpty()
            if (t.isEmpty()) return null
            return runCatching {
                if (t.length > 10) java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).parse(t)!!.time
                else java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).parse(t)!!.time + if (fimDoDia) 86_399_999L else 0L
            }.getOrNull()
        }

        /**
         * "horarios" de um item: um objeto ou um array de objetos (qualquer janela que valha libera o sistema):
         * {"de": "2026-12-01", "ate": "2026-12-31 18:00", "dias": ["seg","ter"], "horaInicio": "08:00", "horaFim": "18:00"}.
         * Janela sem nenhum limite válido é ignorada; se nenhuma sobrar, o sistema fica sempre disponível.
         */
        private fun parseHorarios(v: Any?): List<Horario> {
            val blocos: List<JSONObject> = when (v) {
                is JSONArray -> (0 until v.length()).mapNotNull { v.optJSONObject(it) }
                is JSONObject -> listOf(v)
                else -> emptyList()
            }
            return blocos.mapNotNull { b ->
                val h = Horario(
                    de = parseData(b.str("de"), false),
                    ate = parseData(b.str("ate"), true),
                    dias = parseDias(b.opt("dias")),
                    inicioMin = parseHora(b.str("horaInicio")),
                    fimMin = parseHora(b.str("horaFim")),
                )
                h.takeIf { it.de != null || it.ate != null || it.dias.isNotEmpty() || it.inicioMin != null || it.fimMin != null }
            }
        }

        /**
         * As capturas de um item: `capturas` (cada uma com `variavel`) e o antigo `usuario` (um objeto ou um array), que
         * vale como captura da variável "usuario" e é ignorado quando `capturas` já tem essa variável.
         * O índice na lista resultante identifica cada captura (vai no script como `__idx`).
         */
        private fun parseCapturas(capturas: Any?, usuario: Any?): List<CapturaConfig> {
            fun blocos(v: Any?): List<JSONObject> = when (v) {
                is JSONArray -> (0 until v.length()).mapNotNull { v.optJSONObject(it) }
                is JSONObject -> listOf(v)
                else -> emptyList()
            }
            val novas = blocos(capturas).mapNotNull { u -> Variaveis.nomeValido(u.str("variavel"))?.let { it to u } }
            val antigas = if (novas.any { it.first == Variaveis.USUARIO }) emptyList()
            else blocos(usuario).map { Variaveis.USUARIO to it }
            val out = ArrayList<CapturaConfig>()
            for ((i, par) in (novas + antigas).withIndex()) {
                val (variavel, u) = par
                val tipo = u.str("tipo")?.trim()?.lowercase().orEmpty()
                if (tipo !in CapturaConfig.TIPOS) continue
                u.put("__idx", out.size)
                val pedido = u.str("envio")?.trim()?.lowercase()
                val envio = if (i >= novas.size) {
                    // `usuario`: "evento" (vai na hora) ou "telemetria"; se ausente, depende do tipo.
                    when (pedido) {
                        "evento", "eventos" -> CapturaConfig.IMEDIATO
                        "telemetria" -> CapturaConfig.TELEMETRIA
                        else -> if (tipo in CapturaConfig.EVENTO_PADRAO) CapturaConfig.IMEDIATO else CapturaConfig.TELEMETRIA
                    }
                } else when (pedido) {
                    CapturaConfig.IMEDIATO, CapturaConfig.PERIODICO -> pedido
                    else -> CapturaConfig.LOCAL
                }
                out += CapturaConfig(
                    variavel = variavel,
                    tipo = tipo,
                    json = u.toString(),
                    limparNoTimeout = u.bool("limparNoTimeout", tipo == "cracha"),
                    crachaObrigatorio = u.bool("crachaObrigatorio", true),
                    regex = u.str("regex")?.takeIf { it.isNotBlank() },
                    envio = envio,
                    envioSegundos = u.optInt("envioSegundos", 300).coerceIn(30, 86_400),
                    manter = u.bool("manter", false),
                )
            }
            return out
        }

        /** "requer": ["filial", {"variavel": "usuario", "mensagem": "..."}]. */
        private fun parseRequer(v: Any?): List<Requisito> {
            val arr = v as? JSONArray ?: return emptyList()
            return (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i)
                val nome = Variaveis.nomeValido(o?.str("variavel") ?: arr.opt(i) as? String) ?: return@mapNotNull null
                Requisito(nome, o?.str("mensagem")?.trim()?.takeIf { it.isNotEmpty() }?.take(300))
            }
        }

        /** Bloco `variaveis` da raiz: valores fixos. */
        private fun parseFixas(o: JSONObject?): Map<String, String> {
            if (o == null) return emptyMap()
            val out = LinkedHashMap<String, String>()
            for (k in o.keys()) {
                val nome = Variaveis.nomeValido(k) ?: continue
                if (o.isNull(k) || o.opt(k) is JSONObject || o.opt(k) is JSONArray) continue
                val valor = o.get(k).toString().take(Variaveis.MAXIMO_VALOR)
                if (valor.isNotEmpty() && out.size < Variaveis.MAXIMO) out[nome] = valor
            }
            return out
        }

        /** Um comando de `comandos` ou de `rotinas`; null se o `tipo` é desconhecido ou o `definirVariavel` veio sem `valor`. */
        private fun parseComando(o: JSONObject, id: String): Comando? {
            val tipo = TIPOS_COMANDO.firstOrNull { it.equals(o.str("tipo")?.trim(), true) } ?: return null
            if (tipo == "definirVariavel" && !o.has("valor")) return null
            val envio = o.str("envio")?.trim()?.lowercase()
            return Comando(
                id, tipo, o.str("sistema")?.trim()?.takeIf { it.isNotEmpty() },
                o.str("url")?.trim()?.takeIf { it.startsWith("https://", true) || it.startsWith("http://", true) },
                o.str("alvo")?.trim()?.takeIf { it.isNotEmpty() },
                variavel = o.str("variavel")?.trim().orEmpty(),
                valor = if (o.isNull("valor")) "" else o.get("valor").toString(),
                manter = o.bool("manter", false),
                envio = envio?.takeIf { it == CapturaConfig.IMEDIATO || it == CapturaConfig.PERIODICO } ?: CapturaConfig.LOCAL,
                envioSegundos = o.optInt("envioSegundos", 300).coerceIn(30, 86_400),
            )
        }

        /** "inferior-direita" (texto) ou {"canto": "..."} ou {"x": 0.9, "y": 0.8} (fração da área livre). */
        internal fun parsePosicao(v: Any?): PosicaoFab? = when (v) {
            is String -> v.trim().lowercase().takeIf { it in PosicaoFab.CANTOS }?.let { PosicaoFab(canto = it) }
            is JSONObject -> {
                val canto = v.str("canto")?.trim()?.lowercase()?.takeIf { it in PosicaoFab.CANTOS }
                if (!v.isNull("x") && !v.isNull("y")) {
                    PosicaoFab(x = v.optDouble("x").toFloat().coerceIn(0f, 1f), y = v.optDouble("y").toFloat().coerceIn(0f, 1f))
                } else canto?.let { PosicaoFab(canto = it) }
            }
            else -> null
        }

        /**
         * {"intervaloMinimoSegundos": 300, "quando": ["abrir", "hub"], "espalharSegundos": 30}.
         * "quando" ausente = ["abrir"]; presente e vazio = nenhuma busca automática (só o botão).
         */
        private fun parseRegra(o: JSONObject?, padrao: RegraAtualizacao = RegraAtualizacao()): RegraAtualizacao {
            if (o == null) return padrao
            val quando = if (o.isNull("quando")) {
                padrao.quando
            } else {
                val lista = when (val v = o.opt("quando")) {
                    is JSONArray -> (0 until v.length()).map { v.optString(it) }
                    is String -> v.split(Regex("[,;\\s]+"))
                    else -> emptyList()
                }
                lista.map { it.trim().lowercase() }.filter { it == "abrir" || it == "hub" }.toSet()
            }
            return RegraAtualizacao(
                intervaloSegundos = o.optInt("intervaloMinimoSegundos", padrao.intervaloSegundos).coerceIn(10, 86_400),
                quando = quando,
                espalharSegundos = o.optInt("espalharSegundos", padrao.espalharSegundos).coerceIn(0, 600),
                ativo = if (o.isNull("ativo")) true else o.optBoolean("ativo", true),
                somenteConfiguracoes = if (o.isNull("somenteConfiguracoes")) padrao.somenteConfiguracoes else o.optBoolean("somenteConfiguracoes", false),
                botaoNoHub = if (o.isNull("botaoNoHub")) padrao.botaoNoHub else o.optBoolean("botaoNoHub", true),
                segundoPlanoHoras = o.optInt("segundoPlanoHoras", padrao.segundoPlanoHoras).coerceIn(0, 168),
                versaoMaxima = o.str("versaoMaxima")?.trim()?.removePrefix("v")?.removePrefix("V")
                    ?.takeIf { Regex("\\d+(\\.\\d+)*").matches(it) },
                versaoMinima = o.str("versaoMinima")?.trim()?.removePrefix("v")?.removePrefix("V")
                    ?.takeIf { Regex("\\d+(\\.\\d+)*").matches(it) },
                gecko = o.opt("gecko") as? Boolean,
                rollout = o.optJSONObject("rollout")?.let { r ->
                    Rollout(
                        percentual = r.optInt("percentual", 100).coerceIn(0, 100),
                        apartirDe = parseData(r.str("apartirDe"), false),
                        somente = when (val v = r.opt("somente")) {
                            is JSONArray -> (0 until v.length()).map { v.optString(it).trim() }.filter { it.isNotEmpty() }.toSet()
                            is String -> v.split(Regex("[,;\\s]+")).filter { it.isNotEmpty() }.toSet()
                            else -> emptySet()
                        },
                    )
                },
            )
        }

        private fun finishConfig(root: JSONObject?, items: List<AppItem>, chavesDesconhecidas: List<String> = emptyList()): Config {
            // "fundoUrl" e "rodape" ficam em "aparencia"; na raiz é o lugar antigo, que continua valendo.
            val visual = root?.optJSONObject("aparencia")
            val fundo = (visual?.str("fundoUrl") ?: root?.str("fundoUrl"))?.trim()?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
            // "senhaSha256" (hex, recomendado) ou "senha" (texto); o app só guarda o hash.
            val hex = root?.str("senhaSha256")?.trim()?.lowercase()?.takeIf { Regex("[0-9a-f]{64}").matches(it) }
            val hash = hex ?: root?.str("senha")?.takeIf { it.isNotEmpty() }?.let(::sha256Hex)
            // "modoKiosk": true/false obriga; ausente, null ou vazio deixa a escolha com o app.
            val kiosk = when (val k = root?.opt("modoKiosk")) {
                is Boolean -> k
                is String -> when (k.trim().lowercase()) { "true" -> true; "false" -> false; else -> null }
                else -> null
            }
            // "rodape": texto com {nome} {ip} {modelo} {android} {app} {atualizacao}; ausente ou "" = não mostra nada.
            val rodape = listOfNotNull(visual, root).firstOrNull { !it.isNull("rodape") }?.optString("rodape")
            // "telemetria": {"url": "https://...", "frequenciaSegundos": 60, "token": "...", "localizacao": true}
            val telemetria = root?.optJSONObject("telemetria")?.let { t ->
                val url = t.str("url")?.trim().orEmpty()
                if (url.isEmpty()) null
                else TelemetriaConfig(
                    url = url,
                    frequenciaSegundos = t.optInt("frequenciaSegundos", 60).coerceIn(10, 86_400),
                    token = t.str("token")?.trim()?.takeIf { it.isNotEmpty() },
                    localizacao = t.bool("localizacao", true),
                    excluir = t.optJSONArray("excluir")?.let { a -> (0 until a.length()).map { a.optString(it).trim() }.filter { it.isNotEmpty() }.toSet() }.orEmpty(),
                )
            }
            // "eventos": {"url": "https://...", "token": "...", "ativo": true}. Sem "url" os eventos usam o endpoint da telemetria.
            val eventos = root?.optJSONObject("eventos")?.let { e ->
                EventosConfig(
                    url = e.str("url")?.trim()?.takeIf { it.isNotEmpty() },
                    token = e.str("token")?.trim()?.takeIf { it.isNotEmpty() },
                    ativo = e.bool("ativo", true),
                    erros = e.bool("erros", true),
                    flutuantes = e.bool("flutuantes", true),
                )
            }
            // "calculadora": {"habilitada": true, "obrigatoria": false, "inicial": false}.
            // O antigo "calculadoraInicial" na raiz equivale só ao "inicial".
            val calcBloco = root?.optJSONObject("calculadora")
            val calcLegado = if (root != null && root.has("calculadoraInicial") && !root.isNull("calculadoraInicial")) {
                root.optBoolean("calculadoraInicial", false)
            } else null
            val calculadora = when {
                calcBloco != null -> CalculadoraConfig(
                    habilitada = calcBloco.bool("habilitada", true),
                    obrigatoria = calcBloco.bool("obrigatoria", false),
                    inicial = if (calcBloco.isNull("inicial")) calcLegado else calcBloco.optBoolean("inicial", false),
                    travada = calcBloco.bool("travada", false),
                    posicao = parsePosicao(calcBloco.opt("posicao")),
                )
                calcLegado != null -> CalculadoraConfig(inicial = calcLegado)
                else -> null
            }
            // "aparencia": nome, fundoUrl e rodape (lidos acima), logoUrl, logoAltura, ocultarAtualizar, ocultarConfiguracoes, ocultarUltimaAtualizacao, ocultarAvisoLista, toquesSecreto, colunas.
            val aparencia = root?.optJSONObject("aparencia")?.let { a ->
                Aparencia(
                    nome = a.str("nome")?.trim()?.takeIf { it.isNotEmpty() },
                    logoUrl = a.str("logoUrl")?.trim()
                        ?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) },
                    logoAltura = a.optInt("logoAltura", 32).coerceIn(16, 96),
                    ocultarAtualizar = a.bool("ocultarAtualizar", false),
                    ocultarConfiguracoes = a.bool("ocultarConfiguracoes", false),
                    ocultarUltimaAtualizacao = a.bool("ocultarUltimaAtualizacao", false),
                    // "ocultarAvisoLista" é o nome antigo, que continua valendo.
                    ocultarAvisoLista = a.bool("ocultarAvisoSemConexao", a.bool("ocultarAvisoLista", false)),
                    toquesSecreto = a.optInt("toquesSecreto", 7).coerceIn(3, 20),
                    colunas = a.optInt("colunas", 0).let { if (it <= 0) 0 else it.coerceIn(1, 8) },
                    indicadorPaginas = a.bool("indicadorPaginas", true),
                    itensPorPagina = a.optInt("itensPorPagina", 0).let { if (it <= 0) 0 else it.coerceIn(1, 200) },
                )
            }
            // "dicas": {"url": "https://...", "token": "..."}: endpoint (GET) com as configurações e a lista de dicas.
            val dicas = root?.optJSONObject("dicas")?.let { d ->
                val url = d.str("url")?.trim().orEmpty()
                if (url.startsWith("http://", true) || url.startsWith("https://", true)) {
                    DicasConfig(url, d.str("token")?.trim()?.takeIf { it.isNotEmpty() })
                } else null
            }
            // "atualizacao": {"sistemas": {...}, "dicas": {...}} ("lista" é o nome antigo de "sistemas", que continua valendo): intervalo mínimo e gatilhos das buscas automáticas.
            val atualizacao = root?.optJSONObject("atualizacao")?.let { a ->
                Atualizacao(
                    lista = parseRegra(a.optJSONObject("sistemas") ?: a.optJSONObject("lista")),
                    dicas = parseRegra(a.optJSONObject("dicas")),
                    app = parseRegra(a.optJSONObject("app"), REGRA_APP_PADRAO),
                )
            }
            // "timeoutInatividadeMinutos": minutos sem toque/tecla até voltar ao launcher (0 = desligado).
            val timeoutInatividade = if (root != null && root.has("timeoutInatividadeMinutos") && !root.isNull("timeoutInatividadeMinutos"))
                root.optInt("timeoutInatividadeMinutos", 30).coerceIn(0, 1440) else null
            // "sistemasAbertos": [{"ramMinimaMb": 0, "quantidade": 1}, ...] ou só um número.
            val sistemasAbertos: List<FaixaRam>? = when (val v = root?.opt("sistemasAbertos")) {
                is JSONArray -> (0 until v.length()).mapNotNull { i ->
                    v.optJSONObject(i)?.let { o ->
                        FaixaRam(o.optLong("ramMinimaMb", 0).coerceAtLeast(0), o.optInt("quantidade", 2).coerceIn(1, 6))
                    }
                }.takeIf { it.isNotEmpty() }
                is Number -> listOf(FaixaRam(0, v.toInt().coerceIn(1, 6)))
                else -> null
            }
            // "abrirAoEntrar": {"sistema": "Nome", "url": "opcional", "quando": "iniciar" | "sempre"} ou só o nome do sistema.
            val abrirAoEntrar = when (val a = root?.opt("abrirAoEntrar")) {
                is String -> a.trim().takeIf { it.isNotEmpty() }?.let { AbrirAoEntrar(it, null, "iniciar") }
                is JSONObject -> a.str("sistema")?.trim()?.takeIf { it.isNotEmpty() }?.let { s ->
                    AbrirAoEntrar(
                        s,
                        a.str("url")?.trim()?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) },
                        if (a.str("quando")?.trim()?.lowercase() == "sempre") "sempre" else "iniciar",
                    )
                }
                else -> null
            }
            // "novaConfigUrl" / "novoToken": trocam a URL e o token que o aparelho usa para buscar esta lista.
            val novaUrl = root?.str("novaConfigUrl")?.trim()?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
            val novoToken = if (root != null && root.has("novoToken") && !root.isNull("novoToken")) root.optString("novoToken").trim() else null
            // "desativacao": ativo some com a logo e os sistemas (mensagem no lugar deles); semConexaoHoras: prazo sem lista até
            // se desativar. "remocao": ativo reseta o app (apaga URL, token e dados), serial limita a um aparelho.
            // Os nomes antigos, soltos na raiz, continuam valendo para a chave que o bloco não trouxer.
            fun onde(bloco: String, chave: String, antiga: String): Pair<JSONObject, String>? {
                root?.optJSONObject(bloco)?.let { if (!it.isNull(chave)) return it to chave }
                return root?.takeIf { !it.isNull(antiga) }?.let { it to antiga }
            }
            val desativado = onde("desativacao", "ativo", "desativado")?.let { (o, k) -> o.optBoolean(k) } ?: false
            val mensagemDesativado = onde("desativacao", "mensagem", "mensagemDesativado")?.let { (o, k) -> o.optString(k).trim() }?.takeIf { it.isNotEmpty() }
            val remover = onde("remocao", "ativo", "remover")?.let { (o, k) -> o.optBoolean(k) } ?: false
            val semLista = onde("desativacao", "semConexaoHoras", "desativarSemListaHoras")?.let { (o, k) -> o.optInt(k, 0).coerceIn(0, 24 * 365) }
            // "alertas" é o nome antigo, que continua valendo.
            val alertas = (root?.optJSONObject("alertas_servidor") ?: root?.optJSONObject("alertas"))?.let { a ->
                AlertasConfig(a.optInt("bateriaPercentual", 0).coerceIn(0, 100), a.optLong("armazenamentoMb", 0).coerceAtLeast(0))
            }?.takeIf { it.bateriaPercentual > 0 || it.armazenamentoMb > 0 }
            val comandos = parseComandos(root?.opt("comandos"))
            val removerSerial = onde("remocao", "serial", "removerSerial")?.let { (o, k) -> o.optString(k).trim() }?.takeIf { it.isNotEmpty() }
            val nomeDispositivo = root?.str("nomeDispositivo")?.trim()?.take(60)?.takeIf { it.isNotEmpty() }
            val notificacoes = root?.optJSONObject("notificacoes")?.let { n ->
                NotificacoesConfig(
                    url = n.str("url")?.trim()?.takeIf { it.startsWith("https://", true) || it.startsWith("http://", true) },
                    token = n.str("token")?.trim()?.takeIf { it.isNotEmpty() },
                    frequenciaSegundos = n.optInt("frequenciaSegundos", 60).coerceIn(NotificacoesConfig.MINIMO_SEGUNDOS, 86_400),
                    ativo = n.bool("ativo", true),
                    audioCacheMb = n.optInt("audioCacheMb", NotificacoesConfig.CACHE_PADRAO_MB).coerceIn(0, 1000),
                )
            }
            return Config(items, fundo, hash, kiosk, rodape, telemetria, eventos, calculadora, aparencia, dicas, atualizacao, timeoutInatividade, sistemasAbertos, novaUrl, novoToken,
                root?.optInt("versao", -1)?.takeIf { it >= 0 }, abrirAoEntrar, desativado, mensagemDesativado, remover, semLista, nomeDispositivo, alertas, comandos, removerSerial, notificacoes,
                SegurancaConfig.parse(root?.optJSONObject("seguranca")), AutenticacaoConfig.parse(root?.optJSONObject("autenticacao")),
                parseRotinas(root?.opt("rotinas")),
                UsoConfig.parse(root?.optJSONObject("uso")),
                parseFixas(root?.optJSONObject("variaveis")),
                ConversaConfig.parse(root?.optJSONObject("conversa")),
                chavesDesconhecidas)
        }

        private fun JSONObject.str(k: String): String? = if (isNull(k)) null else optString(k)

        private fun JSONObject.bool(k: String, def: Boolean) = if (isNull(k)) def else optBoolean(k, def)

        // Aceita uma string (globs separados por vírgula, ponto e vírgula ou espaço) ou um array de strings.
        private fun JSONObject.globs(k: String): List<String> = when (val v = opt(k)) {
            is JSONArray -> (0 until v.length()).mapNotNull { v.optString(it).trim().takeIf { s -> s.isNotEmpty() } }
            is String -> v.split(Regex("[,;\\s]+")).filter { it.isNotEmpty() }
            else -> emptyList()
        }
    }
}
