$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

Import-Module (Join-Path $PSScriptRoot 'AndroidTestBackendPolicy.psm1') -Force

$validJdbcUrl = 'jdbc:mysql://127.0.0.1:3306/bingo_qa_test?createDatabaseIfNotExist=false&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC'
$validRuntimeJobSettings = [pscustomobject]@{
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
    artifactSha256 = '0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef'
    sourceSha256 = '0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef'
}
$validIdentity = [pscustomobject]@{
    profile = 'qa'
    qaLane = 'local-functional'
    database = 'bingo_qa_test'
    jdbcHost = '127.0.0.1'
    jdbcPort = 3306
    flyway = '22'
    drawScheduler = 'disabled'
    financialPostingAndSimulation = 'disabled'
    processId = 20588
    backendUrl = 'http://127.0.0.1:8080'
    emulatorBackendUrl = 'http://10.0.2.2:8080'
    sourceCommit = '0123456789abcdef0123456789abcdef01234567'
    artifactSha256 = '0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef'
    sourceSha256 = '0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef'
    adminOrigin = 'http://127.0.0.1:5174'
    runtimeJobSettings = $validRuntimeJobSettings
}
$validRuntimeLine = 'QA_TEST_RUNTIME_IDENTITY pid=20588 profiles=qa lane=local-functional database=bingo_qa_test jdbcHost=127.0.0.1 jdbcPort=3306 flyway=22 commit=0123456789abcdef0123456789abcdef01234567 artifactSha256=0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef sourceSha256=0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef'
$validGuardsLine = 'QA_TEST_RUNTIME_GUARDS backendDrawScheduler=disabled signupRewardPosting=disabled depositSimulation=disabled adjustmentSimulation=disabled adminCorsOrigin=http://127.0.0.1:5174'

function Assert-Rejected([string]$Name, [scriptblock]$Action) {
    try {
        & $Action | Out-Null
    } catch {
        return
    }
    throw "Unsafe Android E2E policy input was accepted: $Name."
}

$environment = Assert-AndroidTestE2EEnvironment `
    -EnvironmentName 'qa' `
    -BackendUrl 'http://127.0.0.1:8080' `
    -EmulatorBackendUrl 'http://10.0.2.2:8080' `
    -JdbcUrl $validJdbcUrl `
    -MysqlUsername 'bingo_qa_test_runner' `
    -MysqlPassword 'synthetic-nonempty-value'
if ($environment.Database -ne 'bingo_qa_test') { throw 'Valid isolated environment regression failed.' }

