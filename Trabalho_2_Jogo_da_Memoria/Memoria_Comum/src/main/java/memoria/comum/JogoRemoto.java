package memoria.comum;

import java.rmi.Remote;
import java.rmi.RemoteException;

// Contrato remoto: o stub encaminha estas chamadas do cliente ao servidor RMI.
public interface JogoRemoto extends Remote {
    String NOME = "JogoMemoria";
    int LINHAS = 4;
    int COLUNAS = 4;

    int entrar(String nome, ObservadorJogo observador) throws RemoteException;
    void selecionarCarta(int jogador, int posicao) throws RemoteException;
    void sair(int jogador) throws RemoteException;
}
