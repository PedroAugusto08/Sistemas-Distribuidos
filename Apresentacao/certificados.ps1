# PC A, uma vez sempre que mudar algum IP no config.ps1. Depois rode empacotar.ps1 e passe o kit adiante.
# Gera o certificado do Middleware (A e B usam o mesmo) e troca o certificado do GlassFish,
# ambos valendo para localhost, IP_A e IP_B, para os clientes conferirem o nome do servidor.
param([string]$GlassFish = "D:\ChatTools\gf805\glassfish8\glassfish")
. "$PSScriptRoot\comum.ps1"
Read-Segredos
$keytool = Get-Java keytool
New-Item -ItemType Directory -Force $CERTS | Out-Null

$san = "SAN=dns:localhost,ip:127.0.0.1,ip:$IP_A" + $(if ($IP_B -ne $IP_A) { ",ip:$IP_B" } else { "" })
$senha = $env:CHAT_TLS_PASSWORD
$trust = "changeit"   # o truststore só tem certificados públicos

Remove-Item "$CERTS\*" -Force -ErrorAction SilentlyContinue
Exec { & $keytool -genkeypair -alias middleware -keyalg EC -groupname secp256r1 -validity 60 `
    -dname "CN=Chat Middleware" -ext $san -storetype PKCS12 `
    -keystore "$CERTS\middleware.p12" -storepass $senha -keypass $senha }
Exec { & $keytool -exportcert -rfc -alias middleware -keystore "$CERTS\middleware.p12" -storepass $senha -file "$CERTS\middleware.pem" }

# GlassFish: recria o par "s1as" (HTTPS 8181) com os mesmos nomes.
$dominio = "$GlassFish\domains\domain1\config"
try { Exec { & $keytool -delete -alias s1as -keystore "$dominio\keystore.p12" -storepass changeit } } catch { }
Exec { & $keytool -genkeypair -alias s1as -keyalg RSA -keysize 2048 -validity 60 `
    -dname "CN=Chat GlassFish" -ext $san -storetype PKCS12 `
    -keystore "$dominio\keystore.p12" -storepass changeit -keypass changeit }
Exec { & $keytool -exportcert -rfc -alias s1as -keystore "$dominio\keystore.p12" -storepass changeit -file "$CERTS\glassfish.pem" }

# O cliente web (dentro do GlassFish) chama o Middleware por HTTPS: precisa confiar nele.
try { Exec { & $keytool -delete -alias chat-middleware -keystore "$dominio\cacerts.p12" -storepass changeit } } catch { }
Exec { & $keytool -importcert -noprompt -alias chat-middleware -file "$CERTS\middleware.pem" -keystore "$dominio\cacerts.p12" -storepass changeit }

# Truststore dos programas Java (cliente desktop, jogo não precisa, Middleware A para falar com B).
foreach ($c in "middleware", "glassfish") {
    Exec { & $keytool -importcert -noprompt -alias $c -file "$CERTS\$c.pem" -keystore "$CERTS\chat-trust.p12" -storetype PKCS12 -storepass $trust }
}
Write-Host "`nCertificados prontos para: $san" -ForegroundColor Green
Write-Host "Reinicie o GlassFish (web.ps1 faz isso) e rode empacotar.ps1."
