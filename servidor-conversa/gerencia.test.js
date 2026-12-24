'use strict';

const test = require('node:test');
const assert = require('node:assert');
const crypto = require('node:crypto');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { criar, lerIps } = require('./server.js');
const { codigoDe } = require('./gerencia.js');

const TOKEN = 'token-de-teste-123456';
const ADMIN = 'senha-do-admin-de-teste';
const CHAVE = 'ab'.repeat(32);

async function subir(extra = {}) {
  const app = criar({ token: TOKEN, senha: 'senha-de-teste', senhaAdmin: ADMIN, ...extra });
  await new Promise((r) => app.servidor.listen(0, '127.0.0.1', r));
  const base = 'http://127.0.0.1:' + app.servidor.address().port + '/conversa/aparelhos/';
  const chamar = async (metodo, rota, corpo, sessao) => {
    const r = await fetch(base + rota, { method: metodo, headers: sessao ? { 'X-Sessao': sessao } : {}, body: corpo === undefined ? undefined : corpo instanceof Uint8Array ? corpo : JSON.stringify(corpo) });
    const bruto = Buffer.from(await r.arrayBuffer());
    let o = null;
    try { o = JSON.parse(bruto); } catch { /* imagem ou página */ }
    return { status: r.status, o, bruto, tipo: r.headers.get('content-type'), csp: r.headers.get('content-security-policy') };
  };
  const entrar = async (usuario = 'admin', senha = ADMIN, codigo) => (await chamar('POST', 'api/entrar', { usuario, senha, codigo })).o.sessao;
  return { app, base, chamar, entrar };
}

/** Um aparelho de mentira: responde os pedidos do painel como o app faz. */
async function aparelho(base, { id = 'a1', nome = 'Coletor 07', chave = CHAVE, perfil = 'administrador', responder } = {}) {
  const ws = new WebSocket(base.replace('http', 'ws').replace('aparelhos/', 'ws'));
  const c = { ws, vistos: [], estado: undefined };
  await new Promise((r, x) => { ws.onopen = r; ws.onerror = x; });
  await new Promise((certo) => {
    ws.onmessage = async (e) => {
      const o = JSON.parse(e.data);
      if (o.tipo === 'ok') { c.estado = o.gerencia; certo(); }
      if (o.tipo === 'gerenciaEstado') c.estado = o.estado;
      if (o.tipo !== 'gerencia') return;
      const corpo = o.tamanho ? Buffer.from(await (await fetch(base + 'canal/' + o.bilhete)).arrayBuffer()) : null;
      c.vistos.push({ ...o, corpo });
      const r = responder ? await responder(o, corpo) : { corpo: { ok: true, resultados: [{ resultado: 'feito' }] } };
      if (r) await fetch(base + 'canal/' + o.bilhete, { method: 'POST', headers: { 'X-Status': String(r.status || 200), 'Content-Type': r.tipo || 'application/json' }, body: r.bruto || JSON.stringify(r.corpo) });
    };
    ws.send(JSON.stringify({ tipo: 'entrar', papel: 'coletor', token: TOKEN, id, nome, gerencia: { chave, perfil } }));
  });
  return c;
}

async function ate(f, oque) {
  const limite = Date.now() + 3000;
  for (;;) {
    const v = await f();
    if (v) return v;
    assert.ok(Date.now() < limite, 'não aconteceu: ' + oque);
    await new Promise((r) => setTimeout(r, 30));
  }
}

test('código do autenticador: vetores da RFC 6238', () => {
  const segredo = 'GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ';
  assert.strictEqual(codigoDe(segredo, Math.floor(59 / 30)), '287082');
  assert.strictEqual(codigoDe(segredo, Math.floor(1111111109 / 30)), '081804');
  assert.strictEqual(codigoDe(segredo, Math.floor(20000000000 / 30)), '353130');
});

test('sem ADMIN_SENHA o painel não existe', async () => {
  const { app, chamar } = await subir({ senhaAdmin: null });
  assert.strictEqual((await chamar('GET', '')).status, 404);
  assert.strictEqual((await chamar('POST', 'api/entrar', { usuario: 'admin', senha: '' })).status, 404);
  app.fechar();
});

