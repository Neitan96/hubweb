package br.com.hubweb

import android.app.ActivityManager
import android.content.Context
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread
import kotlin.random.Random

/** Gatilho interno da busca da lista quando ela está atrasada (não vai em `quando`). */
const val GATILHO_ATRASO = "periodico"
/** Repetição com o app aberto (`atualizacao.sistemas.repetirMinutos`), mesmo sem ninguém tocar na tela. */
const val GATILHO_REPETIR = "repetir"

/**
 * Já é hora de buscar de novo? A cada [minutos] desde a última tentativa (0 = nunca). Se ela falhou (Wi-Fi ainda voltando,
 * servidor fora), tenta antes: em 5 min, ou no intervalo mínimo da lista quando ele é maior.
 */
fun deveRepetir(tentativaEm: Long, agora: Long, minutos: Int, falhou: Boolean, intervaloSegundos: Int): Boolean {
    if (minutos <= 0) return false
    val cheio = minutos * 60_000L
    val espera = if (falhou) minOf(cheio, maxOf(300_000L, intervaloSegundos * 1000L)) else cheio
    return agora - tentativaEm !in 0 until espera // relógio atrasado = já é hora
}

/** A última lista boa ([okEm], 0 = nunca) é mais velha que [horas] (0 = desligado)? */
fun listaAtrasada(okEm: Long, agora: Long, horas: Int): Boolean =
    horas > 0 && okEm > 0 && agora - okEm >= horas * 3_600_000L

/** Config "telemetria" da lista: POST periódico enquanto o app está aberto. */
class TelemetriaConfig(
    val url: String,
    val frequenciaSegundos: Int,
    /** Token próprio; se ausente, usa o da lista quando for o mesmo servidor. */
    val token: String?,
    val localizacao: Boolean,
    /** Blocos do payload que NÃO vão no envio (ex.: "hardware", "permissoes"); `timestamp` e `dispositivo` sempre vão. */
    val excluir: Set<String> = emptySet(),
    /** Depois de o app ser atualizado, manda uma telemetria mesmo que ele não reabra. */
    val aposAtualizar: Boolean = true,
    /** Acerta a hora do app também pela resposta da telemetria (cabeçalho `Date`). */
    val ajustarRelogio: Boolean = false,
    /** Continua enviando sem o app na tela (`segundoPlano`). */
    val segundoPlano: Boolean = false,
    /** De quantos em quantos minutos o Android acorda o app para um envio reduzido; 0 = só com a tela apagada ativa. */
    val segundoPlanoMinutos: Int = 0,
    /** O que fazer com a resposta do servidor (`resposta`). */
    val resposta: RespostaConfig = RespostaConfig(),
    /** `modo: "delta"`: só o que mudou desde o último envio confirmado (veja [TelemetriaDelta]). */
    val delta: Boolean = false,
    /** No modo delta, de quanto em quanto tempo vai um envio completo. */
    val completoMinutos: Int = 60,
    /** Envia o corpo em gzip (`Content-Encoding: gzip`). */
    val compactar: Boolean = false,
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
    /** O máximo entre duas tentativas de reenviar a fila; cada espera é sorteada (veja [Reenvio]). */
    val esperaMaximaSegundos: Int = ESPERA_MAXIMA,
) {
    companion object { const val ESPERA_MAXIMA = 300 }
}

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
    /** Só na regra da lista: com o app aberto, busca de novo a cada N minutos, mesmo parado no hub (0 = não repete). */
    val repetirMinutos: Int = 15,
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
    /** Variante do app: true = completo, com o Gecko dentro, false = padrão; null = a que está instalada (só vale em `atualizacao.app`). */
    val gecko: Boolean? = null,
)

/**
 * Quem recebe a versão nova do app: [somente] (nomes, ids ou seriais; sempre recebem), os [percentual] % dos aparelhos
 * (sorteio fixo pelo serial) e só depois de [apartirDe] (ms; null = já).
 */
/** A regra deixa a busca em segundo plano (app fechado) ligada? */
val RegraAtualizacao.segundoPlanoEfetivo: Int get() = if (!ativo || somenteConfiguracoes) 0 else segundoPlanoHoras

