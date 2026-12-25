/*
 * Ponte entre a página e o app (HubWeb, Gecko). Roda isolado da página: pede ao app a configuração de detecção de usuário
 * do sistema aberto, entrega ao main.js (que roda na página, com os mesmos hooks do WebView) e repassa ao app o que ele
 * reportar. Só o login chega ao app; nunca a senha.
 * Na extensão vai junto com tempo, acessibilidade e copiar num arquivo só, isolado.js (gerarExtGecko, em build.gradle.kts).
 */
(function () {
  'use strict';
  var APP = 'hubweb';

  function enviar(msg) {
    try { return browser.runtime.sendNativeMessage(APP, msg); } catch (e) { return Promise.reject(e); }
  }

  // hubwebT0: quando o isolado.js começou; dá o tempo de início dos scripts sem uma mensagem a mais.
  var pedido = { t: 'cfg', href: location.href, topo: window === window.top };
  if (typeof hubwebT0 === 'number') pedido.inicioMs = performance.now() - hubwebT0;
  enviar(pedido).then(function (texto) {
    var r = JSON.parse(texto); // o app responde em texto
    try { if (r && r.semCopiar) hubwebCopiar(r.copia || null); } catch (e) {} // o mesmo hubweb_copiar.js do WebView
    if (r && r.inj && injetar(r.inj)) return; // a página vai recarregar com os valores gravados
    if (r && r.inj) acompanhar(r.inj);
    // O mesmo hubweb_tempo.js do WebView, que mede a lentidão da página.
    try {
      if (r && r.tempo) hubwebTempo(r.tempo, function (s) { enviar({ t: 'tempo', href: location.href, medida: s }).catch(function () {}); });
    } catch (e) { enviar({ t: 'falhaTempo', href: location.href, texto: String(e) }).catch(function () {}); }
    if (r && r.imp) imprimir();
    try { if (r && r.acess) acessibilidade(r.acess); } catch (e) {}
    if (r && r.cfgs && r.cfgs.length) window.postMessage({ __hw: 1, t: 'cfg', cfgs: r.cfgs }, '*');
  }).catch(function (e) { enviar({ t: 'falhaTempo', href: location.href, texto: String(e) }).catch(function () {}); });

  // O mesmo hubweb_acessibilidade.js do WebView.
  function acessibilidade(cfg) { hubwebAcess(); window.__hwAcess(cfg); }

  // O hubweb_imprimir.js roda na página e cria window.HubWebImprimir; daqui o pedido vai ao app, e a resposta volta para ela.
  function imprimir() {
    window.addEventListener('message', function (e) {
      var d = e.data;
      if (e.source !== window || !d || d.__hw !== 1 || d.t !== 'imprimir' || typeof d.pedido !== 'string') return;
      function devolver(r) { window.postMessage({ __hw: 1, t: 'imprimiu', n: d.n, r: r }, location.origin === 'null' ? '*' : location.origin); }
      enviar({ t: 'imprimir', href: location.href, pedido: d.pedido }).then(function (r) { devolver(typeof r === 'string' ? r : '{"ok":false,"resultado":"o app não respondeu"}'); },
        function () { devolver('{"ok":false,"resultado":"o app não respondeu"}'); });
    });
    window.postMessage({ __hw: 1, t: 'imp' }, '*');
  }

  function marcado(chave, marca) {
    try {
      if (sessionStorage.getItem(chave) === marca) return true;
      sessionStorage.setItem(chave, marca);
      return sessionStorage.getItem(chave) !== marca; // sem onde marcar, não grava: recarregaria sem parar
    } catch (e) { return true; }
  }

  // Grava o localStorage deste site e pede os cookies ao background; true = a página vai recarregar.
  function injetar(inj) {
    var recarregar = false;
    if (inj.chaves && !marcado('__hubweb_inj', inj.marca)) {
      inj.chaves.forEach(function (c) {
        try {
          var antes = localStorage.getItem(c[0]);
          if (antes === c[1] || (!c[2] && antes !== null)) return;
          localStorage.setItem(c[0], c[1]);
          recarregar = true;
        } catch (e) { enviar({ t: 'falha', href: location.href, texto: 'localStorage ' + c[0] + ': ' + e.message }).catch(function () {}); }
      });
    }
    if (inj.cookies) {
      window.stop();
      browser.runtime.sendMessage({ t: 'cookies', lista: inj.cookies, isolada: !!inj.isolada }).then(function (r) {
        (r && r.falhas || []).forEach(function (f) { enviar({ t: 'falha', href: location.href, texto: f }).catch(function () {}); });
        // Sessão separada: a extensão não alcança os cookies dela; a própria página grava (sem HttpOnly).
        (r && r.naPagina || []).forEach(function (c) {
          document.cookie = c.nome + '=' + c.valor + '; path=' + c.caminho + (c.dominio ? '; domain=' + c.dominio : '') + (c.seguro ? '; secure' : '') +
            (c.sameSite ? '; samesite=' + c.sameSite : '') + (c.segundos ? '; max-age=' + c.segundos : '');
        });
      }).catch(function () {}).then(function () { location.replace(r0(inj)); });
      return true;
    }
    if (recarregar) location.reload();
    return recarregar;
  }

  // A página pode já ter ido para o login: com os cookies gravados, volta ao endereço de abertura.
  function r0(inj) {
    try { if (new URL(inj.inicio).pathname === location.pathname && new URL(inj.inicio).host === location.host) return location.href; } catch (e) {}
    return inj.inicio;
  }

  // Este sistema é a origem de um valor de outro: avisa o app quando ele muda.
  function acompanhar(inj) {
    if (!inj.lerChaves && !inj.lerCookies) return;
    var antes = {};
    function avisar(tipo, nome, valor) {
      var k = tipo + '|' + nome;
      if (antes[k] === valor) return;
      antes[k] = valor;
      enviar({ t: 'valor', href: location.href, tipo: tipo, nome: nome, valor: valor }).catch(function () {});
    }
    function ver() {
      (inj.lerChaves || []).forEach(function (k) { try { avisar('chave', k, localStorage.getItem(k)); } catch (e) {} });
      if (inj.lerCookies) browser.runtime.sendMessage({ t: 'ler', url: location.href, nomes: inj.lerCookies }).then(function (r) {
        Object.keys(r || {}).forEach(function (n) { avisar('cookie', n, r[n]); });
      }).catch(function () {});
    }
    ver();
    setInterval(ver, 3000);
    window.addEventListener('pagehide', ver);
  }

  window.addEventListener('message', function (e) {
    var d = e.data;
    if (e.source !== window || !d || d.__hw !== 1 || d.t !== 'report') return;
    enviar({
      t: 'report',
      user: d.user == null ? '' : String(d.user),
      fonte: d.fonte == null ? '' : String(d.fonte),
      href: location.href,
      idx: Number(d.idx) || 0,
      novo: !!d.novo
    }).catch(function () {});
  });

  // Canal com o app: ele pede para gravar um texto no campo focado (leitor de código com acentos e símbolos).
  try {
    var porta = browser.runtime.connectNative(APP);
    porta.onMessage.addListener(function (m) {
      if (m && m.t === 'acess') { acessibilidade(m.cfg); return; }
      if (!m || m.t !== 'digitar' || typeof m.texto !== 'string') return;
      // Cada quadro (iframe) tem o seu relay e recebe a mensagem: só age o que tem o campo de texto focado.
      var e = document.activeElement;
      while (e && e.contentDocument && e.contentDocument.activeElement) e = e.contentDocument.activeElement;
      if (!e || !(e.tagName === 'INPUT' || e.tagName === 'TEXTAREA' || e.isContentEditable)) return;
      var ok = false;
      try { ok = document.execCommand('insertText', false, m.texto); } catch (x) {}
      if (ok) return;
      try {
        if (e.tagName === 'INPUT' || e.tagName === 'TEXTAREA') {
          var proto = e.tagName === 'INPUT' ? HTMLInputElement.prototype : HTMLTextAreaElement.prototype;
          Object.getOwnPropertyDescriptor(proto, 'value').set.call(e, (e.value || '') + m.texto);
          e.dispatchEvent(new Event('input', { bubbles: true }));
          e.dispatchEvent(new Event('change', { bubbles: true }));
        }
      } catch (x) {}
    });
  } catch (e) {}
})();
