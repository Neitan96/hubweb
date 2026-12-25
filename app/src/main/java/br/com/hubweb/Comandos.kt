package br.com.hubweb

import org.json.JSONArray
import org.json.JSONObject

/**
 * Um comando para o aparelho, vindo da lista (`automacao.comandos`, uma vez por [id]), de uma rotina ou da gerência na rede.
 * [tipo] é um de [TIPOS]; [alvo] (opcional) restringe a um aparelho (nome, id ou serial), a um grupo (`grupo:nome`) ou a uma
 * etiqueta (`etiqueta:nome`).
 */
class Comando(
    val id: String, val tipo: String, val sistema: String?, val url: String?, val alvo: String?,
    val variavel: String = "", val valor: String = "", val manter: Boolean = false,
    val envio: String = CapturaConfig.LOCAL, val envioSegundos: Int = 300,
    /** Texto de `mensagem`, `digitar` e `bloquearTela`. */
    val texto: String = "",
    val titulo: String = "",
    /** Duração de `localizar`, ou de quanto em quanto tempo a `mensagem` fecha sozinha (0 = só com o botão). */
    val segundos: Int = 0,
    /** Tecla depois de `digitar`: "enter", "tab" ou "" (nenhuma). */
    val sufixo: String = "",
    /** Volume ou brilho, de 0 a 100. */
    val nivel: Int? = null,
    /** Canal do chat (`apagarConversa`); vazio = todos. */
    val canal: String = "",
    /** O que `localizar` usa, e se põe o volume do alarme no máximo enquanto toca. */
    val sinais: Set<Sinal> = Sinal.PADRAO,
    val volumeMaximo: Boolean = false,
    /** `notificar`: pop-up em vez de faixa, o toque, os botões e o campo de resposta (só no pop-up). */
    val popup: Boolean = false,
    val som: Boolean = false,
    val botoes: List<String> = emptyList(),
    val pedirTexto: Boolean = false,
    /** O que `imprimir` manda à impressora. */
    val trabalho: Trabalho? = null,
) {
    companion object {
        /** Tipo -> o que precisa vir junto. */
        val TIPOS: Map<String, List<String>> = linkedMapOf(
            "voltarAoHub" to emptyList(), "abrirSistema" to listOf("sistema"), "recarregarPagina" to emptyList(), "navegar" to listOf("url"),
            "limparDados" to emptyList(), "limparSistema" to listOf("sistema"), "limparCache" to emptyList(), "encerrarSessao" to emptyList(),
            "definirVariavel" to listOf("variavel"), "resetarFlutuantes" to emptyList(), "atualizarApp" to emptyList(), "reiniciarApp" to emptyList(),
            "recarregarLista" to emptyList(), "enviarTelemetria" to emptyList(), "mensagem" to listOf("texto"), "notificar" to listOf("texto"), "localizar" to emptyList(), "pararLocalizar" to emptyList(),
            "digitar" to listOf("texto"), "bloquearTela" to emptyList(), "desbloquearTela" to emptyList(),
            "instalarGecko" to emptyList(), "removerGecko" to emptyList(),
            "fecharSistema" to listOf("sistema"), "testarConexao" to emptyList(), "autoteste" to emptyList(), "desativarSistemas" to emptyList(), "reativarSistemas" to emptyList(),
            "ajustarVolume" to listOf("nivel"), "ajustarBrilho" to emptyList(), "tocarAudio" to listOf("url"), "falarTexto" to listOf("texto"), "imprimir" to emptyList(),
            "apagarConversa" to emptyList(), "apagarVariaveis" to emptyList(), "apagarBaixados" to emptyList(),
            "consultarNotificacoes" to emptyList(), "fecharAvisos" to emptyList(), "liberarConfiguracoes" to emptyList(),
            "voltarConfiguracao" to emptyList(), "usarServidor" to emptyList(), "usarLocal" to emptyList(), "reiniciarAparelho" to emptyList(),
        )

        /** Mexem na configuração ou nas travas de senha: pela gerência, só com o perfil administrador. */
        val SO_ADMINISTRADOR = setOf("liberarConfiguracoes", "voltarConfiguracao", "usarServidor", "usarLocal")

        /** null = tipo desconhecido ou falta algum dado. */
        fun parse(o: JSONObject, id: String): Comando? {
            fun str(k: String) = if (o.isNull(k)) "" else o.optString(k).trim()
            val tipo = TIPOS.keys.firstOrNull { it.equals(str("tipo"), true) } ?: return null
            if (tipo == "definirVariavel" && !o.has("valor")) return null
            val trabalho = if (tipo == "imprimir") Trabalho.ler(o, daPagina = false) ?: return null else null
            val url = str("url").takeIf { it.startsWith("https://", true) || it.startsWith("http://", true) }
            if (TIPOS.getValue(tipo).any { if (it == "url") url == null else it != "variavel" && str(it).isEmpty() }) {
                // `abrirSistema` sem sistema sempre foi aceito e responde "não encontrado"; os novos são recusados na leitura.
                if (tipo != "abrirSistema") return null
            }
            val envio = str("envio").lowercase()
            fun sim(k: String) = !o.isNull(k) && o.optBoolean(k, false)
            val botoes = (o.optJSONArray("botoes")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: str("botoes").split(','))
                .map { it.trim().take(40) }.filter { it.isNotEmpty() }.distinct().take(4)
            return Comando(
                id, tipo, str("sistema").ifEmpty { null }, url, str("alvo").ifEmpty { null },
                variavel = str("variavel"),
                valor = if (o.isNull("valor")) "" else o.get("valor").toString(),
                manter = !o.isNull("manter") && o.optBoolean("manter", false),
                envio = envio.takeIf { it == CapturaConfig.IMEDIATO || it == CapturaConfig.PERIODICO } ?: CapturaConfig.LOCAL,
                envioSegundos = o.optInt("envioSegundos", 300).coerceIn(30, 86_400),
                texto = (if (o.isNull("texto")) "" else o.optString("texto")).take(if (tipo == "digitar") 10_000 else 1_000),
                titulo = str("titulo").take(80),
                segundos = o.optInt("segundos", 0).coerceIn(0, 3_600),
                sufixo = str("sufixo").lowercase().takeIf { it == "enter" || it == "tab" } ?: "",
                nivel = str("nivel").toDoubleOrNull()?.toInt()?.coerceIn(0, 100),
                canal = str("canal"),
                sinais = Sinal.ler(o), volumeMaximo = sim("volumeMaximo"),
                // Botões e resposta só cabem no pop-up.
                popup = str("formato").equals("popup", true) || botoes.isNotEmpty() || sim("pedirTexto"),
                som = sim("som"), botoes = botoes, pedirTexto = sim("pedirTexto"), trabalho = trabalho,
            )
        }

        /** O [alvo] escolhe um aparelho com estes nomes, este grupo e estas etiquetas? */
        fun alcanca(alvo: String?, nomes: Collection<String>, grupo: String?, etiquetas: Collection<String>): Boolean {
            val a = alvo?.trim().orEmpty()
            return when {
                a.isEmpty() -> true
                a.startsWith("grupo:", true) -> grupo != null && a.substringAfter(':').trim().equals(grupo, true)
                a.startsWith("etiqueta:", true) -> a.substringAfter(':').trim().let { e -> etiquetas.any { it.equals(e, true) } }
                else -> nomes.any { it.isNotEmpty() && it.equals(a, true) }
            }
        }
    }
}

