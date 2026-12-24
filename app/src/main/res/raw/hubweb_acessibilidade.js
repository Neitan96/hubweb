/*
 * Acessibilidade de um sistema (HubWeb): alto contraste e alvos de toque maiores. A escala do texto é do navegador.
 * Roda em todos os quadros; o app só fala com o principal, que repassa aos de dentro. `window.__hwAcess({contraste, alvo})`
 * liga, muda e desliga. O contraste escolhe preto ou branco para cada texto conforme o fundo dele, sem mexer nos fundos:
 * pintar tudo de branco cobriria a página com as camadas transparentes que muitos sistemas usam.
 */
(function () {
  'use strict';
  if (window.__hwAcess) return;
  var MARCA = 'data-hwac', cfg = { contraste: false, alvo: 0 }, folha = null, vigia = null, espera = 0;

  function css() {
    var t = '';
    if (cfg.contraste) {
      t += '[' + MARCA + '="p"]{color:#000!important;-webkit-text-fill-color:#000!important;text-shadow:none!important}' +
        '[' + MARCA + '="b"]{color:#fff!important;-webkit-text-fill-color:#fff!important;text-shadow:none!important}' +
        '[' + MARCA + ']{opacity:1!important}' +
        'input:not([type=hidden]),select,textarea{border:2px solid currentColor!important}' +
        '::placeholder{color:inherit!important;opacity:.8!important}' +
        ':focus{outline:3px solid #ffb300!important;outline-offset:1px!important}a[href]{text-decoration:underline!important}';
    }
    if (cfg.alvo > 0) {
      // Uma página feita para tela grande aparece encolhida: o mesmo dedo pega mais pontos dela.
      var larga = Math.max(1, Math.min(4, (window.innerWidth || 1) / Math.max(1, Math.min(screen.width, window.outerWidth || screen.width))));
      var n = Math.round(cfg.alvo * (window === window.top ? larga : 1));
      t += 'button,select,summary,[role=button],[role=tab],[role=menuitem],input:not([type=hidden]):not([type=checkbox]):not([type=radio]):not([type=range]){min-height:' + n + 'px!important}' +
        'button,[role=button]{min-width:' + n + 'px!important}' +
        'input[type=checkbox],input[type=radio]{min-width:' + Math.round(n * 0.6) + 'px!important;min-height:' + Math.round(n * 0.6) + 'px!important}' +
        // Num link no meio do texto, o espaço a mais aumenta a área de toque sem empurrar as linhas.
        'a[href]{padding-top:' + Math.round(n / 5) + 'px!important;padding-bottom:' + Math.round(n / 5) + 'px!important}';
    }
    return t;
  }

  function cor(t) {
    var m = /^rgba?\(([\d.]+)[, ]+([\d.]+)[, ]+([\d.]+)(?:[,/ ]+([\d.]+)(%?))?/.exec(t || '');
    if (!m) return null;
    return [+m[1], +m[2], +m[3], m[4] === undefined ? 1 : m[5] ? m[4] / 100 : +m[4]];
  }
  function luz(c) {
    var v = [c[0], c[1], c[2]].map(function (x) { x /= 255; return x <= 0.03928 ? x / 12.92 : Math.pow((x + 0.055) / 1.055, 2.4); });
    return 0.2126 * v[0] + 0.7152 * v[1] + 0.0722 * v[2];
  }

  /** O fundo atrás do elemento: a cor, ou null quando há uma imagem (aí a cor do texto fica como está). */
  function fundo(e, vistos) {
    var pilha = [], c = null;
    for (var x = e; x; x = x.parentElement || (x.getRootNode && x.getRootNode().host) || null) {
      if (vistos.has(x)) { c = vistos.get(x); break; }
      var s = getComputedStyle(x), k = cor(s.backgroundColor);
      if (/url\(/.test(s.backgroundImage)) { c = null; vistos.set(x, null); break; }
      pilha.push([x, k]);
      if (k && k[3] >= 0.99) { c = k; vistos.set(x, k); break; }
      if (!x.parentElement && !(x.getRootNode && x.getRootNode().host)) c = [255, 255, 255, 1];
    }
    for (var i = pilha.length - 1; i >= 0; i--) {
      var f = pilha[i][1];
      if (c && f && f[3] > 0 && f[3] < 0.99) c = [0, 1, 2].map(function (j) { return f[j] * f[3] + c[j] * (1 - f[3]); }).concat(1);
      vistos.set(pilha[i][0], c);
    }
    return c;
  }

  function temTexto(e) {
    if (/^(INPUT|TEXTAREA|SELECT|OPTION)$/.test(e.tagName)) return true;
    for (var n = e.firstChild; n; n = n.nextSibling) if (n.nodeType === 3 && /\S/.test(n.nodeValue)) return true;
    return false;
  }

  function pintar() {
    espera = 0;
    if (!cfg.contraste || !document.body) return;
    var vistos = new Map(), lista = document.body.getElementsByTagName('*'), mudar = [];
    for (var i = 0; i < lista.length && i < 6000; i++) {
      var e = lista[i];
      if (e.namespaceURI !== 'http://www.w3.org/1999/xhtml' || /^(SCRIPT|STYLE|IFRAME|CANVAS|VIDEO|IMG)$/.test(e.tagName) || !temTexto(e)) continue;
      var f = fundo(e, vistos), v = f ? (luz(f) > 0.179 ? 'p' : 'b') : null;
      if (e.getAttribute(MARCA) !== v) mudar.push([e, v]);
    }
    // Lê tudo antes e escreve depois: intercalado, a página recalcularia o desenho a cada elemento.
    mudar.forEach(function (m) { if (m[1]) m[0].setAttribute(MARCA, m[1]); else m[0].removeAttribute(MARCA); });
  }
  function agendar() { if (!espera) espera = setTimeout(pintar, 300); }

  function aplicar() {
    if (!document.documentElement) return;
    var t = css();
    if (!t) { if (folha) folha.remove(); folha = null; } else {
      if (!folha) { folha = document.createElement('style'); folha.setAttribute('data-hubweb', 'acessibilidade'); }
      if (folha.textContent !== t) folha.textContent = t;
      if (!folha.isConnected) (document.head || document.documentElement).appendChild(folha);
    }
    if (cfg.contraste && !vigia) {
      vigia = new MutationObserver(agendar);
      vigia.observe(document.documentElement, { childList: true, subtree: true, attributes: true, attributeFilter: ['class', 'style', 'disabled'] });
      addEventListener('load', agendar);
      document.addEventListener('transitionend', agendar, true);
    }
    if (!cfg.contraste && vigia) { vigia.disconnect(); vigia = null; removeEventListener('load', agendar); document.removeEventListener('transitionend', agendar, true); }
    agendar();
  }

  function repassar(alvo) { try { alvo.postMessage({ __hwAcess: cfg }, '*'); } catch (e) {} }

  window.__hwAcess = function (c) {
    cfg = { contraste: !!(c && c.contraste), alvo: Math.max(0, Math.min(96, Number(c && c.alvo) || 0)) };
    if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', aplicar, { once: true });
    aplicar();
    for (var i = 0; i < window.frames.length; i++) repassar(window.frames[i]);
  };

  // Um quadro que carrega depois pergunta ao de fora; só muda a aparência, então não importa quem mais escute.
  addEventListener('message', function (e) {
    var d = e.data;
    if (!d || typeof d !== 'object' || !('__hwAcess' in d)) return;
    if (d.__hwAcess === '?') { if (e.source && e.source !== window) repassar(e.source); return; }
    if (window !== window.top && e.source === window.parent) window.__hwAcess(d.__hwAcess);
  });
  if (window !== window.top) try { window.parent.postMessage({ __hwAcess: '?' }, '*'); } catch (e) {}
})()
