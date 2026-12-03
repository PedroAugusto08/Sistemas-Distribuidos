# Qualquer PC com Python 3: cliente em Python (instala o Pillow na primeira vez).
. "$PSScriptRoot\comum.ps1"
$meuIp = Get-MeuIp
python -c "import PIL" 2>$null
if ($LASTEXITCODE -ne 0) { python -m pip install -r "$BIN\python\requirements.txt" }
Start-Process python -ArgumentList "`"$BIN\python\chat.py`"",
    "--host", $IP_A, "--host-reserva", $IP_B,
    "--porta-envio-reserva", $B_PORTA_ENVIO, "--porta-recepcao-reserva", $B_PORTA_RECEPCAO,
    "--certificado", "`"$CERTS\middleware.pem`"", "--certificado-imagens", "`"$CERTS\glassfish.pem`"",
    "--url-figurinhas", "https://${IP_A}:8181/figurinhas", "--interface-multicast", $meuIp