/** O que os comandos pedem à tela principal. Os que devolvem texto dizem o resultado ("ok" ou o motivo). */
interface AcoesComando {
    fun voltarAoHub()
    fun abrirSistema(nome: String?, url: String?): String
    /** [url] null = só recarrega. */
    fun recarregarPagina(url: String?): String
    fun limparDados()
    fun limparSistema(nome: String?): String
    fun limparCache()
    fun encerrarSessao(): String
    fun definirVariavel(c: Comando): String
    fun resetarFlutuantes()
    fun atualizarApp(): String
    /** [aoFim] recebe o resultado quando o download termina. */
    fun instalarGecko(aoFim: (String) -> Unit): String
    fun removerGecko(): String
    fun fecharSistema(nome: String?): String
    fun desativarSistemas(mensagem: String?): String
    fun tocarAudio(url: String, aoFim: (String) -> Unit): String
    fun imprimir(t: Trabalho, aoFim: (String) -> Unit)
    fun apagarConversa(canal: String): String
    fun apagarVariaveis(): String
    fun notificar(c: Comando, aoFim: (String) -> Unit): String
    fun consultarNotificacoes(aoFim: (String) -> Unit): String
    fun fecharAvisos(): String
    fun liberarConfiguracoes(): String
    fun usarServidor(aoFim: (String) -> Unit): String
    val aparelho: ComandosAparelho
    fun reiniciarApp()
    /** Busca a lista e as dicas no servidor; [aoFim] recebe o resultado quando a busca termina. */
    fun recarregarLista(aoFim: (String) -> Unit): String
    fun enviarTelemetria()
    fun digitar(texto: String, sufixo: String): String
    /** O comando vale para este aparelho? */
    fun ehMeu(c: Comando): Boolean
    /** Há quanto tempo ninguém toca no aparelho. */
    fun ociosoMs(): Long
}

