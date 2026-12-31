param(
    [string]$BaseUrl = 'http://127.0.0.1:8088',
    [string]$DemoPassword = $env:DEMO_PASSWORD
)
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'http-test.ps1')
$admin = Login alpha admin
$customer = Login alpha customer
$agent = Login alpha agent

function Ask-Assistant([long]$ChatId, $Payload) {
    $request = @{
        Method = 'POST'; Uri = "$BaseUrl/api/conversations/$ChatId/stream"; TimeoutSec = 35; UseBasicParsing = $true
        Headers = @{ Authorization = "Bearer $($customer.token)"; Accept = 'text/event-stream' }
        ContentType = 'application/json'
        Body = [System.Text.Encoding]::UTF8.GetBytes(($Payload | ConvertTo-Json -Compress))
    }
    $response = Invoke-WebRequest @request
    $contents = [System.Text.Encoding]::UTF8.GetString($response.RawContentStream.ToArray())
    foreach ($frame in ($contents -split '\r?\n\r?\n')) {
        if ($frame -match '(?m)^event:done\s*$') {
            $body = ($frame -split '\r?\n' | Where-Object { $_ -like 'data:*' } | ForEach-Object { $_.Substring(5) }) -join ''
            return ($body | ConvertFrom-Json)
        }
    }
    throw 'The Assistant did not complete and save its answer.'
}

try {
    $mode = Invoke-Api GET '/api/ai/status' $admin.token
    if ($mode.mode -ne 'MOCK') { throw 'This demonstration script expects MOCK mode.' }
    $file = Get-Item -LiteralPath (Join-Path $PSScriptRoot '../database/demo/shipping-sop.md')
    $query = @{
        Method = 'POST'; Uri = "$BaseUrl/api/knowledge/documents"; TimeoutSec = 15
        Headers = @{ Authorization = "Bearer $($admin.token)" }
        Form = @{ file = $file; visibility = 'CUSTOMER' }
    }
    $doc = (Invoke-RestMethod @query).data
    $deadline = [datetime]::UtcNow.AddSeconds(40)
    do {
        $status = Invoke-Api GET "/api/knowledge/documents/$($doc.id)" $admin.token
        if ($status.document.status -eq 'FAILED') { throw 'Demo SOP failed indexing.' }
        if ($status.document.status -eq 'COMPLETED') { break }
        Start-Sleep -Milliseconds 500
    } while ([datetime]::UtcNow -lt $deadline)
    if ($status.document.status -ne 'COMPLETED') { throw 'Demo SOP did not finish indexing.' }

    $chat = Invoke-Api POST '/api/conversations' $customer.token @{} -Expected 201
    $initial = Ask-Assistant $chat.id @{
        question = '订单 10086 三天还没发货，请核对订单发货与物流，帮我建工单。'; allowTicketCreation = $true
    }
    $ticket = $initial.message.createdTicketId
    if (-not $ticket -or $initial.tools.tool -notcontains 'queryLogistics' -or $initial.message.sources.documentId -notcontains $doc.id) {
        throw 'The first turn must yield order, logistics, SOP evidence, and a ticket.'
    }
    $ticketPath = "/api/tickets/$ticket"
    $null = Invoke-Api POST "$ticketPath/assign" $agent.token @{}
    $null = Invoke-Api POST "$ticketPath/status" $agent.token @{ status = 'IN_PROGRESS' }
    $requested = Ask-Assistant $chat.id @{
        question = "我的订单 10086 延迟发货，工单 #$ticket 申请赔偿 200 分。"; allowApprovalRequest = $true
    }
    if (($requested.tools | Where-Object tool -eq 'proposeAction').status -ne 'SUCCESS') { throw 'Approval request failed.' }
    $approval = @(Invoke-Api GET "/api/approvals/tickets/$ticket" $customer.token)[0]
    if ($approval.state -ne 'PENDING' -or $approval.executedAt) { throw 'Expected an unexecuted approval request.' }
    $approved = Invoke-Api POST "/api/approvals/$($approval.id)/review" $agent.token @{
        approved = $true; opinion = '已核对模拟业务数据与延迟情况。'
    }
    if ($approved.state -ne 'APPROVED' -or -not $approved.executedAt) { throw 'Simulated approval outcome missing.' }
    $null = Invoke-Api PUT "$ticketPath/takeover" $agent.token @{ enabled = $true }
    $draft = Invoke-Api POST "$ticketPath/reply-draft" $agent.token
    if (-not $draft.answer) { throw 'The agent reply draft is missing.' }
    Invoke-Api POST "$ticketPath/comments" $agent.token @{
        content = '已核实订单处于调拨状态，已完成模拟赔偿登记。客服会继续跟进。'
    } -Expected 201
    $null = Invoke-Api POST "$ticketPath/status" $agent.token @{ status = 'RESOLVED' }
    $null = Invoke-Api POST "$ticketPath/status" $agent.token @{ status = 'CLOSED' }
    $final = Invoke-Api GET $ticketPath $customer.token
    if ($final.ticket.status -ne 'CLOSED' -or $final.comments.Count -lt 1) { throw 'Customer cannot see the closed loop.' }
    Write-Host "PASS: conversation=$($chat.id), knowledge=$($doc.id), ticket=$ticket, approval=$($approval.id), status=CLOSED."
} finally {
    foreach ($session in @($admin, $customer, $agent)) {
        Invoke-Api POST '/api/auth/logout' $session.token -Expected 204
    }
}
