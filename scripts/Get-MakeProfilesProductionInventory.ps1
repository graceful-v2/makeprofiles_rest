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
    [pscustomobject]@{
        Service = $service.Name
        Account = $service.StartName
        JavaApplication = $launch.Application
        WorkingDirectory = $launch.AppDirectory
        PortOwnerPid = $owner.ProcessId
        PortOwnerExecutable = $owner.ExecutablePath
        ConfiguredArtifact = Get-JavaLaunchArtifact $launch.AppParameters $launch.AppDirectory
        RunningArtifact = Get-JavaLaunchArtifact $runningArguments $launch.AppDirectory
        UsesClasspath = $runningArguments -match '(?:^|\s)(?:-cp|-classpath|--class-path)(?:\s|=)'
        UsesArgumentFile = $runningArguments -match '(?:^|\s)@'
    } | Format-List
}
if (Test-Path -LiteralPath 'C:\Apps') {
    Get-ChildItem -LiteralPath 'C:\Apps' -Directory |
        Where-Object Name -Match 'make.?profile|hurecom|runner' |
        Select-Object FullName
}
