# Serviços de comunicação do chat

## Compilar e executar sem NetBeans

Instale JDK 21, Maven e um servidor GlassFish compatível com Jakarta EE. Na raiz,
mantenha `Chat_Catalogo`, `Chat_Swing` e `Recursos_Figurinhas` ao lado dos projetos:

```powershell
mvn -f Chat_Cliente_Desktop/pom.xml package
mvn -f Chat_Middleware_Service/pom.xml package
mvn -f Chat_Cliente_Web/pom.xml package
```

Os JARs em `target` têm Main-Class `pacote.frmLogin` e `pacote.run`. Publique
as imagens no docroot do domínio GlassFish com o instalador versionado:

```powershell
./Recursos_Figurinhas/instalar-figurinhas.ps1 -GlassFishHome '<GlassFish>' -Dominio '<dominio>' -CatalogoJar 'Chat_Middleware_Service/target/Chat_Middleware_Service-1.0-SNAPSHOT.jar'
```

Implante `Chat_Cliente_Web/target/Chat_Cliente_Web-1.0-SNAPSHOT.war` no GlassFish
com a ferramenta do servidor. Na máquina do banco MySQL 8.4 ou superior, execute `Chat_Middleware_Service/banco.sql`.
Use uma conta MySQL própria para o chat, com permissões SELECT e INSERT na tabela `chat.mensagens`,
acessível pela rede a partir do Middleware. Depois de criar o banco, um administrador
pode criar a conta indicando o IP do Middleware e uma senha escolhida pelo grupo:

```sql
CREATE USER 'chat_app'@'<IP-do-Middleware>' IDENTIFIED BY '<senha>' REQUIRE SSL;
GRANT SELECT, INSERT ON chat.mensagens TO 'chat_app'@'<IP-do-Middleware>';
```

O MySQL deve escutar no endereço da rede local. Libere a porta TCP 3306 somente
para o Middleware na rede de demonstração, sem expô-la à Internet.
Configure no terminal do Middleware:

```powershell
$env:CHAT_DB_URL = 'jdbc:mysql://<host-do-mysql>:3306/chat'
$env:CHAT_DB_USER = 'chat_app'
$env:CHAT_DB_PASSWORD = Read-Host 'Senha do MySQL' -MaskInput
```

Não registre a senha no código, no Git ou na URL JDBC. Mantenha a pasta `target/lib`
ao lado dos JARs do Middleware e do Desktop; o Maven copia as dependências para
ela durante `package`.
O driver exige TLS na conexão ao banco. Em uma rede não confiável, use um
certificado confiável e acrescente `?sslMode=VERIFY_IDENTITY` à URL JDBC.

### Certificado TLS do Middleware

Para a demonstração em rede local, gere um certificado por Middleware com o
`keytool` do JDK. Os nomes/IPs usados pelos clientes devem constar no SAN.
Execute os comandos em uma pasta fora do repositório. Exemplo local (substitua
os nomes/IPs pelos endereços reais para a apresentação):

```powershell
keytool -genkeypair -alias middleware -keyalg RSA -keysize 2048 -validity 365 -storetype PKCS12 -keystore middleware.p12 -dname "CN=localhost" -ext "SAN=dns:localhost,ip:127.0.0.1"
keytool -exportcert -rfc -alias middleware -keystore middleware.p12 -file middleware.cer
keytool -importcert -alias middleware -file middleware.cer -storetype PKCS12 -keystore chat-trust.p12
```

Os comandos solicitam as senhas. Confira a impressão digital do certificado
antes de confiar nele. Mantenha a chave privada (`middleware.p12`) somente
na máquina do Middleware, fora do repositório. Distribua apenas o certificado
público (`middleware.cer`) ou o truststore contendo somente certificados públicos.
Configure no terminal do Middleware:

```powershell
$env:CHAT_TLS_KEYSTORE = (Resolve-Path 'middleware.p12').Path
$env:CHAT_TLS_PASSWORD = Read-Host 'Senha do certificado TLS' -MaskInput
```

