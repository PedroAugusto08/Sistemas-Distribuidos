# Cliente Python

Terceiro cliente gráfico do chat, em Python 3.11+ com Tkinter. O Pillow cuida do
redimensionamento de PNG/GIF e da composição e duração dos quadros animados,
inclusive os GIFs com transparência. Instale Python 3 (com Tcl/Tk), a
dependência na versão validada e execute sem IDE:

```powershell
python -m pip install -r Chat_Cliente_Python/requirements.txt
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

Entre com um apelido de até 20 caracteres, avatar e cor. A sala exibe os
balões próprios à direita, recebidos à esquerda, além de temas claro e escuro.
O seletor tem duas abas: Emojis (Unicode e GIF) e Figurinhas (PNG e GIF).
Unicode é inserido no cursor/seleção; imagens são mensagens independentes
e preservam o rascunho e sua seleção.
O histórico é compartilhado com os clientes Java, com imagens animadas.
Durante a leitura de mensagens antigas, novas mensagens não deslocam a
rolagem para o final. A publicidade multicast aparece em um espaço próprio.
Avatares, emojis e figurinhas são baixados do GlassFish por HTTPS. Para liberar
o envio de imagens, o `catalogo.tsv` publicado precisa coincidir com o catálogo
da distribuição (`Recursos_Figurinhas/figurinhas/catalogo.tsv`).
O envio é confirmado quando o próprio UUID retorna pelo histórico.
Em caso de desconexão o cliente volta a consultar o histórico automaticamente,
sem reenviar mensagens nem duplicar entradas já exibidas.

Para failover, acrescente `--host-reserva <host-B>` e use um arquivo PEM
contendo os certificados públicos confiáveis dos dois middlewares em
`--certificado`. Se B utilizar portas diferentes, configure também
`--porta-envio-reserva` e `--porta-recepcao-reserva`. Após conectar a B,
o cliente permanece nele até ser reiniciado. Os avisos periódicos do servidor
permitem detectar até uma conexão TCP que ficou silenciosa.

Para a demonstração, execute o comando em dois terminais e use apelidos distintos.
É necessário que as portas do Middleware estejam acessíveis na rede.

Para publicidade em outra máquina, use também
`--url-figurinhas https://SERVIDOR_WEB:8181/figurinhas` e
`--certificado-imagens C:/certificados/glassfish.cer` (certificado público PEM
do servidor web, quando não estiver na confiança padrão). Se houver várias
placas de rede, informe `--interface-multicast IP_LOCAL`.

## Empacotar para a apresentação

O Python inclui o `zipapp`, que gera um aplicativo executável pelo interpretador,
sem IDE. Empacote o código do cliente e o mesmo arquivo de catálogo da distribuição:

```powershell
$pasta = Join-Path ([IO.Path]::GetTempPath()) ('chat-python-' + [guid]::NewGuid())
New-Item -ItemType Directory $pasta | Out-Null
Copy-Item Chat_Cliente_Python/chat.py "$pasta/__main__.py"
Copy-Item Recursos_Figurinhas/figurinhas/catalogo.tsv "$pasta/catalogo.tsv"
python -m zipapp $pasta -o Chat_Cliente_Python/chat.pyz
python Chat_Cliente_Python/chat.pyz --host localhost --certificado C:/certificados/middleware.cer
```

Distribua `chat.pyz`, `requirements.txt` e os certificados públicos aos
computadores da demonstração. O Python com Tkinter e o Pillow precisam estar
instalados em cada computador. Os recursos de imagem continuam no GlassFish.