test('aprovação, repasse, arquivo grande, imagem e limites', async () => {
  const { app, base, chamar, entrar } = await subir();
  const grande = crypto.randomBytes(3_000_000);
  const c = await aparelho(base, {
    responder: (o) => (o.rota === 'captura' ? { bruto: Buffer.from([255, 216, 1]), tipo: 'image/jpeg' } : o.rota === 'app/gerar' ? { bruto: grande, tipo: 'application/vnd.android.package-archive' } : o.rota === 'pagina' ? { bruto: Buffer.from('<script>1</script>'), tipo: 'text/html' } : { status: o.rota === 'recusa' ? 422 : 200, corpo: { ok: true, rota: o.rota, consulta: o.consulta } }),
  });
  assert.strictEqual(c.estado, 'pendente');
  const s = await entrar();
  assert.strictEqual((await chamar('GET', 'a/a1/api/v1/estado', undefined, s)).status, 404, 'não aprovado não atende');
  assert.strictEqual((await chamar('POST', 'api/aprovar', { aparelhos: ['a1'] }, s)).o.aprovados, 1);
  await ate(() => c.estado === 'aprovado', 'aprovado sem reconectar');

  assert.strictEqual((await chamar('GET', 'a/a1/api/v1/estado')).status, 401, 'sem sessão');
  assert.deepStrictEqual((await chamar('GET', 'a/a1/api/v1/historico?n=5&filtro=a%20b', undefined, s)).o, { ok: true, rota: 'historico', consulta: 'n=5&filtro=a%20b' });
  assert.strictEqual(c.vistos.at(-1).quem, 'admin');
  assert.strictEqual((await chamar('POST', 'a/a1/api/v1/recusa', { x: 1 }, s)).status, 422);
  assert.strictEqual((await chamar('PUT', 'a/a1/api/v1/app', grande, s)).status, 200);
  assert.ok(c.vistos.at(-1).corpo.equals(grande), 'o arquivo chega igual');

  const foto = await chamar('GET', 'a/a1/api/v1/captura', undefined, s);
  assert.strictEqual(foto.tipo, 'image/jpeg');
  assert.strictEqual(foto.bruto.length, 3);
  const apk = await fetch(base + 'a/a1/api/v1/app/gerar', { method: 'POST', headers: { 'X-Sessao': s }, body: '{}' });
  assert.strictEqual(apk.headers.get('content-type'), 'application/vnd.android.package-archive');
  assert.match(apk.headers.get('content-disposition'), /^attachment/);
  assert.strictEqual(apk.headers.get('content-length'), String(grande.length));
  assert.ok(Buffer.from(await apk.arrayBuffer()).equals(grande), 'o APK chega igual');
  assert.match((await chamar('GET', 'a/a1/api/v1/pagina', undefined, s)).tipo, /^application\/json/, 'página do aparelho não vira página daqui');

  assert.strictEqual((await fetch(base + 'canal/' + c.vistos.at(-1).bilhete)).status, 404, 'o bilhete vale uma vez');
  assert.strictEqual((await chamar('POST', 'a/a1/api/v1/entrar', {}, s)).status, 404);
  c.ws.close();
  await ate(async () => (await chamar('GET', 'a/a1/api/v1/estado', undefined, s)).status === 503, 'sem conexão');
  app.fechar();
});

test('aparelho que não responde não prende o pedido', async () => {
  const { app, base, chamar, entrar } = await subir();
  const c = await aparelho(base, { responder: () => null });
  const s = await entrar();
  await chamar('POST', 'api/aprovar', { aparelhos: ['a1'] }, s);
  const r = chamar('GET', 'a/a1/api/v1/estado', undefined, s);
  await ate(() => c.vistos.length, 'pedido chegou');
  c.ws.close();
  assert.strictEqual((await r).status, 504);
  app.fechar();
});

