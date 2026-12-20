<#
.SYNOPSIS
    Deploys Cooper Pay Payment Gateway API directly to Google Cloud Run from source
    (no local Docker installation required — Cloud Build builds the container in GCP).

.EXAMPLE
    # Quick Sandbox deploy (Johannesburg africa-south1 — closest Google Cloud region to Zambia)
    .\deploy-cloud-run.ps1 -ProjectId "my-cooper-pay-gcp"

.EXAMPLE
    # Production deploy with Cloud SQL PostgreSQL & Secret Manager
    .\deploy-cloud-run.ps1 `
      -ProjectId "my-cooper-pay-gcp" `
      -Region "africa-south1" `
      -ServiceName "cooper-pay-api" `
      -Environment "PRODUCTION" `
      -CloudSqlInstance "my-cooper-pay-gcp:africa-south1:cooper-pay-pg" `
      -DatabaseName "cooper_pay" `
      -DatabaseUser "cooper_pay" `
      -PublicBaseUrl "https://api.cooperpay.co.zm"
#>
param(
    [Parameter(Mandatory = $true)]
    [string]$ProjectId,

    [string]$Region = "africa-south1",

    [string]$ServiceName = "cooper-pay-api",

    [ValidateSet("SANDBOX", "PRODUCTION")]
    [string]$Environment = "SANDBOX",

    [string]$CloudSqlInstance = "",
    [string]$DatabaseName = "cooper_pay",
    [string]$DatabaseUser = "cooper_pay",
    [string]$PublicBaseUrl = ""
)

$ErrorActionPreference = "Stop"

$defaultSdkBin = Join-Path $env:LOCALAPPDATA "Google\Cloud SDK\google-cloud-sdk\bin"
if (-not (Get-Command gcloud -ErrorAction SilentlyContinue) -and (Test-Path (Join-Path $defaultSdkBin "gcloud.cmd"))) {
    $env:PATH = "$defaultSdkBin;$env:PATH"
}

if (-not (Get-Command gcloud -ErrorAction SilentlyContinue)) {
    Write-Error "Google Cloud CLI ('gcloud') is not installed. Install it from https://cloud.google.com/sdk/docs/install and run 'gcloud auth login'."
}

Write-Host "==========================================================" -ForegroundColor DarkYellow
Write-Host " Deploying Cooper Pay API to Google Cloud Run" -ForegroundColor Yellow
Write-Host "   Project : $ProjectId"
Write-Host "   Region  : $Region"
Write-Host "   Service : $ServiceName ($Environment)"
Write-Host "==========================================================" -ForegroundColor DarkYellow

gcloud config set project $ProjectId | Out-Null

Write-Host "Enabling required GCP APIs (Cloud Run, Cloud Build, Artifact Registry)..." -ForegroundColor Cyan
gcloud services enable run.googleapis.com cloudbuild.googleapis.com artifactregistry.googleapis.com --project $ProjectId

$envVars = @(
    "COOPER_PAY_ENV=$Environment"
)
if ($Environment -eq "PRODUCTION") {
    $envVars += "COOPER_PAY_SEED_DEMO=false"
}
if (-not [string]::IsNullOrWhiteSpace($PublicBaseUrl)) {
    $envVars += "COOPER_PAY_PUBLIC_BASE_URL=$PublicBaseUrl"
}
if (-not [string]::IsNullOrWhiteSpace($CloudSqlInstance)) {
    $envVars += "CLOUD_SQL_CONNECTION_NAME=$CloudSqlInstance"
    $envVars += "DATABASE_NAME=$DatabaseName"
    $envVars += "DATABASE_USER=$DatabaseUser"
}

$deployArgs = @(
    "run", "deploy", $ServiceName,
    "--source", ".",
    "--region", $Region,
    "--platform", "managed",
    "--allow-unauthenticated",
    "--port", "8080",
    "--memory", "1Gi",
    "--cpu", "1",
    "--min-instances", $(if ($Environment -eq "PRODUCTION") { "1" } else { "0" }),
    "--max-instances", "10",
    "--set-env-vars", ($envVars -join ",")
)

if (-not [string]::IsNullOrWhiteSpace($CloudSqlInstance)) {
    $deployArgs += @("--add-cloudsql-instances", $CloudSqlInstance)
    Write-Host "Attaching Cloud SQL instance '$CloudSqlInstance'..." -ForegroundColor Cyan
    Write-Host "Remember to attach secrets (DATABASE_PASSWORD, COOPER_PAY_ADMIN_API_KEY, COOPER_PAY_RSA_PRIVATE_KEY_PEM) via Secret Manager!" -ForegroundColor Yellow
}

Write-Host "Running: gcloud $($deployArgs -join ' ')" -ForegroundColor Cyan
& gcloud @deployArgs

$url = (gcloud run services describe $ServiceName --region $Region --format "value(status.url)").Trim()
Write-Host ""
Write-Host "Cooper Pay is LIVE on Google Cloud Run!" -ForegroundColor Green
Write-Host "  Merchant Dashboard : $url/dashboard" -ForegroundColor White
Write-Host "  Swagger API Docs   : $url/docs" -ForegroundColor White
Write-Host "  Health Check       : $url/health" -ForegroundColor White
