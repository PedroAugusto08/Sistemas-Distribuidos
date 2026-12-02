# Jogo da memória com Java RMI

## Compilar e executar sem NetBeans

Instale JDK 21 e Maven. Na raiz, mantenha `Memoria_Comum` e `Chat_Swing` ao lado
dos projetos: o servidor e o cliente compilam as interfaces remotas a partir de
`Memoria_Comum`, e o cliente usa o mesmo tema Swing do chat.

```powershell
mvn -f Memoria_Servidor/pom.xml package
mvn -f Memoria_Cliente/pom.xml package
```

Os JARs em `target` têm Main-Class `pacote.ServidorJogo` e `pacote.frmJogo`.
Não há dependências externas: RMI faz parte do JDK.

No computador do servidor (troque o IP pelo endereço real dessa máquina):

```powershell
java -Djava.rmi.server.hostname=192.168.0.10 -jar Memoria_Servidor/target/Memoria_Servidor-1.0-SNAPSHOT.jar 1099
```

Em cada computador de jogador, informe o IP do servidor, a porta e o nome.
`java.rmi.server.hostname` aqui é o IP do próprio jogador, porque o servidor
precisa abrir conexão de volta para entregar as atualizações:

```powershell
java -Djava.rmi.server.hostname=192.168.0.21 -jar Memoria_Cliente/target/Memoria_Cliente-1.0-SNAPSHOT.jar 192.168.0.10 1099 Ana
```

Sem argumentos o cliente pergunta servidor e nome. Para testar em um computador
só, omita `java.rmi.server.hostname` e use `localhost`. Libere a porta 1099 no
servidor; o RMI também usa portas dinâmicas para os objetos exportados, então
na rede da demonstração o firewall precisa permitir o Java nos dois lados.

## Como funciona

`Memoria_Comum` tem o contrato remoto. `JogoRemoto` é a interface que o servidor
registra no RMI Registry com o nome `JogoMemoria`: `entrar`, `selecionarCarta`
e `sair`. `ObservadorJogo` é implementada no cliente; ao entrar, o cliente passa
esse objeto para o servidor, que passa a chamar `atualizar` a cada jogada
(callback RMI). `EstadoJogo` é o que trafega nessas chamadas: as cartas visíveis,
pontos, nomes e de quem é a vez.

O servidor sorteia a matriz 4 × 4 com 8 pares ao iniciar e guarda o estado oficial.
O cliente nunca recebe a posição das cartas ocultas, só das que estão viradas.
Quem tem a vez escolhe duas cartas: se formam par, marca ponto e joga de novo;
se não, as duas ficam viradas por 1,5 s para os dois verem e voltam a ficar
ocultas, passando a vez. Quando os 8 pares saem, o servidor apura o vencedor
e avisa os dois.

As chamadas ao servidor saem de uma thread separada no cliente, para a janela
não travar esperando a rede, e as atualizações recebidas voltam para a thread
do Swing com `invokeLater`. Se um jogador fecha a janela ou para de responder,
a partida acaba e o outro é avisado. O servidor atende uma partida por execução;
para jogar de novo, reinicie-o.

## Teste local

`tests/RegrasJogoTest.java` sobe o servidor e dois jogadores pelo RMI na porta
1299 e joga uma partida inteira, conferindo turnos, recusas e o resultado:

```powershell
mvn -f Memoria_Servidor/pom.xml package
javac -d Memoria_Servidor/target/tests -cp Memoria_Servidor/target/classes Memoria_Servidor/tests/RegrasJogoTest.java
java -cp "Memoria_Servidor/target/classes;Memoria_Servidor/target/tests" RegrasJogoTest
```
