"""Cliente gráfico do chat: Tkinter, com Pillow para imagens animadas."""

import argparse
import html
import io
import json
import logging
import queue
import re
import socket
import ssl
import struct
import threading
import tkinter as tk
import urllib.request
import urllib.parse
from dataclasses import dataclass
from datetime import datetime, timezone
from html.parser import HTMLParser
from pathlib import Path
from tkinter import ttk
from uuid import uuid4
from PIL import Image, ImageTk, ImageSequence


LIMITE_QUADRO = 262144
LOG = logging.getLogger(__name__)
AVATARES = ("avatar.png", "menino.png", "menina.png")
CORES = {"Azul": "#175cd3", "Coral": "#d44b39", "Neutra": "#526175"}
CAMINHO_IMAGEM = re.compile(r"(?:emojis|stickers)/[A-Za-z0-9_-]{1,64}\.(?:png|gif)")
LIMITE_IMAGEM = 8 * 1024 * 1024


@dataclass(frozen=True)
class Recurso:
    categoria: str
    nome: str
    caminho: str
    largura: int
    altura: int
    selecionavel: bool

    def dimensoes(self):
        maximo = 128 if self.categoria.startswith("figurinha-") else 30
        fator = min(1, maximo / max(self.largura, self.altura))
        return max(1, int(self.largura * fator + .5)), max(1, int(self.altura * fator + .5))

    def imagem_html(self):
        w, h = self.dimensoes()
        return f"<img src='/figurinhas/{self.caminho}' width='{w}' height='{h}'>"


def ler_catalogo(dados):
    if len(dados) > 65536:
        raise ValueError("Catálogo excessivo")
    linhas = dados.decode("utf-8").splitlines()
    if not 2 <= len(linhas) <= 257 or linhas[0] != "chat-catalogo\t1":
        raise ValueError("Catálogo incompatível")
    recursos, ids, caminhos = [], set(), set()
    for linha in linhas[1:]:
        ident, categoria, nome, caminho, formato, w, h, valor, ativo = linha.split("\t")
        w, h = int(w), int(h)
        if (not re.fullmatch(r"[a-z0-9][a-z0-9-]{0,47}", ident) or ident in ids
                or not 1 <= len(nome) <= 60 or any(ord(c) < 32 or c in "<>" for c in nome)
                or ativo not in ("true", "false")):
            raise ValueError("Entrada de catálogo inválida")
        if categoria == "unicode":
            if caminho or formato != "unicode" or w or h or not valor or len(valor.encode('utf-16-le')) > 32 or any(ord(c) < 0x2000 for c in valor):
                raise ValueError("Emoji Unicode inválido")
            caminho = valor
        elif (categoria not in ("emoji-gif", "figurinha-gif", "figurinha-png")
              or not CAMINHO_IMAGEM.fullmatch(caminho) or formato not in ("png", "gif")
              or not categoria.endswith(formato) or not caminho.endswith('.' + formato)
              or ((categoria == "emoji-gif") != caminho.startswith("emojis/"))
              or valor or not 1 <= w <= 2048 or not 1 <= h <= 2048):
            raise ValueError("Imagem de catálogo inválida")
        if caminho in caminhos:
            raise ValueError("Recurso duplicado")
        ids.add(ident)
        caminhos.add(caminho)
        recursos.append(Recurso(categoria, nome, caminho, w, h, ativo == "true"))
    return recursos


def catalogo_local():
    # A mesma distribuição usada pelos clientes Java, também dentro do zipapp.
    import sys
    if Path(sys.argv[0]).suffix == '.pyz':
        import zipfile
        with zipfile.ZipFile(sys.argv[0]) as pacote:
            return pacote.read('catalogo.tsv')
    return (Path(__file__).resolve().parents[1] / 'Recursos_Figurinhas/figurinhas/catalogo.tsv').read_bytes()


def unidades_utf16(valor):
    return len(valor.encode('utf-16-le')) // 2


def cor_legivel(cor, fundo):
    nomes = {'navy': '#000080', 'tomato': '#ff6347', 'black': '#000000', 'DarkRed': '#8b0000', 'red': '#ff0000'}
    def rgb(valor):
        return tuple(int(valor[i:i+2], 16) for i in (1, 3, 5))
    def luminancia(cores):
        srgb = [c / 255 for c in cores]
        linear = [c / 12.92 if c <= .04045 else ((c + .055) / 1.055) ** 2.4 for c in srgb]
        return sum(c * peso for c, peso in zip(linear, (.2126, .7152, .0722)))
    original = rgb(nomes.get(cor, cor))
    base = luminancia(rgb(fundo))
    alvo = 255 if base < .18 else 0
    for etapa in range(21):
        mistura = tuple(round(c + (alvo-c) * etapa / 20) for c in original)
        luz = luminancia(mistura)
        if (max(base, luz) + .05) / (min(base, luz) + .05) >= 4.5:
            break
    return '#%02x%02x%02x' % mistura


def nova_mensagem(nome, texto, avatar="avatar.png", cor=CORES["Azul"], recurso=None):
    if avatar not in AVATARES or cor not in CORES.values() or not nome.strip() or unidades_utf16(nome) > 20:
        raise ValueError("Perfil inválido")
    if recurso is not None and (not recurso.selecionavel or recurso.categoria == "unicode"):
        raise ValueError("Imagem indisponível")
    if recurso is None and (not texto.strip() or unidades_utf16(texto) > 150):
        raise ValueError("Mensagem inválida")
    cabecalho = (f"<img src='/figurinhas/imagens/{avatar}' width='20' height='20'>"
                 f"<font color='{cor}'> {html.escape(nome)}</font>")
    corpo = "<br>" + recurso.imagem_html() if recurso else "<b> Fala: </b>" + html.escape(texto)
    return {
        "tipo": "mensagem",
        "remetente": nome,
        "destinatario": "todos",
        "conteudo": cabecalho + corpo + "<br>",
        "id": str(uuid4()),
        "timestamp": datetime.now(timezone.utc).isoformat().replace("+00:00", "Z"),
    }


