# Instruções para uma IA instalar (ou recriar) o chat no servidor

Entregue este arquivo à IA que tem acesso ao servidor, de preferência junto com a pasta `servidor-conversa/` inteira. Exemplo de pedido:

> Leia o INSTRUCOES-IA.md e coloque o chat no ar neste servidor, no endereço chat.meudominio.com.

---

## O objetivo

Um chat entre **coletores** (aparelhos Android com o app HubWeb) e **responsáveis** (no navegador), em um contêiner Docker, atrás de um proxy com HTTPS. O app já implementa o lado do coletor conforme o [protocolo](#protocolo): **não mude o protocolo**, ou o app deixa de funcionar.

## Regras para a IA

1. **Antes de mudar qualquer coisa**, olhe o que existe: `docker ps`, as redes (`docker network ls`), quem ocupa as portas 80/443 e qual é o proxy (Traefik, Caddy, nginx, Nginx Proxy Manager ou nenhum).
2. **Não pare, recrie nem altere** contêineres, volumes e redes que não sejam do chat. Alteração no proxy: mostre o que vai mudar e **peça confirmação**.
3. **Segredos:** gere `TOKEN_COLETOR` e `SENHA_PAINEL` no `.env` do servidor, com permissão `600`. Não os escreva no código, no `docker-compose.yml`, em commits nem em logs. No fim, diga ao usuário onde estão, sem repeti-los na conversa.
4. Pergunte o que não puder descobrir: o domínio (ou caminho) e, se não houver proxy, se pode instalar o Caddy.
5. Se não der para ter HTTPS, **pare e avise**: o app recusa `http`/`ws`.

## Instalar (com a pasta)

1. Copie `server.js`, `gerencia.js`, `cobertura.js`, `painel.html`, `aparelhos.html`, `gerencia.html`, `Dockerfile`, `docker-compose.yml`, `.env.example`, `server.test.js` e `gerencia.test.js` para uma pasta própria no servidor (ex.: `/opt/hubweb-chat`).
2. Se houver Node 22 ou mais novo: `node --test` (todos os testes devem passar). Sem Node: `docker run --rm -v "$PWD":/app -w /app node:22-alpine node --test`.
3. Crie o `.env`:
   ```bash
   cp .env.example .env
   sed -i "s|^TOKEN_COLETOR=.*|TOKEN_COLETOR=$(openssl rand -hex 24)|; s|^SENHA_PAINEL=.*|SENHA_PAINEL=$(openssl rand -base64 15)|" .env
   chmod 600 .env
   ```
   O **painel dos aparelhos** (`/aparelhos/`) dá controle sobre os aparelhos. Só o ligue se o usuário pedir: `sed -i "s|^ADMIN_SENHA=.*|ADMIN_SENHA=$(openssl rand -base64 18)|" .env`. No nginx, ele precisa também de `client_max_body_size 400m` para enviar APK.
4. Ligue ao proxy:
   - **Proxy no próprio servidor:** mantenha `ports: 127.0.0.1:8080:8080` (troque a porta da esquerda se estiver ocupada).
   - **Proxy em contêiner:** tire `ports` e ponha o serviço `chat` na rede do proxy (`networks:` com `external: true`); o destino é `chat:8080`.
5. `docker compose up -d --build`
6. Configure o proxy com os exemplos do [README.md](README.md#https-obrigatório). O essencial: repassar `Upgrade`/`Connection`, `X-Forwarded-For` e não derrubar conexão parada antes de 120 s.
7. Faça a [conferência](#conferência).

## Recriar (sem a pasta)

Se só este arquivo estiver disponível, escreva o serviço com estes requisitos.

**Base:** Node 22 (`node:22-alpine`), usuário sem privilégios, volume em `/dados`, porta `8080`, variáveis `TOKEN_COLETOR` (16+ caracteres) e `SENHA_PAINEL` (8+), recusando iniciar sem elas. Pode usar a biblioteca `ws`.

**HTTP:** `GET` de caminho terminado em `/saude` responde `ok`; upgrade de WebSocket em caminho terminado em `/ws`; qualquer outro `GET` entrega o painel. O prefixo varia conforme o proxy, por isso vale o **final** do caminho.

**Painel** (um HTML, sem recursos externos): login com nome e senha; lista de coletores (conectado, não lidas, destaque em quem está chamando); conversa com o estado "entregue" ou "aguardando o coletor"; apagar conversa; som, título piscando e notificação do navegador; reconexão automática. Mostre texto recebido só com `textContent`.

**Guardar:** conversas em `/dados`, gravadas de forma atômica; 200 mensagens por coletor; 2000 coletores; `id` das mensagens crescente e mantido ao reiniciar.

**Limites e segurança:** quadro de até 8 KB; texto de até 500 caracteres; nome de até 60; comparar token e senha em tempo constante; 10 erros bloqueiam o endereço por 5 minutos (contagens separadas para painel e coletor); derrubar quem não se identificar em 10 s; ping a cada 30 s e derrubar quem sumir; CSP restrita no painel; não registrar texto de mensagem, token ou senha.

### Protocolo

WebSocket, um objeto JSON por mensagem. A primeira identifica quem conecta.

**Coletor → servidor**

| Mensagem | Quando |
|---|---|
| `{"tipo":"entrar","papel":"coletor","token":"…","id":"…","nome":"Coletor 07"}` | Ao conectar. `id` é fixo por aparelho |
| `{"tipo":"msg","ref":"…","texto":"…","de":"João","chamado":false}` | Mensagem ou chamado. `ref` é único; o app **reenvia até receber `recebida`**, então não duplique |
| `{"tipo":"entregue","id":12}` | Recebeu a mensagem 12 |

**Servidor → coletor**

| Mensagem | Quando |
|---|---|
| `{"tipo":"ok"}` | Entrada aceita |
| `{"tipo":"erro","erro":"Token incorreto."}` | Recusada; fecha com código 1008 |
| `{"tipo":"recebida","ref":"…"}` | Guardou a mensagem do coletor (também no reenvio) |
| `{"tipo":"msg","id":12,"de":"Maria","texto":"…","hora":1700000000000}` | Resposta do painel. Reenviar na próxima conexão até vir `entregue` |
| `{"tipo":"presentes","nomes":["Maria"]}` | Ao entrar e sempre que alguém entra ou sai do painel |

**Canais** (o app funciona sem eles): o `entrar` do coletor pode trazer `canais` (`[{"id","nome"}]`); responda `{"tipo":"ok","canais":true}`. `msg`, `entregue` e `presentes` de um canal levam `canal`. O canal tem uma conversa só, entregue a todos os coletores que o têm; guarde até que mensagem cada um recebeu.

**API** (só com `TOKEN_API`, 24+ caracteres, diferente do `TOKEN_COLETOR`; sem ela, 404): `POST …/api/v1/mensagens`, `GET …/api/v1/mensagens/<id>`, `GET …/api/v1/mensagens?depois=<id>`, `GET …/api/v1/coletores` e `GET …/api/v1/canais`, com `Authorization: Bearer`. Com `TOKEN_COMANDOS` (outro token; exige `ADMIN_SENHA`), também `…/api/v1/aparelhos` e `…/api/v1/comandos`. Formato no `README.md`.

**Painel dos aparelhos** (só com `ADMIN_SENHA`; o app funciona sem ele): o `entrar` do coletor pode trazer `gerencia` (`{"chave":"<64 hex>","perfil":"operador"}`); o `ok` responde `"gerencia":"aprovado"`, `"pendente"` ou `"cheio"`, e `{"tipo":"gerenciaEstado","estado":"…"}` avisa quando muda. Ao aparelho aprovado vai `{"tipo":"gerencia","bilhete":"<64 hex>","metodo","rota","consulta","quem","perfil","tamanho"}`; ele busca o corpo com `GET …/aparelhos/canal/<bilhete>` (se `tamanho` > 0) e entrega a resposta com `POST` no mesmo endereço, com o status em `X-Status`. O aparelho manda `{"tipo":"gerenciaResumo","resumo":{…}}` a cada 2 minutos. Não recrie esta parte sem a pasta: use `gerencia.js`.

Uma segunda conexão com o mesmo `id` substitui a primeira. O coletor recebe o `ok` antes das mensagens pendentes.

**Painel ↔ servidor:** é interno (o painel vem do próprio servidor). O de referência usa `entrar` (com `senha`), `msg`, `lido` e `apagar`, e recebe `ok`, `erro`, `estado`, `historico`, `msg`, `entregue` e `apagado`.

## Conferência

Só diga que está pronto depois de conferir tudo:

- [ ] `docker compose ps` mostra o `chat` como `healthy`.
- [ ] `curl -s https://SEU-ENDERECO/saude` responde `ok`.
- [ ] O WebSocket passa pelo proxy (a resposta começa com `101`):
  ```bash
  curl -sv --http1.1 -m 5 https://SEU-ENDERECO/ws -H "Connection: Upgrade" -H "Upgrade: websocket" \
    -H "Sec-WebSocket-Version: 13" -H "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==" 2>&1 | grep "< HTTP"
  ```
- [ ] O painel abre no navegador e aceita a senha.
- [ ] Depois de `docker compose restart chat`, as conversas continuam.

## O que entregar ao usuário

1. O endereço do painel.
2. Onde está o `.env` (para ele ler a senha e o token).
3. O bloco para a lista do HubWeb, sem o token escrito:
   ```json
   "conversa": { "servidor": { "url": "https://SEU-ENDERECO/ws", "token": "<TOKEN_COLETOR do .env>" } }
   ```
4. O que mudou no servidor e como desfazer (`docker compose down` e o trecho do proxy).
