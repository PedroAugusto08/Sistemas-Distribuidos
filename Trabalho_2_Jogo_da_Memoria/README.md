# Trabalho 2 · Jogo da memória distribuído

Dois jogadores em máquinas distintas compartilham um tabuleiro 4 × 4 com oito pares. O servidor sorteia as cartas e controla jogadas, turno, placar e resultado. Ambos veem as cartas reveladas. O acerto dá um ponto e mantém a vez. No erro, as cartas ficam visíveis por 1,5 s e o turno passa ao outro jogador.

| Módulo | Responsabilidade |
| --- | --- |
| `Memoria_Comum` | `JogoRemoto` define as operações de entrar, escolher carta e sair. `ObservadorJogo` define o callback e `EstadoJogo` é o estado serializável, com valores ocultos omitidos. |
| `Memoria_Servidor` | `ServidorJogo` cria o RMI Registry, publica `JogoMemoria`, sincroniza o estado e notifica os observadores. |
| `Memoria_Cliente` | `frmJogo` localiza o stub, registra o observador, escala chamadas para um executor e atualiza a interface na thread Swing. `Cartas` desenha as figuras. |
| `../Compartilhado/Chat_Swing` | Tema Swing incluído no build do cliente. |

## Compilar e jogar sem IDE

Instale JDK 21 e Maven, disponíveis no PATH, e abra o PowerShell nesta pasta. RMI e Swing vêm no JDK.

```powershell
mvn -f Memoria_Servidor/pom.xml package
mvn -f Memoria_Cliente/pom.xml package
```

No servidor, informe seu próprio IP na LAN ou VPN. Execute em seguida um cliente em cada máquina, com o IP local em `EnderecoLocal` e o IP do servidor em `Servidor`. Substitua os endereços de exemplo.

```powershell
# Servidor, em seu terminal
./scripts/jogo-servidor.ps1 -EnderecoLocal 192.0.2.10

# Jogador 1 e jogador 2, cada um no próprio host
./scripts/jogo.ps1 -EnderecoLocal 192.0.2.21 -Servidor 192.0.2.10 -Nome Ana
./scripts/jogo.ps1 -EnderecoLocal 192.0.2.22 -Servidor 192.0.2.10 -Nome Bia
```

Os scripts usam os JARs compilados. Distribua o JAR do cliente a cada jogador ou compile em cada máquina. Os comandos equivalentes na pasta do trabalho são:

```powershell
java -Djava.rmi.server.hostname=192.0.2.10 -jar Memoria_Servidor/target/Memoria_Servidor-1.0-SNAPSHOT.jar 1099
java -Djava.rmi.server.hostname=192.0.2.21 -jar Memoria_Cliente/target/Memoria_Cliente-1.0-SNAPSHOT.jar 192.0.2.10 1099 Ana
```

O endereço anunciado por cada cliente deve ser alcançável pelo servidor, pois os callbacks abrem conexões de volta. Permita TCP 1099 no servidor e tráfego Java para as portas dinâmicas dos objetos exportados, nos dois sentidos e restrito à rede da prática. Para um ensaio em uma máquina, omita `java.rmi.server.hostname` e use `localhost` nos clientes. Sem argumentos, o cliente solicita o endereço e o nome.

O servidor atende uma partida por execução. Se um jogador sair ou ficar inacessível durante um callback, a partida termina e o servidor tenta avisar o outro. Reinicie o servidor para uma nova partida.

## Teste local

Na pasta do trabalho, com a porta 1299 livre:

```powershell
mvn -f Memoria_Servidor/pom.xml package
javac -encoding UTF-8 -d Memoria_Servidor/target/tests -cp Memoria_Servidor/target/classes Memoria_Servidor/tests/RegrasJogoTest.java
java -cp "Memoria_Servidor/target/classes;Memoria_Servidor/target/tests" RegrasJogoTest
```

O teste joga uma partida completa com dois clientes via RMI, verificando turnos, rejeições e resultado. Entre hosts, confira também o callback nos dois tabuleiros, o acerto consecutivo e a troca de turno após erro.