def ler_bytes(conexao, tamanho):
    dados = bytearray()
    while len(dados) < tamanho:
        parte = conexao.recv(tamanho - len(dados))
        if not parte:
            raise EOFError("Conexão encerrada")
        dados.extend(parte)
    return bytes(dados)


def receber_mensagem(conexao):
    tamanho, = struct.unpack("!I", ler_bytes(conexao, 4))
    if not 0 < tamanho <= LIMITE_QUADRO:
        raise ValueError("Quadro inválido")
    mensagem = json.loads(ler_bytes(conexao, tamanho).decode("utf-8"))
    campos = ("tipo", "remetente", "destinatario", "conteudo", "id", "timestamp")
    if not isinstance(mensagem, dict) or any(
        not isinstance(mensagem.get(campo), str) for campo in campos
    ):
        raise ValueError("Mensagem inválida")
    if mensagem["tipo"] not in ("mensagem", "manutencao", "heartbeat", "confirmacao"):
        raise ValueError("Tipo desconhecido")
    return mensagem


class Cliente:
    def __init__(self, host, porta_envio, porta_recepcao, certificado,
                 url_figurinhas="https://localhost:8181/figurinhas",
                 interface="0.0.0.0", certificado_imagens=None,
                 host_reserva=None, porta_envio_reserva=6662, porta_recepcao_reserva=6661):
        self.host_reserva = host_reserva
        self.porta_envio_reserva = porta_envio_reserva
        self.porta_recepcao_reserva = porta_recepcao_reserva
        self.principal = (host, porta_envio, porta_recepcao)
        self.destino = self.principal
        self.tls = ssl.create_default_context(cafile=certificado)
        self.tls.minimum_version = ssl.TLSVersion.TLSv1_2
        self.url_figurinhas = url_figurinhas.rstrip("/")
        url = urllib.parse.urlsplit(self.url_figurinhas)
        if url.scheme != "https" or not url.hostname or url.username or url.password or url.query or url.fragment:
            raise ValueError("URL das figurinhas deve usar HTTPS sem credenciais, consulta ou fragmento")
        self.interface = interface
        self.tls_imagens = ssl.create_default_context(cafile=certificado_imagens)
        self.tls_imagens.minimum_version = ssl.TLSVersion.TLSv1_2

    def baixar(self, caminho, limite=LIMITE_IMAGEM):
        class SemRedirect(urllib.request.HTTPRedirectHandler):
            def redirect_request(self, *args, **kwargs):
                return None

        # Somente caminhos relativos da distribuição; nunca URLs vindas de mensagens.
        if not (caminho == "catalogo.tsv" or CAMINHO_IMAGEM.fullmatch(caminho)
                or caminho in {"imagens/" + a for a in AVATARES}
                or caminho in ("propagandas/1.png", "propagandas/2.png")):
            raise ValueError("Caminho de recurso inválido")
        opener = urllib.request.build_opener(urllib.request.HTTPSHandler(context=self.tls_imagens), SemRedirect())
        with opener.open(self.url_figurinhas + "/" + caminho, timeout=5) as resposta:
            dados = resposta.read(limite + 1)
        if len(dados) > limite:
            raise ValueError("Recurso excessivo")
        return dados

    def receber_publicidade(self, eventos, parar):
        try:
            with socket.socket(socket.AF_INET, socket.SOCK_DGRAM, socket.IPPROTO_UDP) as receptor:
                receptor.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
                receptor.bind(("", 6789))
                receptor.setsockopt(socket.IPPROTO_IP, socket.IP_ADD_MEMBERSHIP,
                                    socket.inet_aton("239.255.42.42") + socket.inet_aton(self.interface))
                receptor.settimeout(1)
                atual = None
                while not parar.is_set():
                    try:
                        dados, _ = receptor.recvfrom(16)
                        if dados not in (b"1", b"2") or dados == atual:
                            continue
                        imagem = self.baixar("propagandas/" + dados.decode("ascii") + ".png", 1024 * 1024)
                        eventos.put(("publicidade", imagem))
                        atual = dados
                    except socket.timeout:
                        continue
                    except (OSError, ValueError) as erro:
                        LOG.warning("Publicidade não carregada: %s", erro)
        except OSError as erro:
            LOG.warning("Multicast indisponível: %s", erro)
            eventos.put(("publicidade-indisponivel",))

    @property
    def porta_envio(self):
        return self.destino[1]

    def conectar(self, porta, host=None):
        host = host or self.destino[0]
        conexao = socket.create_connection((host, porta), timeout=5)
        try:
            return self.tls.wrap_socket(conexao, server_hostname=host)
        except Exception:
            conexao.close()
            raise

    # Mesmo enquadramento do Java: comprimento em ordem de rede seguido do JSON UTF-8.
    def enviar(self, mensagem):
        dados = json.dumps(mensagem, ensure_ascii=False).encode("utf-8")
        if not 0 < len(dados) <= LIMITE_QUADRO:
            raise ValueError("Mensagem muito grande")
        host, envio, _ = self.destino
        with self.conectar(envio, host) as conexao:
            conexao.settimeout(15)
            conexao.sendall(struct.pack("!I", len(dados)) + dados)
            confirmacao = receber_mensagem(conexao)
            if confirmacao["tipo"] != "confirmacao" or confirmacao["id"] != mensagem["id"]:
                raise OSError("Envio não confirmado pelo Middleware")

    # A leitura contínua alimenta a interface por eventos e tenta reconectar após falhas.
    def receber(self, eventos, parar):
        usando_reserva = False
        reserva_confirmada = False
        while not parar.is_set():
            estado = "Desconectado · reconectando…"
            try:
                host, _, recepcao = self.destino
                with self.conectar(recepcao, host) as conexao:
                    conexao.settimeout(20)
                    if usando_reserva:
                        reserva_confirmada = True
                    eventos.put(("estado", True, "Conectado · reserva B · TLS" if usando_reserva else "Conectado · TLS"))
                    while not parar.is_set():
                        mensagem = receber_mensagem(conexao)
                        if mensagem["tipo"] == "heartbeat":
                            continue
                        if mensagem["tipo"] == "manutencao":
                            estado = "Middleware em manutenção · reconectando…"
                            break
                        eventos.put(("mensagem", mensagem))
            except ssl.SSLCertVerificationError as erro:
                estado = "Certificado TLS inválido ou nome incompatível"
                LOG.warning("Verificação TLS: %s", erro)
            except (OSError, EOFError, ValueError) as erro:
                LOG.debug("Recepção interrompida: %s", erro)
            eventos.put(("estado", False, estado))
            if self.host_reserva and not reserva_confirmada:
                usando_reserva = not usando_reserva
                self.destino = (
                    (self.host_reserva, self.porta_envio_reserva, self.porta_recepcao_reserva)
                    if usando_reserva else self.principal
                )
            parar.wait(1)


