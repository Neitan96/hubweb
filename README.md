# HubWeb

Launcher de URLs para Android (Kotlin + Compose). Lista de sistemas vinda de um JSON remoto, cada um abre num WebView restrito.

## Permissões
O Android não pede permissões na instalação. Algumas permissões do manifesto não geram pergunta ao usuário (`WAKE_LOCK`, para o áudio das notificações tocar com a tela apagada; `RECEIVE_BOOT_COMPLETED`, para a busca da lista depois de ligar o aparelho). O HubWeb pede todas na **primeira abertura**, de uma vez: localização (telemetria), câmera (sistemas que usam câmera) e, no Android 9 ou anterior, armazenamento (downloads). Não repete a cada início. O que o usuário negar volta a ser pedido sob demanda, quando o recurso for usado (se ele marcar "não perguntar de novo", só pelas configurações do Android: Apps → HubWeb → Permissões).

## Configuração gerenciada (MDM)
Com um MDM do Android Enterprise (Managed Google Play), o aparelho já pode sair configurado. O HubWeb declara duas chaves de configuração gerenciada (`res/xml/app_restrictions.xml`), que o console do MDM mostra como um formulário do app:

| Chave | Tipo | O que faz |
|---|---|---|
| `configUrl` | texto | URL (http ou https) do JSON com a lista de sistemas |
| `token` | texto | Token Bearer da lista (enviado só por HTTPS); opcional |

- Quando o MDM define a `configUrl`, ela **vale no lugar da digitada** nas Configurações, e o campo fica travado (o `token`, igual). Sem valor no MDM, vale o que o usuário digitou, como sempre.
- O app lê a configuração ao abrir e **quando o MDM a altera** (sem reabrir): ao mudar, ele busca a lista na hora.
- O aparelho que já recebe a URL pelo MDM abre direto no hub, sem passar pelo primeiro setup. A senha de administração continua vindo da própria lista (`senhaSha256`).
- **Como cadastrar:** no console do MDM, abra o HubWeb (app privado do Managed Google Play, ou o APK enviado pelo MDM) e use a configuração gerenciada de apps; os campos "URL da lista (JSON)" e "Token da lista" aparecem sozinhos. Os nomes exatos das chaves são `configUrl` e `token`.
- **Device owner:** se o MDM é o device owner do aparelho, o HubWeb não pode ser (o kiosk que trava de verdade vem do MDM). Nesses aparelhos, ponha `atualizacao.app.ativo: false` na lista e deixe o MDM atualizar o app.

## Documentação dentro do app
Em **Configurações** (precisa da senha de administração) há os botões **Documentação do JSON e do app** e **Exemplo de JSON**. Eles mostram este README e o `exemplo-apps.json`, sem precisar de internet; o exemplo tem um botão para copiar. Os dois arquivos são copiados do projeto para o app a cada build, então o app mostra sempre o texto do repositório.

## Primeiro uso
1. Abra o app. Sem senha ainda, ele abre direto nas **Configurações**: informe a **URL do JSON** (e o token, se houver) e salve. Com MDM, a URL e o token podem vir da **configuração gerenciada** (veja a seção acima) e este passo some.
2. A lista é buscada em segundo plano, conforme a regra `atualizacao.lista` do JSON (padrão: ao abrir o app, no mínimo a cada 60 s). Se a URL cair, vale o último JSON válido em cache.
3. A senha de administração **vem do JSON** (raiz): `senhaSha256` (SHA-256 em hex, recomendado) ou `senha` (texto). O app guarda só o hash, para valer offline. Depois que a primeira lista com senha chega, as configurações passam a exigi-la. Se uma lista vier sem senha, a última continua valendo. Não há troca de senha no app: para mudar, altere o JSON. 5 erros bloqueiam por 5 min.
   - Sem senha no JSON, as configurações ficam abertas a qualquer um.
   - O hash de uma senha curta pode ser descoberto por força bruta; use uma senha longa e HTTPS com token.
   - Se o seu servidor monta o JSON na hora, guarde a senha como segredo no servidor e responda só com o hash.

## Onde hospedar o JSON e receber os envios
O HubWeb só precisa de endereços HTTP(S); como servi-los é escolha sua:

- **Lista de sistemas** (`GET`): qualquer arquivo estático (servidor web, bucket, repositório) ou um serviço que monte o JSON na hora (por exemplo, juntando um arquivo por sistema). Aceita um token no cabeçalho `Authorization: Bearer ...`.
- **Dicas** (`GET`): opcional, mesmo formato de servidor. Veja "Dicas".
- **Telemetria e eventos** (`POST`): opcionais; um único endpoint pode receber tudo. Veja "Payloads".
- Quem monta o JSON dinamicamente deve tirar as chaves `_doc` antes de responder e nunca devolver senha em texto: gere o hash com `echo -n "minha-senha" | sha256sum` (Linux/macOS) ou `Get-FileHash` / `[BitConverter]` no PowerShell.

## Validar os exemplos
O script `tools\validar-chaves.ps1` confere que `exemplo-apps.json` e `exemplo-dicas.json` são JSON válido, que trazem **todas** as chaves que o app lê (e nenhuma que ele não lê) e que toda chave tem a sua `_doc`. Rode depois de mudar o que o app aceita (e atualize a lista de chaves no começo do script):

```
powershell -ExecutionPolicy Bypass -File tools\validar-chaves.ps1
```

## Documentação dentro do próprio JSON (chaves `_doc`)
Os exemplos (`exemplo-apps.json` e `exemplo-dicas.json`) são **autodocumentados**: ao lado de cada chave existe a chave `<nome>_doc` com a explicação (o significado, os valores aceitos e o padrão). Exemplo:

```json
"permitirCamera": true,
"permitirCamera_doc": "true libera a câmera para a própria página (padrão false)."
```

- **O app ignora toda chave terminada em `_doc`** (e a chave `_doc`, que documenta o objeto que a contém). Dá para deixá-las no JSON de produção sem efeito algum, mas elas aumentam o arquivo: com muitos aparelhos, **tire-as antes de responder**. Se o seu servidor monta a resposta dinamicamente, remova essas chaves nela.
- A documentação de uma chave aparece na **primeira vez** em que ela é usada no arquivo; as repetições, nos itens seguintes de `apps`, não repetem o texto.
- Uma chave `_doc` **sem** a chave correspondente documenta uma opção que o exemplo não liga de propósito (por exemplo `modoKiosk_doc`, `senhaSha256_doc`, `icone_doc`), para quem copiar o arquivo inteiro não forçar o kiosk nem trocar a senha.
- Copie o exemplo e apague o que não usar. A aba **Exemplo de JSON** das Configurações mostra o arquivo com todas as explicações.

## Formato do JSON
Veja `exemplo-apps.json`. A raiz pode ser `{"apps":[...]}` ou direto um array.

Na raiz (só no formato objeto) também vale `fundoUrl`: URL de uma imagem (PNG/JPG/WebP, até 15 MB) usada como plano de fundo do launcher. Ela é centralizada, reduzida só se for maior que a tela (nunca ampliada), baixada uma vez e guardada no aparelho; só baixa de novo quando a URL muda. Sem o campo, o fundo é removido. O token só é enviado se a imagem estiver no mesmo servidor da lista, por HTTPS.

`rotinas` (raiz): comandos que o próprio aparelho executa num horário programado (veja "Rotinas programadas"). `atualizacaoAutoPadrao` (raiz): atualização automática para todos os sistemas que não definem a própria (veja "Atualização automática dos sistemas").

`modoKiosk` (raiz): `true` ou `false` **obriga** o modo kiosk e trava a chave nas configurações do app. Ausente, `null` ou vazio devolve a escolha para o app. Vale o da última lista recebida (fica em cache se a URL cair) e é aplicado assim que a lista chega.

Campos de cada item de `apps`:

| Campo | Obrigatório | Padrão | Descrição |
|---|---|---|---|
| `nome` | sim | | Nome exibido |
| `urlInicial` | sim | | Página inicial (botão "início" volta para ela) |
| `urlPermitida` | não | `host-da-urlInicial/*` | Glob (`*` e `?`) contra `host/caminho`; string (separada por vírgula) ou array. Qualquer navegação fora é bloqueada |
| `icone` | não | inicial do nome | Imagem em base64 (PNG/JPG), com ou sem `data:...;base64,` |
| `permitirCopiarColar` | não | `false` | Libera seleção, copiar, recortar e colar |
| `permitirHttp` | não | `false` | Aceita `http://` (senão só `https://`) |
| `ordem` | não | 0 | Ordenação dentro do grupo |
| `grupo` | não | | Agrupa com cabeçalho no launcher |
| `orientacao` | não | `auto` | `auto`, `retrato` ou `paisagem` (travam a tela, sem girar nem ficar de cabeça para baixo), `retrato-sensor` ou `paisagem-sensor` (mantêm o eixo, mas giram 180° conforme o aparelho). Vale também no Gecko |
| `userAgent` | não | padrão do WebView | User-Agent customizado |
| `zoom` | não | 100 | Zoom do texto em % (50–300) |
| `permitirCamera` | não | `false` | Câmera para o site (leitura de código por câmera) |
| `permitirUpload` | não | `false` | Seletor de arquivos |
| `permitirDownload` | não | `false` | Downloads |
| `hub` | não | `true` | Mostra o item como cartão no launcher |
| `flutuante` | não | `false` | Também (ou só) um botão flutuante com popup (veja "Botões flutuantes") |
| `flutuanteObrigatorio` | não | `false` | Com `flutuante`: `true` trava o botão ligado; `false` deixa o usuário escolher |
| `flutuanteInicial` | não | `false` | Com `flutuante` opcional: o botão já vem ligado na primeira vez que o item aparece na lista (`true`) ou desligado (`false`) |
| `flutuanteTravado` | não | `false` | Com `flutuante`: `true` **trava a posição** do botão: o usuário não consegue arrastá-lo e ele fica em `flutuantePosicao` |
| `flutuantePosicao` | não | `"inferior-direita"` | Onde o botão travado fica: um canto (`"inferior-direita"`, `"inferior-esquerda"`, `"superior-direita"`, `"superior-esquerda"`, `"meio-direita"`, `"meio-esquerda"`) ou `{ "x": 0.9, "y": 0.8 }` (fração da área livre da tela, de 0 a 1). Só vale com `flutuanteTravado` |
| `barra` | não | tudo visível | Objeto com `visivel`, `voltar`, `atualizar` e `inicio`: barra já aberta ou oculta e quais botões ela tem (veja "Personalização do hub e da barra dos sistemas") |
| `leitorCamera` | não | `false` | Mostra na barra do item um botão para ler código de barras/QR pela câmera (veja "Leitor de código pela câmera") |
| `leitorSufixo` | não | `"enter"` | O que enviar depois do código: `"enter"`, `"tab"` ou `""` (nada) |
| `motor` | não | `motorPadrao` da raiz (senão `"webview"`) | **Protótipo.** O `motorPadrao` (campo `"motorPadrao": "gecko"` na raiz do JSON) vale para todos os apps; o `motor` do app vence. `"gecko"` abre o sistema no Firefox embutido (GeckoView), para aparelhos cujo WebView do sistema é antigo demais. `"auto"` escolhe sozinho, aparelho por aparelho: usa o Gecko só quando a versão principal do WebView é menor que `webviewMinimo` (campo na raiz do JSON, padrão `80`) e o WebView normal no resto; se a versão não puder ser lida, fica no WebView. A versão do WebView de cada aparelho vai na telemetria em `dispositivo.webview`. O Gecko vai em todas as builds (APK ~50 MB maior; só arm64: em outros aparelhos, ou numa build sem Gecko, `gradlew assembleRelease -PsemGecko` ou `atualizacao.app.gecko: false`, o item abre no WebView normal). No Gecko funcionam: barra configurável, detecção de usuário (menos o tipo `cookie`), leitor físico do coletor, upload, download (vai para Downloads), câmera (`permitirCamera`) e janelas `alert`/`confirm`/`prompt`; ainda faltam o botão do leitor por câmera (`leitorCamera`) e o login por crachá |
| `barra.posicao` | não | `"topo"` | Onde fica a barra do sistema (launcher, voltar, atualizar, início): `"topo"` ou `"baixo"`. Igual no WebView e no Gecko (junto de `barra.visivel`, `barra.voltar`, `barra.atualizar`, `barra.inicio`) |
| `recarregarAoMudar` | não | `true` | Se a `urlInicial` tem variáveis (`{usuario}`, `{ssid}`, `{nome}`, `{versaoLista}`...), volta à `urlInicial` quando o valor de alguma delas muda. Variáveis que mudam o tempo todo (`bateria`, `carregando`, `sinalDbm`, `ramLivreMb`, `armazenamentoLivreMb`, `hora`, `data`, `lat`, `lon`, `sistemaAnterior`) são ignoradas na comparação. Verifica a cada 15 s. `false` desliga |
| `atualizacaoAuto` | não | desligada | Recarrega a página do sistema sozinha de tempos em tempos, e pode deixar o usuário ligar/desligar. Objeto (ou número de minutos, `true`/`false`); todas as chaves, o padrão da raiz (`atualizacaoAutoPadrao`) e o botão do usuário em "Atualização automática dos sistemas" |
| `pagina` | não | `0` (automática) | Número da página do hub (1, 2, 3...) em que o cartão aparece, quando o hub tem páginas. Se algum item tiver `pagina`, as páginas seguem esses números (item sem `pagina` vai para a 1). Veja `aparencia.itensPorPagina` |
| `pacote` | não | | Nome do pacote de um **app instalado no aparelho** (ex.: `com.android.chrome`). O cartão aparece no hub e abre esse app no lugar de uma URL (o item não precisa de `urlInicial`). O ícone é o do próprio app, ou o `icone` em base64. Valem `horarios`, `pin`, `autenticar` e o bloqueio do aparelho. Também pode ser **botão flutuante** (`flutuante: true`, com `flutuanteObrigatorio`, `flutuanteInicial`, `flutuanteTravado` e `flutuantePosicao`): o botão é um **atalho** que abre o app em tela cheia (o Android não deixa mostrar um app dentro de um popup) e só aparece dentro do HubWeb. Com `hub: false` fica só o botão; sem `flutuante`, é sempre cartão do hub. Se o app não estiver instalado, mostra um aviso (o texto é `avisoNaoInstalado`, opcional). No kiosk com device owner, o pacote é liberado para abrir. O app abre **fora do HubWeb**: o evento `app_aberto` (com `dados.pacote`) sai ao abrir e, ao voltar, o tempo fora entra no `uso` da telemetria e no evento `app_fechado` (veja `medirTempo`) |
| `autenticar` | não | `false` | `true` faz o sistema só abrir depois de o colaborador se identificar (veja "Autenticação do colaborador"). Também vale listar o nome em `autenticacao.sistemas` |
| `uso` | não | segue o bloco `uso` | `false` não registra o uso deste sistema; ou `{"ativo", "ociosoSegundos", "movimento"}` para limites próprios (veja "Registro de uso") |
| `lembrarColaborador` | não | segue `autenticacao.lembrar` | `true` ou `false`: lembra (ou não) o colaborador que se identificou para abrir este sistema entre aberturas do app (veja "Lembrar o colaborador" em Autenticação) |
| `medirTempo` | não | `true` | Só em apps do aparelho (`pacote`): conta o tempo fora do HubWeb desde que o app foi aberto até o usuário voltar, soma ao `uso` da telemetria (pelo nome do item) e manda o evento `app_fechado` (`dados.segundos`, `dados.pacote`). `false` desliga a contagem (`app_aberto` continua). Mede o tempo longe do HubWeb, não só dentro do app; se o Android encerrar o HubWeb nesse intervalo, a medida se perde |

## Configurações do app
- URL do JSON e token (Bearer, enviado só por HTTPS)
- Timeout de inatividade e quantidade de sistemas abertos: **vêm da lista** (veja "Inatividade e sistemas abertos"); as Configurações só os mostram, junto com a RAM detectada
- Modo kiosk (padrão desligado)
- Alterar senha / Encerrar o HubWeb

## Lista por aparelho (mesma URL)
A **lista** e as **dicas** são buscadas com **POST**, e o corpo traz os dados do aparelho, com os mesmos nomes e valores da chave `dispositivo` da telemetria:

```json
{ "dispositivo": { "nome": "COLETOR-07", "nomeApp": "Expedição 07", "id": "9f3a...", "serial": "7C1E94B0A25D3F68", "modelo": "Zebra TC52", "android": "11", "app": "1.0.7", "webview": "126.0.6478.122" } }
```

- **`nome`**, **`id`** (identificador estável do aparelho), **`modelo`**, **`android`** (versão) e **`app`** (versão do HubWeb). Vai com `Content-Type: application/json` e o `Authorization: Bearer` de sempre.
- O servidor pode usá-los para devolver uma lista (e dicas) diferente por aparelho, na mesma URL. Quem não os usa devolve a mesma lista para todos.
- **O endereço da lista e o das dicas precisam aceitar POST** (e a resposta continua sendo o JSON). Um servidor que só aceita GET devolve erro, e o aparelho fica com a última lista que já tem. Atenção a redirecionamentos (301/302): o Android os refaz como GET.
- Os dados vão ao servidor que você configurou; o `id` e o `nome` identificam o aparelho, então use HTTPS.

### Integração com o Urmobo MDM
Se o app **Urmobo MDM** (`com.urmobo.mdm`) estiver instalado, o HubWeb pede a ele (ao abrir o app, no máximo uma vez por minuto) os dados do cadastro do aparelho. Quando o Urmobo responde, o objeto `dispositivo` da telemetria e do POST da lista ganha:

```json
"urmobo_nome": "COLETOR-07", "urmobo_id": "...", "urmobo_serial": "...", "urmobo_imei": "...",
"urmobo_dados": { "Setor": "Estoque", "Unidade": "Matriz" }
```

- `urmobo_nome` é o nome do cadastro no painel do Urmobo; **não substitui** o `nome` (o do Android). `urmobo_dados` são os dados auxiliares do cadastro, por descrição.
- Sem o Urmobo instalado, ou antes da primeira resposta, essas chaves não vão. A resposta fica guardada, então o POST seguinte já as leva.
- As mesmas informações valem como variáveis da `urlInicial` (`{urmoboNome}`, `{urmoboId}`, `{urmoboSerial}`, `{urmoboImei}`, `{urmoboDado:descrição}`; veja a tabela de variáveis).
- O token da entidade que o Urmobo também devolve não é guardado nem enviado.
- `urmobo_resposta_ms` (em `dispositivo`) é quanto o Urmobo levou para responder à última pergunta, em milissegundos.
- A última resposta fica guardada no aparelho (sobrevive ao fechar o app). Na **primeira** vez, com o Urmobo instalado e nada guardado, a telemetria de abertura espera a resposta por até 10 s e sai assim que ela chega; nas demais, envia na hora.

