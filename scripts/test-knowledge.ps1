param(
    [string]$BaseUrl = 'http://127.0.0.1:8088',
    [string]$DemoPassword = $env:DEMO_PASSWORD
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'http-test.ps1')
$admin = Login alpha admin
$beta = Login beta admin
$customer = Login alpha customer
$betaCustomer = Login beta customer
$agent = Login alpha agent
$tag = [guid]::NewGuid().ToString('N').Substring(0, 14)
$root = Join-Path ([System.IO.Path]::GetTempPath()) "helpflow-kb-$tag"
$null = New-Item -ItemType Directory -Path $root
$hello = "delivery$tag"
$secret = "supplier$tag"
$md = Join-Path $root "delivery-$tag.md"
$txt = Join-Path $root "supplier-$tag.txt"
$bad = Join-Path $root "invalid-$tag.pdf"
Set-Content -LiteralPath $md -Value @('# 物流处理', "$hello $hello 客服核对订单编号后登记发货进度。") -Encoding utf8NoBOM
Set-Content -LiteralPath $txt -Value "$secret $secret 供应商内部处理规范。" -Encoding utf8NoBOM
Set-Content -LiteralPath $bad -Value 'This is not a valid PDF.' -Encoding ascii

function Upload($FilePath, $Visibility, [long]$Replace = 0) {
    $path = '/api/knowledge/documents'
    if ($Replace) { $path += "/$Replace/versions" }
    $request = @{
        Method = 'POST'; Uri = "$BaseUrl$path"; TimeoutSec = 15
        Headers = @{ Authorization = "Bearer $($admin.token)" }
        Form = @{ file = Get-Item -LiteralPath $FilePath; visibility = $Visibility }
    }
    return (Invoke-RestMethod @request).data
}

function Wait-Document([long]$Id, $Expected, [int]$Revision = 1) {
    $deadline = [datetime]::UtcNow.AddSeconds(40)
    do {
        $detail = Invoke-Api GET "/api/knowledge/documents/$Id" $admin.token
        $document = $detail.document
        if ($document.status -eq $Expected -and $document.latestRevision -eq $Revision) { return $detail }
        if ($document.status -eq 'FAILED' -and $Expected -ne 'FAILED') {
            throw "Document $Id failed to index: $($document.errorMessage)"
        }
        Start-Sleep -Milliseconds 700
    } while ([datetime]::UtcNow -lt $deadline)
    throw "Document $Id did not reach $Expected; last status was $($document.status)."
}

