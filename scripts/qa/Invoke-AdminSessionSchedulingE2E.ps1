[CmdletBinding()]
param(
    [Parameter(Mandatory)][Alias('RunId')][string]$ParentRunId,
    [string]$AttemptId = ('admin-scheduling-' + (Get-Date -Format 'yyyyMMdd_HHmmss_fff'))
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$script:runnerSensitiveEnvironment = [ordered]@{}
foreach ($name in @(
    'BINGO_E2E_ADMIN_EMAIL', 'BINGO_E2E_ADMIN_PASSWORD',
    'BINGO_QA_READONLY_MYSQL_URL', 'BINGO_QA_READONLY_MYSQL_USERNAME',
    'BINGO_QA_READONLY_MYSQL_PASSWORD', 'MYSQL_PWD',
    'VITE_API_BASE_URL', 'BINGO_E2E_BACKEND_URL', 'BINGO_E2E_ADMIN_URL',
    'BINGO_E2E_RUN_ID', 'BINGO_E2E_PARENT_RUN_ID',
    'BINGO_E2E_MANIFEST_PATH', 'BINGO_E2E_RAW_EVIDENCE_BASE_PATH',
    'BINGO_QA_RUN_DIR'
)) {
    $script:runnerSensitiveEnvironment[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
}

$identity = [System.Security.Principal.WindowsIdentity]::GetCurrent()
if ($identity.Name -match 'CodexSandboxOffline') {
    throw 'Run this scenario from the normal VS Code PowerShell terminal. No E2E was started.'
}
if ([string]::IsNullOrWhiteSpace($env:BINGO_E2E_ADMIN_EMAIL) -or [string]::IsNullOrWhiteSpace($env:BINGO_E2E_ADMIN_PASSWORD)) {
    throw 'Set the approved local Admin E2E credentials in this PowerShell process. Values will not be printed or written to files.'
}
if ($ParentRunId -notmatch '^QA_PLATFORM_\d{8}_\d{6}(?:_\d{2})?$' -or
    $AttemptId -notmatch '^[A-Za-z0-9][A-Za-z0-9._-]{0,79}$') {
    throw 'The Admin attempt requires a valid parent run ID and attempt ID.'
}

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
Import-Module (Join-Path $PSScriptRoot 'AndroidTestBackendPolicy.psm1') -Force
Import-Module (Join-Path $PSScriptRoot 'LocalQaMySqlClient.psm1') -Force
$backendRoot = Join-Path $repoRoot 'bingo-backend'
$adminRoot = Join-Path $repoRoot 'bingo-admin'
$envFile = Join-Path $backendRoot '.env.test'
$evidenceDir = Join-Path $repoRoot "test-results\qa-runs\$ParentRunId\web\admin\$AttemptId"
$tempLogDir = Join-Path $evidenceDir 'raw'
$runId = 'QA_M06A5_' + (Get-Date -Format 'yyyyMMdd_HHmmss_fff')
$manifestPath = Join-Path $evidenceDir "$AttemptId.json"
$beforePath = Join-Path $tempLogDir "$runId-database-before.json"
$afterPath = Join-Path $tempLogDir "$runId-database-after.json"
$playwrightLog = Join-Path $tempLogDir "$runId-playwright.log"
$checkpointPath = Join-Path $tempLogDir 'checkpoint.json'
$viteLogDir = $tempLogDir
$mysqlSecurePassword = $null
$script:runnerStage = 'attempt-initialization'
$script:runnerCheckpoint = [ordered]@{
    runId = $ParentRunId
    parentRunId = $ParentRunId
    attemptId = $AttemptId
    scenarioRunId = $runId
    sourceCommit = ''
    backendSourceFingerprint = ''
    stage = $script:runnerStage
    status = 'IN_PROGRESS'
    updatedAt = (Get-Date).ToString('o')
    evidencePaths = @($beforePath, $afterPath, $playwrightLog, $manifestPath)
    failureCode = $null
}

if (Test-Path -LiteralPath $tempLogDir) {
    throw 'Refusing to overwrite an existing Admin attempt directory; use a new attempt ID.'
}
if (Test-Path -LiteralPath $manifestPath) {
    throw 'Refusing to overwrite an existing Admin attempt manifest.'
}
$null = New-Item -ItemType Directory -Path $evidenceDir -Force
$null = New-Item -ItemType Directory -Path $tempLogDir

function Set-AdminRunnerCheckpoint {
    param(
        [Parameter(Mandatory)][string]$Stage,
        [Parameter(Mandatory)][ValidateSet('IN_PROGRESS', 'PASS', 'FAIL', 'BLOCKED')][string]$Status,
        [string]$FailureCode
    )
    $script:runnerStage = $Stage
    $script:runnerCheckpoint.stage = $Stage
    $script:runnerCheckpoint.status = $Status
    $script:runnerCheckpoint.updatedAt = (Get-Date).ToString('o')
    $script:runnerCheckpoint.failureCode = $FailureCode
    $temporaryPath = "$checkpointPath.$([Guid]::NewGuid().ToString('N')).tmp"
    [System.IO.File]::WriteAllText(
        $temporaryPath,
        ($script:runnerCheckpoint | ConvertTo-Json -Depth 6) + [Environment]::NewLine,
        [System.Text.UTF8Encoding]::new($false)
    )
    [System.IO.File]::Move($temporaryPath, $checkpointPath, $true)
}

function Restore-AdminRunnerEnvironment {
    foreach ($name in $script:runnerSensitiveEnvironment.Keys) {
        $value = $script:runnerSensitiveEnvironment[$name]
        if ($null -eq $value) {
            Remove-Item -LiteralPath "Env:\$name" -ErrorAction SilentlyContinue
        } else {
            Set-Item -LiteralPath "Env:\$name" -Value ([string]$value)
        }
    }
}

trap {
    $errorType = if ($null -ne $_.Exception) { $_.Exception.GetType().Name } else { 'UnknownError' }
    $failureCode = [string]$script:runnerCheckpoint.failureCode
    if ([string]::IsNullOrWhiteSpace($failureCode)) {
        $failureCode = "ADMIN_RUNNER_$($script:runnerStage.ToUpperInvariant().Replace('-', '_'))"
    }
    try {
        Set-AdminRunnerCheckpoint -Stage $script:runnerStage -Status 'BLOCKED' `
            -FailureCode $failureCode
    } catch { }
    if ($null -ne $mysqlSecurePassword) { $mysqlSecurePassword.Dispose() }
    Restore-AdminRunnerEnvironment
    [Console]::Error.WriteLine(
        "ADMIN_RUNNER_FAILURE stage=$script:runnerStage errorType=$errorType parentRunId=$ParentRunId attemptId=$AttemptId"
    )
    exit 1
}

Set-AdminRunnerCheckpoint -Stage 'backend-runtime-verification' -Status 'IN_PROGRESS'
$backendVerification = Get-VerifiedAndroidTestBackendIdentity `
    -RepositoryRoot $repoRoot -ExpectedRunId $ParentRunId
$backendStatus = $backendVerification.Identity
if ($backendStatus.profile -ne 'android-test' -or $backendStatus.database -ne 'bingo_qa_test' -or
    $backendStatus.backendUrl -ne 'http://127.0.0.1:8080' -or $backendStatus.drawScheduler -ne 'disabled' -or
    $backendStatus.financialPostingAndSimulation -ne 'disabled') {
    throw 'Refusing E2E: the verified backend must be local android-test on bingo_qa_test with scheduler and financial paths disabled.'
}
if ($backendVerification.BackendHealth -ne 'UP' -or $backendVerification.DatabaseHealth -ne 'UP') {
    throw 'Isolated backend or database health is not UP.'
}
$script:runnerCheckpoint.sourceCommit = [string]$backendStatus.sourceCommit
$script:runnerCheckpoint.backendSourceFingerprint = [string]$backendStatus.sourceSha256
Set-AdminRunnerCheckpoint -Stage 'backend-runtime-verification' -Status 'PASS'

Set-AdminRunnerCheckpoint -Stage 'local-dependency-verification' -Status 'IN_PROGRESS'
if (-not (Test-Path -LiteralPath (Join-Path $adminRoot 'node_modules\.bin\playwright.cmd'))) {
    throw 'Local Playwright dependencies are missing; no package installation was attempted.'
}
if (-not (Test-Path -LiteralPath (Join-Path $adminRoot 'node_modules\vite\bin\vite.js'))) {
    throw 'Local Vite dependencies are missing; no package installation was attempted.'
}
Set-AdminRunnerCheckpoint -Stage 'local-dependency-verification' -Status 'PASS'

Set-AdminRunnerCheckpoint -Stage 'read-only-database-preflight' -Status 'IN_PROGRESS'
$settings = @{}
foreach ($line in Get-Content -LiteralPath $envFile) {
    if ($line -match '^\s*([A-Za-z0-9_]+)=(.*)\s*$') {
        $settings[$matches[1]] = $matches[2].Trim().Trim('"').Trim("'")
    }
}
if ($settings.BINGO_TEST_MYSQL_URL -notmatch '^jdbc:mysql://127\.0\.0\.1:3306/bingo_qa_test\?') {
    throw 'Refusing E2E reconciliation: .env.test does not target the approved local schema.'
}
$mysqlUrl = [string]$env:BINGO_QA_READONLY_MYSQL_URL
$mysqlUser = [string]$env:BINGO_QA_READONLY_MYSQL_USERNAME
$mysqlPassword = [string]$env:BINGO_QA_READONLY_MYSQL_PASSWORD
if ([string]::IsNullOrWhiteSpace($mysqlUrl) -or [string]::IsNullOrWhiteSpace($mysqlUser) -or
    [string]::IsNullOrWhiteSpace($mysqlPassword)) {
    Import-Module (Join-Path $PSScriptRoot 'LocalQaReadOnlyCredentialStore.psm1') -Force
    $null = Import-LocalQaReadOnlyCredentials
    $mysqlUrl = [string]$env:BINGO_QA_READONLY_MYSQL_URL
    $mysqlUser = [string]$env:BINGO_QA_READONLY_MYSQL_USERNAME
    $mysqlPassword = [string]$env:BINGO_QA_READONLY_MYSQL_PASSWORD
}
$null = Assert-AndroidTestDatasource -JdbcUrl $mysqlUrl
if ($mysqlUser -notmatch '^[A-Za-z0-9_]+$') { throw 'Read-only QA database username has an unsupported format.' }
$mysqlClientPath = (Get-Command mysql.exe -ErrorAction Stop).Source
$mysqlSecurePassword = ConvertTo-SecureString -String $mysqlPassword -AsPlainText -Force
$mysqlPassword = $null

function Invoke-QaMysql([string]$Sql) {
    if (@($Sql -split ';' | Where-Object {
        -not [string]::IsNullOrWhiteSpace($_) -and
        $_ -notmatch '^\s*SELECT\b' -and $_ -notmatch '^\s*SHOW GRANTS FOR CURRENT_USER\(\)\s*$'
    }).Count -gt 0) {
        throw 'Admin E2E database snapshots permit SELECT statements only.'
    }
    $result = Invoke-LocalQaMySqlQuery -ExecutablePath $mysqlClientPath `
        -Username $mysqlUser -Database 'bingo_qa_test' -Sql $Sql -Password $mysqlSecurePassword
    if ($result.ExitCode -ne 0) {
        throw (Format-LocalQaMySqlFailure -Result $result -Context 'Read-only Admin QA MySQL query failed')
    }
    return ,@($result.Output | ForEach-Object { [string]$_ })
}

function Assert-QaReadonlyIdentity {
    $identityRows = Invoke-QaMysql 'SELECT DATABASE(),CURRENT_USER(),@@hostname,@@port,CURRENT_ROLE()'
    if ($identityRows.Count -ne 1) { throw 'Read-only QA database identity query returned an unexpected shape.' }
    $parts = $identityRows[0] -split "`t"
    if ($parts.Count -ne 5 -or $parts[0] -cne 'bingo_qa_test' -or
        $parts[1] -notmatch ('^' + [regex]::Escape($mysqlUser) + '@(localhost|127\.0\.0\.1)$') -or
        [string]::IsNullOrWhiteSpace($parts[2]) -or $parts[3] -cne '3306' -or $parts[4] -cne 'NONE') {
        throw 'Read-only QA database connection identity is not the exact local schema/account.'
    }
    $grantRows = Invoke-QaMysql 'SHOW GRANTS FOR CURRENT_USER()'
    $null = Assert-AndroidTestReadonlyGrants -Grants $grantRows -Schema 'bingo_qa_test' `
        -Username $mysqlUser `
        -AuthenticatedHost ([regex]::Match($parts[1], '@(?<host>localhost|127\.0\.0\.1)$').Groups['host'].Value) `
        -CurrentRole $parts[4]
}

function Get-QaSnapshot {
    $rows = Invoke-QaMysql @"
SELECT CONCAT('COUNT|rooms|',COUNT(*)) FROM bingo_rooms;
SELECT CONCAT('COUNT|sessions|',COUNT(*)) FROM bingo_sessions;
SELECT CONCAT('COUNT|tickets|',COUNT(*)) FROM bingo_tickets;
SELECT CONCAT('COUNT|draws|',COUNT(*)) FROM bingo_draw_events;
SELECT CONCAT('COUNT|claims|',COUNT(*)) FROM bingo_win_claims;
SELECT CONCAT('COUNT|wallet_transactions|',COUNT(*)) FROM wallet_transactions;
SELECT CONCAT('COUNT|audit_rows|',COUNT(*)) FROM audit_log_entries;
SELECT CONCAT('AUDIT_MAX|',COALESCE(MAX(id),0)) FROM audit_log_entries;
SELECT CONCAT('ROOM|',id,'|',active) FROM bingo_rooms ORDER BY id;
SELECT CONCAT('SESSION|',id,'|',state) FROM bingo_sessions ORDER BY id;
"@
    $walletRows = Invoke-QaMysql 'SELECT CONCAT_WS(''|'',id,owner_id,currency,available_balance,promotional_balance,version) FROM wallets ORDER BY id'
    $transactionRows = Invoke-QaMysql 'SELECT * FROM wallet_transactions ORDER BY id'
    $sha = [System.Security.Cryptography.SHA256]::Create()
    try {
        $walletHash = ConvertTo-UpperHexString -Bytes $sha.ComputeHash([Text.Encoding]::UTF8.GetBytes(($walletRows -join "`n")))
        $transactionHash = ConvertTo-UpperHexString -Bytes $sha.ComputeHash([Text.Encoding]::UTF8.GetBytes(($transactionRows -join "`n")))
    } finally { $sha.Dispose() }
    return [ordered]@{
        capturedAt = (Get-Date).ToString('o')
        mysqlTarget = '127.0.0.1:3306/bingo_qa_test'
        rows = $rows
        walletBalancesSha256 = $walletHash
        walletTransactionsSha256 = $transactionHash
    }
}

Set-AdminRunnerCheckpoint -Stage 'read-only-database-preflight' -Status 'IN_PROGRESS'
Assert-QaReadonlyIdentity
$before = Get-QaSnapshot
$before | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath $beforePath -Encoding utf8
Set-AdminRunnerCheckpoint -Stage 'before-snapshot-captured' -Status 'PASS'
Set-AdminRunnerCheckpoint -Stage 'approved-room-fixture-validation' -Status 'IN_PROGRESS'
$activeRoomRows = @($before.rows | Where-Object { $_ -match '^ROOM\|\d+\|1$' })
if ($activeRoomRows.Count -eq 0) {
    Set-AdminRunnerCheckpoint -Stage 'approved-room-fixture-validation' -Status 'BLOCKED' `
        -FailureCode 'ADMIN_NO_ACTIVE_ROOM_FIXTURE'
    throw 'No existing active QA room is available; no room fixture was created.'
}
Set-AdminRunnerCheckpoint -Stage 'approved-room-fixture-validation' -Status 'PASS'

$adminPortCheck = [System.Net.Sockets.TcpClient]::new()
$adminPortBusy = $false
try { $adminPortCheck.Connect('127.0.0.1', 5174); $adminPortBusy = $true } catch { } finally { $adminPortCheck.Dispose() }
if ($adminPortBusy) { throw 'Port 5174 is already occupied. Refusing to use an unverified Admin frontend.' }

$email = $env:BINGO_E2E_ADMIN_EMAIL
$password = $env:BINGO_E2E_ADMIN_PASSWORD
$env:VITE_API_BASE_URL = $backendStatus.backendUrl
$env:BINGO_E2E_BACKEND_URL = $backendStatus.backendUrl
$env:BINGO_E2E_ADMIN_URL = 'http://127.0.0.1:5174'
$env:BINGO_E2E_RUN_ID = $runId
$env:BINGO_E2E_PARENT_RUN_ID = $ParentRunId
$env:BINGO_E2E_MANIFEST_PATH = $manifestPath
$env:BINGO_E2E_RAW_EVIDENCE_BASE_PATH = Join-Path $tempLogDir $runId
$env:BINGO_QA_RUN_DIR = $evidenceDir

# Do not pass Admin credentials to the Vite server process.
Remove-Item Env:\BINGO_E2E_ADMIN_EMAIL, Env:\BINGO_E2E_ADMIN_PASSWORD -ErrorAction SilentlyContinue
Remove-Item Env:\BINGO_QA_READONLY_MYSQL_URL, Env:\BINGO_QA_READONLY_MYSQL_USERNAME, `
    Env:\BINGO_QA_READONLY_MYSQL_PASSWORD, Env:\MYSQL_PWD -ErrorAction SilentlyContinue
$viteProcess = $null
$playwrightExit = 1
try {
    Set-AdminRunnerCheckpoint -Stage 'admin-frontend-startup' -Status 'IN_PROGRESS'
    $vite = Join-Path $adminRoot 'node_modules\vite\bin\vite.js'
    $viteProcess = Start-Process -FilePath 'node' -ArgumentList @($vite, '--mode', 'qa', '--host', '127.0.0.1', '--port', '5174', '--strictPort') `
        -WorkingDirectory $adminRoot -WindowStyle Hidden -PassThru `
        -RedirectStandardOutput (Join-Path $viteLogDir 'vite.stdout.log') `
        -RedirectStandardError (Join-Path $viteLogDir 'vite.stderr.log')

    $adminReady = $false
    for ($attempt = 0; $attempt -lt 45; $attempt++) {
        Start-Sleep -Seconds 1
        if ($viteProcess.HasExited) { break }
        try {
            $response = Invoke-WebRequest -Uri 'http://127.0.0.1:5174/login' -TimeoutSec 2
            if ($response.StatusCode -eq 200) { $adminReady = $true; break }
        } catch { }
    }
    if (-not $adminReady) { throw 'Isolated Admin frontend did not become ready; no browser scenario was started.' }
    Set-AdminRunnerCheckpoint -Stage 'admin-frontend-startup' -Status 'PASS'

    $env:BINGO_E2E_ADMIN_EMAIL = $email
    $env:BINGO_E2E_ADMIN_PASSWORD = $password
    $playwright = Join-Path $adminRoot 'node_modules\.bin\playwright.cmd'
    Push-Location $adminRoot
    try {
        Set-AdminRunnerCheckpoint -Stage 'authenticated-admin-scenario' -Status 'IN_PROGRESS'
        & $playwright test tests/e2e/module-06a5-session-scheduling.spec.ts --project=chromium --workers=1 2>&1 |
            Tee-Object -FilePath $playwrightLog
        $playwrightExit = $LASTEXITCODE
        Set-AdminRunnerCheckpoint -Stage 'authenticated-admin-scenario' `
            -Status $(if ($playwrightExit -eq 0) { 'PASS' } else { 'FAIL' }) `
            -FailureCode $(if ($playwrightExit -eq 0) { $null } else { 'ADMIN_PLAYWRIGHT_EXIT_NONZERO' })
    } finally { Pop-Location }
} finally {
    Remove-Item Env:\BINGO_E2E_ADMIN_EMAIL, Env:\BINGO_E2E_ADMIN_PASSWORD -ErrorAction SilentlyContinue
    Remove-Item Env:\BINGO_E2E_PARENT_RUN_ID -ErrorAction SilentlyContinue
    if ($viteProcess -and -not $viteProcess.HasExited) { Stop-Process -Id $viteProcess.Id -Force }
}

$script:runnerStage = 'read-only-database-reconciliation'
$after = Get-QaSnapshot
$after | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath $afterPath -Encoding utf8
$reconciliation = [ordered]@{
    runId = $runId
    parentRunId = $ParentRunId
    attemptId = $AttemptId
    playwrightExitCode = $playwrightExit
    databaseBefore = $beforePath
    databaseAfter = $afterPath
    manifest = $manifestPath
    auditEvidence = @()
    checks = [ordered]@{}
}

if (-not (Test-Path -LiteralPath $manifestPath)) {
    $reconciliation.checks['scenarioManifestCreated'] = $false
} else {
    $manifest = Get-Content -LiteralPath $manifestPath -Raw | ConvertFrom-Json
    $reconciliation.checks['scenarioManifestCreated'] = $true
    $reconciliation.checks['parentRunAttributed'] = ([string]$manifest.parentRunId -ceq $ParentRunId)
    $reconciliation.checks['isolatedBackendInManifest'] = ($manifest.backendBaseUrl -eq $backendStatus.backendUrl)
    $reconciliation.checks['newSessionPersistedAndCancelled'] = $false
    $reconciliation.checks['historicalSessionStatesUnchanged'] = $false
    $reconciliation.checks['auditRowsForNewSessionPresent'] = $false
    if ($null -ne $manifest.PSObject.Properties['sessionId'] -and
        ($manifest.sessionId -is [long] -or $manifest.sessionId -is [int])) {
        $sessionId = [long]$manifest.sessionId
        $sessionRow = Invoke-QaMysql "SELECT CONCAT_WS('|',id,session_name,state,room_id) FROM bingo_sessions WHERE id=$sessionId"
        $auditMaxRow = $before.rows | Where-Object { $_ -like 'AUDIT_MAX|*' } | Select-Object -First 1
        $auditMax = [long](($auditMaxRow -split '\|')[1])
        $auditRows = Invoke-QaMysql "SELECT CONCAT_WS('|',id,action,target_type,target_id) FROM audit_log_entries WHERE id > $auditMax AND target_id=$sessionId ORDER BY id"
        $reconciliation.auditEvidence = $auditRows
        $reconciliation.checks['newSessionPersistedAndCancelled'] = (
            $sessionRow.Count -eq 1 -and $sessionRow[0] -match '\|CANCELLED\|'
        )
        $beforeSessions = @($before.rows | Where-Object { $_ -like 'SESSION|*' } | Sort-Object)
        $afterSessions = @($after.rows | Where-Object {
            $_ -like 'SESSION|*' -and $_ -notmatch "^SESSION\|$sessionId\|"
        } | Sort-Object)
        $reconciliation.checks['historicalSessionStatesUnchanged'] = (
            ($beforeSessions -join "`n") -eq ($afterSessions -join "`n")
        )
        $reconciliation.checks['auditRowsForNewSessionPresent'] = ($auditRows.Count -gt 0)
    }
    $reconciliation.checks['roomsUnchanged'] = ((@($before.rows | Where-Object { $_ -like 'ROOM|*' } | Sort-Object) -join "`n") -eq (@($after.rows | Where-Object { $_ -like 'ROOM|*' } | Sort-Object) -join "`n"))
    foreach ($table in @('tickets', 'draws', 'claims', 'wallet_transactions')) {
        $beforeCount = $before.rows | Where-Object { $_ -like "COUNT|$table|*" } | Select-Object -First 1
        $afterCount = $after.rows | Where-Object { $_ -like "COUNT|$table|*" } | Select-Object -First 1
        $reconciliation.checks["${table}CountUnchanged"] = ($beforeCount -eq $afterCount)
    }
    $reconciliation.checks['walletBalancesUnchanged'] = ($before.walletBalancesSha256 -eq $after.walletBalancesSha256)
    $reconciliation.checks['walletTransactionsUnchanged'] = ($before.walletTransactionsSha256 -eq $after.walletTransactionsSha256)
}

$reconciliationPath = Join-Path $evidenceDir "$runId-reconciliation.json"
$reconciliation | ConvertTo-Json -Depth 6 | Set-Content -LiteralPath $reconciliationPath -Encoding utf8
$falseChecks = @($reconciliation.checks.GetEnumerator() | Where-Object { -not $_.Value })
Set-AdminRunnerCheckpoint -Stage 'read-only-database-reconciliation' `
    -Status $(if ($playwrightExit -eq 0 -and $falseChecks.Count -eq 0) { 'PASS' } else { 'FAIL' }) `
    -FailureCode $(if ($playwrightExit -eq 0 -and $falseChecks.Count -eq 0) { $null } else { 'ADMIN_RECONCILIATION_OR_SCENARIO_FAILED' })
$mysqlSecurePassword.Dispose()
Restore-AdminRunnerEnvironment
Write-Host "Run: $runId; isolated target: bingo_qa_test; Playwright exit: $playwrightExit"
Write-Host "Read-only before/after reconciliation: $reconciliationPath"
if ($playwrightExit -ne 0 -or $falseChecks.Count -gt 0) {
    Write-Error 'Session scheduling E2E did not PASS. Preserve all created records and review the manifest, screenshots, logs, and reconciliation evidence.'
    exit 1
}
Write-Host 'PASS: real Admin Chromium session schedule/lifecycle and MySQL reconciliation.'
