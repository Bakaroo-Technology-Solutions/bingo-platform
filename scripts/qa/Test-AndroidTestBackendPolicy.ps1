$ErrorActionPreference = 'Stop'
Import-Module (Join-Path $PSScriptRoot 'AndroidTestBackendPolicy.psm1') -Force

$probeJar = 'C:\Temp\qa\backend.jar'
$probeResource = 'file:///C:/repo/qa-functional-overrides.yml'
$probeCommand = "java -jar `"$probeJar`" --spring.config.additional-location=$probeResource --spring.profiles.active=qa --app.qa.lane=local-functional --server.address=127.0.0.1"
if (-not [BingoQaProcessCommandLineProbe]::IsExpectedCommand($probeCommand, $probeJar, $probeResource, $false) -or
    [BingoQaProcessCommandLineProbe]::IsExpectedCommand($probeCommand.Replace('lane=local-functional', 'lane=local-functional-other'), $probeJar, $probeResource, $false) -or
    [BingoQaProcessCommandLineProbe]::IsExpectedCommand($probeCommand.Replace('active=qa', 'active=qa-extra'), $probeJar, $probeResource, $false)) {
    throw 'QA backend process command identity did not enforce exact profile and lane arguments.'
}
$legacyCommand = $probeCommand.Replace('--spring.profiles.active=qa --app.qa.lane=local-functional', '--spring.profiles.active=android-test')
if (-not [BingoQaProcessCommandLineProbe]::IsExpectedCommand($legacyCommand, $probeJar, $probeResource, $true) -or
    [BingoQaProcessCommandLineProbe]::IsExpectedCommand($legacyCommand, $probeJar, $probeResource, $false)) {
    throw 'Legacy process identity must be accepted only by the controlled shutdown check.'
}

$sampleBytes = [System.Text.Encoding]::UTF8.GetBytes('PowerShell 5.1 SHA-256 compatibility')
$sampleHash = [System.Security.Cryptography.SHA256]::Create()
try {
    $hex = ConvertTo-UpperHexString -Bytes $sampleHash.ComputeHash($sampleBytes)
} finally {
    $sampleHash.Dispose()
}
if ($hex -cne 'E91177BBE03B81FFFCAA96170B851D8E3D99AEA7369B3260AB0721EE261FF8C4') {
    throw 'Windows PowerShell compatible uppercase SHA-256 hex conversion regression failed.'
}

$valid = Assert-AndroidTestDatasource 'jdbc:mysql://127.0.0.1:3306/bingo_qa_test?createDatabaseIfNotExist=false&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC'
if ($valid.Schema -ne 'bingo_qa_test' -or $valid.Port -ne 3306) { throw 'Valid datasource regression failed.' }

$wrongSchemaRejected = $false
try { Assert-AndroidTestDatasource 'jdbc:mysql://127.0.0.1:3306/bingo_qa?createDatabaseIfNotExist=false' | Out-Null }
catch { $wrongSchemaRejected = $true }
if (-not $wrongSchemaRejected) { throw 'Wrong-schema datasource was not rejected.' }

$wrongPortRejected = $false
try { Assert-AndroidTestDatasource 'jdbc:mysql://127.0.0.1:3307/bingo_qa_test?createDatabaseIfNotExist=false' | Out-Null }
catch { $wrongPortRejected = $true }
if (-not $wrongPortRejected) { throw 'Wrong-port datasource was not rejected.' }

$functionalFlywaySql = Get-LocalQaFlywayHistorySql -Lane Functional
$mavenFlywaySql = Get-LocalQaFlywayHistorySql -Lane Maven
if ($functionalFlywaySql -cne "SELECT COALESCE(version,''), success, COALESCE(checksum,''), installed_rank, type FROM flyway_schema_history ORDER BY installed_rank" -or
    $mavenFlywaySql -cne "SELECT COALESCE(version,''), success, COALESCE(checksum,''), installed_rank, type, script FROM flyway_schema_history ORDER BY installed_rank") {
    throw 'Flyway history SQL did not preserve SQL empty-string literals or lane-specific columns.'
}

function Assert-FlywayHistoryRejected {
    param(
        [Parameter(Mandatory)][object[]]$Rows,
        [Parameter(Mandatory)][ValidateSet('Functional', 'Maven')][string]$Lane,
        [Parameter(Mandatory)][string[]]$SourceVersions,
        [Parameter(Mandatory)][int]$ExpectedVersion,
        [Parameter(Mandatory)][string]$Case
    )
    $rejected = $false
    try {
        $null = Assert-LocalQaFlywayHistory -Rows $Rows -Lane $Lane `
            -SourceVersions $SourceVersions -ExpectedVersion $ExpectedVersion
    } catch { $rejected = $true }
    if (-not $rejected) { throw "Flyway history regression accepted invalid $Case record(s)." }
}