/** De quantas em quantas horas buscar a lista com o app fechado; com `resposta.periodica: "nunca"`, não busca. */
val ConfigRepo.horasFechado: Int get() = if (telemetria?.resposta?.periodica == BuscaPeriodica.NUNCA) 0 else atualizacao.lista.segundoPlanoEfetivo

/** De quantos em quantos minutos a lista se repete com o app aberto; `quando` vazio = só pelo botão. */
val RegraAtualizacao.repetirEfetivo: Int get() = if (!ativo || somenteConfiguracoes || quando.isEmpty()) 0 else repetirMinutos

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
    /** O motor Gecko baixado à parte (app padrão). */
    val gecko: RegraGecko = RegraGecko(),
)

val REGRA_APP_PADRAO = RegraAtualizacao(intervaloSegundos = 21_600, quando = setOf("abrir", "hub"))

/**
 * `abrirAoEntrar`: abre um sistema sozinho ao entrar no app. [url] (opcional) é a página em que ele abre, no lugar da
 * `urlInicial`; [quando] é `"iniciar"` (só ao abrir o app) ou `"sempre"` (toda vez que o app volta ao primeiro plano).
 */
class AbrirAoEntrar(val sistema: String, val url: String?, val quando: String)

/** Limites que geram o evento `alerta` (bateria baixa, pouco armazenamento); 0 = não avisa. */
class AlertasConfig(val bateriaPercentual: Int = 0, val armazenamentoMb: Long = 0)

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
    /** Bloco `gerencia`; null = desligada. [gerenciaNaLista]: a lista traz o bloco (mesmo desligado), e o das Configurações não vale. */
    val gerencia: GerenciaConfig? = null,
    val gerenciaNaLista: Boolean = false,
    /** Bloco `monitoramento.lentidao`; null = não mede. */
    val lentidao: LentidaoConfig? = null,
    /** Bloco `impressoras`; vazio = o app não imprime. */
    val impressoras: List<ImpressoraConfig> = emptyList(),
    /** Bloco `monitoramento.cobertura`; null = não anota onde o Wi-Fi falha. */
    val cobertura: CoberturaConfig? = null,
    /** `sistemas.prepararGecko`: iniciar o Gecko com o hub parado; null = conforme a RAM do aparelho. */
    val prepararGecko: Boolean? = null,
    /** `sistemas.descarregarGecko`; null = o Gecko fica na memória. */
    val descarregarGecko: GeckoParadoConfig? = null,
    /** Bloco `autoteste`; null = sem o teste do aparelho. */
    val autoteste: AutotesteConfig? = AutotesteConfig(),
    val webhooks: List<WebhookConfig> = emptyList(),
    /** `aparelho.grupo` e `aparelho.etiquetas`: escolhem os aparelhos no `alvo` dos comandos. */
    val grupo: String? = null,
    val etiquetas: List<String> = emptyList(),
    val downloads: DownloadsConfig = DownloadsConfig(),
    /** `leitor.intent`; null = o leitor não entrega por intent. */
    val leitorIntent: LeitorIntentConfig? = null,
)

/**
 * Busca o JSON da lista em segundo plano e guarda em cache (filesDir/apps.json).
 * Se a URL estiver indisponível ou o JSON for inválido, o último cache válido continua valendo.
 * A imagem de fundo (`fundoUrl`) só é baixada de novo quando a URL muda.
 */
class ConfigRepo(private val ctx: Context, private val prefs: Prefs) {
    private val arquivoServidor = File(ctx.filesDir, "apps.json")
    private val arquivoLocal = File(ctx.filesDir, "apps-local.json")
    /** O JSON em vigor: o da última busca (Servidor) ou o próprio do aparelho (Local). */
    private val file get() = if (prefs.modoLocal) arquivoLocal else arquivoServidor
    val historico = HistoricoConfig(File(ctx.filesDir, "config-historico"))
    private val main = Handler(Looper.getMainLooper())
    private var agendado = false // há uma busca esperando o atraso aleatório (espalharSegundos)
    private var esperando: Thread? = null // a busca de [agendado]
    private val aoTerminar = mutableListOf<(String) -> Unit>() // quem quer saber como a busca termina

