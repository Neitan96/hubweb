// Um servidor de mentira para conferir o que o app manda: envio de arquivos (inclusive dois com o mesmo nome), formulário comum
// e JSON. Mostra na página, e aqui, o que chegou.
// Uso: node tools/testes/servidor-falso.js [porta]   (padrão 8099; no emulador, o endereço é http://10.0.2.2:8099/)
// Nada é gravado em disco. Só para teste: aceita qualquer um da rede enquanto estiver ligado.
'use strict';
const http = require('http');
const crypto = require('crypto');
const MAXIMO = 50e6;

const PAGINA = `<!doctype html><html lang="pt-BR"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Servidor falso</title><body style="font:16px sans-serif;padding:16px"><h1>Teste de envio</h1>
<form method="post" action="/enviar" enctype="multipart/form-data"><p><label>Observação <input name="obs" value="ação & teste"></label></p>
<p><input type="file" name="arquivos" multiple></p><p><button>Enviar arquivos</button></p></form><hr>
<form method="post" action="/enviar"><p><label>Pedido <input name="pedido" value="123 / ção"></label></p><p><button>Enviar formulário</button></p></form></body></html>`;

/** As partes de um multipart/form-data: { campos: {nome: valor}, arquivos: [{campo, nome, tipo, bytes, sha256}] }. */
function lerMultipart(corpo, tipo) {
  const m = /boundary=(?:"([^"]+)"|([^;]+))/i.exec(tipo);
  const r = { campos: {}, arquivos: [] };
  if (!m) return r;
  const marca = Buffer.from('--' + (m[1] || m[2]).trim());
  let i = corpo.indexOf(marca);
  while (i >= 0) {
    const de = i + marca.length;
    const ate = corpo.indexOf(marca, de);
    if (ate < 0) break;
    const parte = corpo.subarray(de + 2, ate - 2); // sem as quebras de linha em volta
    const fim = parte.indexOf('\r\n\r\n');
    if (fim >= 0) {
      const cab = parte.subarray(0, fim).toString('utf8');
      const dados = parte.subarray(fim + 4);
      const campo = (/[; ]name="([^"]*)"/i.exec(cab) || [])[1] || '';
      const nome = /filename="([^"]*)"/i.exec(cab);
      if (nome) r.arquivos.push({ campo, nome: nome[1], tipo: (/content-type: *(.+)/i.exec(cab) || [])[1] || null, bytes: dados.length, sha256: crypto.createHash('sha256').update(dados).digest('hex') });
      else r.campos[campo] = dados.toString('utf8');
    }
    i = ate;
  }
  return r;
}

function ler(corpo, tipo) {
  if (/^multipart\/form-data/i.test(tipo)) return lerMultipart(corpo, tipo);
  if (/^application\/x-www-form-urlencoded/i.test(tipo)) return { campos: Object.fromEntries(new URLSearchParams(corpo.toString('utf8'))), arquivos: [] };
  return { tipo, texto: corpo.toString('utf8').slice(0, 5000) };
}

function criar() {
  return http.createServer((req, res) => {
    if (req.method !== 'POST') { res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' }); res.end(PAGINA); return; }
    const partes = [];
    let total = 0;
    req.on('data', (d) => { total += d.length; if (total > MAXIMO) req.destroy(); else partes.push(d); });
    req.on('end', () => {
      const r = JSON.stringify(ler(Buffer.concat(partes), req.headers['content-type'] || ''), null, 2);
      console.log(new Date().toLocaleTimeString('pt-BR') + ' ' + req.url + '\n' + r);
      const texto = r.replace(/&/g, '&amp;').replace(/</g, '&lt;');
      res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' });
      res.end('<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width"><h1>Chegou</h1><pre style="white-space:pre-wrap">' + texto + '</pre><a href="/">Voltar</a>');
    });
  });
}

module.exports = { criar, lerMultipart };
if (require.main === module) {
  const porta = Number(process.argv[2]) || 8099;
  criar().listen(porta, () => console.log('Servidor falso em http://localhost:' + porta + '/ (Ctrl+C para parar)'));
}
