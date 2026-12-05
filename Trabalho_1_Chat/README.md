# Trabalho 1 · Chat distribuído

Sala de bate-papo com três clientes interoperáveis: Java Swing, Web (JSP e JavaScript) e Python/Tkinter. Eles compartilham histórico, texto, emojis e figurinhas. O middleware grava no MySQL remoto, pode replicar para uma segunda instância e distribui avisos de publicidade sincronizados.

| Módulo | Responsabilidade |
| --- | --- |
| `Chat_Middleware_Service` | Painel Swing, sockets TCP/TLS, API HTTPS, persistência JDBC, replicação, publicidade e coletor de erros. |
| `Chat_Cliente_Desktop` | Cliente Java Swing para envio e recepção via TCP/TLS. |
| `Chat_Cliente_Python` | Cliente gráfico Tkinter com o mesmo protocolo de sockets. |
| `Chat_Cliente_Web` | WAR com JSPs que chamam o middleware via HTTPS. Recebe multicast no GlassFish e entrega avisos aos navegadores via WSS. |
| `Chat_Catalogo` | Contratos comuns de JSON, catálogo de mídias e publicidade, compilados com os projetos Java. |
| `Recursos_Figurinhas` | Catálogo, avatares, emojis, figurinhas, publicidade e script de publicação. |
| `../Compartilhado/Chat_Swing` | Tema Swing usado no desktop e no painel do middleware. |

## Comunicação e persistência

`MensagemJson` implementa JSON UTF-8 com `tipo`, `remetente`, `destinatario`, `conteudo`, `id` (UUID) e `timestamp`. Em TCP, quatro bytes em ordem de rede indicam o tamanho do JSON. As conexões de envio e histórico usam portas distintas. O envio por TCP recebe um quadro `confirmacao` com o UUID depois da gravação. O Web recebe HTTP 204 no POST bem-sucedido. O Python valida a confirmação no socket e usa a chegada do UUID no histórico para atualizar a interface. Se o resultado de um envio ficar incerto, confira o histórico antes de tentar outra vez.

`RepositorioMensagensMySQL` carrega o histórico em memória e grava por JDBC antes de divulgar novas mensagens. O esquema usa `utf8mb4`, uma linha por mensagem e uma coluna gerada com índice único de UUID. O armazenamento em TXT não faz parte da execução. `RepositorioReplicado` verifica se o histórico de B é um prefixo compatível na inicialização, completa o que falta e, nas novas gravações, envia a B por HTTPS antes de persistir em A.

| Serviço | Porta padrão | Tráfego |
| --- | --- | --- |
| TCP/TLS | 6662 / 6661 | Cliente envia ao middleware / recebe histórico e avisos. |
| HTTPS do middleware | 8081 | GET e POST em `/mensagens`. |
| HTTPS do coletor | 8082 | Relatos de erro em `/erros/clientes`. |
| HTTPS do GlassFish | 8181 | Navegador, WebSocket seguro e imagens em `/figurinhas`. |
| UDP multicast | 6789 | ID de anúncio no grupo `239.255.42.42`, TTL 1. |
| MySQL | 3306 | Conexões JDBC dos middlewares. |

## Preparação e compilação

Instale JDK 21 completo (inclui `jdk.httpserver`), Maven, MySQL 8.4 ou superior, GlassFish 8 para Jakarta EE e Python 3.11+ com Tcl/Tk. Use PowerShell 7.1 ou superior na pasta deste trabalho. Os comandos de senha utilizam a opção `Read-Host -MaskInput`, disponível a partir dessa versão. Os POMs declaram Gson 2.15.0 e MySQL Connector/J 26.10.0. O Web declara a API Jakarta EE 11 como fornecida pelo servidor. O requisito Python fixa Pillow 13.0.0.

```powershell
mvn -f Chat_Middleware_Service/pom.xml package
mvn -f Chat_Cliente_Desktop/pom.xml package
mvn -f Chat_Cliente_Web/pom.xml package
python -m venv .venv
& ./.venv/Scripts/python.exe -m pip install -r Chat_Cliente_Python/requirements.txt
```

Distribua os JARs Java de execução com seu respectivo diretório `target/lib`; ao distribuir o cliente Python como fonte, preserve o catálogo no caminho relativo do repositório. Compile o WAR depois de ajustar o descriptor conforme o passo abaixo.

## Implantação em rede

