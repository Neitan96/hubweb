/*
 * permitirCopiarColar (HubWeb). Bloqueia seleção, copiar, recortar, colar, arrastar e o menu de contexto; os campos de
 * texto continuam editáveis. O mesmo arquivo serve ao WebView e ao Gecko. No começo do carregamento a página ainda não tem
 * onde pôr o estilo: os bloqueios valem na hora, e o estilo entra depois.
 * __REGRA__ é null (bloqueia tudo) ou o que fica liberado: {copiar, colar, campos: [seletores]}; sem campos, a página toda.
 */
(function (regra) {
  if (window.__hwNoCopy) return;
  window.__hwNoCopy = true;
  regra = regra || {};
  var campos = regra.campos || [];
  var livre = '{-webkit-user-select:text!important;user-select:text!important}';
  var s = document.createElement('style');
  s.textContent = (regra.copiar && !campos.length ? '' :
    '*{-webkit-user-select:none!important;user-select:none!important;-webkit-touch-callout:none!important}') +
    'input,textarea,[contenteditable=true],[contenteditable=true] *,[contenteditable=""],[contenteditable=""] *' + livre +
    // Uma regra por seletor: um inválido não derruba os outros.
    (regra.copiar ? campos.map(function (c) { return c + livre + ':is(' + c + ') *' + livre; }).join('') : '');
  function por() {
    var r = document.head || document.documentElement;
    if (r && !s.isConnected) r.appendChild(s);
  }
  por();
  document.addEventListener('DOMContentLoaded', por);

  function dentro(n) {
    if (!campos.length) return true;
    if (n && n.nodeType !== 1) n = n.parentElement;
    return !!n && campos.some(function (c) { try { return !!n.closest(c); } catch (e) { return false; } });
  }
  // A seleção pode começar num lugar liberado e terminar fora dele.
  function selecao(n) {
    if (n && /^(INPUT|TEXTAREA)$/.test(n.tagName)) return true;
    var g = campos.length && window.getSelection ? window.getSelection() : null;
    return !g || !g.rangeCount || (dentro(g.anchorNode) && dentro(g.focusNode));
  }
  function pode(t, n) {
    if (t === 'paste') return !!regra.colar && dentro(n);
    if (t === 'copy' || t === 'cut') return !!regra.copiar && dentro(n) && selecao(n);
    return t === 'contextmenu' && !!(regra.copiar || regra.colar) && dentro(n);
  }
  ['copy', 'cut', 'paste', 'contextmenu', 'dragstart'].forEach(function (t) {
    document.addEventListener(t, function (e) { if (!pode(t, e.target)) { e.preventDefault(); e.stopPropagation(); } }, true);
  });
})(__REGRA__)