Assert-Rejected 'missing environment' {
    Assert-AndroidTestE2EEnvironment -EnvironmentName '' -BackendUrl 'http://127.0.0.1:8080' -EmulatorBackendUrl 'http://10.0.2.2:8080' -JdbcUrl $validJdbcUrl -MysqlUsername 'runner' -MysqlPassword 'synthetic'
}
Assert-Rejected 'wrong environment' {
    Assert-AndroidTestE2EEnvironment -EnvironmentName 'android-test' -BackendUrl 'http://127.0.0.1:8080' -EmulatorBackendUrl 'http://10.0.2.2:8080' -JdbcUrl $validJdbcUrl -MysqlUsername 'runner' -MysqlPassword 'synthetic'
}
Assert-Rejected 'missing datasource' {
    Assert-AndroidTestE2EEnvironment -EnvironmentName 'qa' -BackendUrl 'http://127.0.0.1:8080' -EmulatorBackendUrl 'http://10.0.2.2:8080' -JdbcUrl '' -MysqlUsername 'runner' -MysqlPassword 'synthetic'
}
Assert-Rejected 'unsafe schema' {
    Assert-AndroidTestE2EEnvironment -EnvironmentName 'qa' -BackendUrl 'http://127.0.0.1:8080' -EmulatorBackendUrl 'http://10.0.2.2:8080' -JdbcUrl 'jdbc:mysql://127.0.0.1:3306/bingo?createDatabaseIfNotExist=false' -MysqlUsername 'runner' -MysqlPassword 'synthetic'
}
Assert-Rejected 'unsafe database host' {
    Assert-AndroidTestE2EEnvironment -EnvironmentName 'qa' -BackendUrl 'http://127.0.0.1:8080' -EmulatorBackendUrl 'http://10.0.2.2:8080' -JdbcUrl 'jdbc:mysql://localhost:3306/bingo_qa_test?createDatabaseIfNotExist=false' -MysqlUsername 'runner' -MysqlPassword 'synthetic'
}
Assert-Rejected 'unsafe database port' {
    Assert-AndroidTestE2EEnvironment -EnvironmentName 'qa' -BackendUrl 'http://127.0.0.1:8080' -EmulatorBackendUrl 'http://10.0.2.2:8080' -JdbcUrl 'jdbc:mysql://127.0.0.1:3307/bingo_qa_test?createDatabaseIfNotExist=false' -MysqlUsername 'runner' -MysqlPassword 'synthetic'
}
Assert-Rejected 'database auto-creation enabled' {
    Assert-AndroidTestE2EEnvironment -EnvironmentName 'qa' -BackendUrl 'http://127.0.0.1:8080' -EmulatorBackendUrl 'http://10.0.2.2:8080' -JdbcUrl 'jdbc:mysql://127.0.0.1:3306/bingo_qa_test?createDatabaseIfNotExist=true' -MysqlUsername 'runner' -MysqlPassword 'synthetic'
}
Assert-Rejected 'missing backend URL' {
    Assert-AndroidTestE2EEnvironment -EnvironmentName 'qa' -BackendUrl '' -EmulatorBackendUrl 'http://10.0.2.2:8080' -JdbcUrl $validJdbcUrl -MysqlUsername 'runner' -MysqlPassword 'synthetic'
}
Assert-Rejected 'missing MySQL username' {
    Assert-AndroidTestE2EEnvironment -EnvironmentName 'qa' -BackendUrl 'http://127.0.0.1:8080' -EmulatorBackendUrl 'http://10.0.2.2:8080' -JdbcUrl $validJdbcUrl -MysqlUsername '' -MysqlPassword 'synthetic'
}
Assert-Rejected 'missing MySQL password' {
    Assert-AndroidTestE2EEnvironment -EnvironmentName 'qa' -BackendUrl 'http://127.0.0.1:8080' -EmulatorBackendUrl 'http://10.0.2.2:8080' -JdbcUrl $validJdbcUrl -MysqlUsername 'runner' -MysqlPassword ''
}

$readonlyIdentity = "bingo_qa_test`tqa_readonly@localhost`tEQUAR-DELL-XPS1`t3306`tNONE"
$readonlyGrants = @(
    "GRANT USAGE ON *.* TO 'qa_readonly'@'localhost'",
    "GRANT SELECT ON ``bingo\_qa\_test``.* TO 'qa_readonly'@'localhost'"
)
$verifiedReadonlyIdentity = Assert-AndroidTestReadonlyMysqlIdentity `
    -IdentityRow $readonlyIdentity -Grants $readonlyGrants `
    -Schema 'bingo_qa_test' -Username 'qa_readonly'
if ($verifiedReadonlyIdentity.Database -ne 'bingo_qa_test' -or
    $verifiedReadonlyIdentity.Port -ne 3306 -or
    $verifiedReadonlyIdentity.CurrentRole -cne 'NONE') {
    throw 'Valid read-only MySQL identity regression failed.'
}
Assert-Rejected 'read-only MySQL identity has writable grants' {
    Assert-AndroidTestReadonlyMysqlIdentity -IdentityRow $readonlyIdentity `
        -Grants @($readonlyGrants + "GRANT UPDATE ON ``bingo\_qa\_test``.* TO 'qa_readonly'@'localhost'") `
        -Schema 'bingo_qa_test' -Username 'qa_readonly'
}
Assert-Rejected 'read-only MySQL identity has an active role' {
    Assert-AndroidTestReadonlyMysqlIdentity `
        -IdentityRow "bingo_qa_test`tqa_readonly@localhost`tEQUAR-DELL-XPS1`t3306`tqa_role" `
        -Grants $readonlyGrants -Schema 'bingo_qa_test' -Username 'qa_readonly'
}
Assert-Rejected 'read-only MySQL identity uses an empty hostname' {
    Assert-AndroidTestReadonlyMysqlIdentity `
        -IdentityRow "bingo_qa_test`tqa_readonly@localhost`t`t3306`tNONE" `
        -Grants $readonlyGrants -Schema 'bingo_qa_test' -Username 'qa_readonly'
}

$runtime = Assert-AndroidTestBackendRuntimeIdentity `
    -BackendIdentity $validIdentity `
    -RuntimeIdentityLine $validRuntimeLine `
    -RuntimeGuardsLine $validGuardsLine `
    -ListenerProcessId 20588 `
    -BackendHealth 'UP' `
    -DatabaseHealth 'UP' `
    -BackendJarMatches $true `
    -BackendSourceMatches $true
