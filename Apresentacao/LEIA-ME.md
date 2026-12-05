# Apresentação em rede (ZeroTier)

Rede: `633e31d8a24ed1c7` (SD-trabalhoFinal). Em cada PC: JDK 21; no PC do cliente Python também Python 3.
Na primeira vez que for rodar `.ps1`, libere os scripts nesta janela:
`Set-ExecutionPolicy -Scope Process Bypass`

## Quem faz o quê

Bancos cruzados: cada Middleware grava no MySQL do **outro** PC pela rede, com TLS (requisito de banco remoto).
Para o failover, feche só o Middleware A: o PC A precisa continuar ligado, porque o banco do B está nele.


| PC | Roda |
|---|---|
| **A** (Henrique) | Middleware A, MySQL com o banco `chat_b` (do Middleware B), GlassFish/cliente web, servidor do jogo |
| **B** (colega 1) | Middleware B, MySQL com o banco `chat` (do Middleware A) |
| **todos** | clientes Desktop, Python, navegador e jogo |

## Uma vez, antes do dia

1. Cada colega: `entrar-na-rede.ps1` (como Administrador) e manda o endereço que aparecer.
   O dono da rede marca o aparelho como autorizado em central.zerotier.com → Member Devices.
2. Anotar os IPs (coluna ZT IP) em `config.ps1`: `$IP_A` e `$IP_B`.
   Com o B em outro PC, as portas do B voltam para 6661 / 6662 / 8081.
3. PC A: `certificados.ps1`, depois `empacotar.ps1`. Mandar `kit-apresentacao.zip` só para o grupo
   (leva `segredos.env`). Cada um descompacta numa pasta.
4. Todos: `firewall.ps1` como Administrador.
5. Ensaio: `teste-rede.ps1` num PC e `teste-rede.ps1 -Enviar` no outro: tem que aparecer "Multicast OK".

## No dia, nesta ordem

1. PC A e PC B: `zerar-bancos.ps1` (começa com histórico limpo; guarda backup em `logs\`).
2. PC A: `iniciar-pc-a.ps1` (MySQL, GlassFish e servidor do jogo).
3. PC B: `iniciar-pc-b.ps1` (MySQL e Middleware B) → ativar Desktop, Web, Coletor e Publicidade.
   Na primeira vez ele instala o MySQL sozinho (winget).
4. PC A: `middleware.ps1 A` → ativar os quatro. Se o A acusar "Históricos divergentes",
   feche os dois Middlewares, rode `zerar-bancos.ps1` nos dois PCs e repita 3 e 4.
5. Clientes em qualquer PC: `desktop.ps1`, `python.ps1`, navegador em
   `https://IP_A:8181/Chat_Cliente_Web-1.0-SNAPSHOT/` (aceitar o aviso do certificado).

## Roteiro do Trabalho 1

- Mensagens entre Desktop, Python e Web em PCs diferentes (JSON + TLS, novo cliente em outra linguagem).
- Propaganda trocando no topo dos clientes a cada 10 s (multicast UDP).
- Várias instâncias: abrir dois `desktop.ps1`.
- Banco remoto e replicação: `chat` (no PC B) e `chat_b` (no PC A) com as mesmas mensagens.
- Failover: fechar o Middleware A; Desktop e Python passam a "reserva B" e a conversa continua.

## Roteiro do Trabalho 2 (jogo da memória RMI)

PC A: o servidor já está aberto pelo `iniciar-pc-a.ps1`. Cada jogador: `jogo.ps1 Nome`.
Para outra partida, feche a janela do servidor e rode `jogo-servidor.ps1` de novo.

## Se algo falhar

- `teste-rede.ps1` mostra quais portas do A e do B respondem.
- Logs de cada Middleware em `logs\middleware-A` e `logs\middleware-B`.
- "ZeroTier sem IP": o PC não foi autorizado no painel ou o ZeroTier está desligado.