    private var listaItens by mutableStateOf<List<AppItem>>(emptyList())
    private var listaFloating by mutableStateOf<List<AppItem>>(emptyList())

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
    val regraApk: RegraApk get() = seguranca?.gerarApk ?: RegraApk.PERMITIR
    var comandos: List<Comando> = emptyList(); private set
    var gerencia by mutableStateOf<GerenciaConfig?>(null); private set
    var gerenciaNaLista by mutableStateOf(false); private set
    var webhooks: List<WebhookConfig> = emptyList(); private set
    var grupo: String? = null; private set
    var etiquetas: List<String> = emptyList(); private set
    var rotinas: List<Rotina> = emptyList(); private set
    var variaveisFixas: Map<String, String> = emptyMap(); private set
    /** Bloco `uso` em vigor (null = não registra). */
    var registroUso by mutableStateOf<UsoConfig?>(null); private set

    /** Chamado na thread principal quando a lista manda remover o aparelho (`remover`). */
    var onRemover: (() -> Unit)? = null

    /** Mensagem do comando `desativarSistemas`; null = em uso. Fica guardada: vale depois de reiniciar. */
    var desativadoPeloPainel by mutableStateOf(prefs.sistemasDesativados.ifEmpty { null }); private set

    fun desativarPeloPainel(mensagem: String?) {
        prefs.sistemasDesativados = mensagem.orEmpty()
        desativadoPeloPainel = mensagem
    }

    /** "desativado", "semLista", "painel" ou null (em uso). Recalcula com [atualizarRelogio]. */
    val motivoBloqueio: String?
        get() {
            if (desativadoLista) return "desativado"
            if (versaoAbaixoDoMinimo) return "versao"
            if (bloqueioSeguranca != null) return "seguranca"
            val ref = maxOf(prefs.listaOkEm.takeIf { it > 0 } ?: file.lastModified(), prefs.listaConfirmadaEm)
            val h = semListaHoras
            if (h != null && ref > 0 && relogio >= ref && relogio - ref > h * 3_600_000L) return "semLista"
            return if (desativadoPeloPainel != null) "painel" else null
        }
    val bloqueado: Boolean get() = motivoBloqueio != null
    val mensagemBloqueio: String
        get() = when (motivoBloqueio) {
            "desativado" -> mensagemLista ?: "Aparelho desativado."
            "versao" -> "A versão $versaoInstalada do HubWeb não é mais permitida (mínima: ${atualizacao.app.versaoMinima}). Atualize o app nas Configurações."
            "seguranca" -> bloqueioSeguranca.orEmpty()
            "painel" -> desativadoPeloPainel.orEmpty()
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
    private val fundo = ImagemRemota(File(ctx.filesDir, "fundo.img"), 2048, prefs, { prefs.fundoUrl }, { prefs.fundoUrl = it })
    private val logoLista = ImagemRemota(File(ctx.filesDir, "logo.img"), 512, prefs, { prefs.logoUrl }, { prefs.logoUrl = it })
    val background: ImageBitmap? get() = fundo.imagem
    val logo: ImageBitmap? get() = if (bloqueado) null else logoLista.imagem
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
    var lentidao: LentidaoConfig? = null; private set
    var cobertura: CoberturaConfig? = null; private set
    var downloads = DownloadsConfig(); private set
    var leitorIntent: LeitorIntentConfig? = null; private set
    var impressoras by mutableStateOf<List<ImpressoraConfig>>(emptyList()); private set
    var prepararGecko by mutableStateOf<Boolean?>(null); private set
    var descarregarGecko: GeckoParadoConfig? = null; private set
    var autoteste by mutableStateOf<AutotesteConfig?>(AutotesteConfig()); private set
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
        val local = prefs.modoLocal // o modo Local ignora a desativação e o prazo sem lista
        trocaDoLocal = if (local && (cfg.novaConfigUrl != null || cfg.novoToken != null)) (cfg.novaConfigUrl ?: prefs.configUrl).let { u ->
            // O token guardado é do servidor de antes: não vai junto para outro.
            u to (cfg.novoToken ?: if (Injecao.site(u) == Injecao.site(prefs.configUrl)) prefs.token else "")
        } else null
        desativadoLista = cfg.desativado && !local
        alertas = cfg.alertas
        notificacoes = cfg.notificacoes
        autenticacao = cfg.autenticacao
        seguranca = cfg.seguranca
        cfg.seguranca?.configuracoes.let { c ->
            prefs.senhaMaxTentativas = c?.tentativasMaximas ?: 5
            prefs.senhaBloqueioMin = c?.bloqueioMinutos ?: 5
            // No modo Local, exigir uma senha que o JSON não tem trancaria o aparelho para sempre.
            prefs.exigirSenha = c?.exigirSenha == true && !(local && cfg.senhaSha256 == null && c.totp == null)
        }
        comandos = cfg.comandos
        rotinas = cfg.rotinas
        variaveisFixas = cfg.variaveis
        conversa = cfg.conversa
        if (gerencia?.texto != cfg.gerencia?.texto) gerencia = cfg.gerencia
        gerenciaNaLista = cfg.gerenciaNaLista
        webhooks = cfg.webhooks
        grupo = cfg.grupo
        etiquetas = cfg.etiquetas
        if (cfg.chavesDesconhecidas != chavesDesconhecidas && cfg.chavesDesconhecidas.isNotEmpty()) {
            AppLog.historico("lista → chaves desconhecidas (ignoradas): ${cfg.chavesDesconhecidas.joinToString()}")
        }
        chavesDesconhecidas = cfg.chavesDesconhecidas
        registroUso = cfg.registroUso
        prefs.nomeLista = cfg.nomeDispositivo.orEmpty()
        mensagemLista = cfg.mensagemDesativado
        semListaHoras = cfg.desativarSemListaHoras?.takeIf { it > 0 && !local }
        relogio = Relogio.agora()
        prefs.timeoutMin = timeout
        prefs.maxAlive = abertos
        timeoutMin = timeout
        sistemasAbertos = abertos
        prepararGecko = cfg.prepararGecko
        descarregarGecko = cfg.descarregarGecko
        autoteste = cfg.autoteste
        lentidao = cfg.lentidao
        cobertura = cfg.cobertura
        downloads = cfg.downloads
        leitorIntent = cfg.leitorIntent
        impressoras = cfg.impressoras
    }