O Desktop utiliza o truststore padrão do Java ou o truststore indicado na JVM.
O GlassFish também precisa confiar no certificado do Middleware: importe
`middleware.cer` no truststore do domínio (normalmente `config/cacerts.p12`
ou `config/cacerts.jks`, conforme a versão) com `keytool -importcert`,
usando alias próprio e a senha do domínio. Reinicie o domínio após a configuração.
Não substitua o truststore inteiro do GlassFish.

Use o listener HTTPS do GlassFish (normalmente 8181), com certificado válido
para o nome/IP de acesso. Configure a confiança nesse certificado no navegador
e no truststore do Desktop se for usado um certificado autoassinado. Importe
também o certificado público do GlassFish no truststore do Desktop quando
necessário para acessar as figurinhas por HTTPS. O WAR exige HTTPS.

Execute em terminais separados:

```powershell
java -jar Chat_Middleware_Service/target/Chat_Middleware_Service-1.0-SNAPSHOT.jar
$trust = (Resolve-Path 'chat-trust.p12').Path
$senhaTrust = Read-Host 'Senha do truststore público' -MaskInput
java "-Djavax.net.ssl.trustStore=$trust" "-Djavax.net.ssl.trustStorePassword=$senhaTrust" -Dchat.middleware.host=localhost -jar Chat_Cliente_Desktop/target/Chat_Cliente_Desktop-1.0-SNAPSHOT.jar
```

Ative Desktop, Web e coletor no painel e abra o contexto do WAR no navegador.
Os padrões usam GlassFish em `https://localhost:8181`; ajuste `urlCatalogoBase`,
`urlMiddleware` e `urlColetorErros` em `WEB-INF/web.xml` antes do build quando
necessário. Configure `-Dchat.figurinhas.url=https://<host-glassfish>:8181/figurinhas`
no Desktop para o mesmo servidor de imagens. O histórico
fica no banco MySQL configurado, sem fallback para o TXT. Arquivos antigos de
histórico não são modificados nem importados automaticamente.
Os logs podem ser isolados com `-Dchat.logs.dir=<pasta-temporaria>`.

O terceiro cliente gráfico está em `Chat_Cliente_Python` e utiliza os mesmos
sockets TCP/TLS do Desktop. Consulte o README desse projeto para executá-lo
sem IDE e configurar o certificado público.

## Arquitetura e configuração

### Dois middlewares (replicação e failover)

Prepare dois bancos independentes com `banco.sql`, cada um acessível ao
Middleware correspondente. Use credenciais e certificados próprios; o
truststore dos clientes deve confiar nos certificados de A e B, e o de A deve
confiar no certificado de B. Os nomes/IPs devem constar nos SANs.
Se um banco já existir com o esquema anterior, execute uma vez
`migrar-uuid.sql` nele, selecionando antes o banco do chat. O índice exclusivo
é calculado a partir do UUID do JSON e preserva o conteúdo histórico, inclusive
as mensagens legadas sem UUID.

1. Inicie B sem `chat.replica.url`, com a URL JDBC do Banco B. Ative Desktop,
   Web e Publicidade no painel.
2. Inicie A com a URL JDBC do Banco A e
   `-Dchat.replica.url=https://<host-B>:8081/mensagens`. Ative os mesmos serviços.
   A verifica o histórico de B e envia mensagens anteriores ausentes (B deve
   estar vazio ou conter um prefixo idêntico). Cada nova confirmação exige
   persistência em B e A. O UUID do JSON impede regravações no mesmo banco,
   inclusive após reiniciar o Middleware.
3. No Desktop configure `-Dchat.middleware.host=<host-A>` e
   `-Dchat.middleware.reserva.host=<host-B>`. No Python use
   `--host <host-A> --host-reserva <host-B>`. No Web, configure
   `urlMiddleware` e `urlMiddlewareReserva` em `WEB-INF/web.xml`.
   Para teste em um único computador, use portas distintas nos dois processos
   e nos clientes (`chat.desktop.reserva.envio.port`,
   `chat.desktop.reserva.recepcao.port`, ou os argumentos Python
   `--porta-envio-reserva` e `--porta-recepcao-reserva`).
   Em hosts distintos, configure `-Dchat.web.bind=0.0.0.0` nos middlewares
   e libere as portas apenas para a rede da demonstração.
