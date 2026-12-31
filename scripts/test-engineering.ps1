param(
    [string]$BaseUrl = 'http://127.0.0.1:8088',
    [string]$DemoPassword = $env:DEMO_PASSWORD
)
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'http-test.ps1')

function Query-DemoDb([string]$Sql) {
    $rows = docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysql -N -B -u "$MYSQL_USER" "$MYSQL_DATABASE" -e "$1"' sh $Sql
    if ($LASTEXITCODE -ne 0) { throw 'Could not inspect local demonstration data.' }
    return $rows
}

$agent = Login alpha agent
$customer = Login alpha customer
try {
    $ticket = Invoke-Api POST '/api/tickets' $customer.token @{
        subject = 'RocketMQ 验收'; description = '订单 10086 未发货。'; priority = 'P3'
    } -Expected 201 -IdempotencyKey ([guid]::NewGuid().ToString())
    $id = [long]$ticket.id
    $path = "/api/tickets/$id"
    $null = Invoke-Api POST "$path/assign" $agent.token @{}
    $notice = Wait-Notice $agent.token $id 'ASSIGNMENT'
    Invoke-Api GET "$path/advice" $customer.token -Expected 403
    $deadline = [datetime]::UtcNow.AddSeconds(20)
    do {
        $advice = Invoke-Api GET "$path/advice" $agent.token
        if ($advice) { break }
        Start-Sleep -Milliseconds 500
    } while ([datetime]::UtcNow -lt $deadline)
    if ($advice.status -ne 'COMPLETED' -or $advice.category -ne 'DELIVERY' -or
        ($advice.fields | ConvertFrom-Json).orderNumber -ne '10086') {
        throw 'RocketMQ did not generate the expected advisory workflow result.'
    }
    $eventId = [long](Query-DemoDb "SELECT id FROM outbox_event WHERE kind = 'NOTIFY' AND entity_id = $id AND published_at IS NOT NULL AND handled_at IS NOT NULL")
    if ($eventId -le 0) { throw 'Assigned notification did not go through the transactional outbox.' }
    $null = docker compose exec -T rocketmq-broker sh mqadmin sendMessage -n rocketmq-nameserver:9876 -t helpflow-events -p "$eventId"
    if ($LASTEXITCODE -ne 0) { throw 'Could not republish the test event through RocketMQ.' }
    Start-Sleep -Seconds 2
    $count = [int](Query-DemoDb "SELECT COUNT(*) FROM notification_record WHERE kind = 'ASSIGNMENT' AND ticket_id = $id")
    if ($count -ne 1) { throw 'A replayed event created duplicate notifications.' }
    Invoke-Api POST "/api/notifications/$($notice.id)/read" $agent.token -Expected 204
    $null = Invoke-Api POST "$path/status" $agent.token @{ status = 'IN_PROGRESS' }
    $null = Invoke-Api POST "$path/status" $agent.token @{ status = 'RESOLVED' }
    $null = Invoke-Api POST "$path/status" $agent.token @{ status = 'CLOSED' }
    Invoke-Api DELETE $path $agent.token -Expected 204
} finally {
    Invoke-Api POST '/api/auth/logout' $agent.token -Expected 204
    Invoke-Api POST '/api/auth/logout' $customer.token -Expected 204
}

$attempt = @{ tenantCode = 'alpha'; username = ('rate-' + [guid]::NewGuid().ToString('N').Substring(0, 12)); password = 'invalid-demo-password' }
for ($i = 1; $i -le 20; $i++) {
    Invoke-Api POST '/api/auth/login' -Body $attempt -Expected 401
}
Invoke-Api POST '/api/auth/login' -Body $attempt -Expected 429
$health = Invoke-WebRequest -UseBasicParsing "$BaseUrl/actuator/health"
if (-not $health.Headers['X-Request-Id']) { throw 'The response is missing a request identifier.' }
Write-Host 'PASS: real RocketMQ publishing, replay safety, ticket advice, API limits, and request IDs.'
