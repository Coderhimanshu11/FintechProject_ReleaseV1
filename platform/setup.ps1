# One-command setup for the whole platform.
#
#   .\setup.ps1              # build, start, seed, verify
#   .\setup.ps1 -SkipBuild   # reuse existing jars and images
#   .\setup.ps1 -Down        # tear everything down
#
# Steps are ordered by dependency, not by convenience: the ledger has to exist and hold
# a funding account before credit-service can start, because credit is configured with
# that account's id. Ordering it any other way produces a service that boots fine and
# fails on its first real request.

[CmdletBinding()]
param(
    [switch]$SkipBuild,
    [switch]$Down
)

# Native commands write progress to stderr; treating that as fatal would abort on
# perfectly successful docker builds. Exit codes are checked explicitly instead.
$ErrorActionPreference = 'Continue'
$ProgressPreference = 'SilentlyContinue'

$root = $PSScriptRoot
$compose = Join-Path $root 'docker-compose.full.yml'
$envFile = Join-Path $root '.env'

function Step($message) {
    Write-Host ''
    Write-Host "==> $message" -ForegroundColor Cyan
}

function Fail($message) {
    Write-Host "FAILED: $message" -ForegroundColor Red
    exit 1
}

function Set-EnvValues([hashtable]$values) {
    $currentLines = @(Get-Content -LiteralPath $envFile)

    foreach ($name in $values.Keys) {
        $pattern = '^\s*' + [regex]::Escape([string]$name) + '\s*='
        $replacement = "{0}={1}" -f $name, [string]$values[$name]
        $nextLines = New-Object 'System.Collections.Generic.List[string]'
        $found = $false

        foreach ($line in $currentLines) {
            if ($line -match $pattern) {
                if (-not $found) {
                    $nextLines.Add($replacement)
                    $found = $true
                }
            }
            if ($line -notmatch $pattern) { $nextLines.Add($line) }
        }

        if (-not $found) { $nextLines.Add($replacement) }
        $currentLines = @($nextLines.ToArray())
    }

    $content = ($currentLines -join "`n").TrimEnd() + "`n"
    [System.IO.File]::WriteAllText($envFile, $content, (New-Object System.Text.UTF8Encoding($false)))
}

function Wait-Until($description, [scriptblock]$check, [int]$timeoutSeconds = 180) {
    $deadline = (Get-Date).AddSeconds($timeoutSeconds)
    while ((Get-Date) -lt $deadline) {
        try {
            if (& $check) {
                Write-Host "    $description : ready"
                return
            }
        } catch {
            # Not ready yet. A connection error during startup is expected, not news.
        }
        Start-Sleep -Seconds 3
    }
    Fail "$description did not become ready within $timeoutSeconds seconds"
}

# --- teardown -----------------------------------------------------------------------

if ($Down) {
    Step 'Tearing down'
    docker compose --env-file $envFile -f $compose down --remove-orphans --volumes
    # Preserve local credentials and generated account IDs.
    Write-Host 'Platform removed.' -ForegroundColor Green
    exit 0
}

# --- 0. prerequisites -----------------------------------------------------------------

Step 'Checking prerequisites'

docker info --format '{{.ServerVersion}}' | Out-Null
if ($LASTEXITCODE -ne 0) {
    Fail 'Docker is not responding. Start Docker Desktop and retry.'
}
Write-Host '    docker : ok'

