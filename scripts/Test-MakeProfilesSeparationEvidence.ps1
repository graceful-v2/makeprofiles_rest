$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'MakeProfilesReleaseEvidence.ps1')
foreach ($name in @('MakeProfilesReleaseEvidence.ps1','New-MakeProfilesSeparationEvidence.ps1','Deploy-MakeProfilesRest.ps1')) {
    $tokens = $null
    $errors = $null
    $null = [Management.Automation.Language.Parser]::ParseFile((Join-Path $PSScriptRoot $name), [ref]$tokens, [ref]$errors)
    if ($errors.Count) { throw "PowerShell syntax errors in $name" }
}
$sha = 'fc936cda0412faaf480bf023a23743a7331d7942'
$live = 'C:\Apps\example\makeprofiles.war'
$hash = 'A' * 64
$now = [DateTimeOffset]::UtcNow
$services = @([pscustomobject]@{ Name='HurecomProd'; State='Stopped'; ProcessId=0; PathName='C:\nssm.exe' })
$processes = @()
$record = @{
    host='VMI3272481'; releaseCommit=$sha; createdUtc=$now.ToString('o')
    liveWar=$live; liveSha256=$hash
    services=@(@{ name='HurecomProd'; artifact='C:\Apps\hurecom\app.war'; runtimeFingerprint=(Get-HurecomRuntimeFingerprint $services[0] $processes) })
}
Assert-MakeProfilesSeparationRecord -Record $record -ReleaseCommit $sha -LiveWar $live -LiveHash $hash -Services $services -Processes $processes -Now $now
# The generator uses ordered dictionaries. Exercise their ordering before and after JSON serialization.
$multiServices = @(foreach ($name in @('HurecomAgentDev','HurecomDev','HurecomProd')) {
    [pscustomobject]@{ Name=$name; State='Stopped'; ProcessId=0; PathName="C:\\$name\\nssm.exe" }
})
$multiEntries = @(foreach ($service in @($multiServices | Sort-Object Name)) {
    [ordered]@{
        name=$service.Name
        artifact="C:\\Apps\\$($service.Name)\\app.war"
        runtimeFingerprint=(Get-HurecomRuntimeFingerprint $service $processes)
    }
})
$multiRecord = @{
    host='VMI3272481'; releaseCommit=$sha; createdUtc=$now.ToString('o')
    liveWar=$live; liveSha256=$hash; services=$multiEntries
}
Assert-MakeProfilesSeparationRecord -Record $multiRecord -ReleaseCommit $sha -LiveWar $live -LiveHash $hash -Services $multiServices -Processes $processes -Now $now
$jsonRecord = $multiRecord | ConvertTo-Json -Depth 8 | ConvertFrom-Json
Assert-MakeProfilesSeparationRecord -Record $jsonRecord -ReleaseCommit $sha -LiveWar $live -LiveHash $hash -Services $multiServices -Processes $processes -Now $now
$multiRecord.services[0].runtimeFingerprint = 'invalid'
$rejected = $false
try { Assert-MakeProfilesSeparationRecord -Record $multiRecord -ReleaseCommit $sha -LiveWar $live -LiveHash $hash -Services $multiServices -Processes $processes -Now $now } catch { $rejected = $true }
if (-not $rejected) { throw 'Changed service fingerprint was accepted.' }
$cases = @(
    @{ ReleaseCommit=('b' * 40); LiveWar=$live; LiveHash=$hash; Services=$services; Processes=$processes; Now=$now },
    @{ ReleaseCommit=$sha; LiveWar='C:\other.war'; LiveHash=$hash; Services=$services; Processes=$processes; Now=$now },
    @{ ReleaseCommit=$sha; LiveWar=$live; LiveHash=('B' * 64); Services=$services; Processes=$processes; Now=$now },
    @{ ReleaseCommit=$sha; LiveWar=$live; LiveHash=$hash; Services=$services; Processes=$processes; Now=$now.AddMinutes(61) },
    @{ ReleaseCommit=$sha; LiveWar=$live; LiveHash=$hash; Services=@(); Processes=$processes; Now=$now }
)
foreach ($case in $cases) {
    $rejected = $false
    try { Assert-MakeProfilesSeparationRecord -Record $record @case } catch { $rejected = $true }
    if (-not $rejected) { throw 'Invalid separation evidence was accepted.' }
}
Write-Output 'Separation evidence guard tests passed.'
