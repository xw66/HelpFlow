param(
    [string]$BaseUrl = 'http://127.0.0.1:8088',
    [string]$DemoPassword = $env:DEMO_PASSWORD
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'http-test.ps1')
$customer = Login alpha customer
$agent = Login alpha agent
$beta = Login beta customer
$prompt = '订单 10086 为什么没发货？查询退款规则和历史工单，帮我建工单。'
try {
    $readOnly = Invoke-Api POST '/api/agent/runs' $customer.token @{ question = $prompt }
    if ($readOnly.mode -ne 'MOCK' -or $null -ne $readOnly.createdTicketId -or $readOnly.tools.tool -contains 'createTicket') {
        throw 'A read-only run was able to create a ticket.'
    }
    $created = Invoke-Api POST '/api/agent/runs' $customer.token @{ question = $prompt; allowTicketCreation = $true }
    $expectedTools = @('queryOrder', 'queryLogistics', 'searchKnowledge', 'queryRefundPolicy', 'queryHistoryTicket', 'createTicket')
    if ($created.status -ne 'COMPLETED' -or ($created.tools.tool -join ',') -ne ($expectedTools -join ',') -or
        ($created.tools.status | Where-Object { $_ -ne 'SUCCESS' }) -or $null -eq $created.createdTicketId) {
        throw 'Agent did not complete the expected scoped real business calls.'
    }
    if ($created.answer -notmatch '便携蓝牙音箱' -or $created.answer -notmatch '仓库调拨中') {
        throw 'Agent answer did not reflect the order and logistics data.'
    }
    $logged = @((Invoke-Api GET "/api/agent/runs/$($created.runId)/tools" $customer.token))
    if ($logged.Count -ne $expectedTools.Count -or $logged[0].arguments -match '10086') {
        throw 'Tool log did not preserve the execution trace with masked order numbers.'
    }
    $acrossTenant = @((Invoke-Api GET "/api/agent/runs/$($created.runId)/tools" $beta.token))
    if ($acrossTenant.Count -gt 0) { throw 'Another tenant can read the tool trace.' }

    $orderBeta = Invoke-Api POST '/api/agent/runs' $beta.token @{ question = '帮我查订单 10086 的物流。' }
    if ($orderBeta.answer -notmatch '桌面扩展坞' -or $orderBeta.answer -match '便携蓝牙音箱') {
        throw 'Order lookup did not respect the authenticated tenant.'
    }
    Invoke-Api POST '/api/agent/runs' $customer.token @{
        question = "分配工单 $($created.createdTicketId) 并通知客户"; allowStaffActions = $true
    } -Expected 403
    $handled = Invoke-Api POST '/api/agent/runs' $agent.token @{
        question = "分配工单 $($created.createdTicketId) 并通知客户"; allowStaffActions = $true
    }
    if ($handled.tools.tool -notcontains 'assignTicket' -or $handled.tools.tool -notcontains 'notifyUser' -or
        ($handled.tools.status | Where-Object { $_ -ne 'SUCCESS' })) {
        throw 'Staff Agent did not assign the request and notify its owner.'
    }
    $path = "/api/tickets/$($created.createdTicketId)"
    $detail = Invoke-Api GET $path $customer.token
    if ($detail.ticket.status -ne 'ASSIGNED') { throw 'Agent assignment did not change the actual ticket.' }
    $notice = Wait-Notice $customer.token $created.createdTicketId 'TICKET_UPDATE'
    Invoke-Api POST "/api/notifications/$($notice.id)/read" $customer.token -Expected 204
    $null = Invoke-Api POST "$path/status" $agent.token @{ status = 'IN_PROGRESS' }
    $null = Invoke-Api POST "$path/status" $agent.token @{ status = 'RESOLVED' }
    $null = Invoke-Api POST "$path/status" $agent.token @{ status = 'CLOSED' }
    Invoke-Api DELETE $path $agent.token -Expected 204
    Write-Host 'PASS: eight business tools, authorization, ownership, masking, notices, and ticket integration.'
} finally {
    foreach ($session in @($customer, $agent, $beta)) {
        Invoke-Api POST '/api/auth/logout' $session.token -Expected 204
    }
}