Escolha nomes ou IPs alcançáveis na LAN/VPN para A, B, o GlassFish e os bancos. A e B são **papéis de middleware**. Cada um precisa de seu próprio banco e os bancos podem estar em outros hosts. Na topologia cruzada da apresentação, cada middleware acessava o MySQL do outro computador. Mantenha B e a hospedagem Web acessíveis ao interromper A.

1. **Bancos.** Em cada instância MySQL de destino, execute o SQL como administrador. Em Windows, informe o caminho absoluto ao usar `SOURCE` no cliente MySQL.

   ```powershell
   mysql --host 'banco.exemplo' --user root -p
   ```

   ```sql
   SOURCE C:/caminho/Trabalho_1_Chat/Chat_Middleware_Service/banco.sql;
   CREATE USER 'chat_app'@'<IP-do-middleware>' IDENTIFIED BY '<senha-local>' REQUIRE SSL;
   GRANT SELECT, INSERT ON chat.mensagens TO 'chat_app'@'<IP-do-middleware>';
   ```

   Na topologia cruzada da apresentação, o **Middleware A** acessa o banco **`chat` no host de B**, usando `jdbc:mysql://<host-B>:3306/chat`. O **Middleware B** acessa o banco **`chat_b` no host de A**, usando `jdbc:mysql://<host-A>:3306/chat_b`. O script `banco.sql` cria e seleciona `chat`. Para preparar `chat_b`, faça uma cópia local do SQL, substitua `CREATE DATABASE IF NOT EXISTS chat` por `CREATE DATABASE IF NOT EXISTS chat_b` e `USE chat;` por `USE chat_b;`, e execute a cópia no host de A. Crie a conta e conceda `SELECT, INSERT` em `chat_b.mensagens` ao endereço do Middleware B. Para o banco `chat`, conceda essas permissões em `chat.mensagens` ao endereço do Middleware A. Ajuste a URL JDBC no comando de cada middleware. Essas são duas instâncias de MySQL com bancos independentes.

   Para o esquema antigo, selecione o banco existente e execute `Chat_Middleware_Service/migrar-uuid.sql` uma vez, após backup. Permita 3306 somente a partir do middleware correspondente.

2. **Certificados.** Fora do repositório, gere um PKCS12 por middleware e exporte o certificado público em PEM. Repita para B com outro arquivo e alias. Substitua os nomes e IPs de exemplo pelos que os clientes vão usar; inclua também `localhost` se fizer acesso local por esse nome.

   ```powershell
   keytool -genkeypair -alias middleware-a -keyalg RSA -keysize 2048 -validity 365 -storetype PKCS12 -keystore middleware-a.p12 -dname "CN=chat-a.exemplo" -ext "SAN=dns:chat-a.exemplo,ip:192.0.2.10"
   keytool -exportcert -rfc -alias middleware-a -keystore middleware-a.p12 -file middleware-a.cer
   keytool -importcert -alias middleware-a -file middleware-a.cer -storetype PKCS12 -keystore chat-trust.p12
   keytool -importcert -alias middleware-b -file middleware-b.cer -storetype PKCS12 -keystore chat-trust.p12
   Get-Content middleware-a.cer,middleware-b.cer | Set-Content -Encoding Ascii middleware-publicos.pem
   ```

   Confira as impressões digitais. A chave privada fica com seu middleware. A deve confiar no certificado de B. Importe os certificados públicos A/B no truststore do domínio GlassFish (normalmente `config/cacerts.p12` ou `config/cacerts.jks`), com `keytool -importcert` e aliases próprios. Configure o listener HTTPS do GlassFish com certificado válido para o nome/IP acessado. Importe o certificado público do GlassFish no truststore dos clientes Java quando necessário, confie nele no navegador e ofereça o PEM ao Python.

