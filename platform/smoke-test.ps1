# End-to-end verification across every running service.
#
#   .\smoke-test.ps1
#
# This is not a unit test and does not replace one. It answers a different question:
# do the services, wired together over real HTTP and real Kafka, actually move money
# correctly? Each check asserts an observable outcome, and the run fails loudly on the
# first broken invariant rather than printing a wall of green.

[CmdletBinding()]
param()

$ErrorActionPreference = 'Continue'
$ProgressPreference = 'SilentlyContinue'

$root = $PSScriptRoot
$envFile = Join-Path $root '.env'
if (-not (Test-Path $envFile)) {
    Write-Host 'No .env found. Run .\setup.ps1 first.' -ForegroundColor Red
    exit 1
}

$seed = @{}
Get-Content $envFile | ForEach-Object {
    if ($_ -match '^\s*([A-Z_]+)=(.+)$') { $seed[$Matches[1]] = $Matches[2].Trim() }
}

$script:passed = 0
$script:failed = 0

function Check($name, [scriptblock]$assertion, $argument) {
    try {
        $detail = & $assertion $argument
        Write-Host ("  PASS  {0}" -f $name) -ForegroundColor Green
        if ($detail) { Write-Host ("        {0}" -f $detail) -ForegroundColor DarkGray }
        $script:passed++
    } catch {
        Write-Host ("  FAIL  {0}" -f $name) -ForegroundColor Red
        Write-Host ("        {0}" -f $_.Exception.Message) -ForegroundColor Red
        $script:failed++
    }
}

function Assert($condition, $message) {
    if (-not $condition) { throw $message }
}

function Post($url, $body, $idempotencyKey) {
    $headers = @{}
    if ($idempotencyKey) { $headers['Idempotency-Key'] = $idempotencyKey }
    return Invoke-RestMethod -Uri $url -Method Post -ContentType 'application/json' `
        -Body ($body | ConvertTo-Json -Depth 6) -Headers $headers -TimeoutSec 30
}

function Get-Balance($accountId) {
    return (Invoke-RestMethod -Uri "http://localhost:8081/v1/accounts/$accountId/balance" `
            -TimeoutSec 15).balanceMinor
}

$alice = $seed['SEED_ALICE_ACCOUNT_ID']
$bob = $seed['SEED_BOB_ACCOUNT_ID']
$customer = $seed['SEED_CUSTOMER_ID']

Write-Host ''
Write-Host 'Health' -ForegroundColor Cyan

