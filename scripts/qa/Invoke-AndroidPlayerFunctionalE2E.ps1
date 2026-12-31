[CmdletBinding()]
param(
    [switch]$UseLocalSyntheticFixtures,
    [string]$PlayerSerial = 'emulator-5554',
    [Parameter(Mandatory)][Alias('RunId')][string]$ParentRunId,
    [string]$AttemptId = ('player-' + (Get-Date -Format 'yyyyMMdd_HHmmss_fff'))
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$identity = [System.Security.Principal.WindowsIdentity]::GetCurrent()
if ($identity.Name -match 'CodexSandboxOffline') {
    throw 'BLOCKED: run from normal VS Code PowerShell under EQUAR-DELL-XPS1\16414; no Android or database test was started.'
}

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$envPath = Join-Path $repoRoot 'bingo-backend\.env.test'
$evidenceDir = Join-Path $repoRoot "test-results\qa-runs\$ParentRunId\mobile\player\$AttemptId"
$rawEvidenceDir = Join-Path $evidenceDir 'raw'
$appRoot = Join-Path $repoRoot 'bingo-player'
$policyModule = Join-Path $PSScriptRoot 'AndroidTestBackendPolicy.psm1'
$mysqlModule = Join-Path $PSScriptRoot 'LocalQaMySqlClient.psm1'
$sdk = Join-Path $env:USERPROFILE 'AppData\Local\Android\Sdk'
$adb = Join-Path $sdk 'platform-tools\adb.exe'
$flutter = 'C:\src\flutter\bin\flutter.bat'
$mysqlClientPath = $null
$runId = 'QA_M06A9_' + (Get-Date -Format 'yyyyMMdd_HHmmss_fff')
$manifestPath = Join-Path $evidenceDir "$AttemptId.json"
$beforePath = Join-Path $rawEvidenceDir "$runId-database-before.json"
$afterPath = Join-Path $rawEvidenceDir "$runId-database-after.json"
$flutterLogPath = Join-Path $rawEvidenceDir "$runId-flutter-integration.log"
$secretPath = $null
$secretDir = $null
$processExit = 1
$snapshotBefore = $null
$accountBefore = $null
$accountAfter = $null
$testOutput = @()
$backend = $null
$securePin = $null
$secureAdminPassword = $null
$settings = $null
$playerTunnelCreated = $false
$mysqlUser = $null
$mysqlPassword = $null
$mysqlSecurePassword = $null
$mysqlUrl = $null
$playerId = 0L
$createdSessionId = 0L
$createdTicketId = 0L
$fixturePath = Join-Path $rawEvidenceDir "$runId-fixture.json"
$adminToken = $null
$pin = $null
$adminPassword = $null
$startedAt = (Get-Date).ToString('o')
$readOnlyCredentialEnvironmentNames = @(
    'BINGO_QA_READONLY_MYSQL_URL',
    'BINGO_QA_READONLY_MYSQL_USERNAME',
    'BINGO_QA_READONLY_MYSQL_PASSWORD',
    'BINGO_QA_MAVEN_READONLY_MYSQL_URL',
    'BINGO_QA_MAVEN_READONLY_MYSQL_USERNAME',
    'BINGO_QA_MAVEN_READONLY_MYSQL_PASSWORD',
    'MYSQL_PWD'
)
$suspendedReadOnlyCredentialEnvironment = $null
Import-Module $policyModule -Force
Import-Module $mysqlModule -Force
Import-Module (Join-Path $PSScriptRoot 'LocalQAReadinessPolicy.psm1') -Force
if ($ParentRunId -notmatch '^QA_PLATFORM_\d{8}_\d{6}(?:_\d{2})?$' -or
    $AttemptId -notmatch '^[A-Za-z0-9][A-Za-z0-9._-]{0,79}$') {
    throw 'The Player attempt requires a valid parent run ID and attempt ID.'
}
if (Test-Path -LiteralPath $manifestPath) {
    throw 'Refusing to overwrite an existing Player attempt manifest.'
}

function Read-EnvFile([string]$Path) {
    if (-not (Test-Path -LiteralPath $Path)) { throw 'The approved local .env.test file is missing.' }
    $values = @{}
    foreach ($line in Get-Content -LiteralPath $Path) {
        if ($line -match '^\s*([A-Za-z0-9_]+)=(.*)\s*$') {
            $values[$matches[1]] = $matches[2].Trim().Trim('"').Trim("'")
        }
    }
    return $values
}

function Invoke-QaMysql([string]$Sql) {
    $rows = Invoke-LocalQaReadOnlyMySqlQuery -ExecutablePath $mysqlClientPath `
        -Username $mysqlUser -Database 'bingo_qa_test' -Sql $Sql `
        -Password $mysqlSecurePassword -Context 'Read-only Player QA MySQL query failed'
    return ,@($rows)
}

function Assert-QaReadonlyIdentity {
    $identityRows = Invoke-QaMysql 'SELECT DATABASE(),CURRENT_USER(),@@hostname,@@port,CURRENT_ROLE()'
    if ($identityRows.Count -ne 1) { throw 'Read-only QA database identity query returned an unexpected shape.' }
    $grantRows = Invoke-QaMysql 'SHOW GRANTS FOR CURRENT_USER()'
    $null = Assert-AndroidTestReadonlyMysqlIdentity -IdentityRow $identityRows[0] `
        -Grants $grantRows -Schema 'bingo_qa_test' -Username $mysqlUser
}

function Get-ReadOnlySnapshot([long]$ExcludeWalletOwnerId = 0) {
    $tables = Invoke-QaMysql "SELECT table_name FROM information_schema.tables WHERE table_schema='bingo_qa_test' AND table_type='BASE TABLE' ORDER BY table_name;"
    $counts = @()
    foreach ($table in $tables) {
        if ($table -notmatch '^[A-Za-z0-9_]+$') { throw 'Unexpected table name in isolated schema metadata.' }
        $count = Invoke-QaMysql "SELECT COUNT(*) FROM ``$table``;"
        $counts += [ordered]@{ table = $table; rowCount = [long]$count[0] }
    }
    $sessionRows = Invoke-QaMysql 'SELECT CONCAT_WS(''|'',id,room_id,session_name,state,ticket_price_snapshot,currency_snapshot) FROM bingo_sessions ORDER BY id;'
    $roomRows = Invoke-QaMysql 'SELECT CONCAT_WS(''|'',id,active,ticket_price,currency) FROM bingo_rooms ORDER BY id;'
    if ($ExcludeWalletOwnerId -gt 0) {
        $walletRows = Invoke-QaMysql "SELECT CONCAT_WS('|',id,owner_id,currency,available_balance,promotional_balance,version) FROM wallets WHERE owner_id<>$ExcludeWalletOwnerId ORDER BY id;"
    } else {
        $walletRows = Invoke-QaMysql "SELECT CONCAT_WS('|',id,owner_id,currency,available_balance,promotional_balance,version) FROM wallets ORDER BY id;"
    }
    $ticketRows = Invoke-QaMysql "SELECT CONCAT_WS('|',id,session_id,owner_id,public_ticket_code,operation_id,grid_json,IF(wallet_funding_snapshot_json IS NULL,'NO_FUNDING_SNAPSHOT','HAS_FUNDING_SNAPSHOT')) FROM bingo_tickets ORDER BY id;"
    $sha = [System.Security.Cryptography.SHA256]::Create()
    try {
        $walletHash = ConvertTo-UpperHexString -Bytes $sha.ComputeHash([Text.Encoding]::UTF8.GetBytes(($walletRows -join "`n")))
    } finally { $sha.Dispose() }
    return [ordered]@{
        capturedAt = (Get-Date).ToString('o')
        target = '127.0.0.1:3306/bingo_qa_test'
        tableCounts = $counts
        roomStates = $roomRows
        sessionStates = $sessionRows
        ticketRows = $ticketRows
        walletBalancesSha256 = $walletHash
    }
}