### Valor alternativo `{a|b|"texto"}`
Na `urlInicial` e no `rodape`, uma variável pode ter alternativas separadas por `|`: vale a **primeira com valor** (vazio conta como sem valor). Um texto entre aspas encerra a cadeia:

| Exemplo | Resultado |
|---|---|
| `{urmoboNome\|nome}` | O nome do cadastro no Urmobo; se não houver, o nome do aparelho |
| `{urmoboNome\|nome\|modelo}` | Mais uma alternativa: o modelo |
| `{urmoboNome\|"sem nome"}` | O nome no Urmobo, ou o texto "sem nome" |
| `{usuario:Sistema X\|nome}` | O login no sistema X; se não houver, o nome do aparelho |

Nomes aceitam `urmobo_nome` ou `urmoboNome` (maiúsculas e `_` não importam). Num bloco sem nenhum nome conhecido, o texto fica como escrito. Nas URLs o valor sai codificado; no rodapé, `{ip}` sem rede mostra "sem rede" (a menos que haja alternativa).
- A imagem de fundo e o logo continuam sendo baixados com GET.

## Abrir um sistema ao entrar no app
O bloco opcional `abrirAoEntrar` abre um sistema sozinho, em vez de parar no hub:

```json
"abrirAoEntrar": { "sistema": "Webmail", "url": "https://mail.exemplo.com/caixa-de-entrada", "quando": "iniciar" }
```

- **`sistema`**: o `nome` de um item de `apps`. Também vale só o nome: `"abrirAoEntrar": "Webmail"`. Nome que não existe na lista: nada é aberto.
- **`url`** (opcional): a página em que o sistema abre, no lugar da `urlInicial`. Aceita as mesmas variáveis da `urlInicial` e só vale se casar com o `urlPermitida` do sistema; senão abre na `urlInicial`.
- **`quando`**: `"iniciar"` (padrão) abre só quando o app é aberto; `"sempre"` abre toda vez que o app volta ao primeiro plano.
- **Só age no hub:** não tira o usuário das Configurações nem de um sistema que ele já está usando. Depois que ele volta ao hub (Voltar ou timeout de inatividade), o sistema não abre de novo até a próxima entrada.
- Na primeira abertura sem lista em cache, abre assim que a lista chega. Sistemas com crachá obrigatório pedem o crachá, como ao abrir pelo hub.

## Limpar o cache de um sistema (pelo usuário)
`"permitirLimparCache": true` em um item de `apps` deixa o usuário **segurar o cartão do sistema no hub por 3 segundos** para apagar o cache e os dados dele: cookies e armazenamento dos endereços do sistema (`urlInicial` e `urlPermitida` sem curinga no início), o cache do navegador e a sessão aberta na memória. Um aviso confirma e o sistema abre do zero na próxima vez; quem estava logado nele é deslogado (gera evento de logout, se a detecção for por evento) e o app envia o evento `alerta` com `fonte` `cache_limpo`. Toque curto continua abrindo o sistema. Só funciona com o aparelho no hub. No WebView o cache do navegador é um só para o app, então sai inteiro; cookies e dados saem só dos endereços do sistema. Padrão `false`.

## Comandos remotos
O bloco `comandos` da lista manda o aparelho fazer algo uma vez. Como a lista é buscada por POST, o servidor pode devolver comandos só para o aparelho que perguntou (pelo `id` ou `serial` do corpo), ou usar `alvo`.

```json
"comandos": [
  { "id": "2026-12-05-limpar", "tipo": "limparDados" },
  { "id": "abrir-webmail", "tipo": "abrirSistema", "sistema": "Webmail", "url": "https://mail.exemplo.com/caixa-de-entrada", "alvo": "COLETOR-07" }
]
```

- **`id`**: cada id roda **uma vez** em cada aparelho (guardado no aparelho); troque o id para rodar de novo. Pode continuar na lista sem repetir.
- **`tipo`**: `reiniciarApp` (recria a tela e solta os sistemas da memória), `limparDados` (cookies, armazenamento e cache dos sistemas, WebView e Gecko; desloga os usuários detectados), `atualizarApp` (verifica e instala a versão nova, no aparelho em que a instalação for possível), `abrirSistema` (abre `sistema`, em `url` se informada; só com o aparelho livre no hub) e `voltarAoHub`.
- **`alvo`** (opcional): só o aparelho com esse nome (do Android ou do app), id ou serial obedece.
- Para um comando que **se repete** num horário (todo dia, data fixa, intervalo), use as "Rotinas programadas" (abaixo).
- **Resposta:** cada comando executado volta como evento `comando` (`fonte` = o `id`; bloco `erro` com `categoria: "comando"`, `tipo` e `resultado`: `ok`, `verificando`, `aparelho em uso`, `sistema não encontrado ou fora do horário` ou `erro: ...`).

## Registro de uso

Com o bloco `uso` na raiz da lista, o aparelho registra **cada período de uso**: o que estava na tela, quando começou, quando terminou e quanto dele houve atividade. Sem o bloco, nada é registrado. **O texto digitado nunca é guardado**, só a quantidade de interações. Como é monitoramento de pessoas, avise os usuários (LGPD).

```json
"uso": { "ativo": true, "batimentoSegundos": 10, "envioSegundos": 300, "ociosoSegundos": 60,
         "movimento": true, "paradoSegundos": 30, "retencaoDias": 30, "hub": true, "url": null, "token": null }
```

| Chave | Padrão | O que faz |
|---|---|---|
| `ativo` | `true` | `false` desliga |
| `url` / `token` | os da telemetria | Destino próprio (só https). Sem telemetria, usa o dos eventos |
| `batimentoSegundos` | 10 | Intervalo da gravação no aparelho (5 a 300): o máximo que se perde se o app for encerrado |
| `envioSegundos` | 300 | Intervalo do envio (30 a 86400); também envia ao abrir o app |
| `ociosoSegundos` | 60 | Sem interação por mais que isso, deixa de contar como ativo (5 a 3600) |
| `movimento` / `paradoSegundos` | `true` / 30 | Mede pelo acelerômetro o tempo com o aparelho parado |
| `retencaoDias` | 30 | Quanto tempo um registro não enviado é guardado (1 a 365) |
| `hub` | `true` | Registra também o tempo no hub |

No item de `apps`: `"uso": false` não registra o sistema; `"uso": {"ociosoSegundos": 300, "movimento": false}` muda os limites só dele (painéis, por exemplo).

**Quando um registro começa e termina.** Começa quando algo vai para a tela e termina na troca (`motivo`): `trocou` (outro sistema, hub, configurações), `trocou_usuario`, `saiu_do_app`, `tela_apagada`, `suspenso` (o aparelho dormiu), `voltou` (voltou de um app do aparelho), `desligado` (a lista tirou o registro) ou `interrompido` (o app foi encerrado; vale o último batimento). Abrir o leitor de código ou o seletor de arquivos não encerra o período.

**Envio** (`tipo: "uso"`). Vai tudo o que está pendente, em lotes de até 500, mais o período em andamento (`aberto: true`):

```json
{ "tipo": "uso", "payload": { "timestamp": "2026-12-02T13:15:30Z", "dispositivo": { "id": "9f3a...", "nome": "COLETOR-07" },
  "registros": [ { "id": "8f2c1a...", "tipo": "sistema", "sistema": "WMS", "pacote": null,
    "inicio": "2026-12-02T13:00:00Z", "fim": "2026-12-02T13:15:30Z", "segundos": 930,
    "segundosAtivos": 410, "segundosParado": 380, "maiorPausa": 245,
    "toques": 87, "teclas": 12, "digitacoes": 34, "leituras": 12,
    "usuario": "joao", "colaborador": { "codigo": "12345", "nome": "João", "login": "joao", "desde": "2026-12-02T12:58:00Z" },
    "aberto": true, "motivo": null } ] } }
```

| Campo do registro | Descrição |
|---|---|
| `id` | Único por período. O servidor **insere se for novo e atualiza se já existir** |
| `tipo` | `sistema`, `flutuante` (popup), `app` (app do aparelho), `hub` ou `configuracoes` |
| `inicio` / `fim` | UTC, pela hora do servidor; a duração vem do relógio interno, que não muda se alterarem a data |
| `segundos` | Tempo na tela |
| `segundosAtivos` | Parte com interação (cada uma vale por `ociosoSegundos`) |
| `segundosParado` | Parte com o aparelho sem se mexer; `null` sem acelerômetro ou com `movimento: false` |
| `maiorPausa` | Maior intervalo sem interação, em segundos |
| `toques`, `teclas`, `digitacoes`, `leituras` | Contagens: toques, teclas físicas (inclui leitor em modo teclado), alterações em campos pelo teclado da tela, leituras (câmera ou Ctrl+V do coletor) |
| `usuario` / `colaborador` | Usuário detectado no sistema (se houver detecção) e colaborador identificado |
| `aberto` | `true` = ainda em andamento |

O aparelho **só apaga um registro quando o servidor responde 2xx**; por isso o receptor precisa gravar o tipo `uso` antes de você ligar o bloco. Reenvios são normais: use o `id`.

```sql
INSERT INTO hubweb_uso (id, dispositivo, sistema, inicio, fim, segundos, aberto) VALUES (...)
ON CONFLICT (id) DO UPDATE SET fim = EXCLUDED.fim, segundos = EXCLUDED.segundos, aberto = EXCLUDED.aberto
WHERE hubweb_uso.aberto AND EXCLUDED.segundos >= hubweb_uso.segundos;
```

**Limites.**
- Em apps do aparelho (`pacote`) só há a duração (os campos de interação vão `null`); se o Android encerrar o HubWeb enquanto o outro app está na frente, o registro fecha no último batimento.
- No motor Gecko, o toque conta, mas a digitação pelo teclado da tela não.
- Quem só lê a tela aparece como não ativo.
- O movimento é um indício: um aparelho preso num suporte fica parado mesmo em uso.
- Apagar os dados do app ou desinstalar perde o que não foi enviado.

A telemetria traz o bloco `registroUso` (`ativo`, `pendentes`, `ultimoEnvioEm`, `erro`). Isto é separado do bloco `uso` da telemetria, que continua somando o tempo por sistema.

## Rotinas programadas

O bloco `rotinas` da lista faz o **próprio aparelho** executar um comando sozinho, num horário programado: todo dia numa hora, numa data e hora fixas ou com intervalo fixo. Usa os mesmos comandos de `comandos` (veja acima), mas em vez de rodar uma vez, repete conforme a programação. Tudo vem do JSON; o aparelho não precisa falar com o servidor na hora.

```json
"rotinas": [
  { "id": "limpar-noite", "tipo": "limparDados", "diario": "23:30", "dias": "seg-sab", "somenteOcioso": true },
  { "id": "natal", "tipo": "abrirSistema", "sistema": "Intranet", "url": "https://intranet.exemplo.com/natal", "em": "2026-12-25 08:00" },
  { "id": "atualizar-app", "tipo": "atualizarApp", "cadaMinutos": 720 }
]
```

| Chave | Padrão | O que faz |
|---|---|---|
| `id` | | **Obrigatório.** Nome único da rotina (até 80 caracteres). O aparelho guarda por ele quando ela rodou pela última vez; trocar o `id` recomeça do zero |
| `tipo` | | **Obrigatório.** `reiniciarApp`, `limparDados`, `atualizarApp`, `abrirSistema` ou `voltarAoHub` (veja "Comandos remotos") |
| `sistema`, `url` | | Para `abrirSistema`: o sistema da lista e, opcional, a página em que abre |
| `alvo` | todos | Só o aparelho com esse nome, id ou serial executa |
| `ativo` | `true` | `false` desliga a rotina sem apagá-la |
| `diario` | | **Todo dia** neste horário (`"23:30"`) ou nestes (`["08:00", "18:30"]`). Hora local do aparelho |
| `dias` | todos | Dias da semana do `diario`: `"seg-sex"`, `"seg,qua,sex"` ou lista (`dom` a `sab`) |
| `em` | | **Data e hora fixas** (`"2026-12-25 08:00"`, ou uma lista). Cada uma roda uma vez. Uma data que já tinha passado quando o aparelho viu a rotina não roda |
| `cadaMinutos` | | **Intervalo fixo** em minutos (1 a 10080) desde a última execução. A primeira conta desde que o aparelho viu a rotina |
| `aoIniciar` | `false` | Com `cadaMinutos`: `true` roda já na primeira vez que o aparelho vê a rotina |
| `de`, `ate` | sem limite | A rotina só vale nesse período (`"2026-12-01"` ou `"2026-12-01 08:00"`; `ate` sem hora vale até o fim do dia) |
| `horarios` | a qualquer hora | Janelas em que ela pode rodar, no mesmo formato de `horarios` de um sistema (`de`, `ate`, `dias`, `horaInicio`, `horaFim`) |
| `tolerarMinutos` | `15` | Até quanto tempo depois do horário marcado ainda executa (0 a 1440). Cobre o app fechado ou o aparelho em uso; passou disso, perde a vez |
| `somenteOcioso` | `false` | Espera o aparelho ficar parado antes de executar (dentro da tolerância). Use em `reiniciarApp` e `limparDados` para não derrubar quem está trabalhando |
| `ociosoSegundos` | `60` | Tempo sem toque exigido por `somenteOcioso` (0 a 3600) |

`diario`, `em` e `cadaMinutos` podem ser combinados na mesma rotina.

Cuidados:
- **Só roda com o app aberto em primeiro plano** (a conferência é a cada 15 s). Em aparelho kiosk isso é o normal; se o app estava fechado no horário, a `tolerarMinutos` decide se ainda roda ao voltar.
- `abrirSistema` só funciona com o aparelho no hub: se ele estiver em uso, a rotina tenta de novo a cada 15 s até acabar a tolerância.
- O horário vem do relógio do aparelho **sincronizado com o servidor** (veja `seguranca.relogio`), no fuso do Android.
- **Resposta:** cada execução volta como evento `comando` (`fonte` = o `id`; bloco `erro` com `categoria: "rotina"`, `tipo`, `resultado` e `agendadoPara`). O histórico do aparelho registra `rotina <id> · <tipo> → <resultado>`. A telemetria traz `comandos.rotinas` com `total`, `ativas`, `ultima` e `proxima` (id e horário da próxima).

## Alertas do aparelho
```json
"alertas": { "bateriaPercentual": 15, "armazenamentoMb": 500 }
```
Quando a bateria cai a `bateriaPercentual` ou menos fora do carregador, ou o armazenamento livre fica abaixo de `armazenamentoMb`, o app envia **uma vez** o evento `alerta` (`fonte` `bateria_baixa` ou `armazenamento_baixo`, `erro.detalhe` com o valor). Só repete depois que a condição se normalizar (bateria 5 pontos acima ou carregando; armazenamento 20% acima). `0` desliga cada um. Confere a cada 15 s com o app aberto.

## Eventos sem rede (fila)
Eventos de usuário, de erro, alertas e respostas de comandos que não saírem por falta de rede ou erro do servidor ficam **guardados no aparelho** (até 200; os mais antigos caem) e são reenviados, em ordem, quando o app volta a conseguir enviar (a cada telemetria e depois de qualquer envio bem-sucedido). O `timestamp` é o do momento do evento. Resposta 4xx (recusado) descarta o evento.

## Assinatura da lista
Para o aparelho só aceitar listas vindas do seu servidor, defina uma chave nas Configurações ("Chave de assinatura da lista") ou, no build da empresa, `chave=` em `empresa.properties`. Com chave, o servidor precisa mandar o cabeçalho **`X-HubWeb-Assinatura`** com o **HMAC-SHA256 em hexadecimal do corpo** da resposta, usando a chave. Lista sem assinatura ou adulterada é recusada (o erro aparece nas Configurações e o app segue com o cache). Vale para a lista, não para as dicas.

```powershell
# exemplo de assinatura (PowerShell): HMAC-SHA256 hex do arquivo apps.json com a chave
$h = [System.Security.Cryptography.HMACSHA256]::new([Text.Encoding]::UTF8.GetBytes("segredo-compartilhado"))
($h.ComputeHash([IO.File]::ReadAllBytes("apps.json")) | ForEach-Object { $_.ToString("x2") }) -join ""
```

## PIN por sistema
Em um item de `apps`: `"pinSha256": "<sha256 hex>"` (ou `"pin": "1234"`, que o app guarda só como hash) faz o app pedir o PIN antes de abrir o sistema, pelo hub, pelo botão flutuante ou por `abrirAoEntrar`. `pinValidadeMinutos` (padrão `0`) diz por quanto tempo um PIN digitado vale; o timeout de inatividade cancela os PINs liberados. 5 erros bloqueiam os PINs por 5 minutos. Para aparelho compartilhado, combine com `timeoutInatividadeMinutos`.

O limite de erros é configurável em `seguranca.pin`: `tentativasMaximas` (1 a 50; padrão 5) PINs errados seguidos bloqueiam **todos** os PINs por `bloqueioMinutos` (1 a 1440; padrão 5).

## Autenticação do colaborador
Bloco `autenticacao` da raiz. O colaborador **se identifica** (digita a matrícula, lê o crachá pela câmera ou com o leitor do coletor, que digita o código e manda Enter) para usar o app inteiro ou só certos sistemas. O exemplo documentado está em `exemplo-apps.json`.

```json
"autenticacao": {
  "app": true,
  "sistemas": ["ERP"],
  "url": "https://api.exemplo.com/hubweb/entrada",
  "semRede": "negar",
  "sessaoMinutos": 480,
  "inatividadeMinutos": 10
}
```

