$ErrorActionPreference = 'Stop'
if ($env:COMPUTERNAME -ine 'VMI3272481') { throw 'Run only on VMI3272481.' }
. (Join-Path $PSScriptRoot 'MakeProfilesService.ps1')

Write-Output "Computer: $env:COMPUTERNAME"
Get-CimInstance Win32_Service |
    Where-Object { $_.Name -match 'actions\.runner|makeprofiles|make-profile|hurecom|nginx|mysql|rabbitmq' } |
    Select-Object Name, State, StartMode
Get-PSDrive -PSProvider FileSystem | Select-Object Name, Used, Free
Get-CimInstance Win32_OperatingSystem | Select-Object TotalVisibleMemorySize, FreePhysicalMemory
Get-Command java.exe, mvn.cmd, node.exe, npm.cmd, pm2.cmd -ErrorAction SilentlyContinue |
    Select-Object Name, Source
$service = Get-CimInstance Win32_Service -Filter "Name='MakeProfilesProd'"
if ($service) {
    $launch = Get-NssmLaunchConfiguration $service
    $owner = Get-ServicePortOwner $service 8081
    $runningArguments = $owner.CommandLine -replace '^\s*(?:"[^"]+"|\S+)\s*', ''
    $makeProfilesWar = Get-JavaLaunchArtifact $runningArguments $launch.AppDirectory
    $containsMakeProfilesClass = $false
    if ($makeProfilesWar) {
        Add-Type -AssemblyName System.IO.Compression.FileSystem
        $archive = [IO.Compression.ZipFile]::OpenRead($makeProfilesWar)
        try {
            $containsMakeProfilesClass = $null -ne $archive.GetEntry('WEB-INF/classes/com/make_profile/Profilev2restApplication.class')
        } finally {
            $archive.Dispose()
        }
    }
    [pscustomobject]@{
        Service = $service.Name
        Account = $service.StartName
        JavaApplication = $launch.Application
        WorkingDirectory = $launch.AppDirectory
        PortOwnerPid = $owner.ProcessId
        PortOwnerExecutable = $owner.ExecutablePath
        ConfiguredArtifact = Get-JavaLaunchArtifact $launch.AppParameters $launch.AppDirectory
        RunningArtifact = $makeProfilesWar
        ContainsMakeProfilesClass = $containsMakeProfilesClass
        UsesClasspath = $runningArguments -match '(?:^|\s)(?:-cp|-classpath|--class-path)(?:\s|=)'
        UsesArgumentFile = $runningArguments -match '(?:^|\s)@'
    } | Format-List
    Get-CimInstance Win32_Service | Where-Object Name -Match '^Hurecom' | ForEach-Object {
        $other = $_
        $artifact = $null
        if ($other.PathName -match '\\nssm\.exe') {
            $otherLaunch = Get-NssmLaunchConfiguration $other
            $artifact = Get-JavaLaunchArtifact $otherLaunch.AppParameters $otherLaunch.AppDirectory
        }
        [pscustomobject]@{
            Service = $other.Name
            ConfiguredArtifact = $artifact
            ArtifactComparison = if (-not $artifact -or -not $makeProfilesWar) { 'Unresolved' }
                elseif ($artifact -eq $makeProfilesWar) { 'Shared path' }
                else { 'Different path' }
        }
    } | Format-Table -AutoSize
}
if (Test-Path -LiteralPath 'C:\Apps') {
    Get-ChildItem -LiteralPath 'C:\Apps' -Directory |
        Where-Object Name -Match 'make.?profile|hurecom|runner' |
        Select-Object FullName
}
