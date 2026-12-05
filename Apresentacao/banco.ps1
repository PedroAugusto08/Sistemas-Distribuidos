# PC A e PC B: sobe o MySQL deste PC aberto para a rede ZeroTier.
# Bancos cruzados: cada Middleware grava no banco do OUTRO computador (conexão remota).
#   PC A guarda "chat_b"  -> usado pelo Middleware B
#   PC B guarda "chat"    -> usado pelo Middleware A
# Se o MySQL não estiver instalado, instala pelo winget e cria os dados em mysql-data\ (root sem senha).
param([string]$Dados)
. "$PSScriptRoot\comum.ps1"
Read-Segredos
$meuIp = Get-MeuIp

function Get-MySqlBin {
    $pasta = Get-ChildItem "C:\Program Files\MySQL\MySQL Server *\bin" -Directory -ErrorAction SilentlyContinue |
        Sort-Object FullName -Descending | Select-Object -First 1
    if ($pasta) { return $pasta.FullName }
}
$bin = Get-MySqlBin
if (-not $bin) {
    Write-Host "Instalando o MySQL (winget)..."
    winget install --id Oracle.MySQL -e --silent --accept-package-agreements --accept-source-agreements
    $bin = Get-MySqlBin
    if (-not $bin) { throw "MySQL não foi instalado. Instale o MySQL 8 e rode de novo." }
}

if (-not $Dados) { $Dados = if (Test-Path "D:\ChatTools\mysql-data") { "D:\ChatTools\mysql-data" } else { "$KIT\mysql-data" } }
if ((Test-Porta 127.0.0.1 3306) -and -not (Test-Porta $meuIp 3306)) {
    # Rodando só para este PC: tenta reiniciar aberto para a rede.
    try { Exec { & "$bin\mysqladmin.exe" -uroot shutdown } } catch { }
    for ($i = 0; $i -lt 20 -and (Test-Porta 127.0.0.1 3306); $i++) { Start-Sleep 1 }
    if (Test-Porta 127.0.0.1 3306) {
        throw "O MySQL deste PC só aceita conexões locais. No my.ini, use bind-address=0.0.0.0 e reinicie o serviço MySQL."
    }
}
if (-not (Test-Porta 127.0.0.1 3306)) {
    if (-not (Test-Path "$Dados\mysql")) {
        Write-Host "Criando dados do MySQL em $Dados"
        New-Item -ItemType Directory -Force $Dados | Out-Null
        Exec { & "$bin\mysqld.exe" --initialize-insecure "--datadir=$Dados" }
    }
    Start-Process "$bin\mysqld.exe" -ArgumentList "--datadir=`"$Dados`"", "--port=3306", "--bind-address=0.0.0.0" `
        -WindowStyle Minimized -RedirectStandardError "$LOGS\mysql.txt"
    for ($i = 0; $i -lt 30 -and -not (Test-Porta $meuIp 3306); $i++) { Start-Sleep 1 }
}
if (-not (Test-Porta $meuIp 3306)) { throw "MySQL não está acessível em ${meuIp}:3306; veja $LOGS\mysql.txt" }

# Qual banco fica aqui e de qual IP vem o Middleware que usa ele.
$bancos = @()
if ($meuIp -eq $IP_A) { $bancos += @{ Nome = "chat_b"; Origem = $IP_B } }
if ($meuIp -eq $IP_B) { $bancos += @{ Nome = "chat";   Origem = $IP_A } }
if (-not $bancos) { throw "Este PC ($meuIp) não é o IP_A nem o IP_B do config.ps1." }

$u = $env:CHAT_DB_USER; $s = $env:CHAT_DB_PASSWORD
$sql = foreach ($b in $bancos) {
    "CREATE DATABASE IF NOT EXISTS $($b.Nome) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;"
    "CREATE TABLE IF NOT EXISTS $($b.Nome).mensagens (
        id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
        conteudo MEDIUMTEXT NOT NULL,
        mensagem_uuid CHAR(36) CHARACTER SET ascii COLLATE ascii_bin
            GENERATED ALWAYS AS (CASE WHEN JSON_VALID(conteudo)
                THEN JSON_UNQUOTE(JSON_EXTRACT(conteudo, '$.id')) ELSE NULL END) STORED,
        UNIQUE KEY uq_mensagem_uuid (mensagem_uuid)
    ) ENGINE=InnoDB;"
    # Só o IP do outro Middleware entra, e só neste banco.
    "CREATE USER IF NOT EXISTS '$u'@'$($b.Origem)' IDENTIFIED BY '$s';"
    "GRANT SELECT, INSERT, UPDATE, DELETE ON $($b.Nome).* TO '$u'@'$($b.Origem)';"
}
try { Exec { $sql | & "$bin\mysql.exe" -uroot } }
catch {
    Write-Host "O root do MySQL tem senha: digite-a abaixo." -ForegroundColor Yellow
    Exec { $sql | & "$bin\mysql.exe" -uroot -p }
}
foreach ($b in $bancos) { Write-Host "Banco $($b.Nome) pronto em ${meuIp}:3306, liberado para $($b.Origem)." -ForegroundColor Green }
