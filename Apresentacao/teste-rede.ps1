# Diagnóstico antes da apresentação.
#   .\teste-rede.ps1            mostra o IP, testa as portas do A e do B e fica ouvindo o multicast
#   .\teste-rede.ps1 -Enviar    manda 10 pacotes multicast (rode num PC enquanto o outro ouve)
param([switch]$Enviar)
. "$PSScriptRoot\comum.ps1"
$meuIp = Get-MeuIp
$grupo = [Net.IPAddress]::Parse("239.255.42.42"); $porta = 6790   # 6790 para não brigar com o chat (6789)
Write-Host "Este PC na ZeroTier: $meuIp"

if ($Enviar) {
    $udp = New-Object Net.Sockets.UdpClient([Net.IPEndPoint]::new([Net.IPAddress]::Parse($meuIp), 0))
    $udp.Ttl = 1
    1..10 | ForEach-Object {
        $dados = [Text.Encoding]::ASCII.GetBytes("teste $_ de $meuIp")
        [void]$udp.Send($dados, $dados.Length, [Net.IPEndPoint]::new($grupo, $porta)); Start-Sleep 1
    }
    $udp.Close(); Write-Host "Enviados 10 pacotes."; return
}

$alvos = @(@("MySQL (A)", $IP_A, 3306), @("Desktop (A)", $IP_A, 6662), @("Web (A)", $IP_A, 8081),
           @("GlassFish (A)", $IP_A, 8181), @("Jogo (A)", $IP_A, $PORTA_JOGO), @("Desktop (B)", $IP_B, $B_PORTA_ENVIO),
           @("Web (B)", $IP_B, $B_PORTA_WEB))
foreach ($a in $alvos) {
    $ok = Test-Porta $a[1] $a[2]
    Write-Host ("{0,-14} {1}:{2}  {3}" -f $a[0], $a[1], $a[2], $(if ($ok) { "OK" } else { "fechado" })) -ForegroundColor $(if ($ok) { "Green" } else { "DarkGray" })
}

$udp = New-Object Net.Sockets.UdpClient
$udp.Client.SetSocketOption("Socket", "ReuseAddress", $true)
$udp.Client.Bind([Net.IPEndPoint]::new([Net.IPAddress]::Any, $porta))
$udp.JoinMulticastGroup($grupo, [Net.IPAddress]::Parse($meuIp))
$udp.Client.ReceiveTimeout = 20000
Write-Host "`nOuvindo multicast por 20 s. Rode '.\teste-rede.ps1 -Enviar' em outro PC agora."
$de = [Net.IPEndPoint]::new([Net.IPAddress]::Any, 0); $n = 0
try { while ($true) { $b = $udp.Receive([ref]$de); $n++; Write-Host "  recebido: $([Text.Encoding]::ASCII.GetString($b))" -ForegroundColor Green } }
catch { } finally { $udp.Close() }
if ($n -gt 0) { Write-Host "Multicast OK ($n pacotes)." -ForegroundColor Green } else { Write-Host "Nenhum multicast recebido." -ForegroundColor Red }
