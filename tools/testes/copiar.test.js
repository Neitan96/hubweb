// Testes do bloqueio de copiar e colar (app/src/main/res/raw/hubweb_copiar.js), sem navegador.
// Uso: node tools/testes/copiar.test.js   (na pasta kiosk; sai com código 1 se algum teste falhar)
'use strict';
const fs = require('fs');
const path = require('path');
const assert = require('assert');
const JS = fs.readFileSync(path.join(__dirname, '..', '..', 'app', 'src', 'main', 'res', 'raw', 'hubweb_copiar.js'), 'utf8');

function pagina(pronta) {
  const p = { ouvintes: {}, estilos: 0, win: {} };
  const s = { isConnected: false };
  const raiz = { appendChild() { p.estilos++; s.isConnected = true; } };
  p.doc = {
    head: pronta ? raiz : null, documentElement: pronta ? raiz : null, createElement: () => s,
    addEventListener: (t, f) => (p.ouvintes[t] = p.ouvintes[t] || []).push(f),
  };
  p.rodar = () => new Function('window', 'document', JS)(p.win, p.doc);
  p.carregou = () => { p.doc.head = p.doc.documentElement = raiz; p.ouvintes.DOMContentLoaded.forEach((f) => f()); };
  p.barrado = (t) => { let n = 0; (p.ouvintes[t] || []).forEach((f) => f({ preventDefault() { n++; }, stopPropagation() {} })); return n; };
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
console.log(falhas ? falhas + ' falha(s)' : 'tudo certo'); process.exit(falhas ? 1 : 0);
