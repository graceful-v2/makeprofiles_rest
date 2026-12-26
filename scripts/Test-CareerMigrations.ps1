param(
    [string] $MySqlBin = 'C:\Program Files\MySQL\MySQL Server 8.0\bin',
    [switch] $ApiSmoke,
    [switch] $WithTestBroker,
    [switch] $ManualDev,
    [string] $DevRunRoot,
    [switch] $EnableAi,
    [switch] $EnableRazorpayTest
)

$ErrorActionPreference = 'Stop'
$environmentBeforeApi = @{}
if ($ApiSmoke) {
    foreach ($key in @('MAKEPROFILES_DB_URL','MAKEPROFILES_DB_USER','MAKEPROFILES_DB_PASSWORD','MAKEPROFILES_JWT_KEY',
        'MAKEPROFILES_GOOGLE_CLIENT_ID','MAKEPROFILES_GOOGLE_CLIENT_SECRET','MAKEPROFILES_LEGACY_PDF_LISTENER_ENABLED',
        'MAKEPROFILES_PDF_WORKER_ENABLED','MAKEPROFILES_JOBS_ENABLED','MAKEPROFILES_PAYMENTS_ENABLED',
        'MAKEPROFILES_CAREER_AI_KEY','MAKEPROFILES_RABBIT_HOST','SPRING_RABBITMQ_PORT','MAKEPROFILES_RABBIT_USER',
        'MAKEPROFILES_RABBIT_PASSWORD','MAKEPROFILES_RABBIT_VHOST','MAKEPROFILES_UI_ORIGIN')) {
        $environmentBeforeApi[$key] = [Environment]::GetEnvironmentVariable($key,'Process')
    }
}
$server = Join-Path $MySqlBin 'mysqld.exe'
$client = Join-Path $MySqlBin 'mysql.exe'
$admin = Join-Path $MySqlBin 'mysqladmin.exe'
foreach ($binary in @($server, $client, $admin)) {
    if (-not (Test-Path -LiteralPath $binary)) { throw "MySQL executable missing: $binary" }
}
$testId = [Guid]::NewGuid().ToString('N')
$testData = Join-Path ([System.IO.Path]::GetTempPath()) "makeprofiles-mysql-$testId"
$testPipe = "makeprofiles-$testId"
New-Item -Path $testData -ItemType Directory | Out-Null
$process = $null
$apiProcess = $null
$uiProcess = $null
$options = @('--no-defaults', '--protocol=PIPE', "--socket=$testPipe", '--user=root', '--batch', '--skip-column-names')
function New-LoopbackTestPort {
    $portListener = [System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Loopback, 0)
    $portListener.Start()
    try { return $portListener.LocalEndpoint.Port } finally { $portListener.Stop() }
}
try {
    $initialize = Start-Process -FilePath $server -ArgumentList @(
        '--no-defaults', '--initialize-insecure', ('--datadir="{0}"' -f $testData)
    ) -WindowStyle Hidden -Wait -PassThru
    if ($initialize.ExitCode -ne 0) { throw "MySQL initialization failed ($($initialize.ExitCode))" }
    $networkOptions = @('--skip-networking')
    if ($ApiSmoke) {
        $jdbcPort = New-LoopbackTestPort
        $networkOptions = @('--bind-address=127.0.0.1', "--port=$jdbcPort")
    }
    $serverOptions = @(
        '--no-defaults', '--enable-named-pipe',
        "--socket=$testPipe", ('--datadir="{0}"' -f $testData), '--mysqlx=OFF'
    ) + $networkOptions
    $process = Start-Process -FilePath $server -ArgumentList $serverOptions -WindowStyle Hidden -PassThru
    for ($i = 0; $i -lt 40; $i++) {
        $ping = & $admin --no-defaults --protocol=PIPE "--socket=$testPipe" --user=root ping 2>$null
        if ($LASTEXITCODE -eq 0 -and $ping) { break }
        if ($process.HasExited -or $i -eq 39) { throw 'The isolated MySQL server did not start' }
        Start-Sleep -Milliseconds 500
    }
    $baseline = @"
CREATE DATABASE makeprofiles_test;
USE makeprofiles_test;
CREATE TABLE payment_orders(id BIGINT PRIMARY KEY, order_id VARCHAR(100), status VARCHAR(30));
INSERT INTO payment_orders VALUES(1,'fixture-order','created');
CREATE TABLE password_reset_tokens(id BIGINT AUTO_INCREMENT PRIMARY KEY, user_id BIGINT, otp VARCHAR(80), expiry_date DATETIME);
INSERT INTO password_reset_tokens(user_id,otp,expiry_date) VALUES
 (1,'older',CURRENT_TIMESTAMP + INTERVAL 15 MINUTE),(1,'latest',CURRENT_TIMESTAMP + INTERVAL 15 MINUTE);
"@
    $migrations = Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot '../src/main/resources/db/migration') -Filter 'V*.sql' | Sort-Object Name
    $scripts = @($baseline)
    foreach ($migration in $migrations) { $scripts += Get-Content -LiteralPath $migration.FullName -Raw }
    $scripts += @"