class TextoMensagem(HTMLParser):
    """Converte o conteúdo visual compartilhado em texto seguro para Tkinter."""

    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.partes = []

    def handle_data(self, data):
        self.partes.append(data)

    def handle_starttag(self, tag, attrs):
        if tag == "br":
            self.partes.append("\n")
        elif tag == "img":
            src = dict(attrs).get("src") or ""
            if src.startswith(("/figurinhas/stickers/", "/figurinhas/emojis/")):
                self.partes.append(" [imagem: " + src.rsplit("/", 1)[-1] + "] ")


def texto_exibicao(conteudo):
    parser = TextoMensagem()
    parser.feed(conteudo)
    parser.close()
    return "".join(parser.partes).strip()


class CorpoMensagem(HTMLParser):
    """Extrai somente texto e imagens locais conhecidas; nunca executa HTML."""

    def __init__(self, caminhos):
        super().__init__(convert_charrefs=True)
        self.caminhos = caminhos
        self.partes = []

    def handle_data(self, data):
        if self.partes and isinstance(self.partes[-1], str):
            self.partes[-1] += data
        else:
            self.partes.append(data)

    def handle_starttag(self, tag, attrs):
        if tag == "br":
            self.handle_data("\n")
        elif tag == "img":
            src = dict(attrs).get("src") or ""
            caminho = src.removeprefix("/figurinhas/")
            if src.startswith("/figurinhas/") and caminho in self.caminhos:
                self.partes.append(self.caminhos[caminho])


CABECALHO = re.compile(
    r"^<img src=['\"]/figurinhas/imagens/(avatar\.png|menino\.png|menina\.png)['\"] width=['\"](?:20|30)['\"] height=['\"](?:20|30)['\"]>"
    r"<font(?: size=['\"][+]?[12]['\"])? color=['\"](#[0-9a-fA-F]{6}|navy|tomato|black|DarkRed|red)['\"](?: size=['\"][+]?[12]['\"])?>(<b>[^<]*</b>|[^<]*)</font>"
)


def interpretar_mensagem(mensagem, caminhos):
    conteudo = mensagem['conteudo']
    nome, avatar, cor = mensagem['remetente'], 'avatar.png', '#526175'
    legado = nome == 'legado' and mensagem.get('timestamp') == '1970-01-01T00:00:00Z'
    cabecalho = CABECALHO.match(conteudo)
    if cabecalho:
        avatar, cor, nome_html = cabecalho.groups()
        if legado:
            nome = html.unescape(nome_html[3:-4] if nome_html.startswith('<b>') else nome_html.removeprefix(' '))
        conteudo = conteudo[cabecalho.end():]
        if conteudo.startswith('Diz: '):
            conteudo = conteudo[5:]
        elif conteudo.startswith('<b> Fala: </b>'):
            conteudo = conteudo[len('<b> Fala: </b>'):]
        elif conteudo.startswith('<br>'):
            conteudo = conteudo[4:]
    else:
        antigo = re.match(r'^<b>([^<]*)</b> Diz: ', conteudo)
        if antigo:
            if legado:
                nome = html.unescape(antigo.group(1))
            conteudo = conteudo[antigo.end():]
    parser = CorpoMensagem(caminhos)
    parser.feed(conteudo)
    parser.close()
    partes = [p.strip('\n') if isinstance(p, str) else p for p in parser.partes]
    return nome, avatar, cor, [p for p in partes if p != '']


def quadros_imagem(dados, tamanho):
    """Pillow compõe frames/disposal e lê a duração real; Tk recebe imagens RGBA."""
    with Image.open(io.BytesIO(dados)) as imagem:
        if imagem.format not in ('PNG', 'GIF') or max(imagem.size) > 2048 or imagem.n_frames > 500:
            raise ValueError('Formato ou dimensões não suportados')
        quadros = []
        for quadro in ImageSequence.Iterator(imagem):
            frame = quadro.convert('RGBA')
            frame.thumbnail(tamanho, Image.Resampling.LANCZOS)
            quadros.append((frame, max(20, min(10000, quadro.info.get('duration', 100) or 100))))
        return quadros


