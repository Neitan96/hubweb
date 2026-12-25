// Testes da ponte da extensão do Gecko (app/src/gecko/assets/hubweb-ext/relay.js), sem navegador.
// Uso: node tools/testes/relay.test.js   (na pasta kiosk; sai com código 1 se algum teste falhar)
'use strict';
const fs = require('fs');
const path = require('path');
const assert = require('assert');
const RELAY = fs.readFileSync(path.join(__dirname, '..', '..', 'app', 'src', 'gecko', 'assets', 'hubweb-ext', 'relay.js'), 'utf8');

async function abrir(resposta) {
  const enviadas = [], paraPagina = [], tempo = [];
  let bloqueios = 0, regra;
  const win = { addEventListener() {}, postMessage: (m) => paraPagina.push(m) };
  win.top = win;
  const browser = { runtime: {
    sendNativeMessage: (app, m) => { enviadas.push(m); return Promise.resolve(m.t === 'cfg' ? resposta : null); },
    connectNative: () => ({ onMessage: { addListener() {} } }),
  } };
  new Function('window', 'browser', 'location', 'hubwebTempo', 'hubwebCopiar', RELAY)(win, browser, { href: 'https://a.com/' }, (cfg, enviar) => { tempo.push(cfg); enviar('medida'); }, (r) => { bloqueios++; regra = r; });
  await new Promise((r) => setTimeout(r, 20));
  return { enviadas, paraPagina, tempo, bloqueios, regra };
}

(async () => {
  let falhas = 0;
  async function teste(nome, f) { try { await f(); console.log('ok   ' + nome); } catch (e) { falhas++; console.log('ERRO ' + nome + '\n     ' + e.message); } }
  await teste('a resposta em texto liga a medição e a detecção', async () => {
    const r = await abrir(JSON.stringify({ cfgs: [{ __idx: 0 }], tempo: { paginaMs: 1000 } }));
    assert.deepStrictEqual(r.tempo, [{ paginaMs: 1000 }]);
    assert.deepStrictEqual(r.paraPagina, [{ __hw: 1, t: 'cfg', cfgs: [{ __idx: 0 }] }]);
    assert.deepStrictEqual(r.enviadas.map((m) => m.t), ['cfg', 'tempo']);
  });
  await teste('sem medição na lista, nada é medido', async () => {
    const r = await abrir(JSON.stringify({ cfgs: [] }));
    assert.strictEqual(r.tempo.length + r.paraPagina.length, 0);
  });
  await teste('copiar e colar só é bloqueado quando o app manda', async () => {
    assert.strictEqual((await abrir(JSON.stringify({ cfgs: [], semCopiar: true }))).bloqueios, 1);
    assert.strictEqual((await abrir(JSON.stringify({ cfgs: [] }))).bloqueios, 0);
    assert.strictEqual((await abrir(JSON.stringify({ cfgs: [], semCopiar: true }))).regra, null);
    assert.deepStrictEqual((await abrir(JSON.stringify({ cfgs: [], semCopiar: true, copia: { copiar: true, colar: false, campos: [] } }))).regra, { copiar: true, colar: false, campos: [] });
  });
  await teste('resposta perdida vira aviso no histórico', async () => {
    const r = await abrir(undefined);
    assert.deepStrictEqual(r.enviadas.map((m) => m.t), ['cfg', 'falhaTempo']);
  });
  console.log(falhas ? falhas + ' falha(s)' : 'tudo certo'); process.exit(falhas ? 1 : 0);
})();
