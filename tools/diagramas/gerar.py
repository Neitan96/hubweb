"""Gera os diagramas de docs/imagens (SVG -> PNG pelo Chrome ou Edge).

Uso, na raiz do projeto:  python tools/diagramas/gerar.py
Precisa de Python 3 com a biblioteca Pillow e do Chrome ou do Edge.
O texto de cada diagrama está em DIAGRAMAS, no fim do arquivo.
"""
import html, pathlib, subprocess, tempfile, sys
from PIL import Image, ImageFont

RAIZ = pathlib.Path(__file__).resolve().parents[2]
SAIDA = RAIZ / 'docs' / 'imagens'
W, TIT, TXT, LINHA = 1664, 28, 24, 32
AZUL = '#1767BA'
# estilo: fundo, borda, título, texto
EST = {'': ('#FFFFFF', AZUL, '#11174A', '#3D4566'), 'forte': ('#1A237E', '#1A237E', '#F5F7FC', '#DCE4FA'),
       'calmo': ('#E6ECF8', '#C5CFE6', '#11174A', '#3D4566'), 'ouro': ('#FFF3CC', '#E0A800', '#11174A', '#3D4566')}


def _fonte(negrito, tam):
    for nome in (('segoeuib.ttf', 'DejaVuSans-Bold.ttf') if negrito else ('segoeui.ttf', 'DejaVuSans.ttf')):
        try:
            return ImageFont.truetype(nome, tam)
        except OSError:
            pass
    return ImageFont.load_default(tam)


FT, FX = _fonte(True, TIT), _fonte(False, TXT)


def quebra(texto, fonte, largura):
    linhas = []
    for paragrafo in texto.split('\n'):
        atual = ''
        for palavra in paragrafo.split():
            teste = (atual + ' ' + palavra).strip()
            if fonte.getlength(teste) * 1.06 > largura and atual:
                linhas.append(atual)
                atual = palavra
            else:
                atual = teste
        linhas.append(atual)
    return linhas


def no(x, y, w, h, titulo, texto='', estilo=''):
    return dict(x=x, y=y, w=w, h=h, titulo=titulo, texto=texto, estilo=estilo)


def svg(d):
    """d: alt, h, nos, setas [(pontos, dupla)], rotulos [(x, y, texto, ancora)]"""
    o = [f'<svg xmlns="http://www.w3.org/2000/svg" width="{W+64}" height="{d["h"]+64}" viewBox="-32 -32 {W+64} {d["h"]+64}">',
         f'<style>text{{font-family:"Segoe UI",Roboto,Arial,sans-serif}}</style><rect x="-32" y="-32" width="{W+64}" height="{d["h"]+64}" fill="#F5F7FC"/>',
         f'<defs><marker id="s" orient="auto-start-reverse" markerWidth="5" markerHeight="5" refX="4" refY="2.5" markerUnits="strokeWidth"><path d="M0 0 L5 2.500 L0 5 Z" fill="{AZUL}"/></marker></defs>']
    for pontos, dupla in d['setas']:
        o.append(f'<polyline points="{" ".join(f"{a},{b}" for a, b in pontos)}" fill="none" stroke="{AZUL}" stroke-width="4" marker-end="url(#s)"{" marker-start=%surl(#s)%s" % (chr(34), chr(34)) if dupla else ""}/>')
    for n in d['nos']:
        fundo, borda, ct, cx = EST[n['estilo']]
        o.append(f'<rect x="{n["x"]}" y="{n["y"]}" width="{n["w"]}" height="{n["h"]}" rx="18" fill="{fundo}" stroke="{borda}" stroke-width="3"/>')
        t = quebra(n['titulo'], FT, n['w'] - 48)
        x = quebra(n['texto'], FX, n['w'] - 48) if n['texto'] else []
        alto = len(t) * 34 + (6 + len(x) * LINHA if x else 0)
        if alto > n['h'] - 24:
            sys.exit(f'não cabe: {n["titulo"]} ({alto} em {n["h"]})')
        y = n['y'] + (n['h'] - alto) / 2
        for l in t:
            o.append(f'<text x="{n["x"]+24}" y="{y+26}" font-size="{TIT}" font-weight="700" fill="{ct}">{html.escape(l)}</text>')
            y += 34
        y += 6
        for l in x:
            o.append(f'<text x="{n["x"]+24}" y="{y+24}" font-size="{TXT}" fill="{cx}">{html.escape(l)}</text>')
            y += LINHA
    for x, y, texto, ancora in d['rotulos']:
        o.append(f'<text x="{x}" y="{y}" font-size="22" font-weight="600" fill="#3D4566" text-anchor="{ancora}">{html.escape(texto)}</text>')
    return '\n'.join(o) + '\n</svg>\n'


