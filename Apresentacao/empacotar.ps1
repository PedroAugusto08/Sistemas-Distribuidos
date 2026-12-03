# PC A: copia os programas já compilados para bin\ e gera kit.zip para os colegas.
# Antes: mvn package nos projetos e certificados.ps1.
param([string]$Repo = "$PSScriptRoot\..")
. "$PSScriptRoot\comum.ps1"
$Repo = (Resolve-Path $Repo).Path

$segredos = "$KIT\segredos.env"
if (-not (Test-Path $segredos)) {
    # Junta as senhas que já existem no PC A num arquivo só.
    (Get-Content "D:\ChatTools\chat-db.env") + (Get-Content "D:\ChatTools\certs\tls.env" | Where-Object { $_ -like "CHAT_TLS_PASSWORD=*" }) |
        Where-Object { $_ -notlike "CHAT_DB_URL=*" } | Set-Content -Encoding ascii $segredos
}

Remove-Item -Recurse -Force $BIN -ErrorAction SilentlyContinue
$copias = @{
    "middleware" = "Chat_Middleware_Service\target"
    "desktop"    = "Chat_Cliente_Desktop\target"
}
foreach ($nome in $copias.Keys) {
    $origem = "$Repo\$($copias[$nome])"
    New-Item -ItemType Directory -Force "$BIN\$nome\lib" | Out-Null
    Copy-Item "$origem\*.jar" "$BIN\$nome\"
    if (Test-Path "$origem\lib") { Copy-Item "$origem\lib\*.jar" "$BIN\$nome\lib\" }
}
New-Item -ItemType Directory -Force "$BIN\jogo", "$BIN\python" | Out-Null
Copy-Item "$Repo\Memoria_Servidor\target\*.jar", "$Repo\Memoria_Cliente\target\*.jar" "$BIN\jogo\"
Copy-Item "$Repo\Chat_Cliente_Python\chat.py", "$Repo\Chat_Cliente_Python\requirements.txt" "$BIN\python\"
Copy-Item "$Repo\Chat_Cliente_Web\target\*.war" "$BIN\" -ErrorAction SilentlyContinue

$zip = "$KIT\kit-apresentacao.zip"
Remove-Item $zip -ErrorAction SilentlyContinue
Get-ChildItem $KIT -Exclude logs, *.zip, .gitignore | Compress-Archive -DestinationPath $zip
Write-Host "Kit gerado: $((Resolve-Path $zip).Path)" -ForegroundColor Green
Write-Host "Ele leva segredos.env (senhas): mande só para o grupo, por mensagem privada." -ForegroundColor Yellow
