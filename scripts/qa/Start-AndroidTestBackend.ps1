[CmdletBinding()]
param(
    [int]$Port = 8080,
    [string]$MySqlUsername,
    [Alias('ParentRunId')]
    [string]$RunId,
    [string]$RestartOwnedRunId,
    [switch]$ProvisionAndroidTestFixtures,
    [switch]$StopOnly
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$backendRoot = Join-Path $repoRoot 'bingo-backend'
$envFile = Join-Path $backendRoot '.env.test'
$testResources = Join-Path $backendRoot 'src\test\resources'
$evidenceRoot = Join-Path $repoRoot 'test-results\qa-runs'
$policyModule = Join-Path $PSScriptRoot 'AndroidTestBackendPolicy.psm1'
Import-Module $policyModule -Force
Import-Module (Join-Path $PSScriptRoot 'LocalAndroidTestDatabaseBootstrap.psm1') -Force

$backendLifecycleLock = Open-AndroidTestBackendLifecycleLock
trap {
    $lifecycleError = $_
    if ($null -ne $backendLifecycleLock) {
        $backendLifecycleLock.Dispose()
        $backendLifecycleLock = $null
    }
    Write-Error -Message "Backend lifecycle aborted: $($lifecycleError.Exception.Message)" -ErrorAction Continue
    throw $lifecycleError.Exception
}

$identity = [System.Security.Principal.WindowsIdentity]::GetCurrent()
if ($identity.Name -match 'CodexSandboxOffline') {
    throw 'Run this script from the normal VS Code PowerShell terminal under your Windows user account.'
}
if ($identity.Name -notmatch '\\16414$' -or $env:USERPROFILE -cne 'C:\Users\16414') {
    throw 'Run this launcher as EQUAR-DELL-XPS1\16414 with USERPROFILE C:\Users\16414.'
}
if ($Port -ne 8080) { throw 'The isolated Android-test backend must use port 8080.' }
if ($StopOnly -and [string]::IsNullOrWhiteSpace($RestartOwnedRunId)) {
    throw 'StopOnly requires the exact positively identified prior QA run ID.'
}
if ($StopOnly -and $ProvisionAndroidTestFixtures) {
    throw 'StopOnly cannot be combined with fixture provisioning.'
}
if (-not (Test-Path -LiteralPath $envFile)) { throw 'Ignored bingo-backend/.env.test is missing.' }
if (-not (Test-Path -LiteralPath $testResources)) { throw 'Backend test profile resources are missing.' }

$runBase = 'QA_PLATFORM_' + (Get-Date -Format 'yyyyMMdd_HHmmss')
$isOrchestratorRun = -not [string]::IsNullOrWhiteSpace($RunId)
if ([string]::IsNullOrWhiteSpace($RunId)) {
    $RunId = $runBase
    $suffix = 1
    while ((Test-Path -LiteralPath (Join-Path $evidenceRoot $RunId)) -or
        (Test-Path -LiteralPath (Join-Path $repoRoot "test-results\qa-runs\$RunId"))) {
        $suffix++
        $RunId = '{0}_{1:D2}' -f $runBase, $suffix
    }
} elseif ($RunId -notmatch '^QA_PLATFORM_\d{8}_\d{6}(?:_\d{2})?$') {
    throw 'The parent QA run ID is malformed.'
}
$runEvidenceDir = Join-Path $evidenceRoot $RunId
$runRuntimeDir = Join-Path $env:TEMP "bingo-platform-$RunId"
$identityFile = Join-Path $runEvidenceDir 'backend-identity.json'
$runManifestPath = Join-Path $runEvidenceDir 'run-manifest.json'
if ($isOrchestratorRun -and -not (Test-Path -LiteralPath $runManifestPath -PathType Leaf)) {
    throw 'An explicitly assigned parent run must have a run-manifest.json from its orchestrator preflight.'
}
$sourceBaseline = Get-AndroidTestQaSourceFingerprint -RepositoryRoot $repoRoot
$sourceShaBeforeBuild = Get-AndroidTestBackendSourceFingerprint -RepositoryRoot $repoRoot
if (Test-Path -LiteralPath $runManifestPath -PathType Leaf) {
    $runManifest = Get-Content -LiteralPath $runManifestPath -Raw | ConvertFrom-Json
    if ([string]$runManifest.runId -cne $RunId -or
        [string]$runManifest.sourceCommit -cne $sourceBaseline.SourceCommit -or
        [string]$runManifest.sourceFingerprint -cne $sourceBaseline.Fingerprint -or
        [string]$runManifest.backendSourceFingerprint -cne $sourceShaBeforeBuild) {
        throw 'Parent QA run manifest does not match the current source baseline.'
    }
} elseif (Test-Path -LiteralPath $runEvidenceDir) {
    throw 'Refusing to attach a new parent run identity to existing evidence without its original manifest.'
}
if (-not (Test-Path -LiteralPath $runManifestPath)) {
    New-Item -ItemType Directory -Path $runEvidenceDir -Force | Out-Null
    $generatedManifest = [ordered]@{
        runId = $RunId
        sourceCommit = $sourceBaseline.SourceCommit
        sourceFingerprint = $sourceBaseline.Fingerprint
        backendSourceFingerprint = $sourceShaBeforeBuild
        createdAt = (Get-Date).ToString('o')
    }
    [System.IO.File]::WriteAllText(
        $runManifestPath,
        ($generatedManifest | ConvertTo-Json -Depth 4) + [Environment]::NewLine,
        [System.Text.UTF8Encoding]::new($false)
    )
}
$runManifest = Get-Content -LiteralPath $runManifestPath -Raw | ConvertFrom-Json
$readinessFiles = @(
    Get-ChildItem -LiteralPath $runEvidenceDir -Filter 'readiness.json' -File -Recurse -ErrorAction SilentlyContinue |
        Sort-Object LastWriteTimeUtc -Descending
)
if ($readinessFiles.Count -eq 0) {
    throw 'A current-run readiness report is required before backend startup, reuse, or shutdown.'
}
$readinessReport = Get-Content -LiteralPath $readinessFiles[0].FullName -Raw | ConvertFrom-Json
$null = Assert-AndroidTestFunctionalParentRunReadiness `
    -ParentRunId $RunId -RunManifest $runManifest -ReadinessReport $readinessReport `
    -CurrentSourceCommit $sourceBaseline.SourceCommit `
    -CurrentSourceFingerprint $sourceBaseline.Fingerprint

$existingListeners = @(Get-AndroidTestTcpListenerPids -Port $Port)
if ($StopOnly -and $existingListeners.Count -ne 1) {
    throw 'StopOnly requires exactly one existing local backend listener.'
}
if ($existingListeners.Count -gt 0) {
    $existingIdentity = $null
    $existingVerification = $null
    try {
        $existingVerification = Get-VerifiedAndroidTestBackendIdentity `
            -RepositoryRoot $repoRoot -ExpectedRunId $RunId
        $existingIdentity = $existingVerification.Identity
    } catch {
        if ([string]::IsNullOrWhiteSpace($RestartOwnedRunId)) {
            throw 'Port 8080 is occupied by a backend that is not verified for this parent run. No process was changed.'
        }
        $existingVerification = Get-VerifiedAndroidTestBackendIdentity `
            -RepositoryRoot $repoRoot -ExpectedRunId $RestartOwnedRunId `
            -AllowPriorSourceForShutdown
        $existingIdentity = $existingVerification.Identity
    }
    $lifecycleDecision = Get-AndroidTestBackendLifecycleDecision `
        -ParentRunId $RunId -ListenerPresent $true `
        -ExistingRunId ([string]$existingIdentity.runId) `
        -ExistingIdentityVerified $true -RestartOwnedRunId $RestartOwnedRunId
    if ($lifecycleDecision -ceq 'REUSE') {
        Write-Host "Reusing verified Android-test backend for parent run $RunId (PID $($existingIdentity.processId))."
        $backendLifecycleLock.Dispose()
        $backendLifecycleLock = $null
        return
    }
    if ($lifecycleDecision -cne 'RESTART') {
        throw 'Occupied backend lifecycle decision was not safe to execute.'
    }
    if (Test-Path -LiteralPath $identityFile) {
        throw 'The parent run already contains backend identity evidence; refusing to replace or overwrite it.'
    }

    $currentVerification = Get-VerifiedAndroidTestBackendIdentity `
        -RepositoryRoot $repoRoot -ExpectedRunId $RestartOwnedRunId `
        -AllowPriorSourceForShutdown
    $currentListeners = @(Get-AndroidTestTcpListenerPids -Port $Port)
    $currentProcess = Get-Process -Id ([int]$currentVerification.Identity.processId) -ErrorAction Stop
    if ($currentListeners.Count -ne 1 -or
        [int]$currentListeners[0] -ne [int]$currentVerification.Identity.processId -or
        [string]$currentProcess.Path -cne [string]$currentVerification.Identity.javaExecutable -or
        [Math]::Abs(($currentProcess.StartTime.ToUniversalTime() -
            (ConvertTo-AndroidTestEvidenceTimestamp $currentVerification.Identity.processStartedAt).UtcDateTime).TotalSeconds) -gt 2) {
        throw 'Backend process identity changed during authorized shutdown verification; no process was stopped.'
    }
    Stop-Process -Id $currentProcess.Id -ErrorAction Stop
    for ($attempt = 0; $attempt -lt 30; $attempt++) {
        Start-Sleep -Seconds 1
        if (-not (Get-Process -Id $currentProcess.Id -ErrorAction SilentlyContinue)) { break }
    }
    if (Get-Process -Id $currentProcess.Id -ErrorAction SilentlyContinue) {
        throw 'The verified prior-run backend did not stop; startup was not attempted.'
    }
    $remainingListeners = @(Get-AndroidTestTcpListenerPids -Port $Port)
    if ($remainingListeners.Count -gt 0) {
        throw 'Port 8080 was claimed after authorized shutdown; no replacement backend was started.'
    }
    if ($StopOnly) {
        $stopIdentityPath = Join-Path $runEvidenceDir 'backend-stop-identity.json'
        if (Test-Path -LiteralPath $stopIdentityPath) {
            throw 'The parent run already contains stop evidence; refusing to overwrite it.'
        }
        $stopIdentity = [ordered]@{
            runId = $RunId
            parentRunId = $RunId
            operation = 'guarded-stop-only'
            stoppedRunId = [string]$currentVerification.Identity.runId
            processId = [int]$currentVerification.Identity.processId
            processStartedAt = [string]$currentVerification.Identity.processStartedAt
            priorSourceCommit = [string]$currentVerification.Identity.sourceCommit
            priorArtifactSha256 = [string]$currentVerification.Identity.artifactSha256
            sourceCommit = $sourceBaseline.SourceCommit
            sourceFingerprint = $sourceBaseline.Fingerprint
            stoppedAt = [DateTimeOffset]::UtcNow.ToString('o')
            listenerAbsentAfterStop = $true
        }
        [System.IO.File]::WriteAllText(
            $stopIdentityPath,
            ($stopIdentity | ConvertTo-Json -Depth 4) + [Environment]::NewLine,
            [System.Text.UTF8Encoding]::new($false)
        )
        Write-Host "Guarded stop verified: stopped only PID $($currentVerification.Identity.processId) from run $($currentVerification.Identity.runId)."
        Write-Host "Stop evidence: $stopIdentityPath. No replacement backend was started."
        $backendLifecycleLock.Dispose()
        $backendLifecycleLock = $null
        return
    }
}
if (Test-Path -LiteralPath $identityFile) {
    throw 'The parent run already contains backend identity evidence but no reusable listener; preserve it and use a new parent run.'
}

# Android SDK configuration is derived from the interactive Windows profile.
$sdk = Join-Path $env:USERPROFILE 'AppData\Local\Android\Sdk'
$env:ANDROID_HOME = $sdk
$env:ANDROID_SDK_ROOT = $sdk
$env:ANDROID_USER_HOME = Join-Path $env:USERPROFILE '.android'
$env:ANDROID_EMULATOR_HOME = $env:ANDROID_USER_HOME
$env:ANDROID_AVD_HOME = Join-Path $env:ANDROID_USER_HOME 'avd'
$env:Path = "$sdk\platform-tools;$sdk\emulator;C:\src\flutter\bin;$env:Path"

$adb = Join-Path $sdk 'platform-tools\adb.exe'
$flutter = 'C:\src\flutter\bin\flutter.bat'
if (Test-Path -LiteralPath $adb) {
    $adbList = & $adb devices -l 2>&1
    if (($adbList -join "`n") -match '(?m)^emulator-5554\s+device\b') {
        Write-Host 'Android emulator-5554: detected.'
    } else {
        Write-Warning 'Android emulator-5554 was not detected. Admin-only checks may still run.'
    }
} else {
    Write-Warning 'Android SDK platform-tools was not found. Admin-only checks may still run.'
}
if (Test-Path -LiteralPath $flutter) {
    $flutterList = & $flutter devices 2>&1
    if (($flutterList -join "`n") -match 'emulator-5554') {
        Write-Host 'Flutter emulator-5554: detected.'
    } else {
        Write-Warning 'Flutter did not report emulator-5554. Admin-only checks may still run.'
    }
}

