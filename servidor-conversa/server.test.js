'use strict';

const test = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { criar } = require('./server.js');

const TOKEN = 'token-de-teste-123456';
const SENHA = 'senha-de-teste';

async function subir(dados = null) {
  const app = criar({ token: TOKEN, senha: SENHA, dados });
  await new Promise((r) => app.servidor.listen(0, '127.0.0.1', r));
  return { app, url: 'ws://127.0.0.1:' + app.servidor.address().port + '/conversa/ws' };
}

/** Conexão com uma fila do que chegou; `esperar` devolve a próxima mensagem daquele tipo. */
async function ligar(url, entrada) {
  const ws = new WebSocket(url);
  const fila = [];
  let acordar = () => {};
  ws.onmessage = (e) => { fila.push(JSON.parse(e.data)); acordar(); };
  await new Promise((r, x) => { ws.onopen = r; ws.onerror = x; });
  const c = {
    ws,
    enviar: (o) => ws.send(JSON.stringify(o)),
    async esperar(tipo, vale = () => true) {
      const limite = Date.now() + 2000;
      for (;;) {
        const i = fila.findIndex((m) => m.tipo === tipo && vale(m));
        if (i >= 0) return fila.splice(i, 1)[0];
        assert.ok(Date.now() < limite, 'não chegou: ' + tipo);
        await new Promise((r) => { acordar = r; setTimeout(r, 50); });
      }
    },
  };
  c.enviar(entrada);
  return c;
}

const coletor = (url, extra) => ligar(url, { tipo: 'entrar', papel: 'coletor', token: TOKEN, id: 'a1', nome: 'Coletor 07', ...extra });
const painel = (url, extra) => ligar(url, { tipo: 'entrar', papel: 'painel', senha: SENHA, nome: 'Maria', ...extra });

test('recusa token e senha errados', async () => {
  const { app, url } = await subir();
  assert.strictEqual((await (await coletor(url, { token: 'x' })).esperar('erro')).erro, 'Token incorreto.');
  assert.strictEqual((await (await painel(url, { senha: 'x' })).esperar('erro')).erro, 'Senha incorreta.');
  app.fechar();
});

test('chamado, resposta, entrega e reenvio sem duplicar', async () => {
  const { app, url } = await subir();
  const p = await painel(url);
  await p.esperar('ok');
  const c = await coletor(url);
  assert.deepStrictEqual((await c.esperar('presentes')).nomes, ['Maria']);

  const msg = { tipo: 'msg', ref: 'r1', texto: 'ajuda', de: 'João', chamado: true };
  c.enviar(msg);
  c.enviar(msg);
  assert.strictEqual((await c.esperar('recebida')).ref, 'r1');
  const no = await p.esperar('msg');
  assert.strictEqual(no.mensagem.texto, 'ajuda');
  assert.strictEqual(no.mensagem.chamado, true);
  const e = await p.esperar('estado', (m) => m.coletores[0]?.naoLidas > 0);
  assert.strictEqual(e.coletores[0].naoLidas, 1);

  p.enviar({ tipo: 'msg', coletor: 'a1', texto: 'já vou' });
  const recebida = await c.esperar('msg');
  assert.strictEqual(recebida.de, 'Maria');
  c.enviar({ tipo: 'entregue', id: recebida.id });
  assert.strictEqual((await p.esperar('entregue')).id, recebida.id);
  app.fechar();
});

test('coletor desconectado recebe ao voltar, mesmo depois de reiniciar o servidor', async () => {
  const dados = fs.mkdtempSync(path.join(os.tmpdir(), 'chat-'));
  const um = await subir(dados);
  const c = await coletor(um.url);
  await c.esperar('ok');
  c.ws.close();
  const p = await painel(um.url);
  await p.esperar('estado', (m) => m.coletores[0]?.online === false);
  p.enviar({ tipo: 'msg', coletor: 'a1', texto: 'venha aqui' });
  await p.esperar('msg');
  um.app.fechar();

  const dois = await subir(dados);
  const volta = await coletor(dois.url);
  assert.strictEqual((await volta.esperar('msg')).texto, 'venha aqui');
  dois.app.fechar();
  fs.rmSync(dados, { recursive: true, force: true });
});
