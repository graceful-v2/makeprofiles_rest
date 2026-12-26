[CmdletBinding()]
param(
    [ValidateSet('Api','Worker','Payments','Ai')]
    [string] $Component = 'Worker',
    [switch] $RequirePersistent
)

$required = switch ($Component) {
    'Api' { 'DB_URL','DB_USER','DB_PASSWORD','JWT_KEY','UI_ORIGIN','GOOGLE_CLIENT_ID','GOOGLE_CLIENT_SECRET' }
    'Worker' { 'WORKER_AMQP_URL','PDF_STORE' }
    'Payments' { 'PAYMENTS_ENABLED','RAZORPAY_KEY','RAZORPAY_SECRET','RAZORPAY_WEBHOOK_SECRET' }
    'Ai' { 'CAREER_AI_KEY' }
}

$results = foreach ($suffix in $required) {
    $name = 'MAKEPROFILES_' + $suffix
    $scopes = @{}
    foreach ($scope in @('Process','User','Machine')) {
        $scopes[$scope] = -not [string]::IsNullOrWhiteSpace([Environment]::GetEnvironmentVariable($name,$scope))
    }
    [pscustomobject]@{ Name=$name; Process=$scopes.Process; User=$scopes.User; Machine=$scopes.Machine }
}
$results | Format-Table -AutoSize
if ($RequirePersistent -and ($results | Where-Object {-not $_.User -and -not $_.Machine})) {
    throw 'One or more required variables are absent from both persisted Windows scopes. Service-specific injection is checked separately.'
}
