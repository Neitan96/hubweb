/*
 * Cookies dos sistemas abertos no Gecko (HubWeb). O relay.js pede; só páginas permitidas pelo app recebem a lista de cookies.
 * A API só alcança o cofre comum: para as sessões separadas, os cookies voltam para a página gravar.
 */
'use strict';

browser.runtime.onMessage.addListener(function (m) {
  if (m && m.t === 'cookies') return gravar(m.lista || [], m.isolada);
  if (m && m.t === 'ler') return ler(m.url, m.nomes || []);
});

async function gravar(lista, isolada) {
  var falhas = [];
  if (isolada) return { falhas: falhas, naPagina: lista };
  for (var c of lista) {
    try {
      if (!c.sobrescrever && await browser.cookies.get({ url: c.url, name: c.nome })) continue;
      var d = { url: c.url, name: c.nome, value: c.valor, path: c.caminho, secure: c.seguro, httpOnly: c.httpOnly };
      if (c.dominio) d.domain = c.dominio;
      if (c.sameSite) d.sameSite = c.sameSite === 'none' ? 'no_restriction' : c.sameSite;
      if (c.segundos) d.expirationDate = Math.floor(Date.now() / 1000) + c.segundos;
      await browser.cookies.set(d);
    } catch (e) {
      falhas.push('cookie ' + c.nome + ': ' + e.message);
    }
  }
  return { falhas: falhas, naPagina: [] };
}

async function ler(url, nomes) {
  var r = {};
  for (var n of nomes) {
    var c = await browser.cookies.get({ url: url, name: n }).catch(function () { return null; });
    r[n] = c ? c.value : null;
  }
  return r;
}
