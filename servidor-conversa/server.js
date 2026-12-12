// Servidor de chat do HubWeb: os coletores e o painel se conectam por WebSocket. Sem dependências (só o Node).
'use strict';

const http = require('node:http');
const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');

const GUID = '258EAFA5-E914-47DA-95CA-C5AB0DC85B11';
const MAXIMO_QUADRO = 8 * 1024;
const MAXIMO_TEXTO = 500;
const MAXIMO_MENSAGENS = 200;
const MAXIMO_COLETORES = 2000;
const MAXIMO_TENTATIVAS = 10;
const BLOQUEIO_MS = 5 * 60_000;

function criar({ token, senha, dados = null, batimentoMs = 30_000 }) {
  const coletores = new Map(); // id -> { nome, mensagens, naoLidas, chamado, refs }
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
    } catch (e) {
      console.error('Não foi possível ler ' + arquivo + ': ' + e.message);
    }
  }

  function gravarJa() {
    clearTimeout(gravacao);
    gravacao = null;
    if (!arquivo) return;
    const salvo = { ultimoId, coletores: {} };
    for (const [id, c] of coletores) salvo.coletores[id] = { ...c, refs: [...c.refs] };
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
    return { tipo: 'estado', coletores: lista };
  }

  function presentes() {
    const o = { tipo: 'presentes', nomes: [...new Set([...paineis].map((p) => p.nome))].sort() };
    ligados.forEach((c) => c.enviar(o));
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

    if (papel === 'painel') {
      conexao.papel = papel;
      conexao.nome = nome;
      paineis.add(conexao);
      conexao.enviar({ tipo: 'ok' });
      conexao.enviar(estado());
      const historico = {};
      for (const [id, c] of coletores) historico[id] = c.mensagens;
      conexao.enviar({ tipo: 'historico', coletores: historico });
      presentes();
      return;
    }

    const id = texto(o.id, 80);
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
    conexao.enviar({ tipo: 'ok' });
    presentes();
    c.mensagens.filter((m) => !m.coletor && !m.entregue).forEach((m) => conexao.enviar(paraColetor(m)));
    paraPaineis(estado());
    gravar();
  }

  function recusar(conexao, motivo) {
    conexao.enviar({ tipo: 'erro', erro: motivo });
    conexao.fechar(1008);
  }

  function doColetor(conexao, o) {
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

  function doPainel(conexao, o) {
    const c = coletores.get(o.coletor);
    if (!c) return;
    if (o.tipo === 'msg') {
      const t = texto(o.texto, MAXIMO_TEXTO);
      if (!t) return;
      const m = { id: ++ultimoId, de: conexao.nome, texto: t, hora: Date.now(), coletor: false, chamado: false, entregue: false };
      c.naoLidas = 0;
      c.chamado = false;
      guardar(c, m);
      const destino = ligados.get(o.coletor);
      if (destino) destino.enviar(paraColetor(m));
      paraPaineis({ tipo: 'msg', coletor: o.coletor, mensagem: m });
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
      if (!ligados.has(o.coletor)) coletores.delete(o.coletor);
      gravar();
      paraPaineis({ tipo: 'apagado', coletor: o.coletor });
      paraPaineis(estado());
    }
  }

  function saiu(conexao) {
    conexoes.delete(conexao);
    if (conexao.papel === 'painel') {
      paineis.delete(conexao);
      presentes();
    } else if (conexao.papel === 'coletor' && ligados.get(conexao.id) === conexao) {
      ligados.delete(conexao.id);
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

  const servidor = http.createServer((pedido, resposta) => {
    const rota = pedido.url.split('?')[0];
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

  servidor.on('upgrade', (pedido, socket) => {
    const chave = pedido.headers['sec-websocket-key'];
    if (!pedido.url.split('?')[0].endsWith('/ws') || !chave) return socket.destroy();
    const aceite = crypto.createHash('sha1').update(chave + GUID).digest('base64');
    socket.write('HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: ' + aceite + '\r\n\r\n');
    socket.setNoDelay(true);
    // Atrás de um proxy, o endereço de quem chamou é o último do X-Forwarded-For (o que o proxy acrescentou).
    const encaminhado = String(pedido.headers['x-forwarded-for'] || '').split(',').pop().trim();
    atender(socket, encaminhado || socket.remoteAddress);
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
      conexoes.forEach((c) => c.derrubar());
      servidor.close();
      gravarJa();
    },
  };
}

module.exports = { criar };

if (require.main === module) {
  const { TOKEN_COLETOR: token = '', SENHA_PAINEL: senha = '', PORTA = '8080', DADOS = '/dados' } = process.env;
  if (token.length < 16 || senha.length < 8) {
    console.error('Defina TOKEN_COLETOR (16 caracteres ou mais) e SENHA_PAINEL (8 ou mais). Veja o .env.example.');
    process.exit(1);
  }
  const app = criar({ token, senha, dados: DADOS });
  app.servidor.listen(Number(PORTA), () => console.log('Chat do HubWeb na porta ' + PORTA));
  for (const sinal of ['SIGTERM', 'SIGINT']) process.on(sinal, () => { app.fechar(); process.exit(0); });
}