class Imagens:
    """Carrega fora da UI; cada recurso/tamanho tem um relógio de GIF compartilhado."""

    def __init__(self, raiz, cliente, eventos, parar):
        self.raiz, self.cliente, self.eventos = raiz, cliente, eventos
        self.parar = parar
        self.fila = queue.Queue()
        self.cache = {}
        self.widgets = {}
        self.animacoes = set()
        self.carregando = set()
        for _ in range(3):
            threading.Thread(target=self.carregar, daemon=True).start()

    def carregar(self):
        while not self.parar.is_set():
            try:
                chave = self.fila.get(timeout=1)
            except queue.Empty:
                continue
            try:
                dados = self.cliente.baixar(chave[0])
                quadros = quadros_imagem(dados, chave[1])
                self.eventos.put(('imagem', chave, quadros))
            except (OSError, ValueError, Image.DecompressionBombError) as erro:
                LOG.warning('Imagem indisponível (%s): %s', chave[0], erro)
                self.eventos.put(('imagem', chave, None))

    def mostrar(self, widget, caminho, tamanho, pronto=None):
        chave = caminho, tamanho
        ativos = [(w, cb) for w, cb in self.widgets.get(chave, []) if w.winfo_exists()]
        self.widgets[chave] = ativos + [(widget, pronto)]
        if self.cache.get(chave):
            self.atualizar_widget(widget, self.cache[chave][0][0])
            if pronto:
                pronto(True)
            if len(self.cache[chave]) > 1 and chave not in self.animacoes:
                self.animar(chave, 0)
        elif chave not in self.carregando:
            self.carregando.add(chave)
            self.fila.put(chave)

    @staticmethod
    def atualizar_widget(widget, imagem):
        if isinstance(widget, ttk.Button):
            widget.configure(image=imagem)
        else:
            widget.configure(image=imagem, text='')

    def receber(self, chave, quadros):
        self.carregando.discard(chave)
        self.cache[chave] = [(ImageTk.PhotoImage(frame, master=self.raiz), tempo) for frame, tempo in quadros] if quadros else None
        for widget, pronto in self.widgets.get(chave, []):
            if widget.winfo_exists():
                if pronto:
                    pronto(bool(quadros))
                elif not quadros:
                    widget.configure(text='×')
        if quadros:
            self.animar(chave, 0)
        else:
            self.widgets.pop(chave, None)

    def animar(self, chave, indice):
        quadros = self.cache[chave]
        imagem, tempo = quadros[indice]
        ativos = []
        for widget, pronto in self.widgets.get(chave, []):
            if widget.winfo_exists():
                self.atualizar_widget(widget, imagem)
                ativos.append((widget, pronto))
        self.widgets[chave] = ativos
        if ativos and len(quadros) > 1:
            self.animacoes.add(chave)
            self.raiz.after(tempo, self.animar, chave, (indice + 1) % len(quadros))
        else:
            self.animacoes.discard(chave)