test('outra chave com o mesmo id não recebe nada até ser aprovada', async () => {
  const { app, base, chamar, entrar } = await subir();
  const c = await aparelho(base);
  const s = await entrar();
  await chamar('POST', 'api/aprovar', { aparelhos: ['a1'] }, s);
  c.ws.close();
  const falso = await aparelho(base, { chave: 'cd'.repeat(32) });
  assert.strictEqual(falso.estado, 'pendente');
  assert.strictEqual((await chamar('GET', 'a/a1/api/v1/estado', undefined, s)).status, 503);
  assert.strictEqual(falso.vistos.length, 0);
  assert.ok((await chamar('GET', 'api/lista', undefined, s)).o.aparelhos[0].chaveMudou);
  await chamar('POST', 'api/aprovar', { aparelhos: ['a1'] }, s);
  assert.strictEqual((await chamar('GET', 'a/a1/api/v1/estado', undefined, s)).status, 200);
  app.fechar();
});

test('perfis: do usuário, e o do aparelho por cima', async () => {
  const { app, base, chamar, entrar } = await subir();
  await aparelho(base, { perfil: 'operador' });
  const s = await entrar();
  await chamar('POST', 'api/aprovar', { aparelhos: ['a1'] }, s);
  assert.strictEqual((await chamar('GET', 'a/a1/api/v1/eu', undefined, s)).o.perfil, 'operador');
  assert.strictEqual((await chamar('PUT', 'api/usuarios/bia', { perfil: 'leitura', senha: 'curta' }, s)).status, 400);
  assert.strictEqual((await chamar('PUT', 'api/usuarios/bia', { perfil: 'leitura', senha: 'senha-da-bia' }, s)).status, 200);
  const b = await entrar('Bia', 'senha-da-bia');
  assert.strictEqual((await chamar('GET', 'api/lista', undefined, b)).status, 200);
  assert.strictEqual((await chamar('GET', 'a/a1/api/v1/eu', undefined, b)).o.perfil, 'leitura');
  for (const [m, r, o] of [['POST', 'api/lotes', { aparelhos: ['a1'], comando: { tipo: 'voltarAoHub' } }], ['POST', 'api/aprovar', { aparelhos: ['a1'] }], ['GET', 'api/usuarios'], ['GET', 'api/auditoria'], ['PUT', 'api/usuarios/bia', { perfil: 'administrador' }], ['DELETE', 'api/aparelhos/a1']]) {
    assert.strictEqual((await chamar(m, r, o, b)).status, 403, m + ' ' + r);
  }
  await chamar('DELETE', 'api/usuarios/bia', undefined, s);
  assert.strictEqual((await chamar('GET', 'api/lista', undefined, b)).status, 401, 'apagado perde a sessão');
  app.fechar();
});

test('comando para vários: na hora, guardado para quem está fora, e sobrevive a reiniciar', async () => {
  const dados = fs.mkdtempSync(path.join(os.tmpdir(), 'hubweb-'));
  let x = await subir({ dados });
  await aparelho(x.base);
  const fora = await aparelho(x.base, { id: 'a2', nome: 'Coletor 08', chave: 'ef'.repeat(32) });
  let s = await x.entrar();
  await x.chamar('POST', 'api/aprovar', { aparelhos: ['a1', 'a2'] }, s);
  fora.ws.close();
  await ate(async () => !(await x.chamar('GET', 'api/lista', undefined, s)).o.aparelhos.find((a) => a.id === 'a2').online, 'a2 saiu');
  assert.strictEqual((await x.chamar('POST', 'api/lotes', { aparelhos: ['a1', 'a2', 'nao-existe'], comando: { tipo: 'mensagem', texto: 'oi' }, esperarHoras: 24 }, s)).status, 200);
  const lote = async () => (await x.chamar('GET', 'api/lotes', undefined, s)).o.lotes[0].aparelhos.map((a) => a.estado).join();
  await ate(async () => (await lote()) === 'entregue,aguardando', 'um entregue e um esperando');
  x.app.fechar();

  x = await subir({ dados });
  const volta = await aparelho(x.base, { id: 'a2', nome: 'Coletor 08', chave: 'ef'.repeat(32) });
  assert.strictEqual(volta.estado, 'aprovado', 'a aprovação ficou guardada');
  s = await x.entrar();
  await ate(async () => (await lote()) === 'entregue,entregue', 'entregue ao voltar');
  assert.strictEqual(JSON.parse(volta.vistos[0].corpo).texto, 'oi');
  x.app.fechar();
  assert.ok(!fs.readFileSync(path.join(dados, 'aparelhos.json'), 'utf8').includes('"oi"'), 'o conteúdo entregue não fica guardado');
  fs.rmSync(dados, { recursive: true });
});