- **O que exige a identificação:** `app: true` (a tela de entrada fica no lugar do hub; os botões flutuantes e a calculadora ficam escondidos até entrar), a lista `sistemas` (por nome) ou `autenticar: true` no item. As Configurações continuam com a senha de administração (e a engrenagem ou os toques no logo funcionam na tela de entrada).
- **Como o código é conferido:** com `url`, o app faz **POST** com os dados do aparelho (o mesmo corpo da lista) mais `codigo` (e `sistema`, ao abrir um sistema). A resposta é `{"ok": true, "nome": "Maria Silva", "login": "maria.silva"}` ou `{"ok": false, "mensagem": "Crachá não cadastrado"}`; HTTP 2xx sem `ok` vale como aceito, `4xx` é recusa e `5xx` ou falta de rede seguem `semRede` (`negar`, o padrão, ou `permitir`, que aceita o código). Sem `url`, vale a lista local `codigos` (`[{codigo, nome}]`); sem os dois, qualquer código identifica (só registra quem é).
- **Tentativas:** `tentativasMaximas` (padrão 5) códigos recusados seguidos bloqueiam a entrada por `bloqueioMinutos` (padrão 5), com o alerta `autenticacao_bloqueada`. Falta de rede não conta como tentativa.
- **Sessão:** `sessaoMinutos` (0 = sem prazo) e `inatividadeMinutos` (0 = não sai) encerram a identificação e fecham os sistemas. O botão **Sair** no cabeçalho do hub também. Por padrão a identificação fica só na memória: ao fechar o app, ninguém continua identificado. Veja **Lembrar o colaborador** abaixo para mudar.
- **Onde aparece:** o nome vai no cabeçalho do hub; a telemetria leva `colaborador` (`codigo`, `nome`, `login`, `desde`, ou `null`) e o bloco `autenticacao` (estado); **todo evento** leva `colaborador`; as variáveis `{colaborador}` e `{cracha}` valem na `urlInicial` e no rodapé.
- **Eventos:** `entrada` (colaborador identificado; `usuario` = login ou código, `dados` com `codigo`, `nome`, `login`), `saida` (`dados.motivo` = `manual`, `sessao` ou `inatividade`) e `entrada_recusada` (`dados.codigo` e `motivo` = `recusado` ou `sem_servidor`).
- **Textos e opções da tela** (todos opcionais): `mensagem` (texto da tela de entrada), `titulo` (da janela de um sistema; padrão "Identificação"), `rotulo` (do campo; padrão "Matrícula ou crachá"), `textoEntrar` ("Entrar"), `botaoCamera` (`false` esconde o botão da câmera) e `textoCamera`, `teclado` (`texto` ou `numerico`), `mostrarNome` (nome no cabeçalho do hub), `permitirSair` (botão Sair; `false` deixa a saída só pelo prazo e pela inatividade) e `textoSair`.
- **Lembrar o colaborador** (opcional, desligado por padrão): `lembrar: true` no bloco grava a identificação no aparelho e a devolve ao fechar e abrir o app ou reiniciar o aparelho, sem pedir a matrícula de novo. **Por sistema:** `lembrarColaborador` no item de `apps` vale sobre o padrão (`true` lembra quem se identificou para abrir aquele sistema, `false` não lembra, ausente segue o `lembrar` global); a identificação é uma só por aparelho, então lembrada ela vale para tudo. `sessaoMinutos` e `inatividadeMinutos` continuam valendo (o prazo da sessão conta desde a entrada original), **Sair** apaga a lembrança, e se a lista deixar de permitir lembrar ela é descartada. Com `lembrarRevalidar: true` (e `url`), ao reabrir o app o código é conferido de novo no servidor: recusado pede a identificação outra vez; servidor fora do ar mantém a lembrança. O evento `entrada` da lembrança leva `dados.lembrado: true` (e `dados.revalidado`), e o bloco `autenticacao` da telemetria traz `lembrar` e `lembrado`. Não use em aparelho compartilhado: o próximo usuário apareceria como o anterior.
- Sem o bloco, nada muda. Cuidado: códigos de crachá em `codigos` ficam legíveis no JSON; para muitos colaboradores use `url`.

## Liberação da atualização em etapas
```json
"atualizacao": { "app": { "rollout": { "percentual": 25, "apartirDe": "2026-12-05 08:00", "somente": ["COLETOR-07"] } } }
```
O aparelho fora da etapa não vê nem baixa a versão nova. `percentual` é sorteado por aparelho, de forma fixa (pelo serial): quem entra com 25% continua dentro ao subir para 50%. `apartirDe` adia a liberação. `somente` lista aparelhos (nome do Android ou do app, id ou serial) que recebem sempre: o grupo de teste. Sem o bloco, todos recebem.

## Histórico do aparelho
O app guarda um histórico curto em arquivo (`historico.log`, as cerca de 400 últimas linhas) com os **logins, logouts e trocas** (e se saíram, ficaram na fila ou foram recusados), os **erros e alertas** (todos, inclusive os que o limite de repetição não enviou ao servidor), os **comandos remotos** executados com o resultado e os **erros ao buscar a lista**. Fica no aparelho e aparece no **Diagnóstico**, nas Configurações (as 40 últimas). Sobrevive a reiniciar o app; é apagado com `remover`.

## Diagnóstico
Nas Configurações, o botão **Diagnóstico do aparelho** mostra nome, modelo, serial, bateria, RAM e armazenamento, versões do app e do WebView, se o Gecko existe, a última lista e o erro, o estado (em uso ou bloqueado), a telemetria e o histórico do aparelho. Tem também um **teste do leitor de código**: o que o leitor digitar aparece no campo.

## Segurança
Bloco `seguranca` da lista (todas as partes são opcionais e independentes; o exemplo documentado está em `exemplo-apps.json`). Quando uma regra manda **bloquear**, o aparelho fica como `desativado`: some a logo e todos os sistemas, com uma mensagem, e os sistemas abertos são fechados. **A telemetria, os eventos, as notificações e a busca da lista continuam funcionando.** Cada violação gera o evento `alerta` com a categoria da regra, uma vez por ocorrência (e uma linha no Diagnóstico). A telemetria leva o estado no bloco `politicas` (`bloqueio`, `rede`, `cerca`, `adulterado`, `desvioRelogioSegundos`, `versaoMinimaAtendida`).

**Rede Wi-Fi permitida (`seguranca.redes`)**

```json
"seguranca": { "redes": {
  "permitidas": [ { "ssid": "EMPRESA-WIFI", "bssid": ["aa:bb:cc:*"] }, { "ssid": "COLETORES-*" } ],
  "acao": "bloquear", "tolerarSegundos": 30, "dadosMoveis": false, "ethernet": true,
  "semRede": "permitir", "semLeitura": "permitir"
} }
```
- Só usa os sistemas conectado a uma rede da lista. O `ssid` diferencia maiúsculas e aceita `*`. Com `bssid` (endereço do roteador, aceita `*`), só os seus roteadores valem; sem ele, qualquer ponto de acesso com esse nome vale, e qualquer pessoa pode montar um com o mesmo nome.
- `acao`: `bloquear` (padrão) ou `avisar` (só o evento `rede_nao_permitida`). `tolerarSegundos` (padrão 30) evita bloquear numa oscilação do sinal.
- `dadosMoveis` (padrão `false`), `ethernet` (padrão `true`) e `semRede` (`permitir` por padrão: sem rede o aparelho segue com a lista em cache) decidem o que fazer fora do Wi-Fi.
- **Limite do Android:** o nome (e o BSSID) da rede só são informados com a **permissão de localização concedida e a localização do aparelho ligada**. Sem isso o app não consegue conferir. O que fazer nesse caso é uma escolha: `semLeitura` na lista (`permitir` ou `bloquear`) ou, se o campo não existir, a chave **"Bloquear se o nome da rede não puder ser lido"** nas Configurações do app (padrão: permitir). As Configurações mostram a rede atual e se ela é permitida.
- Um bloco sem nenhuma rede em `permitidas` fica inativo (um erro de digitação não trava a frota).

**Cerca geográfica (`seguranca.cerca`)**: `locais` (círculos com `latitude`, `longitude` e `raioMetros`, padrão 200 m), `acao`, `tolerarSegundos` (padrão 60, por causa da imprecisão do GPS), `idadeMaximaMinutos` (posição mais velha não vale; padrão 15) e `semLocalizacao` (sem permissão, localização desligada ou sem posição: `permitir`/`bloquear`; sem o campo vale a chave das Configurações). A imprecisão da posição conta a favor do aparelho. Evento: `fora_da_area`.

**Aparelho adulterado (`seguranca.adulterado`)**: `acao` (`avisar` por padrão, ou `bloquear`) e `verificar`: `root` (arquivo `su`, build de teste), `emulador`, `depuracaoUsb`, `opcoesDesenvolvedor`, `proxy`, `vpn` e `assinatura` (o certificado do APK difere de `assinaturaSha256`, ou seja, o app foi reempacotado). Sem `verificar`, valem `root`, `emulador`, `depuracaoUsb` e `assinatura`. É um **indício, não uma prova**: quem tem root consegue esconder os sinais. Evento: `aparelho_adulterado`, com os sinais achados.

**Proteção das Configurações (`seguranca.configuracoes`)**: `tentativasMaximas` (padrão 5) e `bloqueioMinutos` (padrão 5) para as senhas erradas (cada erro gera `senha_incorreta` e o bloqueio gera `configuracoes_bloqueadas`); `trancarAposMinutos` fecha as Configurações sozinho depois de ficarem paradas (0 = não fecha; reabrir pede a senha); `exigirSenha: true` impede abrir as Configurações enquanto a lista não trouxer senha.

**Impedir captura de tela**: `seguranca.bloquearCapturaTela: true` no app todo, ou `"bloquearCaptura": true` em um item de `apps` (só enquanto ele está aberto). Bloqueia captura, gravação e a miniatura nos recentes.

**Versão mínima (`atualizacao.app.versaoMinima`)**: o aparelho com versão menor fica bloqueado até atualizar. Nesse caso o app oferece a atualização mesmo fora da etapa (`rollout`), com `ativo: false` ou com `somenteConfiguracoes`, e o aviso aparece no hub. Se a `versaoMinima` for maior que a `versaoMaxima`, vale a mínima. É o par do `versaoMaxima`: use para tirar de circulação uma versão com falha.

**Hora do servidor**: as programações usam a hora do **servidor**, não a do aparelho (horários dos sistemas, `desativarSemListaHoras`, janelas dos alertas e pop-ups, `rollout.apartirDe`, bloqueio por senhas erradas). O app aprende a diferença pelo cabeçalho `Date` de cada resposta do servidor (lista e notificações) e a soma ao relógio do aparelho: servidor 10 min à frente = o app considera 10 min à frente. Dentro de uma execução a hora segue o relógio interno que o usuário não consegue mexer, então mudar a data do aparelho depois de sincronizar não adianta. O servidor precisa mandar o cabeçalho `Date` (todo servidor web manda). O evento `relogio_desajustado` sai quando a diferença passa de `seguranca.relogio.alertarDesvioMinutos` (padrão 5; 0 = sem alerta).

## Notificações (pop-up e alerta)
O servidor pode mandar mensagens para o aparelho. Elas são definidas **só pela lista**, no bloco `notificacoes` (`url`, `token`, `frequenciaSegundos` de 15 a 86400, `ativo`, `audioCacheMb`: espaço, em MB, dos áudios guardados no aparelho, de 0 a 1000, padrão 50; `0` não guarda nada); nas Configurações do app a seção **Notificações** só mostra o estado, sem campos para editar. Sem o bloco (ou sem `url`), o app não consulta. Com o app aberto, o app faz **POST** na URL a cada N segundos, com o mesmo corpo da busca da lista (`{"dispositivo": {nome, id, serial, modelo, ...}}`, mais `ultimaNotificacao` com o id do último pop-up encerrado) e o token em `Authorization: Bearer` (só em https). A resposta decide o que aparece:

- vazia, `204` ou `{}`: nada;
- um pop-up ou alerta: `{"titulo": "...", "mensagem": "..."}` (com `"tipo": "alerta"` para alerta; o padrão é pop-up);
- uma lista deles, ou `{"popups": [...], "alertas": [...]}`.

```json
{
  "popups": [
    {
      "id": "contagem-0412",
      "titulo": "Confirme a contagem do estoque",
      "mensagem": "Informe quantas caixas há na doca 3.",
      "fecharSomenteComBotao": false,
      "fecharEmSegundos": 120,
      "campoTexto": { "rotulo": "Quantidade de caixas", "obrigatorio": true, "dica": "ex.: 42" },
      "url": "https://api.exemplo.com/hubweb/notificacao",
      "enviarAoFechar": true,
      "registrarEvento": false,
      "botoes": [
        { "texto": "Agora não", "enviar": false },
        { "texto": "Enviar", "estilo": "primario" },
        { "texto": "Abrir o ERP", "acao": "abrirSistema", "sistema": "ERP", "urlSistema": "https://erp.exemplo.com/estoque", "exigirTexto": false }
      ]
    }
  ],
  "alertas": [
    {
      "id": "manutencao-1201",
      "titulo": "Manutenção",
      "mensagem": "O ERP fica fora do ar às 18h por 20 minutos.",
      "inicio": "2026-12-01 14:00", "fim": "2026-12-01 18:00",
      "intervaloSegundos": 600, "duracaoSegundos": 10,
      "som": true, "corFundo": "#B45309", "corTexto": "#FFFFFF",
      "posicao": "topo", "modo": "reduzir", "fechavel": true
    }
  ]
}
```

**Pop-up** (janela por cima de qualquer tela do app: hub, sistema aberto, janela flutuante)

| Campo | Padrão | Efeito |
|---|---|---|
| `id` | gerado do texto | Identifica a notificação. Ao ser encerrada, o app **não mostra o mesmo `id` de novo**; para repetir, o servidor manda outro `id`. Se o app fechar antes de alguém responder, o pop-up volta na próxima abertura |
| `titulo`, `mensagem` | | Pelo menos um dos dois |
| `fecharSomenteComBotao` | `false` | `true` tira o X e faz o toque fora e o Voltar **não** fecharem: só um botão (ou o tempo, se houver `fecharEmSegundos`) |
| `fecharEmSegundos` | `0` | Fecha sozinho depois deste tempo (um contador aparece no pop-up). `0` = fica até alguém fechar. Vale mesmo com `fecharSomenteComBotao` |
| `campoTexto` | sem campo | `{rotulo, obrigatorio, dica, multilinha}`: a pessoa digita um texto antes de clicar; ele vai no retorno (`texto`) |
| `url` | | Endpoint que recebe o **retorno de cada clique** (veja abaixo). Sem ele (nem `enviarPara` no botão) nada é enviado |
| `enviarAoFechar` | `true` | Avisa a `url` também quando o pop-up fecha sem botão (X, toque fora, Voltar ou tempo): `acao` = `fechado` ou `tempo` |
| `registrarEvento` | `false` | Registra no endpoint de `eventos` da lista (evento `notificacao`) quando o pop-up **aparece** (`acao` = `exibido`) e quando é encerrado (`botao`, `fechado` ou `tempo`), além do histórico do aparelho |
| `audio` | | Toca um áudio junto com o pop-up (veja "Áudio" abaixo) |
| `inicio`, `fim` | sempre | Data/hora local (`2026-12-01` ou `2026-12-01 14:00`) em que o pop-up vale |
| `botoes` | um botão "OK" | Veja abaixo |

**Botões** (`botoes[]`; cada um configura o seu retorno)

| Campo | Padrão | Efeito |
|---|---|---|
| `texto` | | Rótulo (obrigatório) |
| `estilo` | `normal` | `primario` (preenchido), `normal` (contorno) ou `perigo` (vermelho) |
| `acao` | `nada` | `nada` só fecha; `abrirSistema` abre o sistema `sistema` da lista do HubWeb (em `urlSistema`, se houver; pede o PIN do sistema, se ele tiver) |
| `enviar` | `true` | Manda o retorno deste clique. `false` = esse botão só fecha, sem enviar nada |
| `enviarPara` | `url` do pop-up | Endpoint só deste botão (troca o `url` do pop-up) |
| `exigirTexto` | `true` se o `campoTexto` é obrigatório e o botão envia | `true`: o botão só vale com o campo preenchido |
| `confirma` | `false` | Este botão é a **confirmação de visto**: o retorno leva `visto: true` e `vistoEm` (data e hora UTC em que a pessoa confirmou) |

**Retorno do clique:** POST `{"tipo": "notificacao", "payload": {id, tipo, titulo, acao, botao: {indice, texto}, texto, timestamp, dispositivo}}` (`acao` = `botao`, `fechado` ou `tempo`). Sem rede, o retorno entra na mesma fila dos eventos e sai depois. O token das notificações só vai se o endpoint for do mesmo servidor da consulta.

**Alerta** (faixa no próprio app, como uma notificação do celular; não bloqueia nada)

| Campo | Padrão | Efeito |
|---|---|---|
| `id`, `titulo`, `mensagem` | | A mensagem é obrigatória |
| `inicio`, `fim` | sempre | Janela em que o alerta pode aparecer (data/hora local) |
| `intervaloSegundos` | `0` | Tempo entre uma exibição e a seguinte (mínimo 5). `0` = aparece **uma vez só** (e não volta depois de reabrir o app) |
| `duracaoSegundos` | `8` | Tempo na tela. `0` = fica até o usuário fechar ou até o `fim` |
| `som` | `false` | Toca o som de notificação do Android ao aparecer |
| `corFundo`, `corTexto` | azul-escuro e branco | Cores (`#RRGGBB`) |
| `posicao` | `topo` | `topo` ou `baixo` |
| `modo` | `sobrepor` | `sobrepor`: a faixa fica por cima do app. `reduzir`: a tela do app diminui (para cima ou para baixo) e a faixa não cobre nada |
| `fechavel` | `true` | `false` tira o X: o alerta só some pelo tempo (ou `fim`) |
| `audio` | | Toca um áudio junto com o alerta (veja "Áudio" abaixo) |
| `registrarEvento` | `false` | Registra no endpoint de `eventos` (evento `notificacao`, `tipo` = `alerta`) cada vez que o alerta aparece (`acao` = `exibido`) e quando sai (`fechado` pelo usuário, `tempo` ao acabar a duração ou `fim` ao passar do `fim`). Com `intervaloSegundos`, gera um evento por exibição |

**Áudio** (música, aviso falado, sirene): `"audio"` em um pop-up ou alerta, ou uma notificação própria de `"tipo": "audio"`.

```json
{ "tipo": "audio", "titulo": "Aviso da gerência", "audio": { "url": "https://exemplo.com/avisos/gerencia.mp3", "volume": 80, "repetir": false }, "confirmarVisto": true }
```

| Campo | Padrão | Efeito |
|---|---|---|
| `audio` | | URL (http ou https) do arquivo, ou um objeto `{url, volume, repetir}`. O áudio toca **pela rede, em fluxo** (não fica guardado no aparelho). Se a URL for do mesmo servidor das notificações e https, o token vai junto (`Authorization: Bearer`) |
| `audio.volume` | `100` | 0 a 100, em relação ao volume de notificação do aparelho |
| `audio.repetir` | `1` vez | Um número (vezes, até 20) ou `true` (repete até o pop-up ou alerta fechar) |
| `audio.canal` | `notificacao` | Por qual volume do Android o áudio toca: `notificacao` (volume de notificação), `alarme` (volume de alarme: mais difícil de passar despercebido) ou `midia` (volume de mídia) |
| `audio.guardar` | `true` | Baixa o áudio para o aparelho assim que a notificação chega, para tocá-lo **sem rede** e com a tela apagada (a pasta tem limite: `audioCacheMb`, abaixo). `false` toca sempre pela rede |
| `textoBotao` | `Visto` (no `tipo` `audio` com `confirmarVisto`) ou `OK` | Texto do botão que o app cria quando não há `botoes` (pop-up) |
| `tipo` | | `"audio"`: uma notificação só de áudio. Com `confirmarVisto: true` vira um pop-up que **só fecha no botão "Visto"** (a mensagem padrão é "Mensagem de áudio"); sem, vira um alerta em faixa que toca e some pelo tempo |
| `confirmarVisto` | `false` | Só no `tipo` `audio`. O botão "Visto" tem `confirma: true`: o retorno do clique leva `visto` e `vistoEm`. Para outro texto de botão, use `botoes` com `"confirma": true` |

