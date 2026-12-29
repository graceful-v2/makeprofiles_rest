function Assert-MySqlBackupSkipApproval {
    param(
        [string] $EventName,
        [string] $Ref,
        [string] $ReleaseCommit,
        [string] $ApprovedCommit,
        [switch] $ApprovedRestoreException
    )
    if ($EventName -ne 'workflow_dispatch' -or $Ref -ne 'refs/heads/master' -or
        $ReleaseCommit -cnotmatch '^[a-f0-9]{40}$' -or $ReleaseCommit -cne $ApprovedCommit -or
        $ApprovedRestoreException) {
        throw 'Skipping MySQL backup requires a manual master dispatch with the exact approved release SHA and no restore exception.'
    }
}

function Assert-MySqlRestoreEvidence {
    param($Manifest, [string] $ReleaseCommit, [switch] $ApprovedException)

    if ($Manifest.restoreVerified -isnot [bool]) { throw 'Record the MySQL restore outcome as a JSON boolean.' }
    if ($Manifest.restoreVerified) {
        if ($ApprovedException -or $Manifest.mysqlRestoreException) { throw 'Conflicting MySQL restore evidence.' }
        return
    }

    $waiver = $Manifest.mysqlRestoreException
    if (-not $ApprovedException -or $waiver.operatorApproved -isnot [bool] -or -not $waiver.operatorApproved -or
        $waiver.freshRestorePerformed -isnot [bool] -or $waiver.freshRestorePerformed -or
        $ReleaseCommit -notmatch '^[a-f0-9]{40}$' -or $waiver.releaseCommit -ne $ReleaseCommit -or
        [string]::IsNullOrWhiteSpace($waiver.reason)) {
        throw 'An unverified MySQL restore requires explicit operator approval for this release commit.'
    }
    if ($Manifest.mysql.sha256 -ne '7925E5984360A607F604BB03F706529907FDEAC7E0668A6EC97F603B0AE8AFF1') {
        throw 'The MySQL restore exception applies only to the approved scheduled backup.'
    }
    Write-Output "Operator-approved MySQL restore exception for $ReleaseCommit. Fresh restore rehearsal was skipped."
}

function Get-NssmLaunchConfiguration {
    param($Service)

    if ($Service.PathName -notmatch '^\s*(?:"[^"]*\\nssm\.exe"|[^"]*\\nssm\.exe)(?:\s|$)') {
        throw 'The service is not configured with NSSM.'
    }
    $key = "HKLM:\SYSTEM\CurrentControlSet\Services\$($Service.Name)\Parameters"
    $configuration = Get-ItemProperty -LiteralPath $key -ErrorAction Stop
    if (-not $configuration.Application -or -not $configuration.AppDirectory) {
        throw 'NSSM Application or AppDirectory is missing.'
    }
    $configuration
}

function Get-JavaLaunchArtifact {
    param([string] $Arguments, [string] $Directory)

    # Accept only a direct -jar launch. Classpaths, argument files and wrappers
    # require an explicitly reviewed deployment procedure.
    $tokens = @([regex]::Matches($Arguments, '(?:"[^"]*"|[^\s"]+)+') |
        ForEach-Object { $_.Value.Replace('"', '') })
    $end = 0
    while ($end -lt $tokens.Count -and
        ($tokens[$end] -like '-*' -and $tokens[$end] -ne '-jar')) {
        $end++
    }
    if ($end + 1 -ge $tokens.Count -or $tokens[$end] -ne '-jar') { return }
    $candidate = $tokens[$end + 1]
    if ($candidate -notmatch '\.(war|jar)$') { return }
    if (-not [IO.Path]::IsPathRooted($candidate)) { $candidate = Join-Path $Directory $candidate }
    if (Test-Path -LiteralPath $candidate -PathType Leaf) {
        (Get-Item -LiteralPath $candidate).FullName
    }
}

function Get-ServicePortOwner {
    param($Service, [int] $Port)

    $listeners = @(Get-NetTCPConnection -State Listen -LocalPort $Port -ErrorAction SilentlyContinue)
    $ids = @($listeners | Select-Object -ExpandProperty OwningProcess -Unique)
    if ($ids.Count -ne 1 -or -not $Service.ProcessId) { throw 'Could not establish a unique REST listener owner.' }
    $owner = Get-CimInstance Win32_Process -Filter "ProcessId=$($ids[0])"
    $process = $owner
    for ($depth = 0; $process -and $depth -lt 10; $depth++) {
        if ($process.ProcessId -eq $Service.ProcessId) { return $owner }
        if (-not $process.ParentProcessId) { break }
        $process = Get-CimInstance Win32_Process -Filter "ProcessId=$($process.ParentProcessId)"
    }
    throw 'The REST port listener does not belong to the configured service.'
}

function Get-VerifiedMakeProfilesArtifact {
    param($Service, $Launch, $Owner)
    # Get-ServicePortOwner has already verified the listener's service ancestry.
    if ($Owner.Name -ine 'java.exe' -or [IO.Path]::GetFileName($Launch.Application) -ine 'java.exe') {
        throw 'Expected Java as the dedicated service listener.'
    }
    $configured = Get-JavaLaunchArtifact $Launch.AppParameters $Launch.AppDirectory
    if (-not $configured) { throw 'NSSM must specify a direct existing WAR.' }
    if ($Owner.ExecutablePath -and $Owner.ExecutablePath -ine $Launch.Application) {
        throw 'Java executable differs from NSSM configuration.'
    }
    if ($Owner.CommandLine) {
        $arguments = $Owner.CommandLine -replace '^\s*(?:"[^"]+"|\S+)\s*', ''
        $running = Get-JavaLaunchArtifact $arguments $Launch.AppDirectory
        if (-not $running -or $running -ine $configured) { throw 'Running Java artifact differs from NSSM configuration.' }
    } else {
        Write-Host 'Java command line unavailable. Using verified service ancestry and NSSM launch configuration.'
    }
    $configured
}