test('código opcional: liga, passa a ser pedido, não se repete, e trocar a ADMIN_SENHA o desliga', async () => {
  const dados = fs.mkdtempSync(path.join(os.tmpdir(), 'hubweb-'));
  let x = await subir({ dados });
  const s = await x.entrar();
  const { segredo } = (await x.chamar('POST', 'api/codigo/novo', {}, s)).o;
  const passo = Math.floor(Date.now() / 30_000);
  assert.strictEqual((await x.chamar('POST', 'api/codigo/ligar', { senha: ADMIN, codigo: '000' }, s)).status, 422);
  assert.strictEqual((await x.chamar('POST', 'api/codigo/ligar', { senha: ADMIN, codigo: codigoDe(segredo, passo) }, s)).status, 200);
  assert.strictEqual((await x.chamar('POST', 'api/entrar', { usuario: 'admin', senha: ADMIN })).o.pedeCodigo, true);
  assert.strictEqual((await x.chamar('POST', 'api/entrar', { usuario: 'admin', senha: ADMIN, codigo: codigoDe(segredo, passo) })).status, 401, 'código já usado');
  assert.ok(await x.entrar('admin', ADMIN, codigoDe(segredo, passo + 1)));
  x.app.fechar();
  x = await subir({ dados, senhaAdmin: 'outra-senha-do-admin' });
  assert.ok(await x.entrar('admin', 'outra-senha-do-admin'));
  x.app.fechar();
  fs.rmSync(dados, { recursive: true });
});

test('lista de IPs: faixas, erros de escrita e quem entra', async () => {
  const ok = lerIps('203.0.113.7, 198.51.100.0/24 2001:db8::/32');
  for (const ip of ['203.0.113.7', '::ffff:203.0.113.7', '198.51.100.200', '2001:db8::5']) assert.ok(ok(ip), ip);
  for (const ip of ['203.0.113.8', '198.51.101.1', '2001:db9::1', '', undefined, 'x']) assert.ok(!ok(ip), String(ip));
  assert.strictEqual(lerIps(' '), null);
  for (const v of ['203.0.113', '203.0.113.0/33', '203.0.113.*', 'exemplo.com', '1.2.3.4/']) assert.throws(() => lerIps(v), v);

  const { app, base, entrar } = await subir({ ipsPaineis: lerIps('203.0.113.7'), ipsAparelhos: lerIps('127.0.0.1') });
  const de = (xff) => fetch(base, { headers: xff ? { 'X-Forwarded-For': xff } : {} }).then((r) => r.status);
  assert.strictEqual(await de(), 403);
  assert.strictEqual(await de('203.0.113.7'), 200);
  assert.strictEqual(await de('203.0.113.7, 8.8.8.8'), 403, 'só vale o que o proxy acrescentou');
  assert.strictEqual((await fetch(base + 'api/entrar', { method: 'POST', body: '{}' })).status, 403);
  assert.strictEqual((await fetch(base.replace('aparelhos/', 'saude'))).status, 200);
  assert.strictEqual(await entrar().catch(() => null) || null, null);
  assert.strictEqual((await aparelho(base)).estado, 'pendente', 'o aparelho entra pela lista dele');
  assert.strictEqual((await fetch(base + 'canal/' + 'a'.repeat(64))).status, 404, 'o canal segue a lista dos aparelhos');
  const chat = new WebSocket(base.replace('http', 'ws').replace('aparelhos/', 'ws'));
  const erro = await new Promise((r) => { chat.onmessage = (e) => r(JSON.parse(e.data)); chat.onopen = () => chat.send(JSON.stringify({ tipo: 'entrar', papel: 'painel', senha: 'senha-de-teste', nome: 'M' })); });
  assert.strictEqual(erro.erro, 'Este endereço não tem acesso.');
  app.fechar();

  const dois = await subir({ ipsPaineis: lerIps('203.0.113.7'), proxies: 2 });
  assert.strictEqual((await fetch(dois.base, { headers: { 'X-Forwarded-For': '1.1.1.1, 203.0.113.7, 10.0.0.9' } })).status, 200);
  dois.app.fechar();
});

