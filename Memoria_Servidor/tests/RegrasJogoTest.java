import java.rmi.RemoteException;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.rmi.server.UnicastRemoteObject;
import java.util.Arrays;
import memoria.comum.EstadoJogo;
import memoria.comum.JogoRemoto;
import memoria.comum.ObservadorJogo;
import pacote.ServidorJogo;

/** Sem JUnit/dependências: servidor e dois jogadores pelo RMI em porta local. */
public class RegrasJogoTest {
    static class Jogador extends UnicastRemoteObject implements ObservadorJogo {
        volatile EstadoJogo ultimo;
        Jogador() throws RemoteException { super(); }
        @Override public void atualizar(EstadoJogo estado) { ultimo = estado; }
    }

    public static void main(String[] args) throws Exception {
        Registry registro = LocateRegistry.createRegistry(1299);
        ServidorJogo servidor = new ServidorJogo(50);
        registro.rebind(JogoRemoto.NOME, servidor);
        JogoRemoto jogo = (JogoRemoto) LocateRegistry.getRegistry("localhost", 1299).lookup(JogoRemoto.NOME);
        Jogador ana = new Jogador(), bia = new Jogador();

        verificar(jogo.entrar("Ana", ana) == 0, "Primeiro jogador deveria ser 0");
        recusa(() -> jogo.selecionarCarta(0, 0), "Aguardando");
        verificar(jogo.entrar("Bia", bia) == 1, "Segundo jogador deveria ser 1");
        recusa(() -> jogo.entrar("Caio", new Jogador()), "dois jogadores");
        recusa(() -> jogo.selecionarCarta(1, 0), "sua vez");
        recusa(() -> jogo.selecionarCarta(0, 99), "Posição inválida");

        // Joga a partida inteira lembrando das cartas que já apareceram, como uma pessoa faria.
        int[] vistas = new int[16];
        Arrays.fill(vistas, -1);
        int jogadas = 0;
        while (!ana.ultimo.terminou()) {
            if (++jogadas > 200) throw new AssertionError("Partida não terminou");
            EstadoJogo e = esperar(ana, x -> !x.pendente());
            int quem = e.vez();
            int primeira = escolher(e, vistas, -1);
            jogo.selecionarCarta(quem, primeira);
            vistas[primeira] = ana.ultimo.pares()[primeira];
            int segunda = escolher(ana.ultimo, vistas, primeira);
            jogo.selecionarCarta(quem, segunda);
            vistas[segunda] = ana.ultimo.pares()[segunda];
            verificar(bia.ultimo.pares()[segunda] >= 0, "Adversário deveria ver a carta virada");
        }

        EstadoJogo fim = ana.ultimo;
        verificar(fim.pontos()[0] + fim.pontos()[1] == 8, "Todos os pares deveriam ser encontrados");
        int esperado = fim.pontos()[0] > fim.pontos()[1] ? 0 : fim.pontos()[1] > fim.pontos()[0] ? 1 : -1;
        verificar(fim.vencedor() == esperado, "Vencedor diferente do placar");
        verificar(bia.ultimo.terminou() && bia.ultimo.vencedor() == fim.vencedor(), "Bia não recebeu o resultado");
        System.out.println("PASSOU: partida completa em " + jogadas + " jogadas (" + fim.mensagem() + ")");
        UnicastRemoteObject.unexportObject(servidor, true);
        UnicastRemoteObject.unexportObject(registro, true);
        System.exit(0);
    }

    // Se já viu o par da primeira carta, vira ele; senão uma carta oculta ainda não vista.
    private static int escolher(EstadoJogo e, int[] vistas, int primeira) {
        if (primeira >= 0)
            for (int i = 0; i < 16; i++)
                if (i != primeira && !e.encontradas()[i] && vistas[i] == e.pares()[primeira]) return i;
        int reserva = -1;
        for (int i = 0; i < 16; i++) {
            if (i == primeira || e.encontradas()[i]) continue;
            if (vistas[i] < 0) return i;
            reserva = i;
        }
        return reserva;
    }

    private static EstadoJogo esperar(Jogador j, java.util.function.Predicate<EstadoJogo> condicao) throws InterruptedException {
        for (int i = 0; i < 500; i++) {
            if (j.ultimo != null && condicao.test(j.ultimo)) return j.ultimo;
            Thread.sleep(10);
        }
        throw new AssertionError("Tempo esgotado esperando o servidor");
    }

    interface Chamada { void executar() throws RemoteException; }

    private static void recusa(Chamada chamada, String trecho) {
        try {
            chamada.executar();
            throw new AssertionError("Deveria recusar: " + trecho);
        } catch (RemoteException e) {
            Throwable causa = e;
            while (causa.getCause() != null) causa = causa.getCause();
            verificar(String.valueOf(causa.getMessage()).contains(trecho), "Mensagem inesperada: " + causa.getMessage());
        }
    }

    private static void verificar(boolean condicao, String erro) {
        if (!condicao) throw new AssertionError(erro);
    }
}
