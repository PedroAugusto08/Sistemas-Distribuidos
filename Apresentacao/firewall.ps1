# Todos os PCs, uma vez, como Administrador. Libera Java, Python e MySQL só para quem está na VPN.
. "$PSScriptRoot\comum.ps1"
$admin = ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole("Administrators")
if (-not $admin) { throw "Abra o PowerShell como Administrador para rodar este script." }

$vpn = Get-RedeZeroTier
Write-Host "Rede ZeroTier: $vpn"
$programas = @{ "Chat SD - Java" = (Get-Java) }
$py = Get-Command python -ErrorAction SilentlyContinue
if ($py) { $programas["Chat SD - Python"] = $py.Source }
$mysqld = "C:\Program Files\MySQL\MySQL Server 8.4\bin\mysqld.exe"
if (Test-Path $mysqld) { $programas["Chat SD - MySQL"] = $mysqld }

foreach ($nome in $programas.Keys) {
    Get-NetFirewallRule -DisplayName $nome -ErrorAction SilentlyContinue | Remove-NetFirewallRule
    foreach ($proto in "TCP", "UDP") {
        New-NetFirewallRule -DisplayName $nome -Direction Inbound -Action Allow -Protocol $proto `
            -Program $programas[$nome] -RemoteAddress $vpn -Profile Any | Out-Null
    }
    Write-Host "Liberado: $nome ($($programas[$nome]))"
}
# Ping entre os PCs ajuda a diagnosticar.
Get-NetFirewallRule -DisplayName "Chat SD - Ping" -ErrorAction SilentlyContinue | Remove-NetFirewallRule
New-NetFirewallRule -DisplayName "Chat SD - Ping" -Direction Inbound -Action Allow -Protocol ICMPv4 -RemoteAddress $vpn -Profile Any | Out-Null
Write-Host "Pronto. Para desfazer depois: Get-NetFirewallRule -DisplayName 'Chat SD*' | Remove-NetFirewallRule" -ForegroundColor Green
