param(
    [string]$Project = 'helpflow-verify',
    [int]$Port = 18088
)

$ErrorActionPreference = 'Stop'
$oldName = $env:COMPOSE_PROJECT_NAME
$oldPort = $env:HELPFLOW_PORT
$oldEval = $env:HELPFLOW_EVAL_URL
Push-Location (Join-Path $PSScriptRoot '..')
try {
    if ($Project -eq 'helpflow') { throw 'Choose an isolated Compose project name.' }
    if (-not (Test-Path -LiteralPath '.env')) { throw 'Run scripts/start.ps1 once to generate the local demo environment.' }
    $env:COMPOSE_PROJECT_NAME = $Project
    $env:HELPFLOW_PORT = "$Port"
    $env:HELPFLOW_EVAL_URL = "http://127.0.0.1:$Port"
    docker compose up --build --wait
    if ($LASTEXITCODE) { exit $LASTEXITCODE }
    ./scripts/test-all.ps1 -BaseUrl $env:HELPFLOW_EVAL_URL
    node evaluation/run.mjs
    if ($LASTEXITCODE) { exit $LASTEXITCODE }
} finally {
    $env:COMPOSE_PROJECT_NAME = $oldName
    $env:HELPFLOW_PORT = $oldPort
    $env:HELPFLOW_EVAL_URL = $oldEval
    Pop-Location
}
