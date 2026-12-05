package memoria.comum;

import java.io.Serializable;

/** Cópia do tabuleiro para os clientes: carta oculta = -1, senão o número do par. */
// Uma cópia serializável viaja no callback, sem expor cartas ainda ocultas.
public record EstadoJogo(int[] pares, boolean[] encontradas, String[] nomes, int[] pontos,
        int vez, boolean aguardando, boolean pendente, boolean terminou, int vencedor,
        String mensagem) implements Serializable {
}
