param()

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$backendRoot = Join-Path $repoRoot 'bingo-backend'
$environmentFile = Join-Path $backendRoot '.env.maven-test'
$settingsFile = Join-Path $env:USERPROFILE '.m2\settings.xml'
$requiredSchemaVersion = '52'
Import-Module (Join-Path $PSScriptRoot 'AndroidTestBackendPolicy.psm1') -Force

if (-not (Test-Path -LiteralPath $environmentFile -PathType Leaf)) {
    throw 'Missing bingo-backend/.env.maven-test. Copy the approved example and populate it through the DBA secret-handling procedure.'
}
if (-not (Test-Path -LiteralPath $settingsFile -PathType Leaf)) {
    throw 'The normal Windows user Maven settings file was not found.'
}

$activeSid = [Security.Principal.WindowsIdentity]::GetCurrent().User.Value
$profileOwner = [Security.Principal.NTAccount]::new((Get-Acl -LiteralPath $env:USERPROFILE).Owner)
$profileOwnerSid = $profileOwner.Translate([Security.Principal.SecurityIdentifier]).Value
if ($activeSid -ne $profileOwnerSid) {
    throw 'Run this integration-test launcher from the normal Windows user session that owns the approved QA secret file and Maven repository.'
}

$values = @{}
foreach ($line in Get-Content -LiteralPath $environmentFile) {
    if ($line -match '^\s*([A-Z0-9_]+)\s*=\s*(.*?)\s*$') {
        $values[$Matches[1]] = $Matches[2].Trim('"').Trim("'")
    }
}
$required = @('BINGO_MAVEN_MYSQL_URL', 'BINGO_MAVEN_MYSQL_USERNAME', 'BINGO_MAVEN_MYSQL_PASSWORD')
foreach ($name in $required) {
    if (-not $values.ContainsKey($name) -or [string]::IsNullOrWhiteSpace($values[$name])) {
        throw "The approved integration-test configuration is missing $name."
    }
}

$target = [Uri]($values['BINGO_MAVEN_MYSQL_URL'] -replace '^jdbc:', '')
$targetSchema = $target.AbsolutePath.Trim('/')
if ($target.Host -cne '127.0.0.1' -or $target.Port -ne 3306 -or
    $targetSchema -cne 'bingo_qa_maven_test' -or
    $values['BINGO_MAVEN_MYSQL_USERNAME'] -cne 'bingo_qa_maven_runner' -or
    $values['BINGO_MAVEN_MYSQL_URL'] -match '(?i)createDatabaseIfNotExist\s*=\s*true') {
    throw 'Refusing Maven tests: the configured target is outside the approved local disposable MySQL schema.'
}
# This switch blocks synthetic deposit-posting scenarios; it does not disable
# SignupRewardPostingIntegrationTest or skip its reward assertions. That suite
# inserts controlled ledger rows directly and remains guarded by the V40 preflight.
if (-not $values.ContainsKey('BINGO_MAVEN_SYNTHETIC_FINANCIAL_TESTS_ENABLED') -or
    $values['BINGO_MAVEN_SYNTHETIC_FINANCIAL_TESTS_ENABLED'] -notmatch '^(?i:false|0|no)$') {
    throw 'Refusing campaign integration tests unless synthetic financial posting is explicitly disabled.'
}
# This switch blocks simulated bank/deposit posting. The reward suite still
# executes its assertions using isolated, direct posted-ledger test fixtures;
# it contains no JUnit skip/assumption gate on this setting.

$mysql = Get-Command mysql.exe -ErrorAction SilentlyContinue
if (-not $mysql) {
    throw 'mysql.exe is required for the read-only database identity and schema-version preflight.'
}