function Convert-SecureStringToPlainText([Security.SecureString]$Value) {
    $secretPtr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($Value)
    try { return [Runtime.InteropServices.Marshal]::PtrToStringBSTR($secretPtr) }
    finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($secretPtr) }
}

function Get-AccountStatus([string]$NormalizedPhone) {
    # Output contains only aggregate status/role flags; no phone, ID, or hash.
    $rows = Invoke-QaMysql "SELECT CONCAT(COUNT(*),'|',COALESCE(MAX(status),'MISSING'),'|',COALESCE((SELECT COUNT(*) FROM user_roles r JOIN users u2 ON u2.id=r.user_id WHERE u2.normalized_phone='$NormalizedPhone' AND r.role='PLAYER'),0)) FROM users WHERE normalized_phone='$NormalizedPhone';"
    if ($rows.Count -ne 1) { throw 'Player account status query returned an unexpected shape.' }
    $parts = $rows[0].Split('|')
    if ($parts.Count -ne 3) { throw 'Player account status query was not parseable.' }
    return [ordered]@{ matchingAccounts = [int]$parts[0]; status = $parts[1]; hasPlayerRole = ([int]$parts[2] -gt 0) }
}

function Get-AdminStatus([string]$Email) {
    $escapedEmail = $Email.Replace("'", "''")
    $rows = Invoke-QaMysql "SELECT CONCAT(COUNT(*),'|',COALESCE(MAX(u.status),'MISSING'),'|',COALESCE(MAX(u.identity_type='STAFF'),0),'|',COALESCE(MAX(EXISTS(SELECT 1 FROM user_staff_roles ur JOIN staff_roles sr ON sr.role_key=ur.role_key JOIN staff_role_permissions srp ON srp.role_key=sr.role_key WHERE ur.user_id=u.id AND sr.role_key='SYSTEM_ADMIN' AND sr.active=1 AND srp.permission_key='DASHBOARD_VIEW')),0)) FROM users u WHERE LOWER(u.email)=LOWER('$escapedEmail');"
    if ($rows.Count -ne 1) { throw 'Admin account status query returned an unexpected shape.' }
    $parts = $rows[0].Split('|')
    if ($parts.Count -ne 4) { throw 'Admin account status query was not parseable.' }
    return [ordered]@{
        matchingAccounts = [int]$parts[0]
        status = $parts[1]
        hasStaffIdentity = ([int]$parts[2] -gt 0)
        hasUsableSystemAdminRole = ([int]$parts[3] -gt 0)
    }
}

