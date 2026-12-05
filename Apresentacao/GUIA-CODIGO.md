# Guia de código para as videoaulas

Os caminhos são relativos à raiz deste repositório. Pesquise a expressão indicada no editor para chegar ao trecho. Os números de porta abaixo são valores padrão configuráveis; mostre a configuração usada no ensaio quando ela for diferente.

## Trabalho 1 — Chat distribuído

### Arquitetura, sockets e concorrência — Java

- `Chat_Middleware_Service/src/main/java/pacote/ServicoDesktop.java` — `ServicoDesktop.iniciar`, procure `new DesktopRecepcaoThread` e `new DesktopEnvioThread`. O serviço inicia dois listeners sobre o mesmo repositório: mensagens enviadas entram por um e o histórico sai pelo outro. No painel, iniciar o serviço habilita os dois caminhos.
- `Chat_Middleware_Service/src/main/java/pacote/Util.java` — `Util`, procure `PortaRecepcaoDesktop` e `PortaEnvioDesktop`. Por padrão o cliente envia ao middleware na 6662 e recebe dele na 6661; os nomes das propriedades representam o ponto de vista do cliente. Ambas as conexões são TCP com TLS.
- `Chat_Middleware_Service/src/main/java/pacote/DesktopRecepcaoThread.java` — `run` e `atenderCliente`, procure `receptor.accept()` e `tarefas.submit`. O listener aceita conexões e delega cada atendimento a uma thread virtual; após TLS, valida e persiste antes de confirmar. Mostre uma mensagem sendo enviada e a confirmação.
- `Chat_Middleware_Service/src/main/java/pacote/DesktopEnvioThread.java` — `atenderCliente`, procure `consultarMensagens(indice)` e `heartbeat`. Cada conexão acompanha o histórico em ordem e recebe sinais de atividade; o cliente reconectado começa novamente pelo histórico.
- `Chat_Cliente_Desktop/src/main/java/pacote/frmChat.java` — `enviarMensagem` e `receberMensagens`, procure `conectarTls` e `MensagemJson.lerQuadro`. A interface abre conexões ao middleware para envio e recepção; o fluxo recebido alimenta a conversa exibida.

### JSON, persistência e replicação

- `Chat_Catalogo/src/main/java/chat/catalogo/MensagemJson.java` — `nova`, `ler`, `lerQuadro` e `escreverQuadro`; procure `UUID.randomUUID()`, `readInt()` e `writeInt`. O contrato comum identifica a mensagem e transforma JSON em bytes UTF-8; o prefixo de quatro bytes delimita cada quadro no fluxo TCP. Isso permite que Java e Python interpretem a mesma mensagem.
- `Chat_Middleware_Service/src/main/java/pacote/RepositorioMensagensMySQL.java` — construtor e `adicionarMensagem`, procure `DriverManager.getConnection`, `SELECT id, conteudo` e `INSERT INTO mensagens`. JDBC carrega o histórico do MySQL e grava antes de divulgá-lo em memória. Mostre que uma mensagem anterior reaparece após reiniciar o serviço.
- No mesmo arquivo, `adicionarMensagem`, procure `porId.containsKey(id)`. Um UUID repetido com o mesmo conteúdo é ignorado e um conteúdo conflitante é rejeitado; isso evita duplicação em reenvios, sem atribuir um novo ID à mesma mensagem.
- `Chat_Middleware_Service/src/main/java/pacote/RepositorioReplicado.java` — construtor e `adicionarMensagem`, procure `replicar(mensagem)` e `falhou = true`. A inicialização confere o prefixo do histórico e envia o que falta; depois cada gravação vai primeiro ao reserva via HTTPS e só então ao local. Falha interrompe o uso do principal para evitar avançar com histórias divergentes.

### TLS, Web e interoperabilidade

- `Chat_Middleware_Service/src/main/java/pacote/TlsServidor.java` — `contexto`, `abrirSocket` e `abrirHttps`, procure `KeyStore.getInstance("PKCS12")` e `PROTOCOLOS`. O certificado e a chave configuram a identidade do middleware para TLS; os clientes devem confiar no certificado e verificar o nome do servidor.
- `Chat_Middleware_Service/src/main/java/pacote/WebHttpService.java` — `iniciar`, `atender` e `receber`, procure `createContext("/mensagens"` e `getRequestMethod()`. O endpoint HTTPS aceita GET do histórico e POST de JSON, compartilhando o repositório com o serviço Desktop. A porta padrão é 8081, configurada em `Util`.
- `Chat_Cliente_Web/src/main/java/com/mycompany/chat_cliente_web/ChatWeb.java` — `consultar` e `enviar`, procure `CLIENTE.send` e `usandoReserva`. A aplicação Web faz a comunicação HTTPS com o middleware e passa a consultar o reserva depois de falha de leitura no principal. No envio, usa o destino já selecionado; não suponha troca automática por uma falha de POST.
- `Chat_Cliente_Python/chat.py` — funções `ler_bytes`, `receber_mensagem` e métodos `Cliente.enviar`/`receber`, procure `struct.unpack("!I"` e `struct.pack("!I"`. Python implementa o mesmo prefixo de tamanho e JSON do Java. Ao interromper a recepção, o laço tenta reconectar e pode alternar para o reserva configurado.
- `Chat_Cliente_Desktop/src/main/java/pacote/frmChat.java` — `receberMensagens` e `conectarTls`, procure `hostReserva` e `setEndpointIdentificationAlgorithm`. Mostre o estado de conexão e a reconexão: o cliente valida a identidade TLS e pode usar um endereço reserva configurado.

