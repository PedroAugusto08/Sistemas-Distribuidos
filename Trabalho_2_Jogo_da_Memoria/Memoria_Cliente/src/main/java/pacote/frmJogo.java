package pacote;

import chat.swing.TemaSwing;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.rmi.RemoteException;
import java.rmi.registry.LocateRegistry;
import java.rmi.server.UnicastRemoteObject;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.swing.*;
import memoria.comum.EstadoJogo;
import memoria.comum.JogoRemoto;
import memoria.comum.ObservadorJogo;

public class frmJogo extends JFrame {
    private static final int TAMANHO = 90;
    private final JButton[] botoes = new JButton[JogoRemoto.LINHAS * JogoRemoto.COLUNAS];
    private final JLabel lblStatus = TemaSwing.titulo("Conectando...");
    private final JLabel lblPlacar = TemaSwing.apoio(" ");
    // Chamadas RMI fora da thread do Swing, para a janela não travar esperando a rede.
    private final ExecutorService rede = Executors.newSingleThreadExecutor(Thread.ofVirtual().factory());
    private JogoRemoto jogo;
    private Observador observador;
    private int eu = -1;

    public frmJogo(String nome) {
        super("Jogo da Memória • " + nome);
        TemaSwing.instalar();
        initComponents();
        SwingUtilities.updateComponentTreeUI(this);
        pack();
        setLocationRelativeTo(null);
    }

    private void initComponents() {
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) { sair(); }
        });
        JPanel pagina = TemaSwing.painel(new BorderLayout(0, 16), 20);
        JPanel topo = new JPanel(new GridLayout(2, 1, 0, 4));
        topo.setOpaque(false);
        topo.add(lblStatus);
        topo.add(lblPlacar);
        pagina.add(topo, BorderLayout.NORTH);
        JPanel tabuleiro = new JPanel(new GridLayout(JogoRemoto.LINHAS, JogoRemoto.COLUNAS, 8, 8));
        tabuleiro.setOpaque(false);
        for (int i = 0; i < botoes.length; i++) {
            int posicao = i;
            botoes[i] = new JButton(Cartas.verso(TAMANHO));
            botoes[i].setEnabled(false);
            botoes[i].addActionListener(e -> virar(posicao));
            tabuleiro.add(botoes[i]);
        }
        pagina.add(tabuleiro, BorderLayout.CENTER);
        setContentPane(pagina);
    }

    // O lookup devolve o stub; entrar registra também o objeto remoto de callback.
    void conectar(String host, int porta, String nome) throws Exception {
        jogo = (JogoRemoto) LocateRegistry.getRegistry(host, porta).lookup(JogoRemoto.NOME);
        observador = new Observador();
        eu = jogo.entrar(nome, observador);
    }

    private void virar(int posicao) {
        rede.execute(() -> {
            try { jogo.selecionarCarta(eu, posicao); }
            catch (RemoteException e) { SwingUtilities.invokeLater(() -> lblPlacar.setText(motivo(e))); }
        });
    }

    private void sair() {
        rede.execute(() -> {
            try { if (jogo != null && eu >= 0) jogo.sair(eu); }
            catch (RemoteException ignorado) { } // servidor já pode estar fora do ar
            System.exit(0);
        });
    }

    // Reflete a cópia enviada pelo servidor no placar e nos botões do tabuleiro.
    private void mostrar(EstadoJogo e) {
        boolean minhaVez = e.vez() == eu && !e.pendente() && !e.terminou();
        for (int i = 0; i < botoes.length; i++) {
            boolean aberta = e.pares()[i] >= 0;
            botoes[i].setIcon(aberta ? Cartas.frente(e.pares()[i], TAMANHO) : Cartas.verso(TAMANHO));
            // Desabilitado o Swing apaga o ícone; a carta aberta continua legível com disabledIcon.
            botoes[i].setDisabledIcon(botoes[i].getIcon());
            botoes[i].setEnabled(minhaVez && !aberta);
        }
        lblStatus.setText(e.mensagem());
        String placar = nome(e, 0) + ": " + e.pontos()[0] + "   ×   " + nome(e, 1) + ": " + e.pontos()[1];
        if (e.vez() >= 0) placar += "   •   " + (e.vez() == eu ? "Sua vez" : "Vez de " + e.nomes()[e.vez()]);
        lblPlacar.setText(placar);
    }

    private static String nome(EstadoJogo e, int i) { return e.nomes()[i] == null ? "(vago)" : e.nomes()[i]; }

    private static String motivo(RemoteException e) {
        Throwable causa = e;
        while (causa.getCause() != null) causa = causa.getCause();
        return causa.getMessage();
    }

    // O callback chega por RMI; invokeLater transfere a atualização para a thread Swing.
    private class Observador extends UnicastRemoteObject implements ObservadorJogo {
        Observador() throws RemoteException { super(); }
        @Override public void atualizar(EstadoJogo estado) { SwingUtilities.invokeLater(() -> mostrar(estado)); }
    }

    public static void main(String[] args) {
        EventQueue.invokeLater(() -> {
            String host = args.length > 0 ? args[0] : JOptionPane.showInputDialog("Servidor do jogo:", "localhost");
            String porta = args.length > 1 ? args[1] : "1099";
            String nome = args.length > 2 ? args[2] : JOptionPane.showInputDialog("Seu nome:");
            if (host == null || nome == null) System.exit(0);
            frmJogo tela = new frmJogo(nome.strip());
            try {
                tela.conectar(host.strip(), Integer.parseInt(porta), nome);
                tela.setVisible(true);
            } catch (Exception e) {
                JOptionPane.showMessageDialog(null, "Não foi possível entrar na partida:\n" + e.getMessage());
                System.exit(1);
            }
        });
    }
}
