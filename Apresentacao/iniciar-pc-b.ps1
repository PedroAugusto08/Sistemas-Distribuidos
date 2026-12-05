# PC B no dia: sobe o MySQL (banco "chat", usado pelo Middleware A) e abre o Middleware B.
# Na janela do Middleware, clique em Ativar nos 4 serviços ANTES do PC A ligar o Middleware A.
. "$PSScriptRoot\comum.ps1"
& "$KIT\banco.ps1"
& "$KIT\middleware.ps1" B