4. Configure o mesmo intervalo de publicidade nos dois e mantenha seus relógios
   sincronizados. Ambos enviam o identificador calculado pelo mesmo intervalo
   de tempo, de modo que B continua transmitindo após a parada de A.

Para manter a coleta de erros disponível durante a demonstração, ative
o coletor em B e configure seu endereço em `chat.logs.url` no Desktop
e `urlColetorErros` no Web. Cada Middleware mantém seus próprios arquivos
de erros internos.

Os clientes preferem A inicialmente e passam a B quando A fica indisponível.
O TCP confirma o UUID por um quadro JSON após a gravação; o HTTPS retorna
204. Avisos JSON de heartbeat a cada três segundos de inatividade permitem
detectar uma conexão TCP interrompida em até 20 segundos.
Os clientes não reenviam automaticamente mensagens cujo resultado foi incerto.
O cenário previsto é a interrupção de A (falha por parada); não há eleição
de líder ou failback automático. Depois que B assumir, mantenha A desligado
durante toda a contingência, mesmo que B ainda não tenha recebido mensagens
novas. A recusa iniciar quando detecta um histórico de B mais recente ou
divergente, mas históricos iguais não identificam qual servidor está sendo
usado pelos clientes.

Para retomar A em outro momento, interrompa primeiro os envios dos clientes,
preserve os bancos e sincronize o Banco A com o histórico de B. Mantenha B
acessível para a verificação inicial de A; só então inicie A e reinicie os
clientes para que todos prefiram novamente o principal.
Se uma replicação falhar, A interrompe seu atendimento para evitar confirmar
mensagens sem cópia; B continua operando se estiver acessível.

Um único processo Middleware hospeda três serviços independentes:

- Desktop: TCP com TLS, porta 6662 recebe uma mensagem JSON por conexão;
  porta 6661 transmite o histórico e as novidades, também em JSON.
- Web: HTTPS 8081, com GET e POST em `/mensagens`. Os JSPs fazem essas chamadas
  no servidor GlassFish; o navegador acessa o GlassFish por HTTPS em 8181.
- Coletor de erros: HTTPS 8082 com controle próprio, separado dos logs internos.
- GlassFish continua hospedando JSPs e `/figurinhas`, inclusive quando o serviço
  Web do Middleware está desligado. Encerrar o GlassFish impede novos acessos às
  imagens também no Desktop, mas não encerra os sockets TCP do Middleware.

Os serviços do Middleware usam TLS 1.2/1.3 com a identidade verificada pelo
cliente; não há fallback para conexão sem criptografia. TLS não autentica o
nickname do chat.
O bind HTTPS padrão é `127.0.0.1`, adequado quando GlassFish e Middleware estão
na mesma máquina. São configuráveis pelas opções de VM do Middleware:

```text
-Dchat.web.bind=127.0.0.1 -Dchat.web.port=8081
-Dchat.logs.bind=127.0.0.1 -Dchat.logs.port=8082
```

No `Chat_Cliente_Web/src/main/webapp/WEB-INF/web.xml`, `urlMiddleware` contém
`https://localhost:8081/mensagens`. Se os processos estiverem em máquinas distintas,
configure um endereço específico acessível ao GlassFish e atualize esse parâmetro.
Para o coletor receber erros de Desktop remotos, ajuste também `chat.logs.bind`
para o IP de rede do Middleware e libere a porta 8082 aos clientes da demonstração.
A API não tem autenticação: não deve ser exposta à Internet. Não há CORS habilitado;
requisições que trazem `Origin` são recusadas. Isso não substitui autenticação.

As dependências são MySQL Connector/J (JDBC clássico, sem X DevAPI/Protobuf)
e Gson, para serializar e interpretar JSON. O HTTP usa o módulo `jdk.httpserver`
do JDK completo; uma imagem Java reduzida precisa incluir esse módulo.

## Histórico compartilhado

`Util.inicializarRepositorio()` cria uma única instância de `RepositorioMensagensMySQL`
antes de disponibilizar Desktop/Web. O painel tenta carregar em segundo plano e
permanece disponível se falhar; cada ativação do chat pode tentar novamente.
O coletor não depende do repositório. Alternar Desktop/Web não recria o repositório
nem recarrega o banco. Os dois serviços recebem a mesma instância.

