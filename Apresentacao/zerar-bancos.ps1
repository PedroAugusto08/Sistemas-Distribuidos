# PC A e PC B, antes de ensaiar ou apresentar: esvazia o banco que fica neste PC
# (A guarda chat_b, B guarda chat), para o Middleware A aceitar a réplica. Faz backup em logs\.
# Feche os dois Middlewares antes e rode nos DOIS PCs.
. "$PSScriptRoot\comum.ps1"
$meuIp = Get-MeuIp
$bin = (Get-ChildItem "C:\Program Files\MySQL\MySQL Server *\bin" -Directory | Sort-Object FullName -Descending | Select-Object -First 1).FullName
$bancos = @()
if ($meuIp -eq $IP_A) { $bancos += "chat_b" }
if ($meuIp -eq $IP_B) { $bancos += "chat" }
if (-not $bancos) { throw "Este PC ($meuIp) não é o IP_A nem o IP_B do config.ps1." }
$backup = "$LOGS\backup-$(Get-Date -Format yyyyMMdd-HHmmss).sql"
$truncar = ($bancos | ForEach-Object { "TRUNCATE TABLE $_.mensagens;" }) -join " "
try {
    Exec { & "$bin\mysqldump.exe" -uroot --databases @bancos "--result-file=$backup" }
    Exec { $truncar | & "$bin\mysql.exe" -uroot }
} catch {
    Write-Host "O root do MySQL tem senha: digite-a (duas vezes)." -ForegroundColor Yellow
    & "$bin\mysqldump.exe" -uroot -p --databases @bancos "--result-file=$backup"
    $truncar | & "$bin\mysql.exe" -uroot -p
}
Write-Host "Zerado: $($bancos -join ', '). Cópia anterior: $backup" -ForegroundColor Green
