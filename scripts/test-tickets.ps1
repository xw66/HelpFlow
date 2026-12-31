param(
    [string]$BaseUrl = 'http://127.0.0.1:8088',
    [string]$DemoPassword = $env:DEMO_PASSWORD,
    [switch]$VerifySlaReminder
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'http-test.ps1')

$admin = Login alpha admin
$customer = Login alpha customer
$agent = Login alpha agent
$otherAgent = Login beta agent
$otherCustomer = Login beta customer
$orders = Invoke-Api GET '/api/orders' $customer.token
Invoke-Api GET '/api/orders' -Expected 401
$betaOrders = Invoke-Api GET '/api/orders' $otherCustomer.token
if (($orders.items | Where-Object orderNumber -eq '10087').logisticsStatus -ne 'IN_TRANSIT' -or
    ($orders.items | Where-Object orderNumber -eq '10088').status -ne 'DELIVERED' -or
    $orders.items.orderNumber -contains '20087' -or $betaOrders.items.orderNumber -contains '10087') {
    throw 'Order scope or demonstration logistics did not match.'
}
Invoke-Api GET "/api/orders?customerUserId=$($otherCustomer.user.id)" $customer.token -Expected 403
Invoke-Api GET "/api/orders?customerUserId=$($otherCustomer.user.id)" $agent.token -Expected 404
$staffOrders = Invoke-Api GET "/api/orders?customerUserId=$($customer.user.id)&q=10087" $agent.token
if ($staffOrders.total -ne 1 -or $staffOrders.items[0].orderNumber -ne '10087') { throw 'Staff cannot find the selected customer order.' }
$customerOptions = @(Invoke-Api GET "/api/tickets/customers?q=not-a-customer&includeUserId=$($customer.user.id)" $agent.token)
$foreignOptions = @(Invoke-Api GET "/api/tickets/customers?q=not-a-customer&includeUserId=$($otherCustomer.user.id)" $agent.token)
if ($customerOptions.Count -ne 1 -or $customerOptions[0].userId -ne $customer.user.id -or $foreignOptions.Count -ne 0) {
    throw 'Prefilled customer selection did not respect tenant scope.'
}
Invoke-Api GET "/api/tickets/customers?includeUserId=$($customer.user.id)" $customer.token -Expected 403

function Invoke-WithFile($Path, $Token, $Payload, $Name, [byte[]]$Bytes, [int]$Expected, $Key = '') {
    $client = [System.Net.Http.HttpClient]::new()
    $client.Timeout = [timespan]::FromSeconds(15)
    $message = [System.Net.Http.HttpRequestMessage]::new([System.Net.Http.HttpMethod]::Post, "$BaseUrl$Path")
    try {
        $message.Headers.Authorization = [System.Net.Http.Headers.AuthenticationHeaderValue]::new('Bearer', $Token)
        if ($Key) { $message.Headers.Add('Idempotency-Key', $Key) }
        $message.Content = [System.Net.Http.MultipartFormDataContent]::new()
        $json = [System.Net.Http.StringContent]::new(($Payload | ConvertTo-Json -Compress), [Text.Encoding]::UTF8, 'application/json')
        $message.Content.Add($json, 'request')
        $message.Content.Add([System.Net.Http.ByteArrayContent]::new($Bytes), 'files', $Name)
        $response = $client.SendAsync($message).GetAwaiter().GetResult()
        try {
            if ([int]$response.StatusCode -ne $Expected) { throw "$Path expected $Expected, got $([int]$response.StatusCode)." }
            $body = $response.Content.ReadAsStringAsync().GetAwaiter().GetResult()
            if ($body) { return ($body | ConvertFrom-Json).data }
        } finally { $response.Dispose() }
    } finally {
        $message.Dispose()
        $client.Dispose()
    }
}

$key = [guid]::NewGuid().ToString()
$payload = @{ subject = "Smoke ticket $key"; description = 'Shipment is late'; priority = 'P1'; orderNumber = '10087' }
$foreign = $payload.Clone()
$foreign.orderNumber = '20087'
Invoke-Api POST '/api/tickets' $customer.token $foreign -Expected 404 -IdempotencyKey $key
$png = [Convert]::FromBase64String('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+r9xkAAAAASUVORK5CYII=')
Invoke-WithFile '/api/tickets' $customer.token $payload 'fake.png' ([Text.Encoding]::UTF8.GetBytes('invalid png')) 400 $key
Invoke-WithFile '/api/tickets' $customer.token $payload 'large.png' ([byte[]]::new(2097153)) 400 $key
$ticket = Invoke-WithFile '/api/tickets' $customer.token $payload 'evidence.png' $png 201 $key
$path = "/api/tickets/$($ticket.id)"
$replay = Invoke-WithFile '/api/tickets' $customer.token $payload 'evidence.png' $png 201 $key
if ($ticket.id -ne $replay.id -or $ticket.status -ne 'NEW' -or $ticket.priority -ne 'P3' -or $ticket.orderNumber -ne '10087') {
    throw 'Customer ticket or idempotent replay returned an unexpected result.'
}
$sla = ([datetimeoffset]$ticket.slaDueAt) - ([datetimeoffset]$ticket.createdAt)
if ($sla.TotalHours -ne 24) { throw 'Incorrect SLA for P3.' }