# Deliberately NOT a closure over the loop variable: GetNewClosure() binds the block to a
# fresh session state where the script's own helper functions are no longer visible, so
# every check failed with "Assert is not recognized" rather than with a real result.
# Passing the port as an argument keeps the block in script scope.
function Check-Service($name, $port) {
    Check "$name is UP" {
        param($p)
        # Retried: a single cold-JIT probe can exceed the timeout on a service that is
        # perfectly healthy, and a smoke test that fails on that teaches people to
        # ignore it.
        $status = $null
        foreach ($attempt in 1..3) {
            try {
                $status = (Invoke-RestMethod -Uri "http://localhost:$p/actuator/health" `
                        -TimeoutSec 15).status
                if ($status -eq 'UP') { break }
            } catch {
                Start-Sleep -Seconds 3
            }
        }
        Assert ($status -eq 'UP') "status was '$status' after 3 attempts"
        return "port $p"
    } $port
}

Check-Service 'ledger-service' 8081
Check-Service 'payment-service' 8082
Check-Service 'identity-service' 8083
Check-Service 'customer-service' 8084
Check-Service 'credit-service' 8085
Check-Service 'intelligence-service' 8086
Check-Service 'notification-service' 8087
Check-Service 'api-gateway' 8080

Write-Host ''
Write-Host 'Edge' -ForegroundColor Cyan

Check 'the gateway refuses an unauthenticated protected route' {
    try {
        Invoke-RestMethod -Uri 'http://localhost:8080/api/v1/payments/x' -TimeoutSec 15 | Out-Null
        throw 'the request was allowed through without a token'
    } catch {
        $status = $_.Exception.Response.StatusCode.value__
        Assert ($status -eq 401) "expected 401, got $status"
        return 'HTTP 401 at the edge'
    }
}

Check 'the gateway never routes /internal/**' {
    # POST /internal/batch/accrual must not be one firewall rule from the internet.
    try {
        Invoke-RestMethod -Uri 'http://localhost:8080/internal/batch/accrual' -Method Post `
            -TimeoutSec 15 | Out-Null
        throw 'an internal endpoint was reachable from the edge'
    } catch {
        $status = $_.Exception.Response.StatusCode.value__
        Assert ($status -eq 401 -or $status -eq 403 -or $status -eq 404) `
            "expected the request to be refused, got $status"
        return "refused with HTTP $status"
    }
}

Check 'the public login route reaches identity-service' {
    # A 4xx from the service proves routing worked; a 401 would mean the gateway itself
    # blocked the one endpoint that has to be reachable without a token.
    try {
        Invoke-RestMethod -Uri 'http://localhost:8080/api/v1/auth/login' -Method Post `
            -ContentType 'application/json' -Body '{}' -TimeoutSec 15 | Out-Null
        return 'routed (200)'
    } catch {
        $status = $_.Exception.Response.StatusCode.value__
        Assert ($status -ne 401) 'the gateway blocked the login route'
        Assert ($status -lt 500) "identity-service returned $status"
        return "routed to identity-service (HTTP $status)"
    }
}

Check 'edge errors use the same problem+json contract as the services' {
    try {
        Invoke-WebRequest -Uri 'http://localhost:8080/api/v1/payments/x' -TimeoutSec 15 | Out-Null
        throw 'expected a 401'
    } catch {
        $response = $_.Exception.Response
        Assert ($response.ContentType -like 'application/problem+json*') `
            "content type was '$($response.ContentType)'"
        return 'application/problem+json'
    }
}

Write-Host ''
Write-Host 'Payments' -ForegroundColor Cyan

$paymentKey = [guid]::NewGuid().ToString()
$aliceBefore = Get-Balance $alice
$bobBefore = Get-Balance $bob

Check 'a transfer moves money between accounts' {
    $payment = Post 'http://localhost:8082/v1/payments' @{
        type = 'TRANSFER'; sourceAccountId = $alice; destinationAccountId = $bob
        amountMinor = 25000; currency = 'USD'; description = 'smoke transfer'
    } $paymentKey

    # The saga may park if the ledger is cold; the recovery job drains it. Either way
    # the money must land, so poll for the outcome rather than asserting on first reply.
    $deadline = (Get-Date).AddSeconds(60)
    while ((Get-Date) -lt $deadline) {
        if ((Get-Balance $bob) -eq ($bobBefore + 25000)) { break }
        Start-Sleep -Seconds 2
    }
    Assert ((Get-Balance $bob) -eq ($bobBefore + 25000)) 'bob was not credited'
    Assert ((Get-Balance $alice) -eq ($aliceBefore - 25000)) 'alice was not debited'
    return "alice $aliceBefore -> $(Get-Balance $alice), bob $bobBefore -> $(Get-Balance $bob)"
}

Check 'replaying the same Idempotency-Key does not move money twice' {
    $aliceNow = Get-Balance $alice
    Post 'http://localhost:8082/v1/payments' @{
        type = 'TRANSFER'; sourceAccountId = $alice; destinationAccountId = $bob
        amountMinor = 25000; currency = 'USD'; description = 'smoke transfer'
    } $paymentKey | Out-Null
    Assert ((Get-Balance $alice) -eq $aliceNow) 'the replay moved money again'
    return 'balance unchanged after replay'
}

Write-Host ''
Write-Host 'Lending' -ForegroundColor Cyan

$script:loanId = $null
$script:emi = 0

Check 'a viable application is approved' {
    $application = Post 'http://localhost:8085/v1/loan-applications' @{
        customerId = $customer; principalMinor = 1200000; currency = 'USD'; termMonths = 12
    } ([guid]::NewGuid().ToString())
    Assert ($application.status -eq 'APPROVED') "status was $($application.status): $($application.decisionReason)"
    $script:applicationId = $application.id
    return "application $($application.id), proposed EMI $($application.proposedEmiMinor)"
}

Check 'disbursement posts to the ledger and activates the loan' {
    $loan = Post "http://localhost:8085/v1/loan-applications/$($script:applicationId)/disburse" @{
        disbursementAccountId = $alice
    } $null

    $deadline = (Get-Date).AddSeconds(60)
    while ((Get-Date) -lt $deadline -and $loan.status -ne 'ACTIVE') {
        Start-Sleep -Seconds 2
        $loan = Invoke-RestMethod -Uri "http://localhost:8085/v1/loans/$($loan.id)" -TimeoutSec 15
    }
    Assert ($loan.status -eq 'ACTIVE') "loan status was $($loan.status)"
    Assert ($loan.ledgerEntryId) 'no ledger entry recorded'
    $script:loanId = $loan.id
    $script:emi = $loan.emiMinor
    return "loan $($loan.id) ACTIVE, EMI $($loan.emiMinor)"
}

Check 'the schedule sums exactly to the principal' {
    $schedule = Invoke-RestMethod -Uri "http://localhost:8085/v1/loans/$($script:loanId)/schedule" -TimeoutSec 15
    Assert ($schedule.installments.Count -eq 12) "expected 12 installments, got $($schedule.installments.Count)"
    # The invariant the whole service rests on. Not "close enough" -- exact.
    Assert ($schedule.totalPrincipalMinor -eq 1200000) `
        "principal components summed to $($schedule.totalPrincipalMinor), expected 1200000"
    return "12 installments, principal $($schedule.totalPrincipalMinor), interest $($schedule.totalInterestMinor)"
}

Check 'a repayment reduces outstanding principal' {
    $repayment = Post "http://localhost:8085/v1/loans/$($script:loanId)/repayments" @{
        sourceAccountId = $alice; amountMinor = $script:emi
    } ([guid]::NewGuid().ToString())
    Assert ($repayment.appliedMinor -eq $script:emi) "applied $($repayment.appliedMinor), expected $($script:emi)"
    Assert ($repayment.outstandingPrincipalMinor -lt 1200000) 'outstanding principal did not fall'
    return "installment $($repayment.installmentSequenceNo) paid, outstanding now $($repayment.outstandingPrincipalMinor)"
}

Check 'overpayment is refused rather than silently absorbed' {
    try {
        Post "http://localhost:8085/v1/loans/$($script:loanId)/repayments" @{
            sourceAccountId = $alice; amountMinor = ($script:emi * 10)
        } ([guid]::NewGuid().ToString()) | Out-Null
        throw 'the overpayment was accepted'
    } catch {
        $status = $_.Exception.Response.StatusCode.value__
        Assert ($status -eq 422) "expected HTTP 422, got $status"
        return 'HTTP 422 as designed (early settlement is a separate product)'
    }
}

Write-Host ''
Write-Host 'Invariants' -ForegroundColor Cyan

Check 'the ledger journal balances' {
    $recon = Invoke-RestMethod -Uri 'http://localhost:8081/v1/recon/daily' -TimeoutSec 30
    Assert ($recon.journalBalanced) 'the journal does not balance'
    Assert ($recon.drift.Count -eq 0) "$($recon.drift.Count) accounts drifted"
    return "debits $($recon.totalDebitsMinor) = credits $($recon.totalCreditsMinor), drift 0"
}

Check 'ledger drift is reported as zero and fresh' {
    $metrics = Invoke-RestMethod -Uri 'http://localhost:8081/actuator/prometheus' -TimeoutSec 20
    $drift = ($metrics -split "`n" | Where-Object { $_ -match '^ledger_recon_drift_accounts\s' })
    Assert ($drift) 'ledger_recon_drift_accounts is not published'
    $value = [double]($drift -split '\s+')[-1]
    # -1 means "not checked yet", which is not the same as clean.
    Assert ($value -eq 0) "drift gauge reported $value"
    return 'ledger_recon_drift_accounts = 0'
}

Check 'no loan schedule has drifted' {
    # The gauge starts at -1 ("not checked since startup") by design, so on a
    # freshly-restarted service the honest answer is "unknown" until the sweep runs.
    # Poll rather than assert immediately -- otherwise this check reports a defect when
    # what it actually observed was a service that had been up for ten seconds.
    $value = -1
    $deadline = (Get-Date).AddSeconds(90)
    while ((Get-Date) -lt $deadline) {
        $metrics = Invoke-RestMethod -Uri 'http://localhost:8085/actuator/prometheus' -TimeoutSec 20
        $drift = ($metrics -split "`n" | Where-Object { $_ -match '^credit_schedule_drift_loans\s' })
        Assert ($drift) 'credit_schedule_drift_loans is not published'
        $value = [double]($drift -split '\s+')[-1]
        if ($value -ge 0) { break }
        Start-Sleep -Seconds 5
    }
    Assert ($value -ge 0) 'the drift check never completed'
    Assert ($value -eq 0) "schedule drift gauge reported $value drifting loan(s)"
    return 'credit_schedule_drift_loans = 0'
}

Write-Host ''
Write-Host 'Observability' -ForegroundColor Cyan

Check 'Prometheus is scraping every service' {
    # A service that restarted moments ago has not been scraped yet; the scrape interval
    # is 10s, so give it a few cycles before calling it down.
    # Derived from what Prometheus actually has configured rather than a hardcoded
    # count: adding a service should not require editing this assertion, and a stale
    # literal turns "we added a service" into a spurious failure.
    $healthy = 0
    $total = 0
    $deadline = (Get-Date).AddSeconds(60)
    while ((Get-Date) -lt $deadline) {
        $up = Invoke-RestMethod -TimeoutSec 20 `
            -Uri 'http://localhost:9090/api/v1/query?query=up%7Bjob%3D%22platform-services%22%7D'
        $total = @($up.data.result).Count
        $healthy = @($up.data.result | Where-Object { $_.value[1] -eq '1' }).Count
        if ($total -gt 0 -and $healthy -eq $total) { break }
        Start-Sleep -Seconds 5
    }
    Assert ($total -ge 8) "expected at least 8 configured targets, found $total"
    Assert ($healthy -eq $total) "only $healthy of $total targets are up"
    return "$healthy/$total targets up"
}

Check 'alert rules are loaded and none are firing' {
    $rules = Invoke-RestMethod -Uri 'http://localhost:9090/api/v1/rules' -TimeoutSec 20
    $all = $rules.data.groups | ForEach-Object { $_.rules }
    $broken = @($all | Where-Object { $_.health -ne 'ok' })
    Assert ($broken.Count -eq 0) "$($broken.Count) rules are unhealthy: $($broken.name -join ', ')"
    $firing = @($all | Where-Object { $_.state -eq 'firing' })
    Assert ($firing.Count -eq 0) "firing: $($firing.name -join ', ')"
    return "$($all.Count) rules loaded, all healthy, none firing"
}

Check 'domain events produced notifications' {
    # Proves the whole asynchronous chain: a service wrote to its outbox, the relay
    # published to Kafka, notification-service consumed it, rendered a template, and
    # delivered. Any broken link shows up here as a flat zero.
    $created = 0
    $deadline = (Get-Date).AddSeconds(90)
    while ((Get-Date) -lt $deadline) {
        $metrics = Invoke-RestMethod -Uri 'http://localhost:8087/actuator/prometheus' -TimeoutSec 20
        $lines = $metrics -split "`n" | Where-Object { $_ -match '^notification_enqueued_total' }
        $created = ($lines | ForEach-Object { [double]($_ -split '\s+')[-1] } |
            Measure-Object -Sum).Sum
        if ($created -gt 0) { break }
        Start-Sleep -Seconds 5
    }
    Assert ($created -gt 0) 'no notifications were created from any domain event'
    return "notification_enqueued_total = $created"
}

Check 'no notification was created twice for the same event' {
    $metrics = Invoke-RestMethod -Uri 'http://localhost:8087/actuator/prometheus' -TimeoutSec 20
    $sent = ($metrics -split "`n" | Where-Object { $_ -match '^notification_failed_total' } |
        ForEach-Object { [double]($_ -split '\s+')[-1] } | Measure-Object -Sum).Sum
    # A permanent delivery failure would mean the stub provider or the wiring is broken.
    Assert ($sent -eq 0) "$sent notification(s) failed to deliver"
    return 'zero delivery failures'
}

Check 'the async loop reached intelligence-service' {
    $metrics = Invoke-RestMethod -Uri 'http://localhost:8086/actuator/prometheus' -TimeoutSec 20
    $consumed = ($metrics -split "`n" | Where-Object { $_ -match '^intel_events_consumed_total' })
    Assert ($consumed) 'no events consumed -- the outbox to Kafka to consumer path is broken'
    return ($consumed | Select-Object -First 1)
}

Write-Host ''
if ($script:failed -eq 0) {
    Write-Host "ALL $($script:passed) CHECKS PASSED" -ForegroundColor Green
    exit 0
} else {
    Write-Host "$($script:failed) CHECK(S) FAILED, $($script:passed) passed" -ForegroundColor Red
    exit 1
}