O áudio para quando o pop-up ou alerta fecha, ou quando o app sai da tela. Se não der para tocar (URL fora do ar, formato que o Android não lê), a falha entra no histórico do aparelho. O áudio toca com o app aberto (a consulta das notificações só acontece com o app em primeiro plano).

O servidor manda sempre o **conjunto de alertas valendo agora**: um alerta que deixa de vir na resposta sai da tela e da agenda. Os últimos alertas ficam guardados e continuam valendo sem rede. Cada exibição fica no Diagnóstico ("alerta exibido", "pop-up exibido"). Notificações só aparecem e são consultadas com o app aberto em primeiro plano.

## Horário de funcionamento de cada sistema
Cada item de `apps` pode ter `horarios`: janelas de datas, dias da semana e/ou horas em que o sistema funciona. **Fora delas o sistema some** do hub e dos botões flutuantes, e, se estiver aberto, o app volta ao hub. Sem `horarios`, o sistema fica sempre disponível.

```json
"horarios": [
  { "dias": "seg-sex", "horaInicio": "08:00", "horaFim": "18:00" },
  { "dias": ["sab"], "horaInicio": "08:00", "horaFim": "12:00", "de": "2026-12-01", "ate": "2026-12-31" }
]
```

- Um objeto, ou uma lista de objetos: basta **uma** janela valer. Dentro de uma janela, todos os limites presentes valem juntos; todos são opcionais.
- **`de`** / **`ate`**: período, `"2026-12-01"` ou `"2026-12-01 18:30"` (hora local). `ate` só com a data vale até o fim desse dia.
- **`dias`**: lista (`["seg","ter"]`) ou texto (`"seg,ter"`, `"seg-sex"`; também `sex-seg`, que dá a volta na semana). Nomes: `dom`, `seg`, `ter`, `qua`, `qui`, `sex`, `sab`. Números de 1 (segunda) a 7 (domingo).
- **`horaInicio`** / **`horaFim`**: `"HH:mm"`; o início vale, o fim não. Início maior que o fim atravessa a meia-noite (`"22:00"` a `"06:00"`; a madrugada conta como do dia em que começou).
- Usa o **relógio e o fuso do aparelho**, conferido a cada 15 s. Aparelho com a hora errada abre ou fecha fora do horário.
- Janela sem nenhum limite válido é ignorada; se nenhuma sobrar, o sistema fica sempre disponível.

## Nome do dispositivo
Para dar um nome ao aparelho dentro do HubWeb (aparece em `dispositivo.nomeApp` da telemetria e do POST, nos eventos e na variável `{nomeApp}`), há duas formas. O nome do Android continua sendo enviado em `dispositivo.nome` e em `{nome}`; sem nome do app, `nomeApp` vai `null` (e `{nomeApp}` vazio):

```json
"nomeDispositivo": "COLETOR-07"
```

- **Pela lista:** `nomeDispositivo` na raiz do JSON. Como a lista é buscada por POST, o servidor pode devolver um nome diferente para cada aparelho (pelo `id` ou `serial` do corpo). Vale mais que o das Configurações, e o campo fica travado lá. Sem o campo (ou vazio), o nome volta ao das Configurações.
- **Nas Configurações:** campo "Nome do dispositivo no app" (até 60 caracteres). Vazio = só o nome do Android.
- `removerSerial`, `alvo` dos comandos e `rollout.somente` aceitam tanto o nome do app quanto o do Android.
- O nome vale só dentro do HubWeb: o app não altera o nome do aparelho no Android.

## Desativar ou remover aparelhos
Para aparelhos que não serão mais usados, três campos opcionais na raiz do JSON:

```json
"desativado": true,
"mensagemDesativado": "Aparelho desativado. Entre em contato com a TI.",
"remover": false,
"desativarSemListaHoras": 72
```

- **`desativado`**: com `true`, o app some com a logo, o fundo, todos os sistemas, os botões flutuantes e a calculadora, e nada abre. Mostra `mensagemDesativado` (padrão "Aparelho desativado."). Sistemas abertos são fechados na hora. O app continua consultando a lista e a telemetria segue ativa; voltando para `false` (ou retirando o campo), tudo reaparece.
- **`remover`**: com `true` em **duas buscas seguidas** da lista, o app se **reseta** (a primeira só marca; uma lista errada não apaga a frota de uma vez). `removerSerial` (nome do Android ou do app, id ou serial) restringe a um aparelho. O reset apaga apaga a URL, o token, a senha, as escolhas locais, o cache da lista, as imagens, os cookies e os dados dos sistemas (WebView e Gecko) e volta ao estado de recém-instalado, mostrando "Aparelho removido". Só o serial do aparelho é mantido, e o build da empresa não regrava a URL embutida. Não tem volta: a lista com `remover` não é guardada, e sem URL o aparelho não consulta mais nada (só volta a funcionar se alguém digitar uma URL nas Configurações). Se a URL vem do MDM, o reset acontece, mas o MDM grava a URL de novo: retire o app ou a configuração no MDM também.
- **`desativarSemListaHoras`**: se o aparelho ficar esse número de horas sem conseguir baixar a lista, ele se desativa e esconde tudo, igual a `desativado`, com a mensagem "ficou N h sem acessar a lista". Assim que uma lista for baixada de novo, volta ao normal. Conta a partir do último download bem-sucedido; `0` ou sem o campo desliga o prazo. Vale o que estiver na última lista que o aparelho recebeu.
- Em telemetria, `app.lista.desativado` mostra o motivo atual (`"desativado"`, `"semLista"` ou `null`).

## Trocar a URL ou o token da lista
Dois campos opcionais na raiz do JSON mudam a configuração guardada nos aparelhos, sem mexer em cada um:

```json
"novaConfigUrl": "https://exemplo.com/hubweb/apps-novo.json",
"novoToken": "token-novo"
```

- **`novaConfigUrl`**: nova URL (http ou https) da lista. **`novoToken`**: novo token Bearer (`""` apaga o token). Pode vir um só ou os dois.
- **Antes de adotar, o app confere:** busca a lista com a URL e o token novos; só se ela abrir e for um JSON válido os valores são gravados (e essa lista passa a valer). Se falhar, o aparelho continua com os atuais e tenta de novo na próxima busca. Assim um valor errado não deixa o aparelho sem acesso.
- **Como migrar:** deixe o campo na lista antiga até todos os aparelhos buscarem; depois retire. Aparelho que ficar desligado nesse período precisa de acesso à lista antiga ao ligar.
- **Não vale** para URL ou token definidos pelo MDM (configuração gerenciada): esses mandam e só mudam no MDM.

## Build da empresa (URL e token embutidos)
Para um APK que já sai configurado, sem MDM: copie `empresa.properties.example` para `empresa.properties` (fica fora do git), preencha `configUrl`, `token` e `sufixo`, e compile com `-Pempresa`:

```
gradlew assembleRelease -Pempresa
```

- O APK sai como `HubWeb <versão> <sufixo>.apk`. **Na primeira abertura**, o app grava a URL e o token embutidos nas Configurações, como se tivessem sido digitados. Depois disso, valem as Configurações (e o que a lista mandar por `novaConfigUrl`/`novoToken`), e o MDM, se houver, continua mandando.
- A **autoatualização pelo GitHub continua ligada**: o APK público instala por cima e os dados salvos permanecem (mesmo pacote e mesma assinatura). Por isso o aparelho precisa abrir o APK da empresa pelo menos uma vez antes de atualizar. Só desinstalar o app ou limpar os dados apaga a URL e o token.
- O token fica dentro do APK da empresa e pode ser extraído por quem tiver o arquivo: use um token restrito e não publique esse APK.

## Inatividade e sistemas abertos (por RAM)
Dois limites vêm da lista, na raiz do JSON:

```json
"timeoutInatividadeMinutos": 30,
"sistemasAbertos": [
  { "ramMinimaMb": 0,    "quantidade": 1 },
  { "ramMinimaMb": 1800, "quantidade": 2 },
  { "ramMinimaMb": 3500, "quantidade": 4 }
]
```

- **`timeoutInatividadeMinutos`** (0 a 1440, padrão 30; 0 desliga): minutos sem toque nem tecla (o leitor em modo teclado também conta) até o app voltar ao launcher. Também desliga os usuários por crachá.
- **`sistemasAbertos`**: quantos sistemas ficam abertos ao mesmo tempo (1 a 6; padrão 2 se a chave não existir). É uma lista de faixas: o app lê a **RAM total** do aparelho e usa a faixa de **maior `ramMinimaMb`** que ele atinge. Um aparelho com menos RAM que todas as faixas usa 1. Também aceita só um número (ex.: `"sistemasAbertos": 2`) para todos.
- **Folga na RAM:** o Android informa a RAM um pouco abaixo da nominal (4 GB aparecem como cerca de 3700 MB; 3 GB, cerca de 2800 MB). Escolha os `ramMinimaMb` com folga. As **Configurações** mostram a RAM detectada e a quantidade em uso.
- **Quando vale:** quando a lista é aplicada (e na lista em cache ao abrir o app). Se a quantidade diminuir, os sistemas que passam do limite são fechados na próxima abertura de um sistema, o menos recente primeiro.
- Antes, estes dois valores eram campos das Configurações do app; agora só a lista os define.

## Dados do aparelho na URL inicial
A `urlInicial` (no hub e no botão flutuante) aceita variáveis que o app troca por valores do aparelho, já codificados para URL, na abertura e também em atualizar/início:

`{nome}` (nome do aparelho no Android) · `{nomeApp}` (nome dado no app, veja "Nome do dispositivo"; vazio se não houver) · `{ip}` (IPv4 local; vazio se sem rede) · `{modelo}` · `{android}` · `{app}` (versão do HubWeb) · `{id}` (Android ID) · `{serial}` (serial próprio do HubWeb)

**Variáveis extras** (só na `urlInicial`; o rodapé não as aceita). O que o app não souber vira vazio, e um nome desconhecido fica como escrito:

| Variável | Valor |
|---|---|
| `{usuario}` | Login atual detectado **neste** sistema (com várias detecções, o mais recente) |
| `{usuario:Nome do sistema}` | Login atual de **outro** sistema, pelo `nome` dele em `apps` |
| `{usuarioDesde}` / `{usuarioDesde:Nome do sistema}` | Quando esse login foi detectado (UTC, ISO 8601) |
| `{colaborador}` / `{cracha}` | Nome e código (matrícula ou crachá) do colaborador identificado no app (bloco `autenticacao`); vazios se ninguém se identificou |
| `{fabricante}` | Fabricante do aparelho |
| `{bateria}` / `{carregando}` | Nível (0 a 100) / `true` ou `false` |
| `{ssid}` | Nome da rede Wi-Fi (precisa da permissão de localização) |
| `{redeTipo}` / `{sinalDbm}` | `wifi`, `celular`, `ethernet`, `outra` ou `nenhuma` / força do sinal |
| `{ramLivreMb}` / `{armazenamentoLivreMb}` | Memória livre / espaço livre no armazenamento, em MB |
| `{versaoLista}` | A chave `versao` do JSON da lista |
| `{sistemaAnterior}` | O sistema aberto antes deste |
| `{hora}` / `{data}` | `HH:mm` / `AAAA-MM-DD`, no horário do aparelho |
| `{deviceOwner}` / `{kiosk}` | `true` ou `false` |
| `{urmoboNome}` `{urmoboId}` `{urmoboSerial}` `{urmoboImei}` | Dados do cadastro do aparelho no Urmobo MDM (veja "Integração com o Urmobo MDM"); vazio sem o Urmobo |
| `{urmoboDado:descrição}` | Um dado auxiliar do cadastro no Urmobo, pela descrição (ex.: `{urmoboDado:Setor}`) |
| `{lat}` / `{lon}` | Última posição conhecida (graus decimais; precisa da permissão de localização) |

Exemplo com o login de outro sistema: `"urlInicial": "https://wms.exemplo.com/entrada?operador={usuario:Webmail}&aparelho={nome}"`.

Cuidados: os valores são os do momento em que a página inicial é carregada (abertura do sistema, atualizar quando há erro ou o botão Início); um sistema que já está aberto na memória não recarrega só por ser aberto de novo. Antes de o usuário entrar, `{usuario}` vai vazio. Tudo na URL aparece em logs de servidor e proxy: login, rede e posição identificam pessoas, então use HTTPS e só o que o sistema precisa.

Exemplo: `"urlInicial": "https://app.exemplo.com/painel?dispositivo={nome}&ip={ip}"` → `...?dispositivo=TABLET%2007&ip=192.168.0.15`. Só vale na primeira carga: se a página navegar para outro endereço, os parâmetros não vão junto. O valor é informado pelo aparelho e qualquer pessoa pode forjá-lo abrindo o link num navegador; serve para identificar e registrar, não para autenticar. O `urlPermitida` não considera a query string.

## Telemetria (POST periódico)
> Nas **Configurações** (com a telemetria ligada na lista) há os botões **Enviar telemetria agora** (envia na hora, sem esperar o intervalo) e **Ver a última enviada** (mostra o JSON exato do último envio, sem o token; some ao fechar o app).

Objeto `telemetria` na raiz do JSON. Enquanto o app está **aberto em primeiro plano** (entre abrir e sair/ir para outro app), ele envia um POST JSON a cada `frequenciaSegundos`. **Ao entrar no app (abrir ou voltar a ele) já envia uma telemetria na hora**, sem esperar o primeiro intervalo, com a última localização conhecida do aparelho. Entradas seguidas em menos de 10 s (por exemplo, ao voltar do leitor de código ou de um diálogo de permissão) não repetem o envio. Na primeira abertura, sem lista em cache, o envio sai assim que a lista chega. Não envia em segundo plano nem com a tela bloqueada.

```json
"telemetria": { "url": "https://.../telemetria", "frequenciaSegundos": 60, "token": "opcional", "localizacao": true }
```

| Campo | Padrão | Descrição |
|---|---|---|
| `url` | (obrigatório) | Destino do POST. Só `https` (o payload leva localização) |
| `frequenciaSegundos` | 60 | Intervalo entre envios; mínimo 10, máximo 86400 |
| `token` | token da lista | `Authorization: Bearer`. Se ausente, usa o token configurado no app, desde que a URL seja do mesmo servidor da lista |
| `localizacao` | `true` | `false` não pede nem envia localização |
| `excluir` | nenhum | Lista de blocos do payload que **não** vão no envio, para reduzir o tamanho: `hardware`, `seguranca`, `uso`, `usuarios`, `usuarioAtual`, `localizacao`, `rede`, `bateria`, `app`, `lista`, `dicas`, `politicas`, `relogio`, `configuracoes`, `atualizacao`, `segundoPlano`, `notificacoes`, `autenticacao`, `colaborador`, `comandos`, `permissoes`, `registroUso`. `timestamp` e `dispositivo` sempre vão. Cuidado com `uso`: o que ele acumula é descartado depois de cada envio. Ex.: `"excluir": ["permissoes", "hardware"]` |

Conteúdo do `payload` (resumido). Todo POST tem o formato `{ "tipo": "telemetria", "payload": { ... } }`; a **referência completa**, com o envelope, as variações e comandos de teste, está em "Payloads: o que o app envia e recebe". O seu servidor recebe assim:

```json
{ "timestamp": "2026-11-20T21:30:00Z",
  "dispositivo": { "nome": "TABLET-07", "nomeApp": "Expedição 07", "id": "9f3a...", "modelo": "Galaxy Tab A8", "android": "11", "app": "1.0.3" },
  "rede": { "tipo": "wifi", "ip": "192.168.0.15", "sinalDbm": -58, "sinalNivel": 3, "velocidadeMbps": 144 },
  "bateria": { "nivel": 87, "carregando": true, "fonte": "usb", "temperaturaC": 31.5 },
  "localizacao": { "status": "ok", "lat": -23.55, "lon": -46.63, "precisaoM": 12.0, "idadeSegundos": 4, "provedor": "gps" },
  "usuarios": [ { "sistema": "Webmail", "login": "joao", "desde": "2026-11-20T21:00:00Z", "fonte": "cookie", "modo": "continuo" } ],
  "usuarioAtual": { "sistema": "Webmail", "login": "joao" } }
```

- **Localização:** na primeira vez o Android pede a permissão ao usuário (se negar, vai `{"status":"sem_permissao"}`). Usa GPS e rede; sem sinal ainda, `{"status":"sem_fix"}`. Com `localizacao: false` o campo vai `null`. `idadeSegundos` diz quão antigo é o último fix.
- **Sinal:** no Wi-Fi vem `sinalDbm` (RSSI) e `sinalNivel` (0 a 4). Em rede celular o valor depende do aparelho e pode não vir.
- **Falhas:** sem rede ou resposta de erro, o envio é descartado (não há fila). O resultado do último envio aparece em Configurações.
- **Privacidade:** o envio de localização de pessoas é dado pessoal (LGPD); avise os usuários e use apenas em aparelhos da empresa.

## Identificação do usuário (quem está logado em cada sistema)
Cada item de `apps` pode ter um bloco `usuario` que diz como descobrir **quem está logado naquele sistema**. Vários sistemas, cada um com o seu usuário e o seu tipo de detecção. Nada é detectado sem esse bloco. **A senha nunca é lida nem enviada**: só o login.

```json
"usuario": { "tipo": "endpoint", "url": "/api/me", "campo": "login", "intervaloSegundos": 30 }
```

Campos de `usuario` (os que valem dependem do `tipo`):

| `tipo` | Como detecta | Campos |
|---|---|---|
| `endpoint` | Chama um endereço do sistema com a sessão do usuário e extrai o login do JSON. Sem sessão, vem 401/vazio: só sucesso gera usuário | `url` (relativa ou absoluta), `metodo` (GET), `campo`, `claim` |
| `elemento` | Lê o texto (ou `atributo`) de um elemento da tela | `seletor` (CSS), `atributo` |
| `cookie` | Lê um cookie (também HttpOnly), ou um claim se for JWT | `nome`, `campo`, `claim` |
| `storage` | Lê uma chave do `localStorage` (ou `sessionStorage`) | `nome`, `armazenamento` (`local` ou `sessao`), `campo`, `claim` |
| `js` | Avalia uma expressão na página | `expressao` (ex.: `window.APP.user.login`) |
| `url` | Extrai o login do endereço da página | `regex` (grupo 1) |
| `titulo` | Extrai o login do título da página | `regex` (grupo 1) |
| `resposta` | Observa uma chamada que a página já faz e extrai o login da resposta (ou de um cabeçalho) | `url` (glob), `metodo`, `campo`, `claim`, `cabecalho` |
| `formulario` | Pega o campo de usuário no envio do login; só vale se a regra de sucesso confirmar | `seletor` (opcional, senão detecta sozinho), `sucesso` |
| `requisicao` | Intercepta a chamada de login e extrai só o campo de usuário do corpo enviado | `url` (glob), `metodo` (POST), `campo`, `sucesso` |
| `cracha` | O app pede ao usuário que leia o crachá (câmera) ou digite a matrícula, ao abrir o sistema | `regex` (formato aceito), `crachaObrigatorio` (true), `limparNoTimeout` (true) |

