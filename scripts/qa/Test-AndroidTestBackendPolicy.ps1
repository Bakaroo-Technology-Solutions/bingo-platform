$ErrorActionPreference = 'Stop'
Import-Module (Join-Path $PSScriptRoot 'AndroidTestBackendPolicy.psm1') -Force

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
$freshIdentity = [pscustomobject]@{
    runId = 'QA_PLATFORM_20261229_120000'
    processId = 20588
    processStartedAt = $freshStart.ToString('o')
    sourceCommit = '0123456789abcdef0123456789abcdef01234567'
    sourceSha256 = '0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef'
    artifactSha256 = 'abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789'
    stdoutLogPath = 'C:\Temp\QA_PLATFORM_20261229_120000\backend.stdout.log'
    stderrLogPath = 'C:\Temp\QA_PLATFORM_20261229_120000\backend.stderr.log'
    flyway = '52'
}
$freshRuntimeLine = 'QA_TEST_RUNTIME_IDENTITY pid=20588 profiles=android-test database=bingo_qa_test jdbcHost=127.0.0.1 jdbcPort=3306 flyway=52 commit=0123456789abcdef0123456789abcdef01234567 artifactSha256=abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789 sourceSha256=0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef'
$freshGuardsLine = 'QA_TEST_RUNTIME_GUARDS backendDrawScheduler=removed signupRewardPosting=disabled depositSimulation=disabled adjustmentSimulation=disabled adminCorsOrigin=http://127.0.0.1:5174'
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
function Assert-StaleIdentityRejected([string]$Name, [scriptblock]$Action) {
    $rejected = $false
    try { & $Action | Out-Null } catch { $rejected = $true }
    if (-not $rejected) { throw "Stale or mismatched backend identity evidence was accepted: $Name." }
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

Write-Host 'PASS: Android-test backend datasource and identity policy regressions (wrong schema/port rejected; local root accepted).'
