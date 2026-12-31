[CmdletBinding()]
param(
    [string]$BackendUrl,
    [string]$AdminUrl = 'http://127.0.0.1:5174'
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$adminRoot = Join-Path $repoRoot 'bingo-admin'
$verifiedBackend = Get-VerifiedAndroidTestBackendIdentity -RepositoryRoot $repoRoot
$status = $verifiedBackend.Identity
if ([string]::IsNullOrWhiteSpace($BackendUrl)) { $BackendUrl = [string]$status.backendUrl }
if ($BackendUrl.TrimEnd('/') -ne ([string]$status.backendUrl).TrimEnd('/')) {
    throw 'Admin startup refused: React Admin must target the exact backend URL recorded by the verified isolated backend process.'
}
$expectedAdminUrl = 'http://127.0.0.1:5174'
if ($AdminUrl.TrimEnd('/') -ne $expectedAdminUrl) {
    throw 'Admin startup refused: this QA Vite instance is bound to 127.0.0.1:5174.'
}
$existingListeners = @(Get-NetTCPConnection -LocalPort 5174 -State Listen -ErrorAction SilentlyContinue)
if ($existingListeners.Count -gt 0) {
    throw 'Admin startup refused: port 5174 already has a listener; verify its identity before proceeding.'
}
if ($verifiedBackend.BackendHealth -ne 'UP' -or $verifiedBackend.DatabaseHealth -ne 'UP') {
    throw 'Isolated E2E backend or database health is not UP.'
}
if (-not (Test-Path -LiteralPath (Join-Path $adminRoot 'node_modules'))) {
    throw 'Admin node_modules is missing; install dependencies as a separate setup action before starting E2E.'
}

# Vite's process environment overrides .env.qa, so React Admin and Playwright
# point at the same local-functional QA backend. No credentials are placed in VITE_*.
$env:VITE_API_BASE_URL = $BackendUrl.TrimEnd('/')
$env:BINGO_E2E_BACKEND_URL = $BackendUrl.TrimEnd('/')
$env:BINGO_E2E_ADMIN_URL = $AdminUrl.TrimEnd('/')
Write-Host "React Admin API target: $($env:VITE_API_BASE_URL) (qa / local-functional / bingo_qa_test)"
Write-Host 'Starting Vite in the foreground. Stop this terminal with Ctrl+C when finished.'
Push-Location $adminRoot
try {
    $npm = (Get-Command npm.cmd -ErrorAction Stop).Source
    $arguments = @('run', 'dev', '--', '--mode=qa', '--host=127.0.0.1', '--port=5174', '--strictPort')
    & $npm @arguments
    if ($LASTEXITCODE -ne 0) { throw 'React Admin dev server exited with an error.' }
} finally {
    Pop-Location
}
