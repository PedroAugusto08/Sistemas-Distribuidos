# PC A, antes de ensaiar ou apresentar: deixa os bancos do A (chat) e do B (chat_b) vazios e iguais,
# para o Middleware A aceitar a réplica. Guarda uma cópia antes em logs\backup-*.sql.
. "$PSScriptRoot\comum.ps1"
$bin = "C:\Program Files\MySQL\MySQL Server 8.4\bin"
$backup = "$LOGS\backup-$(Get-Date -Format yyyyMMdd-HHmmss).sql"
Exec { & "$bin\mysqldump.exe" -uroot --databases chat chat_b --result-file="$backup" }
Exec { "TRUNCATE TABLE chat.mensagens; TRUNCATE TABLE chat_b.mensagens;" | & "$bin\mysql.exe" -uroot }
Write-Host "Bancos zerados. Cópia anterior: $backup" -ForegroundColor Green
