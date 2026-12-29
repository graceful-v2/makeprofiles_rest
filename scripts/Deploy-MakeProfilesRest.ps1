param(
    [Parameter(Mandatory)][string] $Artifact,
    [switch] $ApprovedMySqlRestoreException,
    [switch] $ApprovedNoMySqlBackup
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'MakeProfilesService.ps1')
. (Join-Path $PSScriptRoot 'MakeProfilesReleaseEvidence.ps1')
foreach ($name in @('MP_REST_SERVICE','MP_REST_WAR','MP_BACKUP_ROOT','MP_BACKUP_MANIFEST','MP_REST_HEALTH_URL')) {
    if (-not [Environment]::GetEnvironmentVariable($name)) { throw "Missing configuration: $name" }
}
$health = [uri]$env:MP_REST_HEALTH_URL
if ($health.AbsoluteUri -cne 'http://127.0.0.1:8081/templates/get-all' -or $health.UserInfo) {
    throw 'Use the MakeProfiles loopback template catalog as the REST readiness probe.'
}
$service = Get-CimInstance Win32_Service | Where-Object Name -EQ $env:MP_REST_SERVICE
if (-not $service -or $service.State -ne 'Running') { throw 'Dedicated REST service must be running.' }
$live = (Resolve-Path -LiteralPath $env:MP_REST_WAR).Path
if (-not $live.EndsWith('.war') -or $live -eq (Resolve-Path -LiteralPath $Artifact).Path) { throw 'Invalid live WAR path.' }
if ($service.Name -ne 'MakeProfilesProd') { throw 'Expected the dedicated MakeProfilesProd service.' }
$launch = Get-NssmLaunchConfiguration $service
$configuredWar = Get-JavaLaunchArtifact $launch.AppParameters $launch.AppDirectory
$owner = Get-ServicePortOwner $service $health.Port
$runningWar = Get-VerifiedMakeProfilesArtifact $service $launch $owner
if ($live -ine $configuredWar -or $live -ine $runningWar) {
    throw 'NSSM and the dedicated Java listener must identify the same MakeProfiles WAR.'
}
$needsSeparationEvidence = $false
foreach ($other in Get-CimInstance Win32_Service | Where-Object Name -Match '^Hurecom') {
    if ($other.PathName -notmatch '\\nssm\.exe') { continue }
    try {
        $otherLaunch = Get-NssmLaunchConfiguration $other
    } catch {
        if ($_.CategoryInfo.Category -ne 'PermissionDenied' -and
            $_.Exception -isnot [Security.SecurityException] -and
            $_.Exception -isnot [UnauthorizedAccessException]) { throw }
        $needsSeparationEvidence = $true
        continue
    }
    $otherArtifact = Get-JavaLaunchArtifact $otherLaunch.AppParameters $otherLaunch.AppDirectory
    if ($otherArtifact -eq $live -or
        (-not $otherArtifact -and $otherLaunch.AppDirectory -eq $launch.AppDirectory)) {
        throw 'Could not rule out HURECOM use of the selected WAR.'
    }
}
if ($needsSeparationEvidence) {
    Assert-ProtectedMakeProfilesSeparation -ReleaseCommit $env:GITHUB_SHA -LiveWar $live
    Write-Output 'Administrator-protected HURECOM separation evidence verified.'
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
$backupKinds = @('mysql','pdf')
if ($ApprovedNoMySqlBackup) {
    Assert-MySqlBackupSkipApproval -EventName $env:GITHUB_EVENT_NAME -Ref $env:GITHUB_REF `
        -ReleaseCommit $env:GITHUB_SHA -ApprovedCommit $env:MP_APPROVED_REST_SHA `
        -ApprovedRestoreException:$ApprovedMySqlRestoreException
    $backupKinds = @('pdf')
    Write-Warning "Operator approved deployment of $env:GITHUB_SHA without MySQL backup verification. Database rollback is unavailable."
}
foreach ($kind in $backupKinds) {
    $entry = $manifest.$kind
    if (-not $entry.path -or -not $entry.sha256 -or -not (Test-Path -LiteralPath $entry.path -PathType Leaf)) {
        throw "Missing $kind backup archive."
    }
    if ((Get-FileHash -LiteralPath $entry.path -Algorithm SHA256).Hash -ne $entry.sha256) {
        throw "$kind backup hash mismatch."
    }
}
if (-not $ApprovedNoMySqlBackup) {
    Assert-MySqlRestoreEvidence -Manifest $manifest -ReleaseCommit $env:GITHUB_SHA `
        -ApprovedException:$ApprovedMySqlRestoreException
}
$backupDir = Join-Path $env:MP_BACKUP_ROOT ('rest-' + (Get-Date -Format 'yyyyMMddHHmmss') + '-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $backupDir | Out-Null
$backup = Join-Path $backupDir 'previous.war'
Copy-Item -LiteralPath $live -Destination $backup
if ((Get-FileHash $live).Hash -ne (Get-FileHash $backup).Hash) { throw 'WAR backup verification failed.' }
function Test-RestHealth {
    $deadline = (Get-Date).AddMinutes(2)
    do {
        $body = [IO.Path]::GetTempFileName()
        try {
            $current = Get-CimInstance Win32_Service | Where-Object Name -EQ $service.Name
            $null = Get-ServicePortOwner $current $health.Port
            $status = & curl.exe -q --noproxy "*" --proto '=http' --silent --show-error --max-time 10 `
                --output $body --write-out '%{http_code}' -- $health.AbsoluteUri
            if ($LASTEXITCODE -eq 0 -and $status -eq '200') {
                $json = Get-Content -LiteralPath $body -Raw
                if ($json -and $json.TrimStart().StartsWith('[')) {
                    $templates = @($json | ConvertFrom-Json)
                    if ($templates.Count -gt 0 -and
                        -not ($templates | Where-Object { -not $_.id -or [string]::IsNullOrWhiteSpace($_.templateHeaderName) })) {
                        return $true
                    }
                }
            }
        } catch {} finally {
            Remove-Item -LiteralPath $body -Force
        }
        Start-Sleep -Seconds 3
    } while ((Get-Date) -lt $deadline)
    return $false
}
if (-not (Test-RestHealth)) { throw 'The current REST service did not return a valid template catalog.' }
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