Campos comuns: `regex` (aplicado ao valor lido; usa o grupo 1 se houver), `campo` (caminho `a.b[0].c` num JSON), `claim` (informação dentro de um JWT; o token nunca sai da página), `intervaloSegundos` (releitura periódica dos tipos de consulta; padrão 15, `0` desliga), `envio` (`"evento"` ou `"telemetria"`; muda o envio padrão do tipo, veja abaixo).

**Várias detecções no mesmo sistema:** `usuario` aceita um objeto ou uma **lista** de objetos. Cada detecção funciona sozinha e tem o seu usuário, útil para cruzar fontes ou ter um plano B:
```json
"usuario": [
  { "tipo": "formulario", "seletor": "#nomeusuario", "sucesso": { "tipo": "url", "regex": "/ConvocacaoAtiva" } },
  { "tipo": "cookie", "nome": "token", "claim": "email" },
  { "tipo": "cracha", "crachaObrigatorio": false }
]
```

**Para onde cada detecção envia** (padrão por tipo; `envio` troca):

| Envio | Tipos (padrão) | Destino |
|---|---|---|
| `evento` | `formulario`, `requisicao`, `resposta`, `cracha` | Na hora, a cada login/logout/troca, com `tipo: "evento"` (endpoint próprio ou o da telemetria) |
| `telemetria` | `endpoint`, `elemento`, `cookie`, `storage`, `js`, `url`, `titulo` | Só a telemetria periódica (campo `usuarios`) |

Por padrão os eventos vão para o **mesmo endpoint da telemetria** (o campo `tipo` do envelope diferencia, veja "Payloads"). Para mandar para um endereço próprio, ou desligar, use o bloco `eventos` na raiz do JSON:
```json
"eventos": { "url": "https://api.exemplo.com/hubweb/eventos", "token": "opcional", "ativo": true, "erros": true, "flutuantes": true }
```
Sem `url`, vale o endpoint da telemetria. `"ativo": false` desliga os eventos; `"erros": false` desliga só os eventos de erro do app (veja "Eventos de erro"). Precisa ser `https`. O token é opcional; sem ele vale o da telemetria (se o destino for o mesmo) ou o da lista (se for o mesmo servidor).

**Regra de sucesso** (`formulario`, `requisicao` e `resposta`), objeto `sucesso`:
- `tipo`: `senhaSumiu` (padrão; só olha se o campo de senha sumiu da tela, sem ler o valor), `url` (`regex` da URL depois do login), `elemento` (`seletor` que aparece) ou `endpoint` (`url`, `campo`).
- `espera`: segundos aguardando o sucesso antes de descartar a tentativa (padrão 10). Vale também se o login recarregar a página.
- **Validação da resposta** (`requisicao`, `resposta` e `sucesso.tipo = endpoint`): o app confere o **corpo**, não só o código de retorno. Todas as condições presentes precisam valer:
  - `status`: código(s) HTTP aceitos (padrão: qualquer 2xx).
  - `campo`: caminho JSON que precisa existir e não ser vazio nem `false`. Com `valor` (um ou uma lista), o campo precisa ser igual a um deles (ex.: `"campo": "success", "valor": true`, ou `"campo": "status", "valor": ["ok", "autenticado"]`).
  - `erro`: caminho JSON que **não** pode existir (nem ser vazio, `false` ou `0`), para APIs que devolvem 200 com `{"erro": "..."}`.
  - `contem` / `naoContem`: texto (ou lista) que o corpo precisa / não pode ter, para respostas que não são JSON.
  - `regex`: expressão que o corpo precisa casar.
- **Sistemas embutidos (iframes):** a detecção também roda dentro de iframes, desde que o endereço do quadro esteja em `urlPermitida`. Um quadro que não vê ninguém não conta como logout (só a página principal e a regra `logout`). Para desligar nos quadros, use `"iframes": false` no bloco `usuario`.

### Exemplo de cada tipo

**`endpoint`**: chama o endereço do sistema e pega o login do JSON. Com `claim`, o valor lido (`campo`) é um JWT e o login vem de dentro dele:
```json
"usuario": { "tipo": "endpoint", "url": "/api/me", "metodo": "GET", "campo": "login", "intervaloSegundos": 30 }
"usuario": { "tipo": "endpoint", "url": "/api/auth/token", "campo": "token", "claim": "preferred_username" }
```

**`elemento`**: texto do elemento, ou um atributo dele:
```json
"usuario": { "tipo": "elemento", "seletor": "#nome-usuario" }
"usuario": { "tipo": "elemento", "seletor": "#nome-usuario", "atributo": "data-login" }
```

**`cookie`**: valor do cookie, ou um claim se ele for um JWT:
```json
"usuario": { "tipo": "cookie", "nome": "usuario" }
"usuario": { "tipo": "cookie", "nome": "token", "claim": "email" }
```

**`storage`**: chave do `localStorage` (ou `sessionStorage`); `campo` entra no JSON guardado, `claim` abre um JWT:
```json
"usuario": { "tipo": "storage", "armazenamento": "local", "nome": "auth", "campo": "user.login" }
"usuario": { "tipo": "storage", "armazenamento": "sessao", "nome": "jwt", "claim": "sub" }
```

**`js`**: expressão avaliada na página (precisa devolver o login):
```json
"usuario": { "tipo": "js", "expressao": "window.APP && window.APP.user && window.APP.user.login" }
```

**`url`** e **`titulo`**: o login sai de uma expressão regular (grupo 1):
```json
"usuario": { "tipo": "url", "regex": "/u/([^/]+)/" }
"usuario": { "tipo": "titulo", "regex": "^Painel de (.+)$" }
```

**`resposta`**: observa uma chamada que a página já faz (`url` é um glob de `host/caminho`):
```json
"usuario": { "tipo": "resposta", "url": "app.exemplo.com/api/me", "campo": "usuario.login" }
"usuario": { "tipo": "resposta", "url": "app.exemplo.com/api/*", "cabecalho": "X-Usuario" }
```

**`formulario`**: detecta o campo de usuário sozinho, ou use `seletor`. A tentativa só vale se a regra de `sucesso` confirmar:
```json
"usuario": { "tipo": "formulario" }
"usuario": { "tipo": "formulario", "seletor": "#login", "sucesso": { "tipo": "url", "regex": "/home", "espera": 10 } }
"usuario": { "tipo": "formulario", "sucesso": { "tipo": "elemento", "seletor": "#menu-principal" } }
"usuario": { "tipo": "formulario", "sucesso": { "tipo": "endpoint", "url": "/api/me", "campo": "login" } }
```

**`requisicao`**: lê só o campo de usuário do corpo da chamada de login (JSON, formulário ou `FormData`):
```json
"usuario": {
  "tipo": "requisicao", "url": "app.exemplo.com/api/login", "metodo": "POST", "campo": "username",
  "sucesso": { "status": [200], "campo": "token" }
}
```

**`cracha`**: o app pergunta ao abrir o sistema; `regex` valida a matrícula:
```json
"usuario": { "tipo": "cracha", "regex": "^\\d{6}$", "crachaObrigatorio": true, "limparNoTimeout": true }
```

O arquivo `exemplo-apps.json` (e a tela **Exemplo de JSON** do app) traz um item para cada um desses casos.

**Regra de logout** (opcional; útil em `formulario` e `requisicao`, que não detectam a saída sozinhos), objeto `logout`:
- `tipo`: `url` (padrão; `regex` aplicada ao endereço da página) ou `elemento` (`seletor` que existe na tela de saída).
- Quando a página casa, ela é a tela de login ou de saída: ninguém está logado, e o app registra o `logout`. Num webmail, voltar para a tela de login (pelo "Sair" ou por sessão expirada) é o caso típico:
```json
"usuario": { "tipo": "formulario", "seletor": "#nomeusuario",
  "sucesso": { "tipo": "url", "regex": "/mail/(inbox|home)" },
  "logout":  { "tipo": "url", "regex": "/mail/login\\.html" } }
```

**O mesmo usuário entrando de novo:** cada login **confirmado** por uma ação (`formulario`, `requisicao` ou `cracha`) gera um evento `login`, mesmo que seja o mesmo usuário de antes, e renova o `desde`. Sem a regra de `logout`, quem sai e entra de novo gera dois `login` seguidos, sem `logout` no meio; com ela, o servidor recebe `logout` e depois `login`. Os tipos de consulta contínua (`cookie`, `endpoint`...) não repetem o evento enquanto o login for o mesmo, porque são lidos de tempos em tempos e repetir geraria um evento a cada leitura. A `resposta` também não repete por padrão (ela observa qualquer chamada que casar com `url`); se essa chamada **for a de login**, acrescente `"repetir": true` e cada resposta passa a contar como um novo login:
```json
"usuario": { "tipo": "resposta", "url": "app.exemplo.com/api/login", "metodo": "POST", "campo": "usuario.login", "repetir": true }
```

**Como o app trata o resultado**
- Cada detecção guarda o seu próprio usuário (um sistema pode ter várias). Mudou o login → `troca`; o primeiro → `login`; sumiu → `logout` (nos tipos de consulta, só depois de duas leituras vazias seguidas).
- **Detecção por evento** (`formulario`, `requisicao`, `resposta`, `cracha`): cada login/logout/troca vai **na hora**, com `tipo: "evento"`, para o **mesmo endpoint da telemetria** ou, se houver `eventos.url`, para um próprio. `"eventos": { "ativo": false }` desliga. Veja "Payloads".
- **Detecção contínua** (`endpoint`, `elemento`, `cookie`, `storage`, `js`, `url`, `titulo`): não gera evento; o usuário aparece na telemetria periódica.
- Na telemetria, `usuarios` lista o que **cada detecção** encontrou (com `sistema`, `login`, `fonte` e `modo`: `evento` ou `continuo`) e `usuarioAtual` é o mais recente. Veja "Payloads".
- Os usuários valem até o aparelho reiniciar (como os cookies). Em `cracha`, também são desligados quando o timeout de inatividade volta ao launcher (`limparNoTimeout`).
- Em Configurações aparece a lista "Usuários identificados", para depurar.
- Em `cracha`, a barra do sistema ganha um botão de pessoa para trocar de usuário.

**Limites:** a detecção só roda no documento principal da página (não em iframes), em endereços permitidos pelo `urlPermitida`. O tipo `js` executa código vindo do JSON e não funciona em páginas com política de segurança (CSP) que bloqueia `eval`. A detecção em JavaScript é instalada quando a página começa a carregar, mas pode perder chamadas feitas antes disso. Identificar pessoas é dado pessoal (LGPD): avise os usuários.

## Payloads: o que o app envia e recebe

### Todas as chamadas de rede do app

| Chamada | Método | Quando | Autenticação |
|---|---|---|---|
| Lista (JSON de configuração) | `GET` na URL das Configurações | Conforme `atualizacao.lista` (padrão: ao abrir o app, no mínimo a cada 60 s) e no botão de atualizar, que ignora o intervalo | `Authorization: Bearer <token>` se houver token **e** a URL for `https` |
| Imagem de fundo (`fundoUrl`) | `GET` | Só quando o `fundoUrl` muda | Token só se for o mesmo servidor da lista e `https` |
| Logo do cabeçalho (`aparencia.logoUrl`) | `GET` | Só quando o `logoUrl` muda | Igual à imagem de fundo |
| Dicas (`dicas.url`) | `GET` | Conforme `atualizacao.dicas` (padrão: ao abrir o app, no mínimo a cada 60 s) e na hora em que a `url` muda | `dicas.token`; senão o da lista, se for o mesmo servidor; só envia o token por `https` |
| Telemetria (`telemetria.url`) | `POST` JSON, `tipo: "telemetria"` | A cada `frequenciaSegundos`, com o app aberto | `telemetria.token`; senão o da lista, se for o mesmo servidor; só `https` |
| Eventos de usuário | `POST` JSON, `tipo: "evento"` | Na hora de cada login/logout/troca das detecções por evento | Para `eventos.url` (endpoint próprio) ou, sem ele, para a `telemetria.url`; token do destino, senão o da lista (mesmo servidor); só `https` |

Tempo limite de 10 s para conectar e de 15 s para ler (20 s na imagem de fundo). Telemetria e eventos **não têm fila nem nova tentativa**: se um envio falhar, ele se perde (a lista e a imagem são baixadas de novo na próxima atualização). O servidor só precisa responder com um status `2xx`; o corpo da resposta é ignorado.

**O que o app nunca envia:** senhas (nem a do administrador), tokens ou cookies, o conteúdo das páginas, nem o que o usuário digita. Dos logins, só o campo configurado.

### O envelope: `tipo` e `payload`

**Todo POST do app tem exatamente duas chaves**, `tipo` e `payload`. O `tipo` diz o que é, e o `payload` traz o conteúdo:

```json
{ "tipo": "telemetria", "payload": { "...": "..." } }
{ "tipo": "evento",     "payload": { "...": "..." } }
```

| `tipo` | Quando | O que vem em `payload` |
|---|---|---|
| `telemetria` | A cada `frequenciaSegundos` | Aparelho, rede, bateria, localização e usuários (seção 2) |
| `evento` | Login, troca ou logout de usuário | O evento, o sistema, o usuário e o aparelho (seção 3) |

Por isso **um endpoint só atende tudo**: o servidor lê o `tipo` e decide o que fazer. Tipos novos entram no mesmo formato em versões futuras; um receptor deve responder `2xx` e ignorar os que não conhece.

### Um endpoint ou dois

- **Um só (padrão):** configure só `telemetria.url`. Os eventos vão para o mesmo endereço, com `tipo: "evento"`. Pode ficar sem o bloco `eventos`, ou ter `"eventos": {}`.
- **Dois:** `"eventos": { "url": "https://.../eventos", "token": "opcional" }` manda os eventos para um endereço próprio. O formato é o mesmo (`tipo` e `payload`).
- **Sem eventos:** `"eventos": { "ativo": false }`.

Token dos eventos: o de `eventos.token`; se não houver e o destino for o da telemetria, o de `telemetria.token`; senão o token da lista, desde que seja o mesmo servidor. Sem `telemetria.url` e sem `eventos.url` não há para onde enviar, e nada é enviado.

### 1. Lista (o app baixa)

```
GET https://api.exemplo.com/hubweb/apps
Accept: application/json
Authorization: Bearer <token>        (só se houver token e a URL for https)
```

Resposta: `200` com o JSON descrito em "Formato do JSON" (veja o `exemplo-apps.json`). O app guarda a última resposta válida; se a URL cair, ou o JSON vier inválido ou acima de 10 MB, ele mantém a anterior e mostra o aviso vermelho no launcher.

### 2. Telemetria: `tipo: "telemetria"`

```
POST https://api.exemplo.com/hubweb/telemetria
Content-Type: application/json; charset=utf-8
Authorization: Bearer <token>        (se houver)
```

Exemplo completo (Wi-Fi, GPS, usuário identificado por cookie e por formulário):
```json
{
  "tipo": "telemetria",
  "payload": {
    "timestamp": "2026-11-20T21:30:00Z",
    "dispositivo": { "nome": "TABLET-07", "nomeApp": "Expedição 07", "id": "9f3a1c2b7d4e5f60", "modelo": "Galaxy Tab A8", "android": "11", "app": "1.0.2" },
    "rede": { "tipo": "wifi", "ip": "192.168.0.15", "sinalDbm": -58, "sinalNivel": 3, "velocidadeMbps": 144 },
    "bateria": { "nivel": 87, "carregando": true, "fonte": "usb", "temperaturaC": 31.5, "saude": "boa", "tensaoMv": 4120, "ciclos": 212 },
    "localizacao": { "status": "ok", "lat": -23.5505, "lon": -46.6333, "precisaoM": 12.0, "idadeSegundos": 4, "provedor": "gps" },
    "hardware": {
      "memoria": { "totalMb": 3700, "livreMb": 1180, "baixa": false },
      "armazenamento": { "totalMb": 25600, "livreMb": 9800 },
      "ligadoHaSegundos": 86400, "reinicios": 14, "modoAviao": false, "telaLigada": true
    },
    "seguranca": { "deviceOwner": false, "modoKiosk": true, "bloqueioDeTela": false, "patchSeguranca": "2025-06-01", "root": false },
    "app": {
      "tela": "browser", "sistemaAberto": "Webmail", "abertoHaSegundos": 5400, "ultimoToqueHaSegundos": 12,
      "naMemoria": [ { "sistema": "Webmail", "carregando": false, "carregado": true, "erro": null } ]
    },
    "lista": { "aplicadaEm": "2026-11-20T21:00:00Z", "erro": null, "versao": 1, "sistemas": 6 },
    "dicas": { "aplicadaEm": "2026-11-20T21:00:03Z", "erro": null },
    "uso": { "periodoSegundos": 60, "sistemas": [ { "sistema": "Webmail", "segundos": 48, "aberturas": 1 } ] },
    "usuarios": [
      { "sistema": "Webmail", "login": "joao.silva", "desde": "2026-11-20T21:00:00Z", "fonte": "cookie", "modo": "continuo" },
      { "sistema": "Webmail", "login": "joao.silva", "desde": "2026-11-20T21:00:05Z", "fonte": "formulario", "modo": "evento" }
    ],
    "usuarioAtual": { "sistema": "Webmail", "login": "joao.silva" }
  }
}
```

Campos do `payload` (os nomes abaixo são relativos a ele):

