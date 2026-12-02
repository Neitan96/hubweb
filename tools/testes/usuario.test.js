// Testes do script de detecção de usuário (app/src/main/res/raw/hubweb_user.js), sem navegador:
// o script roda num "window" falso e as chamadas fetch/XHR são simuladas.
// Uso: node tools/testes/usuario.test.js   (na pasta kiosk; sai com código 1 se algum teste falhar)
'use strict';
const fs = require('fs');
const path = require('path');
const assert = require('assert');

const SCRIPT = fs.readFileSync(path.join(__dirname, '..', '..', 'app', 'src', 'main', 'res', 'raw', 'hubweb_user.js'), 'utf8');

/** Carrega o script com a configuração `cfg`; `resposta` simula o servidor: {status, corpo}. */
function carregar(cfg, resposta, opcoes = {}) {
  const relatos = [];
  const win = {};
  win.top = opcoes.quadro ? {} : win;
  win.HubWebUser = {
    report: (user, fonte, href, idx, novo) => relatos.push({ user, fonte, idx, novo }),
    permitido: () => true,
    cookie: () => '',
  };
  win.addEventListener = () => {};
  win.location = { href: 'https://app.exemplo.com/entrar' };
  const original = async () => ({
    status: resposta ? resposta.status : 200,
    headers: { get: () => null },
    clone() { return { text: async () => (resposta ? resposta.corpo : '') }; },
  });
  win.fetch = original;
  function XHR() {}
  XHR.prototype.open = function () {};
  XHR.prototype.send = function () {};
  const doc = { readyState: 'complete', addEventListener() {}, querySelector: () => null, querySelectorAll: () => [] };
  const sessao = { getItem: () => null, setItem() {}, removeItem() {} };
  const codigo = SCRIPT.split('__CFG__').join(JSON.stringify(Object.assign({ __idx: 0 }, cfg)));
  new Function('window', 'document', 'location', 'XMLHttpRequest', 'sessionStorage', 'setTimeout', 'setInterval', codigo)(
    win, doc, win.location, XHR, sessao, () => 0, () => 0,
  );
  return { win, relatos, original };
}

const testes = [];
const teste = (nome, fn) => testes.push({ nome, fn });
const esperar = () => new Promise((r) => setImmediate(r));

async function chamar(ctx, url = 'https://app.exemplo.com/api/login', init = { method: 'POST' }) {
  await ctx.win.fetch(url, init);
  await esperar(); await esperar();
}

const base = { tipo: 'resposta', url: 'app.exemplo.com/api/login', metodo: 'POST', campo: 'user' };

teste('resposta: 2xx e campo presente reporta o usuário', async () => {
  const c = carregar(base, { status: 200, corpo: '{"user":"joao"}' });
  await chamar(c);
  assert.deepStrictEqual(c.relatos.map((r) => r.user), ['joao']);
});

teste('resposta: 401 não reporta (padrão exige 2xx)', async () => {
  const c = carregar(base, { status: 401, corpo: '{"user":"joao"}' });
  await chamar(c);
  assert.strictEqual(c.relatos.length, 0);
});

teste('resposta: sucesso.status restringe os códigos aceitos', async () => {
  const cfg = { ...base, sucesso: { status: [200] } };
  const c1 = carregar(cfg, { status: 201, corpo: '{"user":"joao"}' });
  await chamar(c1);
  assert.strictEqual(c1.relatos.length, 0);
  const c2 = carregar(cfg, { status: 200, corpo: '{"user":"joao"}' });
  await chamar(c2);
  assert.strictEqual(c2.relatos.length, 1);
});

teste('resposta: campo + valor confere o conteúdo, não só o código', async () => {
  const cfg = { ...base, sucesso: { campo: 'ok', valor: true } };
  const falha = carregar(cfg, { status: 200, corpo: '{"user":"a","ok":false}' });
  await chamar(falha);
  assert.strictEqual(falha.relatos.length, 0);
  const certo = carregar(cfg, { status: 200, corpo: '{"user":"a","ok":true}' });
  await chamar(certo);
  assert.strictEqual(certo.relatos.length, 1);
});

teste('resposta: valor aceita lista de textos', async () => {
  const cfg = { ...base, sucesso: { campo: 'status', valor: ['ok', 'autenticado'] } };
  const a = carregar(cfg, { status: 200, corpo: '{"user":"a","status":"autenticado"}' });
  await chamar(a);
  assert.strictEqual(a.relatos.length, 1);
  const b = carregar(cfg, { status: 200, corpo: '{"user":"a","status":"negado"}' });
  await chamar(b);
  assert.strictEqual(b.relatos.length, 0);
});