O repositório mantém `ArrayList<String>` com operações sincronizadas. Ao iniciar,
carrega a tabela `mensagens` por ordem de `id`. Cada envio usa uma conexão JDBC,
um INSERT parametrizado em auto-commit e uma linha por mensagem; só acrescenta à
RAM após executar com sucesso. Consultas devolvem cópias.
O banco usa `utf8mb4` para preservar acentos e emojis. Enquanto o banco estiver
indisponível, as consultas em RAM ainda funcionam, mas novas gravações falham.
As conexões têm limites de 3 segundos para conectar e 5 segundos para leitura.
Em uma perda de conexão durante o commit, o resultado pode ser incerto; reiniciar
o Middleware recarrega o histórico persistido. Não edite a tabela em paralelo com
o processo nesta etapa. Replicação e deduplicação serão tratadas no requisito de failover.

## Concorrência e encerramento

`ServicoDesktop` coordena as duas portas: ambas são abertas antes de iniciar os
listeners; falha em qualquer uma libera a outra. Cada conexão é atendida em
thread virtual. Há limite de 128 conexões por listener. A recepção permite até
3 segundos de inatividade e 5 segundos totais para cabeçalho e mensagem.
Uma falha de cliente/persistência não encerra o listener.

O envio mantém índice por cliente e consulta a RAM a cada 200 ms. Um monitor
fecha escritas bloqueadas por mais de 5 segundos. Na parada, o aviso de manutenção
é melhor esforço, com espera total de até 500 ms; depois os sockets são fechados.
O Desktop tenta reconectar a cada segundo também em EOF/erros inesperados,
reconstruindo a conversa a partir do histórico completo. Envios Desktop não têm
ACK no protocolo existente: fechar o stream não confirma persistência.

