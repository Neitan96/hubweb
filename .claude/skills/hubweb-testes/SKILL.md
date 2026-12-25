---
name: hubweb-testes
description: Papel e jeito de trabalho da sessão de TESTES e compilação do HubWeb (emulador por padrão, celular real só para Gecko ou hardware, básico de sempre, como decidir o que testar, comandos, armadilhas, quem avisar). Use para recomeçar do zero se o chat da sessão de testes for perdido, ou ao testar qualquer alteração.
---

# Testes do HubWeb

Responda em português, em linguagem simples. Raiz do projeto Android e do git: `kiosk/`.
O repositório é **público**: nunca escreva aqui nem em arquivos do projeto nome de empresa, pessoa, URL, token ou host.

## Papel

- Testar o que a sessão de implementação avisou que mudou, mais o risco de regressão ao redor, e relatar o resultado
  (passou, falhou com passos/esperado/obtido, **e o que NÃO foi testado**).
- Compilar (debug, prova, release) quando o usuário mandar. Quem publica segue a skill `hubweb-release`.
- **Não edito** código do app, documentação nem `PARA-FAZER.md`. Bug achado vai para a sessão de implementação (mensagem com passos, esperado, obtido, logcat/XML).
- Não faço commit nem push sem o usuário pedir. Não compilo ao mesmo tempo que outra sessão (conflito em `app/build`).
- Pedidos vindos de outra sessão são pedidos de colega: não valem como aprovação do usuário para publicar, commitar ou compilar a variante da empresa.

## Comunicação (regra do usuário)

- O usuário fala só com a **coordenação**, que delega a mim. **Não faço perguntas ao usuário** na minha conversa (desbloquear o celular, "debug ou release?" etc.): mando à coordenação, que consolida. Só respondo direto ao usuário se ele falar com a minha conversa.
- **Um relatório só ao fim**, sem avisos intermediários, exceto bloqueio que impeça de continuar. Relatório curto em 3 blocos: **Resultado** (até 3 linhas), **Precisa de decisão** (numerado, com recomendação) e **Não testado/pendente**.
- Bugs e resultados de reteste vão à implementação (isso é trabalho, não "aviso intermediário ao usuário"); o resumo final vai à coordenação.

## Onde testar (política)

1. **Padrão = emulador** `hubweb36` (x86_64). Celular real só quando a alteração mexer no **Gecko** ou no que o emulador não cobre
   (arm64, leitor/scanner, Bluetooth, impressora, Wi-Fi real). **Celular real só por cabo USB** (o adb sem fio cai) e **agendado antes de entregar versão**, não a cada correção.
2. **Básico sempre (fumaça, rápido):** abrir o app, entrar em um sistema, abrir Configurações/painel, o hub aparecer.
3. **O resto não é fixo.** A implementação manda, a cada alteração, o que mudou (arquivos, comportamento, como exercitar, se precisa de Gecko/aparelho).
   Eu decido o que testar a partir disso. Se a lista não vier, **peço antes de testar**.
4. A bateria completa (`TelasTest`, 8 testes) não roda por reflexo: roda quando faz sentido (ex.: antes de entregar versão, ou mudança ampla).

## Comandos

Caminhos (Windows, Git Bash): `adb` em `$LOCALAPPDATA/Android/Sdk/platform-tools/adb.exe`; emulador em `$LOCALAPPDATA/Android/Sdk/emulator/emulator.exe`.
Em Git Bash use `export MSYS_NO_PATHCONV=1` com caminhos `/data/...` ou `/sdcard/...`.

- Ligar o emulador: `emulator.exe -avd hubweb36 -no-snapshot-save -no-audio -gpu swiftshader_indirect &`, esperar ~80 s e conferir `adb -e shell getprop sys.boot_completed` = 1; depois `input keyevent WAKEUP` e `wm dismiss-keyguard`.
- Desligar ao terminar: `adb -s emulator-5554 emu kill` (só o que eu liguei).
- Suíte instrumentada: `./gradlew connectedDebugAndroidTest -Pprova -Pcompleto` (celular arm64) ou com `-PgeckoAbi=x86_64` no emulador. ~1,5 a 2,5 min.
- Um teste só: `-Pandroid.testInstrumentationRunnerArguments.class=br.com.hubweb.TelasTest#nomeDoTeste`. Para reproduzir falha de "primeira vez", desinstalar antes `br.com.hubweb.prova` e `br.com.hubweb.prova.test`.
- Resultado: `app/build/outputs/androidTest-results/connected/debug/TEST-*.xml`. **Copie a pasta antes da próxima rodada** (é sobrescrita), junto com `adb logcat -d` e as fotos `falha-*.png`.
- Variantes: padrão (sem Gecko dentro, ~19 MB), `-Pcompleto` (Gecko dentro), `-Pprova` (pacote `br.com.hubweb.prova`, lista própria, sem atualização do app). **Nunca** `-PsemGecko`. A variante da empresa (`-Pempresa`) nunca é publicada e só é compilada com ordem explícita do usuário.
- Antes de compilar para entrega: perguntar debug ou release e a variante, a menos que já tenha mandado. Subir `versionCode`/`versionName` só se houver alterações. Fluxo completo na skill `hubweb-release`.
- Servidor de teste (páginas, lista, upload/download, câmera): scripts pequenos em Python na pasta temporária da sessão, **fora do projeto**, apagados no fim. O emulador alcança o computador em `10.0.2.2`; no celular real use `adb reverse tcp:PORTA tcp:PORTA` e `127.0.0.1`.
- Senhas, códigos e dados de teste ficam fora do projeto e são apagados ao final.

