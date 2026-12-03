# Único arquivo que muda antes da apresentação: os IPs de cada PC na rede ZeroTier
# (aparecem em my.zerotier.com, coluna "Managed IPs").
# Todo mundo usa a MESMA cópia deste arquivo.

# PC A: MySQL, Middleware A, GlassFish (cliente web) e servidor do jogo da memória
$IP_A = "10.111.165.131"

# PC B: Middleware B (reserva). Para testar sozinho, deixe igual ao IP_A.
$IP_B = "10.111.165.131"

# Portas do Middleware B. Com A e B no MESMO PC precisam ser diferentes (7661/7662/9081);
# com o B em outro PC, volte para 6661/6662/8081.
$B_PORTA_RECEPCAO = 7661   # o cliente recebe mensagens por aqui
$B_PORTA_ENVIO    = 7662   # o cliente envia mensagens por aqui
$B_PORTA_WEB      = 9081   # HTTPS da réplica (A -> B)

$PORTA_JOGO = 1099