    fun loadCache() {
        vistaEm = prefs.listaOkEm
        val f = file
        if (!f.exists()) return
        try {
            aplicar(LeitorLista.parseConfig(ArquivoCifrado.ler(f)), f.lastModified())
        } catch (e: Exception) {
            ilegivel = true
            AppLog.historico("lista guardada → ${e.message ?: e.javaClass.simpleName}")
        }
        // Guardados em texto por uma versão anterior do app: passam a ficar cifrados.
        thread(name = "hubweb-config") {
            runCatching { ArquivoCifrado.proteger(arquivoServidor); ArquivoCifrado.proteger(arquivoLocal); historico.proteger() }
        }
    }

    /** `listaOkEm` da lista que está na tela: se o guardado mudou, foi a busca em segundo plano que trouxe outra. */
    private var vistaEm = 0L

    /** O arquivo existe mas não abriu: para a busca, é como não ter lista. */
    @Volatile private var ilegivel = false
    private val temLista get() = file.exists() && !ilegivel

    /** Põe [cfg] em vigor. Chamar na thread principal. */
    private fun aplicar(cfg: Config, quando: Long) {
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
        lastUpdate = quando
        // Do servidor: sem senha no JSON, mantém a última (uma lista incompleta não destrava as configurações).
        // No modo Local a senha é a do JSON do aparelho: sem ela, as configurações ficam abertas.
        // O mesmo para o código rotativo, que só sai quando a lista traz outra proteção no lugar dele.
        val totp = cfg.seguranca?.configuracoes?.totp
        if (totp != null || prefs.modoLocal || cfg.senhaSha256 != null) prefs.totpJson.let { if (it != totp?.json.orEmpty()) prefs.totpJson = totp?.json.orEmpty() }
        if (cfg.senhaSha256 != null || prefs.modoLocal) prefs.passSha256 = cfg.senhaSha256.orEmpty()
        // Lista sem "modoKiosk" devolve o controle para a configuração do app.
        prefs.kioskRemote = cfg.modoKiosk?.let { if (it) 1 else 0 } ?: -1
        modoKiosk = cfg.modoKiosk
        fundo.usar(cfg.fundoUrl)
        logoLista.usar(cfg.aparencia?.logoUrl)
    }