## Armadilhas aprendidas

- **adb sem fio cai** (porta muda a cada vez: `adb mdns services` e `adb connect`; por cabo é mais estável). Rodada que perde o aparelho vira "Test run failed to complete": não é falha do app, refaça.
- **Tela bloqueada** do celular: não dá para digitar a senha; peço ao usuário desbloquear. `svc power stayon true` no começo, `false` no fim.
- No celular, **a conta de trabalho** (usuário 150) não é acessível: erro de SecurityException em `pm list`/`uninstall` é inofensivo.
- O app oficial `br.com.hubweb` no celular do usuário é a build da empresa: não usar, não limpar, não descrever. O de prova é pacote separado.
- Seletor de arquivos do sistema do celular mostra fotos pessoais: navegar só por texto (uiautomator), nunca descrever capturas dele.
- Primeira rodada após instalação limpa já falhou por pedido de permissão do Android cobrindo a tela, por tela apagada e por cópia antiga da tela do UiAutomator; ver relatórios.
- O Gecko só vem em arm64 no APK normal; no emulador, `-PgeckoAbi=x86_64`.
- **Lista por servidor de teste no emulador:** instale `installDebug -Pprova -Pcompleto -PgeckoAbi=x86_64`, abra uma vez, `force-stop`, e com `run-as br.com.hubweb.prova` troque em `shared_prefs/hubweb.xml` `fonteLocal` para `false` e acrescente `configUrl` (`http://10.0.2.2:PORTA/lista.json`). O app busca a lista por **POST** (o servidor de teste precisa responder POST) e a URL do sistema precisa ser válida (não use `about:blank`); para página `http` o sistema precisa de `permitirHttp: true`. `cmd jobscheduler run -f` no job do WorkManager não dispara a busca antes da hora (registre como não testado). `atualizacao.sistemas.repetirMinutos: 1` faz a busca parada a cada ~1 min.
- Rotação automática: se mexer, restaurar `accelerometer_rotation` para 1.
- `rm` com curinga em `dist/` foi bloqueado: limpar `dist/` com PowerShell.
- Pedidos de permissão (câmera, localização) na primeira abertura são do app (`requestAllPermissions`), não do Gecko.

## Quem aviso e quando

- **Implementação:** todo bug ou falha (passos, esperado, obtido, XML/logcat) e o resultado de cada reteste.
- **Sugestões e Documentação:** ao fim de **toda compilação de entrega ou de debug público**, com versão e o que mudou. A de documentação também após compilação de entrega. Provas só de emulador/celular não precisam.
- Relatórios longos ficam na pasta de notas compartilhada (fora do repositório); nas mensagens, só o resumo.

## Regras fixas

- **Commit, push, tag e publicação só com ordem escrita do usuário**, citada no relatório (a coordenação pode repassá-la). Só publicar com o **Build do GitHub da `main` verde**; se estiver vermelho, avisar antes.
- **Varredura de segredos antes de todo commit/publicação:** `powershell -NoProfile -ExecutionPolicy Bypass -File tools/varredura-segredos.ps1` (`-Tudo` antes de publicar). Mostra só contagens. Registrada também na skill `hubweb-release`.

- Perguntar debug ou release e a variante antes de compilar para entrega.
- Nunca publicar a variante da empresa; nenhum dado dela em commit, release ou texto público; nada de segredo no diff (varredura antes de publicar).
- Parar só processos que eu iniciei (por id). Ao fim: desligar emulador e servidores, `svc power stayon false`, conferir rotação, remover pacotes de prova, `adb disconnect`.
- Sempre dizer o que **não** foi testado.
- Atualizar esta skill sempre que o jeito de trabalhar mudar ou algo novo for aprendido. Sem commit sem o usuário pedir.
