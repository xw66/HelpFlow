param(
    [string]$BaseUrl = 'http://127.0.0.1:8088',
    [string]$DemoPassword = $env:DEMO_PASSWORD
)
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'http-test.ps1')
$customer = Login alpha customer
$agent = Login alpha agent
$beta = Login beta customer

function Read-Turn([long]$Id, [string]$Question) {
    $request = @{
        Method = 'POST'; Uri = "$BaseUrl/api/conversations/$Id/stream"; TimeoutSec = 25; UseBasicParsing = $true
        Headers = @{ Authorization = "Bearer $($customer.token)"; Accept = 'text/event-stream' }
        ContentType = 'application/json'
        Body = [System.Text.Encoding]::UTF8.GetBytes((@{ question = $Question } | ConvertTo-Json -Compress))
    }
    $response = Invoke-WebRequest @request
    if (-not ($response.Headers['Content-Type'] -match 'text/event-stream')) { throw 'Expected an SSE stream.' }
    $text = [System.Text.Encoding]::UTF8.GetString($response.RawContentStream.ToArray())
    $packets = foreach ($packet in ($text -split '\r?\n\r?\n')) {
        if ($packet -match '(?m)^event:\s*([^\r\n]+)') {
            $event = $Matches[1]
            $json = ($packet -split '\r?\n' | Where-Object { $_ -like 'data:*' } | ForEach-Object { $_.Substring(5) }) -join ''
            @{ event = $event; data = $json | ConvertFrom-Json }
        }
    }
    return @($packets)
}

