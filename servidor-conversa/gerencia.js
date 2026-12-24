// Painel dos aparelhos: repassa os pedidos do navegador ao HubWeb de cada aparelho, pela conexão que ele abriu para o chat.
//
// O aviso do pedido vai pelo WebSocket, com um bilhete de uso único. O corpo (JSON, imagem, APK) e a resposta vão por HTTPS,
// em `aparelhos/canal/<bilhete>`, sem passar pelo WebSocket nem ficar guardados aqui.
'use strict';

const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const { Readable } = require('node:stream');
const { criarCobertura } = require('./cobertura.js');

const PERFIS = ['leitura', 'operador', 'administrador'];
const MAXIMO_APARELHOS = 2000;
const MAXIMO_USUARIOS = 50;
const MAXIMO_SESSOES = 200;
const MAXIMO_LOTES = 50;
const MAXIMO_JSON = 64 * 1024;
const MAXIMO_ENVIO = 400_000_000;
const MAXIMO_POR_APARELHO = 6;
const SESSAO_MS = 12 * 3_600_000;
const BLOQUEIO_MS = 5 * 60_000;
const LINHAS_AUDITORIA = 1000;
const BASE32 = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567';

const sha = (v) => crypto.createHash('sha256').update(String(v)).digest('hex');
const igual = (a, b) => crypto.timingSafeEqual(Buffer.from(sha(a)), Buffer.from(sha(b)));
const nivel = (p) => PERFIS.indexOf(p);
const menor = (a, b) => PERFIS[Math.max(0, Math.min(nivel(a), nivel(b)))];
const texto = (v, n) => (typeof v === 'string' ? v.trim().slice(0, n) : '');

// ---------------------------------------------------------------- senha e código do autenticador

const scrypt = (senha, sal) => new Promise((certo, erro) => crypto.scrypt(senha, sal, 32, { N: 32768, r: 8, p: 1, maxmem: 64 * 1024 * 1024 }, (e, h) => (e ? erro(e) : certo(h))));

async function novaSenha(senha) {
  const sal = crypto.randomBytes(16);
  return sal.toString('hex') + '$' + (await scrypt(senha, sal)).toString('hex');
}

async function confereSenha(senha, guardada) {
  const [sal, hash] = guardada.split('$');
  return crypto.timingSafeEqual(await scrypt(senha, Buffer.from(sal, 'hex')), Buffer.from(hash, 'hex'));
}

function codigoDe(segredo, passo) {
  let bits = '';
  for (const c of segredo) bits += BASE32.indexOf(c).toString(2).padStart(5, '0');
  const chave = Buffer.from(bits.match(/.{8}/g).map((b) => parseInt(b, 2)));
  const n = Buffer.alloc(8);
  n.writeBigUInt64BE(BigInt(passo));
  const h = crypto.createHmac('sha1', chave).update(n).digest();
  return String((h.readUInt32BE(h[19] & 15) & 0x7fffffff) % 1_000_000).padStart(6, '0');
}

/** O passo do código, ou null. Aceita 30 s de atraso ou adiantamento e nunca um passo já usado. */
function passoDoCodigo(segredo, codigo, usado = 0, agora = Date.now()) {
  const c = String(codigo || '').replace(/\s/g, '');
  const atual = Math.floor(agora / 30_000);
  for (const p of [atual, atual - 1, atual + 1]) if (p > usado && igual(c, codigoDe(segredo, p))) return p;
  return null;
}

// ----------------------------------------------------------------