$readOnlyUrl = [string]$env:BINGO_QA_MAVEN_READONLY_MYSQL_URL
$readOnlyUsername = [string]$env:BINGO_QA_MAVEN_READONLY_MYSQL_USERNAME
$readOnlyPassword = [string]$env:BINGO_QA_MAVEN_READONLY_MYSQL_PASSWORD
if ([string]::IsNullOrWhiteSpace($readOnlyUrl) -or
    [string]::IsNullOrWhiteSpace($readOnlyUsername) -or
    [string]::IsNullOrWhiteSpace($readOnlyPassword)) {
    throw 'Set the dedicated process-scoped Maven QA read-only database identity before running the integration test.'
}
$readOnlyUri = $null
if (-not $readOnlyUrl.StartsWith('jdbc:mysql://', [StringComparison]::OrdinalIgnoreCase) -or
    -not [Uri]::TryCreate(($readOnlyUrl -replace '^jdbc:', ''), [UriKind]::Absolute, [ref]$readOnlyUri) -or
    $readOnlyUri.Host -cne '127.0.0.1' -or $readOnlyUri.Port -ne 3306 -or
    $readOnlyUri.AbsolutePath.Trim('/') -cne 'bingo_qa_maven_test' -or
    $readOnlyUrl -match '(?i)createDatabaseIfNotExist\s*=\s*true' -or
    $readOnlyUsername -notmatch '^[A-Za-z0-9_]+$' -or
    $readOnlyUsername -ceq $values['BINGO_MAVEN_MYSQL_USERNAME']) {
    throw 'Read-only Maven verification identity must be distinct from the writable runner and target only local bingo_qa_maven_test.'
}

# The fixtures commit in independent request/service transactions. Serialize
# launcher runs on this machine because they intentionally reuse fixed phones.
$lockPath = Join-Path $env:TEMP 'bingo-reward-integration-tests.lock'
try {
    $lock = [System.IO.File]::Open($lockPath, [System.IO.FileMode]::OpenOrCreate,
        [System.IO.FileAccess]::ReadWrite, [System.IO.FileShare]::None)
} catch {
    throw 'Another reward integration launcher appears to be running; wait for it to finish before retrying.'
}