$functionalSingleHistory = @("1`t1`t12345`t1`tSQL")
$functionalMultipleHistory = @(
    "1`t1`t12345`t1`tSQL",
    "2`t1`t23456`t2`tSQL"
)
$mavenMultipleHistory = @(
    "1`t1`t12345`t1`tSQL`tV1__baseline.sql",
    "2`t1`t23456`t2`tSQL`tV2__next.sql"
)
$singleHistoryResult = Assert-LocalQaFlywayHistory -Rows $functionalSingleHistory `
    -Lane Functional -SourceVersions @(1) -ExpectedVersion 1
$functionalHistoryResult = Assert-LocalQaFlywayHistory -Rows $functionalMultipleHistory `
    -Lane Functional -SourceVersions @(1, 2) -ExpectedVersion 2
$mavenHistoryResult = Assert-LocalQaFlywayHistory -Rows $mavenMultipleHistory `
    -Lane Maven -SourceVersions @(1, 2) -ExpectedVersion 2
$fractionalHistory = @(
    "152`t1`t15200`t1`tSQL",
    "152.1`t1`t15201`t2`tSQL",
    "153`t1`t15300`t3`tSQL",
    "153.1`t1`t15301`t4`tSQL",
    "172`t1`t17200`t5`tSQL"
)
$fractionalHistoryResult = Assert-LocalQaFlywayHistory -Rows $fractionalHistory `
    -Lane Functional -SourceVersions @('152', '152.1', '153', '153.1', '172') -ExpectedVersion '172'
if ((Compare-LocalQaFlywayVersions -Left '152.1' -Right '152') -le 0 -or
    (Get-LocalQaFlywayVersionMaximum -Versions @('152', '152.1', '153', '153.1', '172')) -cne '172' -or
    $fractionalHistoryResult.RecordCount -ne 5) {
    throw 'Fractional Flyway version ordering or history validation regression failed.'
}
if ($singleHistoryResult.RecordCount -ne 1 -or $functionalHistoryResult.RecordCount -ne 2 -or
    $mavenHistoryResult.RecordCount -ne 2 -or $mavenHistoryResult.CurrentVersion -cne '2') {
    throw 'Single- and multiple-record Flyway history regressions failed for the Functional or Maven lane.'
}

$baselineHistory = @(
    "1`t1`t`t1`tBASELINE",
    "2`t1`t23456`t2`tSQL",
    "`t1`t34567`t3`tSQL"
)
$baselineResult = Assert-LocalQaFlywayHistory -Rows $baselineHistory -Lane Functional `
    -SourceVersions @(1, 2) -ExpectedVersion 2
if ($baselineResult.BaselineVersion -ne 1 -or $baselineResult.RecordCount -ne 3) {
    throw 'Flyway baseline and repeatable migration history was not preserved.'
}
Assert-FlywayHistoryRejected -Rows @("1`t0`t12345`t1`tSQL") -Lane Functional `
    -SourceVersions @(1) -ExpectedVersion 1 -Case 'failed'
