---
name: hubweb-release
description: Ciclo de versão do HubWeb (subir versão, change-log, validar chaves, compilar público e da empresa, varredura de segredos, commit, tag e publicação). Use quando o usuário pedir para compilar, gerar release ou publicar no GitHub.
disable-model-invocation: true
---

# Release do HubWeb

Responda em português. Raiz do projeto Android e do git: `kiosk/`.

## Regras que valem sempre

- **Pergunte "debug ou release?"** antes de compilar (inclusive para checar compilação), a menos que o usuário já tenha mandado compilar ou publicar.
- **Só suba `versionCode` e `versionName`** (em `app/build.gradle.kts`) quando a build tiver alterações; recompilar o mesmo código não muda a versão.
- **Nunca compile nem publique a variante `-PsemGecko`.** O APK padrão (sem opção) vem sem o Gecko, que o app baixa à parte; o completo (`-Pcompleto`) traz o Gecko dentro. Exceção: quando o usuário pedir uma build antiga específica, compile a partir da tag, em worktree à parte, e remova o worktree depois.
- **A build da empresa (`-Pempresa`) nunca é publicada** e nenhum dado dela (URL, token, host) vai para commit, release ou texto público.
- **Não faça commit nem push sem o usuário pedir.** Publicar = commit + tag + push. A ordem tem de ser **escrita pelo usuário** (diretamente ou repassada pela coordenação), e o relatório cita essa ordem.
- **Só publique com o Build do GitHub da `main` verde** (`gh run list --branch main --limit 3`). Se estiver vermelho, avise a coordenação antes e não publique.
- **Antes de todo commit e de toda publicação, rode a varredura de segredos** (abaixo). Com achado, pare.
- Registre toda alteração em `CHANGELOG.md`; ao compilar, mova de "[Não publicado]" para o cabeçalho da versão, com a data.
- Não defina `JAVA_HOME`.

## Passos

1. **Validar chaves:** `powershell -NoProfile -ExecutionPolicy Bypass -File tools/validar-chaves.ps1` deve terminar em "tudo certo".
2. **Subir a versão** e mover o change-log.
3. **Compilar o público:** `./gradlew.bat assembleRelease testDebugUnitTest --console=plain`. Confira que os testes passaram (conte em `app/build/test-results/testDebugUnitTest/*.xml`). Copie `app/build/outputs/apk/release/*.apk` para `dist/` (essa pasta é limpa a cada build).
4. **Compilar o da empresa:** `./gradlew.bat assembleRelease -Pempresa --console=plain` e copie para `dist/` (`HubWeb <versão> <sufixo da empresa>.apk`). Se falhar com arquivo em uso (classes.dex), rode de novo.
5. **Informar** onde estão os APKs e que acima de ~30 MB eles não chegam pelo Remote Control.

## Publicar (só se o usuário pedir)

1. Varredura de segredos: `powershell -NoProfile -ExecutionPolicy Bypass -File tools/varredura-segredos.ps1` (e com `-Tudo` antes de publicar). Ela procura todos os valores de `empresa.properties`, `keystore.properties` e `after_hub.json` (URL, host, token, sufixo, senhas) no índice, nas alterações, nos arquivos novos e, com `-Tudo`, em todos os arquivos versionados e nas mensagens de commit. Mostra **só contagens** e o nome da chave que bateu, nunca o valor. Deve dar **0 achados** (saída 0); com achado a saída é 1. Não commite `proposta-variaveis.md`, `empresa.properties`, `keystore.properties`, `*.jks`, `dist/` nem as skills de terceiros em `.claude/skills/` (já no `.gitignore`).
2. `git add` dos arquivos da versão, commit com mensagem curta em português (`1.0.NN: resumo`) e a linha de coautoria exigida pela sessão.
3. `git tag vX.Y.Z` e `git push origin main vX.Y.Z`. A tag dispara `.github/workflows/release.yml`, que compila, assina e publica `HubWeb-X.Y.Z.apk` (padrão), `HubWeb-X.Y.Z-completo.apk` e `HubWeb-X.Y.Z-semgecko.apk.bin` (cópia do padrão, para quem está na antiga variante sem Gecko migrar). A assinatura tem de continuar com o SHA-256 `712aecbe...af1ab54`.
4. Confirme que o workflow terminou com sucesso e que os **três** anexos existem (`gh release view vX.Y.Z`). Se o `.apk.bin` faltar, anexe a cópia manualmente.
5. Relate o que **não** foi testado em aparelho.
