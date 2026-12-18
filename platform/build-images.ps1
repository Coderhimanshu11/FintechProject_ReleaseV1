# Builds every service image from the jars produced by `mvn verify`.
# Usage:  ./build-images.ps1 [-Tag dev]
#
# Note: docker writes build progress to stderr, so this script checks $LASTEXITCODE
# rather than using $ErrorActionPreference = 'Stop' (which would treat that normal
# progress output as a fatal error under Windows PowerShell).
param([string]$Tag = "dev")

$services = @(
    @{ Name = "ledger-service";       Port = 8081 },
    @{ Name = "payment-service";      Port = 8082 },
    @{ Name = "identity-service";     Port = 8083 },
    @{ Name = "customer-service";     Port = 8084 },
    @{ Name = "credit-service";       Port = 8085 },
    @{ Name = "intelligence-service"; Port = 8086 },
    @{ Name = "notification-service"; Port = 8087 },
    @{ Name = "api-gateway";          Port = 8080 }
)

foreach ($service in $services) {
    $name = $service.Name
    $jar = Get-ChildItem "$PSScriptRoot/$name/target" -Filter "$name-*.jar" -ErrorAction SilentlyContinue
    if (-not $jar) {
        Write-Host "No jar for $name. Run 'mvn -f platform/pom.xml verify' first." -ForegroundColor Red
        exit 1
    }
    Write-Host "Building fintech/${name}:${Tag}" -ForegroundColor Cyan
    # -q keeps the log readable; stderr is deliberately NOT redirected because
    # Windows PowerShell wraps a native command's stderr in ErrorRecords and would
    # report a successful build as a failure.
    docker build -q --build-arg SERVICE=$name --build-arg SERVICE_PORT=$($service.Port) `
        -t "fintech/${name}:${Tag}" $PSScriptRoot | Out-Null
    if ($LASTEXITCODE -ne 0) {
        Write-Host "Image build FAILED for $name" -ForegroundColor Red
        exit 1
    }
}

Write-Host "All images built with tag ${Tag}" -ForegroundColor Green
docker images --filter "reference=fintech/*:${Tag}" --format "{{.Repository}}:{{.Tag}} {{.Size}}"
