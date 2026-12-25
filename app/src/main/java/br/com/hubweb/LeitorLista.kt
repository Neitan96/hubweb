package br.com.hubweb

import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

/** Transforma o texto do JSON da lista em [Config]. Só leitura: não toca em rede, disco nem tela. */
object LeitorLista {
    /** Aceita `{"fundoUrl":"...","apps":[...]}` ou diretamente `[...]` (sem fundo). */
    fun parseConfig(text: String): Config {
        val t = text.trim().removePrefix("\uFEFF")
        val root = if (t.startsWith("[")) null else EstruturaLista.normalizar(JSONObject(t))
        // "motorPadrao" (raiz): motor de todos os apps que não definem "motor" ("webview" ou "gecko").
        // Padrões de teclado para os itens que não definem.
        val tecladoPadrao = root?.str("tecladoPadrao")?.trim()?.lowercase()?.takeIf { it in Teclado.MODOS } ?: Teclado.LIVRE
        val tecladoBotaoPadrao = root?.bool("tecladoBotaoPadrao", false) ?: false
        val tecladoBloqueioPadrao = root?.str("tecladoBloqueioPadrao")?.trim()?.lowercase()?.takeIf { it in Teclado.BLOQUEIOS } ?: Teclado.FECHAR
        val acessoPadrao = AcessibilidadeConfig.parse(root?.opt("acessibilidadePadrao"))
        val barraPadrao = root?.optJSONObject("barraPadrao")
        val atalhosPadrao = root?.opt("atalhosPadrao")
        val limitesPadrao = LimitesImpressao.parse(root?.optJSONObject("impressoras")?.opt("limites"))
        val imprimirPadrao = ImprimirItem.parse(root?.opt("imprimirPadrao"))
        val motorPadrao = when (root?.str("motorPadrao")?.trim()?.lowercase()) { "gecko" -> "gecko"; "auto" -> "auto"; else -> "webview" }
        val webviewMin = (root?.optInt("webviewMinimo", Motor.MINIMO_PADRAO) ?: Motor.MINIMO_PADRAO).coerceAtLeast(1)
        // "atualizacaoAutoPadrao" (raiz): atualização automática de todos os apps que não definem "atualizacaoAuto".
        val autoPadrao = AtualizacaoAutoConfig.parse(root?.opt("atualizacaoAutoPadrao"))
        val apps = parseApps(root?.let { it.optJSONArray("apps") ?: throw org.json.JSONException("falta a lista de sistemas (apps)") } ?: JSONArray(t), atalhosPadrao = atalhosPadrao, motorPadrao = motorPadrao, webviewMinimo = webviewMin, autoPadrao = autoPadrao, acessoPadrao = acessoPadrao, imprimirPadrao = imprimirPadrao, limitesPadrao = limitesPadrao, barraPadrao = barraPadrao, tecladoPadrao = tecladoPadrao, tecladoBotaoPadrao = tecladoBotaoPadrao, tecladoBloqueioPadrao = tecladoBloqueioPadrao)
        // Formato antigo: array "flutuantes" na raiz (itens só flutuantes). Ainda aceito.
        val legados = root?.optJSONArray("flutuantes")?.let { parseApps(it, legado = true, atalhosPadrao = atalhosPadrao, motorPadrao = motorPadrao, webviewMinimo = webviewMin, autoPadrao = autoPadrao, acessoPadrao = acessoPadrao, imprimirPadrao = imprimirPadrao, limitesPadrao = limitesPadrao, barraPadrao = barraPadrao, tecladoPadrao = tecladoPadrao, tecladoBotaoPadrao = tecladoBotaoPadrao, tecladoBloqueioPadrao = tecladoBloqueioPadrao) }.orEmpty()
        return finishConfig(root, (apps + legados).distinctBy { it.id }, ChavesConhecidas.desconhecidas(t))
    }

