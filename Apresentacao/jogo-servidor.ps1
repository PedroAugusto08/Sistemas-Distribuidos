# PC A: servidor do jogo da memória (RMI). Uma partida por execução; para jogar de novo, rode outra vez.
param([int]$Porta)
. "$PSScriptRoot\comum.ps1"
if (-not $Porta) { $Porta = $PORTA_JOGO }
$jar = Get-ChildItem "$BIN\jogo\Memoria_Servidor*.jar" | Select-Object -First 1
Write-Host "Servidor do jogo em $(Get-MeuIp):$Porta" -ForegroundColor Green
& (Get-Java) "-Djava.rmi.server.hostname=$(Get-MeuIp)" -jar $jar.FullName $Porta
