# HubWeb

Launcher de URLs para Android (Kotlin + Compose). Lista de sistemas vinda de um JSON remoto, cada um abre num WebView restrito.

## Documentação

1. [1. lista.md](docs/1.%20lista.md): A lista (o JSON). Formato do JSON; Lista por aparelho; Configuração gerenciada; Configurações do app; Abrir um sistema ao entrar no app; Dados do aparelho na URL inicial; Nome do dispositivo; Trocar a URL ou o token da lista; Desativar ou remover aparelhos; Assinatura da lista
2. [2. sistemas.md](docs/2.%20sistemas.md): Os sistemas. Horário de funcionamento de cada sistema; Inatividade e sistemas abertos; Atualização automática dos sistemas; Limpar o cache de um sistema; PIN por sistema; Cookies; Leitores de código de barras; Leitor de código pela câmera
3. [3. aparencia.md](docs/3.%20aparencia.md): Aparência, botões e dicas. Personalização do hub e da barra dos sistemas; Botões flutuantes; Rodapé do launcher; Logo; Dicas
4. [4. usuario.md](docs/4.%20usuario.md): Usuário, variáveis e autenticação. Autenticação do colaborador; Capturas e variáveis; Identificação do usuário
5. [5. seguranca.md](docs/5.%20seguranca.md): Segurança e kiosk. Segurança; Modo kiosk
6. [6. atualizacao.md](docs/6.%20atualizacao.md): Atualização do app e da lista. Liberação da atualização em etapas; Atualização do próprio app; Atualização da lista e das dicas
7. [7. comandos.md](docs/7.%20comandos.md): Comandos, rotinas e notificações. Comandos remotos; Rotinas programadas; Notificações; Notificações condicionais; Conversa na rede local e por servidor; API do chat local
8. [8. telemetria.md](docs/8.%20telemetria.md): Telemetria, eventos e uso. Telemetria; Payloads: o que o app envia e recebe; Registro de uso; Alertas do aparelho; Eventos sem rede; Histórico do aparelho; Diagnóstico
9. [9. chaves.md](docs/9.%20chaves.md): Todas as chaves. Cada chave do JSON, por bloco

## Documentação dentro do app
Em **Configurações** (precisa da senha de administração), o botão **Documentação do JSON e do app** mostra este README, os arquivos de `docs/` e os exemplos, sem precisar de internet. Tudo é copiado do projeto para o app a cada build.

## Permissões
O Android não pede permissões na instalação. Algumas permissões do manifesto não geram pergunta ao usuário (`WAKE_LOCK`, para o áudio das notificações tocar com a tela apagada; `RECEIVE_BOOT_COMPLETED`, para a busca da lista depois de ligar o aparelho). O HubWeb pede todas na **primeira abertura**, de uma vez: localização (telemetria), câmera (sistemas que usam câmera) e, no Android 9 ou anterior, armazenamento (downloads). Não repete a cada início. O que o usuário negar volta a ser pedido sob demanda, quando o recurso for usado (se ele marcar "não perguntar de novo", só pelas configurações do Android: Apps → HubWeb → Permissões).

## Primeiro uso
1. Abra o app. Sem senha ainda, ele abre direto nas **Configurações**: informe a **URL do JSON** (e o token, se houver) e salve. Com MDM, a URL e o token podem vir da **configuração gerenciada** (veja a seção acima) e este passo some.
2. A lista é buscada em segundo plano, conforme a regra `atualizacao.sistemas` do JSON (padrão: ao abrir o app, no mínimo a cada 60 s). Se a URL cair, vale o último JSON válido em cache.
3. A senha de administração **vem do JSON**: `seguranca.telaConfiguracoes.senhaSha256` (SHA-256 em hex). O app guarda só o hash, para valer offline. Depois que a primeira lista com senha chega, as configurações passam a exigi-la. Se uma lista vier sem senha, a última continua valendo. Não há troca de senha no app: para mudar, altere o JSON. 5 erros bloqueiam por 5 min.
   - Sem senha no JSON, as configurações ficam abertas a qualquer um.
   - O hash de uma senha curta pode ser descoberto por força bruta; use uma senha longa e HTTPS com token.
   - Se o seu servidor monta o JSON na hora, guarde a senha como segredo no servidor e responda só com o hash.

