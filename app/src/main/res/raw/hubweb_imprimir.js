/*
 * window.HubWebImprimir (HubWeb): a página manda imprimir nas impressoras da lista. `pedir` leva um texto ao app e devolve
 * uma Promise com a resposta dele. O mesmo arquivo serve ao WebView e ao Gecko.
 *
 *   HubWebImprimir.impressoras()                      -> Promise<[{ id, nome, linguagem, padrao, larguraMm, alturaMm, dpi }]>
 *   HubWebImprimir.imprimir('^XA...^XZ')              -> Promise<{ ok, resultado }>
 *   HubWebImprimir.imprimir({ impressora, formato, dados | url, copias })   dados: texto, Blob, ArrayBuffer ou Uint8Array
 */
(function (pedir) {
  'use strict';
  if (window.HubWebImprimir) return;
  var MAXIMO = 20000000;

  function chamar(o) { return pedir(JSON.stringify(o)).then(function (t) { return JSON.parse(t); }); }
  function falha(motivo) { return { ok: false, resultado: motivo }; }

  function emBase64(blob) {
    return new Promise(function (certo, erro) {
      if (blob.size > MAXIMO) return erro(new Error('passa de 20 MB'));
      var r = new FileReader();
      r.onload = function () { certo(String(r.result).split(',')[1] || ''); };
      r.onerror = function () { erro(new Error('não deu para ler o conteúdo')); };
      r.readAsDataURL(blob);
    });
  }

  function imprimir(t) {
    var o = typeof t === 'string' ? { dados: t } : (t instanceof Blob || t instanceof ArrayBuffer || ArrayBuffer.isView(t)) ? { dados: t } : t || {};
    var p = { t: 'imprimir', impressora: o.impressora, formato: o.formato, copias: o.copias, base64: o.base64 === true };
    var d = o.dados != null ? o.dados : o.texto, pronto;
    if (d == null && o.url) {
      // Baixado pela página: vai com o login dela.
      pronto = fetch(o.url, { credentials: 'include' }).then(function (r) { if (!r.ok) throw new Error('o endereço respondeu ' + r.status); return r.blob(); }).then(emBase64);
      p.base64 = true;
    } else if (d instanceof Blob || d instanceof ArrayBuffer || ArrayBuffer.isView(d)) {
      pronto = emBase64(d instanceof Blob ? d : new Blob([d]));
      p.base64 = true;
    } else pronto = Promise.resolve(d == null ? '' : String(d));
    return pronto.then(function (dados) { p.dados = dados; return chamar(p); }).catch(function (e) { return falha(String(e && e.message || e)); });
  }

  Object.defineProperty(window, 'HubWebImprimir', { value: Object.freeze({
    imprimir: imprimir,
    impressoras: function () { return chamar({ t: 'impressoras' }).then(function (r) { return r.impressoras || []; }); }
  }) });
})
