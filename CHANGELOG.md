# Changelog

Todas as alterações do HubWeb. A versão mais recente fica no topo. Toda alteração nova entra aqui, em **Não publicado**,
e passa para a versão correspondente quando ela é compilada.

Formato: [Keep a Changelog](https://keepachangelog.com/pt-BR/1.1.0/). Versões seguem `versionName` (a tag do GitHub é `v<versão>`).

## [Não publicado]

## [1.1.3] - 2026-12-25

Os itens abaixo passaram nos testes unitários, no lint e nos testes em Node.

**Confirmado no emulador:** a suíte (8/8); o limite de impressão no WebView (60 pedidos por minuto passam e o 61º é recusado, 100 cópias passam e 101 não, `imprimirLimites` vale só no sistema dele, `false` libera e a recusa aparece no histórico); downloads com destino na pasta do app, com nome numerado no repetido; o `descarregarGecko` em modo motor, que esperou um arquivo de 2 MB terminar antes de reiniciar; o leitor por intent; os atalhos por colaborador; e a porta alternativa.

**Ainda não confirmado:** impressão no Gecko (a ponte não aparece no emulador, como já acontecia na 1.1.2), `descarregarGecko` em modo páginas, impressora desligada com pedidos na fila, copiar e colar em parte, limpeza da área de transferência, envio de dois arquivos com o mesmo nome, prazo de retenção e abrir ao terminar nos downloads, versão do Gecko pela lista, atualização a partir da versão anterior e emulador arm64, conversão de PDF e imagem para ZPL em coletor, medição do tempo de abertura, teste do aparelho (`autoteste`), impressora de verdade e leitor DataWedge de verdade.
- **Downloads** (bloco `downloads`): destino (Downloads ou pasta do app), subpasta, apagar por prazo ou na saída, abrir ao terminar e evento `download`.
- **Leitor por intent** (`leitor.intent`, DataWedge e parecidos): o código chega sem depender do teclado.
- **Teste do aparelho** (bloco `autoteste`): cartão em Configurações > Suporte, comando `autoteste` e evento opcional. O cartão aparece mesmo sem a chave.
- **Copiar e colar em parte:** `permitirCopiarColar` aceita `{copiar, colar, campos}`. No WebView, o bloqueio passa a valer também dentro de iframes.
- **Área de transferência:** `seguranca.limparAreaTransferencia` esvazia depois do leitor, na saída ou por tempo.
- **Barra de atalhos:** ordem por uso, só os sistemas do colaborador (não é controle de acesso) e bloqueados apagados com o motivo.
- **Gecko:** `atualizacao.gecko.versao` e `percentual` atualizam o motor sem atualizar o app; `sistemas.descarregarGecko` libera a memória com o aparelho parado. Essas ações, e a remoção do Gecko pela lista, esperam terminar os arquivos baixando no Gecko e as impressões.
- **Impressão com limite, muda para quem já usa:** as páginas passam a ter, mesmo sem chave, 60 pedidos por minuto por sistema, 100 cópias e 100 páginas por pedido (antes não havia limite por minuto e iam até 999 cópias). Ajusta-se em `impressoras.limites` ou `apps[].imprimirLimites`; `"limites": false` volta ao de antes. Um trabalho que ocuparia memória demais também passa a ser recusado com aviso.
- **Portas alternativas** no painel e no chat local (`portasAlternativas`).
- **Reenvio de eventos** com espera crescente e sorteada (`monitoramento.eventos.esperaMaximaSegundos`).
- **Scripts das páginas** num pacote só no WebView e em dois arquivos na extensão do Gecko (1.11); a telemetria de lentidão traz `scriptsInicioMs` e `scriptsInicioPiorMs`.
- **Ferramentas:** `tools/testes/servidor-falso.js`, `tools/testar-atualizacao.ps1` e o módulo de medição (`-Pmedicao`).

## [1.1.2] - 2026-12-24

- **Correção: lista nova que não aparecia na tela.** Quando duas listas chegavam do servidor no mesmo segundo e a segunda vinha da busca em segundo plano, a tela podia continuar mostrando a primeira. Caso raro. Coberto só por teste unitário.
- Teste automático do hub parado não depende mais da velocidade da máquina (tinha falhado na compilação do GitHub).
- **Correção: bloqueio de copiar e colar** (`permitirCopiarColar: false`, o padrão). No WebView ele podia não valer, porque o script falhava no começo do carregamento e não tentava de novo; no Gecko não existia. Agora vale nos dois: sem seleção, copiar, recortar, colar, arrastar nem menu de contexto, com os campos aceitando digitação e o leitor. **Atenção:** onde dava para copiar e colar (inclusive sistemas no Gecko), passa a ser bloqueado; para liberar, `permitirCopiarColar: true` no item. Limites: colar pela área de transferência do teclado da tela pode passar, um botão "copiar" da própria página pode funcionar, e Ctrl+V de teclado físico ou leitor continua colando, como antes (decisão do projeto, confirmada). No Gecko, vale também para o que o teclado do Android pede e para quadros (iframes) de endereços fora de `urlPermitida`; dentro dos campos ainda dá para selecionar texto. Testado no emulador (WebView): bloqueado por padrão e liberado com `true`. No Gecko, conferido à mão no emulador (com `false` não seleciona texto comum nem cola; com `true`, seleção, menu, copiar e colar funcionam). Não testado: o botão de colar do teclado.
- Teste de tela do login refeito para não depender do momento em que o teclado abre.
- **Correção: código lido caindo no campo errado** (WebView): o que vinha do leitor que cola com Ctrl+V, da câmera ou de um comando que digita podia ir para o primeiro campo da página, por cima do que havia nele, em vez do campo em foco (visto ao chegar ao campo com Tab). Confirmado pelo teste automático no emulador; o leitor por câmera não foi testado.
- **Correção: leitor com Ctrl+V sem chegar à página** (`permitirCopiarColar: false`, nos dois motores): em aparelhos cujo teclado fica com esse atalho (visto em um Samsung), o código lido não chegava. Confirmado pelo teste automático em um celular real.
- **Correção: usuário recusado registrado depois de errar o login** (detecção `formulario`, nos dois motores): quem errava e corrigia em seguida podia ter o usuário recusado registrado junto ou no lugar do aceito. Agora só vale a última tentativa. O envio de um formulário com campo de senha conta como tentativa mesmo quando o app não viu a senha ser digitada (teclado que não avisa). A regra `sucesso` continua valendo, e a senha nunca é lida. O caso de errar e corrigir o login passou no teste automático em um celular real: só o usuário aceito é registrado.
- **`tools/varredura-segredos.ps1`**: antes de commitar ou publicar, confere que nenhum segredo vai para o git, mostrando só contagens.

## [1.1.1] - 2026-12-24

- **Correção: envio de arquivos no Gecko** (`permitirUpload`): o arquivo escolhido não chegava à página. O app faz uma cópia temporária no cache e a entrega ao Gecko; as cópias são apagadas quando o motor inicia e, com mais de 24 h, no envio seguinte. Testado em um celular real, inclusive com vários arquivos e um de 30 MB; o envio do formulário a um servidor e dois arquivos de mesmo nome não foram testados.
- **Correção: nome do arquivo baixado**, no WebView e no Gecko: com tipo genérico (`application/octet-stream`), o arquivo mantém a extensão original (`relatorio.txt`, não `relatorio.bin`). Testado em um celular real.
- **Correção: Gecko baixado de novo depois de "Remover o Gecko"** (app padrão): o app reiniciava antes de gravar a escolha. Com `atualizacao.gecko.instalar: true` na lista, ele continua sendo baixado. Testado em um celular real.
- **Correção: painel e chat desligados por porta ocupada:** se a porta estivesse ocupada quando a tela do app era recriada, o painel da gerência ou o chat na rede local ficava desligado até reabrir o app. Agora o app tenta de novo sozinho (o painel em 2, 4, 8 s, até 1 min; o chat a cada 15 s, sem derrubar a conexão com o servidor externo). Coberto pela suíte automática no celular real (8 de 8, duas rodadas); a falha da porta ocupada em si não foi reproduzida à mão.

## [1.1.0] - 2026-12-24

- **Localizar um aparelho pelo painel** (seção Localizar): posição, distância e uma seta que segue a bússola do celular, e botões para o aparelho tocar, vibrar, piscar a tela e a lanterna até ser achado. API: `GET localizacao`. Bloco `gerencia.localizar` (`ativo`, `posicao`, `telaApagada`).
- **Painel com a tela apagada** (`gerencia.localizar.telaApagada`, desligado por padrão): o painel e o chat continuam alcançando o aparelho, pela rede local e pelo servidor. Mostra uma notificação fixa (até o Android 12) e gasta mais bateria.
- **Quando a tela apagada vale**: por horário (`telaApagadaHorarios`; o aparelho acorda sozinho na hora), sempre que estiver no carregador (`telaApagadaNoCarregador`, padrão true) e só acima de certa bateria (`telaApagadaBateriaMinima`, padrão 15%). O painel e as Configurações mostram quando está em espera e por quê. Permissão nova: alarme exato.
- **Notificações pelo painel e pela API** (comando `notificar`): faixa no topo ou pop-up com botões e resposta escrita, que volta no resultado do comando. Vale também na lista e nas rotinas, para um ou vários aparelhos. O painel externo pede o servidor atualizado.
- **Telemetria em segundo plano** (`telemetria.segundoPlano`, desligada por padrão): com a tela apagada ativa, continua na frequência normal (`origem: "segundoPlano"`); com o app fechado, o Android manda um envio reduzido a cada `minutos` (`origem: "agendado"`).
- **A resposta da telemetria avisa o que mudou** (`telemetria.resposta`): o servidor responde `atualizadoEm` com um valor para `lista`, `dicas`, `notificacoes`, `comandos` e `app`, e o aparelho busca só o que está diferente. Já vem ligado; sem os valores, nada muda. `periodica` escolhe se as buscas periódicas param enquanto eles vêm (`semValores`, padrão), continuam (`sempre`) ou param de vez (`nunca`).
- **Comandos na resposta da telemetria** (`telemetria.resposta.comandos`, desligado por padrão): `true` ou a lista dos tipos aceitos. Cada `id` roda uma vez.
- **Comando `localizar`**: acende a tela, funciona com ela apagada e aceita `sinais` e `volumeMaximo`. Novo comando `pararLocalizar`.
- **APK já configurado, gerado no próprio app**: em Configurações > Suporte ou no painel (App e imagens > Gerar e baixar), local ou pelo servidor. Leva o endereço da lista ou o JSON do modo Local e, se marcado, o token. O outro aparelho pergunta na primeira abertura. A lista controla com `seguranca.gerarApk` (`permitir`, `semToken` ou `bloquear`). API: `GET app` e `POST app/gerar`. O download pelo painel externo pede o servidor atualizado.
- **Documentação refeita**: visão geral com todos os recursos ([docs/0](docs/0.%20visao-geral.md)), dez diagramas, fotos das telas e dos painéis, tabela única com os 42 comandos e guia de desenvolvimento ([docs/11](docs/11.%20desenvolvimento.md)). Corrigidos trechos desatualizados.
- **Documentação dentro do app**: mostra as imagens, com rolagem lateral, e ganhou "Visão geral" e "Desenvolvimento".
- **`tools/conferir-docs.py`**: confere links, âncoras, imagens, tabelas e JSON da documentação. **`tools/diagramas/gerar.py`** desenha os diagramas.
- **Gerência de fora da rede, pelo servidor do chat** (`gerencia.servidor`): uma página com todos os aparelhos, o painel completo de cada um e comandos para vários de uma vez, inclusive para os que estão sem conexão. Cada aparelho precisa ser aprovado e tem uma chave própria; `perfilMaximo` limita o que ele aceita (padrão `operador`). No servidor: `ADMIN_SENHA`, usuários com perfil, código do autenticador opcional e registro de quem fez o quê. O painel na rede local continua igual e pode ser fechado com `gerencia.local: false`.
- **18 comandos novos** (lista, rotinas, painel e API): `fecharSistema`, `testarConexao`, `desativarSistemas`, `reativarSistemas`, `ajustarVolume`, `ajustarBrilho`, `tocarAudio`, `falarTexto`, `apagarConversa`, `apagarVariaveis`, `apagarBaixados`, `consultarNotificacoes`, `fecharAvisos`, `reiniciarAparelho`, `liberarConfiguracoes`, `voltarConfiguracao`, `usarServidor` e `usarLocal`. Os quatro últimos exigem o perfil administrador na gerência. Campos novos: `nivel` e `canal`.
- **Servidor do chat: API de comandos** para outros sistemas (`TOKEN_COMANDOS`, desligada por padrão), com alvo por aparelho, nome, grupo ou todos, e fila para quem está sem conexão. A API de mensagens agora também lê o que os coletores escreveram (`GET mensagens?depois=`).
- O painel dos aparelhos passa a mostrar o resultado final dos comandos demorados.
- **Painel: "Atualizar as configurações pelo servidor"** (antes "Buscar a lista de novo") é o primeiro comando e ganhou um botão na aba Estado. O `recarregarLista` agora diz como a busca terminou.
- **Lista de IPs no servidor do chat**: `IPS_PAINEIS` (quem abre os painéis e usa a API) e `IPS_APARELHOS` (de onde os aparelhos se conectam), com faixas e IPv6.
- **Páginas do navegador no celular**: o painel de gerência, o chat do aparelho e o painel do servidor se ajustam à tela pequena. Tabelas viram cartões, as abas ficam em uma linha e, no chat do servidor, a lista e a conversa aparecem uma de cada vez.
- **Correção: aviso do painel do chat no Chrome do Android**, que era interrompido ao tentar mostrar a notificação.
- **Aviso de mensagem nova do chat personalizável** (`conversa.aviso`, geral e por canal): cores e ícone (pronto, logo do canal ou imagem).
- **Senha geral do chat** (`conversa.senhaGeralSha256`): abre qualquer canal, no navegador e no coletor, além da senha de cada um.
- **Testes de tela automáticos** (`app/src/androidTest`): abrem o app em um emulador ou aparelho e conferem senha, chat, canais, painel, detecção de usuário, injeção e lentidão, no WebView e no Gecko. `-Pcompleto -PgeckoAbi=x86_64` embute o Gecko do emulador, só para testar.
- **Correção: app padrão em aparelho Intel que só traduz arm64.** O app oferecia o Gecko, que não carrega nesses aparelhos e fechava o app ao abrir um sistema. Agora ele não é oferecido, e os sistemas abrem no WebView.
- **Correção: relógio e ícones da barra do Android invisíveis** (brancos no fundo claro) no Android 15 ou mais novo.
- **Mensagem em português** quando o JSON não tem a lista `apps`.
- **Correção: senha do painel no formato `pbkdf2$`.** O Android dava erro ("Could not generate secret key") e a lista inteira era recusada; o mesmo podia acontecer ao confirmar um campo de senha vazio.
- **Correção:** `valor` fixo em `armazenamento` funcionava, mas o app avisava "chave não reconhecida".
- **Ler a senha das Configurações com a câmera**: botão no pop-up de senha, para código de barras e QR Code (`seguranca.telaConfiguracoes.botaoCamera`, padrão ligado). Aceita também a etiqueta do `codigoSha256`.
- **Correção: rodapé cortado no Android 15 ou mais novo.** No chat, o campo de mensagem e o botão de enviar ficavam em parte fora da tela. As telas do chat, "JSON do aparelho" e Documentação agora cabem entre as barras do Android e o teclado.
- **Lentidão dos sistemas e do app** (`monitoramento.lentidao`): mede o carregamento das páginas (separado em rede, servidor, arquivos e aparelho), as chamadas que os sistemas fazem por trás, os travamentos da página e do HubWeb, o tempo de abertura do app e quando o Android o fechou. O resumo vai na telemetria e o que passa do limite vira o evento `lentidao`. Também aparece em Configurações > Suporte e no painel. Sem o bloco na lista, nada é medido.
- **Gecko encerrado**: o motivo agora vem do registro do Android (antes, tudo aparecia como "pouca memória", até fechar o app). O sistema que cai na tela é reaberto sozinho; se cair de novo várias vezes, aparece um botão.
- **Correção: configuração da extensão interna do Gecko.** A resposta do app ia em um formato que o Gecko não entrega, e se perdia sem erro: a detecção de usuário, a injeção de valores e a medição de lentidão não recebiam a configuração nos sistemas abertos no Gecko. O acesso da extensão aos sites também passa a ser conferido a cada início.
- **O APK padrão passa a vir sem o Gecko**, que é baixado à parte: menos de 20 MB em vez de mais de 100. O Gecko é baixado da Mozilla, conferido por SHA-256, e pode ser removido. Atualizar o app aproveita o que já está no aparelho. O APK com o Gecko dentro continua existindo, com o nome **completo** (`-Pcompleto`).
- **Instalar e remover o Gecko** nas Configurações (Suporte), no painel de gerência e pelos comandos `instalarGecko` e `removerGecko`.
- **`atualizacao.gecko`**: `instalar` (a lista manda ter ou não ter), `espacoMinimoMb` (memória livre mínima para baixar; o valor preenchido nas Configurações do aparelho vale mais que o da lista), `somenteWifi` e `url` (servidor próprio).
- **Telemetria**: versão do Gecko em `dispositivo.gecko` e situação completa em `atualizacao.gecko`. Instalar ou remover envia a telemetria na hora.
- **Release**: traz o padrão (`HubWeb-<versão>.apk`) e o completo (`HubWeb-<versão>-completo.apk`). **Atenção:** quem atualiza da 1.0.35 ou anterior pode ficar sem o Gecko; para ele voltar sozinho, use `atualizacao.gecko.instalar: true` na lista. Os aparelhos da antiga variante sem Gecko passam para o padrão. `atualizacao.app.gecko`: `true` pede o completo e `false`, o padrão.
- **Gecko: abertura sem tela branca.** Enquanto a página não aparece, o app mostra "Abrindo…" e a etapa. Com o hub parado, o motor já fica pronto (**`sistemas.prepararGecko`**; sem a chave, só com 3 GB de RAM ou mais). Se a primeira conexão falhar, tenta de novo uma vez sozinho. O tempo de cada etapa aparece na telemetria e, no app padrão, em Configurações > Suporte.
- **Correção: apagar dados no Gecko.** A página nova espera a limpeza terminar; "apagar dados de todos os sistemas" passa a fechar as páginas do Gecko que estavam abertas; e a limpeza pedida com o Gecko parado, que antes se perdia, é feita quando ele inicia.
- **Correção**: o reset do aparelho não apaga mais o Gecko baixado.
- **Modelo de ameaças** (`THREAT_MODEL.md`): novos riscos dos comandos na resposta da telemetria, do APK já configurado, da localização em segundo plano e das notificações com resposta.
- **Telemetria só com o que mudou** (`telemetria.modo: "delta"`, `completoMinutos`) e **comprimida** (`telemetria.compactar`). Desligadas por padrão; o servidor precisa aceitar antes.
- **Perfil de abertura** (Baseline Profile) no build de release. O ganho ainda não foi medido.
- **Botão de acessibilidade** (`acessibilidade` em `sistemas` e no item): texto maior, alto contraste e botões maiores.
- **Impressão** (bloco `impressoras`, `imprimir` no item ou em `sistemas`): rede ou Bluetooth, a partir da página (`HubWebImprimir`) ou do novo comando `imprimir`. Falha gera o evento `impressao_falhou`. Não testada em impressora de verdade.
- **Mapa de falhas do Wi-Fi** (`monitoramento.cobertura`): um ponto por falha, com mapa no painel dos aparelhos. O servidor ganha `cobertura.js`, `COBERTURA_DIAS`, `MAPA_URL` e `MAPA_CREDITO`. Não testado com queda real de Wi-Fi.
- **Botão "Mais opções" na barra dos sistemas** (`barra.maisOpcoes`, `barra.principais`), desligado por padrão, e **`sistemas.barra`** como padrão da barra de todos os sistemas. Ainda não visto no Android.
- **Correção: botão flutuante sobre a barra dos sistemas.** Com a barra embaixo (`barra.posicao: "baixo"`), os botões flutuantes tapavam o último botão dela. Agora param acima da barra e, com ela escondida, não tapam o botão de mostrá-la. A posição escolhida pelo usuário continua guardada. Visto no emulador (WebView).
- **Correção: botões flutuantes um atrás do outro.** Quando a tela encolhia (teclado aberto ou barra embaixo), os que não cabiam paravam todos no mesmo ponto e só um aparecia. Agora ficam empilhados e voltam ao lugar quando a tela volta ao normal. Visto no emulador (WebView), com o teclado aberto; não testado no Gecko nem em aparelho.
- **Barra de atalhos para outros sistemas** (`sistemas.atalhos` e `atalhos` no item): ícones para trocar de sistema sem voltar ao hub, abrindo no lugar ou em pop-up, com o botão "Mais sistemas". Desligada por padrão. Conferida no emulador (WebView); não testada no Gecko nem em aparelho.
- **Correção: troca direta entre WebView e Gecko** (também ao abrir por notificação): o sistema anterior agora é pausado.
- **Correção: leitor de código depois de fechar um pop-up Gecko:** a digitação volta à página Gecko que estava embaixo.
- **Aviso de mensagem com a barra escondida**: o botão de mostrar a barra do sistema ganha um ponto vermelho quando há mensagem do chat não lida. Acima de 99, o número de não lidas aparece como "99+" e não cobre mais os três pontos do "Mais opções". A marcação de não lidas foi vista no emulador (WebView); não testada no Gecko, no chat pelo servidor nem em aparelho.
- **`-Pprova`**: compila o "HubWeb Prova", que se instala ao lado do HubWeb normal.

## [1.0.36] - 2026-12-21
- **O mínimo passa a ser o Android 8.** Aparelhos com Android 7 ficam na versão que têm.
- **Motor Gecko atualizado** da 139 para a 162, com as correções de segurança desde então.
- **JSON cifrado no aparelho**: a lista em vigor e as versões anteriores ficam cifradas com uma chave do Keystore. O que já estava guardado é migrado sozinho.
- **Gerência na rede** (bloco `gerencia`, ou Configurações > Suporte): painel no navegador e API para ver o estado, mandar comandos, capturar a tela, editar a configuração, instalar APK e consultar o histórico. Perfis de leitura, operador e administrador, tokens com validade, IPs permitidos, HTTPS com certificado do aparelho, código do autenticador e auditoria. Vem desligada. Veja `docs/10. gerencia.md`.
- **Formulário de sistemas** no painel: criar, editar, ordenar e remover sem escrever JSON.
- **`tools/gerencia-em-massa.ps1`**: comando, configuração ou APK para vários aparelhos em paralelo, com relatório.
- **Comandos novos** (lista, rotinas e gerência): `recarregarPagina`, `navegar`, `limparSistema`, `limparCache`, `encerrarSessao`, `recarregarLista`, `enviarTelemetria`, `mensagem`, `localizar`, `digitar`, `bloquearTela` e `desbloquearTela`.
- **`aparelho.grupo` e `aparelho.etiquetas`**: o `alvo` de um comando aceita `grupo:nome` e `etiqueta:nome`.
- **Webhooks** (`monitoramento.webhooks`): avisam um endereço na hora em que algo acontece.
- **Modo Local**: o aparelho pode usar um JSON próprio, editado nele, com conferência e versões anteriores.
- **Código do autenticador (TOTP)** para as Configurações (`seguranca.telaConfiguracoes.totp`), como alternativa à senha (vale um ou outro, no mesmo campo) ou junto dela, com códigos de reserva.
- **`monitoramento.telemetria.ajustarRelogio`**: acerta o relógio interno do app pela resposta da telemetria.
- **Injeção de cookies e localStorage** (`apps[].cookies` e `apps[].armazenamento`): valor fixo, da autenticação, de outro sistema, de variável ou de um endereço. O que é do colaborador fica só na memória.
- **Chat com canais**, na rede local e no servidor, cada um com senha, respostas, limpeza e visual próprios.
- **Chat: limpeza do histórico** (`conversa.limpeza`), **o que aparece na tela** (`conversa.tela`) e **visual** (`conversa.aparencia`: logo, cores, tema e CSS).
- **`conversa.redeLocal.ativo` e `conversa.servidor.ativo`** ligam cada modo separadamente.
- **Servidor do chat**: canais compartilhados, botão "Avisar todos" e API para outros sistemas (`TOKEN_API`). Atualize o contêiner; coletores com o app antigo continuam funcionando.
- **Correção**: a cada busca da lista, um sistema com `requer` ou `horarios` era tratado como mudado e recarregava, mesmo sem mudança.
- **Token do MDM no Keystore**, como o da lista.
- Organização interna: comandos, estado da telemetria, imagens da lista, leitor da lista e servidor HTTP saíram dos arquivos grandes; um teste abre a tela principal e usa a gerência de ponta a ponta.
- Bipar um código no hub que não confere com `codigoSha256` agora deixa uma linha no histórico (só o tamanho, nunca o conteúdo), para achar o motivo.
- **Correção: aparelho parado não recebia a lista nova**, nem no hub nem dentro de um sistema:
  - O app só buscava ao abrir ou ao voltar ao hub. Agora repete a cada `atualizacao.sistemas.repetirMinutos` (novo, padrão 15; 0 desliga); no hub, confere também as dicas e a versão do app.
  - Busca que falhava (por exemplo, com o Wi-Fi ainda voltando) só era tentada no gatilho seguinte. Agora tenta de novo em cerca de 5 min.
  - A lista baixada em segundo plano ficava guardada sem aparecer no app aberto. Agora aparece em até 15 s.
  - O botão de atualizar era ignorado enquanto uma busca automática esperava o `espalharSegundos`. Agora busca na hora.
  - Com `repetirMinutos: 0`, ainda busca quando a lista passa de `segundoPlanoHoras` (padrão 6 h) sem atualizar.
- **`tecladoBloqueio`** (`fechar` ou `desligar`, em `sistemas` ou no item): escolhe como o teclado `bloqueado` esconde o teclado. `fechar` (padrão) deixa o leitor que digita pelo método de entrada funcionar; `desligar` é o método antigo.
- **Correção do teclado `bloqueado`**: o leitor de código do coletor deixava de digitar, porque o modo tirava a conexão de entrada da página. Agora o teclado da tela é só fechado, e a digitação do leitor chega.
- **Token e chave de assinatura no Keystore**: ficam cifrados no aparelho; quem já tinha o valor em texto é migrado sozinho ao atualizar.
- **Senha com sal**: `senhaSha256`, `codigoSha256` e `pinSha256` aceitam também `pbkdf2$iterações$sal$hash` (PBKDF2-HMAC-SHA256), além do SHA-256 simples, que continua valendo.
- **Aviso de lista sem assinatura**: as Configurações mostram quando não há chave de assinatura, e a telemetria leva `lista.assinada`.
- Skills do projeto em `.claude/skills/`: `hubweb-arquiteto` (padrão e organização) e `hubweb-release` (ciclo de versão). As de segurança mobile (OWASP MASVS) ficam só na máquina.
- **Telemetria após atualizar**: o app envia uma telemetria logo depois de atualizado, mesmo sem reabrir (`telemetria.aposAtualizar`, padrão `true`; vai com `origem: "atualizacao"`).
- **Falha de atualização na telemetria**: `falhaAtualizacao` traz a versão, o erro e quando foi.

## [1.0.35] - 2026-12-12
- **Correção na atualização do app**: ao atualizar, o app consulta o GitHub de novo e instala a versão mais nova, sem passar antes pela que tinha encontrado. O botão **Verificar atualização do app** continua visível mesmo com uma atualização já disponível.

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