function Test-Jdk($javaHome) {
    # String concatenation and -LiteralPath, not Join-Path: if JAVA_HOME points at an
    # unmounted drive (a removable disk, a disconnected share), Join-Path throws
    # DriveNotFound before Test-Path ever gets a chance to answer "no".
    if (-not $javaHome) { return $false }
    return Test-Path -LiteralPath ($javaHome.TrimEnd('\') + '\bin\javac.exe') -ErrorAction SilentlyContinue
}

if (-not (Test-Jdk $env:JAVA_HOME)) {
    # The IntelliJ bundled runtime is a valid fallback when the configured JAVA_HOME
    # points somewhere that no longer exists.
    $candidates = @(
        'C:\Program Files\JetBrains\IntelliJ IDEA 2026.2\jbr',
        'C:\Program Files\Eclipse Adoptium\jdk-21',
        'C:\Program Files\Java\jdk-21'
    )
    $found = $candidates | Where-Object { Test-Jdk $_ } | Select-Object -First 1
    if ($found) {
        Write-Host "    JAVA_HOME : '$env:JAVA_HOME' is unusable, falling back to $found" -ForegroundColor Yellow
        $env:JAVA_HOME = $found
    } else {
        Fail "No usable JDK found (JAVA_HOME='$env:JAVA_HOME'). Set JAVA_HOME to a JDK 21+ installation."
    }
} else {
    Write-Host "    JAVA_HOME : $env:JAVA_HOME"
}

# --- 1. build --------------------------------------------------------------------------

if (-not $SkipBuild) {
    Step 'Building jars (tests skipped; run mvn verify separately for the gate)'
    & mvn -B -q -f (Join-Path $root 'pom.xml') -DskipTests package
    if ($LASTEXITCODE -ne 0) { Fail 'Maven build failed' }
    Write-Host '    jars : built'

    Step 'Building images'
    & (Join-Path $root 'build-images.ps1')
    if ($LASTEXITCODE -ne 0) { Fail 'Image build failed' }
}

# --- 2. infrastructure -------------------------------------------------------------------

# compose declares CREDIT_FUNDING_ACCOUNT_ID as required (${VAR:?...}) so that a manual
# `docker compose up` without setup fails loudly instead of starting a credit-service
# that rejects every disbursement. That check applies to the whole file, though, so a
# placeholder has to exist before compose is invoked at all -- the real id is written
# back in step 5, once the ledger has minted it.
# Require a real local environment file before starting services.
if (-not (Test-Path -LiteralPath $envFile)) {
    Fail "Missing platform/.env. Copy .env.example to .env and replace local secret placeholders first."
}

$envMap = @{}
foreach ($line in Get-Content -LiteralPath $envFile) {
    if ($line -match '^\s*([A-Za-z_][A-Za-z0-9_]*)\s*=(.*)$') {
        $envMap[$matches[1]] = $matches[2].Trim()
    }
}

$requiredSecrets = @(
    "PLATFORM_POSTGRES_PASSWORD",
    "MINIO_ROOT_PASSWORD",
    "GRAFANA_ADMIN_PASSWORD",
    "PAYMENT_SERVICE_CLIENT_SECRET",
    "CREDIT_SERVICE_CLIENT_SECRET"
)

foreach ($name in $requiredSecrets) {
    $value = $null
    if ($envMap.ContainsKey($name)) { $value = $envMap[$name] }
    if ([string]::IsNullOrWhiteSpace($value) -or $value -match '(?i)^(?:replace-|change-me|changeme)') {
        Fail "Set a real local value for $name in platform/.env before continuing."
    }
}


Step 'Starting infrastructure'
docker compose --env-file $envFile -f $compose up -d postgres redis kafka minio jaeger prometheus grafana
if ($LASTEXITCODE -ne 0) { Fail 'Infrastructure failed to start' }

Wait-Until 'postgres' {
    docker exec fintech-platform-postgres-1 pg_isready -U platform | Out-Null
    return $LASTEXITCODE -eq 0
}

# --- 3. ledger first ----------------------------------------------------------------------

Step 'Starting ledger-service'
docker compose --env-file $envFile -f $compose up -d ledger-service
if ($LASTEXITCODE -ne 0) { Fail 'ledger-service failed to start' }

Wait-Until 'ledger-service' {
    $health = Invoke-RestMethod -Uri 'http://localhost:8081/actuator/health' -TimeoutSec 5
    return $health.status -eq 'UP'
}

# --- 4. chart of accounts -------------------------------------------------------------------

Step 'Creating the chart of accounts'

function New-LedgerAccount($ownerRef, $type, $allowNegative) {
    $body = @{
        ownerRef      = $ownerRef
        type          = $type
        currency      = 'USD'
        allowNegative = $allowNegative
    } | ConvertTo-Json
    $account = Invoke-RestMethod -Uri 'http://localhost:8081/v1/accounts' -Method Post `
        -ContentType 'application/json' -Body $body -TimeoutSec 15
    Write-Host ("    {0,-22} {1}" -f $ownerRef, $account.id)
    return $account.id
}

# The bank's own funding account. allowNegative is true because lending out money is
# exactly what drives it negative -- double entry means the cash has to come from a real
# account, and this is that account.
$fundingAccountId = New-LedgerAccount 'bank-lending-funding' 'SUSPENSE' $true
$paymentSuspenseAccountId = New-LedgerAccount 'payment-external-settlement' 'SUSPENSE' $true
$aliceAccountId   = New-LedgerAccount 'alice'                'LIABILITY' $false
$bobAccountId     = New-LedgerAccount 'bob'                  'LIABILITY' $false

# Fund alice so there is money in the system to move around.
$fundingEntry = @{
    entryRef        = "seed-fund-alice-$([guid]::NewGuid())"
    idempotencyKey  = "seed-fund-alice-$([guid]::NewGuid())"
    sourceService   = 'setup'
    description     = 'Seed funding'
    postings        = @(
        @{ accountId = $fundingAccountId; direction = 'DEBIT';  amountMinor = 10000000; currency = 'USD' },
        @{ accountId = $aliceAccountId;   direction = 'CREDIT'; amountMinor = 10000000; currency = 'USD' }
    )
} | ConvertTo-Json -Depth 5
Invoke-RestMethod -Uri 'http://localhost:8081/v1/entries' -Method Post `
    -ContentType 'application/json' -Body $fundingEntry -TimeoutSec 15 | Out-Null
Write-Host '    alice funded with 100,000.00'

# --- 5. wire the ids into compose --------------------------------------------------------------

Step 'Writing .env for docker compose'

# credit-service is configured with the funding account's id. The ledger mints its own
# UUIDv7 ids, so this value cannot be a constant in application.yml -- it has to be
# discovered at setup time and injected.
Set-EnvValues @{
    CREDIT_FUNDING_ACCOUNT_ID = $fundingAccountId
    PAYMENT_SUSPENSE_ACCOUNT_ID = $paymentSuspenseAccountId
    SEED_ALICE_ACCOUNT_ID = $aliceAccountId
    SEED_BOB_ACCOUNT_ID = $bobAccountId
}
Write-Host "    .env : account IDs updated; existing settings preserved"

# --- 6. remaining services -----------------------------------------------------------------------

Step 'Starting the remaining services'
docker compose --env-file $envFile -f $compose up -d
if ($LASTEXITCODE -ne 0) { Fail 'Services failed to start' }

$services = @(
    @{ Name = 'payment-service';      Port = 8082 },
    @{ Name = 'identity-service';     Port = 8083 },
    @{ Name = 'customer-service';     Port = 8084 },
    @{ Name = 'credit-service';       Port = 8085 },
    @{ Name = "intelligence-service"; Port = 8086 },
    @{ Name = "notification-service"; Port = 8087 }
)
foreach ($service in $services) {
    $port = $service.Port
    Wait-Until $service.Name {
        $health = Invoke-RestMethod -Uri "http://localhost:$port/actuator/health" -TimeoutSec 5
        return $health.status -eq 'UP'
    }.GetNewClosure()
}

# --- 7. seed the credit projection -----------------------------------------------------------------

Step 'Seeding the customer KYC projection'

# Normally this arrives over Kafka from customer-service. Seeding it directly keeps the
# setup deterministic rather than dependent on event timing.
$customerId = [guid]::NewGuid().ToString()
$sql = @"
insert into customer_profiles (customer_id, kyc_verified, monthly_income_minor, updated_at)
values ('$customerId', true, 5000000, now())
on conflict (customer_id) do update set kyc_verified = true;
"@
$sql | docker exec -i fintech-platform-postgres-1 psql -U platform -d credit_db | Out-Null
if ($LASTEXITCODE -ne 0) { Fail 'Could not seed the credit customer projection' }

Add-Content -Path $envFile -Value "SEED_CUSTOMER_ID=$customerId" -Encoding utf8
Write-Host "    customer : $customerId (KYC verified, income 50,000.00/month)"

# --- done ------------------------------------------------------------------------------------------

Step 'Platform is up'
Write-Host ''
Write-Host '  Grafana      http://localhost:3000  (admin/admin)' -ForegroundColor Green
Write-Host '  Prometheus   http://localhost:9090' -ForegroundColor Green
Write-Host '  Jaeger       http://localhost:16686' -ForegroundColor Green
Write-Host ''
Write-Host '  ledger 8081 | payment 8082 | identity 8083 | customer 8084 | credit 8085 | intelligence 8086 | notification 8087'
Write-Host ''
Write-Host '  Seeded ids are in platform\.env'
Write-Host '  Verify end to end with:  .\smoke-test.ps1' -ForegroundColor Yellow
Write-Host ''