function criarGerencia({ senhaAdmin, dados = null, enderecoDe, sessaoMinutos = 30, esperaMs = 45_000, mapaUrl = '', mapaCredito = '', coberturaDias = 90 }) {
  const cobertura = criarCobertura({ dados, dias: coberturaDias });
  const imagensDoMapa = mapaUrl ? ' ' + new URL(mapaUrl.replace(/[{}]/g, '')).origin : '';
  const aparelhos = new Map(); // id -> { nome, chave (sha256), chaveNova, aprovado, perfil, desde, visto, resumo }
  const usuarios = new Map(); // nome -> { senha, perfil, segredo, passo }
  let codigoAdmin = null; // { senha: sha256 da ADMIN_SENHA em que foi ligado, segredo, passo }
  let lotes = []; // comandos para vários: { id, em, quem, tipo, comando, ate, aparelhos: { id: { estado, resultado } } }
  let auditoria = [];
  const sessoes = new Map();
  const falhas = new Map();
  const vivos = new Map(); // id -> conexão aprovada
  const pedidos = new Map(); // bilhete -> pedido em andamento
  const arquivo = dados ? path.join(dados, 'aparelhos.json') : null;
  const registro = dados ? path.join(dados, 'auditoria.log') : null;
  let gravacao = null;
  let linhasNoArquivo = 0;

  if (arquivo && fs.existsSync(arquivo)) {
    // Sem os usuários e as aprovações, o painel abriria "vazio" e gravaria por cima: melhor não iniciar.
    const s = JSON.parse(fs.readFileSync(arquivo, 'utf8'));
    for (const [id, a] of s.aparelhos || []) aparelhos.set(id, a);
    for (const [n, u] of s.usuarios || []) usuarios.set(n, u);
    codigoAdmin = s.codigoAdmin || null;
    lotes = s.lotes || [];
    // O servidor parou no meio do envio: o id do comando se repete, e o aparelho não o executa duas vezes.
    for (const l of lotes) for (const r of Object.values(l.aparelhos)) if (r.estado === 'enviando') r.estado = l.comando ? 'aguardando' : 'falhou';
  }
  // Trocar a ADMIN_SENHA desliga o código do admin: é a saída para quem perdeu o autenticador.
  if (codigoAdmin && codigoAdmin.senha !== sha(senhaAdmin)) codigoAdmin = null;
  if (registro && fs.existsSync(registro)) {
    auditoria = fs.readFileSync(registro, 'utf8').split('\n').filter(Boolean).slice(-LINHAS_AUDITORIA);
    linhasNoArquivo = LINHAS_AUDITORIA;
  }

  function gravarJa() {
    clearTimeout(gravacao);
    gravacao = null;
    if (!arquivo) return;
    try {
      fs.mkdirSync(dados, { recursive: true });
      fs.writeFileSync(arquivo + '.tmp', JSON.stringify({ aparelhos: [...aparelhos], usuarios: [...usuarios], codigoAdmin, lotes }), { mode: 0o600 });
      fs.renameSync(arquivo + '.tmp', arquivo);
    } catch (e) {
      console.error('Não foi possível gravar: ' + e.message);
    }
  }
  function gravar() { if (arquivo && !gravacao) gravacao = setTimeout(gravarJa, 1000); }

  function anotar(quem, ip, oque) {
    const limpo = (s, n) => String(s).replace(/[\x00-\x1f]/g, ' ').slice(0, n);
    const linha = new Date().toISOString().slice(0, 19).replace('T', ' ') + ' UTC | ' + limpo(quem, 60) + ' | ' + limpo(ip, 60) + ' | ' + limpo(oque, 300);
    auditoria.push(linha);
    if (auditoria.length > LINHAS_AUDITORIA) auditoria.shift();
    if (!registro) return;
    try {
      if (++linhasNoArquivo > LINHAS_AUDITORIA * 3) {
        fs.writeFileSync(registro, auditoria.join('\n') + '\n', { mode: 0o600 });
        linhasNoArquivo = auditoria.length;
      } else fs.appendFileSync(registro, linha + '\n', { mode: 0o600 });
    } catch (e) {
      console.error('Não foi possível gravar a auditoria: ' + e.message);
    }
  }

  // ------------------------------------------------------------ aparelhos (WebSocket)

  const LIMITES = { modelo: 80, android: 40, versaoApp: 40, ip: 60, colaborador: 80, sistema: 80, grupo: 60, modo: 20, erro: 200 };
  function resumoDe(v) {
    const r = {};
    if (!v || typeof v !== 'object') return r;
    for (const [k, n] of Object.entries(LIMITES)) if (texto(v[k], n)) r[k] = texto(v[k], n);
    if (Number.isFinite(v.bateria)) r.bateria = Math.max(0, Math.min(100, Math.round(v.bateria)));
    if (v.carregando === true) r.carregando = true;
    return r;
  }

  /** O aparelho entrou no chat e aceita o painel ([g]). Devolve a situação dele: "aprovado", "pendente" ou "cheio". */
  function entrou(conexao, id, nome, g) {
    if (!g || typeof g !== 'object' || !/^[0-9a-f]{64}$/.test(g.chave || '')) return null;
    const chave = sha(g.chave);
    let a = aparelhos.get(id);
    if (!a) {
      if (aparelhos.size >= MAXIMO_APARELHOS) return 'cheio';
      a = { nome, chave, chaveNova: null, aprovado: false, perfil: 'leitura', desde: Date.now(), visto: 0, resumo: {} };
      aparelhos.set(id, a);
    }
    conexao.chaveGerencia = chave;
    gravar();
    if (a.chave !== chave) {
      // Mesmo id com outra chave: reinstalação ou alguém se passando por ele. Quem decide é o administrador.
      if (a.aprovado) {
        if (a.chaveNova?.chave !== chave) anotar('-', conexao.origem || '-', 'o aparelho ' + a.nome + ' se conectou com outra chave e espera aprovação');
        a.chaveNova = { chave, em: Date.now() };
        return 'pendente';
      }
      a.chave = chave;
    }
    a.nome = nome;
    a.perfil = PERFIS.includes(g.perfil) ? g.perfil : 'leitura';
    a.visto = Date.now();
    if (!a.aprovado) return 'pendente';
    if (a.chaveNova) a.chaveNova = null; // o verdadeiro voltou
    ligar(conexao, id);
    return 'aprovado';
  }

  function ligar(conexao, id) {
    conexao.gerenciaId = id;
    vivos.set(id, conexao);
    setTimeout(() => entregarFila(id), 500).unref(); // o aparelho recebe primeiro o "ok"
  }

  function resumo(conexao, o) {
    const a = conexao.gerenciaId && aparelhos.get(conexao.gerenciaId);
    if (!a) return;
    a.resumo = resumoDe(o.resumo);
    a.visto = Date.now();
    gravar();
  }

  /** Pontos onde o Wi-Fi falhou; sem a confirmação, o aparelho guarda e manda de novo. */
  function falhasDeWifi(conexao, o) {
    const id = conexao.gerenciaId;
    if (!id || !aparelhos.has(id) || !/^[0-9a-f-]{36}$/.test(o.lote || '')) return;
    if (cobertura.receber(id, o.pontos)) conexao.enviar({ tipo: 'coberturaRecebida', lote: o.lote });
  }

  function saiu(conexao) {
    const id = conexao.gerenciaId;
    if (!id || vivos.get(id) !== conexao) return;
    vivos.delete(id);
    const a = aparelhos.get(id);
    if (a) a.visto = Date.now();
    // O que já está sendo respondido vai por HTTPS e termina sozinho.
    for (const p of pedidos.values()) if (p.conexao === conexao && !p.tocado) p.fim({ status: 504, erro: 'O aparelho perdeu a conexão.' });
  }

  // ------------------------------------------------------------ repasse

  /**
   * Manda um pedido ao aparelho. [entrada] é o corpo (stream) ou null. [terminar] recebe uma vez `{ status, erro }` ou
   * `{ status, tipo, stream }`.
   */
  function pedir(id, { metodo, rota, consulta = '', quem, perfil, tamanho = 0 }, entrada, terminar) {
    const conexao = vivos.get(id);
    if (!conexao) return terminar({ status: 503, erro: 'O aparelho está sem conexão.' });
    if ([...pedidos.values()].filter((p) => p.conexao === conexao).length >= MAXIMO_POR_APARELHO) return terminar({ status: 429, erro: 'Há pedidos demais em andamento neste aparelho.' });
    const bilhete = crypto.randomBytes(32).toString('hex');
    let relogio;
    const p = {
      conexao, entrada, tamanho, tocado: false, lido: false,
      vivo() {
        clearTimeout(relogio);
        relogio = setTimeout(() => p.fim({ status: 504, erro: 'O aparelho não respondeu a tempo.' }), esperaMs);
        relogio.unref();
      },
      fim(r) {
        if (!pedidos.delete(bilhete)) return;
        clearTimeout(relogio);
        terminar(r);
      },
    };
    pedidos.set(bilhete, p);
    p.vivo();
    conexao.enviar({ tipo: 'gerencia', bilhete, metodo, rota, consulta, quem, perfil, tamanho });
    return p;
  }

  /** O aparelho busca o corpo (GET) e entrega a resposta (POST). */
  function canal(pedido, resposta, bilhete) {
    const p = pedidos.get(bilhete);
    const nada = (s) => { resposta.writeHead(s, { Connection: 'close' }); resposta.end(); };
    if (!p) return nada(404);
    if (pedido.method === 'GET') {
      if (!p.entrada || p.lido) return nada(404);
      p.lido = p.tocado = true;
      p.vivo();
      resposta.writeHead(200, { 'Content-Type': 'application/octet-stream', 'Content-Length': p.tamanho, 'Cache-Control': 'no-store' });
      p.entrada.on('data', p.vivo);
      p.entrada.on('close', () => { if (!p.entrada.readableEnded) resposta.destroy(); });
      return p.entrada.pipe(resposta);
    }
    if (pedido.method !== 'POST') return nada(405);
    p.tocado = true;
    const status = Number(pedido.headers['x-status']);
    pedido.on('end', () => nada(204));
    p.fim({
      status: Number.isInteger(status) && status >= 200 && status < 600 ? status : 502,
      // Só os tipos que o painel usa: um aparelho comprometido não põe uma página dele neste endereço.
      tipo: /^(image\/jpeg|application\/vnd\.android\.package-archive)/.exec(pedido.headers['content-type'] || '')?.[1] || 'application/json; charset=utf-8',
      tamanho: Number(pedido.headers['content-length']) || 0,
      stream: pedido,
    });
  }

  /** Um pedido nosso (não do navegador): devolve `{ status, corpo }`. */
  function pedirJson(id, dadosDoPedido, corpo) {
    const b = corpo === undefined ? Buffer.alloc(0) : Buffer.from(JSON.stringify(corpo));
    return new Promise((certo) => {
      pedir(id, { ...dadosDoPedido, tamanho: b.length }, Readable.from(b.length ? [b] : [], { objectMode: false }), (r) => {
        if (!r.stream) return certo({ status: r.status, corpo: { erro: r.erro } });
        lerJson(r.stream, 1024 * 1024).then((o) => certo({ status: r.status, corpo: o }), () => certo({ status: 502, corpo: { erro: 'O aparelho respondeu algo ilegível.' } }));
      });
    });
  }

  function lerJson(stream, maximo = MAXIMO_JSON) {
    return new Promise((certo, erro) => {
      const partes = [];
      let n = 0;
      stream.on('data', (d) => {
        n += d.length;
        if (n <= maximo) partes.push(d);
      });
      stream.on('error', erro);
      stream.on('close', () => erro(recusa(400, 'O pedido chegou incompleto.')));
      stream.on('end', () => {
        if (n > maximo) return erro(recusa(413, 'Grande demais.'));
        try {
          const o = JSON.parse(Buffer.concat(partes).toString('utf8'));
          if (!o || typeof o !== 'object' || Array.isArray(o)) throw new Error();
          certo(o);
        } catch { erro(recusa(400, 'O corpo não é um JSON válido.')); }
      });
    });
  }

  // ------------------------------------------------------------ comandos para vários

  async function entregarFila(id) {
    for (const l of lotes) {
      const r = l.aparelhos[id];
      if (!r || r.estado !== 'aguardando' || !l.comando || !vivos.has(id)) continue;
      if (l.ate < Date.now()) { r.estado = 'vencido'; continue; }
      const a = aparelhos.get(id);
      if (nivel(a.perfil) < 1) { r.estado = 'falhou'; r.resultado = 'O aparelho só aceita leitura pelo servidor.'; continue; }
      r.estado = 'enviando';
      const x = await pedirJson(id, { metodo: 'POST', rota: 'comandos', quem: l.quem, perfil: l.perfil }, l.comando);
      const feito = x.corpo.resultados?.[0];
      if (x.status === 200 && feito) { r.estado = 'entregue'; anotarResultado(r, feito); }
      else if (x.status === 503 || x.status === 504 || x.status === 429) { r.estado = 'aguardando'; r.resultado = texto(x.corpo.erro, 200); }
      else { r.estado = 'falhou'; r.resultado = texto(x.corpo.erro, 200); }
    }
    arrumarLotes();
  }

  /** Um comando demorado (buscar a lista, tocar um áudio) responde duas vezes: `pendente` até a segunda. */
  function anotarResultado(r, feito) {
    r.resultado = texto(feito.resultado, 900) || texto(feito.estado, 60);
    if (feito.estado === 'aguardando') r.pendente = true; else delete r.pendente;
  }

  const acompanhados = new Map(); // lote -> quando perguntou pela última vez
  /** Pergunta aos aparelhos como terminou o que ficou pendente; no máximo a cada 3 s por comando, e só no primeiro dia. */
  async function acompanhar(l) {
    if (Date.now() - l.em > 86_400_000 || Date.now() - (acompanhados.get(l.id) || 0) < 3_000) return;
    const falta = Object.entries(l.aparelhos).filter(([id, r]) => r.pendente && vivos.has(id));
    if (!falta.length) return;
    acompanhados.set(l.id, Date.now());
    if (acompanhados.size > MAXIMO_LOTES) acompanhados.delete(acompanhados.keys().next().value);
    await Promise.all(falta.map(async ([id, r]) => {
      const x = await pedirJson(id, { metodo: 'GET', rota: 'comandos/' + l.id, quem: l.quem, perfil: 'leitura' });
      if (x.status === 200 && x.corpo.comando) anotarResultado(r, x.corpo.comando);
    }));
    gravar();
  }

  const verLote = (l) => ({ id: l.id, em: l.em, quem: l.quem, tipo: l.tipo, aparelhos: Object.entries(l.aparelhos).map(([id, r]) => ({ id, nome: aparelhos.get(id)?.nome || id, ...r })) });
  function cancelarLote(l) {
    Object.values(l.aparelhos).forEach((r) => { if (r.estado === 'aguardando') r.estado = 'cancelado'; });
    arrumarLotes();
  }

  function arrumarLotes() {
    for (const l of lotes) {
      const v = Object.values(l.aparelhos);
      if (l.ate < Date.now()) v.forEach((r) => { if (r.estado === 'aguardando') r.estado = 'vencido'; });
      // Acabou: o conteúdo do comando (que pode ter um texto digitado) não fica guardado.
      if (l.comando && !v.some((r) => r.estado === 'aguardando' || r.estado === 'enviando')) l.comando = null;
    }
    gravar();
  }

  function novoLote(s, o) {
    const ids = Array.isArray(o.aparelhos) ? [...new Set(o.aparelhos)].filter((id) => aparelhos.get(id)?.aprovado) : [];
    const c = o.comando;
    if (!ids.length) throw recusa(400, 'Escolha pelo menos um aparelho aprovado.');
    if (!c || typeof c !== 'object' || !texto(c.tipo, 40)) throw recusa(400, 'Informe o comando.');
    const horas = Math.max(0, Math.min(168, Number(o.esperarHoras) || 0));
    const id = 'lote-' + crypto.randomUUID();
    const l = { id, em: Date.now(), quem: s.usuario, perfil: s.perfil, tipo: texto(c.tipo, 40), comando: { ...c, id }, ate: Date.now() + Math.max(horas * 3_600_000, 60_000), aparelhos: {} };
    for (const k of ids) l.aparelhos[k] = vivos.has(k) || horas ? { estado: 'aguardando' } : { estado: 'falhou', resultado: 'Sem conexão.' };
    lotes.push(l);
    while (lotes.length > MAXIMO_LOTES) lotes.shift();
    ids.filter((k) => vivos.has(k)).forEach((k) => entregarFila(k));
    arrumarLotes();
    return l;
  }

  // ------------------------------------------------------------ acesso

  class Recusa extends Error { constructor(status, motivo) { super(motivo); this.status = status; } }
  const recusa = (status, motivo) => new Recusa(status, motivo);

  function bloqueado(chave) {
    const f = falhas.get(chave);
    return !!f && f.ate > Date.now();
  }
  function errou(chave, limite) {
    if (falhas.size > 10_000) for (const [k, v] of falhas) if (v.ate < Date.now()) falhas.delete(k);
    const f = falhas.get(chave) || { n: 0, ate: 0 };
    falhas.set(chave, ++f.n >= limite ? { n: 0, ate: Date.now() + BLOQUEIO_MS } : f);
  }

  const contaDe = (nome) => (nome === 'admin' ? { senhaClara: senhaAdmin, perfil: 'administrador', codigo: codigoAdmin } : usuarios.has(nome) ? { ...usuarios.get(nome), codigo: usuarios.get(nome).segredo ? usuarios.get(nome) : null } : null);
  const SENHA_FALSA = crypto.randomBytes(16).toString('hex') + '$' + crypto.randomBytes(32).toString('hex');

  async function senhaCerta(conta, senha) {
    // Conta que não existe gasta o mesmo tempo, para a demora não a denunciar.
    const hash = await confereSenha(String(senha || ''), conta?.senha || SENHA_FALSA);
    return !!conta && (conta.senhaClara ? igual(senha || '', conta.senhaClara) : hash);
  }

  async function entrar(o, ip) {
    const nome = texto(o.usuario, 60).toLowerCase();
    const porIp = 'ip ' + ip;
    const porConta = 'conta ' + nome;
    if (bloqueado(porIp) || bloqueado(porConta)) throw recusa(429, 'Muitas tentativas. Espere alguns minutos.');
    const conta = contaDe(nome);
    const certa = await senhaCerta(conta, o.senha);
    if (certa && conta.codigo && !texto(o.codigo, 12)) return { pedeCodigo: true };
    const passo = certa && conta.codigo ? passoDoCodigo(conta.codigo.segredo, o.codigo, conta.codigo.passo) : 0;
    if (!certa || passo === null) {
      errou(porIp, 10);
      errou(porConta, 30);
      anotar(nome || '?', ip, 'entrada recusada');
      throw recusa(401, certa ? 'Código incorreto ou já usado.' : 'Usuário ou senha incorretos.');
    }
    if (conta.codigo) { conta.codigo.passo = passo; guardarPasso(nome, passo); }
    falhas.delete(porIp);
    const t = Date.now();
    for (const [k, s] of sessoes) if (s.ate < t || t - s.visto > sessaoMinutos * 60_000) sessoes.delete(k);
    if (sessoes.size >= MAXIMO_SESSOES) sessoes.delete(sessoes.keys().next().value);
    const id = crypto.randomBytes(32).toString('hex');
    sessoes.set(id, { usuario: nome, perfil: conta.perfil, visto: t, ate: t + SESSAO_MS });
    anotar(nome, ip, 'entrou (' + conta.perfil + ')');
    return { sessao: id, usuario: nome, perfil: conta.perfil };
  }

  function guardarPasso(nome, passo) {
    if (nome === 'admin') codigoAdmin.passo = passo; else usuarios.get(nome).passo = passo;
    gravarJa(); // um código gasto não pode voltar a valer depois de reiniciar
  }

  function sessaoDe(pedido) {
    const id = pedido.headers['x-sessao'];
    const s = sessoes.get(id);
    const t = Date.now();
    if (!s || s.ate < t || t - s.visto > sessaoMinutos * 60_000) { sessoes.delete(id); return null; }
    s.visto = t;
    return { ...s, id };
  }

  /** Quem perdeu o acesso não deixa comandos na fila. */
  function cancelarDe(nome) {
    for (const l of lotes) if (l.quem === nome) Object.values(l.aparelhos).forEach((r) => { if (r.estado === 'aguardando') r.estado = 'cancelado'; });
    arrumarLotes();
  }

  const derrubar = (nome, menos) => { for (const [k, s] of sessoes) if (s.usuario === nome && k !== menos) sessoes.delete(k); };

  // ------------------------------------------------------------ rotas

  function responder(resposta, status, o) {
    if (resposta.headersSent) return resposta.destroy();
    resposta.writeHead(status, { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store', 'X-Content-Type-Options': 'nosniff', 'Referrer-Policy': 'no-referrer' });
    resposta.end(JSON.stringify(o));
  }

  const paginas = Object.fromEntries(['aparelhos.html', 'gerencia.html'].map((n) => [n, fs.readFileSync(path.join(__dirname, n), 'utf8')]));
  // Os tipos de comando moram só na página do aparelho.
  paginas['aparelhos.html'] = paginas['aparelhos.html'].replace('/*COMANDOS*/', () => paginas['gerencia.html'].match(/^ {2}var (NOMES|EXTRAS|ROTULOS|ESCOLHAS|CONFIRMA|SO_ADMIN) = .*$/gm).join('\n').trim());
  function pagina(resposta, nome) {
    const nonce = crypto.randomBytes(16).toString('hex');
    resposta.writeHead(200, {
      'Content-Type': 'text/html; charset=utf-8', 'Cache-Control': 'no-store', 'X-Content-Type-Options': 'nosniff', 'X-Frame-Options': 'DENY', 'Referrer-Policy': 'no-referrer',
      'Content-Security-Policy': "default-src 'none'; script-src 'nonce-" + nonce + "'; style-src 'unsafe-inline'; img-src 'self' data: blob:" + (nome === 'aparelhos.html' ? imagensDoMapa : '') + "; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'",
    });
    resposta.end(paginas[nome].replace('__NONCE__', nonce));
  }

  const publico = (id, a) => ({
    id, nome: a.nome, online: vivos.has(id), aprovado: a.aprovado, chaveMudou: a.chaveNova ? a.chaveNova.em : null, perfil: a.perfil, desde: a.desde, visto: vivos.has(id) ? Date.now() : a.visto, resumo: a.resumo,
  });

  async function apiDoServidor(pedido, resposta, rota, ip) {
    const chamada = pedido.method + ' ' + rota;
    const certo = (o = {}) => responder(resposta, 200, { ok: true, ...o });
    if (chamada === 'POST entrar') return certo(await entrar(await lerJson(pedido), ip));
    const s = sessaoDe(pedido);
    if (!s) throw recusa(401, 'Entre no painel.');
    const admin = () => { if (s.perfil !== 'administrador') throw recusa(403, 'Só um administrador pode fazer isso.'); };
    const nome = decodificar(rota.split('/').slice(1).join('/')).toLowerCase();

    if (chamada === 'POST sair') { sessoes.delete(s.id); return certo(); }
    if (chamada === 'GET eu') return certo({ usuario: s.usuario, perfil: s.perfil, codigo: !!contaDe(s.usuario)?.codigo });
    if (chamada === 'GET lista') return certo({ aparelhos: [...aparelhos].map(([id, a]) => publico(id, a)) });
    if (chamada === 'GET lotes') {
      arrumarLotes();
      lotes.slice(-10).forEach((l) => acompanhar(l).catch(() => {})); // o resultado sai na próxima leitura
      return certo({ lotes: [...lotes].reverse().map(verLote) });
    }
    if (chamada === 'POST lotes') {
      if (nivel(s.perfil) < 1) throw recusa(403, 'Seu perfil (' + s.perfil + ') não permite isso.');
      const l = novoLote(s, await lerJson(pedido));
      anotar(s.usuario, ip, 'comando ' + l.tipo + ' para ' + Object.keys(l.aparelhos).length + ' aparelho(s)');
      return certo({ id: l.id });
    }
    if (pedido.method === 'DELETE' && rota.startsWith('lotes/')) {
      const l = lotes.find((x) => x.id === nome);
      if (!l) throw recusa(404, 'Comando não encontrado.');
      if (l.quem !== s.usuario) admin();
      anotar(s.usuario, ip, 'cancelou o comando ' + l.tipo);
      cancelarLote(l);
      return certo();
    }

    if (pedido.method === 'GET' && rota.startsWith('cobertura/')) {
      // Mostra por onde os aparelhos andaram: o mesmo perfil que pode localizá-los.
      if (nivel(s.perfil) < 1) throw recusa(403, 'Seu perfil (' + s.perfil + ') não permite isso.');
      const pontos = cobertura.listar(Math.max(1, Math.min(400, Number(nome) || 7)));
      anotar(s.usuario, ip, 'viu o mapa de cobertura');
      return certo({ pontos, nomes: Object.fromEntries([...new Set(pontos.map((p) => p.aparelho))].map((id) => [id, aparelhos.get(id)?.nome || id])), mapa: mapaUrl, credito: mapaCredito });
    }

    // ---------------- a própria conta
    if (chamada === 'POST senha') {
      const o = await lerJson(pedido);
      if (s.usuario === 'admin') throw recusa(409, 'A senha do admin fica no servidor (ADMIN_SENHA).');
      await confirmarSenha(s, o.atual, ip);
      usuarios.get(s.usuario).senha = await novaSenha(senhaBoa(o.nova));
      derrubar(s.usuario, s.id);
      anotar(s.usuario, ip, 'trocou a própria senha');
      gravarJa();
      return certo();
    }
    if (chamada === 'POST codigo/novo') {
      const b = crypto.randomBytes(20);
      const segredo = [...b].map((x) => x.toString(2).padStart(8, '0')).join('').match(/.{5}/g).map((x) => BASE32[parseInt(x, 2)]).join('');
      sessoes.get(s.id).segredo = segredo;
      return certo({ segredo, endereco: 'otpauth://totp/HubWeb:' + encodeURIComponent(s.usuario) + '?secret=' + segredo + '&issuer=HubWeb' });
    }
    if (chamada === 'POST codigo/ligar') {
      const o = await lerJson(pedido);
      await confirmarSenha(s, o.senha, ip);
      const segredo = sessoes.get(s.id)?.segredo;
      const passo = segredo && passoDoCodigo(segredo, o.codigo);
      if (!passo) throw recusa(422, 'O código não confere. Veja se a hora do celular está certa.');
      if (s.usuario === 'admin') codigoAdmin = { senha: sha(senhaAdmin), segredo, passo };
      else Object.assign(usuarios.get(s.usuario), { segredo, passo });
      derrubar(s.usuario, s.id);
      anotar(s.usuario, ip, 'ligou o código do autenticador');
      gravarJa();
      return certo();
    }
    if (chamada === 'POST codigo/desligar') {
      await confirmarSenha(s, (await lerJson(pedido)).senha, ip);
      if (s.usuario === 'admin') codigoAdmin = null; else Object.assign(usuarios.get(s.usuario), { segredo: null, passo: 0 });
      anotar(s.usuario, ip, 'desligou o código do autenticador');
      gravarJa();
      return certo();
    }

    // ---------------- administrador
    admin();
    if (chamada === 'DELETE cobertura') {
      anotar(s.usuario, ip, 'apagou ' + cobertura.apagarTudo() + ' ponto(s) de cobertura');
      return certo();
    }
    if (chamada === 'POST aprovar') {
      const ids = (await lerJson(pedido)).aparelhos;
      let n = 0;
      for (const id of Array.isArray(ids) ? ids : []) {
        const a = aparelhos.get(id);
        if (!a || (a.aprovado && !a.chaveNova)) continue;
        if (a.chaveNova) { a.chave = a.chaveNova.chave; a.chaveNova = null; vivos.get(id)?.fechar(); }
        a.aprovado = true;
        n++;
        anotar(s.usuario, ip, 'aprovou o aparelho ' + a.nome);
        aoAprovar(id, a.chave);
      }
      gravarJa();
      return certo({ aprovados: n });
    }
    if (pedido.method === 'DELETE' && rota.startsWith('aparelhos/')) {
      const id = decodificar(rota.slice('aparelhos/'.length));
      const a = aparelhos.get(id);
      if (!a) throw recusa(404, 'Aparelho não encontrado.');
      aparelhos.delete(id);
      const c = vivos.get(id);
      vivos.delete(id);
      if (c) { c.gerenciaId = null; c.enviar({ tipo: 'gerenciaEstado', estado: 'pendente' }); }
      for (const l of lotes) delete l.aparelhos[id];
      cobertura.apagarDe(id);
      anotar(s.usuario, ip, 'removeu o aparelho ' + a.nome);
      gravarJa();
      return certo();
    }
    if (chamada === 'GET usuarios') return certo({ usuarios: [{ usuario: 'admin', perfil: 'administrador', codigo: !!codigoAdmin, fixo: true }, ...[...usuarios].map(([n, u]) => ({ usuario: n, perfil: u.perfil, codigo: !!u.segredo }))] });
    if (pedido.method === 'PUT' && rota.startsWith('usuarios/')) {
      const o = await lerJson(pedido);
      if (!/^[a-z0-9._@-]{2,60}$/.test(nome) || nome === 'admin') throw recusa(400, 'Use de 2 a 60 letras, números, ponto, hífen, @ ou sublinhado ("admin" é fixo).');
      if (!PERFIS.includes(o.perfil)) throw recusa(400, 'Informe o perfil (leitura, operador ou administrador).');
      const antigo = usuarios.get(nome);
      if (!antigo && usuarios.size >= MAXIMO_USUARIOS) throw recusa(409, 'São no máximo ' + MAXIMO_USUARIOS + ' usuários.');
      const senha = o.senha || !antigo ? await novaSenha(senhaBoa(o.senha)) : antigo.senha;
      usuarios.set(nome, { ...(o.semCodigo || !antigo ? { segredo: null, passo: 0 } : antigo), senha, perfil: o.perfil });
      derrubar(nome, s.id);
      if (s.usuario === nome) sessoes.delete(s.id);
      if (antigo && nivel(o.perfil) < nivel(antigo.perfil)) cancelarDe(nome);
      anotar(s.usuario, ip, (antigo ? 'mudou' : 'criou') + ' o usuário ' + nome + ' (' + o.perfil + ')' + (o.senha && antigo ? ', senha nova' : '') + (o.semCodigo ? ', sem o código' : ''));
      gravarJa();
      return certo();
    }
    if (pedido.method === 'DELETE' && rota.startsWith('usuarios/')) {
      if (!usuarios.delete(nome)) throw recusa(404, 'Usuário não encontrado.');
      derrubar(nome);
      cancelarDe(nome);
      anotar(s.usuario, ip, 'apagou o usuário ' + nome);
      gravarJa();
      return certo();
    }
    if (chamada === 'GET auditoria') return certo({ linhas: auditoria.slice(-500).reverse() });
    throw recusa(404, 'Rota não encontrada.');
  }

  function senhaBoa(v) {
    if (typeof v !== 'string' || v.length < 10 || v.length > 200) throw recusa(400, 'A senha precisa de 10 caracteres ou mais.');
    return v;
  }

  async function confirmarSenha(s, senha, ip) {
    if (bloqueado('ip ' + ip)) throw recusa(429, 'Muitas tentativas. Espere alguns minutos.');
    if (await senhaCerta(contaDe(s.usuario), senha)) return;
    errou('ip ' + ip, 10);
    throw recusa(422, 'A senha atual não confere.');
  }

  function decodificar(v) { try { return decodeURIComponent(v); } catch { return ''; } }

  /** A API do aparelho [id], com a sessão do servidor no lugar da do aparelho. */
  function apiDoAparelho(pedido, resposta, id, rota, consulta, ip) {
    const s = sessaoDe(pedido);
    const chamada = pedido.method + ' ' + rota;
    const a = aparelhos.get(id);
    if (chamada === 'GET info') return responder(resposta, 200, { ok: true, externo: true, nome: s && a ? a.nome : '', pedeCodigo: false, javascript: false });
    if (!s) throw recusa(401, 'A sessão terminou. Entre de novo.');
    if (!a?.aprovado) throw recusa(404, 'Aparelho não encontrado ou não aprovado.');
    if (chamada === 'GET eu') return responder(resposta, 200, { ok: true, usuario: s.usuario, perfil: menor(s.perfil, a.perfil) });
    if (chamada === 'POST sair') { sessoes.delete(s.id); return responder(resposta, 200, { ok: true }); }
    if (chamada === 'POST entrar' || rota.length > 1000 || consulta.length > 2000) throw recusa(404, 'Rota não encontrada.');
    if (pedido.headers['transfer-encoding']) throw recusa(400, 'Tamanho do corpo inválido.');
    const tamanho = Number(pedido.headers['content-length'] || 0);
    if (!Number.isInteger(tamanho) || tamanho < 0) throw recusa(400, 'Tamanho do corpo inválido.');
    if (tamanho > MAXIMO_ENVIO) throw recusa(413, 'Grande demais.');
    if (pedido.method !== 'GET' || /^(captura|configuracao|versoes\/|variaveis)/.test(rota)) anotar(s.usuario, ip, a.nome + ': ' + chamada);
    const p = pedir(id, { metodo: pedido.method, rota, consulta, quem: s.usuario, perfil: s.perfil, tamanho }, tamanho ? pedido : null, (r) => {
      if (!r.stream) {
        if (!pedido.complete) resposta.setHeader('Connection', 'close');
        return responder(resposta, r.status, { ok: false, erro: r.erro });
      }
      const cab = { 'Content-Type': r.tipo, 'Cache-Control': 'no-store', 'X-Content-Type-Options': 'nosniff', 'Content-Security-Policy': "default-src 'none'" };
      if (r.tipo.includes('package-archive')) cab['Content-Disposition'] = 'attachment; filename="HubWeb-configurado.apk"';
      if (r.tamanho) cab['Content-Length'] = r.tamanho;
      if (!pedido.complete) cab.Connection = 'close'; // recusou sem ler o corpo inteiro
      resposta.writeHead(r.status, cab);
      r.stream.on('close', () => { if (!r.stream.readableEnded) resposta.destroy(); });
      resposta.on('close', () => { if (!r.stream.readableEnded) r.stream.resume(); });
      r.stream.pipe(resposta);
    });
    resposta.on('close', () => { if (p && !resposta.writableEnded) p.fim({ status: 499, erro: 'Quem pediu saiu.' }); });
  }

  /** Trata tudo o que está em `…/aparelhos`. [rota] é o que vem depois. */
  /** API de comandos para outros sistemas (`TOKEN_COMANDOS`): o token já foi conferido. Devolve `{ status, corpo }`. */
  async function apiDeComandos(metodo, rota, o, perfil, ip) {
    const quem = 'API (token)';
    const certo = (corpo) => ({ status: 200, corpo: { ok: true, ...corpo } });
    const id = /^comandos\/(.+)$/.exec(rota)?.[1];
    try {
      if (metodo === 'GET' && rota === 'aparelhos') return certo({ aparelhos: [...aparelhos].map(([k, a]) => publico(k, a)) });
      if (metodo === 'POST' && rota === 'comandos') {
        const para = o.para && typeof o.para === 'object' ? o.para : {};
        const lista = (v) => (Array.isArray(v) ? v.map((x) => String(x).trim().toLowerCase()) : []);
        const [ids, nomes, grupo] = [lista(para.aparelhos), lista(para.nomes), texto(para.grupo, 80).toLowerCase()];
        const alvos = [...aparelhos].filter(([k, a]) => a.aprovado && (para.todos === true || ids.includes(k.toLowerCase()) || nomes.includes(a.nome.toLowerCase()) ||
          (grupo && String(a.resumo?.grupo || '').toLowerCase() === grupo))).map(([k]) => k);
        if (!alvos.length) throw recusa(400, 'Nenhum aparelho aprovado em "para" (todos, aparelhos, nomes ou grupo).');
        const l = novoLote({ usuario: quem, perfil }, { aparelhos: alvos, comando: o.comando, esperarHoras: o.esperarHoras });
        anotar(quem, ip, 'comando ' + l.tipo + ' para ' + alvos.length + ' aparelho(s)');
        return certo({ id: l.id, aparelhos: alvos.length });
      }
      const l = id && lotes.find((x) => x.id === id);
      if (l && metodo === 'GET') { arrumarLotes(); await acompanhar(l); return certo({ comando: verLote(l) }); }
      if (l && metodo === 'DELETE' && l.quem === quem) { anotar(quem, ip, 'cancelou o comando ' + l.tipo); cancelarLote(l); return certo({}); }
      return { status: 404, corpo: { ok: false, erro: id ? 'Comando não encontrado.' : 'Rota não encontrada.' } };
    } catch (e) {
      if (e instanceof Recusa) return { status: e.status, corpo: { ok: false, erro: e.message } };
      throw e;
    }
  }

  function http(pedido, resposta, rota, consulta) {
    const ip = enderecoDe(pedido, pedido.socket);
    const canalDe = /^\/canal\/([0-9a-f]{64})$/.exec(rota);
    if (canalDe) return canal(pedido, resposta, canalDe[1]);
    const doAparelho = /^\/a\/([^/]+)\/(?:api\/v1\/(.*))?$/.exec(rota);
    let r;
    if (pedido.method === 'GET' && rota === '') { resposta.writeHead(302, { Location: 'aparelhos/' }); return resposta.end(); }
    if (pedido.method === 'GET' && rota === '/') return pagina(resposta, 'aparelhos.html');
    if (pedido.method === 'GET' && doAparelho && doAparelho[2] === undefined) return pagina(resposta, 'gerencia.html');
    if (rota.startsWith('/api/')) r = () => apiDoServidor(pedido, resposta, rota.slice(5), ip);
    else if (doAparelho && doAparelho[2]) r = async () => apiDoAparelho(pedido, resposta, decodificar(doAparelho[1]), doAparelho[2], consulta, ip);
    else r = async () => { throw recusa(404, 'Não encontrado.'); };
    r().catch((e) => {
      if (!(e instanceof Recusa)) console.error('erro em ' + pedido.method + ' ' + rota.slice(0, 80) + ': ' + e.message);
      if (!pedido.complete && !resposta.headersSent) resposta.setHeader('Connection', 'close');
      responder(resposta, e instanceof Recusa ? e.status : 500, { ok: false, erro: e instanceof Recusa ? e.message : 'Erro ao atender o pedido.' });
    });
  }

  // Quem já está conectado passa a valer na hora da aprovação, sem esperar a próxima conexão.
  let aoAprovar = () => {};

  return {
    apiDeComandos, http, entrou, saiu, resumo, falhasDeWifi,
    /** [achar] devolve a conexão atual do aparelho no chat. */
    usarConexoes(achar) {
      aoAprovar = (id, chave) => {
        const c = achar(id);
        if (!c || c.chaveGerencia !== chave) return;
        ligar(c, id);
        c.enviar({ tipo: 'gerenciaEstado', estado: 'aprovado' });
      };
    },
    fechar() {
      for (const p of [...pedidos.values()]) p.fim({ status: 503, erro: 'O servidor está reiniciando.' });
      gravarJa();
    },
  };
}

module.exports = { criarGerencia, codigoDe };