# Load the isolated test connection values without displaying their contents.
$settings = @{}
foreach ($line in Get-Content -LiteralPath $envFile) {
    if ($line -match '^\s*([A-Za-z0-9_]+)=(.*)\s*$') {
        $settings[$matches[1]] = $matches[2].Trim().Trim('"').Trim("'")
    }
}
foreach ($key in @('BINGO_TEST_MYSQL_URL', 'BINGO_TEST_MYSQL_USERNAME')) {
    if (-not $settings.ContainsKey($key) -or [string]::IsNullOrWhiteSpace($settings[$key])) {
        throw "Required isolated database setting is missing: $key"
    }
}
$null = Assert-AndroidTestDatasource -JdbcUrl $settings.BINGO_TEST_MYSQL_URL

$configuredUsername = [string]$settings.BINGO_TEST_MYSQL_USERNAME
if (-not [string]::IsNullOrWhiteSpace($MySqlUsername)) {
    $mysqlUser = $MySqlUsername.Trim()
} else {
    $mysqlUser = $configuredUsername
}
if ($mysqlUser -notmatch '^[A-Za-z0-9_]+$') { throw 'MySQL username contains unsupported characters.' }
if ($mysqlUser -ieq 'root') { throw 'The functional QA backend requires a scoped, non-root MySQL account.' }