def leque(alt, esquerda, centro, direita, h=670):
    """Fontes à esquerda, uma caixa no meio, destinos à direita. Item: (título, texto, sentido, estilo); sentido: > < ou <>"""
    nos, setas = [no(612, 0, 440, h, *centro, 'forte')], []
    for lado, itens in ((0, esquerda), (1164, direita)):
        passo = (h + 28) / len(itens)
        for i, (titulo, texto, sentido, *est) in enumerate(itens):
            y, alto = round(i * passo), round(passo - 28)
            nos.append(no(lado, y, 500, alto, titulo, texto, est[0] if est else ''))
            a, b = ((500, 612) if lado == 0 else (1052, 1164)), y + alto // 2
            p = [(a[0], b), (a[1], b)]
            setas.append((p[::-1] if sentido == '<' else p, sentido == '<>'))
    return dict(alt=alt, h=h, nos=nos, setas=setas, rotulos=[])


def caminhos(alt, cima, baixo, servidor, aparelho, r):
    """Dois caminhos até o aparelho: direto (em cima) e por um servidor (embaixo)."""
    return dict(alt=alt, h=600, nos=[no(0, 0, 430, 260, *cima), no(0, 340, 430, 260, *baixo), no(617, 340, 430, 260, *servidor, 'ouro'), no(1234, 0, 430, 600, *aparelho, 'forte')],
                setas=[([(430, 130), (1234, 130)], True), ([(430, 470), (617, 470)], True), ([(1047, 470), (1234, 470)], True)],
                rotulos=[(832, 112, r[0], 'middle'), (832, 164, r[1], 'middle')])