/**
 * Executa os comandos da lista, das rotinas e da gerência, sempre na thread principal, e registra o resultado no histórico
 * e como evento `comando`.
 */
class Comandos(
    private val prefs: Prefs,
    private val repo: ConfigRepo,
    private val telemetry: Telemetry,
    private val rotinasEstado: RotinasEstado,
    private val avisos: AvisosTela,
    private val acoes: AcoesComando,
) {
    /** Comandos da gerência: resultado por id e os agendados. */
    val registro = RegistroComandos({ prefs.gerenciaComandos }, { prefs.gerenciaComandos = it })

    /** Quanto falta para o `localizar` parar sozinho; 0 = não está chamando. */
    fun chamandoSegundos() = ((avisos.localizando - System.currentTimeMillis() + 999) / 1000).coerceAtLeast(0)

    /** O comando vale para este aparelho? */
    fun meu(c: Comando) = acoes.ehMeu(c)

    fun executar(c: Comando): String = runCatching {
        when (c.tipo) {
            "voltarAoHub" -> { acoes.voltarAoHub(); OK }
            "abrirSistema" -> acoes.abrirSistema(c.sistema, c.url)
            "recarregarPagina" -> acoes.recarregarPagina(null)
            "navegar" -> acoes.recarregarPagina(c.url)
            "limparDados" -> { acoes.limparDados(); OK }
            "limparSistema" -> acoes.limparSistema(c.sistema)
            "limparCache" -> { acoes.limparCache(); OK }
            "encerrarSessao" -> acoes.encerrarSessao()
            "definirVariavel" -> acoes.definirVariavel(c)
            "resetarFlutuantes" -> { acoes.resetarFlutuantes(); OK }
            "atualizarApp" -> acoes.atualizarApp()
            "instalarGecko" -> acoes.instalarGecko { fim -> concluir(c, fim) }
            "removerGecko" -> acoes.removerGecko()
            "reiniciarApp" -> { acoes.reiniciarApp(); OK }
            "recarregarLista" -> acoes.recarregarLista { fim -> concluir(c, fim) }
            "enviarTelemetria" -> { acoes.enviarTelemetria(); OK }
            "digitar" -> acoes.digitar(c.texto, c.sufixo)
            "mensagem" -> { avisos.mostrar(c) { fim -> concluir(c, fim) }; LEITURA }
            "notificar" -> acoes.notificar(c) { fim -> concluir(c, fim) }
            "localizar" -> acoes.aparelho.localizar(c, avisos)
            "pararLocalizar" -> if (avisos.localizando > System.currentTimeMillis()) { avisos.pararDeLocalizar(); OK } else "não estava chamando"
            "bloquearTela" -> { avisos.bloquear(c.texto.ifEmpty { "Aparelho bloqueado pela administração." }); prefs.telaBloqueada = avisos.bloqueio.orEmpty(); OK }
            "desbloquearTela" -> { avisos.bloquear(null); prefs.telaBloqueada = ""; OK }
            "fecharSistema" -> acoes.fecharSistema(c.sistema)
            "testarConexao" -> acoes.aparelho.testarConexao { fim -> concluir(c, fim) }
            "autoteste" -> acoes.aparelho.autoteste { r ->
                if (repo.autoteste?.evento == true) telemetry.sendEvent("autoteste", "", "", c.id, null, null, null, Autoteste.json(r))
                concluir(c, Autoteste.resumo(r))
            }
            "desativarSistemas" -> acoes.desativarSistemas(c.texto.trim().ifEmpty { "Sistemas desativados pela administração." })
            "reativarSistemas" -> acoes.desativarSistemas(null)
            "ajustarVolume" -> acoes.aparelho.volume(c.nivel)
            "ajustarBrilho" -> acoes.aparelho.brilho(c.nivel)
            "tocarAudio" -> acoes.tocarAudio(c.url.orEmpty()) { fim -> concluir(c, fim) }
            "falarTexto" -> acoes.aparelho.falar(c.texto) { fim -> concluir(c, fim) }
            "imprimir" -> { acoes.imprimir(c.trabalho!!) { fim -> concluir(c, fim) }; Impressao.IMPRIMINDO }
            "apagarConversa" -> acoes.apagarConversa(c.canal)
            "apagarVariaveis" -> acoes.apagarVariaveis()
            "apagarBaixados" -> acoes.aparelho.apagarBaixados()
            "consultarNotificacoes" -> acoes.consultarNotificacoes { fim -> concluir(c, fim) }
            "fecharAvisos" -> acoes.fecharAvisos()
            "liberarConfiguracoes" -> acoes.liberarConfiguracoes()
            "voltarConfiguracao" -> repo.voltarConfiguracao()
            "usarServidor" -> acoes.usarServidor { fim -> concluir(c, fim) }
            "usarLocal" -> repo.usarLocal()
            "reiniciarAparelho" -> acoes.aparelho.reiniciarAparelho()
            else -> "tipo desconhecido"
        }
    }.getOrElse { "erro: ${it.message ?: it.javaClass.simpleName}" }

    private fun anotar(c: Comando, origem: String, resultado: String, agendadoPara: Long? = null) {
        AppLog.historico("$origem ${c.id} · ${c.tipo}" + (if (c.sistema != null) " · ${c.sistema}" else "") + " → $resultado")
        telemetry.sendEvent(
            "comando", c.sistema.orEmpty(), "", c.id, null,
            JSONObject().put("categoria", origem).put("tipo", c.tipo).put("resultado", resultado)
                .apply { if (agendadoPara != null) put("agendadoPara", DeviceStats.iso(agendadoPara)) },
        )
    }

    /** O fim de um comando que demora: a mensagem foi lida, ou o Gecko terminou de baixar. */
    private fun concluir(c: Comando, fim: String) {
        registro.resultado(c.id, fim, Relogio.agora())
        anotar(c, "comando", fim)
    }

    /**
     * Comandos da lista (`automacao.comandos`): cada `id` roda uma vez neste aparelho (a lista pode continuar com ele) e o
     * resultado volta como evento `comando`.
     */
    fun daLista() {
        val feitos = prefs.comandosFeitos.lines().filter { it.isNotBlank() }.toMutableList()
        val pelaTelemetria = prefs.telemetriaComandosFeitos.lines()
        var mudou = false
        for (c in repo.comandos) {
            if (c.id in feitos || c.id in pelaTelemetria || !acoes.ehMeu(c)) continue
            feitos += c.id
            mudou = true
            val resultado = executar(c)
            prefs.comandoUltimo = JSONObject().put("id", c.id).put("tipo", c.tipo)
                .put("em", DeviceStats.iso(Relogio.agora())).put("resultado", resultado).toString()
            anotar(c, "comando", resultado)
        }
        if (mudou) prefs.comandosFeitos = feitos.takeLast(200).joinToString("\n")
    }

    private val recusados = HashSet<String>()

    /**
     * Comandos que vieram na resposta da telemetria (`telemetria.resposta.comandos`): como os da lista, cada `id` roda uma vez.
     * O que a lista não permite volta como evento, uma vez por abertura do app, e pode rodar depois se ela passar a permitir.
     */
    fun daTelemetria(lista: List<Comando>, permite: (String) -> Boolean) {
        val daLista = prefs.comandosFeitos.lines()
        for (c in lista) {
            val feitos = prefs.telemetriaComandosFeitos.lines().filter { it.isNotBlank() }
            if (c.id in feitos || c.id in daLista || !acoes.ehMeu(c)) continue
            if (!permite(c.tipo)) {
                if (recusados.add(c.id)) anotar(c, "comando", "recusado: a lista não permite (telemetria.resposta.comandos)")
                continue
            }
            prefs.telemetriaComandosFeitos = (feitos + c.id).takeLast(200).joinToString("\n") // antes: ele pode reiniciar o app
            val resultado = executar(c)
            prefs.comandoUltimo = JSONObject().put("id", c.id).put("tipo", c.tipo)
                .put("em", DeviceStats.iso(Relogio.agora())).put("resultado", resultado).toString()
            anotar(c, "comando", resultado)
        }
    }

    /** As rotinas em vigor: as da lista e as criadas pela gerência neste aparelho (que não repetem um `id` da lista). */
    fun rotinas(): List<Rotina> = repo.rotinas + locais().filter { l -> repo.rotinas.none { it.id == l.id } }

    private var locaisTexto = ""
    private var locaisLidas: List<Rotina> = emptyList()

    private fun locais(): List<Rotina> {
        val t = prefs.gerenciaRotinas
        if (t != locaisTexto) {
            locaisTexto = t
            locaisLidas = runCatching { LeitorLista.parseRotinas(JSONArray(t)) }.getOrDefault(emptyList())
        }
        return locaisLidas
    }

    /**
     * Rotinas programadas: executa os comandos cujo horário chegou (todo dia, data fixa ou intervalo). Cada execução volta como
     * evento `comando` com `categoria: "rotina"`. Só roda com o app aberto; a `tolerarMinutos` de cada rotina cobre o tempo
     * em que ele esteve fechado ou o aparelho em uso.
     */
    fun daRotina() {
        agendados()
        val todas = rotinas()
        if (todas.isEmpty()) return
        val agora = Relogio.agora()
        rotinasEstado.podar(todas.map { it.id }.toSet())
        for (r in todas) {
            if (!acoes.ehMeu(r.comando)) continue
            val e = rotinasEstado.estado(r.id, agora)
            val quando = Agenda.devida(r, agora, e.vista, e.ultima) ?: continue
            if (r.somenteOcioso && acoes.ociosoMs() < r.ociosoSegundos * 1000L) continue // espera o aparelho ficar parado
            val resultado = executar(r.comando)
            if (resultado == EM_USO) continue // tenta de novo no próximo tick, dentro da tolerância
            rotinasEstado.executou(r.id, quando, agora)
            prefs.rotinaUltima = JSONObject().put("id", r.id).put("tipo", r.comando.tipo).put("em", DeviceStats.iso(agora))
                .put("agendadoPara", DeviceStats.iso(quando)).put("resultado", resultado).toString()
            anotar(r.comando, "rotina", resultado, quando)
        }
    }

    // ------------------------------------------------------------ gerência

    /** Um comando da gerência. [em] > 0 agenda. Repetir um `id` devolve o que já se sabe dele, sem executar de novo. */
    fun daGerencia(o: JSONObject, em: Long): JSONObject {
        val id = o.optString("id").trim().take(80).ifEmpty { java.util.UUID.randomUUID().toString() }
        registro.de(id)?.let { return it.put("repetido", true) }
        val c = Comando.parse(o, id) ?: return JSONObject().put("id", id).put("estado", "recusado").put("resultado", "tipo desconhecido ou falta algum dado")
        val agora = Relogio.agora()
        if (!acoes.ehMeu(c)) return JSONObject().put("id", id).put("tipo", c.tipo).put("estado", "ignorado").put("resultado", "não é o alvo")
        if (em > agora) return registro.agendar(id, c.tipo, JSONObject(o.toString()).put("id", id), em, agora)
        registro.novo(id, c.tipo, agora)
        val resultado = executar(c)
        anotar(c, "comando", resultado)
        return registro.resultado(id, resultado, Relogio.agora()) ?: JSONObject().put("id", id).put("resultado", resultado)
    }

    private fun agendados() {
        val agora = Relogio.agora()
        for (a in registro.vencidos(agora)) {
            val c = Comando.parse(a.comando, a.id)
            val r = if (c == null) "tipo desconhecido" else if (agora - a.em > TOLERANCIA_MS) "perdeu a hora: o app não estava aberto" else executar(c)
            registro.resultado(a.id, r, agora)
            if (c != null) anotar(c, "comando", r, a.em)
        }
    }

    companion object {
        const val OK = "ok"
        const val EM_USO = "aparelho em uso"
        private const val LEITURA = "aguardando leitura"
        /** Resultados que ainda vão mudar. */
        val EM_ANDAMENTO = setOf(
            LEITURA, Impressao.IMPRIMINDO, GeckoPacote.BAIXANDO, ConfigRepo.BUSCANDO, ComandosAparelho.TESTANDO, ComandosAparelho.FALANDO, Notificacoes.CARREGANDO, Notificacoes.CONSULTANDO, Notificacoes.NA_FILA,
        )
        private const val TOLERANCIA_MS = 60 * 60_000L
    }
}

