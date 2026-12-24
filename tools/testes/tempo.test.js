// Testes do script que mede a lentidão das páginas (app/src/main/res/raw/hubweb_tempo.js), sem navegador: os tempos são simulados.
// Uso: node tools/testes/tempo.test.js   (na pasta kiosk; sai com código 1 se algum teste falhar)
'use strict';
const fs = require('fs');
const path = require('path');
const assert = require('assert');
const SCRIPT = fs.readFileSync(path.join(__dirname, '..', '..', 'app', 'src', 'main', 'res', 'raw', 'hubweb_tempo.js'), 'utf8').trim();

function carregar(opcoes = {}) {
  const o = Object.assign({ navegacao: {}, longtask: true, pintura: [], agora: 0, cfg: {} }, opcoes);
  const medidas = [], ouvintes = {}, obs = {}, esperas = [], repetidos = [];
  const win = { performance: { now: () => o.agora, getEntriesByType: (t) => (t === 'navigation' ? [o.navegacao] : t === 'paint' ? o.pintura : []) }, addEventListener: (n, f) => { ouvintes[n] = f; } };
  win.top = win;
  const doc = { hidden: !!o.escondida, readyState: 'loading', addEventListener: (n, f) => { ouvintes[n] = f; } };
  function PO(cb) { this.observe = (x) => { obs[x.type] = (l) => cb({ getEntries: () => l }); }; }
  PO.supportedEntryTypes = o.longtask ? ['resource', 'longtask', 'largest-contentful-paint'] : ['resource', 'largest-contentful-paint'];
  const cfg = Object.assign({ paginaMs: 8000, chamadaMs: 5000, travaMs: 3000, ignorar: [] }, o.cfg);
  new Function('window', 'document', 'location', 'PerformanceObserver', 'setTimeout', 'clearTimeout', 'setInterval', '(' + SCRIPT + ')(' + JSON.stringify(cfg) + ', window.enviar);')(
    Object.assign(win, { enviar: (s) => medidas.push(JSON.parse(s)) }), doc, { protocol: 'https:', href: 'https://a.com/p?cpf=1#x' }, PO,
    (f, ms) => { esperas.push({ f, ms }); return esperas.length; }, () => {}, (f) => repetidos.push(f),
  );
  assert.strictEqual(medidas.shift().t, 'inicio');
  return { o, medidas, ouvintes, obs, doc, repetidos, passar: (max) => esperas.splice(0).filter((e) => e.ms <= max).forEach((e) => e.f()) };
}
const chamada = (x) => Object.assign({ initiatorType: 'fetch', name: 'https://a.com/api?t=1', startTime: 0, duration: 100, responseEnd: 100, requestStart: 0, responseStart: 0 }, x);
let falhas = 0;
function teste(nome, f) { try { f(); console.log('ok   ' + nome); } catch (e) { falhas++; console.log('ERRO ' + nome + '\n     ' + e.message); } }