    /**
     * Busca de quem está parado (no hub ou em um sistema): sem abrir o app nem voltar ao hub, nenhum gatilho dispara, e o
     * segundo plano do Android pode atrasar por dias. Repete a cada `atualizacao.sistemas.repetirMinutos` e, com isso
     * desligado, quando a última lista boa passa de `segundoPlanoHoras`. Também põe na tela a lista que a busca em segundo
     * plano guardou. Chamado a cada 15 s pela tela; devolve true se saiu uma busca. [suspensa]: quem avisa que a lista mudou é a
     * resposta da telemetria ([RespostaTelemetria]), e só a primeira lista é buscada por aqui.
     */
    fun verificarAtraso(suspensa: Boolean = false): Boolean {
        if (prefs.modoLocal) { irParaServidor(900_000L); return false }
        if (prefs.configUrl.isBlank() || loading || agendado) return false
        if (prefs.listaOkEm != vistaEm) {
            loadCache()
            if (!ilegivel) { error = null; onApplied?.invoke() }
        }
        val regra = atualizacao.lista
        val antes = prefs.listaTentativaEm
        when {
            !temLista -> refresh(gatilho = GATILHO_REPETIR) // a primeira busca falhou: o intervalo mínimo segura a próxima
            suspensa -> {}
            deveRepetir(antes, System.currentTimeMillis(), regra.repetirEfetivo, error != null, regra.intervaloSegundos) ->
                refresh(gatilho = GATILHO_REPETIR)
            listaAtrasada(prefs.listaOkEm, Relogio.agora(), regra.segundoPlanoEfetivo) -> refresh(gatilho = GATILHO_ATRASO)
        }
        return prefs.listaTentativaEm != antes
    }

