# Cliente Python

Terceiro cliente gráfico do chat, em Python 3 com Tkinter. Utiliza somente a
biblioteca padrão. Instale Python 3 (com Tcl/Tk) e execute sem IDE:

```powershell
python Chat_Cliente_Python/chat.py --host localhost --certificado C:/certificados/middleware.cer
```

Informe o nome/IP do Middleware que consta no certificado TLS e o caminho
do certificado **público** PEM exportado com `keytool -exportcert -rfc`.
Sem `--certificado`, o cliente usa a confiança padrão do sistema/Python.
A chave privada não é necessária no cliente.

Inicie o serviço Desktop do Middleware. O cliente envia na porta 6662 e recebe
na porta 6661 (configuráveis com `--porta-envio` e `--porta-recepcao`).
As conexões TCP usam TLS 1.2 ou 1.3, com verificação do nome do servidor.
O formato é o mesmo JSON UTF-8 dos demais clientes, com prefixo de 4 bytes
big-endian contendo seu tamanho.

Digite um apelido e envie mensagens de texto (incluindo emojis).
O histórico é compartilhado com os clientes Java. Imagens das mensagens
recebidas são identificadas em texto; a publicidade sincronizada será
integrada na etapa de multicast.
O envio é confirmado quando o próprio UUID retorna pelo histórico.
Em caso de desconexão o cliente volta a consultar o histórico automaticamente,
sem reenviar mensagens nem duplicar entradas já exibidas.

Para a demonstração, execute o comando em dois terminais e use apelidos distintos.
É necessário que as portas do Middleware estejam acessíveis na rede.

## Empacotar para a apresentação

O Python inclui o `zipapp`, que gera um aplicativo executável pelo interpretador,
sem IDE nem dependências adicionais. Empacote apenas o código do cliente:

```powershell
$pasta = Join-Path ([IO.Path]::GetTempPath()) ('chat-python-' + [guid]::NewGuid())
New-Item -ItemType Directory $pasta | Out-Null
Copy-Item Chat_Cliente_Python/chat.py "$pasta/__main__.py"
python -m zipapp $pasta -o Chat_Cliente_Python/chat.pyz
python Chat_Cliente_Python/chat.pyz --host localhost --certificado C:/certificados/middleware.cer
```

Distribua o arquivo `chat.pyz` e o certificado público aos computadores da
demonstração. O Python com Tkinter precisa estar instalado em cada computador.
