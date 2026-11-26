"""Cliente gráfico do chat usando apenas a biblioteca padrão do Python."""

import argparse
import html
import json
import queue
import socket
import ssl
import struct
import threading
import tkinter as tk
from datetime import datetime, timezone
from html.parser import HTMLParser
from tkinter import ttk
from uuid import uuid4


LIMITE_QUADRO = 262144


def nova_mensagem(nome, texto):
    return {
        "tipo": "mensagem",
        "remetente": nome,
        "destinatario": "todos",
        "conteudo": f"<b>{html.escape(nome)}</b> Diz: {html.escape(texto)}<br>",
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
    if mensagem["tipo"] not in ("mensagem", "manutencao"):
        raise ValueError("Tipo desconhecido")
    return mensagem


class Cliente:
    def __init__(self, host, porta_envio, porta_recepcao, certificado):
        self.host = host
        self.porta_envio = porta_envio
        self.porta_recepcao = porta_recepcao
        self.tls = ssl.create_default_context(cafile=certificado)
        self.tls.minimum_version = ssl.TLSVersion.TLSv1_2

    def conectar(self, porta):
        conexao = socket.create_connection((self.host, porta), timeout=5)
        try:
            return self.tls.wrap_socket(conexao, server_hostname=self.host)
        except Exception:
            conexao.close()
            raise

    def enviar(self, mensagem):
        dados = json.dumps(mensagem, ensure_ascii=False).encode("utf-8")
        if not 0 < len(dados) <= LIMITE_QUADRO:
            raise ValueError("Mensagem muito grande")
        with self.conectar(self.porta_envio) as conexao:
            conexao.sendall(struct.pack("!I", len(dados)) + dados)
            # O Middleware encerra este socket depois de processar o quadro.
            # Aguardar EOF evita fechar TLS antes que o servidor conclua a leitura.
            conexao.recv(1)

    def receber(self, eventos, parar):
        while not parar.is_set():
            estado = "Desconectado · reconectando…"
            try:
                with self.conectar(self.porta_recepcao) as conexao:
                    conexao.settimeout(None)
                    eventos.put(("estado", True, "Conectado · TLS"))
                    while not parar.is_set():
                        mensagem = receber_mensagem(conexao)
                        if mensagem["tipo"] == "manutencao":
                            estado = "Middleware em manutenção · reconectando…"
                            break
                        eventos.put(("mensagem", mensagem))
            except ssl.SSLCertVerificationError:
                estado = "Certificado TLS inválido ou nome incompatível"
            except (OSError, EOFError, ValueError):
                pass
            eventos.put(("estado", False, estado))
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


class Chat:
    def __init__(self, raiz, cliente):
        self.raiz = raiz
        self.cliente = cliente
        self.eventos = queue.Queue()
        self.parar = threading.Event()
        self.vistos = set()
        self.conectado = False
        self.pendente = None

        raiz.title("Chat · Python")
        raiz.geometry("760x560")
        raiz.minsize(480, 380)
        raiz.configure(bg="#101419")
        estilo = ttk.Style(raiz)
        estilo.theme_use("clam")
        estilo.configure(".", font=("Segoe UI", 11), background="#181e26",
                         foreground="#e9eef5")
        estilo.configure("TFrame", background="#181e26")
        estilo.configure("TEntry", fieldbackground="#222b36",
                         foreground="#e9eef5", insertcolor="#e9eef5", padding=8)
        estilo.configure("TButton", background="#246bd1", foreground="#ffffff",
                         padding=(16, 8), font=("Segoe UI", 11, "bold"))
        estilo.map("TButton", background=[("disabled", "#384555"), ("active", "#175cd3")])

        painel = ttk.Frame(raiz, padding=20)
        painel.pack(fill="both", expand=True, padx=12, pady=12)
        painel.columnconfigure(0, weight=1)
        painel.rowconfigure(3, weight=1)
        ttk.Label(painel, text="Conversa", font=("Segoe UI", 22, "bold")).grid(
            row=0, column=0, sticky="w")
        self.estado = ttk.Label(painel, text="Conectando…", foreground="#adb8c7")
        self.estado.grid(row=1, column=0, sticky="w", pady=(2, 12))

        perfil = ttk.Frame(painel)
        perfil.grid(row=2, column=0, sticky="ew", pady=(0, 12))
        ttk.Label(perfil, text="Apelido").pack(side="left", padx=(0, 8))
        self.nome = ttk.Entry(perfil, width=24)
        self.nome.pack(side="left", fill="x", expand=True)

        conversa = ttk.Frame(painel)
        conversa.grid(row=3, column=0, sticky="nsew")
        self.historico = tk.Text(conversa, wrap="word", state="disabled",
                                 bg="#101419", fg="#e9eef5", relief="flat",
                                 padx=12, pady=12, font=("Segoe UI", 11))
        barra = ttk.Scrollbar(conversa, orient="vertical", command=self.historico.yview)
        self.historico.configure(yscrollcommand=barra.set)
        barra.pack(side="right", fill="y")
        self.historico.pack(side="left", fill="both", expand=True)

        ttk.Label(painel, text="Mensagem").grid(row=4, column=0, sticky="w", pady=(12, 3))
        compositor = ttk.Frame(painel)
        compositor.grid(row=5, column=0, sticky="ew")
        self.texto = ttk.Entry(compositor)
        self.texto.pack(side="left", fill="x", expand=True, padx=(0, 8))
        self.texto.bind("<Return>", self.enviar)
        self.botao = ttk.Button(compositor, text="Enviar", command=self.enviar, state="disabled")
        self.botao.pack(side="right")
        self.aviso = ttk.Label(painel, text="Digite seu apelido e uma mensagem.",
                               foreground="#adb8c7", wraplength=420)
        self.aviso.grid(row=6, column=0, sticky="ew", pady=(6, 0))

        self.nome.focus_set()
        raiz.protocol("WM_DELETE_WINDOW", self.fechar)
        threading.Thread(target=cliente.receber, args=(self.eventos, self.parar), daemon=True).start()
        raiz.after(100, self.processar_eventos)

    def atualizar_botao(self):
        self.botao.configure(state="normal" if self.conectado and self.pendente is None else "disabled")

    def enviar(self, _evento=None):
        if not self.conectado or self.pendente is not None:
            return
        nome, texto = self.nome.get().strip(), self.texto.get().strip()
        if not nome or len(nome) > 20 or not texto or len(texto) > 150:
            self.aviso.configure(text="Informe um apelido de até 20 e uma mensagem de até 150 caracteres.")
            return
        mensagem = nova_mensagem(nome, texto)
        self.pendente = mensagem["id"]
        self.texto.configure(state="disabled")
        self.atualizar_botao()
        self.aviso.configure(text="Aguardando a mensagem no histórico…")
        threading.Thread(target=self.enviar_rede, args=(mensagem,), daemon=True).start()
        self.raiz.after(12000, lambda: self.finalizar_envio(mensagem["id"], False))

    def enviar_rede(self, mensagem):
        try:
            self.cliente.enviar(mensagem)
        except (OSError, ValueError):
            self.eventos.put(("falha", mensagem["id"]))

    def finalizar_envio(self, identificador, confirmado):
        if self.pendente != identificador:
            return
        self.pendente = None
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
            elif evento[0] == "mensagem":
                mensagem = evento[1]
                identificador = mensagem["id"]
                if identificador not in self.vistos:
                    self.vistos.add(identificador)
                    self.historico.configure(state="normal")
                    self.historico.insert("end", texto_exibicao(mensagem["conteudo"]) + "\n\n")
                    self.historico.see("end")
                    self.historico.configure(state="disabled")
                self.finalizar_envio(identificador, True)
        self.raiz.after(100, self.processar_eventos)

    def fechar(self):
        self.parar.set()
        self.raiz.destroy()


def main():
    parser = argparse.ArgumentParser(description="Cliente gráfico do chat distribuído")
    parser.add_argument("--host", default="localhost")
    parser.add_argument("--porta-envio", type=int, default=6662)
    parser.add_argument("--porta-recepcao", type=int, default=6661)
    parser.add_argument("--certificado", help="Certificado público do Middleware em PEM")
    args = parser.parse_args()
    try:
        cliente = Cliente(args.host, args.porta_envio, args.porta_recepcao, args.certificado)
    except OSError as erro:
        parser.error(f"Não foi possível carregar o certificado: {erro}")
    raiz = tk.Tk()
    Chat(raiz, cliente)
    raiz.mainloop()


if __name__ == "__main__":
    main()
