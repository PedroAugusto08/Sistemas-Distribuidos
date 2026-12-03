# PC A no dia: sobe MySQL, GlassFish (cliente web) e o servidor do jogo, cada um na sua janela.
# Depois rode .\middleware.ps1 A (com o B já ativo no outro PC).
. "$PSScriptRoot\comum.ps1"
& "$KIT\banco.ps1"
& "$KIT\web.ps1"
Start-Process powershell -ArgumentList "-NoExit", "-ExecutionPolicy", "Bypass", "-File", "`"$KIT\jogo-servidor.ps1`""
Write-Host "`nPC A pronto. Próximo passo: .\middleware.ps1 A" -ForegroundColor Green
