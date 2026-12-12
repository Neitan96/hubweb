# Changelog

Todas as alterações do HubWeb. A versão mais recente fica no topo. Toda alteração nova entra aqui, em **Não publicado**,
e passa para a versão correspondente quando ela é compilada.

Formato: [Keep a Changelog](https://keepachangelog.com/pt-BR/1.1.0/). Versões seguem `versionName` (a tag do GitHub é `v<versão>`).

## [Não publicado]

## [1.0.34] - 2026-12-12
- Comando **`resetarFlutuantes`**: devolve os botões flutuantes ao que a lista define.

## [1.0.33] - 2026-12-12
- **Ícone flutuante do chat**: `conversa.flutuante` (`modo` sem, opcional ou obrigatorio; `inicial`, `travado`, `posicao`).

## [1.0.32] - 2026-12-12
- API do chat local pode ser chamada de **páginas web** (CORS) com `conversa.redeLocal.origensPermitidas`.
- Chat local **sem senha**: `conversa.redeLocal.senhaSha256` em branco (`""`).
- Chat local mostra **variáveis do coletor** (`conversa.redeLocal.variaveis`).
- Documentação da **API do chat local** (rotas, erros, limites e exemplo) em `docs/7. comandos.md`.

## [1.0.31] - 2026-12-12
- **Código para abrir as Configurações**: bipado no hub, abre sem senha (`seguranca.telaConfiguracoes.codigoSha256`).

## [1.0.30] - 2026-12-12
- **Só o APK com Gecko é publicado.** O anexo `-semgecko.apk.bin` passa a ser uma cópia dele, para os aparelhos na variante sem Gecko migrarem sozinhos.
- **Aviso de chave desconhecida**: chaves da lista que o app não lê aparecem nas Configurações (aba Resumo) e no histórico.
- **Chat com servidor próprio**: contêiner Docker em `servidor-conversa/` (WebSocket e painel com todos os coletores, sem dependências) e modo servidor no app (`conversa.servidor.url` e `.token`; o modo local fica em `conversa.redeLocal`). O modo de rede local continua. Nova dependência OkHttp.
- **Chat: o coletor pode chamar**: motivos de um toque (`conversa.chamados`), mensagens sem destinatário esperam o primeiro que entrar, som e título piscando na página, e botão do chat nas barras dos sistemas.
- **Conversa na rede local** (bloco `conversa`): quem está na mesma rede abre o endereço do coletor no navegador e troca mensagens, sem servidor. Faixa no topo (sem roubar o foco) com som e vibração, respostas rápidas, QR Code do endereço e botão no hub. Nova permissão `VIBRATE`.
- **Configurações repaginadas**: abas (Resumo, Conexão, Segurança, Sistemas, Variáveis, Suporte), estado com cores, barra de salvar só quando há alteração (e aviso antes de descartar), URL e token por QR Code, mostrar/esconder segredos, limpar login de um sistema ou de todos, ver e definir variáveis, histórico do aparelho com filtro e cópia, reiniciar o app.
- **Autenticação com senha e token**: `autenticacao.pedirSenha` pede senha (https ou `codigos[].senhaSha256`); `autenticacao.variaveis` guarda o token e outros campos da resposta em variáveis locais; `expiraEmSegundos` encerra a identificação.
- **Teclado da tela** (`apps[].teclado`: `livre`, `bloqueado` ou `fixado`; `tecladoBotao` para o usuário alternar na barra). Padrão para todos em `sistemas`.
- **Capturas e variáveis** (`apps[].capturas`): a detecção de usuário passa a guardar qualquer informação em variáveis globais (`{var:nome}`), com envio `imediato`, `periodico` ou `local`, `manter`, `pagina`, `observar` e `todos`. Valores fixos (`variaveis`), exigência para abrir (`requer`, com mensagem) e comando `definirVariavel`. O bloco `usuario` continua valendo. Nas capturas `cracha` e no `usuario` antigo nada muda.
- **Pastas no hub** (`apps[].pasta`): sistemas com o mesmo nome de pasta ficam num cartão só, na posição do menor `ordem` entre eles.
- **Grupos de sessão** (`apps[].sessao`): sistemas com o mesmo nome dividem cookies e armazenamento; `isolada` separa um sistema. Sem a chave, continua tudo compartilhado. No webview depende de suporte a vários perfis.
- **Nomes mais claros**: `seguranca.adulterado` → `integridade`; `seguranca.bloquearCapturaTela` → `bloquearCaptura`; `seguranca.relogio.alertarDesvioMinutos` → `monitoramento.alertas.desvioRelogioMinutos`; `aparencia.itensPorPagina` e `indicadorPaginas` → `aparencia.paginas` (`itens`, `mostrarIndicador`). Os nomes antigos continuam valendo.
- **JSON reorganizado por assunto**: `configuracao`, `servidor`, `aparelho`, `seguranca`, `sistemas`, `aparencia` (com `calculadora` e `dicas`), `automacao` e `monitoramento`. Novo bloco `servidor` (URL base e token). O formato antigo continua valendo; **versões anteriores do app não entendem o novo** (ignoram senha, segurança, kiosk e telemetria).
- **`aparencia.ocultarAvisoLista` passa a se chamar `aparencia.ocultarAvisoSemConexao`**. O nome antigo continua valendo; versões anteriores do app só leem o antigo.
- **`atualizacao.lista` passa a se chamar `atualizacao.sistemas`**. O nome antigo continua valendo; versões anteriores do app só leem `lista`.
- **Desativação e remoção em blocos**: `desativado`, `mensagemDesativado` e `desativarSemListaHoras` viram `desativacao` (`ativo`, `mensagem`, `semConexaoHoras`); `remover` e `removerSerial` viram `remocao` (`ativo`, `serial`). Os nomes antigos continuam valendo; versões anteriores do app só leem os antigos.
- **Notificações condicionais**: um pop-up ou alerta da resposta do servidor pode vir com `quando` (e `ate`, `duranteSegundos`, `repetirMinutos`); o app guarda e mostra quando a expressão valer (ex.: `bateria < 20 && !carregando`), mesmo sem rede. Título e mensagem aceitam variáveis.
- Nova variável `{semRedeMinutos}`.
- **A chave `alertas` da raiz passa a se chamar `alertas_servidor`**. O nome antigo continua valendo; versões anteriores do app só leem `alertas`. Os `alertas` da resposta das notificações não mudam.
- **`fundoUrl` e `rodape` passam para o bloco `aparencia`**. Na raiz continuam valendo (listas antigas); quando há os dois, vale o de `aparencia`. Versões anteriores do app só leem a raiz.
- **Documentação dividida**: o README virou uma página curta com índice, os assuntos foram para `docs/` e a explicação de cada chave (antes nos campos `_doc` dos exemplos) para `docs/9. chaves.md`. Novo `exemplo-minimo.json`, e as versões com `_doc` continuam em `exemplo-apps-comentado.json` e `exemplo-dicas-comentado.json`. A tela de documentação do app mostra um tópico por vez.
- Documentação: o exemplo do evento de erro usa um sistema genérico ("ERP").

## [1.0.29] - 2026-12-02
### Adicionado
- **Com ou sem Gecko pela lista** (`atualizacao.app.gecko`): `true` ou `false` escolhe a variante do app no aparelho. Se a instalada for a outra, o app baixa e instala a pedida, mesmo sem versão nova. Sem a chave, fica a variante instalada. As Configurações mostram a variante, e a telemetria traz `atualizacao.app.gecko` e `geckoInstalado`.
- O release do GitHub passa a trazer as duas variantes: `HubWeb-<versão>.apk` (com Gecko) e `HubWeb-<versão>-semgecko.apk.bin` (sem Gecko).

### Alterado
- Um app compilado sem Gecko, sem a chave na lista, agora continua sem Gecko ao se atualizar (antes recebia o APK público, com Gecko).

## [1.0.28] - 2026-12-02
### Adicionado
- **Aberturas dos botões flutuantes**: evento `flutuante_aberto` a cada abertura (sistema em popup, app do aparelho ou calculadora), com data/hora, usuário detectado e `dados.tipo`; `eventos.flutuantes: false` desliga.
- **Registro detalhado de uso** (bloco `uso` da lista): um registro por período (sistema, popup, app do aparelho, hub ou configurações) com início, fim, tempo ativo, tempo parado (acelerômetro), maior pausa, contagem de toques, teclas, digitações e leituras, usuário detectado e colaborador. Gravado no aparelho a cada `batimentoSegundos`, recuperado se o app for encerrado e enviado com `tipo: "uso"` (inclusive o período em andamento); só é apagado depois do 2xx. `url`, `token`, `envioSegundos`, `ociosoSegundos`, `movimento`, `paradoSegundos`, `retencaoDias`, `hub` e, por item, `uso: false` ou limites próprios. O texto digitado não é guardado. A telemetria traz `registroUso`.
- **App do aparelho como botão flutuante**: item com `pacote` aceita `flutuante` (e `flutuanteObrigatorio`, `flutuanteInicial`, `flutuanteTravado`, `flutuantePosicao`) e `hub: false`. O botão usa o ícone do app e funciona como atalho (abre em tela cheia), só dentro do HubWeb; sem `flutuante`, o item continua sempre no hub.

## [1.0.27] - 2026-12-02
### Adicionado
- **Rotinas programadas** (bloco `rotinas` da lista): o aparelho executa um comando (`reiniciarApp`, `limparDados`, `atualizarApp`, `abrirSistema`, `voltarAoHub`) sozinho, todo dia num horário (`diario`, com `dias`), numa data e hora fixas (`em`) ou com intervalo fixo (`cadaMinutos`, `aoIniciar`). Também `ativo`, `alvo`, validade (`de`/`ate`), janelas (`horarios`), `tolerarMinutos`, `somenteOcioso`/`ociosoSegundos`. Cada execução vira o evento `comando` (`categoria: "rotina"`, `agendadoPara`) e a telemetria traz `comandos.rotinas`.
- **Lembrar o colaborador** (opcional): `autenticacao.lembrar` grava a identificação no aparelho e a devolve ao reabrir o app; `lembrarColaborador` no item de `apps` decide por sistema (vence o global); `lembrarRevalidar` confere o código de novo no servidor ao reabrir. `sessaoMinutos`/`inatividadeMinutos` e o botão Sair continuam valendo; evento `entrada` com `dados.lembrado`.
- **Áudio guardado no aparelho**: o áudio da notificação é baixado quando ela chega e toca sem rede (e com o processador ligado com a tela apagada). `notificacoes.audioCacheMb` (padrão 50, 0 = não guarda) limita o espaço, `audio.guardar: false` desliga por áudio; a telemetria mostra `audioGuardado` no bloco das notificações. Nova permissão `WAKE_LOCK` (sem pergunta ao usuário).
- **Tempo de uso de apps do aparelho**: o tempo fora do HubWeb depois de abrir um app do hub (`pacote`) até voltar entra no `uso` da telemetria e no novo evento `app_fechado` (`dados.segundos`); `medirTempo: false` no item desliga.
- **Atualização automática dos sistemas**: bloco `atualizacaoAuto` em cada item de `apps` (e `atualizacaoAutoPadrao` na raiz, para todos) recarrega a página sozinha a cada `minutos`, só com o aparelho parado (`somenteOcioso`/`ociosoSegundos`) e fora de campo de texto (`naoSeEditando`); `paginaInicial` volta à urlInicial; `segundoPlano` inclui os sistemas escondidos. Com `usuarioPode`, a barra do sistema ganha um botão para o usuário ligar/desligar e escolher o intervalo (`opcoesMinutos`), sem senha; textos configuráveis (`titulo`, `rotulo`, `textoOpcao`, `textoFechar`). Forma curta: número, `true` ou `false`. Vale para WebView e Gecko; a telemetria traz `atualizacaoAutoMinutos`.

### Documentação
- README revisado: telemetria (`comandos.rotinas`, `audioGuardado`, `atualizacaoAutoMinutos`, apps do aparelho no `uso`), chaves de raiz `rotinas` e `atualizacaoAutoPadrao`, permissões sem pergunta e lista dos testes.

## [1.0.26] - 2026-12-02
### Adicionado
- Tudo o que ficava fixo nos recursos novos agora vem do JSON: `telemetria.excluir` (blocos que não vão no envio); `seguranca.pin` (tentativas e bloqueio do PIN por sistema, antes fixos em 5 e 5 min); `aparencia.indicadorPaginas`; `avisoNaoInstalado` no item com `pacote`; `audio.canal` (notificação, alarme ou mídia) e `textoBotao` nas notificações; textos e opções da tela de `autenticacao` (`titulo`, `rotulo`, `textoEntrar`, `botaoCamera`, `textoCamera`, `teclado`, `mostrarNome`, `permitirSair`, `textoSair`).

## [1.0.25] - 2026-12-02
### Adicionado
- **Páginas no hub**: `aparencia.itensPorPagina` (cartões por página) e `pagina` por item; o usuário troca de página deslizando para os lados, com bolinhas indicando a atual.
- **Apps do celular no hub**: item de `apps` com `pacote` (ex.: `com.android.chrome`) abre um app instalado no aparelho, com o ícone dele (ou `icone`). Valem `horarios`, `pin`, `autenticar` e o bloqueio; no kiosk com device owner o pacote é liberado. Evento `app_aberto`. Nova consulta `queries` no manifesto (apps com ícone no launcher).
- **Áudio nas notificações**: `audio` (URL, `volume`, `repetir`) em pop-up e alerta, e `tipo: "audio"` com `confirmarVisto` (pop-up que só fecha no botão "Visto"; o retorno leva `visto` e `vistoEm`). Botão com `confirma: true` faz a mesma confirmação em qualquer pop-up.
- **Autenticação do colaborador** (bloco `autenticacao`): matrícula, crachá pela câmera ou leitor do coletor para usar o app (tela de entrada no lugar do hub) ou certos sistemas (`sistemas` / `autenticar`). Conferência por `url` (POST) ou `codigos`; `semRede`, tentativas e bloqueio, `sessaoMinutos`, `inatividadeMinutos`, botão Sair, nome no hub. `colaborador` na telemetria e em todo evento, variáveis `{colaborador}` e `{cracha}`, eventos `entrada`, `saida` e `entrada_recusada`.
- Telemetria: novos blocos `politicas` (com `mensagem`, `capturaBloqueada`, `redeAtual` e `redesPermitidas`), `relogio` (última sincronização e desvio), `configuracoes` (senhas erradas e bloqueio), `atualizacao` (regras em vigor, `botaoNoHub`, versões mínima/máxima, rollout), `segundoPlano` (última busca com o app fechado), `notificacoes` (estado, última consulta, erro, alertas ativos, fila), `comandos` (pendentes e último executado) e `permissoes` (localização, câmera, armazenamento e bateria).
- Eventos `notificacao` de pop-up e alerta **exibido** (e de alerta fechado/por tempo/fim): `registrarEvento` agora vale também para o alerta e registra quando aparece, além do clique.

### Alterado
- Notificações: URL, token e frequência agora vêm **só do bloco `notificacoes` da lista**. Saíram os campos das Configurações do app (a seção só mostra o estado). Sem o bloco ou sem `url`, o app não consulta.

## [1.0.24] - 2026-12-01
### Corrigido
- Erro de compilação em `versaoMaxima` (expressão regular com escape inválido `"\d"` no Kotlin).
- Gecko: a navegação agora respeita `urlPermitida` (e `permitirHttp`) como o WebView; antes abria qualquer endereço. Links que abririam janela nova abrem na mesma tela, se permitidos.
- `orientacao`: "retrato" e "paisagem" agora travam a tela de verdade (antes o retrato girava de cabeça para baixo). Também vale no Gecko, que ignorava o campo.

### Adicionado
- Segurança (bloco `seguranca` da lista): lista de **Wi-Fi permitidos** (nome e BSSID; fora delas os sistemas são bloqueados, mas a telemetria, os eventos e as notificações continuam), com escolha nas Configurações para quando o Android não deixa ler o nome da rede; **cerca geográfica** (círculos); **detecção de aparelho adulterado** (root, emulador, depuração USB, opções de desenvolvedor, proxy, VPN, assinatura do APK); **proteção das Configurações** (tentativas, bloqueio, fechar por inatividade, exigir senha); **impedir captura de tela** (app todo ou por sistema, `bloquearCaptura`); estado na telemetria (`politicas`).
- `atualizacao.app.versaoMinima`: versão abaixo dela fica bloqueada até atualizar (a atualização é oferecida mesmo fora da etapa ou com `somenteConfiguracoes`).
- **Hora do servidor**: as programações (horários dos sistemas, prazos, janelas dos alertas/pop-ups, rollout, bloqueio da senha) usam a hora do servidor (cabeçalho `Date`), corrigida pelo relógio do aparelho e protegida contra mudança da data. Alerta `relogio_desajustado` quando a diferença passa de `seguranca.relogio.alertarDesvioMinutos`.
- Notificações do servidor (pop-up e alerta): URL, token e frequência (mínimo 15 s) nas Configurações do app ou no bloco `notificacoes` da lista. O app consulta por POST (com os dados do aparelho) e mostra o que vier. Pop-up por cima de qualquer tela, com botões (nada, abrir um sistema do HubWeb), campo de texto opcional, retorno configurável por botão, fechamento só por botão e fechamento automático por tempo. Alerta em faixa no app, com início/fim, intervalo, duração, som, cores, posição, sobrepor ou reduzir a tela do app e opção de fechar.
- `atualizacao.lista.botaoNoHub`: mostra ou esconde a seta de atualizar do hub, independente de `somenteConfiguracoes` (sem o campo, a seta some só com `somenteConfiguracoes`). A seta busca na hora, mesmo com `somenteConfiguracoes`.
- `atualizacao.<regra>.somenteConfiguracoes` (lista, dicas e app): a regra só atualiza pelas Configurações do app, sem busca automática nem em segundo plano; some o botão de atualizar do hub e o aviso/instalação automática do app.
- Busca da lista em segundo plano (WorkManager), com o app fechado: a cada `atualizacao.lista.segundoPlanoHoras` (padrão 6 h; 0 desliga), ao ligar o aparelho e depois de atualizar o app. Só baixa e guarda a lista; comandos e remoção só rodam com o app aberto. Nova permissão `RECEIVE_BOOT_COMPLETED`.
- Testes automatizados: `tools/testes/usuario.test.js` (script de detecção de usuário, Node) e testes unitários em Kotlin (`ConfigParseTest`, `HorarioTest`, `UtilitariosTest`; JUnit + Robolectric). Rodam no GitHub Actions a cada push/PR.
- Histórico do aparelho em arquivo (`historico.log`): eventos de usuário, erros, alertas, comandos e erros da lista; aparece no Diagnóstico.
- Eventos de erro mais detalhados: `erro.detalhes` (dados técnicos por categoria), `erro.contexto` (app, WebView, tela, sistema, rede, bateria, memória, última lista...) e `erro.repeticoes`; alertas e crash também levam o contexto.
- `atualizacao.app.versaoMaxima`: o app só atualiza até a versão indicada (escolhe o maior Release que não passa do teto).
- `permitirLimparCache` por sistema: o usuário segura o cartão no hub por 3 s para apagar o cache e os dados dele (WebView e Gecko).
- Comandos remotos (`comandos`): reiniciarApp, limparDados, atualizarApp, abrirSistema e voltarAoHub, uma vez por `id` e com resposta pelo evento `comando`.
- Fila de eventos offline: eventos que não saem por falta de rede ficam guardados (até 200) e são reenviados depois.
- `alertas`: eventos `alerta` de bateria baixa e pouco armazenamento.
- `atualizacao.app.rollout`: liberação da versão nova em etapas (percentual, `apartirDe`, `somente`).
- Assinatura da lista: chave nas Configurações (ou `chave=` na build da empresa) e cabeçalho `X-HubWeb-Assinatura` (HMAC-SHA256).
- `remover` só vale na segunda busca seguida e aceita `removerSerial`.
- PIN por sistema (`pinSha256`/`pin`, `pinValidadeMinutos`).
- Tela de diagnóstico nas Configurações, com teste do leitor de código.
- Gecko: página de erro própria (com "Tentar de novo"), botão de leitor de código pela câmera e de usuário por crachá (tela e popup).
- `aparencia.ocultarAvisoLista`: esconde o aviso de que o app não conseguiu obter a lista.
- `horarios` por sistema: janelas de datas (`de`/`ate`), dias da semana (`dias`) e horas (`horaInicio`/`horaFim`, inclusive atravessando a meia-noite) em que o sistema funciona; fora delas some do hub e dos flutuantes, e o app volta ao hub se ele estiver aberto.
- Nome do dispositivo no app: campo nas Configurações e `nomeDispositivo` na lista (vale mais, e pode ser diferente por aparelho no POST). Vai em outra chave, `dispositivo.nomeApp` (telemetria, POST da lista/dicas/notificações e eventos) e na variável `{nomeApp}`; o nome do Android continua em `dispositivo.nome` e `{nome}`. `removerSerial`, `alvo` dos comandos e `rollout.somente` aceitam os dois nomes.
- `orientacao`: `retrato-sensor` e `paisagem-sensor` (mantêm o eixo e giram 180°).
- Controle de aparelhos fora de uso, pela lista: `desativado` (some com a logo, o fundo, os sistemas, os botões flutuantes e a calculadora; `mensagemDesativado` opcional), `remover` (reseta o app: apaga URL, token, senha, cache, cookies e dados dos sistemas; mantém só o serial) e `desativarSemListaHoras` (se ficar esse prazo sem baixar a lista, o app se desativa e volta ao normal quando a lista chegar).
- Telemetria: `app.lista.desativado` com o motivo do bloqueio.
- Detecção de usuário em sistemas embutidos (iframes): o script entra no início de cada documento, inclusive nos quadros (WebView via `androidx.webkit`; Gecko com `all_frames`). Quadro sem usuário não gera logout; `"iframes": false` desliga.
- Validação da resposta no `sucesso` de `requisicao`, `resposta` e `endpoint`: além do código HTTP, `campo` + `valor`, `erro`, `contem`, `naoContem` e `regex` sobre o corpo. Antes, `resposta` só olhava o código 2xx.

## [1.0.23] - 2026-11-23
### Adicionado
- Gecko: upload de arquivos (seletor do sistema), download (grava em Downloads), câmera/microfone com pedido de permissão e janelas de aviso, confirmação e texto.
- Gecko: o leitor de código digita acentos e símbolos raros por um canal da extensão interna (plano B da digitação por teclas).
- Eventos de erro (`eventos.erros`): falha de rede, HTTP, certificado, URL bloqueada, upload/download bloqueado, crash do motor e do app, enviados como `evento: "erro"` (com limite de repetição).
- `motor: "auto"` e `webviewMinimo`: usa o Gecko só em aparelhos com WebView mais antigo que o mínimo (padrão 80).
- Serial próprio do app (`{serial}` e `dispositivo.serial`); no Android 9 ou menos, com permissão de armazenamento, sobrevive a reinstalar.
- Versão do WebView na telemetria (`dispositivo.webview`).

## [1.0.22] - 2026-11-22
### Corrigido
- Leitor de código de barras do coletor (Ctrl+V) também no Gecko.

## [1.0.21] - 2026-11-22
### Corrigido
- Leitor de código de barras do coletor (Daishin): o WebView ignorava o Ctrl+V; o app agora cola o código do leitor no campo.

## [1.0.19] - 2026-11-22
### Adicionado
- Detecção de usuário nos sistemas abertos no Gecko (extensão interna).

## [1.0.18] - 2026-11-22
### Alterado
- `targetSdk`/`compileSdk` 36 (exigência da Play Store) e AGP 8.9.3.

## [1.0.17] - 2026-11-22
### Alterado
- O popup (botão flutuante) também usa o Gecko quando o motor do sistema é `gecko`.

## [1.0.16] - 2026-11-22
### Adicionado
- GeckoView (Firefox) como motor opcional por app (`motor` / `motorPadrao`), em todas as builds; `-PsemGecko` gera build sem ele.
- Barra unificada com `barra.posicao`.

## [1.0.14] - 2026-11-22
### Adicionado
- Valor alternativo `{a|b|texto}` na URL e no rodapé; `urmobo_resposta_ms`; espera do Urmobo na primeira telemetria.

## [1.0.13] - 2026-11-22
### Adicionado
- Integração com o Urmobo MDM (`urmobo_*` na telemetria e na lista; variáveis na `urlInicial`); botões de telemetria nas Configurações.

## [1.0.11] - 2026-11-22
### Adicionado
- `recarregarAoMudar`: recarrega a `urlInicial` quando as variáveis estáveis mudam.

## [1.0.10] - 2026-11-22
### Corrigido
- Fechamento ao abrir (regex das variáveis da `urlInicial`).

## [1.0.9] - 2026-11-22
### Alterado
- A build da empresa grava URL e token nas Configurações na primeira abertura.

## [1.0.8] - 2026-11-22
### Adicionado
- `urlInicial` com mais variáveis e `abrirAoEntrar`.

## [1.0.7] - 2026-11-21
### Adicionado
- POST com dados do aparelho, telemetria ampliada e build da empresa (`-Pempresa`).

## [1.0.6] - 2026-11-21
### Adicionado
- Troca de URL e token pela lista (`novaConfigUrl`, `novoToken`).

## [1.0.5] - 2026-11-21
### Adicionado
- Limites pela lista e configuração gerenciada (MDM).

## [1.0.4] - 2026-11-21
### Adicionado
- Atualização do app pelo GitHub Releases.

## [1.0.3] - 2026-11-21
### Adicionado
- Primeira versão publicada: launcher/kiosk de URLs para Android, com build e release automáticos (GitHub Actions).
