param(
    [string]$BaseUrl = 'http://127.0.0.1:8088',
    [string]$DemoPassword = $env:DEMO_PASSWORD
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'http-test.ps1')
$customer = Login alpha customer
$reviewer = Login alpha agent
$betaReviewer = Login beta agent

function Count-Simulation([long]$Id) {
    $sql = "SELECT COUNT(*) FROM order_action_simulation WHERE approval_id = $Id"
    $output = docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysql -N -B -u "$MYSQL_USER" "$MYSQL_DATABASE" -e "$1"' sh $sql
    if ($LASTEXITCODE -ne 0) { throw 'Cannot verify the local simulated order ledger.' }
    return [int]$output
}

try {
    $ticket = Invoke-Api POST '/api/tickets' $customer.token @{
        subject = 'Approval smoke test'; description = 'Check a delayed delivery'; priority = 'P3'
    } -Expected 201 -IdempotencyKey ([guid]::NewGuid().ToString())
    $ticketPath = "/api/tickets/$($ticket.id)"
    $approvalPath = "/api/approvals/tickets/$($ticket.id)"
    $null = Invoke-Api POST "$ticketPath/assign" $reviewer.token @{}
    $null = Invoke-Api POST "$ticketPath/status" $reviewer.token @{ status = 'IN_PROGRESS' }
    $takenOver = Invoke-Api PUT "$ticketPath/takeover" $reviewer.token @{ enabled = $true }
    if ($takenOver.takenOverBy -ne $reviewer.user.id) { throw 'Human takeover was not stored.' }

    $noticeAttempt = Invoke-Api POST '/api/agent/runs' $reviewer.token @{
        question = "通知工单 #$($ticket.id) 的客户"; allowStaffActions = $true
    }
    $noticeTrace = $noticeAttempt.tools | Where-Object tool -eq 'notifyUser'
    if ($noticeTrace.status -ne 'REJECTED') { throw 'Agent notification bypassed human takeover.' }
    $proposal = @{
        question = "订单 10086 延迟发货，工单 #$($ticket.id) 申请赔偿 200 分。"; allowApprovalRequest = $true
    }
    $blocked = Invoke-Api POST '/api/agent/runs' $customer.token $proposal
    $blockedTool = $blocked.tools | Where-Object tool -eq 'proposeAction'
    if ($blockedTool.status -ne 'REJECTED' -or (Invoke-Api GET $approvalPath $customer.token)) {
        throw 'The assistant modified a ticket under human takeover.'
    }
    $null = Invoke-Api PUT "$ticketPath/takeover" $reviewer.token @{ enabled = $false }

    $proposed = Invoke-Api POST '/api/agent/runs' $customer.token $proposal
    if (($proposed.tools | Where-Object tool -eq 'proposeAction').status -ne 'SUCCESS') { throw 'Proposal failed.' }
    $pending = @(Invoke-Api GET $approvalPath $customer.token)[0]
    if ($pending.state -ne 'PENDING' -or $pending.executedAt -or (Count-Simulation $pending.id) -ne 0) {
        throw 'A high-risk action executed before approval.'
    }
    $path = "/api/approvals/$($pending.id)"
    Invoke-Api POST "$path/review" $customer.token @{ approved = $true; opinion = 'Unauthorized' } -Expected 403
    Invoke-Api POST "$path/review" $betaReviewer.token @{ approved = $true; opinion = 'Wrong tenant' } -Expected 404
    $rejected = Invoke-Api POST "$path/review" $reviewer.token @{ approved = $false; opinion = 'Insufficient evidence' }
    if ($rejected.state -ne 'REJECTED' -or (Count-Simulation $pending.id) -ne 0) { throw 'Rejected operation executed.' }

    $next = Invoke-Api POST $approvalPath $customer.token @{
        action = 'COMPENSATION'; orderNumber = '10086'; amountCents = 200; reason = 'Verified delay'
    } -Expected 201
    $queue = Invoke-Api GET '/api/approvals?state=PENDING' $reviewer.token
    if ($queue.items.id -notcontains $next.id) { throw 'New approval is missing from the pending queue.' }
    $nextPath = "/api/approvals/$($next.id)"
    $approved = Invoke-Api POST "$nextPath/review" $reviewer.token @{ approved = $true; opinion = 'Delays confirmed' }
    if ($approved.state -ne 'APPROVED' -or -not $approved.executedAt -or (Count-Simulation $approved.id) -ne 1) {
        throw 'Approved action did not produce exactly one simulated execution.'
    }
    Invoke-Api POST "$nextPath/review" $reviewer.token @{ approved = $true; opinion = 'Retry' } -Expected 409
    $detail = Invoke-Api GET $ticketPath $customer.token
    if ($detail.ticket.status -ne 'IN_PROGRESS' -or $detail.operations.operation -notcontains 'APPROVAL') {
        throw 'Ticket did not resume with an approval audit record.'
    }
    $null = Invoke-Api POST "$ticketPath/status" $reviewer.token @{ status = 'RESOLVED' }
    $null = Invoke-Api POST "$ticketPath/status" $reviewer.token @{ status = 'CLOSED' }
    Invoke-Api DELETE $ticketPath $reviewer.token -Expected 204
    Write-Host 'PASS: human takeover, approval ownership, reject, execute once after approval, and ticket audit.'
} finally {
    foreach ($session in @($customer, $reviewer, $betaReviewer)) {
        Invoke-Api POST '/api/auth/logout' $session.token -Expected 204
    }
}
