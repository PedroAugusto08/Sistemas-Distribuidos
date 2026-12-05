package pacote;

import java.rmi.RemoteException;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.rmi.server.UnicastRemoteObject;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import memoria.comum.EstadoJogo;
import memoria.comum.JogoRemoto;
import memoria.comum.ObservadorJogo;

// O servidor mantém a única autoridade sobre o tabuleiro, jogadores e turnos.
public class ServidorJogo extends UnicastRemoteObject implements JogoRemoto {
    private static final int TOTAL = LINHAS * COLUNAS;
    private static Registry registro; // referência mantida: sem ela o registro pode ser coletado e o processo encerra

    private final long esperaErro;
    private final int[] cartas = new int[TOTAL];
    private final boolean[] encontradas = new boolean[TOTAL];
    private final String[] nomes = new String[2];
    private final ObservadorJogo[] observadores = new ObservadorJogo[2];
    private final int[] pontos = new int[2];
    private int primeira = -1, segunda = -1;
    private int vez;
    private boolean pendente, terminou;
    private int vencedor = -1;
    private String mensagem = "Aguardando dois jogadores.";

    public ServidorJogo(long esperaErro) throws RemoteException {
        this.esperaErro = esperaErro;
        List<Integer> sorteio = new ArrayList<>();
        for (int par = 0; par < TOTAL / 2; par++) { sorteio.add(par); sorteio.add(par); }
        // Cada valor aparece duas vezes; embaralhar distribui os pares no tabuleiro.
        Collections.shuffle(sorteio, new SecureRandom());
        for (int i = 0; i < TOTAL; i++) cartas[i] = sorteio.get(i);
    }

    @Override public synchronized int entrar(String nome, ObservadorJogo observador) throws RemoteException {
        if (observador == null) throw new RemoteException("Observador obrigatório.");
        if (terminou) throw new RemoteException("Partida encerrada. Reinicie o servidor para jogar de novo.");
        int jogador = nomes[0] == null ? 0 : nomes[1] == null ? 1 : -1;
        if (jogador < 0) throw new RemoteException("A partida já tem dois jogadores.");
        nomes[jogador] = limparNome(nome, jogador);
        observadores[jogador] = observador;
        mensagem = aguardando() ? nomes[jogador] + " entrou. Aguardando adversário."
                : "Partida iniciada. Vez de " + nomes[vez] + ".";
        avisar();
        return jogador;
    }

    // O monitor protege a validação e a alteração do estado contra chamadas simultâneas.
    @Override public synchronized void selecionarCarta(int jogador, int posicao) throws RemoteException {
        if (jogador != 0 && jogador != 1) throw new RemoteException("Jogador inválido.");
        if (terminou) throw new RemoteException("A partida já terminou.");
        if (aguardando()) throw new RemoteException("Aguardando adversário.");
        if (pendente) throw new RemoteException("Aguarde as cartas voltarem.");
        if (jogador != vez) throw new RemoteException("Não é a sua vez.");
        if (posicao < 0 || posicao >= TOTAL) throw new RemoteException("Posição inválida: " + posicao);
        if (encontradas[posicao] || posicao == primeira) throw new RemoteException("Carta indisponível.");

        if (primeira < 0) {
            primeira = posicao;
            mensagem = nomes[vez] + " virou uma carta.";
        } else {
            segunda = posicao;
            if (cartas[primeira] == cartas[segunda]) {
                encontradas[primeira] = encontradas[segunda] = true;
                pontos[vez]++;
                primeira = segunda = -1;
                if (fimDeJogo()) apurar();
                else mensagem = nomes[vez] + " acertou e continua jogando.";
            } else {
                // As duas ficam viradas um instante para os dois jogadores verem o erro.
                pendente = true;
                mensagem = nomes[vez] + " errou.";
                Thread.ofVirtual().start(this::esconderErradas);
            }
        }
        avisar();
    }

    @Override public synchronized void sair(int jogador) throws RemoteException {
        if (jogador != 0 && jogador != 1) throw new RemoteException("Jogador inválido.");
        desconectar(jogador);
        avisar();
    }

    // Depois do tempo de visualização, esconde o erro e passa a vez.
    private void esconderErradas() {
        try { Thread.sleep(esperaErro); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        synchronized (this) {
            if (terminou) return;
            primeira = segunda = -1;
            pendente = false;
            vez = 1 - vez;
            mensagem = "Vez de " + nomes[vez] + ".";
            avisar();
        }
    }

    private void desconectar(int jogador) {
        if (nomes[jogador] == null) return;
        String nome = nomes[jogador];
        nomes[jogador] = null;
        observadores[jogador] = null;
        if (terminou) return;
        terminou = true;
        pendente = false;
        primeira = segunda = -1;
        vencedor = nomes[1 - jogador] == null ? -1 : 1 - jogador;
        mensagem = nome + " saiu. Partida encerrada.";
    }

    private boolean aguardando() { return nomes[0] == null || nomes[1] == null; }

    private boolean fimDeJogo() {
        for (boolean e : encontradas) if (!e) return false;
        return true;
    }

    private void apurar() {
        terminou = true;
        vencedor = pontos[0] > pontos[1] ? 0 : pontos[1] > pontos[0] ? 1 : -1;
        mensagem = vencedor < 0 ? "Empate: " + pontos[0] + " x " + pontos[1] + "."
                : "Vencedor: " + nomes[vencedor] + " (" + pontos[vencedor] + " x " + pontos[1 - vencedor] + ").";
    }

    // Cada observador é um objeto remoto do cliente; a atualização é um callback RMI.
    private void avisar() {
        EstadoJogo estado = estado();
        boolean caiu = false;
        for (int i = 0; i < 2; i++) {
            if (observadores[i] == null) continue;
            try { observadores[i].atualizar(estado); }
            catch (RemoteException e) {
                System.err.println("Jogador " + nomes[i] + " sem resposta: " + e.getMessage());
                desconectar(i);
                caiu = true;
            }
        }
        if (caiu) avisar(); // o adversário que ficou precisa saber que a partida acabou
    }

    // Constrói uma cópia serializável, ocultando os valores ainda não revelados.
    private EstadoJogo estado() {
        int[] visiveis = new int[TOTAL];
        for (int i = 0; i < TOTAL; i++)
            visiveis[i] = encontradas[i] || i == primeira || i == segunda ? cartas[i] : -1;
        return new EstadoJogo(visiveis, encontradas.clone(), nomes.clone(), pontos.clone(),
                aguardando() || terminou ? -1 : vez, aguardando(), pendente, terminou, vencedor, mensagem);
    }

    private static String limparNome(String nome, int jogador) {
        String limpo = nome == null ? "" : nome.strip();
        if (limpo.isEmpty()) limpo = "Jogador " + (jogador + 1);
        return limpo.length() > 20 ? limpo.substring(0, 20) : limpo;
    }

    public static void main(String[] args) throws Exception {
        int porta = args.length > 0 ? Integer.parseInt(args[0]) : Registry.REGISTRY_PORT;
        // O registry publica o objeto pelo nome para o cliente descobrir seu stub.
        registro = LocateRegistry.createRegistry(porta);
        registro.rebind(NOME, new ServidorJogo(1500));
        System.out.println("Jogo da memória ativo na porta " + porta + ".");
    }
}