3. **GlassFish.** Em `Chat_Cliente_Web/src/main/webapp/WEB-INF/web.xml`, preencha `urlMiddleware` e `urlMiddlewareReserva` com as URLs HTTPS `/mensagens` de A e B. Preencha `urlFigurinhas` e `urlCatalogoBase` com a URL HTTPS do GlassFish terminada em `/figurinhas`; a primeira é usada na interface e a segunda na verificação do catálogo. Se usar o coletor, preencha `urlColetorErros` com seu endpoint HTTPS. Recompile o WAR.

   ```powershell
   $gf = 'C:/caminho/glassfish8/glassfish'
   $dominio = 'domain1'
   $ipGlassFish = '192.0.2.10' # IP local da interface LAN/VPN no GlassFish
   $asadmin = Join-Path $gf 'bin/asadmin.bat'
   mvn -f Chat_Cliente_Web/pom.xml package
   ./Recursos_Figurinhas/instalar-figurinhas.ps1 -GlassFishHome $gf -Dominio $dominio -CatalogoJar Chat_Middleware_Service/target/Chat_Middleware_Service-1.0-SNAPSHOT.jar
   & $asadmin start-domain $dominio
   & $asadmin create-jvm-options "-Dchat.multicast.interface=$ipGlassFish"
   & $asadmin restart-domain $dominio
   & $asadmin deploy --contextroot Chat_Cliente_Web Chat_Cliente_Web/target/Chat_Cliente_Web-1.0-SNAPSHOT.war
   ```

   Em um domínio já configurado, verifique se a opção JVM já existe antes de criá-la. Abra `https://<host-glassfish>:8181/Chat_Cliente_Web/` com o certificado confiável.

4. **Middlewares.** Execute a configuração abaixo em cada host, em terminais separados, informando o banco, o certificado e o IP local correspondentes. Em A, o valor de `$reserva` é a URL HTTPS de B. Inicie B primeiro e habilite Desktop, Web e Publicidade no painel. Em seguida, inicie A da mesma forma.

   ```powershell
   $env:CHAT_DB_URL = 'jdbc:mysql://<host-do-banco>:3306/<nome-do-banco>' # chat em A; chat_b em B
   $env:CHAT_DB_USER = 'chat_app'
   $env:CHAT_DB_PASSWORD = Read-Host 'Senha do MySQL' -MaskInput
   $env:CHAT_TLS_KEYSTORE = 'C:/certificados/middleware-do-host.p12'
   $env:CHAT_TLS_PASSWORD = Read-Host 'Senha do PKCS12' -MaskInput
   $ipLocal = '192.0.2.10'
   $reserva = '' # Em A: https://<host-B>:8081/mensagens
   $opcoes = @("-Dchat.web.bind=$ipLocal", "-Dchat.logs.dir=$env:TEMP/chat-logs",
               "-Dchat.multicast.interface=$ipLocal", '-Dchat.publicidade.intervalo=10')
   if ($reserva) {
       $trust = 'C:/certificados/chat-trust.p12'
       $senhaTrust = Read-Host 'Senha do truststore' -MaskInput
       $opcoes += "-Dchat.replica.url=$reserva", "-Djavax.net.ssl.trustStore=$trust",
                  "-Djavax.net.ssl.trustStorePassword=$senhaTrust"
   }
   java @opcoes -jar Chat_Middleware_Service/target/Chat_Middleware_Service-1.0-SNAPSHOT.jar
   ```

   O driver JDBC exige TLS. Configure `sslMode=VERIFY_IDENTITY` na URL e a confiança do certificado MySQL quando precisar validar a identidade do servidor. Para o coletor remoto, ative-o no painel, ajuste `chat.logs.bind` e use `chat.logs.url` no Desktop. Se o GlassFish estiver em outro host, configure o token em `chat.logs.web.token` dos dois lados e autorize o IP do GlassFish com `chat.logs.web.peer` no coletor. Mantenha segredos fora dos arquivos versionados.

5. **Clientes.** No Desktop, informe A e B, a URL do GlassFish e a interface local de multicast. No Python, passe os certificados públicos dos dois middlewares e do GlassFish. Substitua os nomes e IPs pelos da sua rede.

   ```powershell
   $fig = 'https://glassfish.exemplo:8181/figurinhas'
   $ipLocal = '192.0.2.21'
   $trust = 'C:/certificados/chat-trust.p12'
   $senhaTrust = Read-Host 'Senha do truststore' -MaskInput
   java "-Djavax.net.ssl.trustStore=$trust" "-Djavax.net.ssl.trustStorePassword=$senhaTrust" '-Dchat.middleware.host=chat-a.exemplo' '-Dchat.middleware.reserva.host=chat-b.exemplo' "-Dchat.figurinhas.url=$fig" "-Dchat.multicast.interface=$ipLocal" -jar Chat_Cliente_Desktop/target/Chat_Cliente_Desktop-1.0-SNAPSHOT.jar

   & ./.venv/Scripts/python.exe Chat_Cliente_Python/chat.py --host chat-a.exemplo --host-reserva chat-b.exemplo --certificado C:/certificados/middleware-publicos.pem --url-figurinhas $fig --certificado-imagens C:/certificados/glassfish.cer --interface-multicast $ipLocal
   ```