/**
 * Os últimos comandos da gerência, por id, e os que esperam a hora. Sobrevive ao app fechar: repetir um id não executa de novo.
 * Só guarda o tipo e o resultado, nunca o texto digitado nem o valor de uma variável (menos o do agendado, até ele rodar).
 */
class RegistroComandos(ler: () -> String, private val gravar: (String) -> Unit) {
    class Agendado(val id: String, val em: Long, val comando: JSONObject)

    private val itens = LinkedHashMap<String, JSONObject>()

    init {
        runCatching { JSONArray(ler()).objetos().forEach { itens[it.getString("id")] = it } }
    }

    private fun salvar() {
        while (itens.size > MAXIMO) {
            val fora = itens.entries.firstOrNull { it.value.optString("estado") != AGENDADO } ?: break
            itens.remove(fora.key)
        }
        gravar(JSONArray(itens.values.toList()).toString())
    }

    private fun publico(o: JSONObject) = JSONObject(o.toString()).apply { remove("comando") }

    @Synchronized
    fun de(id: String): JSONObject? = itens[id]?.let(::publico)

    /** Do mais novo ao mais antigo. */
    @Synchronized
    fun todos(): List<JSONObject> = itens.values.map(::publico).reversed()

    @Synchronized
    fun novo(id: String, tipo: String, agora: Long) {
        itens[id] = JSONObject().put("id", id).put("tipo", tipo).put("estado", "executando").put("pedidoEm", DeviceStats.iso(agora))
        salvar()
    }

