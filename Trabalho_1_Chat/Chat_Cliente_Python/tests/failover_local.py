"""Exercita o transporte real do cliente Python durante a parada de A."""
import queue
import sys
import threading
from pathlib import Path
from uuid import uuid4
from datetime import datetime, timezone

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from chat import Cliente

certificado, envio, recepcao, envio_b, recepcao_b = sys.argv[1:]
cliente = Cliente("localhost", int(envio), int(recepcao), certificado,
                  host_reserva="localhost", porta_envio_reserva=int(envio_b),
                  porta_recepcao_reserva=int(recepcao_b))
eventos = queue.Queue()
parar = threading.Event()
threading.Thread(target=cliente.receber, args=(eventos, parar), daemon=True).start()


def aguardar(predicado):
    while True:
        evento = eventos.get(timeout=30)
        if predicado(evento):
            return evento


def enviar(texto):
    mensagem = dict(tipo="mensagem", remetente="Python", destinatario="todos",
                    conteudo=texto, id=str(uuid4()), timestamp=datetime.now(timezone.utc).isoformat())
    cliente.enviar(mensagem)
    aguardar(lambda e: e[0] == "mensagem" and e[1]["id"] == mensagem["id"])


try:
    aguardar(lambda e: e[0] == "estado" and e[1])
    enviar("Python antes da falha<br>")
    print("A pronto", flush=True)
    aguardar(lambda e: e[0] == "estado" and not e[1])
    aguardar(lambda e: e[0] == "estado" and e[1])
    assert cliente.porta_envio == int(envio_b)
    enviar("Python depois da falha<br>")
    print("PASSOU: cliente Python reconectou e recebeu mensagem de B.", flush=True)
finally:
    parar.set()
