param([string]$BaseUrl = 'http://127.0.0.1:8088')

$ErrorActionPreference = 'Stop'
$previousUrl = $env:HELPFLOW_TEST_URL
Push-Location (Join-Path $PSScriptRoot '..')
try {
    ./scripts/test-auth.ps1 -BaseUrl $BaseUrl
    ./scripts/test-tickets.ps1 -BaseUrl $BaseUrl -VerifySlaReminder
    ./scripts/test-knowledge.ps1 -BaseUrl $BaseUrl
    ./scripts/test-agent.ps1 -BaseUrl $BaseUrl
    ./scripts/test-approval.ps1 -BaseUrl $BaseUrl
    ./scripts/test-conversation.ps1 -BaseUrl $BaseUrl
    ./scripts/test-engineering.ps1 -BaseUrl $BaseUrl
    ./scripts/test-model-settings.ps1 -BaseUrl $BaseUrl
    $env:HELPFLOW_TEST_URL = $BaseUrl
    npm --prefix frontend run test:e2e
    if ($LASTEXITCODE) { exit $LASTEXITCODE }
} finally {
    $env:HELPFLOW_TEST_URL = $previousUrl
    Pop-Location
}