Assert-FlywayHistoryRejected -Rows @("1`t1`t12345`t1") -Lane Functional `
    -SourceVersions @(1) -ExpectedVersion 1 -Case 'malformed column count'
Assert-FlywayHistoryRejected -Rows @(
    "1`t1`t12345`t2`tSQL",
    "2`t1`t23456`t1`tSQL"
) -Lane Functional -SourceVersions @(1, 2) -ExpectedVersion 2 -Case 'unordered'
Assert-FlywayHistoryRejected -Rows @("1`t1`t`t1`tSQL") -Lane Functional `
    -SourceVersions @(1) -ExpectedVersion 1 -Case 'missing SQL checksum'
Assert-FlywayHistoryRejected -Rows @("3`t1`t12345`t1`tSQL") -Lane Maven `
    -SourceVersions @(1, 2) -ExpectedVersion 2 -Case 'unknown version'
Assert-FlywayHistoryRejected -Rows @("1`t1`t12345`t1`tSQL`tV1.sql") -Lane Maven `
    -SourceVersions @(1, 2) -ExpectedVersion 2 -Case 'pending migration'
Assert-FlywayHistoryRejected -Rows @("1`t1`t12345`t1`tSQL`tV1.sql") -Lane Functional `
    -SourceVersions @(1) -ExpectedVersion 1 -Case 'six-column Functional shape'
Assert-FlywayHistoryRejected -Rows @("1`t1`t12345`t1`tSQL") -Lane Maven `
    -SourceVersions @(1) -ExpectedVersion 1 -Case 'five-column Maven shape'
Assert-FlywayHistoryRejected -Rows @(
    "152`t1`t15200`t1`tSQL",
    "153`t1`t15300`t2`tSQL",
    "172`t1`t17200`t3`tSQL"
) -Lane Functional -SourceVersions @('152', '152.1', '153', '153.1', '172') `
    -ExpectedVersion '172' -Case 'unapplied fractional migration'

$mysqlConfigFixture = [System.IO.Path]::GetTempFileName()
try {
    $mysqlServicePath = '"C:\Program Files\MySQL\MySQL Server 8.0\bin\mysqld.exe" --defaults-file="' +
        $mysqlConfigFixture + '" MySQL80'
    $mysqlServiceFacts = @{
        ListenerAddress = '127.0.0.1'
        ListenerProcessId = 16712
        ListenerProcessName = 'mysqld.exe'
        ListenerParentProcessId = 37580
        ServiceName = 'MySQL80'
        ServiceState = 'Running'
        ServiceProcessId = 37580
        ServiceProcessName = 'mysqld.exe'
        ServicePathName = $mysqlServicePath
    }
    $mysqlServiceIdentity = Assert-AndroidTestLocalMysqlServiceIdentity @mysqlServiceFacts
    if ($mysqlServiceIdentity.ActiveConfigPath -cne $mysqlConfigFixture) {
        throw 'Verified MySQL service identity did not return the active configuration path.'
    }

    $directListenerFacts = $mysqlServiceFacts.Clone()
    $directListenerFacts.ListenerProcessId = $directListenerFacts.ServiceProcessId
    $directListenerFacts.ListenerParentProcessId = 0
    $null = Assert-AndroidTestLocalMysqlServiceIdentity @directListenerFacts

    foreach ($unsafeMysqlServiceFacts in @(
        @{
            ListenerAddress = '0.0.0.0'
            ListenerProcessId = 16712
            ListenerProcessName = 'mysqld.exe'
            ListenerParentProcessId = 37580
            ServiceName = 'MySQL80'
            ServiceState = 'Running'
            ServiceProcessId = 37580
            ServiceProcessName = 'mysqld.exe'
            ServicePathName = $mysqlServicePath
        },
        @{
            ListenerAddress = '127.0.0.1'
            ListenerProcessId = 16712
            ListenerProcessName = 'mysqld.exe'
            ListenerParentProcessId = 99999
            ServiceName = 'MySQL80'
            ServiceState = 'Running'
            ServiceProcessId = 37580
            ServiceProcessName = 'mysqld.exe'
            ServicePathName = $mysqlServicePath
        },
        @{
            ListenerAddress = '127.0.0.1'
            ListenerProcessId = 16712
            ListenerProcessName = 'mysqld.exe'
            ListenerParentProcessId = 37580
            ServiceName = 'MySQL80'
            ServiceState = 'Stopped'
            ServiceProcessId = 37580
            ServiceProcessName = 'mysqld.exe'
            ServicePathName = $mysqlServicePath
        }
    )) {
        $rejected = $false
        try {
            $null = Assert-AndroidTestLocalMysqlServiceIdentity @unsafeMysqlServiceFacts
        } catch { $rejected = $true }
        if (-not $rejected) { throw 'Unsafe local MySQL listener/service identity was accepted.' }
    }
} finally {
    Remove-Item -LiteralPath $mysqlConfigFixture -Force -ErrorAction SilentlyContinue
}

$rootIdentity = Assert-AndroidTestMysqlIdentity "bingo_qa_test`	root@localhost`	EQUAR-DELL-XPS15`	3306" 'root'
if ($rootIdentity.CurrentUser -ne 'root@localhost') { throw 'Authorized local root identity regression failed.' }

