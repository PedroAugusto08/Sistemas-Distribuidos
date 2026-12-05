param(
    [Parameter(Mandatory)][string]$EnderecoLocal,
    [Parameter(Mandatory)][string]$Servidor,
    [Parameter(Mandatory)][string]$Nome,
    [ValidateRange(1, 65535)][int]$Porta = 1099
)
$jar = Join-Path $PSScriptRoot '../Memoria_Cliente/target/Memoria_Cliente-1.0-SNAPSHOT.jar'
if (!(Test-Path -LiteralPath $jar -PathType Leaf)) { throw 'Compile Memoria_Cliente conforme o README.' }
# O servidor usa este endereco para os callbacks.
& java "-Djava.rmi.server.hostname=$EnderecoLocal" -jar $jar $Servidor $Porta $Nome
exit $LASTEXITCODE
