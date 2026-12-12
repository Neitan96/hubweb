# Servidor de chat do HubWeb

Um contêiner com o chat entre os coletores e um painel no navegador. Node puro, sem dependências.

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

## Testar

```bash
node --test
```
