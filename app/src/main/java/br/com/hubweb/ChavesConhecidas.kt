package br.com.hubweb

import org.json.JSONArray
import org.json.JSONObject

/**
 * As chaves que o app lê, por bloco. Uma chave fora daqui é ignorada pelo leitor, quase sempre por erro de digitação:
 * [desconhecidas] as aponta para aparecerem nas Configurações. Ao criar ou renomear uma chave, atualize esta lista
 * (`tools/validar-chaves.ps1` a lê daqui e confere os exemplos e a documentação).
 */
object ChavesConhecidas {
    // BLOCOS-INICIO
    private val BLOCOS: Map<String, String> = mapOf(
        "raiz" to "configuracao servidor aparelho seguranca sistemas aparencia autenticacao notificacoes atualizacao automacao monitoramento variaveis conversa apps",
        "configuracao" to "versao novaUrl novoToken",
        "conversa" to "ativo redeLocal servidor titulo respostasRapidas chamados som vibrar flutuante",
        "conversa.flutuante" to "modo inicial travado posicao",
        "conversa.redeLocal" to "porta senhaSha256 variaveis origensPermitidas",
        "conversa.servidor" to "url token",
        "servidor" to "url token",
        "aparelho" to "nome desativacao remocao",
        "desativacao" to "ativo mensagem semConexaoHoras",
        "remocao" to "ativo serial",
        "seguranca" to "telaConfiguracoes kiosk pinSistemas redes cerca integridade bloquearCaptura",
        "seguranca.telaConfiguracoes" to "senhaSha256 tentativasMaximas bloqueioMinutos trancarAposMinutos exigirSenha codigoSha256",
        "seguranca.pinSistemas" to "tentativasMaximas bloqueioMinutos",
        "seguranca.redes" to "permitidas acao tolerarSegundos dadosMoveis ethernet semRede semLeitura",
        "redes.permitidas[]" to "ssid bssid",
        "seguranca.cerca" to "locais acao tolerarSegundos semLocalizacao idadeMaximaMinutos",
        "cerca.locais[]" to "nome latitude longitude raioMetros",
        "seguranca.integridade" to "acao verificar assinaturaSha256",
        "sistemas" to "teclado tecladoBotao motor webviewMinimo atualizacaoAuto abrirAoEntrar abertos inatividadeMinutos",
        "sistemasAbertos[]" to "ramMinimaMb quantidade",
        "abrirAoEntrar" to "sistema url quando",
        "atualizacaoAuto" to "ativo minutos somenteOcioso ociosoSegundos paginaInicial naoSeEditando segundoPlano usuarioPode opcoesMinutos titulo rotulo textoOpcao textoFechar",
        "aparencia" to "nome fundoUrl rodape logoUrl logoAltura ocultarAtualizar ocultarConfiguracoes ocultarUltimaAtualizacao ocultarAvisoSemConexao toquesSecreto colunas calculadora dicas paginas",
        "aparencia.paginas" to "itens mostrarIndicador",
        "dicas" to "url token",
        "calculadora" to "habilitada obrigatoria inicial travada posicao",
        "posicao" to "x y",
        "autenticacao" to "app sistemas url token codigos semRede sessaoMinutos inatividadeMinutos tentativasMaximas bloqueioMinutos mensagem titulo rotulo textoEntrar botaoCamera textoCamera teclado mostrarNome permitirSair textoSair lembrar lembrarRevalidar pedirSenha rotuloSenha variaveis",
        "codigos[]" to "codigo nome senhaSha256",
        "notificacoes" to "url token frequenciaSegundos ativo audioCacheMb",
        "atualizacao" to "sistemas dicas app",
        "atualizacao.sistemas" to "intervaloMinimoSegundos quando espalharSegundos ativo segundoPlanoHoras somenteConfiguracoes botaoNoHub",
        "atualizacao.dicas" to "intervaloMinimoSegundos quando espalharSegundos ativo somenteConfiguracoes",
        "atualizacao.app" to "intervaloMinimoSegundos quando espalharSegundos ativo somenteConfiguracoes rollout versaoMaxima versaoMinima gecko",
        "rollout" to "percentual apartirDe somente",
        "automacao" to "comandos rotinas",
        "comandos[]" to "id tipo sistema url alvo variavel valor manter envio envioSegundos",
        "rotinas[]" to "id tipo sistema url alvo ativo diario dias em cadaMinutos aoIniciar de ate horarios tolerarMinutos somenteOcioso ociosoSegundos",
        "monitoramento" to "telemetria eventos uso alertas",
        "monitoramento.alertas" to "bateriaPercentual armazenamentoMb desvioRelogioMinutos",
        "telemetria" to "url frequenciaSegundos token localizacao excluir",
        "eventos" to "url token ativo erros flutuantes",
        "registroUso" to "ativo url token batimentoSegundos envioSegundos ociosoSegundos movimento paradoSegundos retencaoDias hub",
        "apps[]" to "teclado tecladoBotao capturas requer uso pasta sessao nome urlInicial urlPermitida icone userAgent permitirCopiarColar permitirHttp ordem grupo horarios permitirLimparCache bloquearCaptura pagina pacote avisoNaoInstalado medirTempo lembrarColaborador atualizacaoAuto autenticar pin pinSha256 pinValidadeMinutos orientacao zoom permitirCamera permitirUpload permitirDownload leitorCamera leitorSufixo barra hub flutuante flutuanteObrigatorio flutuanteInicial flutuanteTravado flutuantePosicao recarregarAoMudar motor",
        "horarios" to "de ate dias horaInicio horaFim",
        "barra" to "visivel voltar atualizar inicio",
        "requer[]" to "variavel mensagem",
        "usuario" to "variavel envioSegundos manter pagina observar todos separador tipo envio limparNoTimeout crachaObrigatorio regex url metodo campo claim seletor atributo nome armazenamento expressao cabecalho intervaloSegundos repetir iframes sucesso logout",
        "usuario.sucesso" to "tipo regex seletor url campo valor erro contem naoContem status espera",
        "usuario.logout" to "tipo regex seletor",
        // exemplo-dicas.json (arquivo separado; aqui só para o validador)
        "dicas.raiz" to "configuracoes dicas",
        "dicas.config" to "habilitado mostrarEm ordem titulo atrasoMs duracaoMinimaMs trocarACadaSegundos corFundo corTexto hubCorFundo hubCorTexto",
        "dicas.item" to "id titulo texto sistemas peso ativa",
    )
    // BLOCOS-FIM

