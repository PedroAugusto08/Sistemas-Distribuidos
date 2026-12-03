# Carregado por todos os scripts: config, Java, segredos e o IP deste PC na VPN.
# Erros de cmdlets param o script; programas externos são conferidos com Exec.
$ErrorActionPreference = "Stop"
function Exec([scriptblock]$bloco) {
    $antes = $ErrorActionPreference; $ErrorActionPreference = "Continue"
    try { & $bloco 2>&1 | ForEach-Object { "$_" } } finally { $ErrorActionPreference = $antes }
    if ($LASTEXITCODE -ne 0) { throw "Falhou (código $LASTEXITCODE): $bloco" }
}
$KIT = $PSScriptRoot
. "$KIT\config.ps1"

$BIN   = "$KIT\bin"
$CERTS = "$KIT\certs"
$LOGS  = "$KIT\logs"
New-Item -ItemType Directory -Force $LOGS | Out-Null

function Get-Java([string]$exe = "java") {
    $jdk = "C:\Program Files\Microsoft\jdk-21.0.13.103-hotspot\bin\$exe.exe"
    if (Test-Path $jdk) { return $jdk }
    if ($env:JAVA_HOME -and (Test-Path "$env:JAVA_HOME\bin\$exe.exe")) { return "$env:JAVA_HOME\bin\$exe.exe" }
    $cmd = Get-Command $exe -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    throw "Java 21 não encontrado. Instale um JDK 21 e tente de novo."
}

# IP deste PC na rede ZeroTier (a placa de rede se chama "ZeroTier One [id da rede]").
function Get-IpZeroTier {
    $placas = Get-NetAdapter | Where-Object { $_.Name -like "ZeroTier*" -and $_.Status -eq "Up" }
    $ip = $placas | ForEach-Object { Get-NetIPAddress -InterfaceIndex $_.ifIndex -AddressFamily IPv4 -ErrorAction SilentlyContinue } |
        Select-Object -First 1
    if (-not $ip) { throw "ZeroTier sem IP neste PC. Entrou na rede e foi autorizado no my.zerotier.com?" }
    return $ip
}
function Get-MeuIp { (Get-IpZeroTier).IPAddress }
function Get-RedeZeroTier {   # ex.: 10.147.17.0/24, para o firewall
    $ip = Get-IpZeroTier
    $bytes = ([Net.IPAddress]$ip.IPAddress).GetAddressBytes(); [array]::Reverse($bytes)
    $n = [BitConverter]::ToUInt32($bytes, 0) -band ([uint32]::MaxValue -shl (32 - $ip.PrefixLength))
    $b = [BitConverter]::GetBytes([uint32]$n); [array]::Reverse($b)
    "$([Net.IPAddress]::new($b))/$($ip.PrefixLength)"
}

function Read-Segredos {
    $arquivo = "$KIT\segredos.env"
    if (-not (Test-Path $arquivo)) { throw "Falta segredos.env na pasta do kit (peça para quem gerou o kit)." }
    Get-Content $arquivo | Where-Object { $_ -match '^\s*([A-Z_]+)=(.*)$' } | ForEach-Object {
        Set-Item "env:$($Matches[1])" $Matches[2]
    }
}

function Test-Porta([string]$ip, [int]$porta) {
    $c = New-Object Net.Sockets.TcpClient
    try { return $c.ConnectAsync($ip, $porta).Wait(2000) -and $c.Connected } catch { return $false } finally { $c.Dispose() }
}
