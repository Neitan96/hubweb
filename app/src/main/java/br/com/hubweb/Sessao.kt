package br.com.hubweb

import org.json.JSONObject
import java.io.File

/** Bloco `uso` da lista: registro detalhado de cada período de uso (o que, quando e quanto tempo). */
data class UsoConfig(
    val ativo: Boolean = true,
    /** Destino próprio; null = o endereço da telemetria (ou, na falta, o dos eventos). */
    val url: String? = null,
    val token: String? = null,
    /** De quantos em quantos segundos o período em andamento é gravado no aparelho. */
    val batimentoSegundos: Int = 10,
    val envioSegundos: Int = 300,
    /** Sem toque, tecla ou digitação por mais que isso, o tempo deixa de contar como ativo. */
    val ociosoSegundos: Int = 60,
    /** Usa o acelerômetro para saber se o aparelho está parado. */
    val movimento: Boolean = true,
    /** Sem se mexer por mais que isso, o aparelho é considerado parado. */
    val paradoSegundos: Int = 30,
    val retencaoDias: Int = 30,
    /** Registra também o tempo no hub. */
    val hub: Boolean = true,
) {
    companion object {
        /** null = a lista não pede o registro. */
        fun parse(o: JSONObject?): UsoConfig? {
            if (o == null) return null
            fun texto(k: String) = if (o.isNull(k)) null else o.optString(k).trim().ifEmpty { null }
            return UsoConfig(
                ativo = o.optBoolean("ativo", true),
                url = texto("url"),
                token = texto("token"),
                batimentoSegundos = o.optInt("batimentoSegundos", 10).coerceIn(5, 300),
                envioSegundos = o.optInt("envioSegundos", 300).coerceIn(30, 86_400),
                ociosoSegundos = o.optInt("ociosoSegundos", 60).coerceIn(5, 3600),
                movimento = o.optBoolean("movimento", true),
                paradoSegundos = o.optInt("paradoSegundos", 30).coerceIn(5, 3600),
                retencaoDias = o.optInt("retencaoDias", 30).coerceIn(1, 365),
                hub = o.optBoolean("hub", true),
            )
        }
    }
}

/** Chave `uso` de um item de `apps`: não registrar este sistema, ou limites próprios. */
data class UsoItem(val ativo: Boolean = true, val ociosoSegundos: Int? = null, val movimento: Boolean? = null) {
    companion object {
        fun parse(v: Any?): UsoItem = when (v) {
            is Boolean -> UsoItem(ativo = v)
            is JSONObject -> UsoItem(
                ativo = v.optBoolean("ativo", true),
                ociosoSegundos = if (v.isNull("ociosoSegundos")) null else v.optInt("ociosoSegundos", 60).coerceIn(5, 3600),
                movimento = if (v.isNull("movimento")) null else v.optBoolean("movimento", true),
            )
            else -> UsoItem()
        }
    }
}

/** O que está na tela: tipo `sistema`, `flutuante`, `app` (app do aparelho), `hub` ou `configuracoes`. */
data class Janela(val tipo: String, val sistema: String? = null, val pacote: String? = null)

/**
 * Um período de uso em andamento. Os instantes (`t`) são do relógio monotônico do aparelho (ms), que não muda se alguém
 * alterar a hora; [inicio] é a data (hora do servidor) em que começou. Sem Android aqui, para poder testar.
 */