## Demonstração e limites

- Abra duas instâncias de cada modalidade em vários hosts. Troque mensagens e mídias entre as seis instâncias, confira a mesma publicidade e compare os UUIDs nos dois bancos. Interrompa o processo A e verifique a continuidade em B, inclusive novos registros e anúncios. A publicidade exige entrega UDP na interface selecionada e relógios A/B sincronizados. Em navegadores, o GlassFish recebe UDP e retransmite via WSS.
- Os clientes TCP detectam falha de recepção e passam ao reserva. O Web muda de destino após uma consulta malsucedida ao principal; falha de POST por si só não dispara reenvio. TLS protege o transporte. A aplicação não autentica apelidos. Restrinja o acesso à rede da prática.
- Se A falhar durante uma gravação, o cliente pode ficar sem confirmação. O cenário previsto é falha por parada de A, sem eleição ou retorno automático ao principal. Para retornar a A, pare os envios, preserve os bancos, sincronize A a partir de B, suba A com B acessível e reinicie os clientes.
- A e B em um host exigem portas distintas. Configure `chat.web.port`, `chat.desktop.envio.port` e `chat.desktop.recepcao.port` em B, as opções `chat.desktop.reserva.*.port` no Desktop, `--porta-envio-reserva` e `--porta-recepcao-reserva` no Python e as URLs Web com a porta correspondente.
- O catálogo publicado deve coincidir com o compilado. Sem ele, novos envios de imagens ficam indisponíveis. Uma mensagem histórica grande demais para um quadro TCP pode aparecer como aviso no cliente Java, sem alteração dos dados persistidos.

## Verificações locais

Execute os testes abaixo na pasta deste trabalho. Os testes Web usam Node.js e o de catálogo Python usa o mesmo ambiente do cliente.

```powershell
node Chat_Cliente_Web/tests/conexao.test.js
node Chat_Cliente_Web/tests/historico-alinhamento.test.js
& ./.venv/Scripts/python.exe Chat_Cliente_Python/tests/catalogo_test.py
```


Depois dos builds e da instalação do Pillow, a regressão de replicação usa uma instalação MySQL 8.4 indicada por parâmetro. Abra um PowerShell dedicado e execute na pasta do trabalho:

```powershell
./scripts/verificar-replicacao.ps1 -MySqlHome 'C:/caminho/mysql-8.4'
```

O script usa as portas locais 33307, 18881, 16661 e 16662, cria dois bancos descartáveis e encerra os processos que iniciou. Certificados, logs e dados de teste ficam na pasta temporária indicada na saída. A regressão cobre deduplicação, recarga MySQL, failover nos três clientes e multicast após A parar.

Para o teste TLS, gere um PKCS12 de teste com SAN apenas `dns:localhost`, importe o certificado público em um truststore temporário e configure `CHAT_TLS_KEYSTORE` e `CHAT_TLS_PASSWORD` com os dados temporários. Use `$trust` e `$senhaTrust` para o truststore do teste.

```powershell
$teste = (New-Item -ItemType Directory (Join-Path $env:TEMP ('chat-tls-' + [guid]::NewGuid()))).FullName
$cp = 'Chat_Middleware_Service/target/classes;Chat_Middleware_Service/target/lib/*;Chat_Cliente_Web/target/classes;Chat_Cliente_Desktop/target/classes'
javac -encoding UTF-8 -cp $cp -d $teste Chat_Middleware_Service/tests/TlsLocalTest.java
java "-Djavax.net.ssl.trustStore=$trust" "-Djavax.net.ssl.trustStorePassword=$senhaTrust" -cp "$teste;$cp" pacote.TlsLocalTest
```

Opcionalmente, empacote o cliente Python para distribuição sem a árvore dos fontes. Em cada máquina, mantenha Python, Tkinter e Pillow instalados e use os mesmos argumentos de rede e de certificados descritos acima.

```powershell
$pacote = (New-Item -ItemType Directory (Join-Path $env:TEMP ('chat-python-' + [guid]::NewGuid()))).FullName
Copy-Item Chat_Cliente_Python/chat.py "$pacote/__main__.py"
Copy-Item Recursos_Figurinhas/figurinhas/catalogo.tsv "$pacote/catalogo.tsv"
& ./.venv/Scripts/python.exe -m zipapp $pacote -o Chat_Cliente_Python/chat.pyz
& ./.venv/Scripts/python.exe Chat_Cliente_Python/chat.pyz --help
```