$uploadedIds = [System.Collections.Generic.List[long]]::new()
try {
    $status = Invoke-Api GET '/api/ai/status' $admin.token
    if ($status.mode -ne 'MOCK') { throw 'This test expects the clearly labelled MOCK provider.' }
    Invoke-Api GET '/api/knowledge/documents' $agent.token -Expected 403
    $doc = Upload $md 'CUSTOMER'
    $uploadedIds.Add($doc.id)
    $staff = Upload $txt 'STAFF'
    $uploadedIds.Add($staff.id)
    $malformed = Upload $bad 'CUSTOMER'
    $uploadedIds.Add($malformed.id)
    $detail = Wait-Document $doc.id 'COMPLETED'
    $null = Wait-Document $staff.id 'COMPLETED'
    $null = Wait-Document $malformed.id 'FAILED'
    if ($detail.document.publishedRevision -ne 1 -or $detail.document.chunkCount -lt 1) {
        throw 'Upload did not publish a document version with indexed chunks.'
    }
    Invoke-Api GET "/api/knowledge/documents/$($doc.id)" $beta.token -Expected 404
    $guides = Invoke-Api GET '/api/help/documents' $customer.token
    if ($guides.items.id -notcontains $doc.id -or $guides.items.id -contains $staff.id -or
        $guides.items.id -contains $malformed.id) { throw 'Help center must list only published customer documents.' }
    $guide = Invoke-Api GET "/api/help/documents/$($doc.id)" $customer.token
    if ($guide.document.revision -ne 1 -or $guide.sections[0].location -ne '物流处理' -or
        $guide.sections[0].content -notmatch $hello) { throw 'Help center did not serve the published sections.' }
    Invoke-Api GET "/api/help/documents/$($doc.id)" $betaCustomer.token -Expected 404
    Invoke-Api GET "/api/help/documents/$($staff.id)" $customer.token -Expected 404
    Invoke-Api GET "/api/help/documents/$($malformed.id)" $customer.token -Expected 404
    Invoke-Api GET '/api/help/documents' $agent.token -Expected 403
    $guideMatches = Invoke-Api GET "/api/help/documents?q=$hello" $customer.token
    $byTitle = Invoke-Api GET "/api/help/documents?q=$([uri]::EscapeDataString($detail.document.name))" $customer.token
    $guideAcrossTenant = Invoke-Api GET "/api/help/documents?q=$hello" $betaCustomer.token
    $privateMatches = Invoke-Api GET "/api/help/documents?q=$secret" $customer.token
    if ($guideMatches.total -ne 1 -or $guideMatches.items[0].id -ne $doc.id -or
        $byTitle.total -ne 1 -or $byTitle.items[0].id -ne $doc.id -or
        $guideAcrossTenant.total -ne 0 -or $privateMatches.total -ne 0) {
        throw 'Help center keyword search did not respect published customer scope.'
    }

    $encoded = [uri]::EscapeDataString($hello)
    $searched = Invoke-Api GET "/api/knowledge/search?q=$encoded" $customer.token
    $source = $searched.sources | Where-Object documentId -eq $doc.id | Select-Object -First 1
    if (-not $source -or $source.score -le 0.02 -or $searched.rerankerEnabled) {
        throw 'Expected a hybrid hit in both retrieval lanes and no configured reranker.'
    }
    $acrossTenant = Invoke-Api GET "/api/knowledge/search?q=$encoded" $beta.token
    if ($acrossTenant.sources.documentId -contains $doc.id) { throw 'Knowledge retrieval crossed tenant boundaries.' }
    $encodedSecret = [uri]::EscapeDataString($secret)
    $hiddenForCustomer = Invoke-Api GET "/api/knowledge/search?q=$encodedSecret" $customer.token
    $allowedForStaff = Invoke-Api GET "/api/knowledge/search?q=$encodedSecret" $agent.token
    if ($hiddenForCustomer.sources.documentId -contains $staff.id -or $allowedForStaff.sources.documentId -notcontains $staff.id) {
        throw 'Staff-only knowledge visibility did not match the configured scope.'
    }
    $answer = Invoke-Api POST '/api/knowledge/answer' $customer.token @{ question = $hello }
    if ($answer.mode -ne 'MOCK' -or $null -ne $answer.promptTokens) { throw 'Unexpected MOCK answer metadata.' }
    if ($answer.sources[0].documentId -ne $doc.id) { throw 'Answer did not cite the uploaded document.' }
    if ($answer.sources[0].location -ne '物流处理') {
        throw "Expected the Markdown section in the citation, received '$($answer.sources[0].location)'."
    }
    if ($answer.sources[0].text -notmatch '客服核对订单编号') {
        throw 'The knowledge index did not preserve the Chinese source text.'
    }

    $reindex = Invoke-Api POST "/api/knowledge/documents/$($doc.id)/reindex" $admin.token -Expected 202
    if ($reindex.latestRevision -ne 2 -or $reindex.publishedRevision -ne 1) {
        throw 'The existing published version did not remain visible during reindex.'
    }
    $reindexed = Wait-Document $doc.id 'COMPLETED' 2
    if ($reindexed.document.publishedRevision -ne 2 -or @($reindexed.versions).Count -ne 2) {
        throw 'New index version was not published.'
    }
    $null = Upload $bad 'CUSTOMER' $doc.id
    $null = Wait-Document $doc.id 'FAILED' 3
    $lastPublished = Invoke-Api GET "/api/help/documents/$($doc.id)" $customer.token
    if ($lastPublished.document.revision -ne 2 -or $lastPublished.document.name -ne $detail.document.name -or
        $lastPublished.sections[0].content -notmatch $hello) {
        throw 'A failed replacement leaked unpublished content or hid the published revision.'
    }
    $unpublishedMatches = Invoke-Api GET "/api/help/documents?q=invalid-$tag.pdf" $customer.token
    if ($unpublishedMatches.total -ne 0) { throw 'Help center search leaked an unpublished document name.' }
    Invoke-Api POST "/api/knowledge/documents/$($malformed.id)/retry" $admin.token -Expected 202
    $null = Wait-Document $malformed.id 'FAILED'
    $replacement = Upload $md 'STAFF' $malformed.id
    if ($replacement.latestRevision -ne 2) { throw 'Replacement did not create a new version.' }
    $null = Wait-Document $malformed.id 'COMPLETED' 2

    Invoke-Api DELETE "/api/knowledge/documents/$($doc.id)" $admin.token -Expected 204
    $null = $uploadedIds.Remove($doc.id)
    Invoke-Api GET "/api/help/documents/$($doc.id)" $customer.token -Expected 404
    $deletedSearch = Invoke-Api GET "/api/knowledge/search?q=$encoded" $customer.token
    if ($deletedSearch.sources.documentId -contains $doc.id) { throw 'Deleted document remained searchable.' }
    Write-Host 'PASS: ingestion, hybrid search, citations, retries, published customer help, and knowledge isolation.'
} finally {
    foreach ($id in $uploadedIds) {
        Invoke-Api DELETE "/api/knowledge/documents/$id" $admin.token -Expected 204
    }
    foreach ($session in @($admin, $beta, $customer, $betaCustomer, $agent)) {
        Invoke-Api POST '/api/auth/logout' $session.token -Expected 204
    }
    Remove-Item -LiteralPath $md, $txt, $bad
    Remove-Item -LiteralPath $root
}