Invoke-Api POST '/api/tickets' $customer.token @{
    subject = 'Different ticket'; description = 'New request'; priority = 'P3'
} -Expected 409 -IdempotencyKey $key
Invoke-Api GET $path $otherAgent.token -Expected 404
Invoke-Api POST "$path/comments" $otherAgent.token @{ content = 'Cross tenant' } -Expected 404
Invoke-Api POST "$path/assign" $customer.token @{} -Expected 403
Invoke-Api POST "$path/status" $agent.token @{ status = 'CLOSED' } -Expected 409
Invoke-Api POST "$path/status" $customer.token @{ status = 'CLOSED' } -Expected 409
Invoke-Api POST "$path/rating" $customer.token @{ stars = 5; feedback = '' } -Expected 409
$initial = Invoke-Api GET $path $customer.token
if ($initial.attachments.Count -ne 1 -or $initial.attachments[0].mediaType -ne 'image/png') {
    throw 'The ticket must have exactly one image after idempotent replays.'
}
$file = "$path/attachments/$($initial.attachments[0].id)"
Invoke-Api GET $file $otherCustomer.token -Expected 404
Invoke-WithFile "$path/comments" $otherCustomer.token @{ content = '' } 'cross-tenant.png' $png 404
$download = Invoke-WebRequest -Uri "$BaseUrl$file" -Headers @{ Authorization = "Bearer $($customer.token)" }
if (([Convert]::ToBase64String($download.RawContentStream.ToArray())) -cne ([Convert]::ToBase64String($png)) -or
    $download.Headers['Content-Disposition'] -notmatch 'attachment') { throw 'Attachment payload or browser download headers were incorrect.' }

$privateName = 'owner-' + $key.Substring(0, 8)
$privatePassword = [guid]::NewGuid().ToString('N')
$nextCustomer = Invoke-Api POST '/api/admin/users' $admin.token @{
    username = $privateName; displayName = 'Ownership check'; role = 'CUSTOMER'; password = $privatePassword
} -Expected 201
$privateSession = Login alpha $privateName $privatePassword
try {
    Invoke-Api GET $path $privateSession.token -Expected 404
    Invoke-Api GET $file $privateSession.token -Expected 404
    Invoke-WithFile "$path/comments" $privateSession.token @{ content = '' } 'different-owner.png' $png 404
    Invoke-Api GET "$path/collaboration" $privateSession.token -Expected 404
    Invoke-Api POST "$path/status" $privateSession.token @{ status = 'CLOSED' } -Expected 404
    Invoke-Api POST "$path/rating" $privateSession.token @{ stars = 5; feedback = '' } -Expected 404
    Invoke-Api GET "/api/orders?customerUserId=$($customer.user.id)" $privateSession.token -Expected 403
    if ((Invoke-Api GET '/api/orders' $privateSession.token).total -ne 0) { throw 'Another customer can browse these orders.' }
    $visibleToOtherOwner = Invoke-Api GET '/api/tickets' $privateSession.token
    if ($visibleToOtherOwner.total -ne 0) { throw 'Customer listing crossed ownership boundaries.' }
} finally {
    Invoke-Api POST '/api/auth/logout' $privateSession.token -Expected 204
    $null = Invoke-Api PUT "/api/admin/users/$($nextCustomer.id)" $admin.token @{
        displayName = 'Ownership check'; role = 'CUSTOMER'; active = $false
    }
}

$res = Invoke-Api PUT $path $customer.token @{
    subject = $payload.subject; description = 'Shipment is three days late'; priority = 'P1'
}
if ($res.description -ne 'Shipment is three days late' -or $res.priority -ne 'P3') { throw 'Customer edit failed.' }