$wrongIdentityRejected = $false
try { Assert-AndroidTestMysqlIdentity "bingo`	root@localhost`	EQUAR-DELL-XPS15`	3306" 'root' | Out-Null }
catch { $wrongIdentityRejected = $true }
if (-not $wrongIdentityRejected) { throw 'Wrong-schema MySQL identity was not rejected.' }

$wrongIdentityPortRejected = $false
try { Assert-AndroidTestMysqlIdentity "bingo_qa_test`	root@localhost`	EQUAR-DELL-XPS15`	3307" 'root' | Out-Null }
catch { $wrongIdentityPortRejected = $true }
if (-not $wrongIdentityPortRejected) { throw 'Wrong-port MySQL identity was not rejected.' }

$validReadonlyGrants = @(
    'GRANT USAGE ON *.* TO `qa_verify`@`localhost`',
    'GRANT SELECT ON `bingo\_qa\_test`.* TO `qa_verify`@`localhost`'
)
$readonlyResult = Assert-AndroidTestReadonlyGrants `
    -Grants $validReadonlyGrants -Schema 'bingo_qa_test' -Username 'qa_verify' `
    -AuthenticatedHost 'localhost' -CurrentRole 'NONE'
if (-not $readonlyResult.HasSchemaSelect) { throw 'Valid schema-scoped read-only grant regression failed.' }

$wrongAuthenticatedHostRejected = $false
try {
    Assert-AndroidTestReadonlyGrants -Grants $validReadonlyGrants -Schema 'bingo_qa_test' `
        -Username 'qa_verify' -AuthenticatedHost '127.0.0.1' -CurrentRole 'NONE' | Out-Null
} catch { $wrongAuthenticatedHostRejected = $true }
if (-not $wrongAuthenticatedHostRejected) { throw 'Grant identity for a different authenticated host was accepted.' }

foreach ($unsafeGrant in @(
    'GRANT SELECT ON *.* TO `qa_verify`@`localhost`',
    'GRANT SELECT, INSERT ON `bingo\_qa\_test`.* TO `qa_verify`@`localhost`',
    'GRANT SELECT ON `bingo_qa_test`.* TO `qa_verify`@`localhost`',
    'GRANT SELECT ON `bingo\_qa`.* TO `qa_verify`@`localhost`',
    'GRANT SELECT ON `bingo\_qa\_test`.* TO `qa_verify`@`localhost` WITH GRANT OPTION',
    'GRANT `qa_admin_role`@`localhost` TO `qa_verify`@`localhost`'
)) {
    $rejected = $false
    try {
        Assert-AndroidTestReadonlyGrants `
            -Grants @($validReadonlyGrants[0], $unsafeGrant) `
            -Schema 'bingo_qa_test' -Username 'qa_verify' `
            -AuthenticatedHost 'localhost' -CurrentRole 'NONE' | Out-Null
    } catch { $rejected = $true }
    if (-not $rejected) { throw "Unsafe read-only database grant was accepted: $unsafeGrant" }
}
$activeRoleRejected = $false
try {
    Assert-AndroidTestReadonlyGrants `
        -Grants $validReadonlyGrants -Schema 'bingo_qa_test' -Username 'qa_verify' `
        -AuthenticatedHost 'localhost' -CurrentRole '`qa_readonly_role`@`localhost`' | Out-Null
} catch { $activeRoleRejected = $true }
if (-not $activeRoleRejected) { throw 'Active role-based read-only privileges were not rejected.' }