class Sessao(
    val id: String,
    val janela: Janela,
    val inicio: Long,
    private val inicioT: Long,
    private val ociosoMs: Long,
    private val paradoMs: Long,
    /** false = não há como saber se houve interação (app do aparelho). */
    private val medeInteracao: Boolean,
    /** false = sem acelerômetro ou desligado. */
    private val medeMovimento: Boolean,
    /** Última interação e último movimento antes deste período (null = nenhum). */
    private var ultimaInteracao: Long?,
    private var ultimoMovimento: Long?,
    var usuario: String? = null,
    var colaborador: JSONObject? = null,
) {
    private var ateT = inicioT
    private var ativos = 0L
    private var emMovimento = 0L
    private var maiorPausa = 0L
    private var marcaPausa = inicioT
    private val interacoes = ArrayList<Long>()
    private val movimentos = ArrayList<Long>()
    var toques = 0; private set
    var teclas = 0; private set
    var digitacoes = 0; private set
    var leituras = 0; private set

    /** [tipo]: `toque`, `tecla`, `digitacao`, `leitura` ou `rolagem` (só renova a atividade, sem contar). */
    fun interacao(t: Long, tipo: String, n: Int = 1) {
        when (tipo) {
            "toque" -> toques += n
            "tecla" -> teclas += n
            "digitacao" -> digitacoes += n
            "leitura" -> leituras += n
        }
        interacoes += t
    }

    fun movimento(t: Long) {
        movimentos += t
    }

    /** Contabiliza o tempo até [agora]. */
    fun avancar(agora: Long) {
        if (agora <= ateT) return
        val ordenadas = interacoes.sorted()
        ativos += coberto(listOfNotNull(ultimaInteracao) + ordenadas, ociosoMs, ateT, agora)
        for (x in ordenadas) {
            if (x > marcaPausa) {
                maiorPausa = maxOf(maiorPausa, x - marcaPausa)
                marcaPausa = x
            }
        }
        maiorPausa = maxOf(maiorPausa, agora - marcaPausa)
        ultimaInteracao = (listOfNotNull(ultimaInteracao) + ordenadas).maxOrNull()
        emMovimento += coberto(listOfNotNull(ultimoMovimento) + movimentos.sorted(), paradoMs, ateT, agora)
        ultimoMovimento = (listOfNotNull(ultimoMovimento) + movimentos).maxOrNull()
        interacoes.clear()
        movimentos.clear()
        ateT = agora
    }

    /** Duração até o último [avancar]. */
    val duracaoMs: Long get() = ateT - inicioT

    fun json(aberto: Boolean, motivo: String?, iso: (Long) -> String): JSONObject {
        val nulo = JSONObject.NULL
        fun s(ms: Long) = (ms + 500) / 1000
        return JSONObject().apply {
            put("id", id)
            put("tipo", janela.tipo)
            put("sistema", janela.sistema ?: nulo)
            put("pacote", janela.pacote ?: nulo)
            put("inicio", iso(inicio))
            put("fim", iso(inicio + duracaoMs))
            put("inicioMs", inicio)
            put("segundos", s(duracaoMs))
            put("segundosAtivos", if (medeInteracao) s(ativos) else nulo)
            put("segundosParado", if (medeMovimento) s(duracaoMs - emMovimento) else nulo)
            put("maiorPausa", if (medeInteracao) s(maiorPausa) else nulo)
            put("toques", if (medeInteracao) toques else nulo)
            put("teclas", if (medeInteracao) teclas else nulo)
            put("digitacoes", if (medeInteracao) digitacoes else nulo)
            put("leituras", if (medeInteracao) leituras else nulo)
            put("usuario", usuario ?: nulo)
            put("colaborador", colaborador ?: nulo)
            put("aberto", aberto)
            put("motivo", motivo ?: nulo)
        }
    }

    companion object {
        /** Quanto de [de, ate] está coberto pela união dos intervalos [x, x + limite]; [marcas] em ordem crescente. */
        fun coberto(marcas: List<Long>, limite: Long, de: Long, ate: Long): Long {
            var total = 0L
            var fim = de
            for (x in marcas.sorted()) {
                val a = maxOf(x, fim)
                val b = minOf(x + limite, ate)
                if (b > a) {
                    total += b - a
                    fim = b
                }
            }
            return total
        }
    }
}

/**
 * Os períodos guardados no aparelho: o que está em andamento (`uso_aberto.json`, regravado a cada batimento) e os já
 * encerrados que o servidor ainda não confirmou (`uso_pendente.jsonl`, um por linha).
 */
class UsoDiario(dir: File, private val maximo: Int = 20_000) {
    private val aberto = File(dir, "uso_aberto.json")
    private val pendente = File(dir, "uso_pendente.jsonl")

    @Synchronized fun gravarAberto(o: JSONObject) {
        val tmp = File(aberto.parentFile, aberto.name + ".tmp")
        tmp.writeText(o.toString())
        if (!tmp.renameTo(aberto)) {
            aberto.delete()
            tmp.renameTo(aberto)
        }
    }

    @Synchronized fun lerAberto(): JSONObject? = runCatching { JSONObject(aberto.readText()) }.getOrNull()

    /** Encerra um período: entra na fila de envio e deixa de ser o aberto. */
    @Synchronized fun fechar(o: JSONObject) {
        pendente.appendText(o.toString() + "\n")
        aberto.delete()
        val l = linhas()
        if (l.size > maximo) regravar(l.takeLast(maximo))
    }

    /** Período curto demais para virar registro. */
    @Synchronized fun descartarAberto() {
        aberto.delete()
    }

    /** O app foi encerrado com um período em andamento: fecha no último batimento gravado. */
    @Synchronized fun recuperar(): Boolean {
        val o = lerAberto() ?: return false
        fechar(o.put("aberto", false).put("motivo", "interrompido"))
        return true
    }

    private fun linhas(): List<String> = runCatching { pendente.readLines().filter { it.isNotBlank() } }.getOrDefault(emptyList())

    private fun regravar(l: List<String>) {
        if (l.isEmpty()) pendente.delete() else pendente.writeText(l.joinToString("\n", postfix = "\n"))
    }

    /** Os mais antigos primeiro. Linha estragada (gravação cortada) é ignorada. */
    @Synchronized fun pendentes(max: Int = Int.MAX_VALUE): List<JSONObject> =
        linhas().asSequence().mapNotNull { runCatching { JSONObject(it) }.getOrNull() }.take(max).toList()

    /** O servidor recebeu: apaga esses. */
    @Synchronized fun confirmar(ids: Set<String>) {
        regravar(linhas().filter { l -> runCatching { JSONObject(l).optString("id") !in ids }.getOrDefault(false) })
    }

    /** Descarta o que começou antes de [antesDe] (retenção). */
    @Synchronized fun podar(antesDe: Long) {
        val l = linhas()
        val fica = l.filter { runCatching { JSONObject(it).optLong("inicioMs") >= antesDe }.getOrDefault(false) }
        if (fica.size != l.size) regravar(fica)
    }

    @Synchronized fun quantos(): Int = linhas().size

    @Synchronized fun apagar() {
        aberto.delete()
        pendente.delete()
    }
}
