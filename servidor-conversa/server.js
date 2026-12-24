// Servidor de chat do HubWeb: os coletores e o painel se conectam por WebSocket. Sem dependências (só o Node).
'use strict';

const http = require('node:http');
const net = require('node:net');
const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const { criarGerencia } = require('./gerencia.js');

const GUID = '258EAFA5-E914-47DA-95CA-C5AB0DC85B11';
const MAXIMO_QUADRO = 8 * 1024;
const MAXIMO_TEXTO = 500;
const MAXIMO_MENSAGENS = 200;
const MAXIMO_COLETORES = 2000;
const MAXIMO_CANAIS = 100;
const MAXIMO_POR_COLETOR = 20;
const MAXIMO_PRESENTES = 50;
const MAXIMO_CORPO = 64 * 1024;
const MAXIMO_REFS_API = 1000;
const MAXIMO_TENTATIVAS = 10;
const BLOQUEIO_MS = 5 * 60_000;

/** "203.0.113.7, 198.51.100.0/24, 2001:db8::/32" → função que diz se o endereço está na lista. Vazia = null (qualquer um). */
function lerIps(v) {
  const itens = String(v || '').split(/[\s,;]+/).filter(Boolean);
  if (!itens.length) return null;
  const lista = new net.BlockList();
  for (const item of itens) {
    const [ip, bits] = item.split('/');
    const tipo = net.isIP(ip);
    const maximo = tipo === 6 ? 128 : 32;
    // Um item errado não pode ser ignorado: a lista ficaria diferente do que foi pedido.
    if (!tipo || (bits !== undefined && !(/^\d{1,3}$/.test(bits) && Number(bits) <= maximo))) throw new Error('IP inválido: ' + item);
    lista.addSubnet(ip, bits === undefined ? maximo : Number(bits), 'ipv' + tipo);
  }
  return (endereco) => {
    const ip = semPrefixo(endereco);
    const tipo = net.isIP(ip);
    return !!tipo && lista.check(ip, 'ipv' + tipo);
  };
}

/** `::ffff:10.0.0.1` é o jeito de o Node escrever um IPv4. */
const semPrefixo = (ip) => String(ip || '').replace(/^::ffff:(?=\d+\.)/i, '');
const INTERNOS = lerIps('127.0.0.0/8 10.0.0.0/8 172.16.0.0/12 192.168.0.0/16 ::1 fc00::/7 fe80::/10');

