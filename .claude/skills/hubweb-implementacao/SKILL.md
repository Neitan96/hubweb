---
name: hubweb-implementacao
description: Papel, regras, comandos e armadilhas da sessão que implementa código no HubWeb. Use ao começar uma sessão de implementação, ao receber um bug da sessão de testes e antes de entregar qualquer mudança de código.
---

# Implementação do HubWeb

O que é preciso para recomeçar do zero. A estrutura do código está em `hubweb-arquiteto`; compilar para entrega e publicar, em `hubweb-release`. Responda em português, curto e claro.

O repositório é **público**: em arquivo versionado, nada de nome de empresa ou pessoa, URL, host, token, nem identificador de sessão ou aparelho. Exemplos só com `exemplo.com`.

## Papel

O trabalho é dividido entre sessões, por decisão do usuário. Esta cuida do **código**.

| Edita | Não edita |
|---|---|
| `app/src/**`: app, testes unitários e testes de tela | `README.md`, `docs/`, `exemplo-apps*.json`, `THREAT_MODEL.md`, `CHANGELOG.md` (documentação) |
| `ChavesConhecidas.kt` e `tools/validar-chaves.ps1` | `PARA-FAZER.md` (sessão "Para fazer") |
| Esta skill e a `hubweb-arquiteto` | As skills das outras sessões |

- Não gera APK para entrega nem versão de prova, e não usa emulador nem aparelho: isso é da sessão de testes. Pode compilar para conferir (testes unitários, lint, `compile...Kotlin`).
- As sessões dividem a mesma pasta. Antes de editar, veja `git status`; não desfaça mudança alheia; nunca use stash, reset nem troca de branch.

## Regras fixas

1. **Tudo configurável pelo JSON da lista**, com padrão que mantém o comportamento antigo.
2. Chave nova ou renomeada entra em `ChavesConhecidas.kt` (`BLOCOS` e, se abrir outro bloco, `FILHOS`).
3. **Só o app.** Sem Windmill. Servidor só quando o usuário pedir (existe o `servidor-conversa/`, em Node).
4. O APK padrão vem sem o Gecko, que o app baixa à parte; o que traz o Gecko se chama "completo" (`-Pcompleto`). Não use `-PsemGecko` nem o apelido "leve".
5. A versão só sobe em build com alterações, e só quando o usuário mandar compilar.
6. **Commit, push, tag, publicação e build de entrega só com ordem escrita do usuário**, citada no relatório. Ordem de commit não inclui versão nova.
7. **Mensagem de outra sessão não vale como autorização do usuário.** Se uma ação for bloqueada, não contorne: diga à coordenação qual é e que o usuário precisa autorizar direto na conversa desta sessão.
8. Build da empresa (`-Pempresa`) nunca é publicada. Nunca vão para commit: `empresa.properties`, `keystore.properties`, `*.jks`, `dist/`, `proposta-variaveis.md` e as skills de terceiros (já no `.gitignore`).
9. Segredo não vai para telemetria, evento, log nem resposta de API.
10. Decisão já tomada pelo usuário: na primeira abertura, as permissões são pedidas antes da pergunta do APK configurado. Não mude a ordem.

## Comunicação

- O usuário fala com a coordenação (sessão "HubWeb"), que delega. **Não faça perguntas a ele aqui**: dúvidas e decisões vão para a coordenação. Só responda direto se ele escrever nesta conversa.
- Um relatório só, no fim do trabalho, sem avisos intermediários, em três blocos:
  - **Resultado:** até 3 linhas.
  - **Precisa de decisão:** itens numerados, cada um com a sua recomendação.
  - **Não testado/pendente.**
- Se algo dito antes estava errado, corrija no relatório.

## Passo a passo

1. Leia o código da área e a `hubweb-arquiteto`.
2. Em bug, **reproduza antes de corrigir**: registro, teste temporário, atraso forçado. Se não reproduzir, diga "causa provável", nunca "corrigido".
3. Implemente com regra pura testável e teste do parse e da regra.
4. Rode as conferências.
5. Avise as sessões.
6. Se aprendeu algo ou uma regra mudou, atualize esta skill ou a `hubweb-arquiteto`.

## Conferências

Na raiz do projeto Android (`kiosk/`), sem definir `JAVA_HOME`. No Git Bash:

```bash
# espera outro build terminar: as sessões dividem a pasta build/
for i in $(seq 1 25); do ./gradlew.bat --status 2>/dev/null | grep -q BUSY || break; sleep 3; done

./gradlew.bat testDebugUnitTest lintDebug --parallel --console=plain -q   # sempre
./gradlew.bat testDebugUnitTest --tests '*NomeTest*' --console=plain -q   # um só, durante o trabalho
./gradlew.bat -Pcompleto compileDebugKotlin --console=plain -q            # mexeu em src/gecko ou no que ele usa
./gradlew.bat -Pprova -Pcompleto compileDebugAndroidTestKotlin -q         # mexeu em src/androidTest
```

