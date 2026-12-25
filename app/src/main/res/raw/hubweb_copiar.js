/*
 * permitirCopiarColar: false (HubWeb). Bloqueia seleção, copiar, recortar, colar, arrastar e o menu de contexto; os campos de
 * texto continuam editáveis. O mesmo arquivo serve ao WebView e ao Gecko. No começo do carregamento a página ainda não tem
 * onde pôr o estilo: os bloqueios valem na hora, e o estilo entra depois.
 */
(function () {
  if (window.__hwNoCopy) return;
  window.__hwNoCopy = true;
  var livre = '-webkit-user-select:text!important;user-select:text!important}';
  var s = document.createElement('style');
  s.textContent = '*{-webkit-user-select:none!important;user-select:none!important;-webkit-touch-callout:none!important}' +
    'input,textarea,[contenteditable=true],[contenteditable=true] *,[contenteditable=""],[contenteditable=""] *{' + livre;
  function por() {
    var r = document.head || document.documentElement;
    if (r && !s.isConnected) r.appendChild(s);
  }
  por();
  document.addEventListener('DOMContentLoaded', por);
  ['copy', 'cut', 'paste', 'contextmenu', 'dragstart'].forEach(function (t) {
    document.addEventListener(t, function (e) { e.preventDefault(); e.stopPropagation(); }, true);
  });
})()
