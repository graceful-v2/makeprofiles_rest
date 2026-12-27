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