    /**
     * Itens de "apps". Cada um aparece no hub (`hub`, padrão true) e/ou como botão flutuante
     * (`flutuante`, padrão false); `flutuanteObrigatorio` trava o botão ligado.
     */
    private fun parseApps(
        arr: JSONArray, legado: Boolean = false, motorPadrao: String = "webview", webviewMinimo: Int = Motor.MINIMO_PADRAO,
        tecladoPadrao: String = Teclado.LIVRE, tecladoBotaoPadrao: Boolean = false, tecladoBloqueioPadrao: String = Teclado.FECHAR,
        autoPadrao: AtualizacaoAutoConfig = AtualizacaoAutoConfig(), acessoPadrao: AcessibilidadeConfig? = null,
        imprimirPadrao: ImprimirItem? = null, limitesPadrao: LimitesImpressao = LimitesImpressao(), barraPadrao: JSONObject? = null, atalhosPadrao: Any? = null,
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
            // "barra": {"visivel": true, "voltar": true, "atualizar": true, "inicio": true}, por cima de sistemas.barra
            val barra = Barra.juntar(o.optJSONObject("barra"), barraPadrao)
            val (copiaLivre, copiaParcial) = RegraCopia.parse(o.opt("permitirCopiarColar"))
            out += AppItem(
                nome = nome,
                urlInicial = url,
                urlPermitida = if (pacote != null) emptyList() else o.globs("urlPermitida").ifEmpty { listOf("$host/*") },
                icone = o.str("icone")?.takeIf { it.isNotBlank() },
                permitirCopiarColar = copiaLivre,
                copiaParcial = copiaParcial,
                permitirHttp = o.bool("permitirHttp", false),
                ordem = o.optInt("ordem", 0),
                grupo = o.str("grupo")?.trim()?.takeIf { it.isNotEmpty() },
                pasta = o.str("pasta")?.trim()?.take(40)?.takeIf { it.isNotEmpty() },
                requer = parseRequer(o.opt("requer")),
                teclado = o.str("teclado")?.trim()?.lowercase()?.takeIf { it in Teclado.MODOS } ?: tecladoPadrao,
                tecladoBotao = o.bool("tecladoBotao", tecladoBotaoPadrao),
                tecladoBloqueio = o.str("tecladoBloqueio")?.trim()?.lowercase()?.takeIf { it in Teclado.BLOQUEIOS } ?: tecladoBloqueioPadrao,
                acessibilidade = if (pacote != null) null else AcessibilidadeConfig.parse(o.opt("acessibilidade"), acessoPadrao),
                imprimir = if (pacote != null) null else ImprimirItem.parse(o.opt("imprimir"), imprimirPadrao),
                limitesImpressao = LimitesImpressao.parse(o.opt("imprimirLimites"), limitesPadrao),
                orientacao = orient,
                userAgent = o.str("userAgent")?.takeIf { it.isNotBlank() },
                zoom = o.optInt("zoom", 100).coerceIn(50, 300),
                permitirUpload = o.bool("permitirUpload", false),
                permitirDownload = o.bool("permitirDownload", false),
                permitirCamera = o.bool("permitirCamera", false),
                capturas = parseCapturas(o.opt("capturas"), o.opt("usuario")),
                barraVisivel = barra.bool("visivel", true),
                barraVoltar = barra.bool("voltar", true),
                barraAtualizar = barra.bool("atualizar", true),
                barraInicio = barra.bool("inicio", true),
                barraPrincipais = Barra.principais(barra),
                barraPosicao = if (Barra.embaixo(barra.opt("posicao")) == true) "baixo" else "topo",
                atalhos = if (pacote != null) null else AtalhosConfig.ler(o.opt("atalhos"), atalhosPadrao),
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
                pinSha256 = Senhas.normalizar(o.str("pinSha256"))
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
                cookies = if (pacote != null) emptyList() else Injecao.cookies(o.optJSONArray("cookies")),
                armazenamento = if (pacote != null) emptyList() else Injecao.armazenamento(o.optJSONArray("armazenamento")),
            )
        }
        return out.distinctBy { it.id }
    }

    /** Nome de pacote Android: partes separadas por ponto (ex.: com.android.chrome). */
    private val PACOTE = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+")

    /** "comandos": [{"id": "c1", "tipo": "limparDados", "sistema": "...", "url": "...", "alvo": "COLETOR-07"}]. */
    internal fun parseComandos(v: Any?): List<Comando> {
        val arr = v as? JSONArray ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = o.str("id")?.trim().orEmpty()
            if (id.isEmpty()) return@mapNotNull null
            Comando.parse(o, id.take(80))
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
            val comando = Comando.parse(o, id)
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

    internal fun parseHora(v: String?): Int? {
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
    internal fun parseHorarios(v: Any?): List<Horario> {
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
    /** `portasAlternativas`: até 10 portas, na ordem em que são tentadas; as fora da faixa são ignoradas. */
    internal fun parsePortas(a: JSONArray?): List<Int> =
        if (a == null) emptyList() else (0 until a.length()).map { a.optInt(it) }.filter { it in 1024..65535 }.distinct().take(10)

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
            repetirMinutos = o.optInt("repetirMinutos", padrao.repetirMinutos).coerceIn(0, 1440),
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
        val hex = Senhas.normalizar(root?.str("senhaSha256"))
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
            val fundo = t.optJSONObject("segundoPlano")?.takeIf { it.bool("ativo", true) }
            if (url.isEmpty()) null
            else TelemetriaConfig(
                url = url,
                frequenciaSegundos = t.optInt("frequenciaSegundos", 60).coerceIn(10, 86_400),
                token = t.str("token")?.trim()?.takeIf { it.isNotEmpty() },
                localizacao = t.bool("localizacao", true),
                excluir = t.optJSONArray("excluir")?.let { a -> (0 until a.length()).map { a.optString(it).trim() }.filter { it.isNotEmpty() }.toSet() }.orEmpty(),
                aposAtualizar = t.bool("aposAtualizar", true),
                ajustarRelogio = t.bool("ajustarRelogio", false),
                segundoPlano = fundo != null,
                // O Android não aceita menos de 15 minutos.
                segundoPlanoMinutos = fundo?.optInt("minutos", 60)?.let { if (it <= 0) 0 else it.coerceIn(15, 1_440) } ?: 0,
                resposta = RespostaConfig.ler(t.optJSONObject("resposta")),
                delta = t.str("modo")?.trim().equals(TelemetriaDelta.DELTA, true),
                completoMinutos = t.optInt("completoMinutos", 60).coerceIn(5, 1_440),
                compactar = t.bool("compactar", false),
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
                esperaMaximaSegundos = e.optInt("esperaMaximaSegundos", EventosConfig.ESPERA_MAXIMA).coerceIn(30, 3_600),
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
                gecko = RegraGecko.parse(a.optJSONObject("gecko")),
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
            chavesDesconhecidas,
            lentidao = LentidaoConfig.parse(root?.optJSONObject("lentidao")),
            impressoras = ImpressoraConfig.parse(root?.optJSONObject("impressoras")),
            cobertura = CoberturaConfig.parse(root?.optJSONObject("cobertura")),
            prepararGecko = root?.opt("prepararGecko") as? Boolean,
            descarregarGecko = GeckoParadoConfig.parse(root?.opt("descarregarGecko")),
            autoteste = AutotesteConfig.parse(root?.opt("autoteste")),
            gerencia = GerenciaConfig.parse(root?.optJSONObject("gerencia")),
            gerenciaNaLista = root?.optJSONObject("gerencia") != null,
            webhooks = WebhookConfig.parse(root?.optJSONArray("webhooks")),
            grupo = root?.str("grupoDispositivo")?.trim()?.take(60)?.takeIf { it.isNotEmpty() },
            etiquetas = root?.optJSONArray("etiquetasDispositivo")?.let { a -> (0 until a.length()).map { a.optString(it).trim().take(60) }.filter { it.isNotEmpty() }.distinct().take(20) }.orEmpty(),
            leitorIntent = LeitorIntentConfig.parse(root?.optJSONObject("leitor")),
            downloads = DownloadsConfig.parse(root?.optJSONObject("downloads")),
        )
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
