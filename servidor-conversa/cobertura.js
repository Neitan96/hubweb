// Mapa de falhas do Wi-Fi: guarda onde a rede caiu ou ficou fraca, como os aparelhos aprovados contaram (`monitoramento.cobertura`).
'use strict';

const fs = require('node:fs');
const path = require('node:path');

const MAXIMO_PONTOS = 50_000;
const POR_MENSAGEM = 50;
const DIA = 86_400_000;

const numero = (v, de, ate) => (typeof v === 'number' && Number.isFinite(v) && v >= de && v <= ate ? v : null);

/** Um ponto como veio do aparelho, só com o que se espera; null = não serve. */
function limpar(p, agora) {
  if (!p || typeof p !== 'object' || !/^[0-9a-f-]{36}$/.test(p.id || '')) return null;
  const em = Date.parse(p.em);
  // Um aparelho com o relógio errado apareceria fora de qualquer período: vale a hora em que chegou.
  const r = { id: p.id, em: em > agora - 400 * DIA && em < agora + DIA ? em : agora, tipo: p.tipo === 'sinalFraco' ? 'sinalFraco' : 'semRede' };
  if (typeof p.rede === 'string' && p.rede.trim()) r.rede = p.rede.trim().slice(0, 64);
  const [lat, lon] = [numero(p.latitude, -85, 85), numero(p.longitude, -180, 180)];
  if (lat !== null && lon !== null) Object.assign(r, { lat, lon, precisao: numero(p.precisaoM, 0, 100_000) });
  const [dbm, segundos] = [numero(p.sinalDbm, -127, 0), numero(p.segundos, 0, 30 * 86_400)];
  if (dbm !== null) r.dbm = dbm;
  if (segundos !== null) r.segundos = Math.round(segundos);
  return r;
}

/** [dias]: por quanto tempo os pontos ficam guardados. */
function criarCobertura({ dados = null, dias = 90 }) {
  const arquivo = dados ? path.join(dados, 'cobertura.jsonl') : null;
  let pontos = [];
  let ids = new Set();
  let linhas = 0;

  if (arquivo && fs.existsSync(arquivo)) {
    for (const l of fs.readFileSync(arquivo, 'utf8').split('\n')) {
      try { const p = JSON.parse(l); if (p.id && !ids.has(p.id)) { pontos.push(p); ids.add(p.id); } } catch { /* linha cortada numa queda de energia */ }
    }
    podar();
    regravar();
  }

  function podar() {
    const desde = Date.now() - dias * DIA;
    if (pontos.length <= MAXIMO_PONTOS && !pontos.some((p) => p.em < desde)) return;
    pontos = pontos.filter((p) => p.em >= desde).slice(-MAXIMO_PONTOS);
    ids = new Set(pontos.map((p) => p.id));
  }

  function regravar() {
    linhas = pontos.length;
    if (!arquivo) return;
    try {
      fs.mkdirSync(dados, { recursive: true });
      fs.writeFileSync(arquivo + '.tmp', pontos.map((p) => JSON.stringify(p) + '\n').join(''), { mode: 0o600 });
      fs.renameSync(arquivo + '.tmp', arquivo);
    } catch (e) { console.error('Não foi possível gravar a cobertura: ' + e.message); }
  }

  const tirar = (sai) => {
    const antes = pontos.length;
    pontos = pontos.filter((p) => !sai(p));
    ids = new Set(pontos.map((p) => p.id));
    if (pontos.length !== antes) regravar();
    return antes - pontos.length;
  };

  return {
    /** Devolve false se não deu para guardar: aí o aparelho tenta de novo. */
    receber(aparelho, lista) {
      const agora = Date.now();
      const novos = (Array.isArray(lista) ? lista.slice(0, POR_MENSAGEM) : []).map((p) => limpar(p, agora)).filter((p) => p && !ids.has(p.id)).map((p) => ({ ...p, aparelho }));
      if (arquivo && novos.length) {
        try {
          fs.mkdirSync(dados, { recursive: true });
          fs.appendFileSync(arquivo, novos.map((p) => JSON.stringify(p) + '\n').join(''), { mode: 0o600 });
        } catch (e) { console.error('Não foi possível gravar a cobertura: ' + e.message); return false; }
      }
      for (const p of novos) { if (ids.has(p.id)) continue; pontos.push(p); ids.add(p.id); }
      linhas += novos.length;
      podar();
      if (linhas > pontos.length * 2 + 1000) regravar();
      return true;
    },
    listar(ultimosDias) {
      const desde = Date.now() - Math.min(dias, ultimosDias) * DIA;
      return pontos.filter((p) => p.em >= desde);
    },
    apagarDe: (aparelho) => tirar((p) => p.aparelho === aparelho),
    apagarTudo: () => tirar(() => true),
  };
}

module.exports = { criarCobertura };
