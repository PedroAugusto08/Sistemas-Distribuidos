param([Parameter(Mandatory)][string]$MySqlHome)
$ErrorActionPreference = 'Stop'
Set-Location (Join-Path $PSScriptRoot '..')
$jdk = Split-Path (Get-Command javac.exe -ErrorAction Stop).Source
$mysql = (Resolve-Path -LiteralPath $MySqlHome).Path
$python = (Resolve-Path '.venv/Scripts/python.exe').Path
if (Get-NetTCPConnection -State Listen -LocalPort 33307,18881,16661,16662 -ErrorAction SilentlyContinue) {
    throw 'Portas de teste ocupadas; não usar serviços preexistentes.'
}
$dir = (New-Item -ItemType Directory -Path (Join-Path $env:TEMP ('chat-replica-' + [guid]::NewGuid().ToString('N')))).FullName
$cp = "$dir;Chat_Middleware_Service/target/classes;Chat_Middleware_Service/target/lib/*;Chat_Cliente_Web/target/classes"
& "$jdk/javac.exe" -encoding UTF-8 -cp $cp -d $dir Chat_Middleware_Service/tests/ReplicacaoLocalTest.java
if ($LASTEXITCODE) { throw 'Compilação falhou' }
$desktopDir = (New-Item -ItemType Directory "$dir/desktop").FullName
$desktopCp = "$desktopDir;Chat_Cliente_Desktop/target/classes;Chat_Cliente_Desktop/target/lib/*"
& "$jdk/javac.exe" -encoding UTF-8 -cp $desktopCp -d $desktopDir Chat_Cliente_Desktop/tests/DesktopFailoverLocal.java
if ($LASTEXITCODE) { throw 'Compilação Desktop falhou' }
& "$mysql/bin/mysqld.exe" --no-defaults --initialize-insecure "--basedir=$mysql" "--datadir=$dir/db" "--log-error=$dir/mysql-init.log"
if ($LASTEXITCODE) { throw 'Inicialização MySQL falhou' }
$db = Start-Process -FilePath "$mysql/bin/mysqld.exe" -ArgumentList @('--no-defaults',"--basedir=`"$mysql`"","--datadir=`"$dir/db`"",'--port=33307','--bind-address=127.0.0.1',"--log-error=`"$dir/mysql.log`"") -WindowStyle Hidden -PassThru
try {
    for ($i=0; $i -lt 30; $i++) {
        & "$mysql/bin/mysqladmin.exe" --no-defaults --host=127.0.0.1 --port=33307 --user=root ping 2>$null | Out-Null
        if (!$LASTEXITCODE) { break }
        if ($db.HasExited) { throw 'MySQL encerrou' }
        Start-Sleep -Milliseconds 500
    }
    if ($LASTEXITCODE) { throw 'MySQL não iniciou' }
    $senha = [guid]::NewGuid().ToString('N')
    $sql = (Get-Content Chat_Middleware_Service/banco.sql -Raw).Replace('CREATE DATABASE IF NOT EXISTS chat ', 'CREATE DATABASE IF NOT EXISTS chat_a ').Replace('USE chat;', 'USE chat_a;')
    $sql += "CREATE DATABASE chat_b CHARACTER SET utf8mb4; CREATE TABLE chat_b.mensagens LIKE chat_a.mensagens; CREATE USER 'teste'@'localhost' IDENTIFIED BY '$senha' REQUIRE SSL; GRANT SELECT, INSERT ON chat_a.* TO 'teste'@'localhost'; GRANT SELECT, INSERT ON chat_b.* TO 'teste'@'localhost';"
    $sql | & "$mysql/bin/mysql.exe" --no-defaults --host=127.0.0.1 --port=33307 --user=root
    if ($LASTEXITCODE) { throw 'SQL falhou' }
    $env:CHAT_DB_USER = 'teste'
    $env:CHAT_DB_PASSWORD = $senha
    $env:CHAT_TLS_KEYSTORE = "$dir/middleware.p12"
    $env:CHAT_TLS_PASSWORD = [guid]::NewGuid().ToString('N')
    & "$jdk/keytool.exe" -genkeypair -alias middleware -keyalg RSA -keysize 2048 -validity 1 -storetype PKCS12 -keystore $env:CHAT_TLS_KEYSTORE -storepass:env CHAT_TLS_PASSWORD -dname 'CN=localhost' -ext 'SAN=dns:localhost,ip:127.0.0.1'
    if ($LASTEXITCODE) { throw 'Certificado falhou' }
    & "$jdk/keytool.exe" -exportcert -rfc -alias middleware -keystore $env:CHAT_TLS_KEYSTORE -storepass:env CHAT_TLS_PASSWORD -file "$dir/cert.pem"
    & "$jdk/keytool.exe" -importcert -noprompt -alias middleware -file "$dir/cert.pem" -keystore "$dir/trust.p12" -storetype PKCS12 -storepass:env CHAT_TLS_PASSWORD
    $env:CHAT_DB_URL = 'jdbc:mysql://127.0.0.1:33307/chat_b'
    $b = Start-Process -FilePath "$jdk/java.exe" -ArgumentList @('-Dchat.web.port=18881','-Dchat.desktop.envio.port=16662','-Dchat.desktop.recepcao.port=16661','-Dchat.publicidade.intervalo=2',"`"-Dchat.logs.dir=$dir/logs`"",'-cp',"`"$cp`"",'pacote.ReplicacaoLocalTest','servidor') -WindowStyle Hidden -PassThru -RedirectStandardOutput "$dir/b.out" -RedirectStandardError "$dir/b.err"
    try {
        for ($i=0; $i -lt 20; $i++) {
            if ((Test-Path "$dir/b.out") -and (Select-String -Path "$dir/b.out" -Pattern 'B pronto' -Quiet)) { break }
            if ($b.HasExited) { Get-Content "$dir/b.err"; throw 'B encerrou' }
            Start-Sleep -Milliseconds 500
        }
        $env:CHAT_DB_URL = 'jdbc:mysql://127.0.0.1:33307/chat_a'
        & "$jdk/java.exe" "-Djavax.net.ssl.trustStore=$dir/trust.p12" "-Djavax.net.ssl.trustStorePassword=$env:CHAT_TLS_PASSWORD" "-Dchat.logs.dir=$dir/logs" '-Dchat.publicidade.intervalo=2' -cp $cp pacote.ReplicacaoLocalTest 'https://localhost:18881/mensagens' $python "$dir/cert.pem" $desktopCp
        if ($LASTEXITCODE) { throw 'Teste falhou' }
    } finally {
        if (!$b.HasExited) { Stop-Process -Id $b.Id }
    }
} finally {
    & "$mysql/bin/mysqladmin.exe" --no-defaults --host=127.0.0.1 --port=33307 --user=root shutdown 2>$null
    if (!$db.HasExited) { Stop-Process -Id $db.Id }
    Write-Output "Artefatos isolados: $dir"
}
