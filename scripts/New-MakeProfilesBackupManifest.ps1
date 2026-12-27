[CmdletBinding()]
param(
    [Parameter(Mandatory)][string] $ScheduledMySqlBackup,
    [Parameter(Mandatory)][ValidatePattern('^[a-fA-F0-9]{64}$')][string] $RestoredMySqlSha256,
    [Parameter(Mandatory)][DateTimeOffset] $ScheduledBackupCompletedAt,
    [Parameter(Mandatory)][TimeSpan] $MaximumBackupAge,
    [Parameter(Mandatory)][string] $PurchasedPdfBackup,
    [Parameter(Mandatory)][ValidatePattern('^[a-fA-F0-9]{64}$')][string] $VerifiedPdfSha256,
    [Parameter(Mandatory)][switch] $ScheduledRestoreAndPdfCoverageVerified,
    [string] $BackupRoot = 'C:\Apps\makeprofiles-production-backups'
)

$ErrorActionPreference = 'Stop'
if ($env:COMPUTERNAME -ine 'VMI3272481') { throw 'Run only on VMI3272481.' }
if (-not $ScheduledRestoreAndPdfCoverageVerified) { throw 'Verify the scheduled restore and PDF coverage records first.' }
$age = [DateTimeOffset]::UtcNow - $ScheduledBackupCompletedAt
if ($age -lt [TimeSpan]::Zero -or $age -gt $MaximumBackupAge) { throw 'Scheduled backup completion time is outside the approved freshness limit.' }

$mysql = Get-Item -LiteralPath $ScheduledMySqlBackup
$pdf = Get-Item -LiteralPath $PurchasedPdfBackup
if ($mysql.PSIsContainer -or $pdf.PSIsContainer -or $mysql.FullName -eq $pdf.FullName -or
    $mysql.Length -eq 0 -or $pdf.Length -eq 0) { throw 'Supply two separate, nonempty verified backup files.' }
if ((Get-FileHash -LiteralPath $mysql.FullName).Hash -ne $RestoredMySqlSha256) {
    throw 'The scheduled SQL backup hash differs from the successful restore record.'
}
if ((Get-FileHash -LiteralPath $pdf.FullName).Hash -ne $VerifiedPdfSha256) {
    throw 'The PDF backup hash differs from the verified coverage record.'
}

$war = Get-Item -LiteralPath 'C:\Apps\hurecomv2rest\profilev2rest.war'
$ui = Get-Item -LiteralPath 'C:\nginx-1.29.8\html\make-profile'
$root = Get-Item -LiteralPath $BackupRoot
if (-not $root.PSIsContainer -or $root.FullName -eq $ui.FullName -or
    $root.FullName.StartsWith($ui.FullName + '\', [StringComparison]::OrdinalIgnoreCase)) {
    throw 'Use the approved protected backup directory outside the live UI.'
}
if (-not (Test-Path -LiteralPath (Join-Path $ui.FullName 'index.html') -PathType Leaf)) { throw 'MakeProfiles UI index is missing.' }
$uiFiles = @(Get-ChildItem -LiteralPath $ui.FullName -File -Recurse -Force)
$estimatedBytes = [long]($uiFiles | Measure-Object -Property Length -Sum).Sum + $war.Length
if ([IO.DriveInfo]::new([IO.Path]::GetPathRoot($root.FullName)).AvailableFreeSpace -lt $estimatedBytes) {
    throw 'The backup volume does not have space for the WAR and UI copies.'
}

$release = Join-Path $root.FullName ('makeprofiles-' + [guid]::NewGuid().ToString('N'))
$null = New-Item -Path $release -ItemType Directory
$warCopy = Join-Path $release 'profilev2rest.war'
$uiCopy = Join-Path $release 'ui'
Copy-Item -LiteralPath $war.FullName -Destination $warCopy
$warHash = (Get-FileHash -LiteralPath $warCopy).Hash
if ($warHash -ne (Get-FileHash -LiteralPath $war.FullName).Hash) { throw 'WAR backup hash mismatch.' }
& robocopy.exe $ui.FullName $uiCopy /E /XJ /R:2 /W:2 /NFL /NDL /NJH /NJS /NP
if ($LASTEXITCODE -ge 8) { throw 'Scoped UI backup failed.' }
foreach ($file in $uiFiles) {
    $copy = Join-Path $uiCopy $file.FullName.Substring($ui.FullName.Length + 1)
    if ((Get-FileHash -LiteralPath $file.FullName).Hash -ne (Get-FileHash -LiteralPath $copy).Hash) {
        throw 'UI backup hash mismatch.'
    }
}

$manifest = Join-Path $release 'backup-manifest.json'
[ordered]@{
    mysql = @{ path = $mysql.FullName; sha256 = $RestoredMySqlSha256 }
    pdf = @{ path = $pdf.FullName; sha256 = $VerifiedPdfSha256 }
    restoreVerified = $true
    war = @{ path = $warCopy; sha256 = $warHash }
    ui = @{ path = $uiCopy }
} | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath $manifest -Encoding UTF8
Write-Output "MP_BACKUP_MANIFEST=$manifest"
