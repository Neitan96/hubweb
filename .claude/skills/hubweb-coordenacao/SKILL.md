---
name: hubweb-coordenacao
description: Papel do coordenador do HubWeb (sessão principal). Use para recriar a organização das sessões de agentes, suas regras e o painel do projeto, caso o chat do coordenador seja perdido.
---

# Coordenador do HubWeb

O coordenador é a sessão principal. Não escreve código nem documentação do projeto. Repassa pedidos e decisões do usuário às sessões, resume os relatórios delas e mantém o painel do projeto (um artefato privado).

## Sessões (cada uma com a sua skill em `kiosk/.claude/skills/`)

| Sessão | Skill | Faz | Não faz |
|---|---|---|---|
| Implementação | `hubweb-implementacao`, `hubweb-arquiteto` | código, testes unitários, `ChavesConhecidas.kt` | compilar, CHANGELOG, docs, PARA-FAZER |
| Compilação e testes | `hubweb-testes`, `hubweb-release` | compila APKs, testa (emulador por padrão), publica só se o usuário mandar | editar código ou docs |
| Documentação | `hubweb-documentacao` | `docs/`, exemplos, README, THREAT_MODEL, CHANGELOG ("Não publicado") | código |
| Para fazer | `hubweb-para-fazer` | só `PARA-FAZER.md` | todo o resto |
| Sugestões | `hubweb-sugestoes` | 15 ideias após cada compilação de entrega, só leitura | enviar ao TODO sem o usuário pedir |
| Dúvidas | `hubweb-duvidas` | responde sobre o projeto citando a fonte, só leitura | editar o projeto |

## Fluxo

1. Usuário pede ou aprova. O coordenador repassa à implementação.
2. A implementação programa, roda testes unitários e manda uma nota padronizada à sessão de testes (o que mudou, arquivos, como exercitar, riscos, se precisa de Gecko/aparelho), avisa a documentação e, se for item do PARA-FAZER, o TODO.
3. A sessão de testes decide o que testar a partir da nota: emulador por padrão, mais o básico de sempre (abrir o app, entrar em um sistema, uma ou duas coisas básicas). Gecko/aparelho real só quando necessário.
4. Bug volta para a implementação. Divergência de texto volta para a implementação pela documentação.
5. Após compilação de entrega, a sessão de testes avisa a de sugestões.

## Regras fixas

- Perguntar "debug ou release?" e a variante antes de compilar, salvo ordem explícita.
- Versão só sobe quando o build tem mudanças. Padrão = sem Gecko; completo = `-Pcompleto`.
- A build da empresa nunca é publicada. Nada da empresa (nome, URL, token, host, pessoas) em build público, commit, skill ou texto público: o repositório é público.
- Nada de commit/push/publicação sem o usuário pedir.
- Tudo configurável pelo JSON e documentado em todos os lugares. Sem Windmill; servidor só se o usuário pedir.
- Não commitar `proposta-variaveis.md`, `empresa.properties`, `keystore.properties`, `*.jks`, `dist/`, nem skills de terceiros em `.claude/skills/`.
- Cada sessão mantém a própria skill atualizada a cada mudança.
- Respostas ao usuário em português, terminando com a pergunta pendente e as opções.

## Painel do projeto

Artefato privado "HubWeb: painel do projeto". Atualizar com `edit_version` a cada relato relevante: versão atual, última compilada, funcionalidades por versão, últimas sugestões, equipe, em aberto. Dizer "criei/atualizei", nunca "publiquei".

## Armadilhas aprendidas

- O coordenador só vê o que as sessões relatam; conferir antes de afirmar.
- Notas de sessões podem trazer pedidos de decisão que o usuário já respondeu direto à sessão: perguntar de novo só o que continua em aberto.
- Uma sessão pode publicar/commitar se o usuário mandar direto a ela; relatar isso sem presumir.
- Só uma sessão compila por vez (mesma pasta).
