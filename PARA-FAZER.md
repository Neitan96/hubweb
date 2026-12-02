# Para fazer

Ideias e pendências do HubWeb que ainda não foram implementadas. O que já saiu fica no `CHANGELOG.md`.

## Acesso

- [ ] **Injetar cookies nos sistemas** (estudo feito, falta implementar): gravar cookies vindos da lista antes de abrir o sistema, para entrar já logado ou com preferências definidas.
  - **WebView:** simples, com `CookieManager.setCookie` (aceita `HttpOnly`), a cada abertura (o app apaga cookies no primeiro start depois de um boot).
  - **Gecko:** exige a permissão `cookies` na extensão interna (`hubweb-ext`) e uma ordem do app para ela chamar `browser.cookies.set`.
  - Proposta de formato por item de `apps`: `"cookies": [{ "nome", "valor", "dominio", "caminho", "seguro", "httpOnly", "expiraEmMinutos" }]`.
  - Cuidados: o valor é um segredo na lista (usar lista por aparelho, https e token; nunca em JSON público); decidir se sobrescreve cookie existente; `SameSite` e `Secure`.

## Sistemas

- [ ] **Opção de atualização automática para os sistemas** (por item de `apps`, configurável pelo JSON): recarregar a página do sistema sozinha, por exemplo a cada N minutos, só quando ocioso ou só com o app em primeiro plano, mantendo o login. A definir: intervalo, janela de horário, se recarrega a página atual ou volta à `urlInicial`, e se vale também para o Gecko.

## Ideias para depois (surgiram ao implementar)

- [ ] Áudio guardado no aparelho (baixar antes de tocar), para tocar mesmo sem rede e com a tela bloqueada.
- [ ] Autenticação: lembrar o colaborador entre fechar e abrir o app (hoje a identificação fica só na memória).
- [ ] Apps do celular: contar o tempo de uso do app externo na telemetria (hoje só o evento `app_aberto`).
