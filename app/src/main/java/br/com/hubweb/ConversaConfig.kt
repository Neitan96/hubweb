package br.com.hubweb

import org.json.JSONArray
import org.json.JSONObject

/** Quando o chat some do aparelho (`limpeza`, geral e por canal). Só no aparelho: ninguém mais perde nada. */
data class LimpezaConversa(
    /** Variáveis que, ao mudar de valor, apagam a conversa. */
    val variaveis: List<String> = emptyList(),
    /** O colaborador saiu ou trocou. */
    val aoTrocarColaborador: Boolean = false,
    /** Cada mensagem some depois deste tempo (0 = não some). */
    val aposMinutos: Int = 0,
    /** Horários do dia em que tudo some, em minutos desde a meia-noite. */
    val horarios: List<Int> = emptyList(),
    val maximoMensagens: Int = ConversaCore.MAXIMO_MENSAGENS,
) {
    /** Algum horário passou entre [antes] e [agora]? */
    fun passouHorario(antes: Long, agora: Long): Boolean = horarios.any { m ->
        (0..1).any { dia ->
            val c = java.util.Calendar.getInstance().apply {
                timeInMillis = agora
                add(java.util.Calendar.DAY_OF_YEAR, -dia)
                set(java.util.Calendar.HOUR_OF_DAY, m / 60); set(java.util.Calendar.MINUTE, m % 60)
                set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
            }
            c.timeInMillis in (antes + 1)..agora
        }
    }

    companion object {
        fun parse(o: JSONObject?, base: LimpezaConversa = LimpezaConversa()): LimpezaConversa {
            if (o == null) return base
            val h = o.opt("horarios")
            val horas = if (h is JSONArray) (0 until h.length()).map { h.optString(it) } else listOf(o.optString("horarios"))
            return LimpezaConversa(
                variaveis = if (o.isNull("variaveis")) base.variaveis else o.optJSONArray("variaveis").let { a -> (0 until (a?.length() ?: 0)).mapNotNull { Variaveis.nomeValido(a!!.optString(it)) }.take(10) },
                aoTrocarColaborador = if (o.isNull("aoTrocarColaborador")) base.aoTrocarColaborador else o.optBoolean("aoTrocarColaborador"),
                aposMinutos = if (o.isNull("aposMinutos")) base.aposMinutos else o.optInt("aposMinutos").coerceIn(0, 10_080),
                horarios = if (o.isNull("horarios")) base.horarios else horas.mapNotNull { LeitorLista.parseHora(it) }.distinct().take(12),
                maximoMensagens = if (o.isNull("maximoMensagens")) base.maximoMensagens else o.optInt("maximoMensagens").coerceIn(1, ConversaCore.MAXIMO_MENSAGENS),
            )
        }
    }
}

/** Bloco `tela`: o que o chat mostra a quem está com o coletor. */
data class TelaConversa(
    val mostrarEndereco: Boolean = true,
    val mostrarQr: Boolean = true,
    val mostrarPresentes: Boolean = true,
    val mostrarApagar: Boolean = true,
    /** Chamados e respostas rápidas: "linha" (à vista), "menu" (num botão ao lado do campo) ou "sem". */
    val botoes: String = "linha",
) {
    companion object {
        fun parse(o: JSONObject?): TelaConversa {
            fun b(k: String) = o == null || o.isNull(k) || o.optBoolean(k, true)
            return TelaConversa(
                b("mostrarEndereco"), b("mostrarQr"), b("mostrarPresentes"), b("mostrarApagar"),
                o?.optString("botoes")?.trim()?.lowercase()?.takeIf { it == "menu" || it == "sem" } ?: "linha",
            )
        }
    }
}

/** Uma conversa separada das outras. Sem `canais` na lista há um só, que junta a rede local e o servidor. */
data class CanalConfig(
    val id: String,
    val nome: String,
    /** Senha de quem entra pelo navegador na rede local; null = o canal não atende na rede local. */
    val senhaSha256: String?,
    /** "nao", "direto" (só este coletor e o painel do servidor) ou "compartilhado" (todos os coletores com o canal). */
    val servidor: String,
    /** Senha para abrir o canal no coletor; null = abre direto. */
    val senhaAppSha256: String?,
    val mostrarPresentes: Boolean,
    val respostasRapidas: List<String>,
    val chamados: List<String>,
    val limpeza: LimpezaConversa,
    val aparencia: AparenciaPagina,
    val variaveis: List<String>,
    val aviso: AvisoConversa = AvisoConversa(),
    /** `conversa.senhaGeralSha256`: abre este canal além da senha dele, no navegador e no coletor. */
    val senhaGeralSha256: String? = null,
) {
    /** A senha geral foi definida e é [senha]? Em branco nunca vale: abriria tudo a qualquer um. */
    fun ehGeral(senha: String): Boolean = senhaGeralSha256 != null && senha.isNotEmpty() && Senhas.confere(senha, senhaGeralSha256)

    /** Mudou alguma senha, ou o canal passou a atender de outro jeito? A conversa e as sessões recomeçam. */
    fun mesmoAcesso(o: CanalConfig) = senhaSha256 == o.senhaSha256 && servidor == o.servidor && senhaAppSha256 == o.senhaAppSha256 &&
        senhaGeralSha256 == o.senhaGeralSha256

    val local: Boolean get() = senhaSha256 != null
    val semSenha: Boolean get() = senhaSha256 == ConversaConfig.SENHA_EM_BRANCO
}