function criar({ token, senha, tokenApi = null, tokenComandos = null, perfilComandos = 'operador', senhaAdmin = null, sessaoMinutos = 30, ipsPaineis = null, ipsAparelhos = null, proxies = 1, dados = null, batimentoMs = 30_000, mapaUrl = '', mapaCredito = '', coberturaDias = 90 }) {
  const coletores = new Map(); // id -> { nome, mensagens, naoLidas, chamado, refs }
  // Canal compartilhado: a mesma conversa em todos os coletores que o têm na lista.
  // id -> { nome, mensagens, naoLidas, chamado, refs, vistos: Map(coletor -> última mensagem entregue) }
  const canais = new Map();
  const refsApi = new Map(); // ref -> resposta já dada (repetir o pedido não repete a mensagem)
  const presentesPendentes = new Set();
  let presentesEm = null;
  const ligados = new Map(); // id -> conexão
  const paineis = new Set();
  const conexoes = new Set();
  const falhas = new Map(); // papel+endereço -> { n, ate }
  let ultimoId = 0;
  let gravacao = null;
  const arquivo = dados ? path.join(dados, 'conversa.json') : null;

  if (arquivo && fs.existsSync(arquivo)) {
    try {
      const salvo = JSON.parse(fs.readFileSync(arquivo, 'utf8'));
      ultimoId = salvo.ultimoId || 0;
      for (const [id, c] of Object.entries(salvo.coletores || {})) coletores.set(id, { ...c, refs: new Set(c.refs || []) });
      for (const [id, c] of Object.entries(salvo.canais || {})) canais.set(id, { ...c, refs: new Set(c.refs || []), vistos: new Map(c.vistos || []) });
      for (const [ref, r] of salvo.refsApi || []) refsApi.set(ref, r);
    } catch (e) {
      console.error('Não foi possível ler ' + arquivo + ': ' + e.message);
    }
  }

  function gravarJa() {
    clearTimeout(gravacao);
    gravacao = null;
    if (!arquivo) return;
    const salvo = { ultimoId, coletores: {}, canais: {}, refsApi: [...refsApi] };
    for (const [id, c] of coletores) salvo.coletores[id] = { ...c, refs: [...c.refs] };
    for (const [id, c] of canais) salvo.canais[id] = { ...c, refs: [...c.refs], vistos: [...c.vistos] };
    try {
      fs.mkdirSync(dados, { recursive: true });
      fs.writeFileSync(arquivo + '.tmp', JSON.stringify(salvo));
      fs.renameSync(arquivo + '.tmp', arquivo);
    } catch (e) {
      console.error('Não foi possível gravar: ' + e.message);
    }
  }

  function gravar() {
    if (arquivo && !gravacao) gravacao = setTimeout(gravarJa, 1000);
  }

  // ------------------------------------------------------------ mensagens

  const igual = (a, b) => crypto.timingSafeEqual(crypto.createHash('sha256').update(String(a)).digest(), crypto.createHash('sha256').update(String(b)).digest());
  const texto = (v, n) => (typeof v === 'string' ? v.trim().slice(0, n) : '');

  const paraPaineis = (o) => paineis.forEach((p) => p.enviar(o));

  function estado() {
    const lista = [...coletores].map(([id, c]) => ({
      id, nome: c.nome, online: ligados.has(id), naoLidas: c.naoLidas, chamado: c.chamado,
      ultima: c.mensagens.length ? c.mensagens[c.mensagens.length - 1].hora : 0,
    }));
    // Os canais vão na mesma lista, com '#' na frente do id.
    for (const [id, c] of canais) {
      const online = [...ligados.values()].filter((x) => x.canais.has(id)).length;
      lista.push({
        id: '#' + id, nome: c.nome, canal: true, online: online > 0, conectados: online, naoLidas: c.naoLidas, chamado: c.chamado,
        ultima: c.mensagens.length ? c.mensagens[c.mensagens.length - 1].hora : 0,
      });
    }
    return { tipo: 'estado', coletores: lista };
  }

  function presentes() {
    const o = { tipo: 'presentes', nomes: [...new Set([...paineis].map((p) => p.nome))].sort() };
    ligados.forEach((c) => c.enviar(o));
    canais.forEach((_, id) => presentesNoCanal(id));
  }

  /** Quem está no canal. Agrupa por um segundo: muitos coletores entram juntos depois de uma queda. */
  function presentesNoCanal(id) {
    presentesPendentes.add(id);
    if (presentesEm) return;
    presentesEm = setTimeout(() => {
      presentesEm = null;
      const ids = [...presentesPendentes];
      presentesPendentes.clear();
      const donos = [...paineis].map((p) => p.nome);
      for (const canal of ids) {
        const membros = [...ligados.values()].filter((c) => c.canais.has(canal));
        const nomes = [...new Set([...donos, ...membros.map((c) => coletores.get(c.id)?.nome || c.id)])].sort().slice(0, MAXIMO_PRESENTES);
        membros.forEach((c) => c.enviar({ tipo: 'presentes', canal, nomes }));
      }
    }, 1000);
    presentesEm.unref();
  }

  const valida = (m) => !m.ate || m.ate > Date.now();

  /** Põe a mensagem na conversa de um coletor e a entrega, se ele estiver ligado. */
  function paraUm(id, de, t, extra = {}) {
    const c = coletores.get(id);
    const m = { id: ++ultimoId, de, texto: t, hora: Date.now(), coletor: false, chamado: false, entregue: false, ...extra };
    guardar(c, m);
    const destino = ligados.get(id);
    if (destino) destino.enviar(paraColetor(m));
    paraPaineis({ tipo: 'msg', coletor: id, mensagem: m });
    return { m, online: !!destino };
  }

  /** Põe a mensagem no canal e a entrega a quem está nele, menos a quem escreveu. */
  function paraCanal(id, de, t, extra = {}) {
    const c = canais.get(id);
    const m = { id: ++ultimoId, de, texto: t, hora: Date.now(), coletor: false, chamado: false, entregue: true, ...extra };
    guardar(c, m);
    let online = 0;
    ligados.forEach((destino) => {
      if (!destino.canais.has(id) || destino.id === m.origem) return;
      online++;
      destino.enviar({ ...paraColetor(m), canal: id });
    });
    paraPaineis({ tipo: 'msg', coletor: '#' + id, mensagem: m });
    return { m, online };
  }

  function guardar(c, m) {
    c.mensagens.push(m);
    while (c.mensagens.length > MAXIMO_MENSAGENS) c.mensagens.shift();
    gravar();
  }

  const paraColetor = (m) => ({ tipo: 'msg', id: m.id, de: m.de, texto: m.texto, hora: m.hora });

  function entrar(conexao, o, origem) {
    const papel = o.papel === 'painel' ? 'painel' : o.papel === 'coletor' ? 'coletor' : null;
    if (!papel) return recusar(conexao, 'Entrada inválida.');
    const ips = papel === 'painel' ? ipsPaineis : ipsAparelhos;
    if (ips && !ips(origem)) {
      console.log('endereço fora da lista (' + papel + '): ' + origem);
      return recusar(conexao, 'Este endereço não tem acesso.');
    }
    const chave = papel + ' ' + origem;
    const f = falhas.get(chave);
    if (f && f.ate > Date.now()) return recusar(conexao, 'Muitas tentativas. Espere alguns minutos.');
    const confere = papel === 'painel' ? igual(o.senha, senha) : igual(o.token, token);
    if (!confere) {
      const n = (f ? f.n : 0) + 1;
      falhas.set(chave, n >= MAXIMO_TENTATIVAS ? { n: 0, ate: Date.now() + BLOQUEIO_MS } : { n, ate: 0 });
      console.log('entrada recusada (' + papel + ') de ' + origem);
      return recusar(conexao, papel === 'painel' ? 'Senha incorreta.' : 'Token incorreto.');
    }
    falhas.delete(chave);
    const nome = texto(o.nome, 60);
    if (!nome) return recusar(conexao, 'Informe o nome.');

    if (falhas.size > 10_000) for (const [k, v] of falhas) if (v.ate < Date.now()) falhas.delete(k);

    if (papel === 'painel') {
      conexao.papel = papel;
      conexao.nome = nome;
      paineis.add(conexao);
      conexao.enviar({ tipo: 'ok' });
      conexao.enviar(estado());
      const historico = {};
      for (const [id, c] of coletores) historico[id] = c.mensagens;
      for (const [id, c] of canais) historico['#' + id] = c.mensagens;
      conexao.enviar({ tipo: 'historico', coletores: historico });
      presentes();
      return;
    }

    const id = texto(o.id, 80).replace(/^#+/, ''); // '#' é dos canais
    if (!id || id === '__proto__') return recusar(conexao, 'Informe o id do aparelho.');
    if (!coletores.has(id) && coletores.size >= MAXIMO_COLETORES) return recusar(conexao, 'Limite de coletores.');
    const c = coletores.get(id) || { nome, mensagens: [], naoLidas: 0, chamado: false, refs: new Set() };
    c.nome = nome;
    coletores.set(id, c);
    conexao.papel = papel;
    conexao.id = id;
    const antiga = ligados.get(id);
    ligados.set(id, conexao);
    if (antiga) antiga.fechar();
    for (const k of Array.isArray(o.canais) ? o.canais.slice(0, MAXIMO_POR_COLETOR) : []) {
      const canal = texto(k?.id, 40);
      if (!/^[a-z0-9-]+$/.test(canal) || (!canais.has(canal) && canais.size >= MAXIMO_CANAIS)) continue;
      const existente = canais.get(canal);
      if (existente) existente.nome = texto(k.nome, 60) || existente.nome;
      else canais.set(canal, { nome: texto(k.nome, 60) || canal, mensagens: [], naoLidas: 0, chamado: false, refs: new Set(), vistos: new Map() });
      conexao.canais.add(canal);
    }
    const situacao = gerencia ? gerencia.entrou(conexao, id, nome, o.gerencia) : null;
    conexao.enviar({ tipo: 'ok', canais: true, ...(situacao ? { gerencia: situacao } : {}) });
    // Só quem acabou de entrar precisa da lista de quem está no painel; os outros já a têm.
    conexao.enviar({ tipo: 'presentes', nomes: [...new Set([...paineis].map((p) => p.nome))].sort() });
    c.mensagens.filter((m) => !m.coletor && !m.entregue && valida(m)).forEach((m) => conexao.enviar(paraColetor(m)));
    conexao.canais.forEach((canal) => {
      const k = canais.get(canal);
      // Primeira vez no canal: vê o que vier daqui em diante. Depois de uma queda: o que perdeu.
      if (!k.vistos.has(id)) {
        k.vistos.set(id, ultimoId);
        while (k.vistos.size > MAXIMO_COLETORES) k.vistos.delete(k.vistos.keys().next().value);
      } else k.mensagens.filter((m) => m.id > k.vistos.get(id) && m.origem !== id && valida(m)).forEach((m) => conexao.enviar({ ...paraColetor(m), canal }));
      presentesNoCanal(canal);
    });
    paraPaineis(estado());
    gravar();
  }

  function recusar(conexao, motivo) {
    conexao.enviar({ tipo: 'erro', erro: motivo });
    conexao.fechar(1008);
  }

  function doColetor(conexao, o) {
    if (o.tipo === 'gerenciaResumo') return gerencia?.resumo(conexao, o);
    if (o.tipo === 'cobertura') return gerencia?.falhasDeWifi(conexao, o);
    if (typeof o.canal === 'string' && o.canal) return doCanal(conexao, o);
    const c = coletores.get(conexao.id);
    if (!c) return;
    if (o.tipo === 'msg') {
      const t = texto(o.texto, MAXIMO_TEXTO);
      const ref = texto(o.ref, 60);
      if (!t || !ref) return;
      if (!c.refs.has(ref)) { // reenvio depois de uma queda: não duplica
        c.refs.add(ref);
        if (c.refs.size > MAXIMO_MENSAGENS) c.refs.delete(c.refs.values().next().value);
        const m = { id: ++ultimoId, de: texto(o.de, 60) || c.nome, texto: t, hora: Date.now(), coletor: true, chamado: o.chamado === true, entregue: true };
        c.naoLidas++;
        if (m.chamado) c.chamado = true;
        guardar(c, m);
        paraPaineis({ tipo: 'msg', coletor: conexao.id, mensagem: m });
        paraPaineis(estado());
      }
      conexao.enviar({ tipo: 'recebida', ref });
    } else if (o.tipo === 'entregue') {
      const m = c.mensagens.find((x) => x.id === o.id && !x.coletor);
      if (!m || m.entregue) return;
      m.entregue = true;
      gravar();
      paraPaineis({ tipo: 'entregue', coletor: conexao.id, id: m.id });
    }
  }

  function doCanal(conexao, o) {
    if (!conexao.canais.has(o.canal)) return;
    const k = canais.get(o.canal);
    if (!k) return;
    if (o.tipo === 'msg') {
      const t = texto(o.texto, MAXIMO_TEXTO);
      const ref = texto(o.ref, 60);
      if (!t || !ref) return;
      const chave = conexao.id + ' ' + ref;
      if (!k.refs.has(chave)) {
        k.refs.add(chave);
        if (k.refs.size > MAXIMO_MENSAGENS) k.refs.delete(k.refs.values().next().value);
        k.naoLidas++;
        if (o.chamado === true) k.chamado = true;
        paraCanal(o.canal, texto(o.de, 60) || coletores.get(conexao.id)?.nome || conexao.id, t, { coletor: true, chamado: o.chamado === true, origem: conexao.id });
        paraPaineis(estado());
      }
      conexao.enviar({ tipo: 'recebida', ref });
    } else if (o.tipo === 'entregue' && Number.isInteger(o.id) && o.id <= ultimoId) {
      if (o.id > (k.vistos.get(conexao.id) || 0)) { k.vistos.set(conexao.id, o.id); gravar(); }
    }
  }

  function doPainel(conexao, o) {
    if (o.tipo === 'todos') {
      const t = texto(o.texto, MAXIMO_TEXTO);
      if (!t) return;
      for (const id of coletores.keys()) paraUm(id, conexao.nome, t);
      return paraPaineis(estado());
    }
    const canal = typeof o.coletor === 'string' && o.coletor.startsWith('#') ? o.coletor.slice(1) : null;
    const c = canal ? canais.get(canal) : coletores.get(o.coletor);
    if (!c) return;
    if (o.tipo === 'msg') {
      const t = texto(o.texto, MAXIMO_TEXTO);
      if (!t) return;
      c.naoLidas = 0;
      c.chamado = false;
      if (canal) paraCanal(canal, conexao.nome, t);
      else paraUm(o.coletor, conexao.nome, t);
      paraPaineis(estado());
    } else if (o.tipo === 'lido') {
      if (!c.naoLidas && !c.chamado) return;
      c.naoLidas = 0;
      c.chamado = false;
      gravar();
      paraPaineis(estado());
    } else if (o.tipo === 'apagar') {
      c.mensagens = [];
      c.naoLidas = 0;
      c.chamado = false;
      if (canal) { if (![...ligados.values()].some((x) => x.canais.has(canal))) canais.delete(canal); } else if (!ligados.has(o.coletor)) coletores.delete(o.coletor);
      gravar();
      paraPaineis({ tipo: 'apagado', coletor: o.coletor });
      paraPaineis(estado());
    }
  }

  function saiu(conexao) {
    conexoes.delete(conexao);
    gerencia?.saiu(conexao);
    if (conexao.papel === 'painel') {
      paineis.delete(conexao);
      presentes();
    } else if (conexao.papel === 'coletor' && ligados.get(conexao.id) === conexao) {
      ligados.delete(conexao.id);
      conexao.canais.forEach(presentesNoCanal);
      paraPaineis(estado());
    }
  }

  // ------------------------------------------------------------ WebSocket

  function quadro(opcode, corpo) {
    const n = corpo.length;
    let cabeca;
    if (n < 126) cabeca = Buffer.from([0x80 | opcode, n]);
    else if (n < 65536) {
      cabeca = Buffer.from([0x80 | opcode, 126, 0, 0]);
      cabeca.writeUInt16BE(n, 2);
    } else {
      cabeca = Buffer.alloc(10);
      cabeca[0] = 0x80 | opcode;
      cabeca[1] = 127;
      cabeca.writeBigUInt64BE(BigInt(n), 2);
    }
    return Buffer.concat([cabeca, corpo]);
  }

  function atender(socket, origem) {
    let resto = Buffer.alloc(0);
    let partes = [];
    let tamanho = 0;
    const conexao = {
      papel: null,
      origem,
      canais: new Set(),
      visto: Date.now(),
      enviar(o) {
        if (!socket.destroyed) socket.write(quadro(1, Buffer.from(JSON.stringify(o))));
        if (socket.writableLength > 4 * 1024 * 1024) socket.destroy(); // não lê o que recebe
      },
      fechar(codigo = 1000) {
        if (socket.destroyed) return;
        const c = Buffer.alloc(2);
        c.writeUInt16BE(codigo);
        socket.end(quadro(8, c));
        setTimeout(() => socket.destroy(), 1000).unref();
      },
      ping() { if (!socket.destroyed) socket.write(quadro(9, Buffer.alloc(0))); },
      derrubar() { socket.destroy(); },
    };
    conexoes.add(conexao);
    const semEntrada = setTimeout(() => { if (!conexao.papel) socket.destroy(); }, 10_000);
    semEntrada.unref();

    function mensagem(corpo) {
      let o;
      try { o = JSON.parse(corpo.toString('utf8')); } catch { return; }
      if (!o || typeof o !== 'object') return;
      if (!conexao.papel) { if (o.tipo === 'entrar' && !socket.writableEnded) entrar(conexao, o, origem); }
      else if (conexao.papel === 'coletor') doColetor(conexao, o);
      else doPainel(conexao, o);
    }

    socket.on('data', (d) => {
      resto = Buffer.concat([resto, d]);
      while (resto.length >= 2) {
        const fim = (resto[0] & 0x80) !== 0;
        const opcode = resto[0] & 0x0f;
        let n = resto[1] & 0x7f;
        let p = 2;
        if (!(resto[1] & 0x80)) return socket.destroy(); // quem chama sempre mascara
        if (n === 126) {
          if (resto.length < 4) return;
          n = resto.readUInt16BE(2);
          p = 4;
        } else if (n === 127) return socket.destroy();
        if (n > MAXIMO_QUADRO) return socket.destroy();
        if (resto.length < p + 4 + n) return;
        const mascara = resto.subarray(p, p + 4);
        const corpo = Buffer.from(resto.subarray(p + 4, p + 4 + n));
        for (let i = 0; i < corpo.length; i++) corpo[i] ^= mascara[i % 4];
        resto = resto.subarray(p + 4 + n);
        conexao.visto = Date.now();
        if (opcode === 8) return conexao.fechar();
        if (opcode === 9) socket.write(quadro(10, corpo.subarray(0, 125)));
        else if (opcode === 0 || opcode === 1) {
          partes.push(corpo);
          tamanho += corpo.length;
          if (tamanho > MAXIMO_QUADRO) return socket.destroy();
          if (fim) {
            const tudo = Buffer.concat(partes);
            partes = [];
            tamanho = 0;
            mensagem(tudo);
          }
        }
      }
    });
    socket.on('error', () => socket.destroy());
    socket.on('close', () => { clearTimeout(semEntrada); saiu(conexao); });
  }

  // ------------------------------------------------------------ HTTP

  const pagina = fs.readFileSync(path.join(__dirname, 'painel.html'));

  // ------------------------------------------------------------ API

  function responder(resposta, status, o) {
    resposta.writeHead(status, { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store', 'X-Content-Type-Options': 'nosniff' });
    resposta.end(JSON.stringify(o));
  }

  const erro = (status, motivo) => ({ status, corpo: { ok: false, erro: motivo } });

  function mandar(o) {
    const t = texto(o.texto, MAXIMO_TEXTO + 1);
    if (!t) return erro(400, 'Informe o texto.');
    if (t.length > MAXIMO_TEXTO) return erro(400, 'O texto passa de ' + MAXIMO_TEXTO + ' caracteres.');
    const ref = texto(o.ref, 60);
    if (ref && refsApi.has(ref)) return { status: 200, corpo: { ...refsApi.get(ref), repetida: true } };
    const de = texto(o.de, 60) || 'Sistema';
    const minutos = Number(o.validadeMinutos);
    const extra = minutos > 0 ? { ate: Date.now() + Math.min(minutos, 43_200) * 60_000 } : {};
    const para = o.para && typeof o.para === 'object' ? o.para : {};
    const lista = (v) => (Array.isArray(v) ? v.filter((x) => typeof x === 'string').map((x) => x.trim()) : []);
    let corpo;
    if (typeof para.canal === 'string') {
      if (!canais.has(para.canal)) return erro(404, 'Canal não encontrado. Ele passa a existir quando o primeiro coletor com o canal se conecta.');
      const { m, online } = paraCanal(para.canal, de, t, extra);
      corpo = { ok: true, id: m.id, canal: para.canal, conectados: online };
    } else {
      const ids = new Set();
      const ausentes = [];
      if (para.todos === true) for (const id of coletores.keys()) ids.add(id);
      for (const id of lista(para.coletores)) (coletores.has(id) ? ids.add(id) : ausentes.push(id));
      for (const nome of lista(para.nomes)) {
        const achados = [...coletores].filter(([, c]) => c.nome.toLowerCase() === nome.toLowerCase());
        if (achados.length) achados.forEach(([id]) => ids.add(id));
        else ausentes.push(nome);
      }
      if (!ids.size) return { status: ausentes.length ? 404 : 400, corpo: { ok: false, erro: ausentes.length ? 'Nenhum coletor encontrado.' : 'Informe "para": {"todos": true}, "coletores", "nomes" ou "canal".', naoEncontrados: ausentes } };
      const mensagens = [...ids].map((id) => { const { m, online } = paraUm(id, de, t, extra); return { coletor: id, id: m.id, conectado: online }; });
      corpo = { ok: true, enviadas: mensagens.length, conectados: mensagens.filter((m) => m.conectado).length, mensagens, naoEncontrados: ausentes };
    }
    if (ref) {
      refsApi.set(ref, corpo);
      while (refsApi.size > MAXIMO_REFS_API) refsApi.delete(refsApi.keys().next().value);
      gravar();
    }
    paraPaineis(estado());
    return { status: 200, corpo };
  }

  function entregaDe(id) {
    for (const [coletor, c] of coletores) {
      const m = c.mensagens.find((x) => x.id === id && !x.coletor);
      if (m) return { status: 200, corpo: { ok: true, id, coletor, entregue: m.entregue } };
    }
    for (const [canal, c] of canais) {
      if (c.mensagens.some((x) => x.id === id)) return { status: 200, corpo: { ok: true, id, canal, entregueA: [...c.vistos].filter(([, n]) => n >= id).map(([k]) => k) } };
    }
    return erro(404, 'Mensagem não encontrada.');
  }

  /** O que os coletores escreveram depois da mensagem [depois], da mais antiga para a mais nova (até 200). */
  function recebidas(depois) {
    const n = Math.max(0, Number(depois) || 0);
    const de = (mapa, campo) => [...mapa].flatMap(([k, c]) => c.mensagens.filter((m) => m.coletor && m.id > n).map((m) => ({ id: m.id, [campo]: k, nome: c.nome, de: m.de, texto: m.texto, chamado: !!m.chamado, hora: m.hora })));
    return [...de(coletores, 'coletor'), ...de(canais, 'canal')].sort((a, b) => a.id - b.id).slice(0, 200);
  }

  function api(pedido, resposta, rota, consulta) {
    const origem = 'api ' + enderecoDe(pedido, pedido.socket);
    // Mandar comandos é mais do que mandar mensagens: tem um token só dele.
    const deComandos = /^(aparelhos|comandos)(\/|$)/.test(rota);
    const esperado = deComandos ? gerencia && tokenComandos : tokenApi;
    if (!esperado) return responder(resposta, 404, { ok: false, erro: deComandos ? 'A API de comandos está desligada. Defina ADMIN_SENHA e TOKEN_COMANDOS no servidor.' : 'A API está desligada. Defina TOKEN_API no servidor.' });
    const f = falhas.get(origem);
    if (f && f.ate > Date.now()) return responder(resposta, 429, { ok: false, erro: 'Muitas tentativas. Espere alguns minutos.' });
    if (!igual((pedido.headers.authorization || '').replace(/^Bearer\s+/i, ''), esperado)) {
      const n = (f ? f.n : 0) + 1;
      falhas.set(origem, n >= MAXIMO_TENTATIVAS ? { n: 0, ate: Date.now() + BLOQUEIO_MS } : { n, ate: 0 });
      return responder(resposta, 401, { ok: false, erro: 'Token incorreto.' });
    }
    falhas.delete(origem);
    const fim = (r) => responder(resposta, r.status, r.corpo);
    if (pedido.method === 'GET' && rota === 'coletores') {
      return fim({ status: 200, corpo: { ok: true, coletores: estado().coletores.filter((c) => !c.canal).map((c) => ({ id: c.id, nome: c.nome, conectado: c.online, ultima: c.ultima, canais: [...(ligados.get(c.id)?.canais || [])] })) } });
    }
    if (pedido.method === 'GET' && rota === 'canais') {
      return fim({ status: 200, corpo: { ok: true, canais: estado().coletores.filter((c) => c.canal).map((c) => ({ id: c.id.slice(1), nome: c.nome, conectados: c.conectados, ultima: c.ultima })) } });
    }
    if (pedido.method === 'GET' && rota === 'mensagens') return fim({ status: 200, corpo: { ok: true, mensagens: recebidas(new URLSearchParams(consulta).get('depois')) } });
    const entrega = /^mensagens\/(\d{1,15})$/.exec(rota);
    if (pedido.method === 'GET' && entrega) return fim(entregaDe(Number(entrega[1])));
    if (deComandos && pedido.method !== 'POST') {
      return void gerencia.apiDeComandos(pedido.method, rota, {}, perfilComandos, origem.slice(4)).then(fim, () => fim(erro(500, 'Erro ao atender o pedido.')));
    }
    if (pedido.method !== 'POST' || (rota !== 'mensagens' && rota !== 'comandos')) return fim(erro(404, 'Rota não encontrada.'));
    const partes = [];
    let tamanho = 0;
    pedido.on('data', (d) => {
      tamanho += d.length;
      if (tamanho > MAXIMO_CORPO) { fim(erro(413, 'Grande demais.')); pedido.removeAllListeners('data'); pedido.removeAllListeners('end'); pedido.resume(); return; }
      partes.push(d);
    });
    pedido.on('end', () => {
      let o;
      try { o = JSON.parse(Buffer.concat(partes).toString('utf8')); } catch { return fim(erro(400, 'O corpo não é um JSON válido.')); }
      if (!o || typeof o !== 'object') return fim(erro(400, 'O corpo não é um JSON válido.'));
      if (!deComandos) return fim(mandar(o));
      gerencia.apiDeComandos('POST', rota, o, perfilComandos, origem.slice(4)).then(fim, () => fim(erro(500, 'Erro ao atender o pedido.')));
    });
  }

  // Atrás do proxy, o endereço de quem chamou é o último do X-Forwarded-For (o que o proxy acrescentou); com mais de um
  // proxy ([proxies]), conta de trás para a frente. Quem chega direto da internet não escolhe o próprio endereço.
  const enderecoDe = (pedido, socket) => {
    const direto = semPrefixo(socket.remoteAddress);
    if (!INTERNOS(direto)) return direto;
    const partes = String(pedido.headers['x-forwarded-for'] || '').split(',').map((x) => x.trim()).filter(Boolean);
    return semPrefixo(partes.length ? partes[Math.max(0, partes.length - proxies)] : direto);
  };

  // O painel dos aparelhos só existe com a ADMIN_SENHA definida.
  const gerencia = senhaAdmin ? criarGerencia({ senhaAdmin, sessaoMinutos, dados, enderecoDe, mapaUrl, mapaCredito, coberturaDias }) : null;
  gerencia?.usarConexoes((id) => ligados.get(id));

  const servidor = http.createServer((pedido, resposta) => {
    const [rota, consulta = ''] = pedido.url.split('?');
    if (!rota.endsWith('/saude')) {
      const ips = /\/aparelhos\/canal\/[0-9a-f]{64}$/.test(rota) ? ipsAparelhos : ipsPaineis;
      if (ips && !ips(enderecoDe(pedido, pedido.socket))) {
        console.log('endereço fora da lista: ' + enderecoDe(pedido, pedido.socket));
        resposta.writeHead(403, { 'Content-Type': 'text/plain; charset=utf-8', Connection: 'close' });
        return resposta.end('Este endereço não tem acesso.');
      }
    }
    const daApi = /^((?!.*\/aparelhos\/.*\/api\/v1\/).*?)\/api\/v1\/(.*)$/.exec(rota); // …/aparelhos/a/<id>/api/v1/ é do painel
    const dosAparelhos = /^.*?\/aparelhos(\/.*)?$/.exec(rota);
    if (dosAparelhos && !daApi) {
      if (gerencia) return gerencia.http(pedido, resposta, dosAparelhos[1] || '', consulta);
      resposta.writeHead(404, { 'Content-Type': 'text/plain; charset=utf-8' });
      return resposta.end('O painel dos aparelhos está desligado. Defina ADMIN_SENHA no servidor.');
    }
    if (daApi) return api(pedido, resposta, daApi[2], consulta);
    if (pedido.method !== 'GET') { resposta.writeHead(405); return resposta.end(); }
    if (rota.endsWith('/saude')) { resposta.writeHead(200, { 'Content-Type': 'text/plain' }); return resposta.end('ok'); }
    if (rota.endsWith('/ws')) { resposta.writeHead(426); return resposta.end(); }
    resposta.writeHead(200, {
      'Content-Type': 'text/html; charset=utf-8',
      'Cache-Control': 'no-store',
      'X-Content-Type-Options': 'nosniff',
      'X-Frame-Options': 'DENY',
      'Content-Security-Policy': "default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; connect-src 'self' ws: wss:; worker-src blob:",
    });
    resposta.end(pagina);
  });

  servidor.requestTimeout = 30 * 60_000; // um APK por uma conexão lenta

  servidor.on('upgrade', (pedido, socket) => {
    const chave = pedido.headers['sec-websocket-key'];
    if (!pedido.url.split('?')[0].endsWith('/ws') || !chave) return socket.destroy();
    const aceite = crypto.createHash('sha1').update(chave + GUID).digest('base64');
    socket.write('HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: ' + aceite + '\r\n\r\n');
    socket.setNoDelay(true);
    atender(socket, enderecoDe(pedido, socket));
  });

  // Sinal de vida: derruba quem sumiu sem fechar (Wi-Fi caiu) e mantém o proxy com a conexão aberta.
  const batimento = setInterval(() => {
    const agora = Date.now();
    conexoes.forEach((c) => (agora - c.visto > batimentoMs * 2.5 ? c.derrubar() : c.ping()));
  }, batimentoMs);
  batimento.unref();

  return {
    servidor,
    fechar() {
      clearInterval(batimento);
      clearTimeout(presentesEm);
      gerencia?.fechar();
      conexoes.forEach((c) => c.derrubar());
      servidor.close();
      gravarJa();
    },
  };
}

module.exports = { criar, lerIps };

if (require.main === module) {
  const { TOKEN_COLETOR: token = '', SENHA_PAINEL: senha = '', TOKEN_API: tokenApi = '', TOKEN_COMANDOS: tokenComandos = '', PERFIL_COMANDOS: perfilComandos = 'operador', ADMIN_SENHA: senhaAdmin = '', SESSAO_MINUTOS: sessao = '30', IPS_PAINEIS = '', IPS_APARELHOS = '', PROXIES = '1', MAPA_URL: mapaUrl = '', MAPA_CREDITO: mapaCredito = '© OpenStreetMap', COBERTURA_DIAS = '90', PORTA = '8080', DADOS = '/dados' } = process.env;
  if (token.length < 16 || senha.length < 8) {
    console.error('Defina TOKEN_COLETOR (16 caracteres ou mais) e SENHA_PAINEL (8 ou mais). Veja o .env.example.');
    process.exit(1);
  }
  if (tokenApi && (tokenApi.length < 24 || tokenApi === token)) {
    console.error('TOKEN_API precisa de 24 caracteres ou mais e ser diferente do TOKEN_COLETOR. Deixe vazio para a API ficar desligada.');
    process.exit(1);
  }
  if (senhaAdmin && (senhaAdmin.length < 12 || senhaAdmin === senha || senhaAdmin === token)) {
    console.error('ADMIN_SENHA precisa de 12 caracteres ou mais e ser diferente da SENHA_PAINEL e do TOKEN_COLETOR. Deixe vazio para o painel dos aparelhos ficar desligado.');
    process.exit(1);
  }
  if (tokenComandos && (tokenComandos.length < 24 || [token, tokenApi, senhaAdmin].includes(tokenComandos) || !senhaAdmin)) {
    console.error('TOKEN_COMANDOS precisa de 24 caracteres ou mais, ser diferente dos outros e da ADMIN_SENHA definida. Deixe vazio para a API de comandos ficar desligada.');
    process.exit(1);
  }
  if (!['operador', 'administrador'].includes(perfilComandos)) {
    console.error('PERFIL_COMANDOS é operador ou administrador.');
    process.exit(1);
  }
  if (mapaUrl && !(/^https:\/\/[a-z0-9.-]+(:\d+)?\/[^\s'";]*$/i.test(mapaUrl) && ['{z}', '{x}', '{y}'].every((k) => mapaUrl.includes(k)))) {
    console.error('MAPA_URL precisa ser https e ter {z}, {x} e {y}. Exemplo: https://tile.openstreetmap.org/{z}/{x}/{y}.png');
    process.exit(1);
  }
  let ips;
  try { ips = { ipsPaineis: lerIps(IPS_PAINEIS), ipsAparelhos: lerIps(IPS_APARELHOS), proxies: Math.max(1, Number(PROXIES) || 1) }; } catch (e) {
    console.error('IPS_PAINEIS / IPS_APARELHOS: ' + e.message);
    process.exit(1);
  }
  const app = criar({ ...ips, token, senha, tokenApi: tokenApi || null, tokenComandos: tokenComandos || null, perfilComandos, senhaAdmin: senhaAdmin || null, sessaoMinutos: Math.min(720, Math.max(1, Number(sessao) || 30)), dados: DADOS, mapaUrl, mapaCredito, coberturaDias: Math.min(400, Math.max(1, Number(COBERTURA_DIAS) || 90)) });
  app.servidor.listen(Number(PORTA), () => console.log('Chat do HubWeb na porta ' + PORTA));
  for (const sinal of ['SIGTERM', 'SIGINT']) process.on(sinal, () => { app.fechar(); process.exit(0); });
}