class Chat:
    def __init__(self, raiz, cliente):
        self.raiz = raiz
        self.cliente = cliente
        self.eventos = queue.Queue()
        self.parar = threading.Event()
        self.vistos = set()
        self.mensagens = []
        self.baloes = []
        self.conectado = False
        self.pendente = None
        self.tema = 'escuro'
        self.perfil = None
        self.catalogo_disponivel = False
        self.carregando_catalogo = False
        self.recursos = []
        self.caminhos = {}
        self.seletor = None
        self.botoes_imagem = {}
        self.imagens = Imagens(raiz, cliente, self.eventos, self.parar)
        try:
            self.dados_catalogo = catalogo_local()
            self.recursos = ler_catalogo(self.dados_catalogo)
            self.caminhos = {r.caminho: r for r in self.recursos if r.categoria != 'unicode'}
        except (OSError, ValueError) as erro:
            self.dados_catalogo = None
            LOG.error('Catálogo local indisponível: %s', erro)
        raiz.title('Chat · Entrar · Python')
        raiz.geometry('560x620')
        self.estilo = ttk.Style(raiz)
        self.estilo.theme_use('clam')
        self.aplicar_tema()
        self.mostrar_login()
        # A geometria pedida pelos controles inclui a escala de fontes do Windows.
        raiz.update_idletasks()
        largura = max(440, self.login.winfo_reqwidth() + 44)
        altura = max(620, self.login.winfo_reqheight() + 64)
        raiz.minsize(largura, altura)
        raiz.geometry(f'{max(560, largura)}x{altura}')
        self.verificar_catalogo()
        raiz.protocol("WM_DELETE_WINDOW", self.fechar)
        raiz.after(100, self.processar_eventos)

    def aplicar_tema(self):
        self.paleta = ({'fundo': '#101419', 'superficie': '#181e26', 'elevado': '#222b36',
                        'campo': '#111820', 'texto': '#e9eef5', 'secundario': '#adb8c7',
                        'propria': '#1b3048', 'azul': '#6aaeff', 'erro': '#ffb4aa'} if self.tema == 'escuro'
                       else {'fundo': '#f3f5f7', 'superficie': '#ffffff', 'elevado': '#e9eef4',
                             'campo': '#f3f5f7', 'texto': '#17212d', 'secundario': '#526175',
                             'propria': '#dceafa', 'azul': '#175cd3', 'erro': '#a3271c'})
        p = self.paleta
        self.raiz.configure(bg=p['fundo'])
        self.estilo.configure('.', font=('Segoe UI', 11), background=p['superficie'], foreground=p['texto'])
        self.estilo.configure('TFrame', background=p['superficie'])
        self.estilo.configure('Fundo.TFrame', background=p['fundo'])
        self.estilo.configure('TLabel', background=p['superficie'], foreground=p['texto'])
        self.estilo.configure('Secundario.TLabel', foreground=p['secundario'])
        self.estilo.configure('Erro.TLabel', foreground=p['erro'])
        self.estilo.configure('TEntry', fieldbackground=p['campo'], foreground=p['texto'], insertcolor=p['texto'], padding=8)
        self.estilo.configure('TButton', background=p['elevado'], foreground=p['texto'], padding=(12, 8))
        self.estilo.map('TButton', background=[('active', p['campo'])], foreground=[('disabled', p['secundario'])])
        self.estilo.configure('Acao.TButton', background='#246bd1', foreground='white', padding=(16, 9), font=('Segoe UI', 11, 'bold'))
        self.estilo.map('Acao.TButton', background=[('disabled', p['elevado']), ('active', '#175cd3')], foreground=[('disabled', p['secundario'])])
        self.estilo.configure('TRadiobutton', background=p['superficie'], foreground=p['texto'], padding=6)
        self.estilo.map('TRadiobutton', background=[('active', p['elevado']), ('selected', p['elevado'])])
        self.estilo.configure('TNotebook', background=p['superficie'])
        self.estilo.configure('TNotebook.Tab', padding=(16, 8))
        self.estilo.map('TNotebook.Tab', background=[('selected', p['elevado'])], foreground=[('selected', p['azul'])])
        if self.perfil:
            self.historico.configure(background=p['fundo'])
            self.lista.configure(background=p['fundo'])
            self.inicio_sala.configure(background=p['fundo'], foreground=p['secundario'])
            for linha, balao, propria, cor, meta, filhos in self.baloes:
                self.tematizar_balao(linha, balao, propria, cor, meta, filhos)

    def alternar_tema(self):
        self.tema = 'claro' if self.tema == 'escuro' else 'escuro'
        self.aplicar_tema()

    def mostrar_login(self):
        self.login = ttk.Frame(self.raiz, padding=28)
        self.login.pack(fill='both', expand=True, padx=22, pady=20)
        topo = ttk.Frame(self.login)
        topo.pack(fill='x')
        ttk.Label(topo, text='CHAT  •  PYTHON', style='Secundario.TLabel', font=('Segoe UI', 10, 'bold')).pack(side='left')
        ttk.Button(topo, text='◐  Tema', command=self.alternar_tema).pack(side='right')
        ttk.Label(self.login, text='Entre na conversa', font=('Segoe UI', 24, 'bold')).pack(anchor='w', pady=(16, 6))
        ttk.Label(self.login, text='Escolha como você aparecerá na sala.', style='Secundario.TLabel').pack(anchor='w', pady=(0, 20))
        ttk.Label(self.login, text='Apelido').pack(anchor='w')
        self.nome = ttk.Entry(self.login, exportselection=False)
        self.nome.pack(fill='x', pady=(6, 14))
        self.nome.bind('<Return>', self.entrar)
        self.avatar = tk.StringVar(master=self.raiz, value='avatar.png')
        self.cor = tk.StringVar(master=self.raiz, value=CORES['Azul'])
        ttk.Label(self.login, text='Avatar').pack(anchor='w')
        avatares = ttk.Frame(self.login)
        avatares.pack(fill='x', pady=(5, 12))
        for avatar, nome in zip(AVATARES, ('Padrão', 'Menino', 'Menina')):
            grupo = ttk.Frame(avatares)
            grupo.pack(side='left', fill='x', expand=True)
            quadro = ttk.Frame(grupo, width=48, height=48)
            quadro.pack(pady=(4, 0))
            quadro.pack_propagate(False)
            legenda = ttk.Label(quadro, text='…', anchor='center')
            legenda.pack(fill='both', expand=True)
            self.imagens.mostrar(legenda, 'imagens/' + avatar, (48, 48))
            ttk.Radiobutton(grupo, text=nome, variable=self.avatar, value=avatar).pack()
        ttk.Label(self.login, text='Cor do apelido').pack(anchor='w')
        cores = ttk.Frame(self.login)
        cores.pack(fill='x', pady=6)
        for nome, cor in CORES.items():
            ttk.Radiobutton(cores, text=nome, variable=self.cor, value=cor).pack(side='left', expand=True, fill='x')
        self.aviso_login = ttk.Label(self.login, text='', style='Erro.TLabel', wraplength=340)
        self.aviso_login.pack(fill='x', pady=(6, 0))
        self.botao_entrar = ttk.Button(self.login, text='Entrar na sala  →', style='Acao.TButton', command=self.entrar)
        self.botao_entrar.pack(fill='x', pady=(12, 0))
        self.nome.focus_set()

    def entrar(self, _evento=None):
        nome = self.nome.get().strip()
        if not nome or unidades_utf16(nome) > 20 or any(ord(c) < 32 or 127 <= ord(c) <= 159 for c in nome):
            self.aviso_login.configure(text='Informe um apelido de até 20 caracteres, sem controles.')
            self.nome.focus_set()
            return
        self.perfil = nome, self.avatar.get(), self.cor.get()
        self.login.destroy()
        self.raiz.title('Chat · Python')
        self.raiz.geometry('760x600')
        self.raiz.minsize(420, 390)
        self.mostrar_conversa()
        threading.Thread(target=self.cliente.receber, args=(self.eventos, self.parar), daemon=True).start()
        threading.Thread(target=self.cliente.receber_publicidade, args=(self.eventos, self.parar), daemon=True).start()

    def verificar_catalogo(self):
        if self.carregando_catalogo or self.dados_catalogo is None:
            return
        self.carregando_catalogo = True
        self.catalogo_disponivel = False
        def conferir():
            try:
                disponivel = self.cliente.baixar('catalogo.tsv', 65536) == self.dados_catalogo
            except (OSError, ValueError) as erro:
                LOG.warning('Catálogo publicado indisponível: %s', erro)
                disponivel = False
            self.eventos.put(('catalogo', disponivel))
        threading.Thread(target=conferir, daemon=True).start()

    def mostrar_conversa(self):
        painel = ttk.Frame(self.raiz)
        painel.pack(fill='both', expand=True)
        painel.columnconfigure(0, weight=1)
        painel.rowconfigure(2, weight=1)
        topo = ttk.Frame(painel, padding=(16, 10))
        topo.grid(row=0, column=0, sticky='ew')
        topo.columnconfigure(0, weight=1)
        titulo = ttk.Frame(topo)
        titulo.grid(row=0, column=0, sticky='ew')
        ttk.Label(titulo, text='Sala de conversa', font=('Segoe UI', 15, 'bold')).pack(anchor='w')
        self.estado = ttk.Label(titulo, text='Conectando…', style='Secundario.TLabel', font=('Segoe UI', 10))
        self.estado.pack(anchor='w')
        ttk.Button(topo, text='◐  Tema', command=self.alternar_tema).grid(row=0, column=3, padx=(8, 0))
        ttk.Label(topo, text=self.perfil[0], font=('Segoe UI', 10, 'bold'), width=12).grid(row=0, column=2, padx=(6, 0))
        avatar = ttk.Label(topo, text='…')
        avatar.grid(row=0, column=1)
        self.imagens.mostrar(avatar, 'imagens/' + self.perfil[1], (30, 30))
        area_publicidade = ttk.Frame(painel, height=72)
        area_publicidade.grid(row=1, column=0, sticky='ew')
        area_publicidade.pack_propagate(False)
        self.publicidade = ttk.Label(area_publicidade, text='Publicidade', anchor='center', style='Secundario.TLabel')
        self.publicidade.pack(fill='both', expand=True)

        conversa = ttk.Frame(painel)
        conversa.grid(row=2, column=0, sticky='nsew')
        self.historico = tk.Canvas(conversa, bg=self.paleta['fundo'], highlightthickness=0, yscrollincrement=1)
        barra = ttk.Scrollbar(conversa, orient='vertical', command=self.historico.yview)
        barra.pack(side='right', fill='y')
        self.historico.pack(side='left', fill='both', expand=True)
        self.historico.configure(yscrollcommand=lambda inicio, fim: self.reportar_rolagem(barra, inicio, fim))
        self.lista = tk.Frame(self.historico, bg=self.paleta['fundo'])
        self.janela_lista = self.historico.create_window(0, 0, anchor='nw', window=self.lista)
        self.inicio_sala = tk.Label(self.lista, text='Sala de conversa', bg=self.paleta['fundo'], fg=self.paleta['secundario'], font=('Segoe UI', 10))
        self.inicio_sala.pack(pady=(14, 8))
        self.lista.bind('<Configure>', self.recalcular_rolagem)
        self.historico.bind('<Configure>', self.redimensionar)
        self.raiz.bind('<MouseWheel>', self.rolar)
        rodape = ttk.Frame(painel, padding=(16, 8))
        rodape.grid(row=3, column=0, sticky='ew')
        self.novas = ttk.Button(rodape, text='↓ Novas mensagens', command=self.ir_ao_fim)
        self.aviso = ttk.Label(rodape, text='', style='Secundario.TLabel', wraplength=420, font=('Segoe UI', 10))
        self.aviso.pack(fill='x', pady=(0, 4))
        compositor = ttk.Frame(rodape)
        compositor.pack(fill='x')
        ttk.Button(compositor, text='☺  Emojis', command=self.abrir_seletor).pack(side='left', padx=(0, 8))
        self.texto = ttk.Entry(compositor, exportselection=False)
        self.texto.pack(side='left', fill='x', expand=True, padx=(0, 8))
        self.texto.bind('<Return>', self.enviar)
        self.botao = ttk.Button(compositor, text='Enviar  ➤', command=self.enviar, style='Acao.TButton', state='disabled')
        self.botao.pack(side='right')
        self.texto.focus_set()

    def perto_do_fim(self):
        limites = self.historico.bbox(self.janela_lista)
        return not limites or limites[3] - (self.historico.canvasy(0) + self.historico.winfo_height()) < 80

    def recalcular_rolagem(self, _evento=None):
        self.historico.configure(scrollregion=self.historico.bbox(self.janela_lista))

    def reportar_rolagem(self, barra, inicio, fim):
        barra.set(inicio, fim)
        if hasattr(self, 'novas') and self.perto_do_fim():
            self.novas.pack_forget()

    def redimensionar(self, evento):
        seguir = self.perto_do_fim()
        self.historico.itemconfigure(self.janela_lista, width=evento.width)
        largura = max(130, min(630, int(evento.width * .72) - 24))
        for _, _, _, _, _, filhos in self.baloes:
            for item in filhos:
                if isinstance(item, tk.Label) and item.winfo_pixels(item.cget('wraplength')) > 0:
                    item.configure(wraplength=largura)
        if seguir:
            self.raiz.after_idle(self.ir_ao_fim)

    def rolar(self, evento):
        widget = evento.widget
        while widget is not None:
            if widget == self.historico:
                self.historico.yview_scroll(-int(evento.delta / 120) * 48, 'units')
                if self.perto_do_fim():
                    self.novas.pack_forget()
                return 'break'
            widget = getattr(widget, 'master', None)

    def ir_ao_fim(self):
        self.recalcular_rolagem()
        self.historico.yview_moveto(1)
        self.novas.pack_forget()

    def tematizar_balao(self, linha, balao, propria, cor, meta, filhos):
        p = self.paleta
        bg = p['propria'] if propria else p['superficie']
        linha.configure(bg=p['fundo'])
        balao.configure(bg=bg)
        for widget in filhos:
            widget.configure(bg=bg)
            if isinstance(widget, tk.Label):
                widget.configure(fg=p['texto'])
        meta.configure(fg=cor_legivel(cor, bg))

    def inserir_mensagem(self, mensagem):
        seguir = self.perto_do_fim()
        posicao = self.historico.canvasy(0)
        nome, avatar, cor, partes = interpretar_mensagem(mensagem, self.caminhos)
        propria = nome == self.perfil[0]
        linha = tk.Frame(self.lista)
        linha.pack(fill='x', padx=16, pady=5)
        balao = tk.Frame(linha, padx=12, pady=8)
        balao.pack(side='right' if propria else 'left', anchor='e' if propria else 'w')
        cabecalho = tk.Frame(balao)
        cabecalho.pack(anchor='w', fill='x', pady=(0, 4))
        area_avatar = tk.Frame(cabecalho, width=30, height=30)
        area_avatar.pack(side='left')
        area_avatar.pack_propagate(False)
        foto = tk.Label(area_avatar, text='…', borderwidth=0)
        foto.pack(fill='both', expand=True)
        self.imagens.mostrar(foto, 'imagens/' + avatar, (30, 30))
        meta = tk.Label(cabecalho, text=nome + ('  •  Você' if propria else ''), font=('Segoe UI', 10, 'bold'))
        meta.pack(side='left', padx=(6, 0))
        filhos = [cabecalho, area_avatar, foto, meta]
        for parte in partes:
            if isinstance(parte, str):
                corpo = tk.Label(balao, text=parte, font=('Segoe UI', 12), justify='left', anchor='w',
                                 wraplength=max(130, min(630, int(self.historico.winfo_width() * .72) - 24)))
                corpo.pack(anchor='w')
                filhos.append(corpo)
            else:
                w, h = parte.dimensoes()
                quadro = tk.Frame(balao, width=w, height=h)
                quadro.pack(anchor='w')
                quadro.pack_propagate(False)
                foto = tk.Label(quadro, text='…')
                foto.pack(fill='both', expand=True)
                self.imagens.mostrar(foto, parte.caminho, (w, h))
                filhos.extend((quadro, foto))
        self.tematizar_balao(linha, balao, propria, cor, meta, filhos)
        self.baloes.append((linha, balao, propria, cor, meta, filhos))
        self.mensagens.append(mensagem)
        self.lista.update_idletasks()
        self.recalcular_rolagem()
        if seguir:
            self.ir_ao_fim()
        else:
            altura = self.historico.bbox(self.janela_lista)[3]
            self.historico.yview_moveto(posicao / max(1, altura))
            self.novas.pack(before=self.aviso, pady=(0, 5))

    def abrir_seletor(self):
        if self.seletor and self.seletor.winfo_exists():
            self.fechar_seletor()
            return
        self.verificar_catalogo()
        self.seletor = tk.Toplevel(self.raiz)
        self.seletor.title('Emojis e figurinhas')
        self.seletor.transient(self.raiz)
        self.seletor.resizable(False, False)
        self.seletor.protocol('WM_DELETE_WINDOW', self.fechar_seletor)
        self.seletor.bind('<Escape>', lambda _: self.fechar_seletor())
        abas = ttk.Notebook(self.seletor)
        abas.pack(fill='both', expand=True, padx=8, pady=8)
        self.botoes_imagem = {}
        for titulo in ('Emojis', 'Figurinhas'):
            area = ttk.Frame(abas, padding=6)
            abas.add(area, text=titulo)
            n = 0
            for recurso in self.recursos:
                if not recurso.selecionavel or (titulo == 'Figurinhas') != recurso.categoria.startswith('figurinha-'):
                    continue
                if recurso.categoria == 'unicode':
                    botao = ttk.Button(area, text=recurso.caminho, width=4, command=lambda r=recurso: self.inserir_emoji(r.caminho))
                else:
                    botao = ttk.Button(area, text=recurso.nome, compound='top', width=10, state='disabled', command=lambda r=recurso: self.enviar_imagem(r))
                    self.botoes_imagem[botao] = False
                    w, h = recurso.dimensoes()
                    fator = min(1, 60 / max(w, h))
                    self.imagens.mostrar(botao, recurso.caminho, (max(1, int(w*fator)), max(1, int(h*fator))),
                                         lambda ok, b=botao: self.miniatura_pronta(b, ok))
                botao.grid(row=n // 4, column=n % 4, padx=3, pady=3, sticky='nsew')
                n += 1
        self.estado_catalogo = ttk.Label(self.seletor, text='', style='Secundario.TLabel', wraplength=360)
        self.estado_catalogo.pack(fill='x', padx=12, pady=(0, 8))
        self.atualizar_botao()

    def miniatura_pronta(self, botao, ok):
        self.botoes_imagem[botao] = ok
        self.atualizar_botao()

    def fechar_seletor(self):
        if self.seletor and self.seletor.winfo_exists():
            self.seletor.destroy()
        self.seletor = None
        self.botoes_imagem = {}
        self.texto.focus_set()

    def inserir_emoji(self, emoji):
        if self.pendente:
            return
        inicio, fim = self.intervalo_texto()
        valor = self.texto.get()
        # Índices Tcl devem seguir o widget mesmo quando um emoji usa dois code units.
        selecao = self.raiz.tk.call('string', 'range', valor, inicio, fim - 1)
        if unidades_utf16(valor) - unidades_utf16(selecao) + unidades_utf16(emoji) > 150:
            self.aviso.configure(text='Limite de 150 caracteres atingido.')
            return
        self.texto.delete(inicio, fim)
        self.texto.insert(inicio, emoji)
        self.texto.icursor(inicio + int(self.raiz.tk.call('string', 'length', emoji)))
        self.fechar_seletor()

    def intervalo_texto(self):
        if self.texto.selection_present():
            return self.texto.index('sel.first'), self.texto.index('sel.last')
        posicao = self.texto.index('insert')
        return posicao, posicao

    def atualizar_botao(self):
        if not self.perfil:
            return
        livre = self.conectado and self.pendente is None
        self.botao.configure(state='normal' if livre else 'disabled')
        for botao, pronto in self.botoes_imagem.items():
            if botao.winfo_exists():
                botao.configure(state='normal' if livre and pronto and self.catalogo_disponivel else 'disabled')
        if self.seletor and self.seletor.winfo_exists() and hasattr(self, 'estado_catalogo') and self.estado_catalogo.winfo_exists():
            self.estado_catalogo.configure(text='' if self.catalogo_disponivel else
                                             'Verificando catálogo…' if self.carregando_catalogo else 'Catálogo indisponível; imagens bloqueadas.')

    def enviar(self, _evento=None):
        self.iniciar_envio(self.texto.get().strip(), None)

    def enviar_imagem(self, recurso):
        if not self.catalogo_disponivel or not recurso.selecionavel:
            return
        self.fechar_seletor()
        self.iniciar_envio('', recurso)

    def iniciar_envio(self, texto, recurso):
        if not self.conectado or self.pendente is not None:
            return
        if any(ord(c) < 32 or 127 <= ord(c) <= 159 for c in texto):
            self.aviso.configure(text='Mensagem contém caracteres de controle.')
            return
        try:
            nome, avatar, cor = self.perfil
            mensagem = nova_mensagem(nome, texto, avatar, cor, recurso)
        except ValueError:
            self.aviso.configure(text='Informe uma mensagem de até 150 caracteres.')
            return
        self.pendente = mensagem["id"]
        self.envio_texto = recurso is None
        if self.envio_texto:
            self.texto.configure(state='disabled')
        self.atualizar_botao()
        self.aviso.configure(text="Aguardando a mensagem no histórico…")
        threading.Thread(target=self.enviar_rede, args=(mensagem,), daemon=True).start()
        self.raiz.after(12000, lambda: self.finalizar_envio(mensagem["id"], False))

    def enviar_rede(self, mensagem):
        try:
            self.cliente.enviar(mensagem)
        except (OSError, ValueError) as erro:
            LOG.warning('Envio não confirmado: %s', erro)
            self.eventos.put(("falha", mensagem["id"]))

    def finalizar_envio(self, identificador, confirmado):
        if self.pendente != identificador:
            return
        self.pendente = None
        if self.envio_texto:
            self.texto.configure(state="normal")
            if confirmado:
                self.texto.delete(0, "end")
        self.aviso.configure(text="Mensagem confirmada no histórico." if confirmado else
                             "Envio não confirmado. Confira a conversa antes de tentar novamente.")
        self.atualizar_botao()

    def processar_eventos(self):
        for _ in range(100):
            try:
                evento = self.eventos.get_nowait()
            except queue.Empty:
                break
            if evento[0] == "estado":
                self.conectado = evento[1]
                self.estado.configure(text=evento[2])
                self.atualizar_botao()
            elif evento[0] == "falha":
                self.finalizar_envio(evento[1], False)
            elif evento[0] == "publicidade":
                try:
                    quadro = quadros_imagem(evento[1], (320, 64))[0][0]
                    self.imagem_publicidade = ImageTk.PhotoImage(quadro, master=self.raiz)
                    self.publicidade.configure(image=self.imagem_publicidade, text="")
                except (OSError, ValueError, tk.TclError) as erro:
                    LOG.warning('Publicidade não exibida: %s', erro)
                    self.publicidade.configure(text="Imagem indisponível")
            elif evento[0] == "publicidade-indisponivel":
                self.publicidade.configure(text="Publicidade indisponível")
            elif evento[0] == "mensagem":
                mensagem = evento[1]
                identificador = mensagem["id"]
                if identificador not in self.vistos:
                    self.vistos.add(identificador)
                    self.inserir_mensagem(mensagem)
                self.finalizar_envio(identificador, True)
            elif evento[0] == 'catalogo':
                self.catalogo_disponivel = evento[1]
                self.carregando_catalogo = False
                self.atualizar_botao()
            elif evento[0] == 'imagem':
                self.imagens.receber(evento[1], evento[2])
        self.raiz.after(100, self.processar_eventos)

    def fechar(self):
        self.parar.set()
        self.raiz.destroy()


def main():
    parser = argparse.ArgumentParser(description="Cliente gráfico do chat distribuído")
    parser.add_argument("--host", default="localhost")
    parser.add_argument("--porta-envio", type=int, default=6662)
    parser.add_argument("--porta-recepcao", type=int, default=6661)
    parser.add_argument("--host-reserva")
    parser.add_argument("--porta-envio-reserva", type=int, default=6662)
    parser.add_argument("--porta-recepcao-reserva", type=int, default=6661)
    parser.add_argument("--certificado", help="Certificado público do Middleware em PEM")
    parser.add_argument("--url-figurinhas", default="https://localhost:8181/figurinhas")
    parser.add_argument("--interface-multicast", default="0.0.0.0")
    parser.add_argument("--certificado-imagens", help="Certificado público do servidor web em PEM")
    args = parser.parse_args()
    try:
        cliente = Cliente(args.host, args.porta_envio, args.porta_recepcao, args.certificado,
                          args.url_figurinhas, args.interface_multicast, args.certificado_imagens,
                          args.host_reserva, args.porta_envio_reserva, args.porta_recepcao_reserva)
    except (OSError, ValueError) as erro:
        parser.error(f"Configuração inválida: {erro}")
    raiz = tk.Tk()
    Chat(raiz, cliente)
    raiz.mainloop()


if __name__ == "__main__":
    main()