    /** Nomes do formato antigo, que continuam aceitos. */
    private val LEGADO: Map<String, String> = mapOf(
        "raiz" to "versao novaConfigUrl novoToken nomeDispositivo desativacao remocao desativado mensagemDesativado remover removerSerial desativarSemListaHoras modoKiosk senha senhaSha256 motorPadrao tecladoPadrao tecladoBotaoPadrao webviewMinimo atualizacaoAutoPadrao abrirAoEntrar sistemasAbertos timeoutInatividadeMinutos calculadora calculadoraInicial dicas fundoUrl rodape comandos rotinas telemetria eventos uso alertas alertas_servidor flutuantes",
        "seguranca" to "configuracoes pin adulterado bloquearCapturaTela relogio",
        "seguranca.telaConfiguracoes" to "exigirSenha",
        "aparencia" to "itensPorPagina indicadorPaginas ocultarAvisoLista",
        "apps[]" to "usuario obrigatorio",
        "barra" to "posicao",
    )

    /** "bloco|chave" -> bloco do valor (objeto, ou cada item da lista). Sem entrada, o valor não é conferido. */
    private val FILHOS: Map<String, String> = mapOf(
        "raiz|configuracao" to "configuracao", "raiz|servidor" to "servidor", "raiz|aparelho" to "aparelho",
        "raiz|seguranca" to "seguranca", "raiz|sistemas" to "sistemas", "raiz|aparencia" to "aparencia",
        "raiz|autenticacao" to "autenticacao", "raiz|notificacoes" to "notificacoes", "raiz|atualizacao" to "atualizacao",
        "raiz|automacao" to "automacao", "raiz|monitoramento" to "monitoramento", "raiz|conversa" to "conversa",
        "raiz|apps" to "apps[]", "raiz|flutuantes" to "apps[]", "raiz|telemetria" to "telemetria", "raiz|eventos" to "eventos",
        "raiz|calculadora" to "calculadora", "raiz|desativacao" to "desativacao", "raiz|remocao" to "remocao",
        "raiz|comandos" to "comandos[]", "raiz|rotinas" to "rotinas[]", "raiz|uso" to "registroUso",
        "conversa|redeLocal" to "conversa.redeLocal", "conversa|flutuante" to "conversa.flutuante", "conversa.flutuante|posicao" to "posicao", "conversa|servidor" to "conversa.servidor",
        "aparelho|desativacao" to "desativacao", "aparelho|remocao" to "remocao",
        "seguranca|telaConfiguracoes" to "seguranca.telaConfiguracoes", "seguranca|pinSistemas" to "seguranca.pinSistemas",
        "seguranca|redes" to "seguranca.redes", "seguranca.redes|permitidas" to "redes.permitidas[]",
        "seguranca|cerca" to "seguranca.cerca", "seguranca.cerca|locais" to "cerca.locais[]",
        "seguranca|integridade" to "seguranca.integridade",
        "sistemas|atualizacaoAuto" to "atualizacaoAuto", "sistemas|abrirAoEntrar" to "abrirAoEntrar", "sistemas|abertos" to "sistemasAbertos[]",
        "aparencia|dicas" to "dicas", "aparencia|calculadora" to "calculadora", "aparencia|paginas" to "aparencia.paginas",
        "calculadora|posicao" to "posicao",
        "autenticacao|codigos" to "codigos[]",
        "atualizacao|sistemas" to "atualizacao.sistemas", "atualizacao|dicas" to "atualizacao.dicas", "atualizacao|app" to "atualizacao.app",
        "atualizacao.app|rollout" to "rollout",
        "automacao|comandos" to "comandos[]", "automacao|rotinas" to "rotinas[]",
        "rotinas[]|horarios" to "horarios",
        "monitoramento|telemetria" to "telemetria", "monitoramento|eventos" to "eventos", "monitoramento|uso" to "registroUso",
        "monitoramento|alertas" to "monitoramento.alertas",
        "apps[]|uso" to "registroUso", "apps[]|atualizacaoAuto" to "atualizacaoAuto", "apps[]|horarios" to "horarios",
        "apps[]|barra" to "barra", "apps[]|flutuantePosicao" to "posicao", "apps[]|capturas" to "usuario",
        "apps[]|usuario" to "usuario", "apps[]|requer" to "requer[]",
        "usuario|sucesso" to "usuario.sucesso", "usuario|logout" to "usuario.logout",
    )