DIAGRAMAS = {
    'arquitetura': leque('Mapa do HubWeb: o que conversa com o aparelho',
        [('Lista e dicas (JSON)', 'Dizem o que o aparelho mostra, permite e envia.', '>'),
         ('Telemetria, eventos e uso', 'Um endereço seu recebe tudo.', '<'),
         ('Identificação e notificações', 'Confere o crachá e manda avisos.', '<>'),
         ('Servidor do HubWeb', 'Opcional: chat e painel dos aparelhos de fora da rede.', '<>', 'ouro')],
        ('HubWeb no aparelho', 'Tela inicial com os sistemas\n\nCada sistema no WebView ou no Gecko\n\nSegurança e kiosk\n\nComandos e rotinas\n\nChat e painel próprios\n\nÚltima lista guardada, para seguir sem rede'),
        [('Sistemas web', 'Só os endereços permitidos abrem.', '>'),
         ('Navegador na mesma rede', 'Chat e gerência, direto no aparelho.', '<'),
         ('MDM', 'Opcional: entrega o endereço e o token da lista.', '<', 'ouro'),
         ('GitHub Releases', 'De onde vem a versão nova do app.', '<')]),
    'ciclo-da-lista': dict(alt='Da busca da lista até ela valer no aparelho', h=560,
        nos=[no(0, 0, 420, 560, 'Quando busca', 'Ao abrir o app\n\nAo voltar ao hub, se a lista pedir\n\nA cada 15 min com o app aberto\n\nA cada 6 h com o app fechado\n\nAo ligar o aparelho e depois de atualizar o app\n\nPelo botão ou por comando', 'calmo'),
             no(520, 0, 330, 250, 'Pede ao servidor', 'POST com nome, id, serial, modelo e versão do aparelho.'),
             no(950, 0, 330, 250, 'Confere', 'JSON válido e, se houver chave, a assinatura.'),
             no(1380, 0, 284, 250, 'Aplica', 'Vale na hora, sem reiniciar.', 'forte'),
             no(735, 340, 545, 220, 'Se algo falhar', 'Segue com a última lista válida e tenta de novo em cerca de 5 minutos.', 'ouro'),
             no(1380, 340, 284, 220, 'Guarda', 'Cifrada, com as 10 versões anteriores.')],
        setas=[([(420, 125), (520, 125)], False), ([(850, 125), (950, 125)], False), ([(1280, 125), (1380, 125)], False),
               ([(792, 250), (792, 340)], False), ([(1115, 250), (1115, 340)], False), ([(1522, 250), (1522, 340)], False)], rotulos=[]),
    'variaveis': leque('De onde vêm as variáveis e onde são usadas',
        [('Identificação', 'Crachá, matrícula e o que o seu servidor devolver.', '>'),
         ('Capturas das páginas', 'O login, a filial ou o pedido que está na tela.', '>'),
         ('Valores fixos da lista', 'O bloco variaveis: o valor de base.', '>'),
         ('Comando definirVariavel', 'Gravado à distância ou por rotina.', '>')],
        ('Variáveis do aparelho', 'O que um sistema informa, outro usa.\n\nTambém há as prontas: nome, IP, bateria, rede, posição, hora.\n\nAlternativa quando falta: {var:filial|"matriz"}'),
        [('Endereço inicial', 'Abre já na filial certa, com o usuário certo.', '>'),
         ('Cookies e localStorage', 'Entra no sistema sem digitar de novo.', '>'),
         ('Exigir para abrir', 'O WMS só abre depois do ERP.', '>'),
         ('Rodapé, avisos e condições', '“Bateria abaixo de 20%” vira um aviso.', '>')]),
    'comandos': leque('De onde vem um comando e para onde volta o resultado',
        [('Lista', 'Comandos por aparelho, grupo ou etiqueta.', '>'),
         ('Rotinas', 'Todo dia, numa data ou de tempos em tempos.', '>'),
         ('Painel e API do aparelho', 'Na hora, na mesma rede.', '>'),
         ('Painel e API do servidor', 'De fora da rede; pode esperar o aparelho voltar.', '>', 'ouro')],
        ('Aparelho', 'Confere se o comando é para ele\n\nConfere o perfil de quem mandou\n\nExecuta cada id uma vez só\n\nResponde: ok, andamento ou o motivo da falha'),
        [('Quem mandou', 'O resultado aparece no painel e na resposta da API.', '>'),
         ('Evento comando', 'Vai para o seu servidor.', '>'),
         ('Histórico do aparelho', 'Fica no Suporte e na gerência.', '>'),
         ('Telemetria', 'Último comando e próxima rotina.', '>')]),
    'gerencia': caminhos('Os dois caminhos da gerência',
        ('Na mesma rede', 'Navegador ou script abre o endereço do próprio aparelho.'),
        ('De qualquer lugar', 'Uma página com todos os aparelhos, ou a API de comandos.'),
        ('Servidor do HubWeb', 'O aparelho é quem conecta. Cada um precisa ser aprovado.'),
        ('Aparelho', 'Atende com o HubWeb na tela\n\nLimita o perfil de quem vem de fora\n\nAvisa na tela, se configurado\n\nRegistra quem fez o quê'),
        ('HTTPS, porta 8780', 'usuários, senhas e tokens da lista')),
    'conversa': caminhos('Os dois modos do chat',
        ('Na mesma rede', 'O navegador abre o endereço do coletor. Sem servidor.'),
        ('Central e outros sistemas', 'Painel com todos os coletores, ou API.'),
        ('Servidor do HubWeb', 'Canais compartilhados. Guarda a mensagem até o coletor voltar.'),
        ('Coletor', 'Canais, cada um com senha e visual\n\nChamados e respostas de um toque\n\nFaixa, som e vibração sem tirar o foco do sistema'),
        ('HTTP, porta 8765', 'canais do próprio coletor')),
    'seguranca': dict(alt='As conferências até a página abrir e o que protege o próprio app', h=640,
        nos=[no(i * 344, 0, 288, 330, t, x, '' if i < 4 else 'forte') for i, (t, x) in enumerate([
                ('1. Lugar', 'Rede Wi-Fi permitida e cerca geográfica.'), ('2. Aparelho', 'Sinais de root, emulador, depuração ou app adulterado.'),
                ('3. Pessoa', 'Crachá, matrícula, senha ou o seu servidor.'), ('4. Sistema', 'Horário, PIN e variáveis exigidas.'),
                ('5. Página', 'Só endereços permitidos, com HTTPS.')])]
            + [no(0, 420, 533, 220, 'Configurações trancadas', 'Senha, código do autenticador ou etiqueta impressa, com limite de erros.', 'calmo'),
               no(565, 420, 533, 220, 'Lista e segredos', 'Lista assinada. Token e lista cifrados com chave que não sai do aparelho.', 'calmo'),
               no(1130, 420, 534, 220, 'Tela', 'Kiosk, bloqueio à distância e captura de tela proibida.', 'calmo')],
        setas=[([(288 + i * 344, 165), (344 + i * 344, 165)], False) for i in range(4)], rotulos=[(0, 400, 'Protegem o próprio app:', 'start')]),
    'monitoramento': leque('O que o aparelho mede e para onde envia',
        [('Aparelho', 'Bateria, rede, posição, memória, relógio.', '>'),
         ('Sistemas', 'Tempo de uso, erros e lentidão.', '>'),
         ('Pessoas', 'Quem entrou, trocou ou saiu.', '>'),
         ('App', 'Lista em vigor, comandos, atualização, falhas.', '>')],
        ('HubWeb', 'Junta e envia só para os endereços da lista, por HTTPS\n\nA senha e o que a pessoa digita não são enviados\n\nBlocos que não interessam podem ficar de fora'),
        [('Telemetria', 'Retrato a cada N segundos. Sem rede, é descartada.', '>'),
         ('Eventos', 'Na hora. Sem rede, até 200 esperam na fila.', '>'),
         ('Registro de uso', 'Sessões detalhadas, guardadas até o servidor confirmar.', '>'),
         ('Webhooks', 'Avisos escolhidos para outros sistemas.', '>')]),
    'atualizacao': dict(alt='Como a versão nova do app chega ao aparelho', h=600,
        nos=[no(0, 0, 350, 260, 'Versão nova', 'Publicada no GitHub Releases do projeto.', 'calmo'),
             no(438, 0, 350, 260, 'É a vez deste?', 'Etapa, versão máxima, versão mínima e APK pedido.'),
             no(876, 0, 350, 260, 'Baixa e confere', 'HTTPS, SHA-256, pacote e a mesma assinatura.'),
             no(1314, 0, 350, 260, 'Device owner', 'Instala sozinho, com o hub na tela.', 'forte'),
             no(1314, 340, 350, 260, 'Aparelho comum', 'Mostra o aviso; a pessoa confirma.', 'forte'),
             no(0, 340, 1226, 260, 'Motor Gecko baixado à parte', 'Cerca de 90 MB, baixados à parte da Mozilla ou do seu servidor, só com espaço livre e em Wi-Fi.\nO arquivo tem o SHA-256 conferido. Atualizar o HubWeb só o baixa de novo quando muda a versão do Gecko.', 'ouro')],
        setas=[([(350, 130), (438, 130)], False), ([(788, 130), (876, 130)], False), ([(1226, 130), (1314, 130)], False),
               ([(1226, 130), (1270, 130), (1270, 470), (1314, 470)], False)], rotulos=[]),
    'motores': dict(alt='Como o app escolhe o motor de cada sistema', h=620,
        nos=[no(0, 230, 320, 160, 'motor do item', 'ou sistemas.motor', 'calmo'),
             no(440, 0, 320, 160, 'webview', 'O padrão.'), no(440, 230, 320, 160, 'auto', 'Decide por aparelho.'), no(440, 460, 320, 160, 'gecko', 'Firefox embutido.'),
             no(880, 230, 420, 160, 'WebView antigo?', 'Versão menor que webviewMinimo (80).'),
             no(880, 460, 420, 160, 'Dá para usar o Gecko?', 'Aparelho arm64 e motor instalado.'),
             no(1404, 0, 260, 390, 'WebView', 'O do Android, leve e rápido.', 'forte'), no(1404, 460, 260, 160, 'Gecko', 'Moderno em aparelho antigo.', 'forte')],
        setas=[([(320, 310), (440, 310)], False), ([(320, 310), (380, 310), (380, 80), (440, 80)], False), ([(320, 310), (380, 310), (380, 540), (440, 540)], False),
               ([(760, 80), (1404, 80)], False), ([(760, 310), (880, 310)], False), ([(760, 540), (880, 540)], False),
               ([(1300, 310), (1404, 310)], False), ([(1090, 390), (1090, 460)], False), ([(1300, 540), (1404, 540)], False),
               ([(1300, 500), (1352, 500), (1352, 350), (1404, 350)], False)],
        rotulos=[(1350, 296, 'não', 'middle'), (1106, 433, 'sim', 'start'), (1350, 574, 'sim', 'middle'), (1362, 440, 'não', 'start')]),
}


def navegador():
    for c in ('C:/Program Files/Google/Chrome/Application/chrome.exe', 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe', '/usr/bin/google-chrome', '/usr/bin/chromium'):
        if pathlib.Path(c).exists():
            return c
    sys.exit('Chrome ou Edge não encontrado')


if __name__ == '__main__':
    SAIDA.mkdir(parents=True, exist_ok=True)
    nav, escolha = navegador(), sys.argv[1:]
    with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as tmp:
        for nome, d in DIAGRAMAS.items():
            if escolha and nome not in escolha:
                continue
            f = pathlib.Path(tmp) / (nome + '.html')
            f.write_text('<!doctype html><meta charset="utf-8"><style>body{margin:0}svg{display:block}</style>' + svg(d), encoding='utf-8')
            png = SAIDA / (nome + '.png')
            subprocess.run([nav, '--headless=new', '--hide-scrollbars', '--no-first-run', f'--user-data-dir={tmp}/perfil', f'--window-size={W+64},{d["h"]+64}', f'--screenshot={png}', f.as_uri()], check=True, capture_output=True, timeout=40)
            Image.open(png).convert('RGB').quantize(64, dither=Image.Dither.NONE).save(png, optimize=True)
            print(nome, png.stat().st_size // 1024, 'KB')