if ($runtime.Database -ne 'bingo_qa_test') { throw 'Valid runtime identity regression failed.' }

function Assert-RuntimeRejected([string]$Name, [scriptblock]$Action) {
    Assert-Rejected $Name $Action
}

$unsafeIdentity = $validIdentity.PSObject.Copy()
$unsafeIdentity.profile = 'dev'
Assert-RuntimeRejected 'wrong runtime profile' {
    Assert-AndroidTestBackendRuntimeIdentity -BackendIdentity $unsafeIdentity -RuntimeIdentityLine $validRuntimeLine -RuntimeGuardsLine $validGuardsLine -ListenerProcessId 20588 -BackendHealth 'UP' -DatabaseHealth 'UP' -BackendJarMatches $true -BackendSourceMatches $true
}
$unsafeIdentity = $validIdentity.PSObject.Copy()
$unsafeIdentity.qaLane = 'maven-integration'
Assert-RuntimeRejected 'wrong QA lane' {
    Assert-AndroidTestBackendRuntimeIdentity -BackendIdentity $unsafeIdentity -RuntimeIdentityLine $validRuntimeLine -RuntimeGuardsLine $validGuardsLine -ListenerProcessId 20588 -BackendHealth 'UP' -DatabaseHealth 'UP' -BackendJarMatches $true -BackendSourceMatches $true
}
$unsafeIdentity = $validIdentity.PSObject.Copy()
$unsafeIdentity.runtimeJobSettings = $validRuntimeJobSettings.PSObject.Copy()
$unsafeIdentity.runtimeJobSettings.qaLane = 'performance'
Assert-RuntimeRejected 'wrong runtime settings lane' {
    Assert-AndroidTestBackendRuntimeIdentity -BackendIdentity $unsafeIdentity -RuntimeIdentityLine $validRuntimeLine -RuntimeGuardsLine $validGuardsLine -ListenerProcessId 20588 -BackendHealth 'UP' -DatabaseHealth 'UP' -BackendJarMatches $true -BackendSourceMatches $true
}
$unsafeIdentity = $validIdentity.PSObject.Copy()
$unsafeIdentity.database = 'bingo'
Assert-RuntimeRejected 'wrong runtime schema' {
    Assert-AndroidTestBackendRuntimeIdentity -BackendIdentity $unsafeIdentity -RuntimeIdentityLine $validRuntimeLine -RuntimeGuardsLine $validGuardsLine -ListenerProcessId 20588 -BackendHealth 'UP' -DatabaseHealth 'UP' -BackendJarMatches $true -BackendSourceMatches $true
}
$unsafeIdentity = $validIdentity.PSObject.Copy()
$unsafeIdentity.financialPostingAndSimulation = 'enabled'
Assert-RuntimeRejected 'financial controls enabled' {
    Assert-AndroidTestBackendRuntimeIdentity -BackendIdentity $unsafeIdentity -RuntimeIdentityLine $validRuntimeLine -RuntimeGuardsLine $validGuardsLine -ListenerProcessId 20588 -BackendHealth 'UP' -DatabaseHealth 'UP' -BackendJarMatches $true -BackendSourceMatches $true
}
$unsafeIdentity = $validIdentity.PSObject.Copy()
$unsafeIdentity.runtimeJobSettings = $validRuntimeJobSettings.PSObject.Copy()
$unsafeIdentity.runtimeJobSettings.stateChangingJobs = $validRuntimeJobSettings.stateChangingJobs.PSObject.Copy()
$unsafeIdentity.runtimeJobSettings.stateChangingJobs.'scheduled-session-start' = $true
Assert-RuntimeRejected 'scheduled session start enabled' {
    Assert-AndroidTestBackendRuntimeIdentity -BackendIdentity $unsafeIdentity -RuntimeIdentityLine $validRuntimeLine -RuntimeGuardsLine $validGuardsLine -ListenerProcessId 20588 -BackendHealth 'UP' -DatabaseHealth 'UP' -BackendJarMatches $true -BackendSourceMatches $true
}
$unsafeIdentity = $validIdentity.PSObject.Copy()
$unsafeIdentity.runtimeJobSettings = $validRuntimeJobSettings.PSObject.Copy()
$unsafeIdentity.runtimeJobSettings.appJobsEnabled = $true
Assert-RuntimeRejected 'contradictory global scheduling controls' {
    Assert-AndroidTestBackendRuntimeIdentity -BackendIdentity $unsafeIdentity -RuntimeIdentityLine $validRuntimeLine -RuntimeGuardsLine $validGuardsLine -ListenerProcessId 20588 -BackendHealth 'UP' -DatabaseHealth 'UP' -BackendJarMatches $true -BackendSourceMatches $true
}
Assert-RuntimeRejected 'listener PID mismatch' {
    Assert-AndroidTestBackendRuntimeIdentity -BackendIdentity $validIdentity -RuntimeIdentityLine $validRuntimeLine -RuntimeGuardsLine $validGuardsLine -ListenerProcessId 1234 -BackendHealth 'UP' -DatabaseHealth 'UP' -BackendJarMatches $true -BackendSourceMatches $true
}
Assert-RuntimeRejected 'backend health unavailable' {
    Assert-AndroidTestBackendRuntimeIdentity -BackendIdentity $validIdentity -RuntimeIdentityLine $validRuntimeLine -RuntimeGuardsLine $validGuardsLine -ListenerProcessId 20588 -BackendHealth 'DOWN' -DatabaseHealth 'UP' -BackendJarMatches $true -BackendSourceMatches $true
}
Assert-RuntimeRejected 'database health unavailable' {
    Assert-AndroidTestBackendRuntimeIdentity -BackendIdentity $validIdentity -RuntimeIdentityLine $validRuntimeLine -RuntimeGuardsLine $validGuardsLine -ListenerProcessId 20588 -BackendHealth 'UP' -DatabaseHealth 'DOWN' -BackendJarMatches $true -BackendSourceMatches $true
}
Assert-RuntimeRejected 'runtime identity missing' {
    Assert-AndroidTestBackendRuntimeIdentity -BackendIdentity $validIdentity -RuntimeIdentityLine '' -RuntimeGuardsLine $validGuardsLine -ListenerProcessId 20588 -BackendHealth 'UP' -DatabaseHealth 'UP' -BackendJarMatches $true -BackendSourceMatches $true
}
Assert-RuntimeRejected 'runtime guards missing' {
    Assert-AndroidTestBackendRuntimeIdentity -BackendIdentity $validIdentity -RuntimeIdentityLine $validRuntimeLine -RuntimeGuardsLine '' -ListenerProcessId 20588 -BackendHealth 'UP' -DatabaseHealth 'UP' -BackendJarMatches $true -BackendSourceMatches $true
}
Assert-RuntimeRejected 'backend artifact mismatch' {
    Assert-AndroidTestBackendRuntimeIdentity -BackendIdentity $validIdentity -RuntimeIdentityLine $validRuntimeLine -RuntimeGuardsLine $validGuardsLine -ListenerProcessId 20588 -BackendHealth 'UP' -DatabaseHealth 'UP' -BackendJarMatches $false -BackendSourceMatches $true
}
Assert-RuntimeRejected 'backend source mismatch' {
    Assert-AndroidTestBackendRuntimeIdentity -BackendIdentity $validIdentity -RuntimeIdentityLine $validRuntimeLine -RuntimeGuardsLine $validGuardsLine -ListenerProcessId 20588 -BackendHealth 'UP' -DatabaseHealth 'UP' -BackendJarMatches $true -BackendSourceMatches $false
}

Write-Host 'PASS: Android E2E policy checks reject missing/unsafe configuration and unverified runtime identities. Tests perform no MySQL, HTTP, emulator, or file-target operations.'

$scenarioStatuses = Get-QAScenarioStatusesFromOutput `
    -OutputLines @(
        'I/flutter: QA_SCENARIO_START:scenario-passed'
        'I/flutter: QA_SCENARIO_PASS:scenario-passed'
        'I/flutter: QA_SCENARIO_START:scenario-failed'
    ) `
    -ScenarioNames @('scenario-passed', 'scenario-failed', 'scenario-unreached')
if ($scenarioStatuses['scenario-passed'] -ne 'PASS' -or
    $scenarioStatuses['scenario-failed'] -ne 'FAIL' -or
    $scenarioStatuses['scenario-unreached'] -ne 'NOT RUN') {
    throw 'Scenario evidence marker reporting regression failed.'
}
Write-Host 'PASS: scenario reporting distinguishes completed, failed, and unreached markers.'
