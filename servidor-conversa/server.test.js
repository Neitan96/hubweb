'use strict';

const test = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { criar } = require('./server.js');

const TOKEN = 'token-de-teste-123456';
const SENHA = 'senha-de-teste';
const API = 'token-da-api-de-teste-1234567';

async function subir(dados = null) {
  const app = criar({ token: TOKEN, senha: SENHA, tokenApi: API, dados });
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

const naApi = async (url, caminho, corpo, token = API) => {
  const r = await fetch(url.replace('ws://', 'http://').replace('/ws', '/api/v1/' + caminho), {
    method: corpo ? 'POST' : 'GET', headers: { Authorization: 'Bearer ' + token }, body: corpo ? JSON.stringify(corpo) : undefined,
  });
  return { status: r.status, corpo: await r.json() };
};
const AVISOS = { canais: [{ id: 'avisos', nome: 'Avisos' }] };

test('canal compartilhado: chega aos outros, não a quem escreveu, e a quem caiu quando volta', async () => {
  const { app, url } = await subir();
  const p = await painel(url);
  await p.esperar('ok');
  const a = await coletor(url, AVISOS);
  assert.strictEqual((await a.esperar('ok')).canais, true);
  const b = await coletor(url, { id: 'b1', nome: 'Coletor 08', ...AVISOS });
  await b.esperar('ok');
  const antigo = await coletor(url, { id: 'c1', nome: 'Sem canais' });
  await antigo.esperar('ok');
  assert.deepStrictEqual((await a.esperar('presentes', (m) => m.canal === 'avisos')).nomes, ['Coletor 07', 'Coletor 08', 'Maria']);

  a.enviar({ tipo: 'msg', canal: 'avisos', ref: 'r1', texto: 'faltou papel', de: 'João' });
  await a.esperar('recebida');
  const m = await b.esperar('msg');
  assert.strictEqual(m.canal, 'avisos');
  assert.strictEqual(m.texto, 'faltou papel');
  b.enviar({ tipo: 'entregue', canal: 'avisos', id: m.id });
  assert.strictEqual((await p.esperar('msg')).coletor, '#avisos');

  b.ws.close();
  await p.esperar('estado', (e) => e.coletores.some((c) => c.id === 'b1' && !c.online));
  p.enviar({ tipo: 'msg', coletor: '#avisos', texto: 'já repus' });
  assert.strictEqual((await a.esperar('msg')).texto, 'já repus');
  const volta = await coletor(url, { id: 'b1', nome: 'Coletor 08', ...AVISOS });
  assert.strictEqual((await volta.esperar('msg')).texto, 'já repus');
  // O coletor sem o canal não recebeu nada dele.
  p.enviar({ tipo: 'msg', coletor: 'c1', texto: 'direto' });
  assert.strictEqual((await antigo.esperar('msg')).texto, 'direto');
  app.fechar();
});

test('API: todos, canal, repetição e recusas', async () => {
  const { app, url } = await subir();
  const a = await coletor(url, AVISOS);
  await a.esperar('ok');
  assert.strictEqual((await naApi(url, 'coletores', null, TOKEN)).status, 401);
  assert.strictEqual((await naApi(url, 'mensagens', { texto: 'x' })).status, 400);
  assert.strictEqual((await naApi(url, 'mensagens', { texto: 'x', para: { canal: 'nada' } })).status, 404);
  const pedido = { texto: 'Inventário às 14h', de: 'ERP', ref: 'inv-1', para: { todos: true } };
  const um = await naApi(url, 'mensagens', pedido);
  assert.strictEqual(um.corpo.enviadas, 1);
  assert.strictEqual((await naApi(url, 'mensagens', pedido)).corpo.repetida, true);
  const m = await a.esperar('msg');
  assert.strictEqual(m.de, 'ERP');
  a.enviar({ tipo: 'entregue', id: m.id });
  await naApi(url, 'mensagens', { texto: 'no canal', para: { canal: 'avisos' } });
  assert.strictEqual((await a.esperar('msg')).texto, 'no canal');
  assert.strictEqual((await naApi(url, 'mensagens/' + m.id)).corpo.entregue, true);
  assert.deepStrictEqual((await naApi(url, 'canais')).corpo.canais.map((c) => c.id), ['avisos']);
  // O que o coletor escreve, o outro sistema lê; `depois` traz só o que falta.
  a.enviar({ tipo: 'msg', ref: 'l1', texto: 'cheguei', de: 'João' });
  await a.esperar('recebida');
  a.enviar({ tipo: 'msg', canal: 'avisos', ref: 'l2', texto: 'faltou papel' });
  await a.esperar('recebida');
  const lidas = (await naApi(url, 'mensagens')).corpo.mensagens;
  assert.deepStrictEqual(lidas.map((x) => [x.coletor || '#' + x.canal, x.texto]), [['a1', 'cheguei'], ['#avisos', 'faltou papel']]);
  assert.deepStrictEqual((await naApi(url, 'mensagens?depois=' + lidas[0].id)).corpo.mensagens.map((x) => x.texto), ['faltou papel']);
  assert.strictEqual((await naApi(url, 'mensagens', { texto: 'x', para: { nomes: ['coletor 07', 'z'] } })).corpo.naoEncontrados[0], 'z');
  app.fechar();
});
