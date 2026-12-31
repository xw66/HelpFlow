param(
    [string]$BaseUrl = 'http://127.0.0.1:8088',
    [string]$DemoPassword = $env:DEMO_PASSWORD
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'http-test.ps1')
$fixturePath = Join-Path $PSScriptRoot '../backend/src/main/resources/demo/support-history.json'
$histories = Get-Content -LiteralPath $fixturePath -Raw -Encoding UTF8 | ConvertFrom-Json
$detailIds = @{}
foreach ($history in $histories) {
    $customer = Login $history.tenant customer
    $agent = Login $history.tenant agent
    $admin = Login $history.tenant admin
    try {
        $numbers = $history.orders.number
        $orders = Invoke-Api GET '/api/orders' $customer.token
        $seededOrders = @($orders.items | Where-Object { $_.orderNumber -in $numbers })
        $cases = @($history.orders | Where-Object support)
        $tickets = Invoke-Api GET '/api/tickets?size=100' $agent.token
        $seededTickets = @($tickets.items | Where-Object { $_.orderNumber -in $numbers })
        if ($seededOrders.Count -ne $history.orders.Count -or $seededTickets.Count -ne $cases.Count) {
            throw "$($history.tenant) has missing or duplicate orders or tickets."
        }
        foreach ($order in $history.orders) {
            $row = $seededOrders | Where-Object orderNumber -eq $order.number
            if ($row.item -ne $order.item -or $row.status -ne $order.delivery -or -not $row.logisticsStatus) {
                throw "Order or logistics does not match $($order.number)."
            }
        }
        $states = $seededTickets.status | Sort-Object -Unique
        if ($states.Count -ne 7 -or $seededTickets.Count -le 20) { throw 'Ticket coverage is incomplete.' }
        $closed = $seededTickets | Where-Object orderNumber -eq $history.orders[0].number
        $detail = Invoke-Api GET "/api/tickets/$($closed.id)" $customer.token
        if ($detail.ticket.status -ne 'CLOSED' -or $detail.comments.Count -lt 1 -or
            $detail.rating.stars -ne $history.orders[0].support.rating.stars -or $detail.operations.Count -lt 4) {
            throw 'The customer cannot see the completed support history.'
        }
        $detailIds[$history.tenant] = $closed.id
        $queue = Invoke-Api GET '/api/approvals?actionable=true' $agent.token
        $pending = @($queue.items | Where-Object { $_.orderNumber -in $numbers })
        if ($pending.Count -ne 3 -or @($pending.action | Sort-Object -Unique).Count -ne 3 -or
            @($pending | Where-Object executedAt).Count) {
            throw 'Pending refund, cancellation and compensation must be actionable and unexecuted.'
        }
        $stats = Invoke-Api GET '/api/analytics/overview?range=LAST_30_DAYS' $agent.token
        if ($stats.tickets.total -lt $cases.Count -or $stats.satisfaction.responses -lt 1 -or
            $stats.firstResponseSeconds -le 0 -or @($stats.trend | Where-Object volume -gt 0).Count -lt 5) {
            throw 'Ticket history is missing from the analytics.'
        }

        $expectedPublic = @($history.guides | Where-Object visibility -eq 'CUSTOMER')
        $deadline = [datetime]::UtcNow.AddSeconds(60)
        do {
            $guides = Invoke-Api GET '/api/help/documents' $customer.token
            $public = @($guides.items | Where-Object { $_.name -in $history.guides.name })
            if ($public.Count -eq $expectedPublic.Count) { break }
            Start-Sleep -Milliseconds 500
        } while ([datetime]::UtcNow -lt $deadline)
        if ($public.Count -ne $expectedPublic.Count -or @(Compare-Object $expectedPublic.name $public.name).Count) {
            throw 'Customer guide visibility is incorrect.'
        }
        $guide = Invoke-Api GET "/api/help/documents/$($public[0].id)" $customer.token
        if ($guide.sections.Count -lt 1) { throw 'The published guide has no readable content.' }
        $otherTenant = $histories.tenant | Where-Object { $_ -ne $history.tenant }
        if ($detailIds.ContainsKey($otherTenant)) {
            Invoke-Api GET "/api/tickets/$($detailIds[$otherTenant])" $agent.token -Expected 404
        }
        $documents = Invoke-Api GET '/api/knowledge/documents?size=100' $admin.token
        if (@($documents.items | Where-Object { $_.name -in $history.guides.name }).Count -ne $history.guides.Count) {
            throw 'The tenant knowledge library is incomplete.'
        }
        Write-Host "$($history.tenant): $($seededOrders.Count) orders, $($seededTickets.Count) tickets, $($pending.Count) approvals, $($public.Count) public guides."
    } finally {
        foreach ($session in @($customer, $agent, $admin)) {
            Invoke-Api POST '/api/auth/logout' $session.token -Expected 204
        }
    }
}