    @Synchronized
    fun agendar(id: String, tipo: String, comando: JSONObject, em: Long, agora: Long): JSONObject {
        if (itens.values.count { it.optString("estado") == AGENDADO } >= MAXIMO_AGENDADOS) {
            return JSONObject().put("id", id).put("estado", "recusado").put("resultado", "há comandos agendados demais")
        }
        val o = JSONObject().put("id", id).put("tipo", tipo).put("estado", AGENDADO).put("pedidoEm", DeviceStats.iso(agora))
            .put("em", DeviceStats.iso(em)).put("emMs", em).put("comando", comando)
        itens[id] = o
        salvar()
        return publico(o)
    }

    @Synchronized
    fun resultado(id: String, resultado: String, agora: Long): JSONObject? {
        val o = itens[id] ?: return null
        o.remove("comando")
        o.put("estado", if (resultado in Comandos.EM_ANDAMENTO) "aguardando" else "concluido").put("resultado", resultado).put("concluidoEm", DeviceStats.iso(agora))
        salvar()
        return publico(o)
    }

    @Synchronized
    fun vencidos(agora: Long): List<Agendado> = itens.values
        .filter { it.optString("estado") == AGENDADO && it.optLong("emMs") <= agora }
        .map { Agendado(it.getString("id"), it.optLong("emMs"), it.optJSONObject("comando") ?: JSONObject()) }

    /** Cancela um agendado; false se ele não existe ou já rodou. */
    @Synchronized
    fun cancelar(id: String): Boolean {
        if (itens[id]?.optString("estado") != AGENDADO) return false
        itens.remove(id)
        salvar()
        return true
    }

    private companion object {
        const val AGENDADO = "agendado"
        const val MAXIMO = 200
        const val MAXIMO_AGENDADOS = 50
    }
}
