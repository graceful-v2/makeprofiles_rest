$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'MakeProfilesService.ps1')
$sha = 'bdee5fe98b63055e1682b99ed691cafe571d0577'
Assert-MySqlBackupSkipApproval -EventName 'workflow_dispatch' -Ref 'refs/heads/master' -ReleaseCommit $sha -ApprovedCommit $sha
$invalid = @(
    @{ EventName='push'; Ref='refs/heads/master'; ReleaseCommit=$sha; ApprovedCommit=$sha },
    @{ EventName='workflow_dispatch'; Ref='refs/heads/feature'; ReleaseCommit=$sha; ApprovedCommit=$sha },
    @{ EventName='workflow_dispatch'; Ref='refs/heads/master'; ReleaseCommit=$sha; ApprovedCommit=('a' * 40) },
    @{ EventName='workflow_dispatch'; Ref='refs/heads/master'; ReleaseCommit='invalid'; ApprovedCommit='invalid' },
    @{ EventName='workflow_dispatch'; Ref='refs/heads/master'; ReleaseCommit=$sha; ApprovedCommit=$sha; ApprovedRestoreException=$true }
)
foreach ($case in $invalid) {
    $rejected = $false
    try { Assert-MySqlBackupSkipApproval @case } catch { $rejected = $true }
    if (-not $rejected) { throw 'An invalid MySQL backup skip approval was accepted.' }
}
Write-Output 'MySQL backup skip approval guard tests passed.'
