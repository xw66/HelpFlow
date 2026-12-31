param(
    [string]$BaseUrl = 'http://127.0.0.1:8088',
    [string]$DemoPassword = $env:DEMO_PASSWORD
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'http-test.ps1')

Invoke-Api GET '/api/auth/me' -Expected 401
Invoke-Api POST '/api/auth/login' -Body @{
    tenantCode = 'alpha'; username = 'admin'; password = [guid]::NewGuid().ToString('N')
} -Expected 401

$alpha = Login alpha admin
$beta = Login beta admin
$agent = Login alpha agent
$customer = Login alpha customer
$alphaMe = Invoke-Api GET '/api/auth/me' $alpha.token
$betaMe = Invoke-Api GET '/api/auth/me' $beta.token
if ($alphaMe.tenantCode -ne 'alpha' -or $betaMe.tenantCode -ne 'beta') { throw 'Incorrect tenant identity.' }

$alphaUsers = Invoke-Api GET '/api/admin/users' $alpha.token
$betaUsers = Invoke-Api GET '/api/admin/users' $beta.token
if ($alphaUsers.items.id -contains $betaMe.id -or $betaUsers.items.id -contains $alphaMe.id) {
    throw 'User listing crossed tenant boundaries.'
}
Invoke-Api GET '/api/admin/users' $agent.token -Expected 403
Invoke-Api GET '/api/admin/roles' $customer.token -Expected 403
Invoke-Api PUT "/api/admin/users/$($betaMe.id)" $alpha.token -Body @{
    displayName = 'Forbidden change'; role = 'TENANT_ADMIN'; active = $true
} -Expected 404
Invoke-Api PUT '/api/admin/roles/AGENT' $alpha.token -Body @{ permissions = @('USER_MANAGE') } -Expected 400

$name = 'check-' + [guid]::NewGuid().ToString('N').Substring(0, 12)
$password = [guid]::NewGuid().ToString('N')
$newUser = Invoke-Api POST '/api/admin/users' $alpha.token -Body @{
    username = $name; displayName = 'Auth check'; role = 'AGENT'; password = $password
} -Expected 201
$temporary = Login alpha $name $password
try {
    if ($temporary.user.id -ne $newUser.id -or $temporary.user.role -ne 'AGENT') { throw 'Incorrect created user.' }
    Invoke-Api PUT "/api/admin/users/$($newUser.id)" $alpha.token -Body @{
        displayName = 'Auth check'; role = 'AGENT'; active = $true; password = (' ' * 12)
    } -Expected 400
} finally {
    $null = Invoke-Api PUT "/api/admin/users/$($newUser.id)" $alpha.token -Body @{
        displayName = 'Auth check'; role = 'AGENT'; active = $false
    }
}
Invoke-Api GET '/api/auth/me' $temporary.token -Expected 401

foreach ($session in @($alpha, $beta, $agent, $customer)) {
    Invoke-Api POST '/api/auth/logout' $session.token -Expected 204
    Invoke-Api GET '/api/auth/me' $session.token -Expected 401
}
Write-Host 'PASS: tenant identity, isolation, grants, user lifecycle, JWT and revocation.'