## Onde hospedar o JSON e receber os envios
O HubWeb só precisa de endereços HTTP(S); como servi-los é escolha sua:

- **Lista de sistemas** (`GET`): qualquer arquivo estático (servidor web, bucket, repositório) ou um serviço que monte o JSON na hora (por exemplo, juntando um arquivo por sistema). Aceita um token no cabeçalho `Authorization: Bearer ...`.
- **Dicas** (`GET`): opcional, mesmo formato de servidor. Veja [Dicas](docs/3.%20aparencia.md).
- **Telemetria e eventos** (`POST`): opcionais; um único endpoint pode receber tudo. Veja [Payloads](docs/8.%20telemetria.md).
- Quem monta o JSON dinamicamente deve nunca devolver senha em texto: gere o hash com `echo -n "minha-senha" | sha256sum` (Linux/macOS) ou `Get-FileHash` / `[BitConverter]` no PowerShell.

## Exemplos de JSON
| Arquivo | O que é |
|---|---|
| [exemplo-minimo.json](exemplo-minimo.json) | o suficiente para começar: copie e troque os endereços |
| [exemplo-apps.json](exemplo-apps.json) | a lista com **todas** as chaves; copie só o que for usar |
| [exemplo-dicas.json](exemplo-dicas.json) | o JSON das dicas |
| [exemplo-apps-comentado.json](exemplo-apps-comentado.json) | o mesmo que o `exemplo-apps.json`, com a explicação de cada chave nos campos `_doc` |
| [exemplo-dicas-comentado.json](exemplo-dicas-comentado.json) | o das dicas, comentado |

Os exemplos sem `-comentado` não têm explicações; nos comentados, ao lado de cada chave há a `<chave>_doc`. O app ignora toda chave terminada em `_doc`. A mesma explicação, por bloco, está em [Todas as chaves](docs/9.%20chaves.md).

O script `tools\validar-chaves.ps1` confere que os exemplos são JSON válido, que trazem **todas** as chaves que o app lê (e nenhuma que ele não lê) que toda chave está em `docs/9. chaves.md` e que as versões comentadas batem com as limpas. Rode depois de mudar o que o app aceita (e atualize a lista de chaves no começo do script):

```
powershell -ExecutionPolicy Bypass -File tools\validar-chaves.ps1
```

## Build da empresa (URL e token embutidos)
Para um APK que já sai configurado, sem MDM: copie `empresa.properties.example` para `empresa.properties` (fica fora do git), preencha `configUrl`, `token` e `sufixo`, e compile com `-Pempresa`:

```
gradlew assembleRelease -Pempresa
```

- O APK sai como `HubWeb <versão> <sufixo>.apk`. **Na primeira abertura**, o app grava a URL e o token embutidos nas Configurações, como se tivessem sido digitados. Depois disso, valem as Configurações (e o que a lista mandar por `configuracao.novaUrl`/`novoToken`), e o MDM, se houver, continua mandando.
- A **autoatualização pelo GitHub continua ligada**: o APK público instala por cima e os dados salvos permanecem (mesmo pacote e mesma assinatura). Por isso o aparelho precisa abrir o APK da empresa pelo menos uma vez antes de atualizar. Só desinstalar o app ou limpar os dados apaga a URL e o token.
- O token fica dentro do APK da empresa e pode ser extraído por quem tiver o arquivo: use um token restrito e não publique esse APK.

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

Este README, a pasta `docs/` e os exemplos são copiados para dentro do app a cada build; edite sempre os da raiz do projeto.

## Licença
MIT, veja o arquivo `LICENSE`. O app usa a biblioteca ZXing (Apache 2.0) para ler códigos de barras.
