package memoria.comum;

import java.rmi.Remote;
import java.rmi.RemoteException;

// Implementado no cliente: o servidor chama atualizar() a cada jogada (callback).
public interface ObservadorJogo extends Remote {
    void atualizar(EstadoJogo estado) throws RemoteException;
}