$singleQuotedGrants = @(
    "GRANT USAGE ON *.* TO 'qa_verify'@'localhost'",
    "GRANT SELECT ON ``bingo\_qa\_test``.* TO 'qa_verify'@'localhost'"
)
$null = Assert-AndroidTestReadonlyGrants -Grants $singleQuotedGrants `
    -Schema 'bingo_qa_test' -Username 'qa_verify' `
    -AuthenticatedHost 'localhost' -CurrentRole 'NONE'
$null = Assert-AndroidTestReadonlyGrants -Grants @(
    "GRANT USAGE ON *.* TO 'qa_verify'@'localhost'",
    'GRANT SELECT ON `bingo\_qa\_test`.* TO `qa_verify`@`localhost`'
) -Schema 'bingo_qa_test' -Username 'qa_verify' `
    -AuthenticatedHost 'localhost' -CurrentRole 'NONE'
if ((ConvertTo-AndroidTestGrantSchemaIdentifier -Schema 'bingo_qa_maven_test') -cne
    '`bingo\_qa\_maven\_test`') {
    throw 'Literal Maven database grant identifier did not escape every underscore.'
}
if ((ConvertTo-AndroidTestGrantSchemaIdentifier -Schema 'bingo_qa_maven_v26_v40_0123456789abcdef0123456789abcdef') -cne
    '`bingo\_qa\_maven\_v26\_v40\_0123456789abcdef0123456789abcdef`') {
    throw 'Literal V26 clone grant identifier did not escape every underscore.'
}

$freshStart = [DateTimeOffset]::UtcNow
$freshRuntimeJobSettings = [pscustomobject]@{
    activeProfile = 'qa'
    qaLane = 'local-functional'
    globalScheduledJobsEnabled = $false
    appJobsEnabled = $false
    springTaskSchedulingEnabled = $false
    stateChangingJobs = [pscustomobject]@{
        'game-live-draw' = $false
        'scheduled-session-start' = $false
        'policy-activation' = $false
        'automatic-claim-sweep' = $false
        'overdue-win-report' = $false
        'scheduled-reports' = $false
        'payment-gateway-matching-recovery' = $false
        'payment-gateway-financial-reconciliation' = $false
        'payment-gateway-retention' = $false
        'notification-dispatch' = $false
        'game-reminders' = $false
    }
    unexpectedEnabledJobs = @()
    financialPostingState = [pscustomobject]@{
        depositSimulationEnabled = $false
        adjustmentSimulationEnabled = $false
        syntheticFinancialTestsEnabled = $false
        scheduledJobsMayPostFunds = $false
    }
    externalProviderState = [pscustomobject]@{
        paymentProviderOutboundCalls = 'not-configured'
        notificationExternalDeliveryEnabled = $false
        fcmEnabled = $false
    }
    notificationDeliveryState = [pscustomobject]@{
        scheduledDispatchEnabled = $false
        gameRemindersEnabled = $false
        externalDeliveryEnabled = $false
        fcmEnabled = $false
        emailProvider = 'smtp'
        emailHost = '127.0.0.1'
        emailPort = 1025
        emailAuthenticationEnabled = $false
        emailStartTlsEnabled = $false
        emailStartTlsRequired = $false
    }
    database = 'bingo_qa_test'
    jdbcHost = '127.0.0.1'
    jdbcPort = 3306
    sourceCommit = '0123456789abcdef0123456789abcdef01234567'
    artifactSha256 = 'abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789'
    sourceSha256 = '0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef'
}
$freshIdentity = [pscustomobject]@{
    profile = 'qa'
    qaLane = 'local-functional'
    runId = 'QA_PLATFORM_20261229_120000'
    parentRunId = 'QA_PLATFORM_20261229_120000'
    processId = 20588
    processStartedAt = $freshStart.ToString('o')
    sourceCommit = '0123456789abcdef0123456789abcdef01234567'
    sourceSha256 = '0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef'
    artifactSha256 = 'abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789'
    stdoutLogPath = 'C:\Temp\QA_PLATFORM_20261229_120000\backend.stdout.log'
    stderrLogPath = 'C:\Temp\QA_PLATFORM_20261229_120000\backend.stderr.log'
    flyway = '52'
    runtimeJobSettings = $freshRuntimeJobSettings
}
$freshRuntimeLine = 'QA_TEST_RUNTIME_IDENTITY pid=20588 profiles=qa lane=local-functional database=bingo_qa_test jdbcHost=127.0.0.1 jdbcPort=3306 flyway=52 commit=0123456789abcdef0123456789abcdef01234567 artifactSha256=abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789 sourceSha256=0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef'
$freshGuardsLine = 'QA_TEST_RUNTIME_GUARDS backendDrawScheduler=disabled signupRewardPosting=disabled depositSimulation=disabled adjustmentSimulation=disabled adminCorsOrigin=http://127.0.0.1:5174'
$freshArgs = @{
    BackendIdentity = $freshIdentity
    ListenerProcessId = 20588
    ListenerProcessStartedAt = $freshStart
    CurrentSourceCommit = $freshIdentity.sourceCommit
    CurrentSourceFingerprint = $freshIdentity.sourceSha256
    ActualArtifactSha256 = $freshIdentity.artifactSha256
    RuntimeIdentityLine = $freshRuntimeLine
    RuntimeGuardsLine = $freshGuardsLine
    BackendHealth = 'UP'
    DatabaseHealth = 'UP'
}
if (-not (Assert-AndroidTestBackendIdentityFreshness @freshArgs)) {
    throw 'Valid run-specific backend identity evidence regression failed.'
}
$jsonIdentity = $freshIdentity | ConvertTo-Json -Compress | ConvertFrom-Json
$jsonFreshArgs = $freshArgs.Clone()
$jsonFreshArgs.BackendIdentity = $jsonIdentity
if (-not (Assert-AndroidTestBackendIdentityFreshness @jsonFreshArgs)) {
    throw 'JSON-deserialized UTC process-start timestamps must preserve backend identity freshness.'
}
function Assert-StaleIdentityRejected([string]$Name, [scriptblock]$Action) {
    $rejected = $false
    try { & $Action | Out-Null } catch { $rejected = $true }
    if (-not $rejected) { throw "Stale or mismatched backend identity evidence was accepted: $Name." }
}
$unsafeRuntimeSettings = $freshRuntimeJobSettings.PSObject.Copy()
$unsafeRuntimeSettings.stateChangingJobs = $freshRuntimeJobSettings.stateChangingJobs.PSObject.Copy()
$unsafeRuntimeSettings.stateChangingJobs.'policy-activation' = $true
$unsafeIdentity = $freshIdentity.PSObject.Copy()
$unsafeIdentity.runtimeJobSettings = $unsafeRuntimeSettings
$unsafeArgs = $freshArgs.Clone()
$unsafeArgs.BackendIdentity = $unsafeIdentity
Assert-StaleIdentityRejected 'enabled policy-activation job' {
    Assert-AndroidTestBackendIdentityFreshness @unsafeArgs
}
$staleIdentity = $freshIdentity.PSObject.Copy()
$staleIdentity.processStartedAt = $freshStart.AddMinutes(-1).ToString('o')
$staleArgs = $freshArgs.Clone()
$staleArgs.BackendIdentity = $staleIdentity
Assert-StaleIdentityRejected 'stale process start time' {
    Assert-AndroidTestBackendIdentityFreshness @staleArgs
}
$staleIdentity = $freshIdentity.PSObject.Copy()
$staleIdentity.sourceCommit = 'fedcba9876543210fedcba9876543210fedcba98'
$staleArgs = $freshArgs.Clone()
$staleArgs.BackendIdentity = $staleIdentity
Assert-StaleIdentityRejected 'stale source commit' {
    Assert-AndroidTestBackendIdentityFreshness @staleArgs
}
$staleArgs = $freshArgs.Clone()
$staleArgs.ActualArtifactSha256 = '0000000000000000000000000000000000000000000000000000000000000000'
Assert-StaleIdentityRejected 'artifact hash mismatch' {
    Assert-AndroidTestBackendIdentityFreshness @staleArgs
}
$staleArgs = $freshArgs.Clone()
$staleArgs.CurrentSourceFingerprint = 'FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFF'
Assert-StaleIdentityRejected 'source fingerprint mismatch' {
    Assert-AndroidTestBackendIdentityFreshness @staleArgs
}

if (-not (Assert-AndroidTestBackendParentRunId -BackendIdentity $freshIdentity `
        -ParentRunId $freshIdentity.runId)) {
    throw 'Backend parent run ID propagation regression failed.'
}
$wrongParentIdentity = $freshIdentity.PSObject.Copy()
$wrongParentIdentity.parentRunId = 'QA_PLATFORM_20261229_120001'
$wrongParentRejected = $false
try {
    Assert-AndroidTestBackendParentRunId -BackendIdentity $wrongParentIdentity `
        -ParentRunId $freshIdentity.runId | Out-Null
} catch { $wrongParentRejected = $true }
if (-not $wrongParentRejected) {
    throw 'Backend identity with a mismatched parent run ID was accepted.'
}

$noListenerDecision = Get-AndroidTestBackendLifecycleDecision `
    -ParentRunId $freshIdentity.runId -ListenerPresent $false `
    -ExistingRunId '' -ExistingIdentityVerified $false -RestartOwnedRunId ''
$reuseDecision = Get-AndroidTestBackendLifecycleDecision `
    -ParentRunId $freshIdentity.runId -ListenerPresent $true `
    -ExistingRunId $freshIdentity.runId -ExistingIdentityVerified $true -RestartOwnedRunId ''
if ($noListenerDecision -cne 'START' -or $reuseDecision -cne 'REUSE') {
    throw 'Backend start or verified same-parent runtime reuse regression failed.'
}
$restartDecision = Get-AndroidTestBackendLifecycleDecision `
    -ParentRunId $freshIdentity.runId -ListenerPresent $true `
    -ExistingRunId 'QA_PLATFORM_20261229_115959' -ExistingIdentityVerified $true `
    -RestartOwnedRunId 'QA_PLATFORM_20261229_115959'
if ($restartDecision -cne 'RESTART') {
    throw 'Explicitly selected, verified prior-run backend restart regression failed.'
}
foreach ($case in @(
    @{ ExistingRunId = 'QA_PLATFORM_20261229_115959'; Verified = $true; RestartId = '' },
    @{ ExistingRunId = 'QA_PLATFORM_20261229_115959'; Verified = $true; RestartId = 'QA_PLATFORM_20261229_115958' },
    @{ ExistingRunId = 'QA_PLATFORM_20261229_115959'; Verified = $false; RestartId = 'QA_PLATFORM_20261229_115959' }
)) {
    $rejected = $false
    try {
        Get-AndroidTestBackendLifecycleDecision -ParentRunId $freshIdentity.runId `
            -ListenerPresent $true -ExistingRunId $case.ExistingRunId `
            -ExistingIdentityVerified $case.Verified -RestartOwnedRunId $case.RestartId | Out-Null
    } catch { $rejected = $true }
    if (-not $rejected) { throw 'Unverified or incorrectly selected backend was accepted for reuse/restart.' }
}
$backendLock = Open-AndroidTestBackendLifecycleLock
$concurrentLockRejected = $false
try {
    Open-AndroidTestBackendLifecycleLock | Out-Null
} catch {
    $concurrentLockRejected = $true
} finally {
    $backendLock.Dispose()
}
if (-not $concurrentLockRejected) {
    throw 'Concurrent backend startup was not serialized by the lifecycle lock.'
}

$parentManifest = [pscustomobject]@{
    runId = $freshIdentity.runId
    sourceCommit = $freshIdentity.sourceCommit
    sourceFingerprint = $freshIdentity.sourceSha256
}
$functionalReadiness = [pscustomobject]@{
    Status = 'READY'
    Unresolved = @()
}
$mavenReadiness = [pscustomobject]@{
    Status = 'FAIL'
    Unresolved = @([pscustomobject]@{ Component = 'Maven DB isolation' })
}
$parentReadiness = [pscustomobject]@{
    runId = $freshIdentity.runId
    parentRunId = $freshIdentity.runId
    sourceCommit = $freshIdentity.sourceCommit
    sourceFingerprint = $freshIdentity.sourceSha256
    generatedAt = [DateTimeOffset]::UtcNow.ToString('o')
    componentReadiness = [pscustomobject]@{
        FunctionalInfrastructure = $functionalReadiness
        MavenIntegrationTests = $mavenReadiness
    }
}
if (-not (Assert-AndroidTestFunctionalParentRunReadiness `
        -ParentRunId $freshIdentity.runId -RunManifest $parentManifest `
        -ReadinessReport $parentReadiness -CurrentSourceCommit $freshIdentity.sourceCommit `
        -CurrentSourceFingerprint $freshIdentity.sourceSha256)) {
    throw 'Functional readiness was not accepted independently of a blocked Maven lane.'
}
$blockedFunctionalReadiness = $parentReadiness.PSObject.Copy()
$blockedFunctionalReadiness.componentReadiness = [pscustomobject]@{
    FunctionalInfrastructure = [pscustomobject]@{ Status = 'BLOCKED'; Unresolved = @('backend') }
    MavenIntegrationTests = $mavenReadiness
}
$blockedFunctionalRejected = $false
try {
    Assert-AndroidTestFunctionalParentRunReadiness `
        -ParentRunId $freshIdentity.runId -RunManifest $parentManifest `
        -ReadinessReport $blockedFunctionalReadiness -CurrentSourceCommit $freshIdentity.sourceCommit `
        -CurrentSourceFingerprint $freshIdentity.sourceSha256 | Out-Null
} catch { $blockedFunctionalRejected = $true }
if (-not $blockedFunctionalRejected) {
    throw 'Blocked FunctionalInfrastructure readiness was accepted for backend lifecycle operations.'
}
$staleReadiness = $parentReadiness.PSObject.Copy()
$staleReadiness.generatedAt = [DateTimeOffset]::UtcNow.AddMinutes(-31).ToString('o')
$staleReadinessRejected = $false
try {
    Assert-AndroidTestFunctionalParentRunReadiness `
        -ParentRunId $freshIdentity.runId -RunManifest $parentManifest `
        -ReadinessReport $staleReadiness -CurrentSourceCommit $freshIdentity.sourceCommit `
        -CurrentSourceFingerprint $freshIdentity.sourceSha256 | Out-Null
} catch { $staleReadinessRejected = $true }
if (-not $staleReadinessRejected) {
    throw 'Stale parent readiness evidence was accepted for backend lifecycle operations.'
}

Write-Host 'PASS: Android-test datasource, identity, and Functional/Maven Flyway history policy regressions.'