test('API de comandos: token próprio, alvos, fila e resultado que chega depois', async () => {
  const TOK = 'token-de-comandos-de-teste-1';
  const { app, base, chamar, entrar } = await subir({ tokenApi: 'token-da-api-de-mensagens-1', tokenComandos: TOK });
  const api = async (metodo, rota, corpo, token = TOK) => {
    const r = await fetch(base.replace('aparelhos/', 'api/v1/') + rota, { method: metodo, headers: { Authorization: 'Bearer ' + token }, body: corpo && JSON.stringify(corpo) });
    return { status: r.status, o: await r.json() };
  };
  let fim = false;
  const responder = (o) => ({ corpo: o.metodo === 'GET'
    ? { ok: true, comando: { estado: fim ? 'concluido' : 'aguardando', resultado: fim ? 'ok' : 'buscando no servidor' } }
    : { ok: true, resultados: [{ estado: 'aguardando', resultado: 'buscando no servidor' }] } });
  const c = await aparelho(base, { responder });
  assert.strictEqual((await api('GET', 'aparelhos', null, 'token-da-api-de-mensagens-1')).status, 401, 'o token das mensagens não serve');
  assert.strictEqual((await api('GET', 'coletores')).status, 401, 'nem o contrário');
  const mandar = (para, extra) => api('POST', 'comandos', { para, comando: { tipo: 'recarregarLista' }, ...extra });
  assert.strictEqual((await mandar({ todos: true })).status, 400, 'sem aprovação ninguém recebe');
  const sessao = await entrar();
  await chamar('POST', 'api/aprovar', { aparelhos: ['a1'] }, sessao);
  await ate(() => c.estado === 'aprovado', 'aprovar');
  c.ws.send(JSON.stringify({ tipo: 'gerenciaResumo', resumo: { grupo: 'Doca' } }));
  await ate(async () => (await api('GET', 'aparelhos')).o.aparelhos[0].resumo?.grupo === 'Doca', 'resumo');
  for (const para of [{ nomes: ['outro'] }, { grupo: 'x' }, {}, undefined]) assert.strictEqual((await mandar(para)).status, 400);
  const { o } = await mandar({ grupo: 'doca' });
  assert.strictEqual(o.aparelhos, 1);
  const ver = async () => (await api('GET', 'comandos/' + o.id)).o.comando.aparelhos[0];
  await ate(async () => (await ver()).pendente, 'pendente');
  assert.strictEqual(c.vistos[0].perfil, 'operador');
  fim = true;
  const limite = Date.now() + 8000;
  let r;
  do { await new Promise((x) => setTimeout(x, 200)); r = await ver(); } while (r.pendente && Date.now() < limite);
  assert.deepStrictEqual([r.estado, r.resultado, r.pendente], ['entregue', 'ok', undefined]);
  c.ws.close();
  await ate(async () => !(await api('GET', 'aparelhos')).o.aparelhos[0].online, 'cair');
  const fila = await mandar({ nomes: ['coletor 07'] }, { esperarHoras: 2 });
  assert.strictEqual((await api('DELETE', 'comandos/' + fila.o.id)).status, 200);
  assert.strictEqual((await api('GET', 'comandos/' + fila.o.id)).o.comando.aparelhos[0].estado, 'cancelado');
  assert.strictEqual((await api('GET', 'comandos/nada')).status, 404);
  app.fechar();

  const sem = await subir();
  assert.strictEqual((await fetch(sem.base.replace('aparelhos/', 'api/v1/aparelhos'))).status, 404, 'desligada por padrão');
  sem.app.fechar();
});

test('dez erros bloqueiam o endereço', async () => {
  const { app, chamar } = await subir();
  for (let i = 0; i < 10; i++) assert.strictEqual((await chamar('POST', 'api/entrar', { usuario: 'x' + i, senha: 'y' })).status, 401);
  assert.strictEqual((await chamar('POST', 'api/entrar', { usuario: 'admin', senha: ADMIN })).status, 429);
  app.fechar();
});

