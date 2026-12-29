$script:MakeProfilesEvidenceDirectory = 'C:\Program Files\MakeProfiles-ReleaseEvidence'
$script:MakeProfilesEvidenceFile = Join-Path $script:MakeProfilesEvidenceDirectory 'hurecom-separation.json'

function Get-TextSha256 {
    param([string] $Text)
    $hash = [Security.Cryptography.SHA256]::Create()
    try { [BitConverter]::ToString($hash.ComputeHash([Text.Encoding]::UTF8.GetBytes($Text))).Replace('-', '') }
    finally { $hash.Dispose() }
}

function Assert-MakeProfilesEvidenceAcl {
    param([string] $Path, [switch] $Directory)
    $item = Get-Item -LiteralPath $Path -Force -ErrorAction Stop
    if ($item.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'Evidence cannot use a reparse point.' }
    if ([bool]$item.PSIsContainer -ne [bool]$Directory) { throw 'Unexpected evidence item type.' }
    $acl = Get-Acl -LiteralPath $Path -ErrorAction Stop
    $trusted = @('S-1-5-18', 'S-1-5-32-544')
    $owner = $acl.GetOwner([Security.Principal.SecurityIdentifier]).Value
    if ($owner -notin $trusted) { throw 'Evidence owner must be SYSTEM or Administrators.' }
    if ($Directory -and -not $acl.AreAccessRulesProtected) { throw 'Evidence directory must have a protected DACL.' }
    $readMask = [int][Security.AccessControl.FileSystemRights]::ReadAndExecute -bor [int][Security.AccessControl.FileSystemRights]::Synchronize
    foreach ($rule in $acl.GetAccessRules($true, $true, [Security.Principal.SecurityIdentifier])) {
        if ($rule.AccessControlType -ne [Security.AccessControl.AccessControlType]::Allow) { continue }
        $sid = $rule.IdentityReference.Value
        if ($sid -in $trusted) { continue }
        if ($sid -ne 'S-1-5-20' -or (([int]$rule.FileSystemRights -band (-bnot $readMask)) -ne 0)) {
            throw 'Evidence grants access outside the approved read-only policy.'
        }
    }
}

function Get-HurecomRuntimeFingerprint {
    param($Service, $Processes)
    if ($Service.State -notin @('Running','Stopped')) { throw 'HURECOM service is in a transitional state.' }
    if (-not $Service.PathName) { throw 'HURECOM service path is unavailable.' }
    $records = @()
    if ($Service.State -eq 'Running') {
        if (-not $Service.ProcessId) { throw 'HURECOM service PID is unavailable.' }
        $root = @($Processes | Where-Object ProcessId -EQ $Service.ProcessId)
        if ($root.Count -ne 1 -or -not $root[0].CreationDate) { throw 'HURECOM service process is unavailable.' }
        $records += "$($root[0].ProcessId)|$($root[0].CreationDate.ToUniversalTime().ToString('o'))|$($root[0].Name)"
        $java = @(Get-HurecomJavaDescendants -Service $Service -Processes $Processes)
        if ($java.Count -ne 1 -or -not $java[0].CreationDate) { throw 'Expected one HURECOM Java process.' }
        $records += "$($java[0].ProcessId)|$($java[0].CreationDate.ToUniversalTime().ToString('o'))|$($java[0].Name)"
    } elseif ($Service.ProcessId) { throw 'Stopped HURECOM service has a process.' }
    Get-TextSha256 ("$($Service.Name)|$($Service.State)|$(Get-TextSha256 $Service.PathName)|" + ($records -join '|'))
}

function Get-HurecomJavaDescendants {
    param($Service, $Processes)
    foreach ($candidate in @($Processes | Where-Object Name -IEQ 'java.exe')) {
        $current = $candidate
        for ($depth = 0; $current -and $depth -lt 12; $depth++) {
            if ($current.ProcessId -eq $Service.ProcessId) { $candidate; break }
            if (-not $current.ParentProcessId) { break }
            $parentId = $current.ParentProcessId
            $current = $Processes | Where-Object ProcessId -EQ $parentId | Select-Object -First 1
        }
    }
}

function Assert-MakeProfilesSeparationRecord {
    param($Record, [string] $ReleaseCommit, [string] $LiveWar, [string] $LiveHash, $Services, $Processes, [DateTimeOffset] $Now = [DateTimeOffset]::UtcNow)
    if ($ReleaseCommit -cnotmatch '^[a-f0-9]{40}$' -or $Record.releaseCommit -cne $ReleaseCommit -or
        $Record.host -ine 'VMI3272481' -or $Record.liveWar -ine $LiveWar -or $Record.liveSha256 -ine $LiveHash) {
        throw 'Separation evidence does not match the host, release or live WAR.'
    }
    $created = [DateTimeOffset]::Parse($Record.createdUtc, [Globalization.CultureInfo]::InvariantCulture)
    $age = $Now - $created
    if ($age -lt [TimeSpan]::Zero -or $age.TotalMinutes -gt 60) { throw 'Separation evidence has expired.' }
    $expected = @($Services | Sort-Object Name)
    $entries = @($Record.services | Sort-Object { $_.name })
    if ($expected.Count -eq 0 -or $entries.Count -ne $expected.Count) { throw 'HURECOM service inventory changed.' }
    for ($i = 0; $i -lt $expected.Count; $i++) {
        $service = $expected[$i]
        $entry = $entries[$i]
        if ($entry.name -ine $service.Name -or -not $entry.artifact -or $entry.artifact -ieq $LiveWar -or
            $entry.runtimeFingerprint -cne (Get-HurecomRuntimeFingerprint $service $Processes)) {
            throw 'HURECOM service separation or runtime changed.'
        }
    }
}

function Assert-ProtectedMakeProfilesSeparation {
    param([string] $ReleaseCommit, [string] $LiveWar)
    if ($env:COMPUTERNAME -ine 'VMI3272481') { throw 'Unexpected production host.' }
    $programFiles = Get-Item -LiteralPath 'C:\Program Files' -Force
    if ($programFiles.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'Unexpected Program Files location.' }
    Assert-MakeProfilesEvidenceAcl -Path $script:MakeProfilesEvidenceDirectory -Directory
    Assert-MakeProfilesEvidenceAcl -Path $script:MakeProfilesEvidenceFile
    $record = Get-Content -LiteralPath $script:MakeProfilesEvidenceFile -Raw | ConvertFrom-Json
    $services = @(Get-CimInstance Win32_Service | Where-Object Name -Match '^Hurecom')
    $processes = @(Get-CimInstance Win32_Process)
    $hash = (Get-FileHash -LiteralPath $LiveWar -Algorithm SHA256).Hash
    Assert-MakeProfilesSeparationRecord -Record $record -ReleaseCommit $ReleaseCommit -LiveWar $LiveWar -LiveHash $hash -Services $services -Processes $processes
}
