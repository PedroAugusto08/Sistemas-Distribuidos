# Abre o painel do Middleware. Depois clique em Ativar: Desktop, Web, Coletor e Publicidade.
#   PC A:  .\middleware.ps1 A     (replica para o B; suba o B ANTES)
#   PC B:  .\middleware.ps1 B
# Cada um grava no banco do outro PC (TLS obrigatório): rode banco.ps1 nos dois antes.
param([Parameter(Mandatory)][ValidateSet("A", "B")][string]$Papel)
. "$PSScriptRoot\comum.ps1"
Read-Segredos
$meuIp = Get-MeuIp

# O servidor HTTPS do Java procura o nome de quem conecta no DNS; IP da ZeroTier não tem nome e
# a consulta demora 5 s, estourando o tempo da réplica. Um arquivo de hosts próprio responde na hora.
$hosts = "$LOGS\hosts-java.txt"
"127.0.0.1 localhost`n$IP_A pc-a`n$IP_B pc-b" | Set-Content -Encoding ascii $hosts

$env:CHAT_TLS_KEYSTORE = "$CERTS\middleware.p12"
$opcoes = @(
    "-Djavax.net.ssl.trustStore=$CERTS\chat-trust.p12", "-Djavax.net.ssl.trustStorePassword=changeit",
    "-Dchat.web.bind=0.0.0.0", "-Dchat.logs.bind=0.0.0.0", "-Dchat.logs.dir=$LOGS\middleware-$Papel",
    "-Dchat.multicast.interface=$meuIp", "-Djdk.net.hosts.file=$hosts"
)
if ($Papel -eq "A") {
    $env:CHAT_DB_URL = "jdbc:mysql://${IP_B}:3306/chat"     # banco do A fica no PC B
    $opcoes += "-Dchat.replica.url=https://${IP_B}:$B_PORTA_WEB/mensagens"
    if (-not (Test-Porta $IP_B $B_PORTA_WEB)) {
        Write-Host "Aviso: Middleware B ($IP_B`:$B_PORTA_WEB) não responde. Suba o B e ative o Web dele antes de ativar o A." -ForegroundColor Yellow
    }
} else {
    $env:CHAT_DB_URL = "jdbc:mysql://${IP_A}:3306/chat_b"   # banco do B fica no PC A
    $opcoes += "-Dchat.desktop.recepcao.port=$B_PORTA_RECEPCAO", "-Dchat.desktop.envio.port=$B_PORTA_ENVIO",
               "-Dchat.web.port=$B_PORTA_WEB"
    if ($IP_A -eq $IP_B) { $opcoes += "-Dchat.logs.port=9082" }   # teste com A e B no mesmo PC
}

$jar = Get-ChildItem "$BIN\middleware\*.jar" | Select-Object -First 1
Write-Host "Middleware $Papel em $meuIp. Na janela, ative Desktop, Web, Coletor e Publicidade." -ForegroundColor Green
& (Get-Java) @opcoes -cp "$($jar.FullName);$BIN\middleware\lib\*" pacote.FrmPainelDeControle
