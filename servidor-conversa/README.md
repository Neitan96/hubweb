# Servidor do HubWeb

Um contêiner com o chat entre os coletores e um painel no navegador e, se você quiser, o [painel dos aparelhos](#painel-dos-aparelhos) (gerência de fora da rede). Node puro, sem dependências.

![Os dois caminhos da gerência](../docs/imagens/gerencia.png)

| Endereço | O que é | Quem entra |
|---|---|---|
| `/` | Painel do chat | `SENHA_PAINEL` |
| `/aparelhos/` | Painel dos aparelhos | `admin` com `ADMIN_SENHA`, e os usuários criados nele |
| `/api/v1/` | API para outros sistemas | `TOKEN_API` (mensagens) e `TOKEN_COMANDOS` (comandos) |
| `/ws` | Conexão dos aparelhos | `TOKEN_COLETOR` |

Para uma IA instalar no seu servidor, entregue a ela o [INSTRUCOES-IA.md](INSTRUCOES-IA.md).

## Subir

```bash
cp .env.example .env    # preencha TOKEN_COLETOR e SENHA_PAINEL
docker compose up -d --build
```

Para gerar um token: `openssl rand -hex 24`.

## HTTPS (obrigatório)

O app só aceita `https`/`wss`. Coloque um proxy com certificado na frente.

**Caddy** (no `Caddyfile`; o certificado é automático):

```
chat.exemplo.com {
    reverse_proxy 127.0.0.1:8080
}
```

**nginx:**

```nginx
location /conversa/ {
    proxy_pass http://127.0.0.1:8080/;
    proxy_http_version 1.1;
    proxy_set_header Upgrade $http_upgrade;
    proxy_set_header Connection "upgrade";
    proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
    proxy_read_timeout 120s;
    client_max_body_size 400m;   # só para enviar APK pelo painel dos aparelhos
    proxy_request_buffering off;
}
```

**Nginx Proxy Manager:** ligue **Websockets Support** no host. **Traefik:** não precisa de nada a mais.

## Usar

- **Painel:** abra o endereço no navegador (ex.: `https://chat.exemplo.com/` ou `https://exemplo.com/conversa/`), informe seu nome e a senha do painel.
- **Coletores:** na lista do HubWeb:

```json
"conversa": { "servidor": { "url": "https://chat.exemplo.com/ws", "token": "<o TOKEN_COLETOR>" } }
```

## O que saber

- As conversas ficam no volume `dados` (até 200 mensagens por coletor), **sem criptografia no disco**.
- O token é o mesmo para todos os coletores: quem o tiver pode se passar por qualquer um deles. Trate a lista que o contém como segredo.
- O painel tem uma senha única; o nome digitado só identifica quem respondeu.
- Mensagem para coletor desconectado fica guardada e é entregue quando ele voltar ("aguardando o coletor" no painel).

## Painel dos aparelhos

Desligado por padrão. Traz a gerência do HubWeb para fora da rede: ver os aparelhos, mandar comandos, ver a tela e, se o aparelho permitir, trocar o JSON e instalar APK.

1. Defina `ADMIN_SENHA` no `.env` (12 caracteres ou mais, diferente das outras) e rode `docker compose up -d --build`.
2. Na lista do HubWeb, além de `conversa.servidor`, ponha `"gerencia": { "servidor": { "perfilMaximo": "operador" } }`.
3. Abra `https://chat.exemplo.com/aparelhos/` (ou `https://exemplo.com/conversa/aparelhos/`), entre como `admin` e aprove os aparelhos.

- **Atualize o contêiner junto com o app** (`docker compose up -d --build`): [notificar](../docs/7.%20comandos.md#mandar-uma-notificação), [localizar](../docs/10.%20gerencia.md#localizar-um-aparelho) e baixar o [APK já configurado](../docs/1.%20lista.md#apk-já-configurado) pelo painel pedem o servidor da mesma versão. O APK exige `perfilMaximo: "administrador"`.
- **Usuários:** crie um para cada pessoa, com o perfil `leitura`, `operador` ou `administrador`. O perfil que vale é o menor entre o da pessoa e o `perfilMaximo` do aparelho.
- **Código do autenticador:** opcional, por pessoa, em **Minha conta**. Quem perdeu o autenticador pede a um administrador para tirar o código; o do `admin` se desliga ao trocar a `ADMIN_SENHA`.
- **Aprovação:** o `TOKEN_COLETOR` é o mesmo para todos, por isso cada aparelho traz também uma chave própria. "Conectou com outra chave" aparece quando o app foi reinstalado ou quando alguém tenta se passar pelo aparelho: confirme antes de aprovar.
- **Comandos para vários:** quem está sem conexão recebe ao voltar, dentro do prazo escolhido. Enquanto esperam, os comandos ficam no volume `dados`, sem criptografia; depois de entregues, só o tipo e o resultado.
- **Arquivos no volume:** `aparelhos.json` (aparelhos, usuários com a senha em hash, comandos) e `auditoria.log`. O segredo do autenticador também fica em `aparelhos.json`: proteja o volume e as cópias dele.
- Se `aparelhos.json` estiver ilegível, o servidor não inicia, para não perder os usuários e as aprovações.
- Quem controla este servidor controla os aparelhos, até o `perfilMaximo` deles.

## Cobertura do Wi-Fi

Os aparelhos com [`monitoramento.cobertura`](../docs/8.%20telemetria.md#cobertura-do-wi-fi) mandam um ponto a cada falha do Wi-Fi. A aba **Cobertura do Wi-Fi** de `/aparelhos/` (operador ou administrador) mostra mapa, filtros e tabelas. Precisa do painel dos aparelhos ligado (`ADMIN_SENHA`).

| Variável | Padrão | O que faz |
|---|---|---|
| `COBERTURA_DIAS` | 90 (1 a 400) | Por quantos dias os pontos ficam, em `/dados/cobertura.jsonl` |
| `MAPA_URL` | vazio | Endereço `https` das imagens do mapa, com `{z}`, `{x}` e `{y}`. Vazio: pontos com escala, sem ruas |
| `MAPA_CREDITO` | © OpenStreetMap | Crédito mostrado no mapa |

```
MAPA_URL=https://tiles.exemplo.com/{z}/{x}/{y}.png
```

- Com `MAPA_URL`, o navegador de quem abre o mapa pede as imagens da região a um terceiro. Confira os termos de uso do serviço.
- Só o administrador apaga tudo. Remover um aparelho apaga os pontos dele. Abrir o mapa fica na auditoria.
- É dado de localização de pessoas (LGPD): proteja o volume e as cópias dele.
- **Ao atualizar o servidor, leve o arquivo novo `cobertura.js`.**

## Outras variáveis

| Variável | Padrão | O que faz |
|---|---|---|
| `SESSAO_MINUTOS` | 30 (1 a 720) | Sem uso, o painel dos aparelhos pede a senha de novo |
| `PORTA` | 8080 | Porta dentro do contêiner |
| `DADOS` | /dados | Pasta onde ficam os arquivos |

## Limitar por IP

No `.env`, separados por vírgula; vazio = qualquer endereço. Rode `docker compose up -d` depois de mudar.

| Variável | Vale para |
|---|---|
| `IPS_PAINEIS` | Quem abre o painel do chat, o painel dos aparelhos e usa a API |
| `IPS_APARELHOS` | De onde os aparelhos se conectam (chat e gerência) |
| `PROXIES` | Quantos proxies há na frente (padrão 1; 2 com uma CDN antes do seu) |

```
IPS_PAINEIS=203.0.113.7, 198.51.100.0/24
```

- Use o IP **público** (o de saída da internet), não o `192.168...`. Internet residencial e 4G trocam de IP: para acessar de qualquer lugar, prefira uma VPN com IP fixo e libere o dela.
- IP escrito errado impede o servidor de iniciar, para não abrir mais do que você pediu.
- O proxy precisa mandar `X-Forwarded-For`; sem ele, todos parecem vir do endereço do proxy. Quem ficou de fora aparece em `docker compose logs chat`, com o IP que o servidor viu.
- A lista soma-se à senha e ao código, não os substitui. Se você se trancar do lado de fora, corrija o `.env` no servidor.

## Canais

Um canal junta todos os coletores que têm o mesmo `id` em `conversa.servidor.canais`. Ele aparece no painel quando o primeiro coletor se conecta. O botão **Avisar todos** do painel manda a mesma mensagem a todos os coletores.

## API para outros sistemas

Desligada por padrão. Defina `TOKEN_API` no `.env` (24 caracteres ou mais, diferente do `TOKEN_COLETOR`) e suba de novo. Use `Authorization: Bearer <TOKEN_API>`.

| Método e rota | O que faz |
|---|---|
| `POST /api/v1/mensagens` | Manda uma mensagem |
| `GET /api/v1/mensagens/<id>` | Diz se foi entregue |
| `GET /api/v1/mensagens?depois=<id>` | O que os coletores escreveram depois dessa mensagem (até 200; guarde o último `id`) |
| `GET /api/v1/coletores` | Coletores, com `id`, nome e se estão conectados |
| `GET /api/v1/canais` | Canais |

```json
{ "texto": "Carga liberada", "de": "WMS", "ref": "carga-123", "validadeMinutos": 60, "para": { "nomes": ["Coletor 07"] } }
```

- `para`: `{"todos": true}`, `{"coletores": ["<id>"]}`, `{"nomes": ["..."]}` ou `{"canal": "<id>"}`.
- `ref` (opcional): repetir o pedido com a mesma `ref` não manda de novo.
- `validadeMinutos` (opcional): depois disso, a mensagem não é mais entregue a quem estava desconectado.
- 10 tokens errados bloqueiam o endereço por 5 minutos.

### Comandos

Tem um token só dela, `TOKEN_COMANDOS`, e precisa de `ADMIN_SENHA`. Vale para os aparelhos aprovados no painel, até o `perfilMaximo` de cada um.

| Método e rota | O que faz |
|---|---|
| `GET /api/v1/aparelhos` | Aparelhos, com `id`, nome, conexão, bateria e sistema em uso |
| `POST /api/v1/comandos` | Manda um comando a um ou mais |
| `GET /api/v1/comandos/<id>` | Estado e resultado em cada aparelho |
| `DELETE /api/v1/comandos/<id>` | Cancela para quem ainda não recebeu |

```json
{ "para": { "grupo": "Doca" }, "comando": { "tipo": "recarregarLista" }, "esperarHoras": 24 }
```

- `para`: `{"todos": true}`, `{"aparelhos": ["<id>"]}`, `{"nomes": ["..."]}` ou `{"grupo": "..."}` (o `aparelho.grupo` da lista).
- `comando`: `tipo` e os campos dele, como em [`docs/7. comandos.md`](../docs/7.%20comandos.md), por exemplo `{"tipo": "mensagem", "texto": "Reunião às 15h"}`.
- `esperarHoras` (opcional, até 168): guarda para quem está sem conexão. Sem ele, só vai a quem está conectado.
- `pendente: true` no resultado: o comando ainda não terminou; pergunte de novo.
- `PERFIL_COMANDOS=administrador` libera os comandos que trocam a configuração. O padrão é `operador`.

## Protocolo

WebSocket em qualquer caminho terminado em `/ws`, uma mensagem JSON por quadro. A primeira identifica quem é:

| Direção | Mensagem |
|---|---|
| coletor → servidor | `{"tipo":"entrar","papel":"coletor","token":"…","id":"…","nome":"Coletor 07"}` |
| servidor → coletor | `{"tipo":"ok"}` ou `{"tipo":"erro","erro":"…"}` |
| coletor → servidor | `{"tipo":"msg","ref":"único","texto":"…","de":"João","chamado":false}` |
| servidor → coletor | `{"tipo":"recebida","ref":"único"}` (sem isso o app reenvia) |
| servidor → coletor | `{"tipo":"msg","id":12,"de":"Maria","texto":"…","hora":0}` |
| coletor → servidor | `{"tipo":"entregue","id":12}` (sem isso o servidor reenvia) |
| servidor → coletor | `{"tipo":"presentes","nomes":["Maria"]}` |
| coletor → servidor | `entrar` com `"canais":[{"id":"manutencao","nome":"Manutenção"}]` (opcional); `msg` e `entregue` com `"canal":"manutencao"` |
| servidor → coletor | `{"tipo":"ok","canais":true}` (aceita canais); `msg` e `presentes` com `"canal"` |

## Testar

```bash
node --test
```