    /**
     * Busca a lista no servidor. `force` é uma ação do usuário (botão de atualizar, salvar configurações): ignora o
     * intervalo mínimo e os gatilhos (só segura um segundo toque em menos de 5 s). Sem `force`, `gatilho` diz o que
     * provocou a busca, `"abrir"` (o app foi aberto) ou `"hub"` (voltou ao launcher), e ela só acontece se a lista
     * permitir esse gatilho (`atualizacao.sistemas.quando`) e se já passou o intervalo mínimo desde a última tentativa
     * (guardada no aparelho, então fechar e abrir o app não zera). Sem lista em cache, busca em qualquer gatilho.
     */
    fun refresh(force: Boolean = false, gatilho: String = "abrir", config: Boolean = false) {
        if (prefs.modoLocal) { irParaServidor(if (force) 5_000L else atualizacao.lista.intervaloSegundos * 1000L); return }
        val url = prefs.configUrl
        if (url.isBlank() || loading) return
        if (agendado) { if (force) esperando?.interrupt(); return } // quem pede agora não espera o sorteio
        val now = System.currentTimeMillis()
        val last = prefs.listaTentativaEm
        val regra = atualizacao.lista
        val semCache = !temLista
        // "somenteConfiguracoes": só o que vem das Configurações do app busca (config = true); a 1ª lista sempre busca.
        if (regra.somenteConfiguracoes && !config && !semCache) return
        fun recente(ms: Long) = last != 0L && (now - last) in 0 until ms // relógio atrasado = não é recente
        if (force) {
            if (recente(5_000)) return
        } else if (semCache) {
            if (recente(regra.intervaloSegundos * 1000L)) return // servidor fora do ar: respeita o intervalo
        } else {
            // Os dois de [verificarAtraso] valem mesmo fora de `quando`; o da lista atrasada não repete em menos de 15 min.
            if (!regra.ativo || (gatilho != GATILHO_ATRASO && gatilho != GATILHO_REPETIR && gatilho !in regra.quando)) return
            if (recente(maxOf(regra.intervaloSegundos * 1000L, if (gatilho == GATILHO_ATRASO) 900_000L else 0L))) return
        }
        prefs.listaTentativaEm = now
        // Espalha a carga: cada aparelho espera um tempo aleatório antes de buscar (não vale para o botão).
        val atraso = if (force || semCache || regra.espalharSegundos <= 0) 0L
        else Random.nextLong(regra.espalharSegundos * 1000L + 1)
        agendado = true
        val token = prefs.token
        val busca = thread(name = "hubweb-config") {
            if (atraso > 0) try { Thread.sleep(atraso) } catch (_: InterruptedException) {}
            main.post { agendado = false; loading = true }
            try {
                var text = fetch(url, token)
                var cfg = LeitorLista.parseConfig(text) // lança exceção se inválido: o cache antigo fica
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
                    main.post { loading = false; error = null; terminou("a lista mandou remover o app"); onRemover?.invoke() }
                    return@thread
                }
                val novaCfg = cfg
                main.post {
                    loading = false
                    if (prefs.modoLocal) { terminou(MODO_LOCAL); return@post } // a fonte mudou durante a busca: não vale mais
                    if (troca != null) {
                        prefs.configUrl = troca.url
                        prefs.token = troca.token
                    }
                    receberDoServidor(text, novaCfg)
                }
            } catch (e: Exception) {
                AppLog.historico("lista → erro: ${e.message ?: e.javaClass.simpleName}")
                main.post {
                    error = e.message ?: e.javaClass.simpleName
                    loading = false
                    terminou("falhou: $error")
                }
            }
        }
        esperando = busca.takeIf { atraso > 0 }
    }

    /**
     * Busca pedida de longe (comando `recarregarLista`): devolve o que aconteceu agora e, quando a busca termina, chama
     * [fim] com `ok` ou o motivo da falha. Uma busca já em andamento serve.
     */
    fun buscarAgora(fim: (String) -> Unit): String {
        if (prefs.modoLocal && trocaDoLocal == null) return MODO_LOCAL
        if (!prefs.modoLocal && prefs.configUrl.isBlank()) return "sem a URL da lista"
        refresh(force = true, config = true)
        if (!loading && !agendado) return "já buscou há poucos segundos" + (error?.let { ": falhou: $it" } ?: "")
        aoTerminar += fim
        return BUSCANDO
    }

    /** Busca porque a telemetria avisou que a lista mudou; false = não começou (desligada, ou outra em andamento). */
    fun buscarPorAviso(fim: (Boolean) -> Unit): Boolean {
        val r = atualizacao.lista
        if (prefs.modoLocal || prefs.configUrl.isBlank() || !r.ativo || r.somenteConfiguracoes || loading) return false
        refresh(force = true)
        if (!loading && !agendado) return false
        aoTerminar += { fim(it == Comandos.OK) }
        return true
    }

    private fun terminou(resultado: String) {
        val quem = aoTerminar.toList()
        aoTerminar.clear()
        quem.forEach { it(resultado) }
    }

    private fun receberDoServidor(texto: String, cfg: Config) {
        gravar(arquivoServidor, texto)
        aplicar(cfg, System.currentTimeMillis())
        // Hora do servidor (ver Relogio), que só tem precisão de 1 s: duas listas no mesmo segundo não podem ficar com a mesma hora.
        prefs.listaOkEm = Relogio.agora().let { if (it == prefs.listaOkEm) it + 1 else it }
        vistaEm = prefs.listaOkEm
        error = null
        onApplied?.invoke()
        terminou(Comandos.OK)
    }

    private fun gravar(destino: File, texto: String) {
        ArquivoCifrado.gravar(destino, texto)
        ilegivel = false
        historico.guardar(texto)
    }

    // ------------------------------------------------------------ modo Local

    /** `novaUrl`/`novoToken` do JSON local: o servidor para onde o aparelho passa assim que ele responder com uma lista válida. */
    private var trocaDoLocal: Pair<String, String>? = null

    /** O JSON em vigor, como está guardado; "" se ainda não há nenhum. */
    fun textoAtual(): String = runCatching { ArquivoCifrado.ler(file) }.getOrDefault("")

    /** Confere e põe em vigor um JSON do aparelho (modo Local). Devolve o erro, e então nada muda. Chamar na thread principal. */
    fun salvarLocal(texto: String): String? {
        if (prefs.urlGerenciada) return "A URL da lista é definida pelo MDM: o modo Local não está disponível."
        val cfg = try {
            LeitorLista.parseConfig(texto)
        } catch (e: Exception) {
            return "JSON inválido: ${e.message ?: e.javaClass.simpleName}"
        }
        return try {
            gravar(arquivoLocal, texto)
            prefs.fonteLocal = true
            prefs.removido = false
            error = null
            aplicar(cfg, System.currentTimeMillis())
            AppLog.historico("configuração local → aplicada (${cfg.items.size} sistemas)")
            onApplied?.invoke()
            null
        } catch (e: Exception) {
            "Não foi possível guardar: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    /** Comando `voltarConfiguracao`: aplica a versão guardada antes da atual. O aparelho passa para o modo Local. */
    fun voltarConfiguracao(): String {
        val atual = textoAtual()
        val anterior = historico.versoes().asSequence().mapNotNull { historico.texto(it.id) }.firstOrNull { it != atual }
            ?: return "não há configuração anterior guardada"
        return salvarLocal(anterior)?.let { "falhou: $it" } ?: "ok: agora na configuração Local (usarServidor volta a seguir o servidor)"
    }

    /** Comando `usarLocal`: congela a configuração em vigor; o aparelho deixa de seguir o servidor. */
    fun usarLocal(): String = if (prefs.modoLocal) "já usa a configuração Local"
        else salvarLocal(textoAtual().ifEmpty { EdicaoLocal.MODELO })?.let { "falhou: $it" } ?: Comandos.OK

    /** Fundo e logo baixados de novo; devolve os bytes apagados. */
    fun baixarImagensDeNovo(): Long = fundo.baixarDeNovo() + logoLista.baixarDeNovo()

    /** Volta a usar a lista do servidor: a última guardada vale até a busca terminar. Chamar na thread principal. */
    fun usarServidor() {
        if (!prefs.fonteLocal) return
        prefs.fonteLocal = false
        prefs.listaTentativaEm = 0
        // A lista do servidor só mexe na senha se trouxer uma; a do JSON local não pode ficar valendo para ela.
        prefs.passSha256 = ""
        prefs.totpJson = ""
        val guardada = runCatching { LeitorLista.parseConfig(ArquivoCifrado.ler(arquivoServidor)) }.getOrNull()
        aplicar(guardada ?: LeitorLista.parseConfig("[]"), if (guardada != null) arquivoServidor.lastModified() else 0L)
        ilegivel = guardada == null
        AppLog.historico("configuração → fonte: servidor")
        onApplied?.invoke()
        refresh(force = true, config = true)
    }

    /** Baixa um JSON uma única vez (QR code ou texto com um endereço), sem token. [aoTerminar] recebe (texto, erro) na tela. */
    fun baixarUmaVez(url: String, aoTerminar: (String?, String?) -> Unit) {
        thread(name = "hubweb-config") {
            val r = runCatching { Baixador.texto(url, MAX_BYTES) }
            main.post { aoTerminar(r.getOrNull(), r.exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName }) }
        }
    }

    /** Modo Local com `novaUrl`/`novoToken`: tenta o servidor e, se a lista dele for válida, passa a usá-lo. */
    private fun irParaServidor(intervaloMs: Long) {
        val (url, token) = trocaDoLocal ?: return
        val agora = System.currentTimeMillis()
        if (url.isBlank() || loading || (prefs.listaTentativaEm != 0L && agora - prefs.listaTentativaEm in 0 until intervaloMs)) return
        prefs.listaTentativaEm = agora
        loading = true
        thread(name = "hubweb-config") {
            val r = runCatching { fetch(url, token).let { it to LeitorLista.parseConfig(it) } }
            main.post {
                loading = false
                val (texto, cfg) = r.getOrElse { e ->
                    error = "servidor de novaUrl: ${e.message ?: e.javaClass.simpleName}"
                    AppLog.historico("configuração local → $error")
                    terminou("falhou: $error")
                    return@post
                }
                if (!prefs.modoLocal) return@post
                prefs.fonteLocal = false
                prefs.configUrl = url
                prefs.token = token
                AppLog.historico("configuração → passou do modo Local para o servidor de novaUrl")
                receberDoServidor(texto, cfg)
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
            Troca(nu, nt, t, LeitorLista.parseConfig(t))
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

    companion object {
        private const val MAX_BYTES = 10_000_000
        const val BUSCANDO = "buscando no servidor"
        private const val MODO_LOCAL = "o aparelho usa a configuração Local: não busca no servidor"

        fun parseConfig(text: String): Config = LeitorLista.parseConfig(text)
    }
}