    private const val MAXIMO = 30

    private val conhecidas: Map<String, Set<String>> by lazy {
        BLOCOS.mapValues { (bloco, chaves) -> (chaves + " " + LEGADO[bloco].orEmpty()).split(' ').filter { it.isNotEmpty() }.toSet() }
    }

    /** Onde estão as chaves que o app ignora, como "apps[2].permitirUplod". Texto que não é JSON devolve vazio. */
    fun desconhecidas(texto: String): List<String> {
        val t = texto.trim().removePrefix("﻿")
        val achadas = ArrayList<String>()

        fun visitar(valor: Any?, bloco: String, caminho: String) {
            if (achadas.size >= MAXIMO) return
            if (valor is JSONArray) {
                for (i in 0 until valor.length()) visitar(valor.opt(i), bloco, "$caminho[$i]")
                return
            }
            val o = valor as? JSONObject ?: return
            val aceitas = conhecidas[bloco] ?: return
            for (k in o.keys()) {
                // Comentários (`_doc`, `x_doc`) e `$schema` não são configuração.
                if (k.startsWith("_") || k.startsWith("$") || k.endsWith("_doc")) continue
                val onde = if (caminho.isEmpty()) k else "$caminho.$k"
                if (k !in aceitas) { if (achadas.size < MAXIMO) achadas.add(onde) }
                else FILHOS["$bloco|$k"]?.let { visitar(o.opt(k), it, onde) }
            }
        }

        runCatching { if (t.startsWith("[")) visitar(JSONArray(t), "apps[]", "apps") else visitar(JSONObject(t), "raiz", "") }
        return achadas
    }
}