try {
    $backendVerification = Get-VerifiedAndroidTestBackendIdentity `
        -RepositoryRoot $repoRoot -ExpectedRunId $ParentRunId
    $backend = $backendVerification.Identity
    if ($backend.profile -cne 'qa' -or $backend.qaLane -cne 'local-functional' -or
        $backend.database -ne 'bingo_qa_test' -or
        $backend.backendUrl -ne 'http://127.0.0.1:8080' -or $backend.emulatorBackendUrl -ne 'http://10.0.2.2:8080' -or
        $backend.jdbcHost -ne '127.0.0.1' -or $backend.jdbcPort -ne 3306 -or $backend.drawScheduler -ne 'disabled' -or
        $backend.financialPostingAndSimulation -ne 'disabled') {
        throw 'BLOCKED: saved backend identity or no-financial/no-scheduler gates do not match the approved target.'
    }
    if ($backendVerification.BackendHealth -ne 'UP' -or $backendVerification.DatabaseHealth -ne 'UP') {
        throw 'BLOCKED: isolated backend/database health is not UP.'
    }
    Import-Module (Join-Path $PSScriptRoot 'LocalQaReadOnlyCredentialStore.psm1') -Force
    $suspendedReadOnlyCredentialEnvironment = Suspend-LocalQaReadOnlyCredentialEnvironment
    $null = Import-LocalQaReadOnlyCredentials
    $mysqlUrl = [string]$env:BINGO_QA_READONLY_MYSQL_URL
    $mysqlUser = [string]$env:BINGO_QA_READONLY_MYSQL_USERNAME
    $mysqlPassword = [string]$env:BINGO_QA_READONLY_MYSQL_PASSWORD
    if ([string]::IsNullOrWhiteSpace($mysqlUrl) -or [string]::IsNullOrWhiteSpace($mysqlUser) -or
        [string]::IsNullOrWhiteSpace($mysqlPassword)) {
        throw 'BLOCKED: dedicated process-scoped read-only QA database credentials are required.'
    }
    $null = Assert-AndroidTestDatasource -JdbcUrl $mysqlUrl
    if ($mysqlUser -notmatch '^[A-Za-z0-9_]+$') { throw 'BLOCKED: read-only QA database username has an unsupported format.' }
    $mysqlSecurePassword = ConvertTo-SecureString -String $mysqlPassword -AsPlainText -Force
    $mysqlPassword = $null
    $mysqlClientPath = (Get-Command mysql.exe -ErrorAction Stop).Source
    foreach ($name in $readOnlyCredentialEnvironmentNames) {
        [Environment]::SetEnvironmentVariable($name, $null, 'Process')
    }
    if (-not (Test-Path -LiteralPath $adb) -or -not (Test-Path -LiteralPath $flutter)) { throw 'BLOCKED: Android SDK or Flutter executable is missing.' }
    $env:ANDROID_HOME = $sdk
    $env:ANDROID_SDK_ROOT = $sdk
    $env:ANDROID_USER_HOME = Join-Path $env:USERPROFILE '.android'
    $env:ANDROID_EMULATOR_HOME = $env:ANDROID_USER_HOME
    $env:ANDROID_AVD_HOME = Join-Path $env:ANDROID_USER_HOME 'avd'
    $env:Path = "$sdk\platform-tools;$sdk\emulator;C:\src\flutter\bin;$env:Path"
    $adbDevices = & $adb devices -l 2>$null
    if ($PlayerSerial -notmatch '^emulator-\d+$' -or
        $LASTEXITCODE -ne 0 -or ($adbDevices -join "`n") -notmatch ('(?m)^' + [regex]::Escape($PlayerSerial) + '\s+device\b')) {
        throw "BLOCKED: explicit Player emulator $PlayerSerial is not available."
    }
    $installedPackages = & $adb -s $PlayerSerial shell pm list packages -3 2>$null
    if ($LASTEXITCODE -ne 0 -or ($installedPackages -join "`n") -notmatch '(?m)^package:com\.bakaroo\.bingo_app$') {
        throw "BLOCKED: the Bingo Player package is not installed on $PlayerSerial."
    }
    $flutterDevices = & $flutter devices 2>$null
    if ($LASTEXITCODE -ne 0 -or
        ($flutterDevices -join "`n") -notmatch [regex]::Escape($PlayerSerial)) {
        throw "BLOCKED: Flutter does not detect the explicit Player emulator $PlayerSerial."
    }

    $settings = Read-EnvFile $envPath
    $null = Assert-AndroidTestE2EEnvironment `
        -EnvironmentName 'qa' `
        -BackendUrl ([string]$backend.backendUrl) `
        -EmulatorBackendUrl ([string]$backend.emulatorBackendUrl) `
        -JdbcUrl $mysqlUrl `
        -MysqlUsername ([string]$settings['BINGO_TEST_MYSQL_USERNAME']) `
        -MysqlPassword ([string]$settings['BINGO_TEST_MYSQL_PASSWORD'])

    Assert-QaReadonlyIdentity
    $dbIdentity = @($backend.database, $backend.mysqlAuthenticatedIdentity, [string]$backend.jdbcPort)

    if ($UseLocalSyntheticFixtures) {
        $playerSecretsPath = Join-Path $repoRoot 'bingo-player\e2e-secrets.json'
        $adminSecretsPath = Join-Path $repoRoot 'bingo-admin\.env.qa'
        foreach ($path in @($playerSecretsPath, $adminSecretsPath)) {
            if (-not (Test-Path -LiteralPath $path)) { throw 'BLOCKED: ignored local Player or Admin configuration is missing.' }
            $relativePath = $path.Substring($repoRoot.Length).TrimStart('\').Replace('\', '/')
            & git -C $repoRoot check-ignore -q $relativePath
            if ($LASTEXITCODE -ne 0) { throw 'BLOCKED: synthetic E2E credentials must remain in ignored local configuration.' }
        }
        try { $playerSecrets = Get-Content -LiteralPath $playerSecretsPath -Raw | ConvertFrom-Json }
        catch { throw 'BLOCKED: ignored local Player E2E configuration is invalid.' }
        $adminSettings = @{}
        foreach ($line in Get-Content -LiteralPath $adminSecretsPath) {
            if ($line -match '^\s*([A-Za-z0-9_]+)=(.*)\s*$') {
                $adminSettings[$matches[1]] = $matches[2].Trim().Trim('"').Trim("'")
            }
        }
        $phone = [string]$playerSecrets.BINGO_QA_PLAYER_001_PHONE
        $playerPin = [string]$playerSecrets.BINGO_QA_PLAYER_001_PIN
        $adminEmail = [string]$adminSettings['BINGO_E2E_ADMIN_EMAIL']
        $adminCredential = [string]$adminSettings['BINGO_E2E_ADMIN_PASSWORD']
        if (-not $phone -or -not $playerPin -or -not $adminEmail -or -not $adminCredential) {
            throw 'BLOCKED: ignored local synthetic Player or Admin credentials are incomplete.'
        }
        $securePin = ConvertTo-SecureString $playerPin -AsPlainText -Force
        $secureAdminPassword = ConvertTo-SecureString $adminCredential -AsPlainText -Force
        $playerSecrets = $null
        $adminSettings['BINGO_E2E_ADMIN_PASSWORD'] = $null
        $adminCredential = $null
        $playerPin = $null
    } else {
        $phone = Read-Host 'Existing authorized QA player phone (not echoed in evidence)'
        $securePin = Read-Host 'Existing QA player six-digit PIN' -AsSecureString
        $adminEmail = Read-Host 'Existing authorized QA administrator email'
        $secureAdminPassword = Read-Host 'Existing QA administrator password' -AsSecureString
    }
    if ($phone -notmatch '^\+?[0-9\s().-]+$') { throw 'BLOCKED: player phone format is invalid.' }
    $phoneDigits = $phone.Trim() -replace '[\s\-().]', ''
    if ($phoneDigits.StartsWith('+')) { $phoneDigits = $phoneDigits.Substring(1) }
    if ($phoneDigits.Length -eq 12 -and $phoneDigits.StartsWith('251')) { $normalizedPhone = $phoneDigits }
    elseif ($phoneDigits.Length -eq 10 -and $phoneDigits.StartsWith('0')) { $normalizedPhone = '251' + $phoneDigits.Substring(1) }
    elseif ($phoneDigits.Length -eq 9) { $normalizedPhone = '251' + $phoneDigits }
    else { throw 'BLOCKED: player phone is not a supported Ethiopian mobile format.' }
    if ($normalizedPhone -notmatch '^251[79][0-9]{8}$') { throw 'BLOCKED: player phone is not a supported Ethiopian mobile format.' }

    if ($adminEmail -notmatch '^[^\s@]+@[^\s@]+\.[^\s@]+$') { throw 'BLOCKED: administrator email format is invalid.' }
    $pin = Convert-SecureStringToPlainText $securePin
    if ($pin -notmatch '^[0-9]{6}$') { throw 'BLOCKED: supplied QA PIN must contain six digits.' }
    $adminPassword = Convert-SecureStringToPlainText $secureAdminPassword
    if ($adminPassword.Length -lt 8 -or $adminPassword.Length -gt 72) { throw 'BLOCKED: supplied QA administrator password length is invalid.' }

    # Verify both supplied credentials without writing them to logs or evidence.
    $playerLogin = Invoke-RestMethod -Method Post -Uri 'http://127.0.0.1:8080/api/v1/auth/login' -ContentType 'application/json' -Body (@{ phoneNumber = $phone; password = $pin } | ConvertTo-Json -Compress) -TimeoutSec 15
    if (-not $playerLogin.accessToken -or $playerLogin.user.status -ne 'ACTIVE' -or $playerLogin.user.roles -notcontains 'PLAYER') { throw 'BLOCKED: player credential preflight did not return an active PLAYER.' }
    $playerLogin = $null
    $adminLogin = Invoke-RestMethod -Method Post -Uri 'http://127.0.0.1:8080/api/v1/admin/login' -ContentType 'application/json' -Body (@{ email = $adminEmail; password = $adminPassword } | ConvertTo-Json -Compress) -TimeoutSec 15
    if (-not $adminLogin.accessToken) { throw 'BLOCKED: administrator credential preflight did not return an access token.' }
    $adminToken = [string]$adminLogin.accessToken
    $adminLogin = $null

    $accountBefore = Get-AccountStatus $normalizedPhone
    if ($accountBefore.matchingAccounts -ne 1 -or $accountBefore.status -ne 'ACTIVE' -or -not $accountBefore.hasPlayerRole) {
        throw 'BLOCKED: the successfully authenticated QA identity does not resolve to exactly one active PLAYER.'
    }
    $playerIdRows = Invoke-QaMysql "SELECT id FROM users WHERE normalized_phone='$normalizedPhone' AND status='ACTIVE';"
    if ($playerIdRows.Count -ne 1 -or $playerIdRows[0] -notmatch '^\d+$') { throw 'BLOCKED: active QA player identity could not be resolved safely.' }
    $playerId = [long]$playerIdRows[0]

    $adminBefore = Get-AdminStatus $adminEmail
    if ($adminBefore.matchingAccounts -ne 1 -or $adminBefore.status -ne 'ACTIVE' -or
        -not $adminBefore.hasStaffIdentity -or -not $adminBefore.hasUsableSystemAdminRole) {
        throw 'BLOCKED: the successfully authenticated QA identity does not resolve to exactly one active Admin.'
    }
    $null = New-Item -ItemType Directory -Path $evidenceDir -Force
    $null = New-Item -ItemType Directory -Path $rawEvidenceDir -Force
    $snapshotBefore = Get-ReadOnlySnapshot
    $snapshotBefore | ConvertTo-Json -Depth 6 | Set-Content -LiteralPath $beforePath -Encoding utf8

    $activeRooms = @($snapshotBefore.roomStates | Where-Object { $_ -match '^\d+\|1\|' } | Select-Object -Last 1)
    if ($activeRooms.Count -ne 1) { throw 'BLOCKED: no active QA room is available for a test-owned session.' }
    $activeRoomParts = $activeRooms[0].Split('|')
    if ($activeRoomParts.Count -lt 4) { throw 'BLOCKED: active QA room metadata is incomplete.' }
    $roomId = [long]$activeRoomParts[0]
    $roomPrice = [decimal]$activeRoomParts[2]
    $roomCurrency = $activeRoomParts[3]
    $sessionName = "QA_E2E_06A9_$($runId.Substring(10))"
    $scheduledStart = [DateTime]::UtcNow.AddDays(2).ToString('o')
    $sessionRequest = @{ sessionName = $sessionName; scheduledStartAt = $scheduledStart; state = 'OPEN'; ticketPrice = $roomPrice; currency = $roomCurrency }
    $sessionResponse = Invoke-RestMethod -Method Post -Uri "http://127.0.0.1:8080/api/v1/admin/rooms/$roomId/sessions" -Headers @{ Authorization = "Bearer $adminToken" } -ContentType 'application/json' -Body ($sessionRequest | ConvertTo-Json -Compress) -TimeoutSec 20
    if ($sessionResponse.state -ne 'OPEN' -or [long]$sessionResponse.roomId -ne $roomId -or [decimal]$sessionResponse.ticketPrice -ne $roomPrice -or $sessionResponse.currency -ne $roomCurrency) {
        throw 'FAIL: Admin API did not return the expected isolated OPEN session snapshot.'
    }
    $createdSessionId = [long]$sessionResponse.id
    if ($createdSessionId -le 0) { throw 'FAIL: Admin API returned no session identifier.' }
    $sessionResponse = $null
    $adminToken = $null

    $gridJson = $null
    $fixtureManifest = [ordered]@{
        runId = $runId; fixtureType = 'nonfinancial-session-display-only'; createdAt = (Get-Date).ToString('o')
        database = 'bingo_qa_test'; roomId = $roomId; sessionId = $createdSessionId; sessionName = $sessionName
        playerDatabaseId = $playerId; ticketJourney = 'BLOCKED'
        walletDebit = $false; financialLedger = 'unchanged'
        note = 'The OPEN session was created through the normal Admin API. No ticket was inserted and no purchase, wallet mutation, claim, settlement, scheduler, or external transfer was invoked.'
    }
    $fixtureManifest | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath $fixturePath -Encoding utf8
    $registryPath = Join-Path $repoRoot 'docs\qa\test-data-registry.md'
    if (-not (Test-Path -LiteralPath $registryPath)) { throw 'BLOCKED: persistent QA test-data registry is missing.' }
    if (-not (Select-String -LiteralPath $registryPath -SimpleMatch $runId -Quiet)) {
        Add-Content -LiteralPath $registryPath -Value "`n- Module 06A-9 ${runId}: active room #$roomId, OPEN session #$createdSessionId ($sessionName), synthetic Player database ID #$playerId. Card journey BLOCKED: no financially approved card fixture was available; no ticket was inserted and no purchase or wallet posting was attempted. Retain the test session. See [run fixture evidence](evidence/module-06a9/${runId}-fixture.json)."
    }

    $secretDir = Join-Path $env:TEMP $runId
    $null = New-Item -ItemType Directory -Path $secretDir -Force
    $acl = Get-Acl -LiteralPath $secretDir
    $acl.SetAccessRuleProtection($true, $false)
    $acl.Access | ForEach-Object { $null = $acl.RemoveAccessRule($_) }
    $rule = [System.Security.AccessControl.FileSystemAccessRule]::new($identity.User, 'FullControl', 'ContainerInherit,ObjectInherit', 'None', 'Allow')
    $acl.AddAccessRule($rule)
    Set-Acl -LiteralPath $secretDir -AclObject $acl
    $secretPath = Join-Path $secretDir 'e2e-secrets.json'
    $secretJson = @{ BINGO_E2E_PRIMARY_PHONE = $phone; BINGO_E2E_PRIMARY_PIN = $pin; BINGO_E2E_SESSION_ID = [string]$createdSessionId } | ConvertTo-Json -Compress
    [System.IO.File]::WriteAllText($secretPath, $secretJson, [System.Text.UTF8Encoding]::new($false))
    $pin = $null
    $securePin.Dispose()

    $null = New-Item -ItemType Directory -Path $evidenceDir -Force
    $existingReverse = & $adb -s $PlayerSerial reverse --list
    if ($LASTEXITCODE -ne 0) { throw 'BLOCKED: could not inspect the explicit Player emulator ADB reverse mappings.' }
    $reverseRows = @($existingReverse | Where-Object { $_ -match '(^|\s)tcp:8080\s+tcp:\d+$' })
    $matchingReverse = @($reverseRows | Where-Object { $_ -match '(^|\s)tcp:8080\s+tcp:8080$' })
    if ($reverseRows.Count -gt 0 -and $matchingReverse.Count -eq 0) {
        throw 'BLOCKED: Player emulator tcp:8080 is already mapped to a different host port.'
    }
    if ($matchingReverse.Count -eq 0) {
        & $adb -s $PlayerSerial reverse tcp:8080 tcp:8080
        if ($LASTEXITCODE -ne 0) { throw 'BLOCKED: could not establish the explicit Player emulator reverse tunnel.' }
        $playerTunnelCreated = $true
    }
    $verifiedReverse = & $adb -s $PlayerSerial reverse --list
    if ($LASTEXITCODE -ne 0 -or
        @($verifiedReverse | Where-Object { $_ -match '(^|\s)tcp:8080\s+tcp:8080$' }).Count -eq 0) {
        throw 'BLOCKED: the explicit Player ADB reverse tunnel could not be verified.'
    }

    $env:API_BASE_URL = 'http://127.0.0.1:8080'
    $env:WS_BASE_URL = 'ws://127.0.0.1:8080/ws'
    Push-Location $appRoot
    try {
        & $flutter test integration_test/module_06a9_player_e2e_test.dart -d $PlayerSerial `
            '--dart-define=BINGO_ENVIRONMENT=qa' `
            "--dart-define-from-file=$secretPath" `
            '--dart-define=API_BASE_URL=http://127.0.0.1:8080' `
            '--dart-define=WS_BASE_URL=ws://127.0.0.1:8080/ws' `
            '--dart-define=BINGO_PLAYER_PURCHASES_ENABLED=false' 2>&1 |
            ForEach-Object {
                $line = [string]$_
                foreach ($sensitive in @($phone, $phoneDigits, $normalizedPhone, $adminEmail, $pin, $adminPassword)) {
                    if (-not [string]::IsNullOrEmpty($sensitive)) { $line = $line.Replace($sensitive, '[REDACTED]') }
                }
                $line
            } | Tee-Object -FilePath $flutterLogPath
        $processExit = $LASTEXITCODE
        $testOutput = @(Get-Content -LiteralPath $flutterLogPath -ErrorAction SilentlyContinue)
    } finally { Pop-Location }

    $snapshotAfter = Get-ReadOnlySnapshot
    $snapshotAfter | ConvertTo-Json -Depth 6 | Set-Content -LiteralPath $afterPath -Encoding utf8
    $accountAfter = Get-AccountStatus $normalizedPhone
    $beforeCounts = @{}; foreach ($item in $snapshotBefore.tableCounts) { $beforeCounts[$item.table] = $item.rowCount }
    $afterCounts = @{}; foreach ($item in $snapshotAfter.tableCounts) { $afterCounts[$item.table] = $item.rowCount }
    $businessTables = @('bingo_rooms','bingo_sessions','bingo_tickets','bingo_draw_events','bingo_win_claims','bingo_prize_entitlements','wallets','wallet_transactions','deposit_accounting_journals','deposit_accounting_journal_lines','wallet_adjustment_accounting_journals','wallet_adjustment_accounting_journal_lines')
    $businessTableCountsUnchanged = $true
    foreach ($table in $businessTables) {
        if ($beforeCounts.ContainsKey($table) -or $afterCounts.ContainsKey($table)) {
            $expectedDelta = if ($table -eq 'bingo_sessions' -and $createdSessionId -gt 0) { 1 } elseif ($table -eq 'bingo_tickets' -and $createdTicketId -gt 0) { 1 } else { 0 }
            if (($afterCounts[$table] - $beforeCounts[$table]) -ne $expectedDelta) { $businessTableCountsUnchanged = $false }
        }
    }
    $oldSessionsBefore = @($snapshotBefore.sessionStates)
    $oldSessionsAfter = @($snapshotAfter.sessionStates | Where-Object { $_ -notmatch "^$createdSessionId\|" })
    $oldTicketsBefore = @($snapshotBefore.ticketRows)
    $oldTicketsAfter = @($snapshotAfter.ticketRows | Where-Object { $_ -notmatch "^$createdTicketId\|" })
    $newSessionRow = @($snapshotAfter.sessionStates | Where-Object { $_ -match "^$createdSessionId\|" }) | Select-Object -First 1
    $testSessionReconciled = $false
    if ($newSessionRow) {
        $sessionParts = ([string]$newSessionRow).Split('|')
        if ($sessionParts.Count -eq 6) {
            $testSessionReconciled = [long]$sessionParts[0] -eq $createdSessionId -and
                [long]$sessionParts[1] -eq $roomId -and $sessionParts[2] -eq $sessionName -and
                $sessionParts[3] -eq 'OPEN' -and [decimal]$sessionParts[4] -eq $roomPrice -and
                $sessionParts[5] -eq $roomCurrency
        }
    }
    $checks = [ordered]@{
        backendHealthUp = $true
        backendPidMatchesListener = $true
        isolatedDatabaseIdentity = $true
        activePlayerConfirmedBefore = ($accountBefore.matchingAccounts -eq 1 -and $accountBefore.status -eq 'ACTIVE' -and $accountBefore.hasPlayerRole)
        playerStatusUnchanged = ($accountBefore.status -eq $accountAfter.status -and $accountBefore.matchingAccounts -eq $accountAfter.matchingAccounts -and $accountBefore.hasPlayerRole -eq $accountAfter.hasPlayerRole)
        playerApiRuntimeDestinationVerified = $false
        playerWebSocketRuntimeDestinationVerified = $false
        businessTableCountsUnchanged = $businessTableCountsUnchanged
        roomStatesUnchanged = (($snapshotBefore.roomStates -join "`n") -eq ($snapshotAfter.roomStates -join "`n"))
        retainedSessionStatesUnchanged = (($oldSessionsBefore -join "`n") -eq ($oldSessionsAfter -join "`n"))
        retainedTicketRowsUnchanged = (($oldTicketsBefore -join "`n") -eq ($oldTicketsAfter -join "`n"))
        testSessionReconciled = $testSessionReconciled
        noTestTicketInserted = (($beforeCounts['bingo_tickets'] - $afterCounts['bingo_tickets']) -eq 0 -and
            (($snapshotBefore.ticketRows -join "`n") -eq ($snapshotAfter.ticketRows -join "`n")))
        walletBalancesUnchanged = ($snapshotBefore.walletBalancesSha256 -eq $snapshotAfter.walletBalancesSha256)
        integrationTestPassed = ($processExit -eq 0)
        cardJourneyBlockedByFinancialSafety = (($testOutput -join "`n") -match 'BLOCKED_BY_DATA: no financially approved Player card exists')
        liveGameJourneyCompleted = (($testOutput -join "`n") -match 'E2E_UI_LIVE_GAME_READY\|')
        liveGameBlockedByRuntime = (($testOutput -join "`n") -match 'BLOCKED_BY_RUNTIME:')
        displayedRoomPriceReconciled = $false
        displayedOpenSessionReconciled = $false
        openSessionDataBlockReported = (($testOutput -join "`n") -match 'BLOCKED_BY_DATA: no existing OPEN session')
    }
    foreach ($line in $testOutput) {
        if ($line -match 'E2E_UI_ROOM\|id=(\d+)\|Price:\s*([0-9]+(?:\.[0-9]+)?)\s+([A-Z]{3})') {
            $uiRoomId = $matches[1]; $uiPrice = [decimal]$matches[2]; $uiCurrency = $matches[3]
            $dbRoom = $snapshotBefore.roomStates | Where-Object { $_ -match "^$uiRoomId\|" } | Select-Object -First 1
            if ($dbRoom) { $dbParts = $dbRoom.Split('|'); if ([decimal]$dbParts[2] -eq $uiPrice -and $dbParts[3] -eq $uiCurrency) { $checks.displayedRoomPriceReconciled = $true } }
        }
        if ($line -match 'E2E_UI_OPEN_SESSION\|id=(\d+)\|roomId=(\d+)\|status=OPEN\|Price:\s*([0-9]+(?:\.[0-9]+)?)\s+([A-Z]{3})') {
            $uiSessionId = $matches[1]; $uiRoomId = $matches[2]; $uiPrice = [decimal]$matches[3]; $uiCurrency = $matches[4]
            $dbSession = $snapshotAfter.sessionStates | Where-Object { $_ -match "^$uiSessionId\|" } | Select-Object -First 1
            if ($dbSession) { $dbParts = $dbSession.Split('|'); if ($dbParts[1] -eq $uiRoomId -and $dbParts[3] -eq 'OPEN' -and [decimal]$dbParts[4] -eq $uiPrice -and $dbParts[5] -eq $uiCurrency) { $checks.displayedOpenSessionReconciled = $true } }
        }
    }
    $runtimeDestinationMarker = @($testOutput | Where-Object {
        $_ -ceq 'E2E_RUNTIME_DESTINATION|api=http://127.0.0.1:8080|websocket=ws://127.0.0.1:8080/ws'
    }).Count -eq 1
    $websocketConnectedMarker = @($testOutput | Where-Object {
        $_ -ceq 'E2E_RUNTIME_WEBSOCKET_CONNECTED|ws=ws://127.0.0.1:8080/ws'
    }).Count -eq 1
    $checks.playerApiRuntimeDestinationVerified = $runtimeDestinationMarker -and
        $processExit -eq 0 -and $checks.activePlayerConfirmedBefore -and
        $checks.displayedRoomPriceReconciled
    $checks.playerWebSocketRuntimeDestinationVerified = $runtimeDestinationMarker -and
        $websocketConnectedMarker -and $processExit -eq 0
    $journeysVerified = $processExit -eq 0 -and $checks.businessTableCountsUnchanged -and
        $checks.retainedSessionStatesUnchanged -and $checks.retainedTicketRowsUnchanged -and
        $checks.testSessionReconciled -and $checks.noTestTicketInserted -and
        $checks.walletBalancesUnchanged -and $checks.playerStatusUnchanged -and
        $checks.playerApiRuntimeDestinationVerified -and
        $checks.playerWebSocketRuntimeDestinationVerified -and
        $checks.displayedRoomPriceReconciled -and $checks.displayedOpenSessionReconciled -and
        $checks.cardJourneyBlockedByFinancialSafety -and
        ($checks.liveGameJourneyCompleted -or $checks.liveGameBlockedByRuntime)
    $status = if (-not $journeysVerified) { 'FAIL' } elseif ($checks.cardJourneyBlockedByFinancialSafety -or $checks.liveGameBlockedByRuntime) { 'PARTIAL' } else { 'PASS' }
    $manifest = [ordered]@{
        runId = $ParentRunId
        parentRunId = $ParentRunId
        attemptId = $AttemptId
        startedAt = $startedAt
        completedAt = (Get-Date).ToString('o')
        overall = $status
        target = [ordered]@{
            backend = 'http://127.0.0.1:8080'
            playerApiBaseUrl = 'http://127.0.0.1:8080'
            playerWebSocketBaseUrl = 'ws://127.0.0.1:8080/ws'
            playerAdbReverse = 'tcp:8080 -> tcp:8080'
            playerAdbReverseVerified = $true
            gatewayEmulatorBackend = 'http://10.0.2.2:8080'
            profile = $backend.profile
            database = $dbIdentity[0]
            mysqlIdentity = $dbIdentity[1]
            mysqlPort = [int]$dbIdentity[2]
            backendPid = [int]$backend.processId
            backendSourceCommit = [string]$backend.sourceCommit
            backendSourceSha256 = [string]$backend.sourceSha256
            playerRuntimeSourceSha256 = Get-LocalQaPlayerRuntimeSourceFingerprint -RepositoryRoot $repoRoot
            emulator = $PlayerSerial
            purchaseFlag = $false
        }
        playerAccount = $accountBefore
        checks = $checks
        flutterExitCode = $processExit
        artifacts = [ordered]@{ before = $beforePath; after = $afterPath; flutterLog = $flutterLogPath; fixture = $fixturePath }
        note = 'No credential, phone, token, or account identifier is written to this manifest.'
    }
    $manifest | ConvertTo-Json -Depth 8 | Set-Content -LiteralPath $manifestPath -Encoding utf8
    Write-Host "Module 06A-9 $status. Evidence manifest: $manifestPath"
    if ($status -eq 'FAIL') { exit 1 }
} catch {
    $reason = $_.Exception.Message
    $classification = if ($reason -match '^BLOCKED:') { 'BLOCKED' } else { 'FAIL' }
    $failureManifest = [ordered]@{
        runId = $ParentRunId
        parentRunId = $ParentRunId
        attemptId = $AttemptId
        startedAt = $startedAt
        completedAt = (Get-Date).ToString('o')
        overall = $classification
        reason = $reason
        backendPid = if ($backend) { $backend.processId } else { $null }
        createdSessionId = if ($createdSessionId -gt 0) { $createdSessionId } else { $null }
        createdTicketId = if ($createdTicketId -gt 0) { $createdTicketId } else { $null }
        artifacts = [ordered]@{ before = if (Test-Path $beforePath) { $beforePath } else { $null }; after = if (Test-Path $afterPath) { $afterPath } else { $null }; flutterLog = if (Test-Path $flutterLogPath) { $flutterLogPath } else { $null }; fixture = if (Test-Path $fixturePath) { $fixturePath } else { $null } }
    }
    $null = New-Item -ItemType Directory -Path $evidenceDir -Force
    $null = New-Item -ItemType Directory -Path $rawEvidenceDir -Force
    $failureManifest | ConvertTo-Json -Depth 6 | Set-Content -LiteralPath $manifestPath -Encoding utf8
    Write-Error "${classification}: $reason`nEvidence manifest: $manifestPath"
    exit 1
} finally {
    Remove-Item Env:\MYSQL_PWD -ErrorAction SilentlyContinue
    Remove-Item Env:\API_BASE_URL -ErrorAction SilentlyContinue
    Remove-Item Env:\WS_BASE_URL -ErrorAction SilentlyContinue
    if ($playerTunnelCreated) {
        & $adb -s $PlayerSerial reverse --remove tcp:8080 | Out-Null
        if ($LASTEXITCODE -ne 0) { Write-Warning 'Failed to remove the Player reverse tunnel created by this run.' }
    }
    if ($secretDir -and (Test-Path -LiteralPath $secretDir)) { Remove-Item -LiteralPath $secretDir -Recurse -Force }
    if ($securePin) { $securePin.Dispose() }
    if ($secureAdminPassword) { $secureAdminPassword.Dispose() }
    if ($mysqlSecurePassword) { $mysqlSecurePassword.Dispose() }
    $pin = $null
    $adminPassword = $null
    $adminToken = $null
    $phone = $null
    $normalizedPhone = $null
    $settings = $null
    $mysqlPassword = $null
    $mysqlUser = $null
    foreach ($name in $readOnlyCredentialEnvironmentNames) {
        [Environment]::SetEnvironmentVariable($name, $null, 'Process')
    }
    if ($null -ne $suspendedReadOnlyCredentialEnvironment) {
        Restore-LocalQaReadOnlyCredentialEnvironment `
            -SavedEnvironment $suspendedReadOnlyCredentialEnvironment
    }
}
