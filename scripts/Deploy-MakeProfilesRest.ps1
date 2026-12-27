param(
    [Parameter(Mandatory)][string] $Artifact,
    [switch] $ApprovedMySqlRestoreException
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'MakeProfilesService.ps1')
foreach ($name in @('MP_REST_SERVICE','MP_REST_WAR','MP_BACKUP_ROOT','MP_BACKUP_MANIFEST','MP_REST_HEALTH_URL')) {
    if (-not [Environment]::GetEnvironmentVariable($name)) { throw "Missing configuration: $name" }
}
$health = [uri]$env:MP_REST_HEALTH_URL
if (-not $health.IsLoopback -or $health.Scheme -notin @('http','https')) { throw 'Health URL must be local.' }
$service = Get-CimInstance Win32_Service | Where-Object Name -EQ $env:MP_REST_SERVICE
if (-not $service -or $service.State -ne 'Running') { throw 'Dedicated REST service must be running.' }
$live = (Resolve-Path -LiteralPath $env:MP_REST_WAR).Path
if (-not $live.EndsWith('.war') -or $live -eq (Resolve-Path -LiteralPath $Artifact).Path) { throw 'Invalid live WAR path.' }
if ($service.Name -ne 'MakeProfilesProd') { throw 'Expected the dedicated MakeProfilesProd service.' }
$launch = Get-NssmLaunchConfiguration $service
$configuredWar = Get-JavaLaunchArtifact $launch.AppParameters $launch.AppDirectory
$owner = Get-ServicePortOwner $service $health.Port
$runningArguments = $owner.CommandLine -replace '^\s*(?:"[^"]+"|\S+)\s*', ''
$runningWar = Get-JavaLaunchArtifact $runningArguments $launch.AppDirectory
if ([IO.Path]::GetFileName($launch.Application) -ne 'java.exe' -or
    $owner.ExecutablePath -ne $launch.Application -or
    $live -ne $configuredWar -or $live -ne $runningWar) {
    throw 'NSSM and the running Java listener must identify the same dedicated MakeProfiles WAR.'
}
foreach ($other in Get-CimInstance Win32_Service | Where-Object Name -Match '^Hurecom') {
    if ($other.PathName -notmatch '\\nssm\.exe') { continue }
    $otherLaunch = Get-NssmLaunchConfiguration $other
    $otherArtifact = Get-JavaLaunchArtifact $otherLaunch.AppParameters $otherLaunch.AppDirectory
    if ($otherArtifact -eq $live -or
        (-not $otherArtifact -and $otherLaunch.AppDirectory -eq $launch.AppDirectory)) {
        throw 'Could not rule out HURECOM use of the selected WAR.'
    }
}
Add-Type -AssemblyName System.IO.Compression.FileSystem
foreach ($path in @($live, (Resolve-Path -LiteralPath $Artifact).Path)) {
    $archive = [IO.Compression.ZipFile]::OpenRead($path)
    try {
        if (-not $archive.GetEntry('WEB-INF/classes/com/make_profile/Profilev2restApplication.class')) {
            throw 'The WAR does not contain the MakeProfiles application class.'
        }
    } finally {
        $archive.Dispose()
    }
}
$manifest = Get-Content -LiteralPath $env:MP_BACKUP_MANIFEST -Raw | ConvertFrom-Json
foreach ($kind in @('mysql','pdf')) {
    $entry = $manifest.$kind
    if (-not $entry.path -or -not $entry.sha256 -or -not (Test-Path -LiteralPath $entry.path -PathType Leaf)) {
        throw "Missing $kind backup archive."
    }
    if ((Get-FileHash -LiteralPath $entry.path -Algorithm SHA256).Hash -ne $entry.sha256) {
        throw "$kind backup hash mismatch."
    }
}
Assert-MySqlRestoreEvidence -Manifest $manifest -ReleaseCommit $env:GITHUB_SHA `
    -ApprovedException:$ApprovedMySqlRestoreException
$backupDir = Join-Path $env:MP_BACKUP_ROOT ('rest-' + (Get-Date -Format 'yyyyMMddHHmmss') + '-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $backupDir | Out-Null
$backup = Join-Path $backupDir 'previous.war'
Copy-Item -LiteralPath $live -Destination $backup
if ((Get-FileHash $live).Hash -ne (Get-FileHash $backup).Hash) { throw 'WAR backup verification failed.' }
function Test-RestHealth {
    $deadline = (Get-Date).AddMinutes(2)
    do {
        try {
            $current = Get-CimInstance Win32_Service | Where-Object Name -EQ $service.Name
            $null = Get-ServicePortOwner $current $health.Port
            if ((Invoke-WebRequest -Uri $health -UseBasicParsing -TimeoutSec 10 -MaximumRedirection 0).StatusCode -eq 200) { return $true }
        } catch {}
        Start-Sleep -Seconds 3
    } while ((Get-Date) -lt $deadline)
    return $false
}
try {
    Stop-Service -Name $service.Name
    Copy-Item -LiteralPath $Artifact -Destination $live -Force
    Start-Service -Name $service.Name
    if (-not (Test-RestHealth)) { throw 'REST health check failed.' }
    Write-Output "REST healthy. Rollback artifact: $backup"
} catch {
    if ((Get-Service -Name $service.Name).Status -ne 'Stopped') { Stop-Service -Name $service.Name }
    Copy-Item -LiteralPath $backup -Destination $live -Force
    Start-Service -Name $service.Name
    if (-not (Test-RestHealth)) { throw "Rollback health check failed. Restore artifact: $backup" }
    throw
}
