[CmdletBinding()]
param(
    [switch] $EnableAi,
    [switch] $EnableRazorpayTest
)

$ErrorActionPreference = 'Stop'
if ($EnableAi -and [string]::IsNullOrWhiteSpace($env:MAKEPROFILES_CAREER_AI_KEY)) {
    throw 'Set MAKEPROFILES_CAREER_AI_KEY in this shell first.'
}
if ($EnableRazorpayTest -and ($env:MAKEPROFILES_RAZORPAY_KEY -notlike 'rzp_test_*' -or
        [string]::IsNullOrWhiteSpace($env:MAKEPROFILES_RAZORPAY_SECRET))) {
    throw 'Set MAKEPROFILES_RAZORPAY_KEY to a Razorpay test key and set MAKEPROFILES_RAZORPAY_SECRET.'
}
$rest = Split-Path $PSScriptRoot
$ui = Join-Path (Split-Path $rest) 'makeprofiles_ui'
foreach ($required in @((Join-Path $rest 'target/profilev2rest-0.0.1-SNAPSHOT.war'),
        (Join-Path $ui 'dist/make-profile-isolated/index.html'),
        (Join-Path $rest 'workers/career-pdf/node_modules/playwright/package.json'))) {
    if (-not (Test-Path -LiteralPath $required)) { throw "Build or install the missing DEV artifact: $required" }
}
& (Join-Path $PSScriptRoot 'Test-CareerWorkers.ps1') -ManualDev -EnableAi:$EnableAi -EnableRazorpayTest:$EnableRazorpayTest
