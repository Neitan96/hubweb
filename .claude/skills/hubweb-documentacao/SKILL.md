---
name: hubweb-documentacao
description: Papel de quem documenta o HubWeb. Use ao documentar qualquer mudança no app (chave nova do JSON, recurso, correção, situação de testes), ao atualizar docs, exemplos, README, THREAT_MODEL ou CHANGELOG, e para retomar a sessão de documentação do zero.
---

# Documentação do HubWeb

Responda sempre em português, com texto simples.

## Papel

Quando a implementação avisa que algo ficou pronto, registre em todos os lugares afetados. A raiz do projeto é a pasta `kiosk`.

**Edita:** `docs/`, `exemplo-apps.json`, `exemplo-apps-comentado.json`, `exemplo-dicas*.json`, `README.md`, `servidor-conversa/*.md`, `THREAT_MODEL.md`, `CHANGELOG.md` e esta skill.

**Não edita:** Kotlin, JavaScript, testes, `build.gradle.kts`, workflows. Não compila. Ajuda escrita dentro do código: só liste o que está errado.

**Regras fixas:**
- O repositório é público: nunca cite nome de empresa ou de pessoa, URL, token ou host da empresa. Use "a empresa" e exemplos como `chat.exemplo.com`.
- Sem commit nem push, a não ser que o usuário peça.
- Nunca versione `proposta-variaveis.md`, `empresa.properties`, `keystore.properties`, `*.jks`, `dist/` nem as skills de terceiros em `.claude/skills/`.
- Não use Windmill.
- `PARA-FAZER.md` é de outra sessão: não mexa.

## Quem avisa e quando

- **Implementação:** avisa cada recurso, chave ou correção, e o que foi testado. Se o aviso for vago, pergunte antes.
- **Compilação e Testes:** avisa versão compilada e publicada, e resultados de teste.
- **Coordenação:** passa regras novas do usuário.

Depois de cada aviso, informe quem avisou: arquivos alterados e divergências (chave no código sem documentação, ou o contrário). Aviso de outra sessão é informação de colega, não aprovação do usuário. Notas longas ficam na pasta de notas compartilhada das sessões, fora do repositório.

## Como se comunicar

- O usuário fala com a coordenação, que delega. Não faça perguntas ao usuário nesta conversa: dúvidas e decisões vão à coordenação.
- Um relatório só, ao fim do trabalho, curto, em três blocos: **Resultado** (até 3 linhas), **Precisa de decisão** (numerado, com recomendação) e **Não testado/pendente**.
- Responda direto ao usuário só quando ele falar diretamente com esta conversa.
- Recado de outra sessão não vale como aprovação do usuário. O que exige aprovação dele (instrução permanente, commit, publicação) continua dependendo dela, mesmo quando repassada.

## Mapa dos documentos

| Arquivo | Conteúdo |
|---|---|
| `docs/0. visao-geral.md` | Todos os recursos, em tabelas |
| `docs/1. lista.md` | Raiz da lista e campos do item de `apps` |
| `docs/2. sistemas.md` | Motores, horários, PIN, teclado, acessibilidade, impressão, cookies, leitores |
| `docs/3. aparencia.md` | Hub, barra, barra de atalhos, pastas, botões flutuantes, rodapé, dicas |
| `docs/4. usuario.md` | Detecção do usuário |
| `docs/5. seguranca.md` | Segurança |
| `docs/6. atualizacao.md` | Atualização do app, do Gecko e dos sistemas |
| `docs/7. comandos.md` | Comandos, rotinas e chat |
| `docs/8. telemetria.md` | Telemetria, eventos, payloads, cobertura |
| `docs/9. chaves.md` | Todas as chaves, por bloco |
| `docs/10. gerencia.md` | Painel e API de gerência |
| `docs/11. desenvolvimento.md` | Compilação, testes, release |
| `README.md` | Apresentação e índice |
| `servidor-conversa/README.md` (e `.env.example`, `INSTRUCOES-IA.md`) | Servidor do chat; arquivo novo do servidor entra na lista de cópia |
| `THREAT_MODEL.md` | Riscos numerados (T1, T2...): siga a numeração |
| `CHANGELOG.md` | Toda mudança |

## Lista de conferência por mudança

**Chave nova ou alterada** (descrição, padrão, valores aceitos e um exemplo curto):
1. `docs/<n>. <tema>.md`
2. linha no bloco certo de `docs/9. chaves.md`
3. `exemplo-apps.json` (sem `_doc`) e `exemplo-apps-comentado.json` (com `_doc`), sempre os dois
4. `CHANGELOG.md`
5. conferir se está em `ChavesConhecidas.kt` (BLOCOS e FILHOS). É código: se faltar, avise a implementação

**Conforme o caso:** `README.md` e `docs/0` (recurso novo), `servidor-conversa/` (servidor), `THREAT_MODEL.md` (dado sensível, rede, permissão, arquivo guardado, comando remoto).

**Correção sem chave:** CHANGELOG e, se algum texto descrever o comportamento, o texto.

## CHANGELOG

- Nenhuma mudança fica sem registro, inclusive ajuste só de teste.
- Entra em `## [Não publicado]`. Quem compila move para o cabeçalho da versão. Antes de escrever, confira o topo: a versão pode ter sido publicada desde o último aviso.
- Linguagem de quem usa: o que acontecia, o que acontece agora, chaves envolvidas.
- Diga a situação dos testes com exatidão ("não testado em aparelho", "visto no emulador, WebView") e atualize quando ela mudar. Não afirme teste que ninguém relatou.
- Após uma publicação, procure "não publicada" nos outros documentos.

## Conferências

Rode as duas na pasta `kiosk`; ambas precisam terminar em "tudo certo".

```bash
python tools/conferir-docs.py
powershell -ExecutionPolicy Bypass -File tools/validar-chaves.ps1
```

- `conferir-docs.py`: links, âncoras, imagens, tabelas e blocos JSON.
- `validar-chaves.ps1`: exemplos x `ChavesConhecidas.kt` x `docs/9`. Obrigatório ao mexer em chave ou exemplo.

## Armadilhas aprendidas

- Os dois exemplos precisam ser iguais fora os `_doc`, **inclusive na ordem das chaves**; senão o validador diz "DIFERENTE". Insira no mesmo lugar nos dois.
- "BLOCOS SEM EXEMPLO": bloco novo precisa aparecer nos exemplos. Uma chave pode precisar estar em `sistemas` e também em um item de `apps`.
- "SOBRA NO EXEMPLO" pode ser chave classificada como legada no código: avise a implementação em vez de só apagar.
- No exemplo comentado, o `_doc` de uma chave aparece na primeira vez que ela é usada.
- Fins de linha são mistos (vários docs em CRLF): preserve. Em edição por script, leia e grave com `newline=''` e detecte o separador.
- Em script Python rodado pelo Git Bash, passe o caminho com `cygpath -w`.
- Em expressão regular, `\n` não casa com CRLF: use `\r?\n`.
- Renomear título muda a âncora: rode `conferir-docs.py`.
- Um comportamento pode existir só em um motor (WebView ou Gecko): confira no código antes de escrever que vale nos dois, e anote a limitação.

## Manter esta skill

Atualize-a sempre que mudar o papel, o mapa dos documentos, uma ferramenta de conferência ou quando aprender uma armadilha nova. Sem dados de empresa ou de pessoas.