Invoke-Api POST "$path/assign" $agent.token @{ assigneeId = $otherAgent.user.id } -Expected 409
$assigned = Invoke-Api POST "$path/assign" $agent.token @{}
if ($assigned.status -ne 'ASSIGNED' -or $assigned.assigneeId -ne $agent.user.id) { throw 'Automatic assignment failed.' }
$notice = Wait-Notice $agent.token $ticket.id 'ASSIGNMENT'
Invoke-Api POST "/api/notifications/$($notice.id)/read" $customer.token -Expected 204
if (-not (@(Invoke-Api GET '/api/notifications' $agent.token | Where-Object id -eq $notice.id))) {
    throw 'Another account was able to alter the assignee inbox.'
}

$readerName = 'reader-' + $key.Substring(0, 8)
$readerPassword = [guid]::NewGuid().ToString('N')
$readerAccount = Invoke-Api POST '/api/admin/users' $admin.token @{
    username = $readerName; displayName = 'Notification scope check'; role = 'AGENT'; password = $readerPassword
} -Expected 201
$reader = Login alpha $readerName $readerPassword
try {
    $readerTicket = Invoke-Api POST '/api/tickets' $customer.token $payload -Expected 201 -IdempotencyKey ([guid]::NewGuid())
    $betaTicket = Invoke-Api POST '/api/tickets' $otherCustomer.token @{
        subject = 'Cross-tenant notice scope'; description = 'Verify unread inbox boundaries'; priority = 'P3'
    } -Expected 201 -IdempotencyKey ([guid]::NewGuid())
    $null = Invoke-Api POST "/api/tickets/$($readerTicket.id)/assign" $agent.token @{ assigneeId = $readerAccount.id }
    $null = Invoke-Api POST "/api/tickets/$($betaTicket.id)/assign" $otherAgent.token @{ assigneeId = $otherAgent.user.id }
    $betaNotice = Wait-Notice $otherAgent.token $betaTicket.id 'ASSIGNMENT'
    $null = Wait-Notice $reader.token $readerTicket.id 'ASSIGNMENT'
    Invoke-Api POST '/api/notifications/read-all' -Expected 401
    Invoke-Api POST '/api/notifications/read-all' $reader.token -Expected 204
    Invoke-Api POST '/api/notifications/read-all' $reader.token -Expected 204
    if ((Invoke-Api GET '/api/notifications/unread-count' $reader.token) -ne 0 -or
        -not @(Invoke-Api GET '/api/notifications' $agent.token | Where-Object id -eq $notice.id).Count -or
        -not @(Invoke-Api GET '/api/notifications' $otherAgent.token | Where-Object id -eq $betaNotice.id).Count) {
        throw 'Marking all as read must affect only the current tenant and user.'
    }
    Invoke-Api POST "/api/notifications/$($notice.id)/read" $agent.token -Expected 204
    Invoke-Api POST "/api/notifications/$($betaNotice.id)/read" $otherAgent.token -Expected 204
    foreach ($pair in @(@($readerTicket, $agent), @($betaTicket, $otherAgent))) {
        foreach ($state in 'IN_PROGRESS', 'RESOLVED', 'CLOSED') {
            $null = Invoke-Api POST "/api/tickets/$($pair[0].id)/status" $pair[1].token @{ status = $state }
        }
    }
} finally {
    Invoke-Api POST '/api/auth/logout' $reader.token -Expected 204
    $null = Invoke-Api PUT "/api/admin/users/$($readerAccount.id)" $admin.token @{
        displayName = 'Notification scope check'; role = 'AGENT'; active = $false
    }
}

$null = Invoke-Api POST "$path/status" $agent.token @{ status = 'IN_PROGRESS' }
Invoke-Api POST "$path/status" $agent.token @{ status = 'PENDING_APPROVAL' } -Expected 409
$null = Invoke-Api POST "$path/status" $agent.token @{ status = 'WAITING_CUSTOMER' }
Invoke-Api POST "$path/comments" $customer.token @{ content = 'Tracking has not changed' } -Expected 201

if ($VerifySlaReminder) {
    $sql = "UPDATE ticket SET sla_due_at = CURRENT_TIMESTAMP(6) - INTERVAL 1 MINUTE WHERE id = $([long]$ticket.id);"
    docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysql -u "$MYSQL_USER" "$MYSQL_DATABASE" -e "$1"' sh $sql
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    $deadline = (Get-Date).AddSeconds(45)
    do {
        Start-Sleep -Seconds 2
        $reminders = @(Invoke-Api GET '/api/notifications' $agent.token |
            Where-Object { $_.ticketId -eq $ticket.id -and $_.kind -eq 'SLA_BREACH' })
    } until ($reminders.Count -gt 0 -or (Get-Date) -ge $deadline)
    if ($reminders.Count -ne 1) { throw 'Expected exactly one SLA reminder for the overdue ticket.' }
    $counts = Invoke-Api GET '/api/tickets/overview' $agent.token
    if ($counts.overdue -lt 1) { throw 'Overdue ticket was not included in the overview.' }
    Invoke-Api POST "/api/notifications/$($reminders[0].id)/read" $agent.token -Expected 204
}

