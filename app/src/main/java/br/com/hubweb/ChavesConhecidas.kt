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
        "raiz" to "configuracao servidor aparelho seguranca sistemas aparencia autenticacao notificacoes atualizacao automacao monitoramento variaveis conversa apps gerencia impressoras downloads leitor autoteste",
        "configuracao" to "versao novaUrl novoToken",
        "conversa" to "ativo redeLocal servidor titulo respostasRapidas chamados som vibrar flutuante tela limpeza aparencia senhaGeralSha256 aviso",
        "conversa.flutuante" to "modo inicial travado posicao",
        "conversa.redeLocal" to "porta portasAlternativas senhaSha256 variaveis origensPermitidas ativo nome canais",
        "conversa.servidor" to "url token ativo nome direto canais",
        "downloads" to "destino pasta retencaoHoras apagarAoSair abrirAoTerminar evento",
        "leitor" to "intent",
        "leitor.intent" to "ativo acao extra sufixo permissao",
        "permitirCopiarColar" to "copiar colar campos",
        "servidor" to "url token",
        "aparelho" to "nome desativacao remocao grupo etiquetas",
        "desativacao" to "ativo mensagem semConexaoHoras",
        "remocao" to "ativo serial",
        "seguranca" to "telaConfiguracoes kiosk pinSistemas redes cerca integridade bloquearCaptura gerarApk limparAreaTransferencia",
        "seguranca.telaConfiguracoes" to "senhaSha256 tentativasMaximas bloqueioMinutos trancarAposMinutos exigirSenha codigoSha256 botaoCamera totp",
        "seguranca.limparAreaTransferencia" to "aposLeitor aoSair aposSegundos",
        "seguranca.pinSistemas" to "tentativasMaximas bloqueioMinutos",
        "seguranca.redes" to "permitidas acao tolerarSegundos dadosMoveis ethernet semRede semLeitura",
        "redes.permitidas[]" to "ssid bssid",
        "seguranca.cerca" to "locais acao tolerarSegundos semLocalizacao idadeMaximaMinutos",
        "cerca.locais[]" to "nome latitude longitude raioMetros",
        "seguranca.integridade" to "acao verificar assinaturaSha256",
        "acessibilidade" to "ativo escalaTexto escalaMaxima altoContraste alvoMinimoDp",
        "sistemas" to "barra atalhos imprimir acessibilidade teclado tecladoBotao tecladoBloqueio motor webviewMinimo prepararGecko descarregarGecko atualizacaoAuto abrirAoEntrar abertos inatividadeMinutos",
        "sistemasAbertos[]" to "ramMinimaMb quantidade",
        "abrirAoEntrar" to "sistema url quando",
        "atualizacaoAuto" to "ativo minutos somenteOcioso ociosoSegundos paginaInicial naoSeEditando segundoPlano usuarioPode opcoesMinutos titulo rotulo textoOpcao textoFechar",
        "aparencia" to "nome fundoUrl rodape logoUrl logoAltura ocultarAtualizar ocultarConfiguracoes ocultarUltimaAtualizacao ocultarAvisoSemConexao toquesSecreto colunas calculadora dicas paginas",
        "aparencia.paginas" to "itens mostrarIndicador",
        "dicas" to "url token",
        "calculadora" to "habilitada obrigatoria inicial travada posicao",
        "posicao" to "x y",
        "autenticacao" to "app sistemas url token codigos semRede sessaoMinutos inatividadeMinutos tentativasMaximas bloqueioMinutos mensagem titulo rotulo textoEntrar botaoCamera textoCamera teclado mostrarNome permitirSair textoSair lembrar lembrarRevalidar pedirSenha rotuloSenha variaveis",
        "codigos[]" to "codigo nome senhaSha256 sistemas",
        "notificacoes" to "url token frequenciaSegundos ativo audioCacheMb",
        "atualizacao" to "sistemas dicas app gecko",
        "atualizacao.gecko" to "instalar espacoMinimoMb url somenteWifi versao percentual",
        "atualizacao.sistemas" to "intervaloMinimoSegundos quando espalharSegundos ativo segundoPlanoHoras repetirMinutos somenteConfiguracoes botaoNoHub",
        "atualizacao.dicas" to "intervaloMinimoSegundos quando espalharSegundos ativo somenteConfiguracoes",
        "atualizacao.app" to "intervaloMinimoSegundos quando espalharSegundos ativo somenteConfiguracoes rollout versaoMaxima versaoMinima gecko",
        "rollout" to "percentual apartirDe somente",
        "automacao" to "comandos rotinas",
        "comandos[]" to "id tipo impressora dados base64 copias sistema url alvo variavel valor manter envio envioSegundos texto titulo segundos sufixo nivel canal sinais volumeMaximo formato som botoes pedirTexto",
        "rotinas[]" to "id tipo impressora dados base64 copias sistema url alvo ativo diario dias em cadaMinutos aoIniciar de ate horarios tolerarMinutos somenteOcioso ociosoSegundos variavel valor manter envio envioSegundos texto titulo segundos sufixo nivel canal sinais volumeMaximo formato som botoes pedirTexto",
        "monitoramento" to "telemetria eventos uso alertas lentidao cobertura webhooks",
        "impressoras" to "itens modelos limites",
        "impressoras.limites" to "ativo porMinuto copias paginas",
        "autoteste" to "ativo itens evento",
        "descarregarGecko" to "ativo minutos modo",
        "impressoras.itens[]" to "id nome padrao modelo conexao endereco porta linguagem larguraMm alturaMm dpi conversoes codificacao girar pontilhado limiar letraMm cortar antes depois esperaSegundos tentativas",
        "impressoras.modelos[]" to "nome conexao porta linguagem larguraMm alturaMm dpi conversoes codificacao girar pontilhado limiar letraMm cortar antes depois esperaSegundos tentativas",
        "impressoras.conversoes" to "pdf imagem texto",
        "monitoramento.cobertura" to "ativo sinalMinimoDbm confirmarSegundos maximoPontos destino url token",
        "monitoramento.lentidao" to "ativo paginaSegundos chamadaSegundos travamentoSegundos aberturaAppSegundos encerramentos eventos repetirMinutos maximoPorHora ignorarChamadas",
        "monitoramento.alertas" to "bateriaPercentual armazenamentoMb desvioRelogioMinutos",
        "telemetria" to "url frequenciaSegundos token localizacao excluir aposAtualizar ajustarRelogio segundoPlano resposta modo completoMinutos compactar",
        "telemetria.resposta" to "ativo periodica espalharSegundos comandos",
        "telemetria.segundoPlano" to "ativo minutos",
        "eventos" to "url token ativo erros flutuantes esperaMaximaSegundos",
        "registroUso" to "ativo url token batimentoSegundos envioSegundos ociosoSegundos movimento paradoSegundos retencaoDias hub",
        "apps[]" to "imprimir imprimirLimites acessibilidade teclado tecladoBotao tecladoBloqueio capturas requer uso pasta sessao nome urlInicial urlPermitida icone userAgent permitirCopiarColar permitirHttp ordem grupo horarios permitirLimparCache bloquearCaptura pagina pacote avisoNaoInstalado medirTempo lembrarColaborador atualizacaoAuto autenticar pin pinSha256 pinValidadeMinutos orientacao zoom permitirCamera permitirUpload permitirDownload leitorCamera leitorSufixo barra atalhos hub flutuante flutuanteObrigatorio flutuanteInicial flutuanteTravado flutuantePosicao recarregarAoMudar motor cookies armazenamento",
        "horarios" to "de ate dias horaInicio horaFim",
        "barra" to "visivel voltar atualizar inicio posicao maisOpcoes principais",
        "atalhos" to "ativo visivel posicao abrir itens maisSistemas ordem porColaborador mostrarBloqueados motivoBloqueado",
        "atalhos.itens[]" to "sistema abrir",
        "requer[]" to "variavel mensagem",
        "usuario" to "variavel envioSegundos manter pagina observar todos separador tipo envio limparNoTimeout crachaObrigatorio regex url metodo campo claim seletor atributo nome armazenamento expressao cabecalho intervaloSegundos repetir iframes sucesso logout",
        "usuario.sucesso" to "tipo regex seletor url campo valor erro contem naoContem status espera",
        "usuario.logout" to "tipo regex seletor",
        "conversa.aviso" to "icone cores",
        "conversa.aviso.cores" to "fundo texto icone botao",
        "conversa.tela" to "mostrarEndereco mostrarQr mostrarPresentes mostrarApagar botoes",
        "conversa.limpeza" to "variaveis aoTrocarColaborador aposMinutos horarios maximoMensagens",
        "pagina.aparencia" to "logo titulo tema cores imagemFundo css cssUrl textoEntrada rodape",
        "pagina.cores" to "topo topoTexto fundo texto enviada recebida botao botaoTexto",
        "redeLocal.canais[]" to "id nome logo senhaSha256 senhaAppSha256 mostrarPresentes respostasRapidas chamados limpeza aparencia variaveis aviso",
        "servidor.canais[]" to "id nome logo senhaAppSha256 mostrarPresentes respostasRapidas chamados limpeza aparencia variaveis aviso",
        "cookies[]" to "nome origem dominio caminho seguro httpOnly sameSite expiraEmMinutos sobrescrever valor",
        "armazenamento[]" to "chave origem site sobrescrever valor",
        "origem" to "tipo campo sistema chave cookie url token variavel",
        "totp" to "ativo modo chaves codigosReservaSha256 periodoSegundos tolerancia emissor painel",
        "totp.chaves[]" to "nome segredo",
        "webhooks[]" to "url token quando",
        "gerencia" to "ativo local servidor porta portasAlternativas usuarios tokens ipsPermitidos sessaoMinutos tentativasMaximas bloqueioMinutos ligarPorMinutos avisarNaTela anunciarNaRede https capturaDeTela aparencia localizar",
        "gerencia.localizar" to "ativo posicao telaApagada telaApagadaHorarios telaApagadaNoCarregador telaApagadaBateriaMinima",
        "gerencia.servidor" to "ativo perfilMaximo",
        "gerencia.usuarios[]" to "usuario senhaSha256 perfil",
        "gerencia.tokens[]" to "nome tokenSha256 perfil validade",
        "gerencia.aparencia" to "logo titulo tema cores imagemFundo css cssUrl textoEntrada rodape javascript",
        "gerencia.javascript" to "ativo codigo url",
        // exemplo-dicas.json (arquivo separado; aqui só para o validador)
        "dicas.raiz" to "configuracoes dicas",
        "dicas.config" to "habilitado mostrarEm ordem titulo atrasoMs duracaoMinimaMs trocarACadaSegundos corFundo corTexto hubCorFundo hubCorTexto",
        "dicas.item" to "id titulo texto sistemas peso ativa",
    )
    // BLOCOS-FIM

    /** Nomes do formato antigo, que continuam aceitos. */
    private val LEGADO: Map<String, String> = mapOf(
        "raiz" to "versao novaConfigUrl novoToken nomeDispositivo desativacao remocao desativado mensagemDesativado remover removerSerial desativarSemListaHoras modoKiosk senha senhaSha256 motorPadrao tecladoPadrao tecladoBotaoPadrao tecladoBloqueioPadrao webviewMinimo atualizacaoAutoPadrao abrirAoEntrar sistemasAbertos timeoutInatividadeMinutos calculadora calculadoraInicial dicas fundoUrl rodape comandos rotinas telemetria eventos uso alertas alertas_servidor flutuantes",
        "seguranca" to "configuracoes pin adulterado bloquearCapturaTela relogio",
        "seguranca.telaConfiguracoes" to "exigirSenha",
        "aparencia" to "itensPorPagina indicadorPaginas ocultarAvisoLista",
        "apps[]" to "usuario obrigatorio",
    )

    /** "bloco|chave" -> bloco do valor (objeto, ou cada item da lista). Sem entrada, o valor não é conferido. */
    private val FILHOS: Map<String, String> = mapOf(
        "raiz|configuracao" to "configuracao", "raiz|servidor" to "servidor", "raiz|aparelho" to "aparelho",
        "raiz|seguranca" to "seguranca", "raiz|sistemas" to "sistemas", "raiz|aparencia" to "aparencia",
        "raiz|autoteste" to "autoteste", "sistemas|descarregarGecko" to "descarregarGecko", "impressoras|limites" to "impressoras.limites", "apps[]|imprimirLimites" to "impressoras.limites",
        "raiz|leitor" to "leitor", "leitor|intent" to "leitor.intent", "apps[]|permitirCopiarColar" to "permitirCopiarColar",
        "raiz|downloads" to "downloads", "seguranca|limparAreaTransferencia" to "seguranca.limparAreaTransferencia",
        "raiz|impressoras" to "impressoras", "impressoras|itens" to "impressoras.itens[]", "impressoras|modelos" to "impressoras.modelos[]",
        "impressoras.itens[]|conversoes" to "impressoras.conversoes", "impressoras.modelos[]|conversoes" to "impressoras.conversoes",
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
        "sistemas|atalhos" to "atalhos", "apps[]|atalhos" to "atalhos",
        "atalhos|itens" to "atalhos.itens[]", "atalhos|maisSistemas" to "atalhos.itens[]",
        "sistemas|barra" to "barra", "sistemas|acessibilidade" to "acessibilidade", "apps[]|acessibilidade" to "acessibilidade",
        "sistemas|atualizacaoAuto" to "atualizacaoAuto", "sistemas|abrirAoEntrar" to "abrirAoEntrar", "sistemas|abertos" to "sistemasAbertos[]",
        "aparencia|dicas" to "dicas", "aparencia|calculadora" to "calculadora", "aparencia|paginas" to "aparencia.paginas",
        "calculadora|posicao" to "posicao",
        "autenticacao|codigos" to "codigos[]",
        "atualizacao|sistemas" to "atualizacao.sistemas", "atualizacao|dicas" to "atualizacao.dicas", "atualizacao|app" to "atualizacao.app", "atualizacao|gecko" to "atualizacao.gecko",
        "atualizacao.app|rollout" to "rollout",
        "automacao|comandos" to "comandos[]", "automacao|rotinas" to "rotinas[]",
        "rotinas[]|horarios" to "horarios",
        "telemetria|segundoPlano" to "telemetria.segundoPlano", "telemetria|resposta" to "telemetria.resposta",
        "monitoramento|telemetria" to "telemetria", "monitoramento|eventos" to "eventos", "monitoramento|uso" to "registroUso",
        "monitoramento|alertas" to "monitoramento.alertas", "monitoramento|lentidao" to "monitoramento.lentidao", "monitoramento|cobertura" to "monitoramento.cobertura",
        "apps[]|uso" to "registroUso", "apps[]|atualizacaoAuto" to "atualizacaoAuto", "apps[]|horarios" to "horarios", "gerencia.localizar|telaApagadaHorarios" to "horarios",
        "apps[]|barra" to "barra", "apps[]|flutuantePosicao" to "posicao", "apps[]|capturas" to "usuario",
        "apps[]|usuario" to "usuario", "apps[]|requer" to "requer[]",
        "usuario|sucesso" to "usuario.sucesso", "usuario|logout" to "usuario.logout",
        "conversa|tela" to "conversa.tela",
        "conversa|aviso" to "conversa.aviso",
        "conversa.aviso|cores" to "conversa.aviso.cores",
        "redeLocal.canais[]|aviso" to "conversa.aviso",
        "servidor.canais[]|aviso" to "conversa.aviso",
        "conversa|limpeza" to "conversa.limpeza",
        "conversa|aparencia" to "pagina.aparencia",
        "pagina.aparencia|cores" to "pagina.cores",
        "conversa.redeLocal|canais" to "redeLocal.canais[]",
        "conversa.servidor|canais" to "servidor.canais[]",
        "redeLocal.canais[]|limpeza" to "conversa.limpeza",
        "redeLocal.canais[]|aparencia" to "pagina.aparencia",
        "servidor.canais[]|limpeza" to "conversa.limpeza",
        "servidor.canais[]|aparencia" to "pagina.aparencia",
        "apps[]|cookies" to "cookies[]",
        "apps[]|armazenamento" to "armazenamento[]",
        "cookies[]|origem" to "origem",
        "armazenamento[]|origem" to "origem",
        "seguranca.telaConfiguracoes|totp" to "totp",
        "totp|chaves" to "totp.chaves[]",
        "monitoramento|webhooks" to "webhooks[]",
        "dicas.raiz|configuracoes" to "dicas.config", "dicas.raiz|dicas" to "dicas.item", // só para o validador
        "raiz|gerencia" to "gerencia",
        "gerencia|servidor" to "gerencia.servidor",
        "gerencia|localizar" to "gerencia.localizar",
        "gerencia|usuarios" to "gerencia.usuarios[]",
        "gerencia|tokens" to "gerencia.tokens[]",
        "gerencia|aparencia" to "gerencia.aparencia",
        "gerencia.aparencia|cores" to "pagina.cores",
        "gerencia.aparencia|javascript" to "gerencia.javascript",
    )

    private const val MAXIMO = 30

    private val conhecidas: Map<String, Set<String>> by lazy {
        BLOCOS.mapValues { (bloco, chaves) -> (chaves + " " + LEGADO[bloco].orEmpty()).split(' ').filter { it.isNotEmpty() }.toSet() }
    }

    /** Onde estão as chaves que o app ignora, como "apps[2].permitirUplod". Texto que não é JSON devolve vazio. */
    fun desconhecidas(texto: String): List<String> {
        val t = texto.trim().removePrefix("\uFEFF")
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