| Campo | Tipo | Descrição |
|---|---|---|
| `timestamp` | texto | Data/hora UTC (ISO 8601, com `Z`), de quando o pacote foi montado |
| `dispositivo.nome` | texto | Nome do aparelho no Android; se vazio, o do Bluetooth; por fim fabricante e modelo |
| `dispositivo.nomeApp` | texto ou `null` | Nome dado ao aparelho no app: o da lista (`nomeDispositivo`) ou, senão, o digitado nas Configurações; `null` se não houver |
| `dispositivo.id` | texto | Android ID: identificador estável deste aparelho para o app (muda em reset de fábrica ou se a chave de assinatura do app mudar) |
| `dispositivo.modelo` / `.android` / `.app` | texto | Fabricante e modelo; versão do Android; versão do HubWeb |
| `rede.tipo` | texto | `wifi`, `celular`, `ethernet`, `outra` ou `nenhuma` |
| `rede.ip` | texto ou `null` | IPv4 local (prefere o Wi-Fi); `null` sem rede |
| `rede.sinalDbm` | número | Força do sinal em dBm (negativo; quanto mais perto de 0, melhor). No Wi-Fi sempre que o Android informar; em rede celular só em aparelhos e versões que informam (Android 10+); senão o campo não vem |
| `rede.sinalNivel` | 0 a 4 | Só no Wi-Fi: 0 sem sinal, 4 excelente |
| `rede.velocidadeMbps` | número | Só no Wi-Fi: velocidade do link negociada |
| `bateria.nivel` | 0 a 100 ou `null` | Percentual |
| `bateria.carregando` | verdadeiro/falso | Carregando ou cheia |
| `bateria.fonte` | texto ou `null` | `tomada`, `usb`, `sem fio`; `null` fora do carregador |
| `bateria.temperaturaC` | número | Graus Celsius, quando o aparelho informa |
| `bateria.saude` | texto | `boa`, `superaquecida`, `ruim`, `sobretensao`, `fria` ou `falha`; ausente se o aparelho não informa |
| `bateria.tensaoMv` / `.ciclos` | número | Tensão em mV; ciclos de carga (só Android 14+ e só em aparelhos que informam) |
| `rede.ssid` | texto | Só no Wi-Fi e com a permissão de localização concedida: o nome da rede |
| `rede.servidor` | objeto | Conexão com o servidor da telemetria, medida no envio anterior (5 conexões TCP): `latenciaMs` (mediana, `null` se todas falharam), `perdaPct` (conexões que falharam, de 0 a 100), `tentativas`, `medidoEm`. Ausente no primeiro envio |
| `hardware.memoria` | objeto | `totalMb`, `livreMb` e `baixa` (o Android sinalizou pouca memória) |
| `hardware.armazenamento` | objeto | `totalMb` e `livreMb` do armazenamento interno |
| `hardware.ligadoHaSegundos` / `.reinicios` | número | Tempo desde que o aparelho ligou; quantas vezes já reiniciou (ausente se o Android não informa) |
| `hardware.modoAviao` / `.telaLigada` | verdadeiro/falso | Modo avião ligado; tela acesa |
| `seguranca.deviceOwner` / `.modoKiosk` | verdadeiro/falso | O HubWeb é device owner; o modo kiosk está ativo |
| `seguranca.bloqueioDeTela` | verdadeiro/falso | O aparelho tem senha, PIN ou padrão de bloqueio |
| `seguranca.patchSeguranca` | texto | Data do patch de segurança do Android (`AAAA-MM-DD`) |
| `seguranca.root` | verdadeiro/falso | Indício de root (heurística: build de teste ou binário `su`); quem esconde o root não é detectado |
| `app.tela` | texto | `launcher`, `browser` (um sistema aberto) ou `settings` |
| `app.sistemaAberto` | texto ou `null` | `nome` do sistema na tela agora |
| `app.naMemoria[]` | lista | Sistemas mantidos abertos: `sistema`, `carregando`, `carregado` (a primeira carga terminou), `erro` (último erro de carga, ex.: `net::ERR_NAME_NOT_RESOLVED`, ou `null`) e `atualizacaoAutoMinutos` (intervalo da atualização automática em vigor; 0 = desligada) |
| `app.abertoHaSegundos` / `.ultimoToqueHaSegundos` | número | Há quanto tempo o app está rodando; há quanto tempo não recebe toque nem tecla |
| `lista` | objeto | `aplicadaEm` (UTC da última lista aplicada, `null` se nunca), `erro` (da última busca, ou `null`), `versao` (a chave `versao` do JSON, se houver) e `sistemas` (quantidade) |
| `dicas` | objeto | `aplicadaEm` e `erro`, como na lista |
| `politicas` | objeto | Segurança em vigor: `bloqueio` (motivo: `desativado`, `versao`, `seguranca`, `semLista` ou `null`), `mensagem` (a mensagem mostrada no bloqueio), `rede` e `cerca` (texto do estado), `adulterado[]` (sinais encontrados), `desvioRelogioSegundos`, `versaoMinimaAtendida`, `capturaBloqueada` (captura de tela proibida agora), `redeAtual` (`tipo` = `wifi`, `movel`, `ethernet`, `nenhuma` ou `outra`; no Wi-Fi, `ssid` e `bssid`, `null` sem a permissão de localização) e `redesPermitidas` (quantidade na lista, ou `null`) |
| `relogio` | objeto | Hora do servidor: `sincronizadoNestaExecucao`, `ultimaSincronizacaoEm` (UTC, `null` se nunca) e `desvioSegundos` (servidor menos aparelho) |
| `configuracoes` | objeto | Proteção das Configurações: `senhaDefinida`, `tentativasErradas` (seguidas), `tentativasMaximas`, `bloqueada` e `bloqueadaAte` (UTC, `null` se livre) |
| `atualizacao` | objeto | Regras em vigor: `lista`, `dicas` e `app`, cada uma com `ativo`, `somenteConfiguracoes` e `intervaloMinimoSegundos`; a `lista` também `botaoNoHub` (efetivo) e `segundoPlanoHoras`; o `app` também `versaoMinima`, `versaoMaxima`, `rolloutPercentual`, `noRollout` (este aparelho já entra na etapa), `urgente` (abaixo da versão mínima), `gecko` (variante pedida pela lista; `null` sem a chave) e `geckoInstalado` |
| `segundoPlano` | objeto | Busca da lista com o app fechado: `horas` (efetivo; 0 = desligada), `ultimaEm` (UTC, `null` se nunca rodou) e `resultado` (`atualizada` ou `falhou: ...`) |
| `notificacoes` | objeto | `estado` (`ligadas`, `desligadas` ou `sem_bloco`), `frequenciaSegundos`, `ultimaConsultaEm` (UTC da última consulta que deu certo), `erro` (da última consulta, ou `null`), `alertasAtivos`, `popupNaTela` (`id` ou `null`), `popupsNaFila`, `ultimoPopup` (`id` do último encerrado) e `audioGuardado` (`arquivos`, `bytes` e `limiteMb` dos áudios guardados no aparelho) |
| `registroUso` | objeto | Registro de uso detalhado: `ativo`, `pendentes` (registros esperando confirmação), `ultimoEnvioEm` e `erro` |
| `colaborador` | objeto ou `null` | Colaborador identificado (`codigo`, `nome`, `login`, `desde`); `null` se ninguém |
| `autenticacao` | objeto | `ativa`, `app`, `sistemas[]`, `identificado`, `tentativasErradas` e `bloqueadaAte` (UTC, `null` se livre) |
| `comandos` | objeto | `pendentes` (da lista, ainda não executados neste aparelho) e `ultimo` (`id`, `tipo`, `em` e `resultado` do último executado, ou `null`); `rotinas` (das rotinas programadas): `total`, `ativas`, `ultima` (`id`, `tipo`, `em`, `resultado`) e `proxima` (`id`, `tipo`, `em`) |
| `permissoes` | objeto | `localizacao`, `localizacaoLigada`, `camera`, `armazenamento` (`null` no Android 10 ou mais) e `ignoraOtimizacaoBateria`: explicam por que a rede não é lida, a cerca não confere ou o segundo plano é interrompido |
| `uso` | objeto | Uso desde o último envio bem-sucedido (se um envio falha, o uso vai junto no seguinte): `periodoSegundos` e `sistemas[]` com `sistema`, `segundos` (tempo na tela, com o app em primeiro plano) e `aberturas`; os apps do aparelho (`pacote`) entram pelo nome do item, com o tempo fora do HubWeb (veja `medirTempo`) |
| `localizacao` | objeto ou `null` | `null` se a lista desligou a localização (`telemetria.localizacao: false`) |
| `localizacao.status` | texto | `ok`, `sem_permissao` (o usuário negou) ou `sem_fix` (ainda sem posição). Só com `ok` vêm os campos abaixo |
| `localizacao.lat` / `.lon` | número | Graus decimais |
| `localizacao.precisaoM` | número | Raio de incerteza em metros |
| `localizacao.idadeSegundos` | número | Há quanto tempo foi obtida essa posição |
| `localizacao.provedor` | texto | `gps` ou `network` |
| `usuarios` | lista | O que **cada detecção** de usuário encontrou, em todos os sistemas; vazia se nenhuma achou ninguém |
| `usuarios[].sistema` | texto | `nome` do item em `apps` |
| `usuarios[].login` | texto | O login detectado |
| `usuarios[].desde` | texto | Quando essa detecção viu esse login (UTC) |
| `usuarios[].fonte` | texto | Tipo da detecção: `endpoint`, `elemento`, `cookie`, `storage`, `js`, `url`, `titulo`, `resposta`, `formulario`, `requisicao` ou `cracha` |
| `usuarios[].modo` | texto | `evento` (essa detecção também envia eventos) ou `continuo` (só aparece aqui) |
| `usuarioAtual` | objeto ou `null` | O login detectado mais recentemente, em qualquer sistema |

Variações do `payload` (só os campos que mudam):

```json
{ "rede": { "tipo": "celular", "ip": "10.20.30.40", "sinalDbm": -92 },
  "localizacao": { "status": "sem_permissao" }, "usuarios": [], "usuarioAtual": null }
```
```json
{ "rede": { "tipo": "nenhuma", "ip": null },
  "bateria": { "nivel": 14, "carregando": false, "fonte": null },
  "localizacao": { "status": "sem_fix" } }
```
```json
{ "localizacao": null }
```
(o último é o caso de `"localizacao": false` no bloco `telemetria`)

Com o aparelho sem rede, o envio falha e se perde, então `rede.tipo: "nenhuma"` raramente chega ao servidor: só se a conexão voltar entre a leitura dos dados e o envio.

### 3. Eventos de usuário: `tipo: "evento"`

```
POST https://api.exemplo.com/hubweb/telemetria     (o mesmo da telemetria)
POST https://api.exemplo.com/hubweb/eventos        (se houver "eventos.url")
Content-Type: application/json; charset=utf-8
Authorization: Bearer <token>        (se houver)
```

Só as detecções **por evento** (`formulario`, `requisicao`, `resposta`, `cracha`, ou qualquer uma com `"envio": "evento"`) enviam, e só se os eventos não estiverem desligados (`eventos.ativo`). Os tipos de consulta contínua não geram evento: aparecem em `usuarios` na telemetria.

#### Eventos de erro

Falhas do app vão **na hora**, com `tipo: "evento"` e `evento: "erro"`, para o mesmo destino dos eventos de usuário. O envelope é o mesmo, com `fonte` igual à categoria, `usuario` nulo e o bloco `erro`:

```json
{ "tipo": "evento", "payload": {
  "evento": "erro", "timestamp": "2026-11-22T20:15:44Z", "dispositivo": { "...": "..." },
  "sistema": "Windmill", "usuario": null, "fonte": "rede", "usuarioAnterior": null,
  "erro": {
    "categoria": "rede", "detalhe": "-2 net::ERR_NAME_NOT_RESOLVED", "url": "https://exemplo.com/app",
    "detalhes": { "codigo": -2, "descricao": "net::ERR_NAME_NOT_RESOLVED", "metodo": "GET", "host": "exemplo.com", "esquema": "https" },
    "contexto": {
      "app": "1.0.24", "webview": "126.0.6478.122", "android": "11 (API 30)", "modelo": "Zebra TC52", "serial": "7C1E94B0A25D3F68",
      "tela": "browser", "sistemaAberto": "Windmill", "motor": "webview", "urlAtual": "https://exemplo.com/app", "usuario": "joao.silva",
      "rede": { "tipo": "wifi", "ip": "192.168.0.15", "sinalDbm": -78 },
      "abertoHaSegundos": 5400, "ultimoToqueHaSegundos": 12,
      "lista": { "aplicadaEm": "2026-11-22T20:00:03Z", "erro": null, "versao": 7 },
      "bateriaPercentual": 42, "carregando": false, "ramLivreMb": 812, "poucaMemoria": false, "armazenamentoLivreMb": 5120
    },
    "repeticoes": 3, "ocorrenciaNaSessao": 12
  }
} }
```

O bloco `erro` traz três grupos de detalhe, além de `categoria`, `detalhe` (resumo) e `url`:

- **`detalhes`**: os dados técnicos da falha, que mudam por categoria: `rede` (`codigo`, `descricao`, `metodo`, `host`, `esquema`), `http` (`status`, `motivo`, `metodo`, `tipoConteudo`, `host`), `certificado` (`erroPrimario`, `erro`, `host`, `emissor`, `titular`, `validoAte`), `url_bloqueada` (`metodo`, `quadroPrincipal`, `redirecionamento`, `gestoDoUsuario`, `esquema`, `origem`), `upload_bloqueado` (`tipos`, `multiplos`, `camera`), `download_bloqueado` (`tipoConteudo`, `permitirDownload`, `urlPermitida`, `arquivo`), `motor_crash` (`motor`, `tipo`: `crash` ou `kill`) e `crash` (`excecao`, `mensagem`, `thread`). No Gecko, `rede` e `url_bloqueada` trazem `motor: "gecko"` e a `categoria` do erro do Firefox.
- **`contexto`**: onde e em que condição aconteceu: versões do app e do WebView, Android e modelo, serial, tela e sistema abertos, motor, endereço atual (sem query), usuário detectado no sistema, rede (tipo, IP, sinal), tempo de app aberto e sem toque, situação da última lista, bateria, memória e armazenamento livres.
- **`repeticoes`** e **`ocorrenciaNaSessao`**: quantas vezes a mesma falha se repetiu e foi omitida desde o último envio, e o número do evento desde que o app abriu.

Os eventos `alerta` trazem o mesmo `contexto`.

| `categoria` | Quando |
|---|---|
| `rede` | a página inicial/principal não carregou (sem rede, DNS, tempo esgotado) |
| `http` | a página principal respondeu com status 4xx/5xx (`detalhe`: "HTTP 503") |
| `certificado` | certificado inválido (a página é bloqueada) |
| `url_bloqueada` | navegação fora de `urlPermitida` |
| `upload_bloqueado`, `download_bloqueado` | o sistema tentou, sem `permitirUpload`/`permitirDownload` (ou URL fora da lista) |
| `motor_crash` | o Gecko caiu ou foi encerrado pelo Android |
| `crash` | o HubWeb fechou por uma falha; vai na **abertura seguinte**, com `erro.pilha` e `erro.quando` (`sistema` vazio) |

A `url` vai sem a query (`?...`). A mesma falha no mesmo sistema só se repete a cada 10 minutos, com teto de 40 eventos por hora. Sem rede o evento vai para a fila do aparelho e sai depois (veja "Eventos sem rede"). O **histórico do aparelho** registra todas as ocorrências, inclusive as omitidas. `eventos.erros: false` desliga esta lista.

Login (a primeira vez que a detecção vê alguém):
```json
{
  "tipo": "evento",
  "payload": {
    "evento": "login",
    "timestamp": "2026-11-20T21:00:00Z",
    "dispositivo": { "nome": "TABLET-07", "nomeApp": "Expedição 07", "id": "9f3a1c2b7d4e5f60", "modelo": "Galaxy Tab A8", "android": "11", "app": "1.0.2" },
    "sistema": "Webmail",
    "usuario": "joao.silva",
    "fonte": "formulario",
    "usuarioAnterior": null
  }
}
```

Troca (outro login na mesma detecção; `usuarioAnterior` traz quem estava):
```json
{ "tipo": "evento",
  "payload": { "evento": "troca", "timestamp": "2026-11-20T22:10:00Z", "dispositivo": { "...": "..." },
               "sistema": "Webmail", "usuario": "maria.souza", "fonte": "cracha", "usuarioAnterior": "joao.silva" } }
```

Logout (`usuario` é quem saiu):
```json
{ "tipo": "evento",
  "payload": { "evento": "logout", "timestamp": "2026-11-20T22:30:00Z", "dispositivo": { "...": "..." },
               "sistema": "Webmail", "usuario": "maria.souza", "fonte": "timeout", "usuarioAnterior": null } }
```

| Campo do `payload` | Descrição |
|---|---|
| `evento` | `login`, `troca` ou `logout` |
| `timestamp` | UTC, ISO 8601 |
| `dispositivo` | Igual ao da telemetria |
| `sistema` | `nome` do item em `apps`. Cada sistema tem o seu usuário; quem usa vários sistemas gera eventos separados para cada um |
| `usuario` | O login |
| `fonte` | Tipo da detecção que gerou o evento. No logout de um crachá desligado pelo timeout de inatividade, vale `timeout` |
| `usuarioAnterior` | Só na `troca`; senão `null` |
| `colaborador` | O colaborador identificado agora (`codigo`, `nome`, `login`, `desde`), ou `null` (bloco `autenticacao`) |
| `dados` | Só em alguns eventos (`entrada`, `saida`, `entrada_recusada`, `app_aberto`, `app_fechado`, `flutuante_aberto`): informações extras do evento |

**Quando cada evento sai:** `login` na primeira vez que a detecção vê um login; `troca` quando o login muda; `logout` quando a detecção deixa de ver o usuário (nos tipos de consulta, depois de duas leituras vazias seguidas) ou quando o timeout desliga um crachá. O `formulario` não detecta logout por si só.

**Botão flutuante** (`flutuante_aberto`): sai **a cada abertura** de um botão flutuante, com `sistema` (o nome do item, ou `Calculadora`), `timestamp`, `usuario` (se detectado naquele sistema), `fonte: "flutuante"` e `dados.tipo` (`sistema`, `app` ou `calculadora`; em `app` vem `dados.pacote`). Para contar aberturas, conte os eventos no servidor. Sem rede, entram na fila (até 200). `eventos.flutuantes: false` desliga.

### 4. Testar o receptor com `curl`

```bash
# Telemetria
curl -X POST "https://api.exemplo.com/hubweb/telemetria" \
  -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{"tipo":"telemetria","payload":{"timestamp":"2026-11-20T21:30:00Z","dispositivo":{"nome":"TESTE","id":"abc","modelo":"PC","android":"-","app":"1.0.2"},"rede":{"tipo":"wifi","ip":"192.168.0.15"},"bateria":{"nivel":80,"carregando":false,"fonte":null},"localizacao":null,"usuarios":[],"usuarioAtual":null}}'

# Evento de login (no mesmo endpoint; muda só o tipo)
curl -X POST "https://api.exemplo.com/hubweb/telemetria" \
  -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{"tipo":"evento","payload":{"evento":"login","timestamp":"2026-11-20T21:00:00Z","dispositivo":{"nome":"TESTE","id":"abc","modelo":"PC","android":"-","app":"1.0.2"},"sistema":"Webmail","usuario":"joao.silva","fonte":"formulario","usuarioAnterior":null}}'
```
Uma resposta `2xx` (por exemplo `{"ok": true}`) é o que o app espera. O servidor deve atender os dois tipos e ignorar, com `2xx`, os que não conhece.
## Personalização do hub e da barra dos sistemas

