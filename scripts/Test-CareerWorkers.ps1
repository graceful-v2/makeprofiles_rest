param(
    [string] $RabbitBin = 'C:\Program Files\RabbitMQ Server\rabbitmq_server-4.4.2\sbin',
    [string] $ErlangHome = 'C:\Program Files\Erlang OTP',
    [switch] $ApiSmoke
)

$ErrorActionPreference = 'Stop'
$testId = [Guid]::NewGuid().ToString('N').Substring(0,12)
$runRoot = Join-Path ([System.IO.Path]::GetTempPath()) "makeprofiles-rabbit-$testId"
$workerRoot = (Resolve-Path (Join-Path $PSScriptRoot '../workers/career-pdf')).Path
$nodeExe = (Get-Command node.exe).Source
$serverScript = Join-Path $RabbitBin 'rabbitmq-server.bat'
$brokerCli = Join-Path $RabbitBin 'rabbitmqctl.bat'
if (-not (Test-Path $serverScript) -or -not (Test-Path (Join-Path $ErlangHome 'bin/erl.exe'))) {
    throw 'RabbitMQ or Erlang was not found'
}
function Get-IsolatedTcpPort {
    $listener = [System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Loopback,0)
    $listener.Start()
    try { return $listener.LocalEndpoint.Port } finally { $listener.Stop() }
}

$brokerPort = Get-IsolatedTcpPort
$distPort = Get-IsolatedTcpPort
$nodeName = "mp_test_$testId@$env:COMPUTERNAME"
$cookie = [Guid]::NewGuid().ToString('N')
New-Item -ItemType Directory -Force $runRoot | Out-Null
$env:ERLANG_HOME = $ErlangHome
$env:RABBITMQ_BASE = $runRoot
$env:RABBITMQ_MNESIA_BASE = Join-Path $runRoot 'data'
$env:RABBITMQ_LOG_BASE = Join-Path $runRoot 'logs'
$env:RABBITMQ_CONFIG_FILE = Join-Path $runRoot 'rabbitmq.conf'
$env:RABBITMQ_ADVANCED_CONFIG_FILE = Join-Path $runRoot 'advanced.config'
$env:RABBITMQ_ENABLED_PLUGINS_FILE = Join-Path $runRoot 'enabled_plugins'
$env:RABBITMQ_NODENAME = $nodeName
$env:RABBITMQ_DIST_PORT = "$distPort"
$env:RABBITMQ_SERVER_ADDITIONAL_ERL_ARGS = "-setcookie $cookie +S 2:2"
$env:MAKEPROFILES_WORKER_AMQP_URL = "amqp://guest:guest@127.0.0.1:$brokerPort/%2F"
$env:MAKEPROFILES_DISPOSABLE_BROKER = 'true'
$env:MAKEPROFILES_PDF_STORE = Join-Path $runRoot 'pdf'
Set-Content -LiteralPath $env:RABBITMQ_CONFIG_FILE "listeners.tcp.default = 127.0.0.1:$brokerPort"
Set-Content -LiteralPath $env:RABBITMQ_ADVANCED_CONFIG_FILE '[].'
Set-Content -LiteralPath $env:RABBITMQ_ENABLED_PLUGINS_FILE '[].'
$workers = @()
$brokerProcess = $null
$started = $false
try {
    $brokerArguments = @{
        FilePath=$serverScript; WindowStyle='Hidden'; PassThru=$true
        RedirectStandardOutput=(Join-Path $runRoot 'broker.out')
        RedirectStandardError=(Join-Path $runRoot 'broker.err')
    }
    $brokerProcess = Start-Process @brokerArguments
    $ready = $false
    for ($i=0; $i -lt 50; $i++) {
        $client = [System.Net.Sockets.TcpClient]::new()
        try { $client.Connect([System.Net.IPAddress]::Loopback, $brokerPort); $ready=$true }
        catch [System.Net.Sockets.SocketException] {} finally { $client.Dispose() }
        if ($ready -or $brokerProcess.HasExited) { break }
        Start-Sleep -Milliseconds 400
    }
    if (-not $ready) { throw 'The disposable RabbitMQ node did not open its AMQP port' }
    $started = $true
    & $nodeExe (Join-Path $workerRoot 'broker-smoke.mjs') setup
    if ($LASTEXITCODE -ne 0) { throw 'Could not declare queues on the disposable broker' }
    for ($i=1; $i -le 3; $i++) {
        $workerArguments = @{
            FilePath=$nodeExe; ArgumentList='worker.mjs'; WorkingDirectory=$workerRoot; WindowStyle='Hidden'; PassThru=$true
            RedirectStandardOutput=(Join-Path $runRoot "worker-$i.out")
            RedirectStandardError=(Join-Path $runRoot "worker-$i.err")
        }
        $workers += Start-Process @workerArguments
    }
    & $nodeExe (Join-Path $workerRoot 'broker-smoke.mjs')
    if ($LASTEXITCODE -ne 0) { throw 'Disposable broker smoke failed' }
    if ($ApiSmoke) {
        & (Join-Path $PSScriptRoot 'Test-CareerMigrations.ps1') -ApiSmoke -WithTestBroker
    }
} finally {
    foreach ($testWorker in $workers) { if (-not $testWorker.HasExited) { Stop-Process -Id $testWorker.Id } }
    if ($started) {
        & $brokerCli -n $nodeName --erlang-cookie $cookie --timeout 10 stop 2>$null | Out-Null
    }
    if ($brokerProcess -and -not $brokerProcess.HasExited) {
        if (-not $brokerProcess.WaitForExit(5000)) { Stop-Process -Id $brokerProcess.Id }
    }
    Write-Output "Disposable RabbitMQ verification files: $runRoot"
}
