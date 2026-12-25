// Testes do bloqueio de copiar e colar (app/src/main/res/raw/hubweb_copiar.js), sem navegador.
// Uso: node tools/testes/copiar.test.js   (na pasta kiosk; sai com código 1 se algum teste falhar)
'use strict';
const fs = require('fs');
const path = require('path');
const assert = require('assert');
const JS = fs.readFileSync(path.join(__dirname, '..', '..', 'app', 'src', 'main', 'res', 'raw', 'hubweb_copiar.js'), 'utf8');

function pagina(pronta, regra) {
  const p = { ouvintes: {}, estilos: 0, win: {} };
  const s = p.estilo = { isConnected: false };
  const raiz = { appendChild() { p.estilos++; s.isConnected = true; } };
  p.doc = {
    head: pronta ? raiz : null, documentElement: pronta ? raiz : null, createElement: () => s,
    addEventListener: (t, f) => (p.ouvintes[t] = p.ouvintes[t] || []).push(f),
  };
  p.rodar = () => new Function('window', 'document', JS.replace(/\(__REGRA__\)\s*$/, '(' + JSON.stringify(regra || null) + ')'))(p.win, p.doc);
  p.carregou = () => { p.doc.head = p.doc.documentElement = raiz; p.ouvintes.DOMContentLoaded.forEach((f) => f()); };
  p.barrado = (t, target) => { let n = 0; (p.ouvintes[t] || []).forEach((f) => f({ target, preventDefault() { n++; }, stopPropagation() {} })); return n; };
  return p;
}

let falhas = 0;
function teste(nome, f) { try { f(); console.log('ok   ' + nome); } catch (e) { falhas++; console.log('ERRO ' + nome + '\n     ' + e.message); } }
teste('página ainda vazia: bloqueia na hora e põe o estilo depois', () => {
  const p = pagina(false);
  p.rodar();
  assert.deepStrictEqual(['copy', 'cut', 'paste', 'contextmenu', 'dragstart'].map(p.barrado), [1, 1, 1, 1, 1]);
  assert.strictEqual(p.estilos, 0);
  p.carregou();
  assert.strictEqual(p.estilos, 1);
});
teste('rodar duas vezes não repete nada', () => {
  const p = pagina(true);
  p.rodar(); p.rodar(); p.carregou();
  assert.strictEqual(p.barrado('copy'), 1);
  assert.strictEqual(p.estilos, 1);
});
// Um elemento que está dentro de quem casa com [sel].
const el = (sel, tagName) => ({ nodeType: 1, tagName: tagName || 'DIV', closest(c) { if (c === '((') throw new Error('seletor inválido'); return c === sel ? this : null; } });
const todos = ['copy', 'cut', 'paste', 'contextmenu', 'dragstart'];
teste('só colar, em toda a página', () => {
  const p = pagina(true, { copiar: false, colar: true, campos: [] });
  p.rodar();
  assert.deepStrictEqual(todos.map((t) => p.barrado(t, el('#a'))), [1, 1, 0, 0, 1]);
  assert.ok(p.estilo.textContent.includes('user-select:none'));
});
teste('só copiar, em toda a página: a seleção fica livre', () => {
  const p = pagina(true, { copiar: true, colar: false, campos: [] });
  p.rodar();
  assert.deepStrictEqual(todos.map((t) => p.barrado(t, el('#a'))), [0, 0, 1, 0, 1]);
  assert.ok(!p.estilo.textContent.includes('user-select:none'));
});
teste('só nos campos da lista, mesmo com um seletor inválido', () => {
  const p = pagina(true, { copiar: true, colar: true, campos: ['((', '#obs'] });
  p.rodar();
  assert.deepStrictEqual(todos.map((t) => p.barrado(t, el('#obs', 'INPUT'))), [0, 0, 0, 0, 1]);
  assert.deepStrictEqual(todos.map((t) => p.barrado(t, el('#outro', 'INPUT'))), [1, 1, 1, 1, 1]);
  assert.ok(p.estilo.textContent.includes('#obs{') && p.estilo.textContent.includes('user-select:none'));
});
teste('seleção que termina fora do campo liberado não é copiada', () => {
  const p = pagina(true, { copiar: true, colar: false, campos: ['#obs'] });
  p.win.getSelection = () => ({ rangeCount: 1, anchorNode: { nodeType: 3, parentElement: el('#obs') }, focusNode: el('#fora') });
  p.rodar();
  assert.strictEqual(p.barrado('copy', el('#obs')), 1);
  p.win.getSelection = () => ({ rangeCount: 1, anchorNode: el('#obs'), focusNode: el('#obs') });
  assert.strictEqual(p.barrado('copy', el('#obs')), 0);
});
console.log(falhas ? falhas + ' falha(s)' : 'tudo certo'); process.exit(falhas ? 1 : 0);