O HTTP usa executor próprio de threads virtuais. O provedor recebe padrões de
5 segundos para requisição e resposta, 128 conexões e 8 KiB de cabeçalhos;
propriedades `-Dsun.net.httpserver.*`/`-Djdk.httpserver.*` explícitas têm precedência.
Esses limites são definidos antes da primeira criação de HttpServer na JVM.
Os valores `maxReqTime=5` e `maxRspTime=5` são em segundos na implementação
OpenJDK 21 (`ServerImpl.getTimeMillis`), apesar da documentação do módulo
mencionar milissegundos. Referência: [fonte oficial do OpenJDK 21](https://github.com/openjdk/jdk21u/blob/master/src/jdk.httpserver/share/classes/sun/net/httpserver/ServerImpl.java).
Os timers do provedor têm granularidade própria, portanto o fechamento pode
ocorrer depois do valor nominal. A parada HTTP concede até 1 segundo aos
atendimentos e fecha o listener; cada reativação cria outro HttpServer/executor.

O painel usa SwingWorker para iniciar/encerrar, desabilita o respectivo botão
durante a transição e só apresenta ativo após o bind/start bem-sucedido. Falha
inesperada de listener TCP encerra o par e atualiza o painel. Serviços distintos
não compartilham flags de parada nem executores. Callbacks antigos são ignorados
após troca de geração. Fechar o painel apenas o oculta/descarta, como antes;
não equivale a desligar os serviços.

Na recepção Desktop e no HTTP, fechar a rede é seguido de `shutdown()` e espera
por tarefas limitada a 3 segundos, sem `shutdownNow()` nem cancelamento dos
workers de persistência. Uma gravação JDBC em andamento pode
terminar depois da parada; sua thread continua até concluir, preservando a ordem
persistência → RAM. A reativação usa novos listeners/executores e a mesma instância
do repositório; não precisa aguardar a gravação antiga para reabrir as portas.
O envio Desktop conserva interrupção das suas tarefas, pois elas não persistem.
Uma operação JDBC ainda pode reter o bloqueio compartilhado do repositório até
terminar ou atingir o timeout. Os serviços compartilham a JVM, o banco e o bloqueio do repositório:
a independência é de comunicação/controle, não isolamento de falhas de processo.
No Java 21, E/S dentro dos métodos sincronizados do repositório pode reter uma
carrier thread; não foi adicionada outra camada de concorrência.

## Protocolo JSON e tratamento de entradas

Os clientes e o Middleware usam o mesmo objeto JSON em UTF-8:

```json
{"tipo":"mensagem","remetente":"Ana","destinatario":"todos","conteudo":"Olá 👋<br>","id":"a8639933-0522-4ea0-9cd0-f76dfe0918af","timestamp":"2026-11-26T12:00:00Z"}
```

Todos os campos são strings. O identificador UUID é gerado no cliente a cada
novo envio, e o timestamp segue ISO 8601 em UTC. O destinatário é `todos`,
pois a conversa existente é coletiva. O conteúdo mantém o HTML restrito que
os clientes já exibem. O tipo `manutencao` é reservado para o aviso do servidor.
Em TCP cada objeto é precedido de 4 bytes com seu tamanho em bytes (inteiro
big-endian), seguidos do JSON, sem cabeçalho de serialização Java.
O limite por objeto transmitido é 262144 bytes. HTTP usa o mesmo objeto sem
o prefixo TCP. O MySQL armazena os objetos JSON na coluna existente `conteudo`;
linhas HTML anteriores são adaptadas na leitura sem alteração no banco.

- `GET /mensagens`: 200 com array `application/json; charset=UTF-8`, histórico completo
  e `Cache-Control: no-store`. Nenhum cursor/sessão fica no Middleware.
- `POST /mensagens`: exige `Content-Type: application/json`, contendo o objeto
  da mensagem. Responde 204 apenas depois de persistir e atualizar RAM.
- 400: JSON inválido, campos ausentes, UTF-8 malformado ou HTML não permitido.
- 413: corpo maior que 262144 bytes, inclusive com transferência chunked.
- 415: tipo/charset não suportado; 405: método inválido, com `Allow`; 404: caminho/query
  não suportado; 403: presença de `Origin`; 500: falha de persistência.
- Serviço parado: conexão recusada/encerrada, sem promessa de resposta 503.

`MensagemHtml` aceita somente as tags/atributos e imagens usados atualmente pelo
chat. Clientes escapam texto e nickname antes de gerar HTML; cores, avatares e
emojis Web são validados por listas. O mesmo filtro protege a exibição do
histórico legado sem modificar os dados gravados. HTML fora desse vocabulário
passa a aparecer como texto; ao adicionar novos recursos visuais, atualize a lista.
A filtragem usa um único Matcher sobre o texto original, reconhecendo tags na
posição corrente, sem buscar repetidamente `>` nem criar substrings de sufixos.
O custo é linear no tamanho da entrada, inclusive em sequências extensas de `<`.

### Limitação conhecida: mensagem histórica grande no Desktop

Se uma linha histórica exceder o limite do quadro JSON, o Desktop recebe um aviso
com o mesmo identificador. O contador avança e as mensagens seguintes continuam
na mesma conexão.

A mensagem original fica integralmente na RAM e no banco. O serviço Web continua
retornando o conteúdo completo, sujeito ao filtro de segurança; nem o aviso nem
a versão filtrada substituem os dados armazenados. Isso é proteção para entradas
históricas excepcionais, não suporte a mensagens arbitrariamente grandes: não
há fragmentação/remontagem nem relaxamento dos limites de
entrada. Um aviso pode reaparecer ao reconectar e reler o histórico.

Os JSPs preservam a sessão; JavaScript consulta o histórico periodicamente. Um HttpClient reutilizável usa timeout de
conexão de 2 segundos e de requisição de 5 segundos. A conversa consulta a cada
2 segundos. O formulário preserva o texto em falhas, confirma o sucesso sem
repetir o POST e nunca reenvia automaticamente.
Em timeout, o POST pode ter sido persistido: conferir a conversa antes de reenviar.
Não se introduziu deduplicação/garantia de exactly-once.

## Testes automatizados locais

Com JDK 21 no Windows, os scripts locais `Chat_Catalogo/tests/build-m6.ps1` e
`Chat_Catalogo/tests/verificar-m6.ps1` constroem e testam em pastas temporárias.
Ajuste os caminhos do JDK e Maven indicados nos scripts para sua instalação. Os
scripts e adaptações de teste para MySQL, JSON e TLS são mantidos localmente e não fazem
parte da entrega versionada. Os testes históricos em Git referem-se à versão com TXT.

## Regressão manual no Windows/GlassFish

1. Compile os três projetos e publique o WAR e as figurinhas no GlassFish
   conforme o procedimento acima.
2. Para demonstrar com dados isolados, configure o Middleware para um banco de
   demonstração e inicie o JAR, sem NetBeans.

3. Ative ambos os serviços. Entre em dois Desktops e duas sessões Web. Envie
   mensagens nos dois sentidos; confira acentos, emoji literal, carinhas, modos
   Fala/Grita/Xinga, todos os avatares e stickers. Digite `<script>` e tags no
   nickname/mensagem: devem aparecer como texto, sem execução.
4. Desative Desktop: confira manutenção/reconexão; Web continua enviando e
   consultando. Reative e confira reconstrução sem duplicações.
5. Desative Web: o formulário informa envio não confirmado, conversa mostra
   indisponibilidade, login/imagens continuam disponíveis e Desktop funciona.
   Reative: a conversa se recupera pelo refresh sem novo login.
6. Alterne repetidamente e rapidamente. Durante transições, somente o botão do
   serviço correspondente fica desabilitado; mover a janela continua possível.
7. Ocupe uma porta antes da ativação (na suíte, isso já é feito automaticamente)
   e confira que o painel não indica ativo nem deixa a outra porta TCP aberta.
8. Confira no banco remoto as mensagens confirmadas e reinicie o Middleware para
   comprovar a recarga do histórico. Não modifique os dados reais para simular falhas.
9. Demonstre `GET https://localhost:8081/mensagens` separadamente, com o certificado
   confiável. No navegador, as requisições continuam indo aos JSPs em 8181:
   o trecho 8081 é entre servidores. Uma conexão sem TLS deve falhar.

Não foram iniciados GlassFish nem interfaces gráficas durante a validação automatizada.

## Publicidade sincronizada

Publique novamente os recursos com `Recursos_Figurinhas/instalar-figurinhas.ps1`.
As duas propagandas estáticas de exemplo ficam em `/figurinhas/propagandas/1.png`
e `/figurinhas/propagandas/2.png` no GlassFish; o grupo pode substituí-las
por outras imagens PNG de 320 × 64 pixels antes da publicação.

No painel do Middleware, ative **Publicidade**. A cada 10 segundos, ele envia
o identificador 1 ou 2 para o grupo UDP multicast `239.255.42.42:6789`.
O intervalo é configurável com `-Dchat.publicidade.intervalo=5` na linha
de comando Java, antes de `-jar`. Apenas os identificadores circulam por UDP;
as imagens públicas são buscadas por HTTPS. O Desktop e o Python recebem
multicast diretamente; o WAR recebe os mesmos avisos e os transmite aos
navegadores por WebSocket seguro (WSS).

Use uma rede local com multicast habilitado (TTL 1) e permita UDP 6789
nas máquinas receptoras. Em máquinas com várias interfaces, informe
`-Dchat.multicast.interface=IP_LOCAL` ao Middleware, aos Desktops e ao JVM
do GlassFish; no Python use `--interface-multicast IP_LOCAL`.
O IP informado é o da interface de cada máquina, não o do Middleware.
Configure os endereços e certificados públicos do servidor web nos clientes
conforme os procedimentos TLS acima e no README do Python.

## Checklist de demonstração

- Com dois clientes Desktop e duas sessões Web, envie texto e imagens nos dois sentidos e confira o histórico após reconectar.
- Desative e reative Desktop e Web separadamente; confira que o outro serviço continua operando.
- Ative o coletor e provoque falhas controladas de cliente e serviço; confira os arquivos de log por tipo e serviço.
- Verifique o banco remoto, a recarga do histórico e a disponibilidade das figurinhas pelo GlassFish.
- Ative Publicidade e confira a mesma imagem alternando em dois Desktops,
  dois clientes Python e duas sessões Web, em máquinas da rede local.