$mysqlPassword = [string]$settings['BINGO_TEST_MYSQL_PASSWORD']
if ((-not [string]::IsNullOrWhiteSpace($MySqlUsername) -and $mysqlUser -cne $configuredUsername) -or
    [string]::IsNullOrWhiteSpace($mysqlPassword)) {
    $securePassword = Read-Host "Enter the local MySQL password for $mysqlUser" -AsSecureString
    $passwordPointer = [IntPtr]::Zero
    try {
        $passwordPointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($securePassword)
        $mysqlPassword = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($passwordPointer)
    } finally {
        if ($passwordPointer -ne [IntPtr]::Zero) { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($passwordPointer) }
        $securePassword.Dispose()
    }
}
if ([string]::IsNullOrWhiteSpace($mysqlPassword)) {
    throw 'MySQL password is missing; set it in ignored .env.test or select another username and enter it securely.'
}

$fixtureSettings = @{}
$git = Get-Command git.exe -ErrorAction Stop
if ($ProvisionAndroidTestFixtures) {
    $appSecretsPath = Join-Path $repoRoot 'bingo-player\e2e-secrets.json'
    $adminSecretsPath = Join-Path $repoRoot 'bingo-admin\.env.qa'
    foreach ($path in @($appSecretsPath, $adminSecretsPath)) {
        if (-not (Test-Path -LiteralPath $path)) {
            throw 'Fixture provisioning requires existing ignored local Player and Admin configuration files.'
        }
        $relativePath = $path.Substring($repoRoot.Length).TrimStart('\').Replace('\', '/')
        & $git.Source -C $repoRoot check-ignore -q $relativePath
        if ($LASTEXITCODE -ne 0) {
            throw 'Fixture provisioning refused because a local credential file is not ignored by Git.'
        }
    }

    try {
        $fixtureSettings.Player = Get-Content -LiteralPath $appSecretsPath -Raw | ConvertFrom-Json
    } catch {
        throw 'Fixture provisioning local Player configuration is invalid.'
    }
    $adminSettings = @{}
    foreach ($line in Get-Content -LiteralPath $adminSecretsPath) {
        if ($line -match '^\s*([A-Za-z0-9_]+)=(.*)\s*$') {
            $adminSettings[$matches[1]] = $matches[2].Trim().Trim('"').Trim("'")
        }
    }
    $fixtureSettings.Admin = $adminSettings
    foreach ($key in @('BINGO_QA_PLAYER_001_PHONE', 'BINGO_QA_PLAYER_001_PIN')) {
        if ([string]::IsNullOrWhiteSpace([string]$fixtureSettings.Player.$key)) {
            throw 'Fixture provisioning local Player configuration is incomplete.'
        }
    }
    foreach ($key in @('BINGO_ANDROID_TEST_ADMIN_PHONE', 'BINGO_E2E_ADMIN_EMAIL', 'BINGO_E2E_ADMIN_PASSWORD')) {
        if ([string]::IsNullOrWhiteSpace([string]$fixtureSettings.Admin[$key])) {
            throw 'Fixture provisioning local Admin configuration is incomplete.'
        }
    }
}

$mysqlCommand = Get-Command mysql.exe -ErrorAction Stop
$mysqlIdentity = $null
$env:MYSQL_PWD = $mysqlPassword
try {
    $identityRow = & $mysqlCommand.Source --protocol=TCP --host=127.0.0.1 --port=3306 --user=$mysqlUser --database=bingo_qa_test --batch --raw --skip-column-names --execute 'SELECT DATABASE(), CURRENT_USER(), @@hostname, @@port'
    if ($LASTEXITCODE -ne 0) { throw 'Read-only MySQL identity query failed.' }
    $mysqlIdentity = Assert-AndroidTestMysqlIdentity -IdentityRow ([string]($identityRow | Select-Object -First 1)) -ConfiguredUsername $mysqlUser

    $grants = & $mysqlCommand.Source --protocol=TCP --host=127.0.0.1 --port=3306 --user=$mysqlUser --database=bingo_qa_test --batch --raw --skip-column-names --execute 'SHOW GRANTS FOR CURRENT_USER()'
    if ($LASTEXITCODE -ne 0 -or -not $grants) { throw 'Read-only MySQL grant query failed.' }
    $accountParts = $mysqlIdentity.CurrentUser -split '@', 2
    if ($accountParts.Count -ne 2 -or $accountParts[0] -cne $mysqlUser) {
        throw 'Refusing startup: authenticated QA application account could not be parsed.'
    }
    Assert-AndroidTestBootstrapApplicationGrants -Grants @($grants) `
        -Username $mysqlUser -HostName $accountParts[1]

    $flywayHistorySql = Get-LocalQaFlywayHistorySql -Lane Functional
    $flywayRows = & $mysqlCommand.Source --protocol=TCP --host=127.0.0.1 --port=3306 --user=$mysqlUser --database=bingo_qa_test --batch --raw --skip-column-names --execute $flywayHistorySql
    if ($LASTEXITCODE -ne 0 -or @($flywayRows).Count -eq 0) { throw 'Could not read the complete Flyway schema history.' }
} finally {
    Remove-Item Env:\MYSQL_PWD -ErrorAction SilentlyContinue
}

$migrationRoot = Join-Path $backendRoot 'src\main\resources\db\migration'
$migrationDirectories = @(
    (Join-Path $migrationRoot 'common'),
    (Join-Path $migrationRoot 'test'),
    (Join-Path $migrationRoot 'history-release')
)
foreach ($migrationDirectory in $migrationDirectories) {
    if (-not (Test-Path -LiteralPath $migrationDirectory -PathType Container)) {
        throw 'Required android-test Flyway migration location is missing.'
    }
}
$migrationVersions = foreach ($migrationDirectory in $migrationDirectories) {
    Get-ChildItem -LiteralPath $migrationDirectory -File -Recurse |
        ForEach-Object { if ($_.Name -match '^V(\d+(?:\.\d+)*)__') { $matches[1] } }
}
$sourceFlyway = Get-LocalQaFlywayVersionMaximum -Versions ([string[]]$migrationVersions)
$flywayValidation = Assert-LocalQaFlywayHistory -Rows $flywayRows -Lane Functional `
    -SourceVersions ([string[]]$migrationVersions) -ExpectedVersion ([string]$sourceFlyway)
$dbFlyway = $flywayValidation.CurrentVersion

$commit = & $git.Source -c safe.directory=D:/GitHub/bingo-platform -C $repoRoot rev-parse HEAD
if ($LASTEXITCODE -ne 0) { throw 'Could not identify the checked-out source revision.' }

$stdoutLog = Join-Path $runRuntimeDir 'backend.stdout.log'
$stderrLog = Join-Path $runRuntimeDir 'backend.stderr.log'
New-Item -ItemType Directory -Path $runEvidenceDir -Force | Out-Null
New-Item -ItemType Directory -Path $runRuntimeDir -Force | Out-Null
$buildDirectory = Join-Path $runRuntimeDir 'build'
New-Item -ItemType Directory -Path $buildDirectory -Force | Out-Null
$mavenSettingsFile = Join-Path $env:USERPROFILE '.m2\settings.xml'
$activeSid = [Security.Principal.WindowsIdentity]::GetCurrent().User.Value
$profileOwner = [Security.Principal.NTAccount]::new((Get-Acl -LiteralPath $env:USERPROFILE).Owner)
$profileOwnerSid = $profileOwner.Translate([Security.Principal.SecurityIdentifier]).Value
if ($activeSid -eq $profileOwnerSid) {
    $mavenSettingsFile = Join-Path $env:USERPROFILE '.m2\settings.xml'
} else {
    # A separate process token cannot write to the normal user's Maven cache.
    # Give this invocation its own repository through supported Maven settings.
    $mavenSettingsFile = Join-Path $buildDirectory 'maven-settings.xml'
    $sandboxRepository = Join-Path $repoRoot '.tmp\maven-repository'
    $settingsXml = [xml]'<settings xmlns="http://maven.apache.org/SETTINGS/1.2.0"><localRepository></localRepository></settings>'
    $settingsXml.settings.localRepository = $sandboxRepository
    $settingsXml.Save($mavenSettingsFile)
}
$javaCommand = Get-Command java.exe -ErrorAction Stop
$javaHome = Split-Path -Parent (Split-Path -Parent $javaCommand.Source)
$javaExecutable = Join-Path $javaHome 'bin\java.exe'
$javaVersionOutput = & $javaExecutable -version 2>&1 | Out-String
if ($javaVersionOutput -notmatch 'version "25(?:\.|")' -or
    -not (Test-Path -LiteralPath (Join-Path $javaHome 'bin\javac.exe') -PathType Leaf)) {
    throw 'The guarded backend build requires an installed JDK 25; no global Java configuration was changed.'
}
$previousJavaHome = [Environment]::GetEnvironmentVariable('JAVA_HOME', 'Process')
$previousPath = [Environment]::GetEnvironmentVariable('PATH', 'Process')
$env:JAVA_HOME = $javaHome
$env:PATH = "$javaHome\bin;$previousPath"
Push-Location $backendRoot
try {
    & mvn --settings $mavenSettingsFile "-Dbingo.build.directory=$buildDirectory" -DskipTests package
    if ($LASTEXITCODE -ne 0) { throw 'Backend package build failed. No tests were run.' }
} finally {
    Pop-Location
    if ($null -eq $previousJavaHome) {
        Remove-Item Env:\JAVA_HOME -ErrorAction SilentlyContinue
    } else {
        $env:JAVA_HOME = $previousJavaHome
    }
    $env:PATH = $previousPath
}
$sourceSha256 = Get-AndroidTestBackendSourceFingerprint -RepositoryRoot $repoRoot
if ($sourceSha256 -ne $sourceShaBeforeBuild) {
    throw 'Backend source changed during packaging; refusing to start an artifact with an unverified source fingerprint.'
}

$jar = Get-ChildItem -LiteralPath $buildDirectory -Filter 'bingo-backend-*.jar' -File |
    Where-Object { $_.Name -notmatch 'original|sources|javadoc' } |
    Sort-Object LastWriteTime -Descending | Select-Object -First 1
if (-not $jar) { throw 'Packaged backend JAR was not found.' }
$jarHash = (Get-FileHash -LiteralPath $jar.FullName -Algorithm SHA256).Hash
$resourceUri = ([Uri]::new((Join-Path $testResources 'qa-functional-overrides.yml'))).AbsoluteUri

$env:BINGO_TEST_MYSQL_URL = $settings.BINGO_TEST_MYSQL_URL
$env:BINGO_TEST_MYSQL_USERNAME = $mysqlUser
$env:BINGO_TEST_MYSQL_PASSWORD = $mysqlPassword
$env:BINGO_QA_BUILD_COMMIT = ($commit | Select-Object -First 1).Trim()
$env:BINGO_QA_BUILD_SHA256 = $jarHash
$env:BINGO_QA_BUILD_SOURCE_SHA256 = $sourceSha256
if ($ProvisionAndroidTestFixtures) {
    $env:BINGO_ANDROID_TEST_FIXTURES_CONFIRMATION = 'bingo_qa_test'
    $env:BINGO_QA_PLAYER_001_PHONE = [string]$fixtureSettings.Player.BINGO_QA_PLAYER_001_PHONE
    $env:BINGO_QA_PLAYER_001_PIN = [string]$fixtureSettings.Player.BINGO_QA_PLAYER_001_PIN
    $env:BINGO_ANDROID_TEST_ADMIN_PHONE = [string]$fixtureSettings.Admin['BINGO_ANDROID_TEST_ADMIN_PHONE']
    $env:BINGO_E2E_ADMIN_EMAIL = [string]$fixtureSettings.Admin['BINGO_E2E_ADMIN_EMAIL']
    $env:BINGO_E2E_ADMIN_PASSWORD = [string]$fixtureSettings.Admin['BINGO_E2E_ADMIN_PASSWORD']
}

$args = @(
    '-jar', "`"$($jar.FullName)`"",
    "--spring.config.additional-location=$resourceUri",
    '--spring.profiles.active=qa',
    '--app.qa.lane=local-functional',
    '--server.address=127.0.0.1',
    "--server.port=$Port",
    '--app.jobs.enabled=false',
    '--spring.task.scheduling.enabled=false',
    '--app.jobs.live-draw-enabled=false',
    '--app.jobs.scheduled-session-start-enabled=false',
    '--app.jobs.policy-activation-enabled=false',
    '--app.jobs.automatic-claim-sweep-enabled=false',
    '--app.jobs.unclaimed-win-report-enabled=false',
    '--app.reporting.schedules-enabled=false',
    '--app.payment-gateway.matching-recovery-enabled=false',
    '--app.payment-gateway.financial-reconciliation-enabled=false',
    '--app.payment-gateway.retention-enabled=false',
    '--app.qa.test-runtime-identity-reporting-enabled=true',
    '--app.wallet.deposit-simulation-enabled=false',
    '--app.wallet.adjustment-simulation-enabled=false',
    '--app.qa.synthetic-financial-tests-enabled=false',
    '--spring.mail.host=127.0.0.1',
    '--spring.mail.port=1025',
    '--spring.mail.username=',
    '--spring.mail.password=',
    '--spring.mail.properties.mail.smtp.auth=false',
    '--spring.mail.properties.mail.smtp.starttls.enable=false',
    '--spring.mail.properties.mail.smtp.starttls.required=false',
    '--app.notifications.scheduled-dispatch-enabled=false',
    '--app.notifications.game-reminders-enabled=false',
    '--app.notifications.external-delivery-enabled=false',
    '--app.notifications.fcm.enabled=false',
    '--app.email.provider=smtp',
    '--spring.flyway.locations=classpath:db/migration/common,classpath:db/migration/test,classpath:db/migration/history-release',
    '--CORS_ALLOWED_ORIGINS=http://127.0.0.1:5174',
    "--app.qa.android-test-fixtures-bootstrap-enabled=$($ProvisionAndroidTestFixtures.IsPresent.ToString().ToLowerInvariant())",
    '--spring.jpa.hibernate.ddl-auto=validate',
    '--spring.flyway.clean-disabled=true',
    '--spring.flyway.validate-on-migrate=true'
)
try {
    $verifierEnvironmentNames = @(
        'BINGO_QA_READONLY_MYSQL_URL', 'BINGO_QA_READONLY_MYSQL_USERNAME',
        'BINGO_QA_READONLY_MYSQL_PASSWORD', 'BINGO_QA_MAVEN_READONLY_MYSQL_URL',
        'BINGO_QA_MAVEN_READONLY_MYSQL_USERNAME', 'BINGO_QA_MAVEN_READONLY_MYSQL_PASSWORD'
    )
    $savedVerifierEnvironment = @{}
    foreach ($name in $verifierEnvironmentNames) {
        $savedVerifierEnvironment[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
        Remove-Item -Path "Env:\$name" -ErrorAction SilentlyContinue
    }
    $process = Start-Process -FilePath $javaExecutable -ArgumentList $args -WorkingDirectory $backendRoot -WindowStyle Hidden -PassThru -RedirectStandardOutput $stdoutLog -RedirectStandardError $stderrLog
} finally {
    foreach ($name in $verifierEnvironmentNames) {
        [Environment]::SetEnvironmentVariable($name, $savedVerifierEnvironment[$name], 'Process')
    }
    Remove-Item Env:\BINGO_TEST_MYSQL_PASSWORD -ErrorAction SilentlyContinue
    foreach ($key in @(
        'BINGO_ANDROID_TEST_FIXTURES_CONFIRMATION', 'BINGO_QA_PLAYER_001_PHONE',
        'BINGO_QA_PLAYER_001_PIN', 'BINGO_ANDROID_TEST_ADMIN_PHONE',
        'BINGO_E2E_ADMIN_EMAIL', 'BINGO_E2E_ADMIN_PASSWORD',
        'BINGO_QA_BUILD_SOURCE_SHA256'
    )) {
        Remove-Item -Path "Env:\$key" -ErrorAction SilentlyContinue
    }
    $mysqlPassword = $null
    $settings['BINGO_TEST_MYSQL_PASSWORD'] = $null
}

$identityPattern = 'QA_TEST_RUNTIME_IDENTITY .*profiles=qa lane=local-functional database=bingo_qa_test jdbcHost=127\.0\.0\.1 jdbcPort=3306 flyway=' + [regex]::Escape([string]$dbFlyway) + ' '
$verified = $false
$runtimeJobSettings = $null
$runtimeSettingsValidationFailed = $false
for ($attempt = 0; $attempt -lt 90; $attempt++) {
    Start-Sleep -Seconds 1
    if ($process.HasExited) { break }
    $captured = @()
    if (Test-Path -LiteralPath $stdoutLog) { $captured += Get-Content -LiteralPath $stdoutLog -ErrorAction SilentlyContinue }
    if (Test-Path -LiteralPath $stderrLog) { $captured += Get-Content -LiteralPath $stderrLog -ErrorAction SilentlyContinue }
    $jobSettingsLine = [string]($captured | Where-Object {
        $_ -match 'QA_TEST_RUNTIME_JOB_SETTINGS \{.*\}$'
    } | Select-Object -First 1)
    $jobSettingsMatch = [regex]::Match($jobSettingsLine, 'QA_TEST_RUNTIME_JOB_SETTINGS (?<json>\{.*\})$')
    if ($jobSettingsMatch.Success) {
        try {
            $runtimeJobSettings = $jobSettingsMatch.Groups['json'].Value | ConvertFrom-Json
            $null = Assert-AndroidTestScheduledJobsDisabled -Settings $runtimeJobSettings
            if ([string]$runtimeJobSettings.sourceCommit -cne ([string]$commit).Trim() -or
                [string]$runtimeJobSettings.artifactSha256 -cne $jarHash -or
                [string]$runtimeJobSettings.sourceSha256 -cne $sourceSha256) {
                throw 'Runtime scheduled-job evidence does not match the launched source and artifact.'
            }
        } catch {
            $runtimeJobSettings = $null
            $runtimeSettingsValidationFailed = $true
            break
        }
    }
    if (($captured -join "`n") -match $identityPattern -and $null -ne $runtimeJobSettings) {
        try {
            $health = Invoke-RestMethod -Uri "http://127.0.0.1:$Port/actuator/health" -TimeoutSec 3
            if ($health.status -eq 'UP') { $verified = $true; break }
        } catch { }
    }
}

if (-not $verified) {
    if (-not $process.HasExited) { Stop-Process -Id $process.Id -Force }
    $failureReason = if ($runtimeSettingsValidationFailed) {
        'Backend reported unsafe or malformed state-changing scheduler settings.'
    } else {
        'Backend identity/health verification failed.'
    }
    throw "$failureReason Preserve the run logs at $runRuntimeDir; do not run E2E until reviewed."
}

$process = Get-Process -Id $process.Id -ErrorAction Stop
$currentCommit = ([string]($commit | Select-Object -First 1)).Trim()
$status = [ordered]@{
    runId = $runId
    parentRunId = $runId
    verifiedAt = (Get-Date).ToString('o')
    profile = 'qa'
    qaLane = 'local-functional'
    database = 'bingo_qa_test'
    jdbcHost = '127.0.0.1'
    jdbcPort = 3306
    flyway = [int]$dbFlyway
    mysqlUsername = $mysqlUser
    mysqlAuthenticatedIdentity = $mysqlIdentity.CurrentUser
    backendUrl = "http://127.0.0.1:$Port"
    emulatorBackendUrl = "http://10.0.2.2:$Port"
    adminOrigin = 'http://127.0.0.1:5174'
    bindAddress = '127.0.0.1'
    drawScheduler = 'disabled'
    financialPostingAndSimulation = 'disabled'
    runtimeJobSettings = $runtimeJobSettings
    processId = $process.Id
    processStartedAt = $process.StartTime.ToUniversalTime().ToString('o')
    javaExecutable = (Get-Process -Id $process.Id -ErrorAction Stop).Path
    ownerSid = [System.Security.Principal.WindowsIdentity]::GetCurrent().User.Value
    artifactPath = $jar.FullName
    sourceCommit = $currentCommit
    sourceFingerprint = $sourceBaseline.Fingerprint
    artifactSha256 = $jarHash
    sourceSha256 = $sourceSha256
    stdoutLogPath = $stdoutLog
    stderrLogPath = $stderrLog
    logDirectory = $runRuntimeDir
}
$identityTemporaryFile = "$identityFile.$([Guid]::NewGuid().ToString('N')).tmp"
try {
    [System.IO.File]::WriteAllText(
        $identityTemporaryFile,
        ($status | ConvertTo-Json -Depth 4) + [Environment]::NewLine,
        [System.Text.UTF8Encoding]::new($false)
    )
    if (Test-Path -LiteralPath $identityFile) {
        throw 'Refusing to overwrite an existing backend identity artifact.'
    }
    Move-Item -LiteralPath $identityTemporaryFile -Destination $identityFile
} finally {
    if (Test-Path -LiteralPath $identityTemporaryFile) {
        Remove-Item -LiteralPath $identityTemporaryFile -Force
    }
}
Write-Host "Verified QA backend: profile=qa lane=local-functional database=bingo_qa_test flyway=V$dbFlyway stateful-jobs=disabled financial-posting=disabled"
Write-Host "Backend PID: $($process.Id), run: $runId, bind: 127.0.0.1. Sanitized identity evidence: $identityFile"
$backendLifecycleLock.Dispose()
$backendLifecycleLock = $null
