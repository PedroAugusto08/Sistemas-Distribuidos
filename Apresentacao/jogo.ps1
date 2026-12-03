# Cada jogador, no próprio PC:  .\jogo.ps1 Ana
param([Parameter(Mandatory)][string]$Nome, [int]$Porta)
. "$PSScriptRoot\comum.ps1"
if (-not $Porta) { $Porta = $PORTA_JOGO }
$jar = Get-ChildItem "$BIN\jogo\Memoria_Cliente*.jar" | Select-Object -First 1
# hostname = IP deste PC: o servidor abre conexão de volta para mandar as jogadas (callback).
Start-Process (Get-Java javaw) -ArgumentList "-Djava.rmi.server.hostname=$(Get-MeuIp)", "-jar", "`"$($jar.FullName)`"", $IP_A, $Porta, $Nome
