package br.com.hubweb

import org.json.JSONObject

/**
 * Um pop-up ou alerta do servidor que veio com condição (`quando`): enquanto ela vale (ou até [ate] valer), o app mostra o
 * descrito em [modelo]. [chave] é o id da notificação na tela ("cond:<id>").
 */
class NotificacaoCondicional(
    val chave: String,
    val quando: Expressao,
    val ate: Expressao?,
    /** A condição precisa valer por este tempo seguido antes de a notificação aparecer. */
    val duranteSegundos: Int,
    /** Depois de fechada, volta a aparecer após este tempo se a condição continuar (0 = só quando a condição acontecer de novo). */
    val repetirMinutos: Int,
    val inicio: Long?,
    val fim: Long?,
    val audio: AudioNotificacao?,
    private val modelo: String,
) {
    /** A notificação a mostrar agora, com as variáveis do título e da mensagem trocadas por [expandir]. */
    fun montar(expandir: (String) -> String): RespostaNotificacoes {
        val o = JSONObject(modelo)
        for (k in listOf("titulo", "mensagem")) if (!o.isNull(k)) o.put(k, expandir(o.optString(k)))
        return NotificacoesParser.parse(o.toString())
    }
}

object Condicionais {
    const val PREFIXO = "cond:"
    const val MAXIMO = 50

    /** O item da resposta tem condição? */
    fun tem(o: JSONObject) = !o.isNull("quando") || !o.isNull("ate")

    /** Lê o item [o] com condição ([tipo]: o do grupo em que veio, ou null). Lança exceção com o motivo se não der. */
    fun regra(o: JSONObject, tipo: String?, variavel: (String) -> String?): NotificacaoCondicional {
        fun expressao(k: String) = o.optString(k).trim().takeIf { !o.isNull(k) && it.isNotEmpty() }?.let { Expressao.compilar(it, variavel) }
        val quando = requireNotNull(expressao("quando")) { "falta \"quando\"" }
        val chave = PREFIXO + o.optString("id").trim().take(100).ifEmpty {
            sha256Hex("${o.optString("titulo")}|${o.optString("mensagem")}|${o.optString("quando")}").take(12)
        }
        val modelo = JSONObject(o.toString()).put("id", chave)
        modelo.remove("quando")
        modelo.remove("ate")
        if (tipo != null) modelo.put("tipo", tipo)
        // O alerta condicional fica na tela enquanto a condição valer, se o servidor não disser outro tempo.
        if (!modelo.has("duracaoSegundos")) modelo.put("duracaoSegundos", 0)
        val lido = NotificacoesParser.parse(modelo.toString())
        val popup = lido.popups.firstOrNull()
        val alerta = lido.alertas.firstOrNull()
        require(popup != null || alerta != null) { "falta \"titulo\" ou \"mensagem\"" }
        return NotificacaoCondicional(
            chave = chave, quando = quando, ate = expressao("ate"),
            duranteSegundos = o.optInt("duranteSegundos", 0).coerceIn(0, 86_400),
            repetirMinutos = o.optInt("repetirMinutos", 0).coerceIn(0, 10_080),
            inicio = popup?.inicio ?: alerta?.inicio, fim = popup?.fim ?: alerta?.fim,
            audio = popup?.audio ?: alerta?.audio,
            modelo = modelo.toString(),
        )
    }
}

/** Em que pé está uma regra: se a condição está valendo, se já apareceu e quando foi fechada (tempos em ms). */
class EstadoCondicional {
    var ativa = false
        private set
    private var desde: Long? = null
    private var mostrada = false
    private var fechadaEm: Long? = null

    /** [quando] e [ate] são o resultado das expressões agora ([ate] null = a regra não tem). Devolve se a regra está ativa. */
    fun avaliar(agora: Long, quando: Boolean, ate: Boolean?, duranteMs: Long): Boolean {
        if (ativa) {
            if (ate ?: !quando) zerar()
        } else if (quando && ate != true) {
            val inicio = desde ?: agora.also { desde = it }
            ativa = agora - inicio >= duranteMs
        } else {
            desde = null
        }
        return ativa
    }

    fun deveMostrar(agora: Long, repetirMs: Long): Boolean =
        ativa && (!mostrada || (repetirMs > 0 && fechadaEm?.let { agora - it >= repetirMs } == true))

    fun mostrar() { mostrada = true; fechadaEm = null }

    fun fechar(agora: Long) { fechadaEm = agora }

    fun zerar() { ativa = false; desde = null; mostrada = false; fechadaEm = null }
}