/**
 * Bloco `conversa`. Dois modos, que podem valer juntos: **rede local** (`redeLocal`: quem está na mesma rede abre o endereço
 * do coletor no navegador) e **servidor** (`servidor.url` e `token`: o coletor se conecta ao contêiner de `servidor-conversa/`).
 */
data class ConversaConfig(
    val porta: Int,
    /** Endereço do WebSocket do servidor; null = sem o modo servidor. */
    val url: String?,
    val token: String?,
    val titulo: String,
    val som: Boolean,
    val vibrar: Boolean,
    val canais: List<CanalConfig>,
    val tela: TelaConversa = TelaConversa(),
    val aparencia: AparenciaPagina = AparenciaPagina(),
    /** Origens de páginas web (CORS) que podem chamar a API local; `*` = qualquer uma; vazia = nenhuma. */
    val origensPermitidas: List<String> = emptyList(),
    /** Ícone flutuante do chat: "sem" (só o envelope do topo), "opcional" (o usuário liga) ou "obrigatorio". */
    val flutuante: String = "sem",
    /** Com o ícone opcional: ligado enquanto o usuário não escolher. */
    val flutuanteInicial: Boolean = false,
    val flutuanteTravado: Boolean = false,
    val flutuantePosicao: PosicaoFab? = null,
    /** Tentadas na ordem quando [porta] está ocupada. */
    val portasAlternativas: List<Int> = emptyList(),
) {
    val local: Boolean get() = canais.any { it.local }

    /** O valor de `Access-Control-Allow-Origin` para quem veio de [origem]; null = sem CORS. */
    fun origemLiberada(origem: String?): String? = origem?.takeIf { o -> origensPermitidas.any { it == "*" || it.equals(o, ignoreCase = true) } }

    companion object {
        val SENHA_EM_BRANCO = sha256Hex("")
        const val PORTA_PADRAO = 8765
        /** Id do canal único e da conversa direta com o servidor. */
        const val GERAL = "geral"
        private const val MAXIMO_CANAIS = 20

        /** null = desligada: sem o bloco, com `ativo: false` ou sem nenhum dos dois modos completo. */
        fun parse(o: JSONObject?): ConversaConfig? {
            if (o == null || (!o.isNull("ativo") && !o.optBoolean("ativo", true))) return null
            fun str(k: String) = if (o.isNull(k)) null else o.optString(k).trim().takeIf { it.isNotEmpty() }
            fun ligado(b: JSONObject?) = b?.takeIf { it.isNull("ativo") || it.optBoolean("ativo", true) }
            val local = ligado(o.optJSONObject("redeLocal"))
            val remoto = ligado(o.optJSONObject("servidor"))
            fun de(b: JSONObject?, k: String) = b?.takeIf { !it.isNull(k) }?.optString(k)?.trim()?.takeIf { it.isNotEmpty() }
            // Escrita em branco ("") = sem senha; ausente, null ou inválida = sem senha definida.
            fun senha(b: JSONObject?, k: String): String? =
                if ((b?.opt(k) as? String)?.isBlank() == true) SENHA_EM_BRANCO else Senhas.normalizar(de(b, k))
            fun textos(b: JSONObject, k: String) = b.optJSONArray(k)?.let { a ->
                (0 until a.length()).map { a.optString(it).trim().take(80) }.filter { it.isNotEmpty() }.take(8)
            }
            fun nomes(b: JSONObject?) = b?.optJSONArray("variaveis")?.let { a ->
                (0 until a.length()).map { a.optString(it).trim().lowercase() }.filter { it.isNotEmpty() }.distinct().take(10)
            }
            val geral = Senhas.normalizar(str("senhaGeralSha256"))?.takeIf { it != SENHA_EM_BRANCO }
            // Só com a senha geral, a rede local atende com ela.
            val senhaLocal = senha(local, "senhaSha256") ?: geral?.takeIf { local != null }
            // O token e as mensagens só saem criptografados (o app de prova aceita `ws` para testar no computador).
            val url = de(remoto, "url")?.takeIf { it.startsWith("https://", true) || it.startsWith("wss://", true) || (BuildConfig.PROVA && it.startsWith("ws://", true)) }
            val token = de(remoto, "token")
            val servidor = url != null && token != null
            val titulo = str("titulo")?.take(60) ?: "Conversa"
            val tela = TelaConversa.parse(o.optJSONObject("tela"))
            val limpeza = LimpezaConversa.parse(o.optJSONObject("limpeza"))
            val aparencia = AparenciaPagina.parse(o.optJSONObject("aparencia"))
            val padrao = CanalConfig(
                GERAL, titulo, null, "nao", null, tela.mostrarPresentes,
                textos(o, "respostasRapidas") ?: listOf("Ok", "Já vou", "Não entendi"),
                textos(o, "chamados") ?: listOf("Preciso de ajuda", "Problema no sistema", "Pode vir aqui?"),
                limpeza, aparencia, nomes(local).orEmpty(), AvisoConversa.parse(o.optJSONObject("aviso")), geral,
            )
            val ids = HashSet<String>()
            fun canal(c: JSONObject, senhaNavegador: String?, tipo: String): CanalConfig? {
                val nome = de(c, "nome")?.take(60) ?: return null
                val id = (de(c, "id") ?: nome).lowercase().map { if (it in 'a'..'z' || it in '0'..'9') it else '-' }.joinToString("").trim('-').take(40).ifEmpty { return null }
                if (!ids.add(id)) return null
                val app = c.opt("senhaAppSha256") as? String
                return CanalConfig(
                    id, nome, senhaNavegador, tipo,
                    if (app?.trim() == "navegador") senhaNavegador?.takeIf { it != SENHA_EM_BRANCO } else Senhas.normalizar(app),
                    if (c.isNull("mostrarPresentes")) padrao.mostrarPresentes else c.optBoolean("mostrarPresentes", true),
                    textos(c, "respostasRapidas") ?: padrao.respostasRapidas, textos(c, "chamados") ?: padrao.chamados,
                    LimpezaConversa.parse(c.optJSONObject("limpeza"), limpeza),
                    AparenciaPagina.parse(c.optJSONObject("aparencia"), aparencia).let { a -> Recursos.referencia(de(c, "logo"))?.let { a.copy(logo = it) } ?: a },
                    nomes(c) ?: padrao.variaveis, AvisoConversa.parse(c.optJSONObject("aviso"), padrao.aviso), geral,
                )
            }
            val locais = local?.optJSONArray("canais").objetos().mapNotNull { c ->
                (if (c.isNull("senhaSha256")) senhaLocal else senha(c, "senhaSha256"))?.let { canal(c, it, "nao") }
            }
            val remotos = if (!servidor) emptyList() else remoto?.optJSONArray("canais").objetos().mapNotNull { canal(it, null, "compartilhado") }
            val canais = when {
                locais.isEmpty() && remotos.isEmpty() ->
                    if (senhaLocal == null && !servidor) emptyList() else listOf(padrao.copy(senhaSha256 = senhaLocal, servidor = if (servidor) "direto" else "nao"))
                else -> locais.ifEmpty { if (senhaLocal != null) listOf(padrao.copy(id = "local", nome = de(local, "nome")?.take(60) ?: titulo, senhaSha256 = senhaLocal)) else emptyList() } +
                    (if (servidor && (remoto!!.isNull("direto") || remoto.optBoolean("direto", true))) listOf(padrao.copy(nome = de(remoto, "nome")?.take(60) ?: "Suporte", servidor = "direto")) else emptyList()) +
                    remotos
            }.distinctBy { it.id }.take(MAXIMO_CANAIS)
            if (canais.isEmpty()) return null
            val fab = o.optJSONObject("flutuante")
            return ConversaConfig(
                porta = (local?.optInt("porta", PORTA_PADRAO) ?: PORTA_PADRAO).takeIf { it in 1024..65535 } ?: PORTA_PADRAO,
                url = url.takeIf { servidor },
                token = token.takeIf { servidor },
                titulo = titulo,
                som = if (o.isNull("som")) true else o.optBoolean("som", true),
                vibrar = if (o.isNull("vibrar")) true else o.optBoolean("vibrar", true),
                canais = canais, tela = tela, aparencia = aparencia,
                origensPermitidas = local?.optJSONArray("origensPermitidas")?.let { a ->
                    (0 until a.length()).map { a.optString(it).trim().trimEnd('/') }.filter { it.isNotEmpty() }.distinct().take(10)
                }.orEmpty(),
                flutuante = de(fab, "modo")?.lowercase()?.takeIf { it == "opcional" || it == "obrigatorio" } ?: "sem",
                flutuanteInicial = fab?.optBoolean("inicial", false) ?: false,
                flutuanteTravado = fab?.optBoolean("travado", false) ?: false,
                flutuantePosicao = fab?.let { LeitorLista.parsePosicao(it.opt("posicao")) },
                portasAlternativas = LeitorLista.parsePortas(local?.optJSONArray("portasAlternativas")),
            )
        }
    }
}