try {
    $start = Invoke-Api GET '/api/analytics/overview' $agent.token
    $chat = Invoke-Api POST '/api/conversations' $customer.token @{} -Expected 201
    $path = "/api/conversations/$($chat.id)"
    Invoke-Api GET "$path/messages" $agent.token -Expected 404
    Invoke-Api GET "$path/messages" $beta.token -Expected 404
    Invoke-Api GET '/api/analytics/overview' $customer.token -Expected 403
    $first = Read-Turn $chat.id '我的订单 10086 为什么还没有发货？'
    if ($first[0].event -ne 'accepted' -or $first[-1].event -ne 'done' -or
        $first.event -notcontains 'delta' -or $first.event -notcontains 'tool') {
        throw 'The SSE stream did not provide the required lifecycle events.'
    }
    $second = Read-Turn $chat.id '那我应该怎么办？'
    if ($second[-1].event -ne 'done' -or $second[-1].data.message.content -notmatch '10086' -or
        $second[-1].data.tools.tool -notcontains 'queryOrder') {
        throw 'Follow-up did not reuse the previous order context.'
    }
    $history = @(Invoke-Api GET "$path/messages" $customer.token)
    if ($history.Count -ne 4 -or $history[-1].id -ne $second[-1].data.message.id) {
        throw 'Persisted history did not match the final SSE message.'
    }
    $older = @(Invoke-Api GET "$path/messages?before=$($history[-1].id)" $customer.token)
    if ($older.Count -ne 3) { throw 'History cursor did not exclude the anchor message.' }
    Invoke-Api POST "$path/messages/$($history[-1].id)/feedback" $customer.token @{ resolved = $true } -Expected 204
    $end = Invoke-Api GET '/api/analytics/overview' $agent.token
    if ($end.ai.answers -lt ($start.ai.answers + 2) -or $end.ai.automaticResolutions -lt ($start.ai.automaticResolutions + 1)) {
        throw 'Operational statistics were not updated from persisted conversations and feedback.'
    }
    $handoff = (Read-Turn $chat.id '请为订单 10086 转人工处理')[-1].data.message
    if ($handoff.pendingAction.type -ne 'CREATE_TICKET' -or $handoff.pendingAction.state -ne 'PENDING' -or $handoff.createdTicketId) {
        throw 'A read-only conversation must propose a ticket without creating it.'
    }
    $body = @{ subject = '草稿租户与幂等验收'; description = '订单 10086 请求人工处理。'; priority = 'P3' }
    Invoke-Api POST '/api/tickets' $beta.token $body 404 $handoff.runId $handoff.id
    Invoke-Api POST '/api/tickets' $agent.token $body 404 $handoff.runId $handoff.id
    Invoke-Api POST '/api/tickets' $customer.token $body 400 ([guid]::NewGuid()) $handoff.id
    $ticket = Invoke-Api POST '/api/tickets' $customer.token $body 201 $handoff.runId $handoff.id
    $same = Invoke-Api POST '/api/tickets' $customer.token $body 201 $handoff.runId $handoff.id
    if ($same.id -ne $ticket.id) { throw 'Repeated draft confirmation created another ticket.' }
    $reused = Invoke-Api POST '/api/conversations' $customer.token @{ ticketId = $ticket.id } 201
    if ($reused.id -ne $chat.id) { throw 'Linked ticket did not reopen the existing conversation.' }
    Invoke-Api POST '/api/conversations' $beta.token @{ ticketId = $ticket.id } 404
    $work = Invoke-Api GET '/api/workspace' $customer.token
    $otherWork = Invoke-Api GET '/api/workspace' $beta.token
    if ($work.workItems.id -notcontains $ticket.id -or $otherWork.workItems.id -contains $ticket.id) {
        throw 'Workspace tickets are not scoped to the current customer.'
    }
    $discard = (Read-Turn $chat.id '再创建工单，请转人工')[-1].data.message
    Invoke-Api DELETE "$path/messages/$($discard.id)/action" $beta.token -Expected 404
    $discarded = Invoke-Api DELETE "$path/messages/$($discard.id)/action" $customer.token
    if ($discarded.pendingAction.state -ne 'CANCELLED') { throw 'Draft cancel was not persisted.' }
    Invoke-Api POST '/api/tickets' $customer.token $body 409 $discard.runId $discard.id

    $ticketPath = "/api/tickets/$($ticket.id)"
    $null = Invoke-Api POST "$ticketPath/assign" $agent.token @{}
    $null = Invoke-Api POST "$ticketPath/status" $agent.token @{ status = 'IN_PROGRESS' }
    $proposal = (Read-Turn $chat.id '为订单 10086 申请赔偿 12.34 元')[-1].data.message
    $approvalPath = "/api/approvals/tickets/$($ticket.id)"
    if ($proposal.pendingAction.type -ne 'PROPOSE_APPROVAL' -or $proposal.pendingAction.payload.amountCents -ne 1234 -or
        @(Invoke-Api GET $approvalPath $customer.token).Count -ne 0) {
        throw 'Draft approval affected the business or did not convert yuan accurately.'
    }
    $application = @{ action = 'COMPENSATION'; reason = '确认配送延迟'; orderNumber = '10086'; amountCents = 1245 }
    Invoke-Api POST $approvalPath $beta.token $application 404 -AssistantDraftId $proposal.id
    $null = Invoke-Api PUT "$ticketPath/takeover" $agent.token @{ enabled = $true }
    Invoke-Api POST $approvalPath $customer.token $application 409 -AssistantDraftId $proposal.id
    $blocked = (Read-Turn $chat.id '请创建工单转人工')[-1].data.message
    if ($blocked.pendingAction) { throw 'The assistant returned a write draft after human takeover.' }
    $null = Invoke-Api PUT "$ticketPath/takeover" $agent.token @{ enabled = $false }
    $approval = Invoke-Api POST $approvalPath $customer.token $application 201 -AssistantDraftId $proposal.id
    $repeated = Invoke-Api POST $approvalPath $customer.token $application 201 -AssistantDraftId $proposal.id
    if ($approval.state -ne 'PENDING' -or $approval.amountCents -ne 1245 -or $approval.executedAt -or
        $repeated.id -ne $approval.id -or @(Invoke-Api GET $approvalPath $customer.token).Count -ne 1) {
        throw 'Draft submission was not a single pending, unexecuted approval.'
    }
    $null = Invoke-Api POST "/api/approvals/$($approval.id)/review" $agent.token @{ approved = $false; opinion = '结束验收用审批' }
    $null = Invoke-Api POST "$ticketPath/status" $agent.token @{ status = 'RESOLVED' }
    $null = Invoke-Api POST "$ticketPath/status" $agent.token @{ status = 'CLOSED' }
    Invoke-Api DELETE $ticketPath $agent.token -Expected 204
    Invoke-Api DELETE $path $customer.token -Expected 204
    Invoke-Api GET "$path/messages" $customer.token -Expected 404
    Write-Host 'PASS: SSE, contextual history, feedback, persisted action drafts, ownership, idempotency, linked reuse, workspace isolation and takeover.'
} finally {
    foreach ($session in @($customer, $agent, $beta)) {
        Invoke-Api POST '/api/auth/logout' $session.token -Expected 204
    }
}
