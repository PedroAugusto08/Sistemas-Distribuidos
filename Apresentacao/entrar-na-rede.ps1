# Cada colega roda uma vez, como Administrador: instala o ZeroTier, entra na rede do grupo
# e mostra o endereço que o dono da rede precisa autorizar (Auth) em my.zerotier.com.
$REDE = "633e31d8a24ed1c7"
$cli = "C:\Program Files (x86)\ZeroTier\One\zerotier-cli.bat"
if (-not (Test-Path $cli)) {
    winget install --id ZeroTier.ZeroTierOne -e --silent --accept-package-agreements --accept-source-agreements
}
& $cli join $REDE | Out-Null
$id = ((& $cli info) -split " ")[2]
Write-Host "Peça autorização para o endereço: $id" -ForegroundColor Yellow
for ($i = 0; $i -lt 120; $i++) {
    $linha = & $cli listnetworks | Select-String $REDE
    if ("$linha" -match " OK .* (\d+\.\d+\.\d+\.\d+)/") { Write-Host "Na rede! Seu IP: $($Matches[1])" -ForegroundColor Green; return }
    Start-Sleep 5
}
Write-Host "Ainda sem autorização. Rode de novo depois que o Auth for marcado."