teste('resposta: sucesso.erro bloqueia 200 com erro no corpo', async () => {
  const cfg = { ...base, sucesso: { erro: 'erro' } };
  const ruim = carregar(cfg, { status: 200, corpo: '{"user":"a","erro":"senha inválida"}' });
  await chamar(ruim);
  assert.strictEqual(ruim.relatos.length, 0);
  const bom = carregar(cfg, { status: 200, corpo: '{"user":"a","erro":null}' });
  await chamar(bom);
  assert.strictEqual(bom.relatos.length, 1);
});

teste('resposta: contem, naoContem e regex sobre o corpo', async () => {
  const corpo = '{"user":"a","msg":"bem-vindo"}';
  const ok = carregar({ ...base, sucesso: { contem: 'bem-vindo', naoContem: ['inválida'], regex: '"msg"\\s*:' } }, { status: 200, corpo });
  await chamar(ok);
  assert.strictEqual(ok.relatos.length, 1);
  const semTexto = carregar({ ...base, sucesso: { contem: 'adeus' } }, { status: 200, corpo });
  await chamar(semTexto);
  assert.strictEqual(semTexto.relatos.length, 0);
  const proibido = carregar({ ...base, sucesso: { naoContem: 'bem-vindo' } }, { status: 200, corpo });
  await chamar(proibido);
  assert.strictEqual(proibido.relatos.length, 0);
  const regexRuim = carregar({ ...base, sucesso: { regex: '^nada$' } }, { status: 200, corpo });
  await chamar(regexRuim);
  assert.strictEqual(regexRuim.relatos.length, 0);
});

teste('resposta: chamada para outra URL ou método não é observada', async () => {
  const c = carregar(base, { status: 200, corpo: '{"user":"a"}' });
  await chamar(c, 'https://app.exemplo.com/api/outra');
  await chamar(c, 'https://app.exemplo.com/api/login', { method: 'GET' });
  assert.strictEqual(c.relatos.length, 0);
});

teste('resposta: repetir=true marca cada resposta como novo login', async () => {
  const c = carregar({ ...base, repetir: true }, { status: 200, corpo: '{"user":"a"}' });
  await chamar(c);
  assert.strictEqual(c.relatos[0].novo, true);
});

teste('requisicao: lê só o campo de usuário do corpo enviado e confere o sucesso', async () => {
  const cfg = { tipo: 'requisicao', url: 'app.exemplo.com/api/login', metodo: 'POST', campo: 'username', sucesso: { campo: 'token' } };
  const ok = carregar(cfg, { status: 200, corpo: '{"token":"abc"}' });
  await chamar(ok, undefined, { method: 'POST', body: JSON.stringify({ username: 'maria', password: 'segredo' }) });
  assert.deepStrictEqual(ok.relatos.map((r) => r.user), ['maria']);
  assert.ok(!JSON.stringify(ok.relatos).includes('segredo'), 'a senha nunca pode chegar ao app');
  const sem = carregar(cfg, { status: 200, corpo: '{"erro":"x"}' });
  await chamar(sem, undefined, { method: 'POST', body: JSON.stringify({ username: 'maria', password: 'segredo' }) });
  assert.strictEqual(sem.relatos.length, 0);
});

teste('iframes: false não instala os ganchos dentro de um quadro', async () => {
  const c = carregar({ ...base, iframes: false }, { status: 200, corpo: '{"user":"a"}' }, { quadro: true });
  assert.strictEqual(c.win.fetch, c.original, 'o fetch não pode ter sido trocado');
  const d = carregar(base, { status: 200, corpo: '{"user":"a"}' }, { quadro: true });
  assert.notStrictEqual(d.win.fetch, d.original, 'por padrão o quadro também é observado');
});

teste('o script recusa rodar se o app disser que a página não é permitida', async () => {
  const relatos = [];
  const win = {};
  win.top = win;
  win.HubWebUser = { report: () => relatos.push(1), permitido: () => false, cookie: () => '' };
  win.addEventListener = () => {};
  win.fetch = async () => ({});
  const fetchOriginal = win.fetch;
  const codigo = SCRIPT.split('__CFG__').join(JSON.stringify({ __idx: 0, ...base }));
  function XHR() {}
  XHR.prototype.open = function () {}; XHR.prototype.send = function () {};
  new Function('window', 'document', 'location', 'XMLHttpRequest', 'sessionStorage', 'setTimeout', 'setInterval', codigo)(
    win, { readyState: 'complete', addEventListener() {}, querySelector: () => null, querySelectorAll: () => [] },
    { href: 'https://outro.com/' }, XHR, { getItem: () => null }, () => 0, () => 0,
  );
  assert.strictEqual(win.fetch, fetchOriginal);
});

(async () => {
  let falhas = 0;
  for (const t of testes) {
    try { await t.fn(); console.log('ok   ' + t.nome); }
    catch (e) { falhas++; console.log('FALHA ' + t.nome + '\n      ' + (e && e.message)); }
  }
  console.log(`\n${testes.length - falhas}/${testes.length} testes passaram`);
  process.exit(falhas ? 1 : 0);
})();
