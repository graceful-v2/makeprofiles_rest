[CmdletBinding()]
param([Parameter(Mandatory)][ValidatePattern('^[a-f0-9]{40}$')][string] $ReleaseCommit)

$ErrorActionPreference = 'Stop'
if ($env:COMPUTERNAME -ine 'VMI3272481') { throw 'Run only on VMI3272481.' }
$identity = [Security.Principal.WindowsIdentity]::GetCurrent()
$principal = [Security.Principal.WindowsPrincipal]::new($identity)
if (-not $principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) { throw 'Run in elevated 64-bit PowerShell.' }
. (Join-Path $PSScriptRoot 'MakeProfilesService.ps1')
. (Join-Path $PSScriptRoot 'MakeProfilesReleaseEvidence.ps1')

$service = Get-CimInstance Win32_Service -Filter "Name='MakeProfilesProd'"
if (-not $service -or $service.State -ne 'Running') { throw 'MakeProfilesProd must be running.' }
$launch = Get-NssmLaunchConfiguration $service
$owner = Get-ServicePortOwner $service 8081
$live = Get-VerifiedMakeProfilesArtifact $service $launch $owner
if (-not $live) { throw 'Could not identify the live MakeProfiles WAR.' }
Add-Type -AssemblyName System.IO.Compression.FileSystem
$archive = [IO.Compression.ZipFile]::OpenRead($live)
try {
    if (-not $archive.GetEntry('WEB-INF/classes/com/make_profile/Profilev2restApplication.class')) { throw 'Unexpected live WAR.' }
} finally { $archive.Dispose() }

$services = @(Get-CimInstance Win32_Service | Where-Object Name -Match '^Hurecom' | Sort-Object Name)
if ($services.Count -eq 0) { throw 'No HURECOM services found for separation verification.' }
$processes = @(Get-CimInstance Win32_Process)
$records = @()
foreach ($other in $services) {
    $configuration = Get-NssmLaunchConfiguration $other
    $artifact = Get-JavaLaunchArtifact $configuration.AppParameters $configuration.AppDirectory
    if (-not $artifact -or $artifact -ieq $live) { throw 'HURECOM artifact separation could not be established.' }
    if ($other.State -eq 'Running') {
        $java = @(Get-HurecomJavaDescendants -Service $other -Processes $processes)
        if ($java.Count -ne 1 -or -not $java[0].CommandLine) { throw 'Cannot inspect the running HURECOM Java artifact.' }
        $arguments = $java[0].CommandLine -replace '^\s*(?:"[^"]+"|\S+)\s*', ''
        $running = Get-JavaLaunchArtifact $arguments $configuration.AppDirectory
        if (-not $running -or $running -ine $artifact) { throw 'HURECOM running and configured artifacts differ.' }
    }
    $records += [ordered]@{
        name = $other.Name
        artifact = $artifact
        runtimeFingerprint = Get-HurecomRuntimeFingerprint $other $processes
    }
}
$record = [ordered]@{
    host = $env:COMPUTERNAME
    releaseCommit = $ReleaseCommit
    createdUtc = [DateTimeOffset]::UtcNow.ToString('o')
    liveWar = $live
    liveSha256 = (Get-FileHash -LiteralPath $live -Algorithm SHA256).Hash
    services = $records
}
Assert-MakeProfilesSeparationRecord -Record $record -ReleaseCommit $ReleaseCommit -LiveWar $live -LiveHash $record.liveSha256 -Services $services -Processes $processes

$programFiles = Get-Item -LiteralPath 'C:\Program Files' -Force
if ($programFiles.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'Unexpected Program Files location.' }
$directory = $script:MakeProfilesEvidenceDirectory
$file = $script:MakeProfilesEvidenceFile
if (Test-Path -LiteralPath $directory) {
    Assert-MakeProfilesEvidenceAcl -Path $directory -Directory
} else {
    $null = New-Item -ItemType Directory -Path $directory
    $acl = [Security.AccessControl.DirectorySecurity]::new()
    $admins = [Security.Principal.SecurityIdentifier]::new('S-1-5-32-544')
    $system = [Security.Principal.SecurityIdentifier]::new('S-1-5-18')
    $network = [Security.Principal.SecurityIdentifier]::new('S-1-5-20')
    $acl.SetOwner($admins)
    $acl.SetAccessRuleProtection($true, $false)
    $inherit = [Security.AccessControl.InheritanceFlags]'ContainerInherit, ObjectInherit'
    $propagate = [Security.AccessControl.PropagationFlags]::None
    $allow = [Security.AccessControl.AccessControlType]::Allow
    foreach ($sid in @($admins, $system)) {
        $acl.AddAccessRule([Security.AccessControl.FileSystemAccessRule]::new($sid, 'FullControl', $inherit, $propagate, $allow))
    }
    $acl.AddAccessRule([Security.AccessControl.FileSystemAccessRule]::new($network, 'ReadAndExecute', $inherit, $propagate, $allow))
    Set-Acl -LiteralPath $directory -AclObject $acl
    Assert-MakeProfilesEvidenceAcl -Path $directory -Directory
}
if (Test-Path -LiteralPath $file) { Assert-MakeProfilesEvidenceAcl -Path $file }
$record | ConvertTo-Json -Depth 8 | Set-Content -LiteralPath $file -Encoding UTF8
$fileAcl = [Security.AccessControl.FileSecurity]::new()
$admins = [Security.Principal.SecurityIdentifier]::new('S-1-5-32-544')
$system = [Security.Principal.SecurityIdentifier]::new('S-1-5-18')
$network = [Security.Principal.SecurityIdentifier]::new('S-1-5-20')
$fileAcl.SetOwner($admins)
$fileAcl.SetAccessRuleProtection($true, $false)
foreach ($sid in @($admins, $system)) {
    $fileAcl.AddAccessRule([Security.AccessControl.FileSystemAccessRule]::new($sid, 'FullControl', 'Allow'))
}
$fileAcl.AddAccessRule([Security.AccessControl.FileSystemAccessRule]::new($network, 'ReadAndExecute', 'Allow'))
Set-Acl -LiteralPath $file -AclObject $fileAcl
Assert-MakeProfilesEvidenceAcl -Path $file
Write-Output "Protected separation evidence created for $ReleaseCommit. Valid for 60 minutes."
