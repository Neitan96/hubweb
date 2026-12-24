/*
 * Mede a lentidão da página (HubWeb, monitoramento.lentidao): carregamento, chamadas feitas por ela e travamentos. Só lê os
 * tempos que o navegador já registra: não altera a página nem as chamadas, e não vê conteúdo. O mesmo arquivo serve ao WebView e
 * ao Gecko: cfg são os limites, e enviar(texto) leva a medida ao app. Os endereços vão sem parâmetros.
 */
function (cfg, enviar) {
  'use strict';
  var P = window.performance;
  if (window.__hwTempo || !P || !P.getEntriesByType || !/^https?:$/.test(location.protocol)) return;
  window.__hwTempo = true;
  var topo = false, arquivos = [], medida = false;
  var nasceuEscondida = document.hidden, escondeu = document.hidden ? 0 : null, saidas = []; // quando a página ficou fora da tela
  var n = 0, soma = 0, pior = 0, quantasLentas = 0, lentas = [], prazo = null;
  try { topo = window === window.top; } catch (e) {}

  function limpa(u) { return String(u).split(/[?#]/)[0].slice(0, 200); }
  function mandar(o) { o.url = limpa(location.href); try { enviar(JSON.stringify(o)); } catch (e) {} }
  function ignorada(u) { u = String(u).toLowerCase(); return (cfg.ignorar || []).some(function (t) { return u.indexOf(t) >= 0; }); }

  // Ficou fora da tela nesse meio-tempo? Um instante não conta: a tela do sistema pisca ao ser montada.
  function fora(de, ate, minimo) {
    var l = escondeu === null ? saidas : saidas.concat([[escondeu, P.now(), nasceuEscondida]]);
    return l.some(function (s) { return s[1] - s[0] >= (s[2] ? 5000 : minimo) && s[0] < ate && s[1] > de; });
  }

  // ---- chamadas da página (fetch e XHR), e os arquivos que ela carrega
  function recurso(e) {
    var fim = e.responseEnd || e.startTime + e.duration;
    if (!medida && arquivos.length < 3000) arquivos.push([e.startTime, fim]);
    if ((e.initiatorType !== 'fetch' && e.initiatorType !== 'xmlhttprequest') || !(e.duration > 0) || ignorada(e.name)) return;
    if (fora(e.startTime, fim, 1000)) return; // o app saiu da tela no meio: o tempo não é da rede
    n++; soma += e.duration; pior = Math.max(pior, e.duration);
    var lenta = cfg.chamadaMs > 0 && e.duration >= cfg.chamadaMs;
    if (lenta) {
      quantasLentas++;
      var l = { url: limpa(e.name), totalMs: e.duration };
      // Outro servidor só mostra as etapas se mandar Timing-Allow-Origin.
      if (e.requestStart > 0 && e.responseStart > 0) {
        l.servidorMs = e.responseStart - e.requestStart;
        l.redeMs = Math.max(0, e.duration - l.servidorMs);
      }
      if (lentas.length < 5) lentas.push(l);
    }
    if (lenta) { clearTimeout(prazo); prazo = setTimeout(chamadas, 1000); } else if (!prazo) prazo = setTimeout(chamadas, 15000);
  }
  function chamadas() {
    clearTimeout(prazo); prazo = null;
    if (!n) return;
    mandar({ t: 'chamadas', n: n, somaMs: soma, piorMs: pior, quantasLentas: quantasLentas, lentas: lentas });
    n = soma = pior = quantasLentas = 0; lentas = [];
  }

  // ---- carregamento
  // Quando a página apareceu e já podia ser usada: o documento pronto e o maior conteúdo na tela. Não espera o "load", que só
  // vem com o último arquivo: um anúncio ou contador preso o atrasa muito depois de a página estar em uso. 0 = ainda não.
  var maior = 0;
  function pronta(e) {
    if (!(e.domContentLoadedEventEnd > 0)) return 0;
    var pintou = maior;
    if (!pintou) P.getEntriesByType('paint').forEach(function (p) { if (p.name === 'first-contentful-paint') pintou = p.startTime; });
    if (!pintou && !(e.loadEventEnd > 0)) return 0;
    var t = Math.max(e.domContentLoadedEventEnd, pintou);
    return e.loadEventEnd > 0 ? Math.min(t, e.loadEventEnd) : t;
  }
  function pagina() {
    if (medida) return;
    medida = true;
    var e = P.getEntriesByType('navigation')[0];
    if (!e) return;
    var usavel = pronta(e), fim = usavel || P.now();
    if (fora(0, fim, 1000)) return;
    var veio = e.responseEnd > 0 ? Math.min(e.responseEnd, fim) : fim;
    var servidor = e.requestStart > 0 && e.responseStart > 0 ? e.responseStart - e.requestStart : 0;
    // Tempo com algum arquivo a caminho depois do documento; o que sobra é o aparelho montando a página.
    var ate = veio, espera = 0;
    arquivos.sort(function (a, b) { return a[0] - b[0]; }).forEach(function (a) {
      var de = Math.max(a[0], ate), x = Math.min(a[1], fim);
      if (x > de) { espera += x - de; ate = x; }
    });
    arquivos = [];
    mandar({
      t: 'pagina', terminou: usavel > 0, quadro: !topo, totalMs: fim, completaMs: e.loadEventEnd > 0 ? e.loadEventEnd : null, servidorMs: servidor, redeMs: Math.max(0, veio - servidor),
      arquivosMs: espera, telaMs: Math.max(0, fim - veio - espera)
    });
  }
  function carregou() { setTimeout(pagina, 500); } // meio segundo para o navegador fechar as contas
  function montou() { setTimeout(function () { var e = P.getEntriesByType('navigation')[0]; if (e && pronta(e)) pagina(); }, 10000); } // o "load" não veio

  // ---- travamentos
  function travou(ms) { if (!document.hidden) mandar({ t: 'travou', ms: ms }); }
  function observar(tipo, f) {
    try {
      var tipos = PerformanceObserver.supportedEntryTypes;
      if (tipos && tipos.indexOf(tipo) < 0) return false;
      new PerformanceObserver(function (l) { l.getEntries().forEach(f); }).observe({ type: tipo, buffered: true });
      return true;
    } catch (e) { return false; }
  }

  observar('largest-contentful-paint', function (e) { maior = e.startTime; });
  if (!observar('resource', recurso)) {
    var lidos = 0; // navegador antigo: lê a lista de tempos em tempos
    setInterval(function () { var l = P.getEntriesByType('resource'); if (l.length < lidos) lidos = 0; l.slice(lidos).forEach(recurso); lidos = l.length; }, 400);
  }
  if (topo && cfg.travaMs > 0 && !observar('longtask', function (e) { if (e.duration >= cfg.travaMs) travou(e.duration); })) {
    var antes = P.now(); // sem esse registro (Gecko): se o relógio da página pulou, ela ficou parada
    setInterval(function () {
      var agora = P.now(), parado = agora - antes - 500, visivel = !fora(antes, agora, 0);
      antes = agora;
      if (parado >= cfg.travaMs && visivel) travou(parado);
    }, 500);
  }
  document.addEventListener('visibilitychange', function () {
    if (document.hidden) {
      if (escondeu !== null) return;
      saiu(); // antes de marcar a saída: até aqui o tempo vale
      escondeu = P.now();
    } else if (escondeu !== null) {
      saidas.push([escondeu, P.now(), nasceuEscondida]);
      if (saidas.length > 50) saidas.shift();
      escondeu = null; nasceuEscondida = false;
    }
  });
  // O usuário voltou ao hub ou trocou de página: fecha a conta agora. Sem ter aparecido, só conta se já passou do limite.
  function saiu() {
    var e = P.getEntriesByType('navigation')[0];
    if ((e && pronta(e)) || (cfg.paginaMs > 0 && P.now() >= cfg.paginaMs)) pagina();
    chamadas();
  }
  window.addEventListener('pagehide', saiu);
  if (topo) mandar({ t: 'inicio' });
  if (document.readyState === 'complete') carregou(); else window.addEventListener('load', carregou);
  if (document.readyState !== 'loading') montou(); else document.addEventListener('DOMContentLoaded', montou);
  setTimeout(pagina, 60000);
}
