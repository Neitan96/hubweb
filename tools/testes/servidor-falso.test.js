// Uso: node tools/testes/servidor-falso.test.js   (na pasta kiosk)
'use strict';
const assert = require('assert');
const { criar } = require('./servidor-falso');

(async () => {
  console.log = () => {};
  const s = criar();
  await new Promise((ok) => s.listen(0, '127.0.0.1', ok));
  const url = 'http://127.0.0.1:' + s.address().port + '/enviar';
  const lido = async (corpo) => JSON.parse((await (await fetch(url, { method: 'POST', body: corpo })).text()).match(/<pre[^>]*>([\s\S]*)<\/pre>/)[1].replace(/&lt;/g, '<').replace(/&amp;/g, '&'));
  let erro = null;
  try {
    const f = new FormData();
    f.append('obs', 'ação & <b>');
    f.append('arquivos', new Blob([Uint8Array.from([0, 13, 10, 13, 10, 255])]), 'foto.jpg');
    f.append('arquivos', new Blob(['outro']), 'foto.jpg');
    const r = await lido(f);
    assert.deepStrictEqual(r.campos, { obs: 'ação & <b>' });
    assert.deepStrictEqual(r.arquivos.map((a) => [a.nome, a.bytes]), [['foto.jpg', 6], ['foto.jpg', 5]]);
    assert.notStrictEqual(r.arquivos[0].sha256, r.arquivos[1].sha256);
    assert.deepStrictEqual((await lido(new URLSearchParams({ pedido: '1 / ção' }))).campos, { pedido: '1 / ção' });
  } catch (e) { erro = e; }
  s.close();
  process.stdout.write(erro ? 'ERRO ' + erro.message + '\n' : 'tudo certo\n');
  process.exit(erro ? 1 : 0);
})();