INSERT INTO mp_resume(id,user_id,title,draft) VALUES('fixture-resume',1,'Fixture','{}');
INSERT INTO mp_resume_version(id,resume_id,revision,snapshot,template_name) VALUES('fixture-version','fixture-resume',0,'{}','Basic');
INSERT INTO mp_pdf_job(id,version_id,state) VALUES('fixture-job','fixture-version','COMPLETED');
INSERT INTO mp_resume_purchase(version_id) VALUES('fixture-version');
INSERT INTO mp_resume_download(version_id) VALUES('fixture-version'),('fixture-version');
SELECT COUNT(*) FROM mp_resume_download WHERE version_id='fixture-version';
SELECT COUNT(*) FROM payment_orders WHERE order_id='fixture-order' AND provider_payment_id IS NULL;
DELETE FROM password_reset_tokens WHERE user_id = 1
AND EXISTS (SELECT 1 FROM (SELECT otp, expiry_date FROM password_reset_tokens
  WHERE user_id = 1 ORDER BY id DESC LIMIT 1) latest
  WHERE latest.otp = 'latest' AND latest.expiry_date > CURRENT_TIMESTAMP);
SELECT ROW_COUNT();
SELECT COUNT(*) FROM password_reset_tokens;
"@
    $result = ($scripts -join [Environment]::NewLine) | & $client @options
    if ($LASTEXITCODE -ne 0) { throw 'Migration or schema assertion failed' }
    if (($result -join ',') -ne '2,1,2,0') { throw "Unexpected migration assertion counts: $result" }
    Write-Output "Applied $($migrations.Count) migrations to a disposable MySQL database. Four assertions passed."
    if ($ApiSmoke) {
        $fixture = @"
CREATE TABLE user (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, name VARCHAR(255), user_name VARCHAR(255) UNIQUE,
    email VARCHAR(255) UNIQUE, mobile_number VARCHAR(32), sign_in_access VARCHAR(64),
    password VARCHAR(255), reference VARCHAR(100), update_password BIT NOT NULL DEFAULT 0
);
CREATE TABLE environment_config (id BIGINT AUTO_INCREMENT PRIMARY KEY, environment_key VARCHAR(80), environment_value VARCHAR(255));
CREATE TABLE credits (id BIGINT AUTO_INCREMENT PRIMARY KEY, user_id BIGINT UNIQUE,
    credit_available DOUBLE, credit_used DOUBLE, payment_date DATE);
"@
        $fixture | & $client @options makeprofiles_test
        if ($LASTEXITCODE -ne 0) { throw 'Could not establish API fixtures' }
        $buildArtifact = (Resolve-Path (Join-Path $PSScriptRoot '../target/profilev2rest-0.0.1-SNAPSHOT.war')).Path
        $artifact = Join-Path $testData 'profilev2rest.war'
        Copy-Item -LiteralPath $buildArtifact -Destination $artifact
        $apiPort = New-LoopbackTestPort
        $apiRoot = "http://127.0.0.1:$apiPort"
        $env:MAKEPROFILES_DB_URL = "jdbc:mysql://127.0.0.1:$jdbcPort/makeprofiles_test"
        $env:MAKEPROFILES_DB_USER = 'root'
        $env:MAKEPROFILES_DB_PASSWORD = ''
        $env:MAKEPROFILES_JWT_KEY = [Convert]::ToBase64String([System.Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
        $env:MAKEPROFILES_GOOGLE_CLIENT_ID = 'synthetic-client'
        $env:MAKEPROFILES_GOOGLE_CLIENT_SECRET = 'synthetic-secret'
        $env:MAKEPROFILES_LEGACY_PDF_LISTENER_ENABLED = 'false'
        $env:MAKEPROFILES_PDF_WORKER_ENABLED = 'false'
        $env:MAKEPROFILES_JOBS_ENABLED = 'false'
        $env:MAKEPROFILES_PAYMENTS_ENABLED = 'false'
        if (-not $EnableAi) { $env:MAKEPROFILES_CAREER_AI_KEY = '' }
        elseif ([string]::IsNullOrWhiteSpace($env:MAKEPROFILES_CAREER_AI_KEY)) { throw 'Set MAKEPROFILES_CAREER_AI_KEY in the launching shell to enable AI.' }
        if ($EnableRazorpayTest) {
            if ($env:MAKEPROFILES_RAZORPAY_KEY -notlike 'rzp_test_*' -or
                    [string]::IsNullOrWhiteSpace($env:MAKEPROFILES_RAZORPAY_SECRET)) {
                throw 'Set a Razorpay test key and its secret in the launching shell.'
            }
            $env:MAKEPROFILES_PAYMENTS_ENABLED = 'true'
        }
        if ($WithTestBroker) {
            if ($env:MAKEPROFILES_DISPOSABLE_BROKER -ne 'true') { throw 'A disposable broker is required' }
            $testBroker = [uri] $env:MAKEPROFILES_WORKER_AMQP_URL
            if ($testBroker.Host -ne '127.0.0.1' -or $testBroker.Port -in 5672,-1) { throw 'Unsafe test broker target' }
            $env:MAKEPROFILES_RABBIT_HOST = '127.0.0.1'
            $env:SPRING_RABBITMQ_PORT = [string]$testBroker.Port
            $env:MAKEPROFILES_RABBIT_USER = 'guest'
            $env:MAKEPROFILES_RABBIT_PASSWORD = 'guest'
            $env:MAKEPROFILES_RABBIT_VHOST = [Uri]::UnescapeDataString($testBroker.AbsolutePath.Substring(1))
            $env:MAKEPROFILES_PDF_WORKER_ENABLED = 'true'
        }
        $apiArguments = @{
            FilePath=(Get-Command java.exe).Source
            ArgumentList=@('-jar', ('"{0}"' -f $artifact), '--server.address=127.0.0.1', "--server.port=$apiPort",
                '--spring.datasource.password=')
            WindowStyle='Hidden'; PassThru=$true
            RedirectStandardOutput=(Join-Path $testData 'api.out')
            RedirectStandardError=(Join-Path $testData 'api.err')
        }
        if ($ManualDev) {
            if (-not $WithTestBroker -or -not (Test-Path -LiteralPath $DevRunRoot)) { throw 'Launch DEV using Start-CareerDev.ps1.' }
            $uiPort = New-LoopbackTestPort
            $env:MAKEPROFILES_UI_ORIGIN = "http://127.0.0.1:$uiPort"
            $uiBuild = (Resolve-Path (Join-Path $PSScriptRoot '../../makeprofiles_ui/dist/make-profile-isolated')).Path
            $webScript = (Resolve-Path (Join-Path $PSScriptRoot '../workers/career-pdf/dev-ui.mjs')).Path
            $apiArguments.ArgumentList += @(
                '--spring.jpa.hibernate.ddl-auto=update',
                '--spring.mail.host=127.0.0.1', '--spring.mail.port=1',
                '--spring.mail.properties.mail.smtp.connectiontimeout=1000'
            )
            'CREATE DATABASE hurecom_v2; CREATE TRIGGER dev_synthetic_credits AFTER INSERT ON user FOR EACH ROW INSERT INTO credits(user_id,credit_available,credit_used) VALUES(NEW.id,2,0);' | & $client @options makeprofiles_test
            if ($LASTEXITCODE -ne 0) { throw 'Could not provision the isolated DEV schema' }
        }
        $apiProcess = Start-Process @apiArguments
        $apiReady = $false
        for ($i=0; $i -lt 90; $i++) {
            try {
                $ping = Invoke-WebRequest -Uri "$apiRoot/career/resumes" -SkipHttpErrorCheck -TimeoutSec 1
                if ($ping.StatusCode -in 401,403) { $apiReady=$true; break }
            } catch {}
            if ($apiProcess.HasExited) { break }
            Start-Sleep -Milliseconds 400
        }
        if (-not $apiReady) { throw 'The isolated REST application did not start' }
        if ($ManualDev) {
            $uiArguments = @{
                FilePath=(Get-Command node.exe).Source
                ArgumentList=@(('"{0}"' -f $webScript), ('"{0}"' -f $uiBuild), "$uiPort", "$apiPort")
                WindowStyle='Hidden'; PassThru=$true
                RedirectStandardOutput=(Join-Path $DevRunRoot 'ui.out')
                RedirectStandardError=(Join-Path $DevRunRoot 'ui.err')
            }
            $uiProcess = Start-Process @uiArguments
            $uiReady = $false
            for ($i=0; $i -lt 30; $i++) {
                try {
                    $ping = Invoke-WebRequest -Uri "$env:MAKEPROFILES_UI_ORIGIN/profilev2rest/career/resumes" -SkipHttpErrorCheck -TimeoutSec 2
                    if ($ping.StatusCode -eq 401) { $uiReady=$true; break }
                } catch {}
                if ($uiProcess.HasExited) { break }
                Start-Sleep -Milliseconds 300
            }
            if (-not $uiReady) { throw 'The isolated UI proxy did not start' }
            $stopFile = Join-Path $DevRunRoot 'stop'
            $state = @{
                ui=$env:MAKEPROFILES_UI_ORIGIN; api=$apiRoot; mysqlPort=$jdbcPort; database='makeprofiles_test'
                rabbitPort=$testBroker.Port; rabbitVhost=$env:MAKEPROFILES_RABBIT_VHOST
                pdfStore=$env:MAKEPROFILES_PDF_STORE; stopFile=$stopFile
                aiEnabled=[bool]$EnableAi; razorpayTestEnabled=[bool]$EnableRazorpayTest
                restLog=$apiArguments.RedirectStandardOutput
            }
            $state | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $DevRunRoot 'dev-state.json')
            Write-Output "MakeProfiles DEV ready at $env:MAKEPROFILES_UI_ORIGIN/#/create-account"
            Write-Output "DEV state: $DevRunRoot\dev-state.json"
            while (-not (Test-Path -LiteralPath $stopFile)) {
                if ($apiProcess.HasExited -or $uiProcess.HasExited) { throw 'A DEV process terminated unexpectedly' }
                Start-Sleep -Seconds 2
            }
            return
        }
        $sample = @{ name='Fixture Profile'; email='fixture@example.invalid'; userName='fixture';
            mobileNumber='1000000000'; password='Fixture password only' }
        $account = Invoke-RestMethod -Uri "$apiRoot/user/create" -Method Post -ContentType 'application/json' -Body ($sample | ConvertTo-Json)
        if (-not $account.token -or $account.PSObject.Properties['password']) { throw 'Account response did not meet the contract' }
        $login = Invoke-RestMethod -Uri "$apiRoot/auth/login" -Method Post -ContentType 'application/json' -Body ($sample | ConvertTo-Json)
        if (-not $login.token) { throw 'Fixture login failed' }
        $authHeaders = @{Authorization=('Bearer ' + $login.token)}
        $payload = @{title='Fixture'; profile=@{name='Fixture Profile'; templateName='Accessible';
            email='fixture@example.invalid'; mobileNumber='1000000000'; summary='Fixture competencies'}}
        $draft = Invoke-RestMethod -Uri "$apiRoot/career/resumes" -Method Post -Headers $authHeaders -ContentType 'application/json' -Body ($payload | ConvertTo-Json)
        if (-not $draft.id -or $draft.revision -ne 0) { throw 'Draft creation failed' }
        $payload.title = 'Edited fixture'
        $payload.revision = $draft.revision
        $saved = Invoke-RestMethod -Uri "$apiRoot/career/resumes/$($draft.id)" -Method Put -Headers $authHeaders -ContentType 'application/json' -Body ($payload | ConvertTo-Json)
        if ($saved.revision -ne 1 -or $saved.title -ne 'Edited fixture') { throw 'Draft save failed' }
        $preview = Invoke-RestMethod -Uri "$apiRoot/career/resumes/preview" -Method Post -Headers $authHeaders -ContentType 'application/json' -Body ($payload.profile | ConvertTo-Json)
        if ($preview.html -notmatch 'Fixture Profile') { throw 'FreeMarker preview did not include the synthetic profile' }
        $sample.email = 'fixture2@example.invalid'; $sample.userName = 'fixture2'; $sample.mobileNumber = '1000000001'
        $other = Invoke-RestMethod -Uri "$apiRoot/user/create" -Method Post -ContentType 'application/json' -Body ($sample | ConvertTo-Json)
        $response = Invoke-WebRequest -Uri "$apiRoot/career/resumes/$($draft.id)" -Headers @{Authorization=('Bearer ' + $other.token)} -SkipHttpErrorCheck
        if ($response.StatusCode -ne 404) { throw "Cross-account draft request returned HTTP $($response.StatusCode), expected 404" }
        if ($WithTestBroker) {
            "INSERT INTO credits(user_id,credit_available,credit_used) VALUES($([int]$account.id),2,0);" | & $client @options makeprofiles_test
            if ($LASTEXITCODE -ne 0) { throw 'Could not create synthetic credits' }
            $job = Invoke-RestMethod -Uri "$apiRoot/career/resumes/$($draft.id)/generate" -Method Post -Headers $authHeaders
            $jobUrl = "$apiRoot/career/resumes/jobs/$($job.id)"
            for ($i=0; $i -lt 60 -and $job.state -notin 'COMPLETED','FAILED'; $i++) {
                Start-Sleep -Milliseconds 500
                $job = Invoke-RestMethod -Uri $jobUrl -Headers $authHeaders
            }
            if ($job.state -ne 'COMPLETED' -or $job.pages -ne 1) { throw "Fixture PDF failed ($($job.state), $($job.failure_reason))" }
            $readability = Invoke-RestMethod -Uri "$jobUrl/analysis" -Headers $authHeaders
            if ($readability.pages -ne 1 -or $readability.checks.Count -lt 6 -or ($readability.checks | Where-Object {-not $_.passed})) {
                throw 'The accessible fixture did not pass PDF readability checks'
            }
            $print = Invoke-WebRequest -Uri "$jobUrl/preview" -Headers $authHeaders
            if ($print.Headers['Content-Type'] -notmatch 'application/pdf') { throw 'The print preview is unavailable' }
            for ($downloadAttempt=0; $downloadAttempt -lt 2; $downloadAttempt++) {
                $null = Invoke-WebRequest -Uri "$jobUrl/purchase" -Method Post -Headers $authHeaders
                $asset = Invoke-WebRequest -Uri "$jobUrl/download" -Headers $authHeaders
                if ($asset.Headers['Content-Type'] -notmatch 'application/pdf') { throw 'The PDF download is unavailable' }
            }
            $creditsLeft = "SELECT CAST(credit_available AS UNSIGNED) FROM credits WHERE user_id=$([int]$account.id);" | & $client @options makeprofiles_test
            if ($creditsLeft -ne '1') { throw 'A repeated purchase consumed an incorrect number of credits' }
            Write-Output 'Spring published a real RabbitMQ job, validated the worker PDF and charged one credit for two download attempts.'
        }
        $null = Invoke-WebRequest -Uri "$apiRoot/auth/logout" -Method Post -Headers $authHeaders
        $response = Invoke-WebRequest -Uri "$apiRoot/career/resumes" -Headers $authHeaders -SkipHttpErrorCheck
        if ($response.StatusCode -ne 401) { throw 'The session remained active after logout' }
        Write-Output 'Isolated Spring REST smoke passed registration, credential redaction, login, draft create/update, FreeMarker preview, ownership and logout checks.'
    }
} finally {
    if ($uiProcess -and -not $uiProcess.HasExited) { Stop-Process -Id $uiProcess.Id }
    if ($apiProcess -and -not $apiProcess.HasExited) { Stop-Process -Id $apiProcess.Id }
    if ($process -and -not $process.HasExited) {
        & $admin --no-defaults --protocol=PIPE "--socket=$testPipe" --user=root shutdown 2>$null
        if (-not $process.WaitForExit(5000)) { Stop-Process -Id $process.Id }
    }
    foreach ($key in $environmentBeforeApi.Keys) {
        [Environment]::SetEnvironmentVariable($key,$environmentBeforeApi[$key],'Process')
    }
    Write-Output "Isolated MySQL test files: $testData"
}
