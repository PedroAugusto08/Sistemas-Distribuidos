# PC A: sobe o GlassFish com o cliente web apontando para os IPs da rede.
# Os colegas abrem no navegador https://IP_A:8181/Chat_Cliente_Web-1.0-SNAPSHOT/ e aceitam o aviso do certificado.
param([string]$GlassFish = "D:\ChatTools\gf805\glassfish8\glassfish")
. "$PSScriptRoot\comum.ps1"
$asadmin = "$GlassFish\bin\asadmin.bat"
$app = "Chat_Cliente_Web-1.0-SNAPSHOT"
$env:JAVA_HOME = Split-Path (Split-Path (Get-Java))

try { Exec { & $asadmin stop-domain domain1 } } catch { }   # reinicia para pegar certificado novo
Exec { & $asadmin start-domain domain1 }
$parametros = @{
    urlMiddleware        = "https://localhost:8081/mensagens"
    urlMiddlewareReserva = "https://${IP_B}:$B_PORTA_WEB/mensagens"
    urlFigurinhas        = "https://${IP_A}:8181/figurinhas"
    urlCatalogoBase      = "https://${IP_A}:8181/figurinhas"
}
foreach ($p in $parametros.Keys) {
    try { Exec { & $asadmin unset-web-context-param --name $p $app } } catch { }
    Exec { & $asadmin set-web-context-param --name $p --value $parametros[$p] $app }
}
Write-Host "Cliente web: https://${IP_A}:8181/$app/" -ForegroundColor Green