### Cabeçalho do hub: bloco `aparencia` (raiz do JSON)
```json
"aparencia": {
  "nome": "Minha Empresa",
  "logoUrl": "https://exemplo.com/hubweb/logo.png",
  "logoAltura": 32,
  "ocultarAtualizar": false,
  "ocultarConfiguracoes": false,
  "ocultarUltimaAtualizacao": false,
  "ocultarAvisoLista": false,
  "toquesSecreto": 7,
  "colunas": 0,
  "itensPorPagina": 0,
  "indicadorPaginas": true
}
```

| Campo | Padrão | Efeito |
|---|---|---|
| `nome` | `HubWeb` | Título do cabeçalho do hub. Só muda o texto dentro do app; o nome embaixo do ícone no launcher do Android não muda |
| `logoUrl` | (sem logo) | Imagem (PNG/JPG/WebP, até 15 MB) mostrada no cabeçalho **no lugar do nome**, alinhada à esquerda. É baixada uma vez e guardada no aparelho; só baixa de novo se a URL mudar (igual ao `fundoUrl`). Sem o campo, a logo é removida e volta o nome. Se o download falhar, continua a anterior e tenta de novo na próxima atualização |
| `logoAltura` | `32` | Altura da logo em dp (16 a 96); a largura acompanha a proporção da imagem |
| `ocultarAtualizar` | `false` | Esconde o botão de recarregar a lista (e o indicador de carregamento do cabeçalho). Para esconder só a seta e manter o resto, veja `atualizacao.lista.botaoNoHub`. Nas Configurações continua o botão **Atualizar agora**, que busca a lista e as dicas na hora, e as datas da última atualização de cada uma |
| `ocultarConfiguracoes` | `false` | Esconde a engrenagem. Veja o segredo abaixo |
| `ocultarUltimaAtualizacao` | `false` | Esconde a linha "Lista atualizada em ...". Os avisos de problema (sem acesso à lista, falha ao carregar) continuam aparecendo, a menos que `ocultarAvisoLista` esteja ligado |
| `ocultarAvisoLista` | `false` | Esconde o aviso de que a lista não pôde ser obtida ("Sem acesso à lista — usando cache de ...", "Falha ao carregar a lista: ..."). O app segue usando o cache; o erro continua nas Configurações e na telemetria |
| `toquesSecreto` | `7` | Quantos toques rápidos (cada um a menos de 1,5 s do anterior; de 3 a 20) no título ou na logo abrem as configurações |
| `colunas` | `0` | Colunas do grid do hub (1 a 8). `0` ou ausente = automático, conforme a largura da tela |
| `itensPorPagina` | `0` | Divide o hub em **páginas**: quantos cartões por página (1 a 200), na ordem de grupo, `ordem` e nome. O usuário troca de página **deslizando para os lados**, e bolinhas embaixo mostram a atual. `0` ou ausente = tudo numa tela só. Se algum item tem `pagina`, vale ela e este número é ignorado |
| `indicadorPaginas` | `true` | Mostra as bolinhas que indicam a página do hub (só quando há páginas) |

**Segredo para entrar nas configurações:** com a engrenagem oculta, toque **7 vezes seguidas** no título (ou na logo) do cabeçalho. Funciona também com a engrenagem visível. Ele só abre o mesmo acesso da engrenagem: **se a lista tem senha de administração, ela continua sendo pedida**. O segredo esconde o caminho, não protege nada sozinho; a proteção é a senha.

Para o app mostrar a logo, a `logoUrl` precisa ser `http` ou `https`; o token da lista só vai na requisição se for o mesmo servidor e `https`.

### Barra dos sistemas: bloco `barra` (em cada item de `apps`)
```json
"barra": { "visivel": true, "voltar": true, "atualizar": true, "inicio": false }
```

| Campo | Padrão | Efeito |
|---|---|---|
| `visivel` | `true` | A barra já abre **visível** (`true`) ou **oculta** (`false`) quando o usuário entra no sistema. Oculta, aparece só o botãozinho no canto superior direito para mostrá-la; o usuário alterna quando quiser |
| `voltar` | `true` | Botão de voltar na página |
| `atualizar` | `true` | Botão de atualizar a página |
| `inicio` | `true` | Botão de página inicial |

O botão de volta ao launcher, o do leitor de código, o de trocar usuário (crachá) e o de esconder a barra não podem ser ocultados. Nos botões flutuantes (popup), `atualizar` e `inicio` também valem para o cabeçalho do popup (o de fechar fica sempre). O botão **Voltar do Android** continua navegando para trás normalmente.

## Atualização automática dos sistemas

Recarrega a página de um sistema sozinha, de tempos em tempos (um painel que fica na tela, uma fila que precisa ficar em dia). Vem **desligada**; o administrador liga pelo JSON e, se quiser, deixa o **usuário** ligar, desligar e escolher o intervalo.

```json
"atualizacaoAuto": { "ativo": true, "minutos": 15, "usuarioPode": true }
```

Forma curta: `"atualizacaoAuto": 15` (liga, a cada 15 min), `true` (liga com o padrão) ou `false`. Para todos os sistemas de uma vez, o mesmo bloco na **raiz** com o nome `atualizacaoAutoPadrao`; o que o item define vence, o que ele não define vem da raiz.

| Chave | Padrão | O que faz |
|---|---|---|
| `ativo` | `false` | Liga a atualização automática do sistema |
| `minutos` | `30` | Intervalo desde o **último carregamento** da página (1 a 1440). Abrir ou navegar zera a contagem |
| `somenteOcioso` | `true` | Só recarrega se o aparelho está sem toque, tecla ou leitura de código há `ociosoSegundos`; se o usuário está usando, espera e tenta de novo a cada 15 s. `false` recarrega na hora marcada. Só vale para o sistema da tela |
| `ociosoSegundos` | `60` | Tempo parado exigido por `somenteOcioso` (0 a 3600) |
| `paginaInicial` | `false` | `false` recarrega a página em que o usuário está; `true` volta à `urlInicial` (com as variáveis atuais) |
| `naoSeEditando` | `true` | Não recarrega enquanto o foco está num campo de texto da página (não perde o que foi digitado). Só WebView: o Gecko não informa |
| `segundoPlano` | `false` | Também recarrega os sistemas abertos na memória mas escondidos. Só WebView |
| `usuarioPode` | `false` | Põe um botão na barra do sistema (ícone de setas circulares, azul quando ligada) para o usuário ligar/desligar e escolher o intervalo, **sem senha**. A escolha dele fica no aparelho e vale sobre `ativo` e `minutos`; sem `usuarioPode`, só o JSON manda |
| `opcoesMinutos` | `[5, 10, 15, 30, 60]` | Intervalos oferecidos ao usuário (1 a 1440, até 12) |
| `titulo` | `"Atualização automática"` | Título do diálogo e descrição do botão |
| `rotulo` | `"Atualizar sozinho"` | Texto da chave liga/desliga do diálogo |
| `textoOpcao` | `"A cada {min} min"` | Texto de cada intervalo; `{min}` vira o número |
| `textoFechar` | `"Fechar"` | Texto do botão que fecha o diálogo |

Cuidados: não vale para apps do celular (`pacote`) nem para os botões flutuantes. Com a barra do sistema escondida (`barra.visivel`), o botão aparece quando o usuário a mostra. Recarregar perde o que não foi enviado: prefira `somenteOcioso` e `naoSeEditando` ligados em sistemas de digitação. A telemetria traz `atualizacaoAutoMinutos` em cada sistema aberto e o histórico do aparelho registra cada recarga automática.

## Atualização do próprio app (sem a Play Store)
O app procura versão nova sozinho no **GitHub Releases** do projeto (o repositório está fixo no app, em `AppUpdater.REPO`, em `AppUpdate.kt`; troque-o se fizer um fork). A lista **não** traz endereço, versão nem hash: ela só liga, desliga e regula a verificação, no bloco `atualizacao.app`:

```json
"atualizacao": { "app": { "ativo": true, "intervaloMinimoSegundos": 21600, "quando": ["abrir", "hub"], "espalharSegundos": 300 } }
```

- **`gecko`** (`true` ou `false`): escolhe a variante do app **neste aparelho**, com ou sem o motor Gecko (Firefox). Veja "Com ou sem Gecko", abaixo. Sem o campo, o aparelho fica com a que já tem.
- **`versaoMaxima`** (ex.: `"1.0.30"`): o app só atualiza **até essa versão**, inclusive. Com ela, o app olha os Releases recentes e oferece a maior versão que não passa do teto; versão mais nova no GitHub é ignorada. Assim a atualização só avança quando você sobe o número (ou tira o campo para liberar a mais nova). Quem já está acima do teto não volta atrás. Combina com `rollout`: o teto define até onde, o `rollout` define quem. Sem o campo, vale sempre a versão mais nova.
- **`ativo`: `false` desliga a verificação por completo** (sem consulta ao GitHub, sem aviso e sem o botão nas Configurações). Padrão `true`.
- Os demais campos são os da regra da lista (veja "Atualização da lista e das dicas"). Padrão: a cada **6 h**, ao abrir o app e ao voltar ao hub. O intervalo fica guardado no aparelho.
- **Como acha a versão:** consulta o último Release (não rascunho, não pré-lançamento) e compara a tag (`v1.0.4`) com o `versionName` instalado. A consulta é anônima: o GitHub limita cerca de 60 por hora por endereço IP, então com muitos aparelhos na mesma rede mantenha o intervalo longo e use `espalharSegundos`.
- **O que baixa:** com Gecko, o primeiro anexo `.apk` do Release; sem Gecko, o anexo `-semgecko.apk.bin`. O SHA-256 vem do próprio GitHub (campo `digest` do arquivo); no APK com Gecko, na falta dele, vale a linha "SHA-256 do APK" da descrição, que o workflow de release escreve.
- **Aparelho comum:** quando o hub aparece, há um aviso "Nova versão do HubWeb" com **Atualizar** e **Depois**. Na primeira vez o Android pede para liberar **"Instalar apps desconhecidos"** para o HubWeb; depois, o usuário **confirma a instalação** na tela do Android. Não há como instalar sem essa confirmação.
- **Device owner:** a instalação é **silenciosa**, feita sozinha quando o hub está na tela (para não derrubar um sistema em uso). O app fecha ao atualizar e tenta reabrir; o Android pode impedir isso em segundo plano.
- **Nas Configurações:** aparecem a versão instalada, a situação, o andamento e os botões **Verificar atualização do app** e **Atualizar o app agora**.
- **Segurança:** só https, só arquivos do próprio repositório (`github.com/<REPO>/releases/download/...`), SHA-256 conferido, pacote e `versionCode` conferidos, e o Android só aceita se a **assinatura for a mesma** do app instalado. Guarde bem a chave (`.jks`): quem a tem e consegue publicar um Release atualiza todos os aparelhos.
- **Para publicar uma atualização:** suba `versionCode` e `versionName` em `app/build.gradle.kts` e envie a tag `vX.Y.Z` (o workflow `release.yml` compila, assina e cria o Release). Não é preciso mexer na lista.
- **Play Store:** a política da loja não permite que um app instalado por ela se atualize por conta própria. Em versão publicada lá, retire o `AppUpdate.kt`, a permissão `REQUEST_INSTALL_PACKAGES` e os dois receivers do manifesto.

### Com ou sem Gecko
Cada Release traz duas variantes do mesmo app, com a mesma assinatura:

| Variante | Arquivo no Release | Tamanho aproximado |
|---|---|---|
| Com Gecko | `HubWeb-<versão>.apk` | 90 MB |
| Sem Gecko | `HubWeb-<versão>-semgecko.apk.bin` (para instalar à mão, renomeie para `.apk`) | 8 MB |

O arquivo sem Gecko não termina em `.apk` de propósito: os apps até a 1.0.28 pegam o primeiro `.apk` e continuam recebendo o com Gecko.

```json
"atualizacao": { "app": { "gecko": false } }
```

- Se a variante instalada for diferente da pedida, o app baixa e instala a pedida, **mesmo sem versão nova** (reinstala a mesma versão). Quando a lista muda a chave, a consulta não espera o intervalo mínimo (continuam valendo `quando` e `espalharSegundos`).
- A troca segue as demais regras do bloco: `ativo`, `somenteConfiguracoes`, `rollout`, `versaoMaxima` e a confirmação do usuário em aparelho sem device owner.
- Precisa de um Release **a partir da 1.0.29**, igual ou acima da versão instalada (o app nunca volta de versão). O aparelho também precisa já estar na 1.0.29 ou acima: as anteriores ignoram a chave.
- Os dados e as configurações ficam. Sem Gecko, os sistemas `gecko` abrem no WebView, e é preciso entrar de novo neles (o login é separado por motor).
- A chave vale para todos os aparelhos que baixam a mesma lista. Para variar por aparelho, entregue um JSON diferente a cada um.
- A telemetria informa em `atualizacao.app` a variante pedida (`gecko`) e a instalada (`geckoInstalado`); as Configurações mostram a instalada ao lado da versão.

## Atualização da lista e das dicas (muitos aparelhos)

Quanto mais aparelhos, mais importa **quando** cada um consulta o servidor. Tudo isto é definido no próprio JSON da lista, no bloco `atualizacao`, com uma regra para a lista, outra para as dicas e outra para a verificação de versão nova do app (veja "Atualização do próprio app"):

```json
"atualizacao": {
  "lista": { "intervaloMinimoSegundos": 300, "quando": ["abrir", "hub"], "espalharSegundos": 30 },
  "dicas": { "intervaloMinimoSegundos": 900, "quando": ["abrir"],        "espalharSegundos": 60 },
  "app":   { "ativo": true }
}
```

| Campo | Padrão | Efeito |
|---|---|---|
| `intervaloMinimoSegundos` | `60` | Tempo mínimo entre duas buscas automáticas (de 10 a 86400). Conta desde a **última tentativa** (com sucesso ou falha) e fica guardado no aparelho: fechar e abrir o app **não** zera o intervalo |
| `quando` | `["abrir"]` | O que dispara uma busca automática: `abrir` (o app foi aberto ou trazido para a frente) e/ou `hub` (o usuário voltou ao launcher, por exemplo ao sair de um sistema ou das configurações). `[]` = nenhuma busca automática, só o botão |
| `espalharSegundos` | `0` | Cada busca automática espera um tempo **aleatório de 0 a N segundos** antes de sair. Serve para dezenas de aparelhos que abrem juntos (troca de turno) não baterem no servidor no mesmo instante |
| `ativo` | `true` | `false` **desliga a busca automática** daquela regra. Na lista e nas dicas o botão de atualizar continua funcionando; em `app`, a verificação de versão nova é desligada por completo |
| `somenteConfiguracoes` | `false` | `true` faz a regra **só atualizar pelas Configurações do app** (botão "Atualizar agora", "Verificar atualização do app" e "Salvar"): nenhuma busca automática, nem em segundo plano, e o botão de atualizar do hub some (a menos que `botaoNoHub` na regra da `lista` seja `true`). Na regra `app` some também o aviso de versão nova no hub e a instalação sozinha do device owner. Sem lista em cache, a primeira busca acontece mesmo assim. Serve para quem quer controlar a hora de atualizar, aparelho por aparelho |
| `botaoNoHub` | `null` | Só na regra `lista`: mostra (`true`) ou esconde (`false`) a seta de atualizar do hub. Sem o campo, a seta aparece, exceto com `somenteConfiguracoes: true`. `aparencia.ocultarAtualizar` esconde de qualquer jeito. Ao tocar, a seta busca na hora, mesmo com `somenteConfiguracoes` |
| `segundoPlanoHoras` | `6` | **Só na regra `lista`.** De quantas em quantas horas buscar a lista com o app **fechado** (0 a 168; `0` desliga). Veja "Busca em segundo plano" abaixo |

**Como as regras se combinam**
- Uma busca automática só sai se o gatilho está em `quando` **e** o intervalo mínimo já passou. Os dois valem sempre; ausentes no JSON, valem os padrões acima (abrir, 60 s).
- **Exceções, que ignoram os gatilhos:** o botão de atualizar do hub, o **Atualizar agora** das configurações (lista e dicas) e o "Salvar" das configurações buscam a lista na hora, sem intervalo (só seguram um segundo toque em menos de 5 s e não esperam o `espalharSegundos`). Sem lista em cache (primeira vez) a busca sai em qualquer gatilho, mas ainda respeita o intervalo se a anterior falhou há pouco. Um endereço de dicas novo baixa já.
- **A regra vem do último JSON recebido** (fica em cache). Mudar `atualizacao` só vale depois que cada aparelho baixar a lista nova, o que pode levar até o intervalo antigo. Na primeira abertura, valem os padrões.
- A lista alterada manualmente pelo botão atualiza também as dicas só se o endereço delas mudou.
- Em Configurações aparece a regra em vigor: "Lista: ao abrir o app e ao voltar ao hub, no mínimo a cada 5 min, espalhada em até 30 s".

**Busca em segundo plano (app fechado)**
Além das buscas de dentro do app, o aparelho baixa a lista sozinho, com o app fechado, para que ela já esteja atualizada quando alguém abrir (e para que `desativado`/`remover` valham mesmo em aparelhos parados). Três gatilhos: a cada `segundoPlanoHoras` (o Android escolhe o momento, no mínimo a cada 15 min e só com rede), ao **ligar o aparelho** e logo depois de o **app ser atualizado**.
- Só começa depois que o app foi **aberto uma vez** (antes disso o Android não entrega nada a um app que nunca abriu) e só em aparelho com URL da lista configurada.
- Respeita `atualizacao.lista.ativo` (`false` desliga também a busca em segundo plano) e não repete se o app acabou de buscar (menos de 1 min).
- Em segundo plano o app **só baixa e guarda** a lista (conferindo a assinatura). Comandos remotos e a tela de remoção só rodam quando o app é aberto; a lista com `remover` conta como uma das duas buscas seguidas exigidas, então um aparelho parado pode ser removido na primeira abertura seguinte.
- Fabricantes com economia de bateria agressiva (Xiaomi, Huawei...) podem atrasar ou impedir a busca: libere o app da otimização de bateria nesses aparelhos. Cada busca vai para o Diagnóstico ("lista (segundo plano) → atualizada").

**Dimensionando (a conta)**
No pior caso, cada aparelho faz `3600 ÷ intervalo` buscas por hora de uso. Com 80 aparelhos: intervalo de 60 s ≈ 4 800 buscas por hora; 300 s ≈ 960; 900 s ≈ 320. A **telemetria** tem a sua própria frequência (`telemetria.frequenciaSegundos`, 60 s por padrão) e pesa mais: 80 aparelhos × 60 s ≈ 80 envios por minuto, **fora** deste bloco. Um ponto de partida razoável: lista a cada 5 a 15 min, dicas a cada 15 a 60 min, e `espalharSegundos` de 30 a 60.