teste('separa rede, servidor, arquivos e tela', () => {
  const t = carregar({ navegacao: { requestStart: 300, responseStart: 2300, responseEnd: 2500, domContentLoadedEventEnd: 5000, loadEventEnd: 5000 }, agora: 5000 });
  t.obs.resource([chamada({ initiatorType: 'script', startTime: 2600, responseEnd: 3600 }), chamada({ initiatorType: 'img', startTime: 3000, responseEnd: 4000 })]);
  t.ouvintes.load(); t.passar(500);
  assert.deepStrictEqual(t.medidas, [{ t: 'pagina', terminou: true, quadro: false, totalMs: 5000, completaMs: 5000, servidorMs: 2000, redeMs: 500, arquivosMs: 1400, telaMs: 1100, url: 'https://a.com/p' }]);
});
teste('quem sai antes de terminar também conta, se já passou do limite', () => {
  const rapido = carregar({ agora: 3000 }); rapido.ouvintes.pagehide(); assert.strictEqual(rapido.medidas.length, 0);
  const lento = carregar({ navegacao: { requestStart: 1, responseStart: 2 }, agora: 9000 }); lento.ouvintes.pagehide();
  assert.strictEqual(lento.medidas[0].terminou, false); assert.strictEqual(lento.medidas[0].totalMs, 9000);
});
teste('chamadas: soma tudo, detalha as lentas e pula as ignoradas', () => {
  const t = carregar({ cfg: { ignorar: ['/espera'] } });
  t.obs.resource([chamada(), chamada({ duration: 6000, requestStart: 100, responseStart: 5600 }), chamada({ name: 'https://a.com/ESPERA?x', duration: 30000 }), chamada({ initiatorType: 'img', duration: 9000 })]);
  t.passar(1000);
  assert.strictEqual(t.medidas.length, 1);
  assert.deepStrictEqual([t.medidas[0].n, t.medidas[0].piorMs, t.medidas[0].quantasLentas], [2, 6000, 1]);
  assert.deepStrictEqual(t.medidas[0].lentas, [{ url: 'https://a.com/api', totalMs: 6000, servidorMs: 5500, redeMs: 500 }]);
});
teste('tela apagada no meio não vira lentidão', () => {
  const t = carregar({ navegacao: { loadEventEnd: 0 }, agora: 1000 });
  t.doc.hidden = true; t.ouvintes.visibilitychange(); t.o.agora = 60000; t.doc.hidden = false; t.ouvintes.visibilitychange();
  t.o.navegacao.loadEventEnd = t.o.navegacao.domContentLoadedEventEnd = 60000;
  t.obs.resource([chamada({ startTime: 900, duration: 59000, responseEnd: 59900 })]); t.ouvintes.load(); t.passar(15000);
  assert.strictEqual(t.medidas.length, 0);
});
teste('página que nasce escondida e aparece é medida', () => {
  const t = carregar({ navegacao: { domContentLoadedEventEnd: 2000, loadEventEnd: 2000 }, agora: 100, escondida: true });
  t.doc.hidden = false; t.ouvintes.visibilitychange(); t.o.agora = 2000; t.ouvintes.load(); t.passar(500);
  assert.strictEqual(t.medidas.length, 1);
});
teste('piscar ao montar a tela não descarta a medida', () => {
  const t = carregar({ navegacao: { domContentLoadedEventEnd: 2000, loadEventEnd: 2000 }, agora: 50 });
  t.doc.hidden = true; t.ouvintes.visibilitychange(); t.o.agora = 250; t.doc.hidden = false; t.ouvintes.visibilitychange();
  t.o.agora = 2500; t.ouvintes.load(); t.passar(500);
  assert.deepStrictEqual(t.medidas.map((m) => m.totalMs), [2000]);
});
teste('voltar ao hub logo depois de carregar, ou no meio de uma página lenta, conta', () => {
  const a = carregar({ navegacao: { domContentLoadedEventEnd: 900, loadEventEnd: 900 }, agora: 1000 });
  a.ouvintes.load(); a.doc.hidden = true; a.ouvintes.visibilitychange(); a.o.agora = 9000; a.passar(500);
  assert.deepStrictEqual(a.medidas.map((m) => [m.totalMs, m.terminou]), [[900, true]]);
  const b = carregar({ navegacao: { loadEventEnd: 0 }, agora: 9000 });
  b.doc.hidden = true; b.ouvintes.visibilitychange();
  assert.deepStrictEqual(b.medidas.map((m) => [m.totalMs, m.terminou]), [[9000, false]]);
});
teste('anúncio preso não conta: vale quando a página apareceu', () => {
  const nav = { requestStart: 100, responseStart: 400, responseEnd: 500, domContentLoadedEventEnd: 800, loadEventEnd: 0 };
  const a = carregar({ navegacao: nav, agora: 900 });
  a.obs['largest-contentful-paint']([{ startTime: 700 }, { startTime: 1000 }]);
  a.ouvintes.DOMContentLoaded(); a.o.agora = 10800; a.passar(10000);
  assert.deepStrictEqual(a.medidas.map((m) => [m.totalMs, m.completaMs, m.terminou]), [[1000, null, true]]);
  const b = carregar({ navegacao: Object.assign({}, nav, { loadEventEnd: 16500 }), pintura: [{ name: 'first-contentful-paint', startTime: 1000 }], agora: 17000 });
  b.ouvintes.load(); b.passar(500);
  assert.deepStrictEqual(b.medidas.map((m) => [m.totalMs, m.completaMs]), [[1000, 16500]]);
  assert.ok(b.medidas[0].telaMs <= 500);
});
teste('travamento: pelo registro do navegador ou pelo relógio', () => {
  const a = carregar(); a.obs.longtask([{ duration: 200 }, { duration: 3500 }]);
  assert.deepStrictEqual(a.medidas, [{ t: 'travou', ms: 3500, url: 'https://a.com/p' }]);
  const b = carregar({ longtask: false }); b.o.agora = 500; b.repetidos[0](); b.o.agora = 5000; b.repetidos[0]();
  assert.deepStrictEqual(b.medidas.map((m) => m.ms), [4000]);
});
console.log(falhas ? falhas + ' falha(s)' : 'tudo certo'); process.exit(falhas ? 1 : 0);