test('páginas: número novo a cada vez, comandos copiados e cópia igual à do app', async () => {
  const { app, chamar } = await subir();
  const a = await chamar('GET', '');
  const nonce = /nonce-([0-9a-f]{32})/.exec(a.csp)[1];
  assert.ok(a.bruto.includes('nonce="' + nonce + '"'));
  assert.ok(!(await chamar('GET', '')).csp.includes(nonce));
  for (const v of ['NOMES', 'EXTRAS', 'ROTULOS', 'CONFIRMA']) assert.ok(a.bruto.includes('var ' + v + ' = '), v);
  assert.ok((await chamar('GET', 'a/a1/')).bruto.includes('api/v1/'));
  const original = path.join(__dirname, '../app/src/main/res/raw/gerencia.html');
  const lido = (p) => fs.readFileSync(p, 'utf8').replace(/\r\n/g, '\n');
  if (fs.existsSync(original)) assert.ok(lido(path.join(__dirname, 'gerencia.html')) === lido(original), 'copie app/src/main/res/raw/gerencia.html para servidor-conversa/');
  app.fechar();
});

test('cobertura: guarda o que o aparelho aprovado manda, sem repetir, e o painel lê', async () => {
  const dados = fs.mkdtempSync(path.join(os.tmpdir(), 'cobertura-'));
  const { app, base, chamar, entrar } = await subir({ dados, mapaUrl: 'https://mapa.exemplo.com/{z}/{x}/{y}.png' });
  const c = await aparelho(base);
  const recebidos = [];
  c.ws.addEventListener('message', (e) => { const o = JSON.parse(e.data); if (o.tipo === 'coberturaRecebida') recebidos.push(o.lote); });
  const ponto = (extra) => ({ id: crypto.randomUUID(), em: new Date().toISOString(), tipo: 'semRede', rede: 'Galpao', sinalDbm: -88, segundos: 40, latitude: -23.5, longitude: -46.6, precisaoM: 12, ...extra });
  const mandar = (lote, pontos) => c.ws.send(JSON.stringify({ tipo: 'cobertura', lote, pontos }));
  const [l1, l2, l3] = [1, 2, 3].map(() => crypto.randomUUID());
  mandar(l1, [ponto()]);
  const s = await entrar();
  await chamar('POST', 'api/aprovar', { aparelhos: ['a1'] }, s);
  await ate(() => c.estado === 'aprovado', 'aprovar');
  assert.deepStrictEqual(recebidos, [], 'sem aprovação não guarda nem confirma');
  const p = ponto();
  mandar(l2, [p, ponto({ latitude: 'x', em: 'ontem', tipo: '<b>', rede: 'r'.repeat(200) }), { id: 'ruim' }, null]);
  await ate(() => recebidos.includes(l2), 'confirmar');
  mandar(l3, [p]);
  await ate(() => recebidos.includes(l3), 'confirmar o repetido');
  const { o } = await chamar('GET', 'api/cobertura/7', undefined, s);
  assert.strictEqual(o.pontos.length, 2);
  assert.deepStrictEqual([o.pontos[0].lat, o.pontos[0].dbm, o.nomes.a1], [-23.5, -88, 'Coletor 07']);
  assert.deepStrictEqual([o.pontos[1].lat, o.pontos[1].tipo, o.pontos[1].rede.length], [undefined, 'semRede', 64]);
  assert.ok((await chamar('GET', '')).csp.includes('blob: https://mapa.exemplo.com;'));
  assert.ok(!(await chamar('GET', 'a/a1/')).csp.includes('mapa.exemplo.com'));
  await chamar('PUT', 'api/usuarios/bia', { perfil: 'leitura', senha: 'senha-da-bia' }, s);
  assert.strictEqual((await chamar('GET', 'api/cobertura/7', undefined, await entrar('bia', 'senha-da-bia'))).status, 403);
  app.fechar();

  const { criarCobertura } = require('./cobertura.js');
  assert.strictEqual(criarCobertura({ dados }).listar(7).length, 2, 'continua depois de reiniciar');
  const curta = criarCobertura({ dados });
  assert.ok(curta.receber('a2', [ponto({ em: new Date(Date.now() - 100 * 86_400_000).toISOString() })]));
  assert.strictEqual(curta.listar(400).length, 2, 'fora do prazo sai');
  assert.strictEqual(curta.apagarDe('a1'), 2);
  assert.strictEqual(criarCobertura({ dados }).listar(400).length, 0);
  fs.rmSync(dados, { recursive: true });
});