## Dicas (telas de carregamento)

Como as dicas das telas de carregamento dos jogos: enquanto um sistema abre, o app mostra uma dica sorteada, em vez de uma tela em branco. É um **terceiro endpoint**, que o app só **baixa** (`GET`), com as configurações das dicas e a lista de dicas. O endereço fica no bloco `dicas` da lista:

```json
"dicas": { "url": "https://api.exemplo.com/hubweb/dicas", "token": "opcional" }
```

- O app baixa conforme a regra `atualizacao.dicas` (veja "Atualização da lista e das dicas") e na hora em que a `url` muda, e guarda o último JSON válido: se o endpoint cair, vale o cache. Se o bloco `dicas` sair da lista, as dicas somem e o cache é apagado.
- O token vai só por `https`; sem `dicas.token`, vale o da lista, se for o mesmo servidor.
- Sem o bloco `dicas`, ou sem nenhuma dica ativa, nada aparece.

### Formato do endpoint
Um objeto com `configuracoes` e `dicas` (a raiz também pode ser só a lista de dicas, com as configurações padrão). O arquivo `exemplo-dicas.json` e a aba **Exemplo de dicas** do app mostram um completo.

```json
{
  "versao": 1,
  "configuracoes": { "habilitado": true, "mostrarEm": ["abertura", "hub"], "ordem": "aleatoria",
                     "titulo": "Você sabia?", "atrasoMs": 400, "duracaoMinimaMs": 1500,
                     "trocarACadaSegundos": 8, "corFundo": "#1A237E", "corTexto": "#FFFFFF",
  "dicas": [
    { "id": "bateria", "titulo": "Bateria", "texto": "Coloque o tablet no carregador ao fim do turno.", "peso": 3 },
    { "id": "webmail-anexos", "texto": "Anexos acima de 20 MB não são enviados; use um link compartilhado.", "sistemas": ["Webmail"] }
  ]
}
```

**`configuracoes`**

| Campo | Padrão | Efeito |
|---|---|---|
| `habilitado` | `true` | `false` desliga as dicas sem tirar o bloco da lista |
| `mostrarEm` | `["abertura"]` | Onde aparecem (pode combinar): `abertura` = enquanto um sistema abre (a primeira página); `navegacao` = em toda página que demorar a carregar dentro do sistema; `hub` = uma caixa destacada, de cantos arredondados, com uma dica no launcher, logo acima do rodapé |
| `ordem` | `aleatoria` | `aleatoria` (respeita o `peso`) ou `sequencial` (em ordem, em volta) |
| `titulo` | `Dica` | Título padrão da dica (cada dica pode ter o seu) |
| `atrasoMs` | `400` | A tela de dica só aparece se o carregamento passar desse tempo (0 a 5000); páginas rápidas não piscam |
| `duracaoMinimaMs` | `1200` | Depois de aparecer, fica pelo menos esse tempo (0 a 10000), para dar tempo de ler |
| `trocarACadaSegundos` | `8` | Troca a dica a cada N s enquanto o carregamento durar, e na caixa do hub (3 a 120; `0` = não troca). O usuário também pode deslizar o dedo para os lados para ver a dica anterior ou a próxima, sem limite nos dois sentidos; ao deslizar, a contagem recomeça |
| `corFundo` / `corTexto` | índigo / branco | Cores da tela de dica durante o carregamento, em hexadecimal (`#RRGGBB`) |
| `hubCorFundo` / `hubCorTexto` | os de `corFundo` / `corTexto` | Cores da **caixa de dica do hub**. Se não forem informadas, a caixa usa `corFundo` e `corTexto` (e, sem elas, índigo e branco) |

**Cada item de `dicas`**

| Campo | Padrão | Efeito |
|---|---|---|
| `texto` | (obrigatório) | O texto da dica |
| `titulo` | o de `configuracoes` | Título desta dica |
| `id` | `d0`, `d1`... | Identificador livre (para você se organizar) |
| `sistemas` | todos | Lista de nomes de sistemas (o `nome` do item em `apps`) em que a dica vale. Vazio = qualquer sistema e o hub; na caixa do hub só aparecem as sem restrição |
| `peso` | `1` | Chance relativa no sorteio (1 a 100) |
| `ativa` | `true` | `false` esconde a dica sem apagá-la |

**Como a tela de dica se comporta:** cobre o sistema enquanto a página carrega, com o texto "Abrindo <sistema>", o título e a dica; **tocar nela a dispensa** e mostra a página. Se der erro de carregamento, o aviso de erro aparece por cima. Vale também para os sistemas abertos como botão flutuante (popup). Em Configurações aparece um resumo ("Dicas: N · atualizadas em ...") para conferir se o endpoint está sendo lido.

## Rodapé do launcher
Texto fixo na parte inferior do launcher, definido pelo campo `rodape` (raiz do JSON) e atualizado a cada 10 s. Variáveis aceitas:

| Variável | Valor |
|---|---|
| `{nome}` | Nome do aparelho no Android (Configurações → Sobre o telefone → Nome do dispositivo; se vazio, nome do Bluetooth; por fim fabricante e modelo) |
| `{nomeApp}` | Nome dado ao aparelho no app (`nomeDispositivo` da lista ou o das Configurações); vazio se não houver |
| `{ip}` | IPv4 local (prefere o Wi-Fi); "sem rede" se não houver |
| `{modelo}` | Fabricante e modelo |
| `{android}` | Versão do Android |
| `{app}` | Versão do HubWeb |
| `{id}` | Android ID do aparelho |
| `{serial}` | Serial próprio do HubWeb: um código gerado na primeira abertura e guardado no app; no Android 9 ou menos, com a permissão de armazenamento, também em `Documents/HubWeb/serial.txt`, o que o mantém ao reinstalar o app. Não sobrevive a reset de fábrica (nem, do Android 10 em diante, a reinstalar). Vai na telemetria e no POST da lista como `dispositivo.serial` |
| `{atualizacao}` | Data/hora da última lista recebida |

O rodapé aceita **todas** as variáveis da `urlInicial` (`{usuario:Sistema}`, `{ssid}`, `{bateria}`, `{urmoboNome}`...) e o valor alternativo `{a|b|"texto"}` (veja "Valor alternativo" abaixo).

Exemplos: `"rodape": "{nome} · {ip}"`, `"rodape": "Expedição | {nome} | {ip} | v{app}"`, texto sem variáveis (`"Setor Expedição"`) ou várias linhas com `\n`. **Sem o campo `rodape` (ou com `""`), nada é mostrado.** Variáveis desconhecidas ficam como escritas.

## Botões flutuantes
Botões redondos e arrastáveis (lembram a posição) sobre o launcher e os sistemas. O ícone no topo do launcher abre "Botões flutuantes", onde o usuário liga/desliga cada um, sem senha. Vêm desligados por padrão.

- **Calculadora:** abre uma calculadora em popup. Sem nada na lista, ela está disponível, é opcional e vem desligada; o usuário a liga na lista de escolha, e "Ocultar botão" dentro do popup também a desliga. A lista controla isso com o bloco `calculadora` na raiz:

  ```json
  "calculadora": { "habilitada": true, "obrigatoria": false, "inicial": true }
  ```

  | Campo | Padrão | Efeito |
  |---|---|---|
  | `habilitada` | `true` | `false` tira a calculadora de vez: sem botão e sem a opção na lista de escolha |
  | `obrigatoria` | `false` | `true` deixa o botão sempre ligado; o usuário não desliga (a opção aparece travada e some o "Ocultar botão") |
  | `inicial` | não definido (desligada) | Só vale se for opcional: `true` já vem ligada na primeira vez que a lista chega, `false` desligada. Depois manda a escolha do usuário; mudar o JSON não religa nem desliga |
  | `travada` | `false` | `true` trava a posição do botão da calculadora: não dá para arrastar, e ele fica em `posicao` |
  | `posicao` | `"inferior-direita"` | Um canto ou `{ "x": 0.9, "y": 0.8 }`, como nos demais botões flutuantes. Só vale com `travada` |

  O antigo `"calculadoraInicial": true/false` na raiz continua valendo e equivale a só o `inicial`.
- **Itens de `apps`:** cada item decide onde aparece, com três parâmetros:

  | Parâmetro | Padrão | Efeito |
  |---|---|---|
  | `hub` | `true` | Aparece como cartão no launcher |
  | `flutuante` | `false` | Também (ou só) vira um botão flutuante com popup |
  | `flutuanteObrigatorio` | `false` | Só vale com `flutuante: true`. `true` = botão sempre ligado, o usuário não pode desligar (aparece travado na lista de escolha); `false` = o usuário escolhe |
  | `flutuanteInicial` | `false` | Só vale com `flutuante: true` e sem `flutuanteObrigatorio`. Define se o botão **já vem ligado** quando a lista é baixada pela primeira vez (ou quando o item aparece pela primeira vez). Depois disso vale só a escolha do usuário: mudar o JSON não religa nem desliga o que ele escolheu |
  | `flutuanteTravado` | `false` | Só vale com `flutuante: true`. `true` trava a posição do botão: não dá para arrastar, e ele fica em `flutuantePosicao` (a posição que o usuário tinha salvado é ignorada) |
  | `flutuantePosicao` | `"inferior-direita"` | Um canto (`"inferior-direita"`, `"inferior-esquerda"`, `"superior-direita"`, `"superior-esquerda"`, `"meio-direita"`, `"meio-esquerda"`) ou `{ "x": 0.9, "y": 0.8 }` (fração da área livre, 0 a 1). Vários botões travados sem `flutuantePosicao` se empilham no canto inferior direito; com posição explícita não empilham (escolha lugares diferentes) |

  Combinações: só hub (padrão); hub + flutuante (nos dois lugares); só flutuante (`hub: false, flutuante: true`). O botão mostra o ícone do item (ou a inicial) e abre a URL num popup com atualizar, início e fechar; Voltar navega no histórico do popup e só fecha sem histórico. Todos os outros campos do item (`urlPermitida`, `icone`, `permitir*`...) valem igual no hub e no popup.
- **Formato antigo:** o array `flutuantes` na raiz (com `obrigatorio`) ainda é aceito e equivale a itens `hub: false, flutuante: true`, mas use `apps`.
- **Travar a posição:** por padrão todos os botões são arrastáveis e lembram onde foram deixados. Há dois jeitos de travar: **(1) pelo JSON**, por botão, com `flutuanteTravado` e `flutuantePosicao` (e `travada`/`posicao` na calculadora), que fixam o botão no lugar escolhido e ignoram a posição que o usuário tinha salvado; **(2) pelo usuário**, com a chave **"Travar a posição dos botões"** na lista de botões flutuantes (o ícone no topo do launcher), que congela todos onde estão. Botão travado continua clicável; só não arrasta. A posição (`flutuantePosicao` e `calculadora.posicao`) aceita o canto como texto (`"inferior-esquerda"`) ou como objeto (`{ "canto": "inferior-esquerda" }`), além de `{ "x": 0.9, "y": 0.8 }`.
- Os popups ficam vivos (mantêm a página) até o app fechar e não contam no limite de sistemas abertos.

## Cookies
Valem enquanto o aparelho não reiniciar e são compartilhados entre os sistemas. No primeiro start após um boot, cookies e storage são apagados.

## Leitores de código de barras
Leitores em modo teclado (keyboard wedge) funcionam direto nos campos da página. Leitores por intent (DataWedge etc.) devem ser configurados para saída por teclado.

## Leitor de código pela câmera
Com `"leitorCamera": true` no item, a barra do sistema (e o cabeçalho do popup, se for flutuante) ganha um botão de leitor. Fluxo: o usuário toca no campo da página, toca no botão, aponta a câmera; o app **digita o código no campo focado como um teclado** (eventos de tecla reais, para as páginas que escutam keydown) e envia `Enter` (padrão), `Tab` ou nada, conforme `leitorSufixo`.

- Lê códigos de barras 1D (EAN, Code 128, Code 39, ITF...) e 2D (QR, Data Matrix, PDF417...), offline, com a biblioteca ZXing. Aceita a câmera em retrato ou paisagem.
- Precisa da permissão de câmera (pedida na primeira abertura).
- Quebras de linha e outros caracteres de controle (comuns no fim de QR codes) são descartados antes de digitar.
- Se as teclas não alterarem o campo (campos numéricos ou com máscara costumam ignorá-las), o app grava o texto direto no campo e dispara os eventos `input` e `change`; nesse caso o valor do campo é substituído pelo código. O mesmo vale para caracteres que o teclado virtual não mapeia (acentos, símbolos raros).
- É independente de `permitirCamera` (que libera a câmera para a própria página).

## Modo kiosk
- **Sem device owner:** o HubWeb **não** fixa a tela, porque o Android exibiria o aviso de como desafixar (tela fixada pelo próprio usuário). O kiosk só esconde as barras do sistema e bloqueia o Voltar no launcher; o gesto de Início ainda sai do app.
- **Com device owner (kiosk de verdade):** o HubWeb trava o aparelho (sem Início/Recentes), sem aviso e sem saída pelo sistema. Em aparelho recém-resetado e sem contas Google:

```
adb shell dpm set-device-owner br.com.hubweb/.AdminReceiver
```
Depois ligue **Modo kiosk** nas configurações (ou `modoKiosk: true` na lista).

**Como sair do kiosk (também está em Configurações, que exige a senha):**
1. Na tela inicial, engrenagem → senha → desligue "Modo kiosk" → Salvar. Se a lista define `modoKiosk`, altere ou remova o campo na lista e atualize.
2. "Encerrar o HubWeb" fecha o app.
3. Para desinstalar um app que é device owner: Configurações → "Remover device owner". Sem isso, só restaurando o aparelho de fábrica.

## Logo
Um hub (anel central) ligado por seis conexões a seis nós, unidos por uma teia hexagonal, sobre um degradê índigo → azul → ciano. Um dos nós é âmbar (`#FFCA28`) e dá identidade ao desenho. Cores: `#1A237E`, `#1976D2`, `#26C6DA`, `#FFCA28` e branco.

- **No app:** ícone adaptativo (`res/drawable/ic_launcher_background.xml` e `ic_launcher_foreground.xml`), com versão monocromática para o ícone temático do Android 13+ e um ícone simples para o Android 7.x (`res/mipmap-mdpi`).
- **Fora do app:** `logo/hubweb-icone.svg` (só o ícone) e `logo/hubweb-logo-horizontal.svg` (ícone e nome). São vetores, então servem em qualquer tamanho; para uma imagem PNG (por exemplo 512×512 para uma loja de apps), exporte o SVG em um editor como o Inkscape ou o Figma.

## Testes automatizados
Há dois conjuntos, ambos rodados também no GitHub Actions (`build.yml`) a cada push e pull request:

```
node tools/testes/usuario.test.js          # script de detecção de usuário das páginas (12 testes; precisa do Node 18+)
./gradlew testDebugUnitTest                # leitura da lista, horários, rollout, hashes e versões (Windows: gradlew.bat)
```
- `tools/testes/usuario.test.js` carrega o `hubweb_user.js` de verdade num ambiente simulado e confere a validação da resposta (`sucesso`: status, campo/valor, erro, contem/naoContem, regex), os filtros de URL/método, iframes e `permitido`.
- `app/src/test/java/br/com/hubweb/` tem os testes em Kotlin (JUnit + Robolectric): `ConfigParseTest` (JSON da lista → configuração: desativado, remover, horários, PIN, comandos, orientação, versão máxima, rollout, segundo plano, atualização automática, lembrar colaborador, tempo de uso de apps), `NotificacoesParserTest` (pop-ups e alertas que o servidor devolve, áudio guardado), `RegistroUsoTest` (registro de uso: tempo ativo e parado, gravação, recuperação e confirmação), `RotinasTest` (rotinas programadas: horário diário, data fixa, intervalo, tolerância, validade), `SegurancaTest` (rede permitida, cerca, hora do servidor), `HorarioTest` (janelas, virada da meia-noite, dias) e `UtilitariosTest` (SHA-256, HMAC, comparação de versões, sorteio do rollout). O relatório fica em `app/build/reports/tests/testDebugUnitTest/index.html`.
- Ao criar uma regra nova da lista, acrescente o teste dela junto.

## Build
Requisitos: JDK 17 e o Android SDK (compileSdk 35). O Android Studio já traz os dois; ao abrir a pasta do projeto nele, o `local.properties` com o caminho do SDK é criado sozinho. Pela linha de comando, crie `local.properties` com `sdk.dir=<caminho do Android SDK>`.

```
./gradlew assembleDebug        # Windows: gradlew.bat assembleDebug
```
APK em `app/build/outputs/apk/debug/HubWeb <versão> debug.apk`.

**Release assinado:** copie `keystore.properties.example` para `keystore.properties`, preencha com a sua chave (o exemplo mostra como criá-la com o `keytool`) e rode `./gradlew assembleRelease`. O APK sai em `app/build/outputs/apk/release/HubWeb <versão>.apk`. Sem o `keystore.properties` o release sai **sem assinatura** e não instala. **Nunca** envie o `.jks` nem o `keystore.properties` ao repositório (o `.gitignore` já os ignora) e guarde a chave: sem a mesma chave os aparelhos não aceitam atualizar o app.

**Versão:** suba `versionCode` e `versionName` em `app/build.gradle.kts` a cada APK que for distribuir.

**Release automático (GitHub Actions):** o workflow `.github/workflows/release.yml` compila, assina e publica o release quando você envia uma tag `vX.Y.Z` (ela precisa ser igual ao `versionName`). Cadastre antes, em *Settings → Secrets and variables → Actions*, os segredos `KEYSTORE_BASE64` (o `.jks` em base64), `KEYSTORE_PASSWORD`, `KEY_ALIAS` e `KEY_PASSWORD`. Depois: suba a versão, faça o commit e rode `git tag v1.0.4 && git push origin v1.0.4`. O release sai com o `HubWeb-<versão>.apk` (com Gecko), o `HubWeb-<versão>-semgecko.apk.bin` (sem Gecko) e o SHA-256 de cada um na descrição, que o app usa para achar e conferir a atualização (a lista não precisa ser alterada). O workflow `build.yml` valida os JSON de exemplo, roda os testes automatizados e compila o debug a cada push e pull request.

Este README e os exemplos (`exemplo-apps.json`, `exemplo-dicas.json`) são copiados para dentro do app a cada build; edite sempre os da raiz do projeto.

## Licença
MIT, veja o arquivo `LICENSE`. O app usa a biblioteca ZXing (Apache 2.0) para ler códigos de barras.
