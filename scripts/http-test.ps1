if (-not $DemoPassword) {
    $envPath = Join-Path $PSScriptRoot '../.env'
    if (Test-Path -LiteralPath $envPath) {
        $config = Get-Content -LiteralPath $envPath | Where-Object { $_ -like 'DEMO_PASSWORD=*' } | Select-Object -First 1
        if ($config) { $DemoPassword = $config.Substring('DEMO_PASSWORD='.Length) }
    }
}
if (-not $DemoPassword) { throw 'Set DEMO_PASSWORD or start the demo with scripts/start.ps1.' }

function Invoke-Api($Method, $Path, $Token = '', $Body = $null, $Expected = 200, $IdempotencyKey = '', $AssistantDraftId = $null) {
    $params = @{
        Method = $Method
        Uri = "$BaseUrl$Path"
        TimeoutSec = 15
        UseBasicParsing = $true
        Headers = @{}
    }
    if ($Token) { $params.Headers.Authorization = "Bearer $Token" }
    if ($IdempotencyKey) { $params.Headers['Idempotency-Key'] = $IdempotencyKey }
    if ($AssistantDraftId) { $params.Headers['Assistant-Draft-Id'] = [string]$AssistantDraftId }
    if ($null -ne $Body) {
        $params.ContentType = 'application/json; charset=UTF-8'
        $params.Body = [System.Text.Encoding]::UTF8.GetBytes(($Body | ConvertTo-Json -Depth 8 -Compress))
    }
    try {
        $response = Invoke-WebRequest @params
    } catch {
        if (-not $_.Exception.Response) { throw }
        $actual = [int]$_.Exception.Response.StatusCode
        if ($actual -ne $Expected) { throw "$Method $Path expected HTTP $Expected, received $actual." }
        return
    }
    if ([int]$response.StatusCode -ne $Expected) {
        throw "$Method $Path expected HTTP $Expected, received $($response.StatusCode)."
    }
    if ($response.RawContentStream.Length) {
        $json = [System.Text.Encoding]::UTF8.GetString($response.RawContentStream.ToArray())
        return ($json | ConvertFrom-Json).data
    }
}

function Login($Tenant, $Username, $Password = $DemoPassword) {
    Invoke-Api POST '/api/auth/login' -Body @{ tenantCode = $Tenant; username = $Username; password = $Password }
}

function Wait-Notice($Token, [long]$Ticket, $Kind) {
    $deadline = [datetime]::UtcNow.AddSeconds(20)
    do {
        $notice = Invoke-Api GET '/api/notifications' $Token | Where-Object {
            $_.ticketId -eq $Ticket -and $_.kind -eq $Kind
        } | Select-Object -First 1
        if ($notice) { return $notice }
        Start-Sleep -Milliseconds 500
    } while ([datetime]::UtcNow -lt $deadline)
    throw "Notification type $Kind was not delivered to the expected inbox."
}
