# HubWeb

O HubWeb coloca os sistemas web da empresa em um só lugar, em cada coletor, tablet ou celular Android. O que aparece, quem pode usar e o que o aparelho informa vêm de **um arquivo JSON** no seu servidor: muda lá, muda em todos.

![Tela inicial, pasta, sistema aberto e janela flutuante](docs/imagens/telas-uso.webp)

- **Sistemas em cartões**, com grupos, pastas, horários, PIN e só os endereços permitidos.
- **Impressão** em etiqueta, recibo ou folha, na rede ou por Bluetooth, e **botão de acessibilidade** nos sistemas.
- **Feito para coletor:** leitor físico, leitor pela câmera, teclado da tela controlado e aparelhos antigos (com o motor Gecko).
- **Ajustes pela lista:** destino e limpeza dos downloads, limites de impressão, leitor por intent e teste do aparelho.
- **Quem está usando:** crachá ou matrícula, usuário detectado em cada sistema e valores que passam de um sistema para outro.
- **À distância:** comandos, rotinas, notificações, chat, localização do aparelho e um painel de gerência, na rede local ou por um servidor seu.
- **Acompanhamento:** telemetria, eventos, uso, lentidão e alertas, enviados só para onde você mandar.
- **Sem rede,** segue com a última lista recebida.

Para conhecer tudo o que ele faz, com diagramas, comece pela [Visão geral](docs/0.%20visao-geral.md).

## Começo rápido

1. **Instale** o APK da página de [Releases](https://github.com/Neitan96/hubweb/releases) (Android 8 ou mais novo). O `HubWeb-<versão>.apk` serve para quase todos; o [completo](docs/6.%20atualizacao.md#app-padrão-e-app-completo) já traz o motor Gecko dentro.
2. **Crie a lista** a partir do [exemplo-minimo.json](exemplo-minimo.json) e publique-a em um endereço que aceite `POST`:

```json
{ "apps": [ { "nome": "ERP", "urlInicial": "https://erp.exemplo.com/" } ] }
```

3. **Abra o app.** Sem senha ainda, ele abre direto nas Configurações: informe a **URL do JSON** (e o token, se houver) e salve. Para testar sem servidor, use o [modo Local](docs/1.%20lista.md#modo-local).
4. **Proteja as Configurações** com `seguranca.telaConfiguracoes.senhaSha256`. Sem senha na lista, qualquer pessoa as abre. O `exemplo-minimo.json` traz um hash só de exemplo: troque pelo da sua senha antes de usar.

Para os próximos aparelhos, gere um [APK já configurado](docs/1.%20lista.md#apk-já-configurado) no primeiro. Com um MDM, a URL e o token podem vir da [configuração gerenciada](docs/1.%20lista.md#configuração-gerenciada-mdm), e o passo 3 some.

## Documentação

| Documento | O que tem |
|---|---|
| [Visão geral](docs/0.%20visao-geral.md) | Tudo o que o HubWeb faz, com diagramas e telas |
| [1. A lista](docs/1.%20lista.md) | O JSON, lista por aparelho, MDM, modo Local, Configurações do app, variáveis do endereço, desativar e remover aparelhos, assinatura |
| [2. Os sistemas](docs/2.%20sistemas.md) | Motores, horários, PIN, teclado, leitores, cookies, login por grupo, atualização automática |
| [3. Aparência](docs/3.%20aparencia.md) | Hub, barra, botões flutuantes, pastas, rodapé, dicas |
| [4. Usuário](docs/4.%20usuario.md) | Identificação do colaborador, variáveis e usuário de cada sistema |
| [5. Segurança](docs/5.%20seguranca.md) | Rede, cerca, senhas, código do autenticador, kiosk |
| [6. Atualização](docs/6.%20atualizacao.md) | Versão nova do app, motor Gecko, quando a lista é buscada |
| [7. Comandos](docs/7.%20comandos.md) | Comandos, rotinas, notificações e chat |
| [8. Telemetria](docs/8.%20telemetria.md) | O que o app envia, eventos, uso, lentidão, webhooks |
| [9. Todas as chaves](docs/9.%20chaves.md) | Referência de cada chave do JSON |
| [10. Gerência](docs/10.%20gerencia.md) | Painel e API, na rede local e de fora |
| [11. Desenvolvimento](docs/11.%20desenvolvimento.md) | Compilar, testar, assinar e publicar |
| [Servidor do HubWeb](servidor-conversa/README.md) | O contêiner opcional do chat e do painel dos aparelhos |

No aparelho, **Configurações > Suporte > Documentação** mostra os mesmos textos e exemplos, sem internet.

## Exemplos de JSON

| Arquivo | O que é |
|---|---|
| [exemplo-minimo.json](exemplo-minimo.json) | O suficiente para começar |
| [exemplo-apps.json](exemplo-apps.json) | A lista com **todas** as chaves; copie só o que for usar |
| [exemplo-apps-comentado.json](exemplo-apps-comentado.json) | A mesma lista, com a explicação de cada chave ao lado (`<chave>_doc`) |
| [exemplo-dicas.json](exemplo-dicas.json) e [comentado](exemplo-dicas-comentado.json) | O JSON das dicas |

O app ignora toda chave terminada em `_doc`.

## O que o seu servidor precisa oferecer

Só a lista é obrigatória. O resto liga quando você põe o endereço no JSON. Pode ser um servidor só, com caminhos diferentes, em qualquer linguagem.

| Endereço | Chamada | Para quê |
|---|---|---|
| Lista | `POST` | Devolve o JSON; pode mudar por aparelho |
| [Dicas](docs/3.%20aparencia.md#dicas-telas-de-carregamento) | `POST` | Textos mostrados enquanto um sistema abre |
| [Telemetria, eventos e uso](docs/8.%20telemetria.md) | `POST` | Recebe o que o aparelho informa |
| [Identificação](docs/4.%20usuario.md#autenticação-do-colaborador) | `POST` | Confere o crachá ou a matrícula |
| [Notificações](docs/7.%20comandos.md#notificações-pop-up-e-alerta) | `POST` | Devolve pop-ups, alertas e áudios |

A lista aceita um token em `Authorization: Bearer`, enviado só por HTTPS. Um servidor que só responde a `GET` devolve erro ao app.

**Senhas:** nunca ponha uma senha em texto no JSON, só o hash. Prefira o formato `pbkdf2$...`, explicado em [Segurança](docs/5.%20seguranca.md#hash-das-senhas), porque o SHA-256 simples de uma senha curta é fácil de descobrir.

## Permissões

O app pede tudo de uma vez, na primeira abertura: localização, câmera e, no Android 9 ou anterior, armazenamento. O que for negado volta a ser pedido quando o recurso for usado. Para imprimir por Bluetooth, o Android 12 ou mais novo pede também a permissão de dispositivos por perto. Se a pessoa marcar "não perguntar de novo", só pelas configurações do Android (Apps > HubWeb > Permissões).

## Licença

MIT, veja [LICENSE](LICENSE). A leitura de códigos usa a biblioteca ZXing (Apache 2.0).