$null = Invoke-Api POST "$path/status" $agent.token @{ status = 'IN_PROGRESS' }
$null = Invoke-Api PUT "$path/takeover" $agent.token @{ enabled = $true }
$beforeReply = Invoke-Api GET "$path/collaboration" $customer.token
Invoke-WithFile "$path/comments" $agent.token @{ content = 'Support response' } 'reply.png' $png 201
$afterReply = Invoke-Api GET "$path/collaboration" $customer.token
if (-not $afterReply.takeoverName -or $beforeReply.updatedAt -eq $afterReply.updatedAt) { throw 'Collaboration did not register reply activity.' }
$resolved = Invoke-Api POST "$path/status" $agent.token @{ status = 'RESOLVED' }
if ($null -eq $resolved.resolutionSeconds) { throw 'Completed ticket has no processing time.' }
$reopened = Invoke-Api POST "$path/status" $customer.token @{ status = 'IN_PROGRESS' }
if ($reopened.status -ne 'IN_PROGRESS' -or $reopened.resolvedAt) { throw 'Customer did not reopen the resolved ticket.' }
$null = Invoke-Api POST "$path/status" $agent.token @{ status = 'RESOLVED' }
$null = Invoke-Api POST "$path/status" $customer.token @{ status = 'CLOSED' }
Invoke-Api POST "$path/rating" $agent.token @{ stars = 4; feedback = '' } -Expected 403
Invoke-Api POST "$path/rating" $customer.token @{ stars = 6; feedback = '' } -Expected 400
$beforeRating = Invoke-Api GET '/api/analytics/overview?range=TODAY' $admin.token
$otherBefore = Invoke-Api GET '/api/analytics/overview?range=TODAY' $otherAgent.token
$rating = Invoke-Api POST "$path/rating" $customer.token @{ stars = 4; feedback = '物流问题已解决' } -Expected 201
Invoke-Api POST "$path/rating" $customer.token @{ stars = 5; feedback = '' } -Expected 409
$stats = Invoke-Api GET '/api/analytics/overview?range=TODAY' $admin.token
$otherAfter = Invoke-Api GET '/api/analytics/overview?range=TODAY' $otherAgent.token
$month = Invoke-Api GET '/api/analytics/overview?range=LAST_30_DAYS' $admin.token
if ($rating.stars -ne 4 -or $stats.satisfaction.responses -ne ($beforeRating.satisfaction.responses + 1) -or
    $otherBefore.satisfaction.responses -ne $otherAfter.satisfaction.responses -or
    $null -eq $stats.satisfaction.average -or $null -eq $stats.firstResponseSeconds -or $month.trend.Count -ne 30 -or
    ($stats.trend | Measure-Object -Property volume -Sum).Sum -ne $stats.tickets.total) {
    throw 'CSAT, response time, or period trend did not match persisted work.'
}
Invoke-Api DELETE $path $agent.token -Expected 204
$detail = Invoke-Api GET $path $customer.token
if (-not $detail.ticket.archivedAt -or $detail.comments.content -notcontains 'Tracking has not changed' -or
    $detail.operations[0].operation -ne 'ARCHIVED' -or $detail.operations.detail -notcontains '客户确认已解决' -or
    $detail.operations.detail -notcontains '客户反馈问题仍存在并重开' -or
    $detail.attachments.commentId -notcontains $detail.comments[0].id -or $detail.rating.feedback -ne '物流问题已解决') {
    throw 'Archived ticket, customer comment, or audit trail is missing.'
}
$regular = Invoke-Api GET "/api/tickets?q=$($ticket.id)" $agent.token
$archive = Invoke-Api GET "/api/tickets?archived=true&q=$($ticket.id)" $agent.token
if ($regular.items.id -contains $ticket.id -or $archive.items.id -notcontains $ticket.id) {
    throw 'Archive filtering did not respect the stored ticket state.'
}
foreach ($session in @($admin, $customer, $agent, $otherAgent, $otherCustomer)) {
    Invoke-Api POST '/api/auth/logout' $session.token -Expected 204
}
Write-Host 'PASS: ticket lifecycle, orders, attachment authorization, collaboration, CSAT, FRT, periods, SLA and audit.'
