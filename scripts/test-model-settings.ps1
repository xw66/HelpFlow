param(
    [string]$BaseUrl = 'http://127.0.0.1:8088',
    [string]$DemoPassword = $env:DEMO_PASSWORD
)
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'http-test.ps1')
$alpha = Login alpha admin
$beta = Login beta admin
$agent = Login alpha agent
$path = '/api/admin/model-settings'
$changed = $false
try {
    Invoke-Api GET $path -Expected 401
    Invoke-Api GET $path $agent.token -Expected 403
    $before = Invoke-Api GET $path $alpha.token
    if (-not $before.current.inherited) { throw 'Model settings test requires demo alpha with deployment defaults.' }
    $other = Invoke-Api GET $path $beta.token
    if ($before.presets.id -notcontains 'ALIYUN' -or $before.presets.id -notcontains 'CUSTOM') { throw 'Missing provider choices.' }
    $key = 'fixture-key-' + [guid]::NewGuid().ToString('N')
    $custom = @{ provider = 'CUSTOM'; baseUrl = 'https://models.example.com/api/v3'; chatModel = 'fixture-first'; apiKey = $key }
    $unsafe = $custom.Clone()
    $unsafe.baseUrl = 'https://127.0.0.1/v1'
    Invoke-Api POST "$path/models" $alpha.token $unsafe -Expected 400
    $saved = Invoke-Api PUT $path $alpha.token $custom
    $changed = $true
    $read = Invoke-Api GET $path $alpha.token
    if (-not $saved.current.hasApiKey -or ($read | ConvertTo-Json -Depth 6).Contains($key)) {
        throw 'Stored credential was missing or returned to the caller.'
    }
    if ((Invoke-Api GET '/api/ai/status' $agent.token).mode -ne 'OPENAI' -or
        (Invoke-Api GET '/api/ai/status' $beta.token).mode -ne $other.current.mode) {
        throw 'The override did not activate for alpha alone.'
    }
    $custom.Remove('apiKey')
    $custom.chatModel = 'fixture-second'
    $updated = Invoke-Api PUT $path $alpha.token $custom
    if ($updated.current.chatModel -ne 'fixture-second' -or -not $updated.current.hasApiKey) {
        throw 'Changing a model at the same endpoint did not retain its key.'
    }
    $custom.baseUrl = 'https://different.example.com/v1'
    Invoke-Api PUT $path $alpha.token $custom -Expected 400
    Invoke-Api POST "$path/models" $alpha.token $custom -Expected 400
    $null = Invoke-Api DELETE $path $alpha.token
    $changed = $false
    if ((Invoke-Api GET '/api/ai/status' $alpha.token).mode -ne $before.current.mode) {
        throw 'Reset did not restore deployment defaults.'
    }
    Write-Host 'PASS: model presets, tenant-scoped switching, credential protection, endpoint policy and restore.'
} finally {
    if ($changed) { $null = Invoke-Api DELETE $path $alpha.token }
    foreach ($session in @($alpha, $beta, $agent)) { Invoke-Api POST '/api/auth/logout' $session.token -Expected 204 }
}