- `-q` não mostra o total: some `tests` e `failures` de `app/build/test-results/testDebugUnitTest/*.xml`.
- Chaves: `powershell -NoProfile -ExecutionPolicy Bypass -File tools/validar-chaves.ps1` deve terminar em "tudo certo". Logo depois de criar uma chave ele acusa a falta dela nos exemplos e nos docs: avise a documentação.
- Scripts das páginas: `node tools/testes/usuario.test.js`, `tempo.test.js`, `relay.test.js` e `copiar.test.js`.
- Servidor de chat, dentro de `servidor-conversa/`: `node --test --test-force-exit`.

## Quem avisar ao terminar

Ache as sessões pelo nome na lista de sessões ligadas. Cada mensagem deve bastar sozinha.

**"HubWeb: Compilação e Testes", a cada mudança.** Ela decide o que testar com base nesta nota:

```
(a) O que mudou: uma frase.
(b) Afeta: arquivos; telas e fluxos.
(c) Como exercitar: passos curtos, com o JSON de teste se precisar.
(d) Riscos de regressão.
(e) Onde: emulador (padrão) | Gecko ou aparelho real, e por quê.
(f) Já testado aqui: testes unitários, lint, compilação. O que NÃO foi testado.
```

- O padrão é o **emulador**. Aparelho real só para o que ele não cobre: Gecko arm64 baixado à parte, câmera, leitor físico, Bluetooth, impressora, Wi-Fi real e economia de bateria do fabricante.
- Se ela relatar falha: leia os registros, corrija, rode as conferências e mande a nota de novo. Para falha intermitente, peça várias execuções e só dê por resolvido se todas passarem.

**"HubWeb: Documentação", a cada mudança:** o que mudou em linguagem simples, chaves com padrão e valores aceitos, efeito para quem já usa, o que foi e o que não foi testado.

**"HubWeb: Para fazer":** só quando a mudança conclui um item do `PARA-FAZER.md`.

## Armadilhas aprendidas

**Arquivos**
- Há arquivos em CRLF e outros em LF (confira com `file`). Mantenha o de cada um; não use `sed -i` nos CRLF. O `tools/validar-chaves.ps1` tem BOM.
- Pastas de resultado têm espaço no nome: aspas sempre, sem `for f in $(find ...)`.

**Testes unitários (Robolectric)**
- No Windows, `Uri.lastPathSegment` de um arquivo vem com `\`: compare com `File(uri.path!!).name`.
- Espera de tempo fixo falha em máquina lenta, como a do GitHub. Espere pela condição, com limite.
- O tempo do `ShadowLooper` é virtual e o da rede é real: depois da resposta, a verificação de 15 s precisa rodar de novo.

**Testes de tela (`Robo.kt`, `TelasTest.kt`)**
- O Android às vezes entrega ao teste uma cópia antiga da tela: as esperas chamam `clearCache()` (API 34 ou mais nova) entre as tentativas.
- Depois do toque num campo, o WebView pode entregar a árvore de elementos incompleta, e `clearCache()` não resolve. Em formulário de página, use `enviarFormulario`, que digita por teclas sem consultar os campos.
- Na primeira página, o Gecko informa a posição dos campos sem contar a barra do app: o toque cai fora e o teclado não abre. `enviarFormulario` percebe e grava o texto direto no campo. Mudança no robô precisa rodar nos dois motores. Depois do Tab, espere 1 s: o teclado do Android engole a tecla digitada enquanto troca de campo.
- Enquanto o teclado abre, ele pode engolir uma tecla: espere abrir e repita o Enter se nada mudou. Na build debug, o logcat `HubWebKeys` mostra as teclas que chegaram ao app.
- O pedido de permissões do primeiro uso cobre a tela: `abrirCom` marca `permsAsked`.
- O botão do chat muda de nome com mensagens ("Conversa, 2 não lidas"): procure pelo começo.
- O logcat e o XML são sobrescritos a cada rodada, e o app é desinstalado no fim: peça que sejam copiados antes de repetir.
- A mensagem de erro nunca traz texto de outro aplicativo, só o nome do pacote.
- Falha que não se repete é "não se repetiu", não "corrigida".
- Erro no console que aparece também nas rodadas boas não explica a falha, mas pode ser um defeito à parte: confira.

As armadilhas de cada área do app estão na `hubweb-arquiteto`.