### Publicidade e erros

- `Chat_Middleware_Service/src/main/java/pacote/ServicoPublicidade.java` — `iniciar`, procure `agora / intervalo` e `Publicidade.enviar`. A seleção alterna por intervalo de relógio e é enviada por UDP multicast; os receptores exibem a propaganda correspondente ao ID.
- `Chat_Catalogo/src/main/java/chat/catalogo/Publicidade.java` — `receptor`, `enviar` e `receber`, procure `joinGroup` e `PORTA`. O grupo e a porta 6789 são compartilhados pelos participantes; o datagrama transporta o ID, não a imagem.
- `Chat_Cliente_Web/src/main/java/com/mycompany/chat_cliente_web/PublicidadeWeb.java` — `contextInitialized` e `abrir`, procure `Publicidade.receber(socket)` e `@ServerEndpoint`. O servidor Web recebe multicast e encaminha o último ID por WebSocket seguro ao navegador, inclusive a uma sessão recém-aberta.
- `Chat_Cliente_Python/chat.py` — `Cliente.receber_publicidade`, procure `IP_ADD_MEMBERSHIP` e `eventos.put`. O cliente entra no grupo, baixa a imagem associada ao ID e envia um evento à interface.
- `Chat_Middleware_Service/src/main/java/pacote/ColetorErrosHttp.java` — `iniciar` e `atender`, procure `/erros/clientes` e `arquivos.registrarCliente`. O coletor recebe relatos por HTTPS e os encaminha ao armazenamento. `Chat_Middleware_Service/src/main/java/pacote/ArquivadorErros.java`, `Destino.executar` e `gravar`, mostra a fila e a escrita por destino; relacione aos arquivos de log gerados na demonstração.

## Trabalho 2 — Jogo da memória com Java RMI

Os módulos `Memoria_Comum`, `Memoria_Servidor` e `Memoria_Cliente` contêm, respectivamente, os contratos compartilhados, o estado da partida e a interface do jogador.

### Contratos e descoberta

- `Memoria_Comum/src/main/java/memoria/comum/JogoRemoto.java` — interface `JogoRemoto`, procure `extends Remote` e `selecionarCarta`. É o contrato comum das operações remotas; o cliente chama o stub e o RMI encaminha a invocação ao servidor.
- `Memoria_Servidor/src/main/java/pacote/ServidorJogo.java` — `main`, procure `LocateRegistry.createRegistry(porta)` e `rebind(NOME`. O servidor cria o registry e publica o objeto; a porta padrão é a do registry RMI, 1099.
- `Memoria_Cliente/src/main/java/pacote/frmJogo.java` — `conectar`, procure `getRegistry(host, porta).lookup`. O cliente descobre o stub pelo nome compartilhado e chama `entrar`, passando seu observador remoto.
- `Memoria_Comum/src/main/java/memoria/comum/ObservadorJogo.java` — `atualizar`, procure `extends Remote`. É o contrato do callback: o servidor invoca o objeto remoto exportado pelo cliente para informar mudanças.
- `Memoria_Comum/src/main/java/memoria/comum/EstadoJogo.java` — record `EstadoJogo`, procure `implements Serializable`. O estado enviado por valor contém placar, turno e cartas visíveis; cartas ocultas aparecem como -1.

### Tabuleiro, regras e atualização

- `Memoria_Servidor/src/main/java/pacote/ServidorJogo.java` — construtor, procure `sorteio.add(par)` e `Collections.shuffle`. Cada valor é inserido duas vezes e embaralhado; é o tabuleiro único da partida apresentado aos jogadores.
- No mesmo arquivo, `entrar` e `selecionarCarta`, procure `synchronized` e `jogador != vez`. O servidor centraliza e sincroniza as alterações, valida jogador, turno, posição e disponibilidade antes de aceitar uma jogada.
- Ainda em `selecionarCarta`, procure `cartas[primeira] == cartas[segunda]` e `pontos[vez]++`. No acerto marca o par e mantém o turno; no erro `pendente` bloqueia novas jogadas enquanto `esconderErradas` aguarda, oculta as cartas e troca a vez. Mostre os dois casos no tabuleiro.
- No mesmo arquivo, `fimDeJogo`, `apurar` e `desconectar`, procure `terminou = true` e `vencedor`. A partida termina quando todos os pares são encontrados ou um jogador sai; o estado informa resultado ou encerramento ao outro cliente.
- No mesmo arquivo, `estado` e `avisar`, procure `visiveis[i]` e `observadores[i].atualizar(estado)`. O servidor oculta as cartas não reveladas na cópia e envia callbacks a ambos os clientes após mudanças.
- `Memoria_Cliente/src/main/java/pacote/frmJogo.java` — `virar`, `mostrar` e classe interna `Observador`, procure `rede.execute` e `SwingUtilities.invokeLater`. Chamadas de jogada usam o executor de rede; callbacks passam a atualização à thread Swing, que redesenha cartas, placar e turno.
