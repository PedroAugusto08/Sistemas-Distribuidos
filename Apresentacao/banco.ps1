# PC A: sobe o MySQL aceitando conexões da VPN. Banco "chat" é do Middleware A e "chat_b" do B
# (o B acessa remotamente pela VPN, então o colega não precisa instalar MySQL).
param([string]$Dados = "D:\ChatTools\mysql-data")
. "$PSScriptRoot\comum.ps1"
Read-Segredos
$bin = "C:\Program Files\MySQL\MySQL Server 8.4\bin"

$meuIp = Get-MeuIp
if ((Test-Porta 127.0.0.1 3306) -and -not (Test-Porta $meuIp 3306)) {
    # Já estava rodando só para este PC: reinicia aberto para a rede.
    & "$bin\mysqladmin.exe" -uroot shutdown
    for ($i = 0; $i -lt 20 -and (Test-Porta 127.0.0.1 3306); $i++) { Start-Sleep 1 }
}
if (-not (Test-Porta 127.0.0.1 3306)) {
    Start-Process "$bin\mysqld.exe" -ArgumentList "--datadir=`"$Dados`"", "--port=3306", "--bind-address=0.0.0.0" `
        -WindowStyle Minimized -RedirectStandardError "$LOGS\mysql.txt"
    for ($i = 0; $i -lt 30 -and -not (Test-Porta 127.0.0.1 3306); $i++) { Start-Sleep 1 }
}
if (-not (Test-Porta $meuIp 3306)) { throw "MySQL não subiu; veja $LOGS\mysql.txt" }

# Usuário da aplicação vindo da rede ZeroTier (ex.: 10.147.17.%), só nos dois bancos do chat.
$u = $env:CHAT_DB_USER; $s = $env:CHAT_DB_PASSWORD
$prefixo = $meuIp -replace "\.\d+$", ".%"   # vale para redes /24 (padrão do ZeroTier)
$sql = foreach ($h in @($prefixo)) {
    "CREATE USER IF NOT EXISTS '$u'@'$h' IDENTIFIED BY '$s';"
    "GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX ON chat.* TO '$u'@'$h';"
    "GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX ON chat_b.* TO '$u'@'$h';"
}
$sql | & "$bin\mysql.exe" -uroot
if ($LASTEXITCODE -ne 0) { throw "Não consegui criar o acesso remoto ao MySQL." }
Write-Host "MySQL pronto em $meuIp:3306 (bancos chat e chat_b)." -ForegroundColor Green
