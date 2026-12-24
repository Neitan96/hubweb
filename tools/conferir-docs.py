"""Confere a documentação: links, âncoras, imagens e blocos JSON.  Uso, na raiz:  python tools/conferir-docs.py"""
import json, pathlib, re, sys, urllib.parse

raiz = pathlib.Path(__file__).resolve().parents[1]
arquivos = [raiz / 'README.md', *sorted((raiz / 'docs').glob('*.md')), *sorted((raiz / 'servidor-conversa').glob('*.md'))]
erros, links, blocos, usadas = [], 0, 0, set()


def ancora(t):
    t = re.sub(r'\[([^\]]*)\]\([^)]*\)', r'\1', t).replace('`', '').replace('*', '')
    return re.sub(r'[^\w\- ]', '', t.strip().lower()).replace(' ', '-')


def ler(p):
    texto, cod, ling, corpo, fora = p.read_text(encoding='utf-8'), [], None, [], []
    for n, l in enumerate(texto.splitlines(), 1):
        m = re.match(r'\s*```(\w*)', l)
        if m and ling is None:
            ling, corpo, ini = m[1], [], n
        elif m:
            cod.append((ling, ini, '\n'.join(corpo))); ling = None
        elif ling is not None:
            corpo.append(l)
        else:
            fora.append((n, l))
    if ling is not None:
        erros.append(f'{p.name}: bloco de código sem fim')
    return fora, cod


docs = {p: ler(p) for p in arquivos}
ancoras = {}
for p, (fora, _) in docs.items():
    vistos = {}
    for _, l in fora:
        if m := re.match(r'#+ (.+)', l):
            a = ancora(m[1]); n = vistos.get(a, 0); vistos[a] = n + 1
            ancoras.setdefault(p, set()).add(a if n == 0 else f'{a}-{n}')
for p, (fora, cod) in docs.items():
    antes = ''
    for n, l in fora:
        if re.match(r'\|[\s:|-]+\|$', l) is None and l.startswith('|') and antes.startswith('|'):
            c = lambda x: len(re.findall(r'(?<!\\)\|', x))
            if c(l) != c(antes):
                erros.append(f'{p.name}:{n}: linha de tabela com número diferente de colunas')
        antes = l
        for alvo in re.findall(r'\]\(([^)\s]+)\)', re.sub(r'`[^`]*`', '', l)):
            if re.match(r'https?:', alvo):
                continue
            links += 1
            arq, _, anc = urllib.parse.unquote(alvo).partition('#')
            q = (p.parent / arq).resolve() if arq else p
            if not q.exists():
                erros.append(f'{p.name}:{n}: não existe {alvo}')
            elif anc and anc not in ancoras.get(q, ()):
                erros.append(f'{p.name}:{n}: âncora que não existe {alvo}')
            usadas.add(q.name)
    for ling, n, corpo in cod:
        if ling != 'json':
            continue
        blocos += 1
        try:
            # Aceita um trecho ("chave": ..., com uma ou várias chaves) e vários valores seguidos.
            def seguidos(x):
                while x := x.strip():
                    x = x[json.JSONDecoder().raw_decode(x)[1]:]
            t = corpo.strip()
            if not t.startswith('"'):
                seguidos(t)
            else:
                try:
                    json.loads('{' + t + '}')
                except ValueError:
                    for x in re.split(r'\n(?=")', t):
                        json.loads('{' + x + '}')
        except ValueError as e:
            erros.append(f'{p.name}:{n}: JSON inválido ({e})')
for f in (raiz / 'docs' / 'imagens').iterdir():
    if f.name not in usadas:
        erros.append(f'imagem sem uso: {f.name}')
print('\n'.join(erros) or 'tudo certo', f'\n{len(arquivos)} arquivos, {links} links, {blocos} blocos JSON')
sys.exit(bool(erros))
