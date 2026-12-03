# Qualquer PC: cliente desktop Java. Pode abrir quantos quiser (uma janela por execução).
. "$PSScriptRoot\comum.ps1"
$meuIp = Get-MeuIp
$jar = Get-ChildItem "$BIN\desktop\*.jar" | Select-Object -First 1
$opcoes = @(
    "-Dchat.middleware.host=$IP_A", "-Dchat.middleware.reserva.host=$IP_B",
    "-Dchat.desktop.reserva.envio.port=$B_PORTA_ENVIO", "-Dchat.desktop.reserva.recepcao.port=$B_PORTA_RECEPCAO",
    "-Dchat.figurinhas.url=https://${IP_A}:8181/figurinhas", "-Dchat.multicast.interface=$meuIp",
    "-Djavax.net.ssl.trustStore=$CERTS\chat-trust.p12", "-Djavax.net.ssl.trustStorePassword=changeit"
)
Start-Process (Get-Java javaw) -ArgumentList ($opcoes + "-cp", "`"$($jar.FullName);$BIN\desktop\lib\*`"", "pacote.frmLogin")
