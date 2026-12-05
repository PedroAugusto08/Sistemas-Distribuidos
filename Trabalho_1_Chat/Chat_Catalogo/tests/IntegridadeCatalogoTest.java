import chat.catalogo.Catalogo;
import pacote.MensagemHtml;
import com.mycompany.chat_cliente_web.ChatWeb;
/** Executar com classes copiadas a TEMP e catálogo ausente/inválido. */
public class IntegridadeCatalogoTest {
    public static void main(String[] args) {
        for(int i=0;i<2;i++) {
            try {Catalogo.local();throw new AssertionError("Aceitou catálogo ausente/inválido");}
            catch(IllegalStateException esperado){if(!esperado.getMessage().contains("reinstale"))throw new AssertionError("Sem diagnóstico");}
        }
        String texto=ChatWeb.montarMensagem("M6","navy","avatar.png","😀 texto sem catálogo","");
        MensagemHtml.validar(texto);
        String legado="<img src='/figurinhas/stickers/cat.gif' width='128' height='128'>";
        if(!MensagemHtml.paraExibicao(legado).equals(legado))throw new AssertionError("Perdeu legado");
        try {MensagemHtml.validar(legado);throw new AssertionError("Nova imagem sem autorização");}
        catch(IllegalArgumentException esperado){}
        System.out.println("PASSOU: integridade diagnosticada repetidamente, texto preservado, imagens novas bloqueadas.");
    }
}
