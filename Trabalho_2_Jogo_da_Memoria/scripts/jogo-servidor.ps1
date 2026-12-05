param(
    [Parameter(Mandatory)][string]$EnderecoLocal,
    [ValidateRange(1, 65535)][int]$Porta = 1099
)
$jar = Join-Path $PSScriptRoot '../Memoria_Servidor/target/Memoria_Servidor-1.0-SNAPSHOT.jar'
if (!(Test-Path -LiteralPath $jar -PathType Leaf)) { throw 'Compile Memoria_Servidor conforme o README.' }
& java "-Djava.rmi.server.hostname=$EnderecoLocal" -jar $jar $Porta
exit $LASTEXITCODE