try {
    $previousMysqlPwd = [Environment]::GetEnvironmentVariable('MYSQL_PWD', 'Process')
    $env:MYSQL_PWD = $readOnlyPassword
    try {
        $identityQuery = 'SELECT DATABASE(),CURRENT_USER(),@@hostname,@@port,CURRENT_ROLE()'
        $identityOutput = @(& $mysql.Source --protocol=TCP --host=127.0.0.1 --port=3306 `
            "--user=$readOnlyUsername" --database=bingo_qa_maven_test --batch --raw --skip-column-names `
            --execute $identityQuery 2>$null)
        if ($LASTEXITCODE -ne 0 -or @($identityOutput).Count -ne 1) {
            throw 'Read-only database preflight failed; refusing to start integration tests.'
        }
        $identity = ([string]$identityOutput[0]).Split([char]9)
        if ($identity.Count -ne 5 -or $identity[0] -cne 'bingo_qa_maven_test' -or
            $identity[1] -notmatch ('^' + [regex]::Escape($readOnlyUsername) + '@(localhost|127\.0\.0\.1)$') -or
            [string]::IsNullOrWhiteSpace($identity[2]) -or $identity[3] -cne '3306' -or
            $identity[4] -cne 'NONE') {
            throw 'Authenticated read-only identity is not local to the exact Maven QA schema.'
        }

        $grants = @(& $mysql.Source --protocol=TCP --host=127.0.0.1 --port=3306 `
            "--user=$readOnlyUsername" --database=bingo_qa_maven_test --batch --raw --skip-column-names `
            --execute 'SHOW GRANTS FOR CURRENT_USER()' 2>$null)
        if ($LASTEXITCODE -ne 0 -or -not $grants) {
            throw 'Could not verify the read-only Maven QA account grants.'
        }
        $null = Assert-AndroidTestReadonlyGrants -Grants @($grants) `
            -Schema 'bingo_qa_maven_test' -Username $readOnlyUsername `
            -AuthenticatedHost ([regex]::Match($identity[1], '@(?<host>localhost|127\.0\.0\.1)$').Groups['host'].Value) `
            -CurrentRole $identity[4]

        $historyRows = @(& $mysql.Source --protocol=TCP --host=127.0.0.1 --port=3306 `
            "--user=$readOnlyUsername" --database=bingo_qa_maven_test --batch --raw --skip-column-names `
            --execute 'SELECT COALESCE(version,''),success,COALESCE(checksum,''),installed_rank,type,script FROM flyway_schema_history ORDER BY installed_rank' 2>$null)
        if ($LASTEXITCODE -ne 0 -or @($historyRows).Count -eq 0) {
            throw 'Read-only full Flyway history query failed; refusing integration tests.'
        }
        $migrationDirectories = @(
            (Join-Path $backendRoot 'src\main\resources\db\migration\common'),
            (Join-Path $backendRoot 'src\main\resources\db\migration\test')
        )
        $sourceVersions = @(
            foreach ($migrationDirectory in $migrationDirectories) {
                Get-ChildItem -LiteralPath $migrationDirectory -File -Recurse |
                    ForEach-Object { if ($_.Name -match '^V(\d+)__') { [int]$matches[1] } }
            }
        )
        $lastRank = 0
        $appliedVersions = @()
        $baselineVersion = 0
        foreach ($historyRow in $historyRows) {
            $parts = ([string]$historyRow).Split([char]9)
            if ($parts.Count -ne 6 -or $parts[1] -cne '1' -or
                $parts[3] -notmatch '^\d+$' -or [int]$parts[3] -le $lastRank) {
                throw 'Flyway history contains a failed, malformed, or unordered migration record; refusing writes.'
            }
            $lastRank = [int]$parts[3]
            if (-not [string]::IsNullOrWhiteSpace($parts[0])) {
                $appliedVersions += $parts[0]
                if ($parts[4] -ceq 'BASELINE') {
                    $baselineVersion = [Math]::Max($baselineVersion, [int]$parts[0])
                }
                if ($parts[4] -cne 'BASELINE' -and [int]$parts[0] -notin $sourceVersions) {
                    throw 'Flyway history contains a version absent from source; refusing writes.'
                }
            }
            if ($parts[4] -eq 'SQL' -and [string]::IsNullOrWhiteSpace($parts[2])) {
                throw 'Flyway SQL migration history lacks a checksum; refusing writes.'
            }
        }
        if ($appliedVersions.Count -eq 0 -or [int]$appliedVersions[-1] -ne [int]$requiredSchemaVersion) {
            throw 'Database schema version or full migration history does not match the current V52 integration-test contract.'
        }
        $pendingVersions = @(
            $sourceVersions | Sort-Object -Unique | Where-Object {
                [int]$_ -le [int]$requiredSchemaVersion -and
                [int]$_ -gt $baselineVersion -and [string]$_ -notin $appliedVersions
            }
        )
        if ($pendingVersions.Count -gt 0) {
            throw 'Maven QA history is missing source migrations required through V52; refusing the integration test.'
        }
    } finally {
        if ($null -eq $previousMysqlPwd) {
            Remove-Item Env:\MYSQL_PWD -ErrorAction SilentlyContinue
        } else {
            $env:MYSQL_PWD = $previousMysqlPwd
        }
    }

    $flywayValidationDirectory = Join-Path $env:TEMP "bingo-reward-flyway-validation-$([Guid]::NewGuid().ToString('N'))"
    Push-Location $backendRoot
    try {
        & mvn --offline --settings $settingsFile "-Dbingo.build.directory=$flywayValidationDirectory" `
            '-Dbingo.qa.readonly.env-prefix=BINGO_QA_MAVEN_READONLY_MYSQL' `
            "-Dbingo.qa.flyway.version=$requiredSchemaVersion" `
            '-Dtest=ReadOnlyFlywayCompatibilityTest' test
        if ($LASTEXITCODE -ne 0) {
            throw 'Read-only Flyway checksum/schema compatibility validation failed; refusing reward integration tests.'
        }
    } finally {
        Pop-Location
        if (Test-Path -LiteralPath $flywayValidationDirectory -PathType Container) {
            Remove-Item -LiteralPath $flywayValidationDirectory -Recurse -Force
        }
    }

    $environmentNames = $required + @('BINGO_MAVEN_SYNTHETIC_FINANCIAL_TESTS_ENABLED')
    $previousEnvironment = @{}
    foreach ($name in $environmentNames) {
        $previousEnvironment[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
        if ($values.ContainsKey($name)) {
            [Environment]::SetEnvironmentVariable($name, $values[$name], 'Process')
        }
    }

    Push-Location $backendRoot
    try {
        & mvn --settings $settingsFile '-Dspring.flyway.enabled=false' `
            '-Dtest=SignupRewardPostingIntegrationTest' test
        if ($LASTEXITCODE -ne 0) {
            throw "Reward integration tests failed with exit code $LASTEXITCODE. No schema migration was enabled."
        }
    } finally {
        Pop-Location
    }
} finally {
    foreach ($name in $environmentNames) {
        if ($null -eq $previousEnvironment[$name]) {
            Remove-Item "Env:\$name" -ErrorAction SilentlyContinue
        } else {
            [Environment]::SetEnvironmentVariable($name, $previousEnvironment[$name], 'Process')
        }
    }
    $lock.Dispose()
}
