[CmdletBinding()]
param(
    [switch]$ResumeEmptySchema
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$backendRoot = Join-Path $repoRoot 'bingo-backend'
$envFile = Join-Path $backendRoot '.env.test'
$testResources = Join-Path $backendRoot 'src\test\resources'
$androidTestConfig = Join-Path $testResources 'qa-functional-overrides.yml'
$migrationRoot = Join-Path $backendRoot 'src\main\resources\db\migration'
$policyModule = Join-Path $PSScriptRoot 'AndroidTestBackendPolicy.psm1'
$mysqlModule = Join-Path $PSScriptRoot 'LocalQaMySqlClient.psm1'
$bootstrapModule = Join-Path $PSScriptRoot 'LocalAndroidTestDatabaseBootstrap.psm1'
Import-Module $policyModule -Force
Import-Module $mysqlModule -Force
Import-Module $bootstrapModule -Force

function Get-AndroidTestMigrationVersions {
    param([Parameter(Mandatory)][string[]]$Directories)

    $versions = [System.Collections.Generic.List[string]]::new()
    foreach ($directory in $Directories) {
        if (-not (Test-Path -LiteralPath $directory -PathType Container)) {
            throw "Required Android-test migration location is missing: $directory"
        }
        foreach ($file in Get-ChildItem -LiteralPath $directory -File -Recurse -Filter '*.sql') {
            if ($file.Name -notmatch '^V(?<version>\d+(?:[._]\d+)*)__.+\.sql$') {
                throw "Android-test bootstrap supports only versioned SQL migrations; unexpected migration file: $($file.Name)"
            }
            $versions.Add($matches.version.Replace('_', '.'))
        }
    }
    if ($versions.Count -eq 0 -or
        @($versions | Select-Object -Unique).Count -ne $versions.Count) {
        throw 'Android-test migration source is empty or contains duplicate versions.'
    }
    return $versions.ToArray()
}

function Invoke-AndroidTestBootstrapAdminQuery {
    param(
        [Parameter(Mandatory)][string]$Sql,
        [Parameter(Mandatory)][string]$ExecutablePath,
        [Parameter(Mandatory)][string]$Username,
        [Parameter(Mandatory)][securestring]$Password
    )

    $result = Invoke-LocalQaMySqlQuery -ExecutablePath $ExecutablePath `
        -Username $Username -Database mysql -Sql $Sql -Password $Password
    if ($result.ExitCode -ne 0) {
        throw (Format-LocalQaMySqlFailure -Result $result -Context 'Local MySQL administrator query failed')
    }
    return $result.Output
}

function Invoke-AndroidTestBootstrapApplicationQuery {
    param(
        [Parameter(Mandatory)][string]$Sql,
        [Parameter(Mandatory)][string]$ExecutablePath,
        [Parameter(Mandatory)][string]$Username,
        [Parameter(Mandatory)][securestring]$Password
    )

    $result = Invoke-LocalQaMySqlQuery -ExecutablePath $ExecutablePath `
        -Username $Username -Database bingo_qa_test -Sql $Sql -Password $Password
    if ($result.ExitCode -ne 0) {
        throw (Format-LocalQaMySqlFailure -Result $result -Context 'Functional QA application identity query failed')
    }
    return $result.Output
}

if ([System.Security.Principal.WindowsIdentity]::GetCurrent().Name -match 'CodexSandboxOffline') {
    throw 'Run this script from the normal interactive VS Code PowerShell session under your Windows user account.'
}
if (-not (Test-Path -LiteralPath $envFile -PathType Leaf) -or
    -not (Test-Path -LiteralPath $testResources -PathType Container) -or
    -not (Test-Path -LiteralPath $androidTestConfig -PathType Leaf)) {
    throw 'Ignored local backend configuration or android-test resources are missing.'
}

$git = Get-Command git.exe -ErrorAction Stop
& $git.Source -C $repoRoot check-ignore -q -- 'bingo-backend/.env.test'
if ($LASTEXITCODE -ne 0) {
    throw 'Refusing bootstrap because bingo-backend/.env.test is not ignored by Git.'
}

$settings = @{}
foreach ($line in Get-Content -LiteralPath $envFile) {
    if ($line -match '^\s*([A-Za-z0-9_]+)=(.*)\s*$') {
        $settings[$matches[1]] = $matches[2].Trim().Trim('"').Trim("'")
    }
}
foreach ($key in @('BINGO_TEST_MYSQL_URL', 'BINGO_TEST_MYSQL_USERNAME', 'BINGO_TEST_MYSQL_PASSWORD')) {
    if (-not $settings.ContainsKey($key) -or [string]::IsNullOrWhiteSpace([string]$settings[$key])) {
        throw "Required ignored local backend setting is missing: $key"
    }
}
$datasource = Assert-AndroidTestDatasource -JdbcUrl ([string]$settings.BINGO_TEST_MYSQL_URL)
$applicationUsername = [string]$settings.BINGO_TEST_MYSQL_USERNAME
if ($applicationUsername -cne 'bingo_qa_test_runner') {
    throw 'Database bootstrap requires the repository-approved non-root bingo_qa_test_runner account.'
}

$migrationDirectories = @(
    (Join-Path $migrationRoot 'common'),
    (Join-Path $migrationRoot 'test'),
    (Join-Path $migrationRoot 'history-release')
)
$expectedVersions = @(Get-AndroidTestMigrationVersions -Directories $migrationDirectories)

$listeners = @(
    Get-NetTCPConnection -LocalPort 3306 -State Listen -ErrorAction SilentlyContinue |
        Select-Object LocalAddress, LocalPort, OwningProcess -Unique
)
if ($listeners.Count -ne 1 -or $listeners[0].LocalAddress -cne '127.0.0.1' -or
    [int]$listeners[0].LocalPort -ne 3306) {
    throw 'Refusing bootstrap: MySQL must have exactly one listener bound exclusively to 127.0.0.1:3306.'
}
$service = Get-CimInstance Win32_Service -Filter "Name='MySQL80'" -ErrorAction SilentlyContinue
$serviceProcess = if ($null -ne $service -and [int]$service.ProcessId -gt 0) {
    Get-CimInstance Win32_Process -Filter "ProcessId=$([int]$service.ProcessId)" -ErrorAction SilentlyContinue
} else { $null }
$listenerProcess = Get-CimInstance Win32_Process -Filter `
    "ProcessId=$([int]$listeners[0].OwningProcess)" -ErrorAction SilentlyContinue
if ($null -eq $service -or $null -eq $serviceProcess -or $null -eq $listenerProcess) {
    throw 'Refusing bootstrap: local MySQL80 service/listener process identity is unavailable.'
}
$serviceIdentity = Assert-AndroidTestLocalMysqlServiceIdentity `
    -ListenerAddress ([string]$listeners[0].LocalAddress) `
    -ListenerProcessId ([int]$listeners[0].OwningProcess) `
    -ListenerProcessName ([string]$listenerProcess.Name) `
    -ListenerParentProcessId ([int]$listenerProcess.ParentProcessId) `
    -ServiceName ([string]$service.Name) `
    -ServiceState ([string]$service.State) `
    -ServiceProcessId ([int]$service.ProcessId) `
    -ServiceProcessName ([string]$serviceProcess.Name) `
    -ServicePathName ([string]$service.PathName)

$mysqlCommand = Get-Command mysql.exe -ErrorAction Stop
$javaCommand = Get-Command java.exe -ErrorAction Stop
$javaHome = Split-Path -Parent (Split-Path -Parent $javaCommand.Source)
$javaExecutable = Join-Path $javaHome 'bin\java.exe'
$javaVersion = & $javaExecutable -version 2>&1 | Out-String
if ($javaVersion -notmatch 'version "25(?:\.|")' -or
    -not (Test-Path -LiteralPath (Join-Path $javaHome 'bin\javac.exe') -PathType Leaf)) {
    throw 'The Flyway bootstrap requires the already-installed JDK 25; no Java installation or global configuration was changed.'
}

$runBase = 'QA_PLATFORM_' + (Get-Date -Format 'yyyyMMdd_HHmmss')
$runId = $runBase
$suffix = 1
$rawEvidenceRoot = Join-Path $repoRoot 'test-results\qa-runs'
while (Test-Path -LiteralPath (Join-Path $rawEvidenceRoot $runId)) {
    $suffix++
    $runId = '{0}_{1:D2}' -f $runBase, $suffix
}
$rawEvidenceDirectory = Join-Path $rawEvidenceRoot $runId
$bootstrapOutputDirectory = Join-Path $rawEvidenceDirectory 'backend\database-bootstrap'
New-Item -ItemType Directory -Path $bootstrapOutputDirectory -Force | Out-Null
if ($ResumeEmptySchema) {
    Write-Host "Verified guarded empty-schema resume target: 127.0.0.1:3306/$($datasource.Schema); run $runId."
} else {
    Write-Host "Verified first-time bootstrap target: 127.0.0.1:3306/$($datasource.Schema); run $runId."
}
Write-Host "Verified MySQL80 listener and service identity; active config: $($serviceIdentity.ActiveConfigPath)."

$commit = (& $git.Source -C $repoRoot rev-parse HEAD)
if ($LASTEXITCODE -ne 0 -or [string]::IsNullOrWhiteSpace([string]$commit)) {
    throw 'Could not identify the checked-out source revision.'
}
$sourceFingerprintBeforeBuild = Get-AndroidTestBackendSourceFingerprint -RepositoryRoot $repoRoot
$buildDirectory = Join-Path $env:TEMP "bingo-platform-$runId\build"
New-Item -ItemType Directory -Path $buildDirectory -Force | Out-Null
$mavenLog = Join-Path $bootstrapOutputDirectory 'maven-package.log'
$previousJavaHome = [Environment]::GetEnvironmentVariable('JAVA_HOME', 'Process')
$previousPath = [Environment]::GetEnvironmentVariable('PATH', 'Process')
$env:JAVA_HOME = $javaHome
$env:PATH = "$javaHome\bin;$previousPath"
Push-Location $backendRoot
try {
    & mvn --batch-mode --no-transfer-progress "-Dbingo.build.directory=$buildDirectory" -DskipTests package *> $mavenLog
    if ($LASTEXITCODE -ne 0) {
        $safeBuildTail = @(Get-Content -LiteralPath $mavenLog -Tail 30)
        $safeBuildTail | Write-Host
        throw 'Backend package build failed before any database query or mutation.'
    }
} finally {
    Pop-Location
    if ($null -eq $previousJavaHome) {
        Remove-Item Env:\JAVA_HOME -ErrorAction SilentlyContinue
    } else { $env:JAVA_HOME = $previousJavaHome }
    $env:PATH = $previousPath
}
$sourceFingerprint = Get-AndroidTestBackendSourceFingerprint -RepositoryRoot $repoRoot
if ($sourceFingerprint -cne $sourceFingerprintBeforeBuild) {
    throw 'Backend source fingerprint changed during the bootstrap build; no database change was attempted.'
}
$jarCandidates = @(
    Get-ChildItem -LiteralPath $buildDirectory -File -Filter 'bingo-backend-*.jar' |
        Where-Object { $_.Name -notmatch '\.original$' }
)
if ($jarCandidates.Count -ne 1) {
    throw 'The isolated bootstrap build did not produce exactly one backend application JAR.'
}
$jarPath = $jarCandidates[0].FullName
$artifactSha256 = (Get-FileHash -LiteralPath $jarPath -Algorithm SHA256).Hash
$testResourcesUri = ([Uri]::new($androidTestConfig)).AbsoluteUri

$adminUsername = Read-Host 'Local MySQL administrator username (blank selects root)'
if ([string]::IsNullOrWhiteSpace($adminUsername)) { $adminUsername = 'root' }
if ($adminUsername -notmatch '^[A-Za-z0-9_]+$') {
    throw 'MySQL administrator username contains unsupported characters.'
}
$adminPassword = Read-Host 'Enter local MySQL administrator password (masked)' -AsSecureString
if ($adminPassword.Length -eq 0) {
    $adminPassword.Dispose()
    throw 'Administrator password was empty; no database change was attempted.'
}
$applicationPasswordText = [string]$settings.BINGO_TEST_MYSQL_PASSWORD
$applicationPassword = ConvertTo-SecureString -String $applicationPasswordText -AsPlainText -Force
$applicationPasswordText = $null
$mysqlExecutablePath = $mysqlCommand.Source
$adminQueryCommand = Get-Command Invoke-AndroidTestBootstrapAdminQuery -CommandType Function -ErrorAction Stop
$applicationQueryCommand = Get-Command Invoke-AndroidTestBootstrapApplicationQuery -CommandType Function -ErrorAction Stop
$migrationValidationCommand = Get-Command Start-AndroidTestMigrationValidation -CommandType Function -ErrorAction Stop
$adminQueryInvoker = {
    param([string]$Sql)
    & $adminQueryCommand -Sql $Sql -ExecutablePath $mysqlExecutablePath `
        -Username $adminUsername -Password $adminPassword
}.GetNewClosure()
$applicationQueryInvoker = {
    param([string]$Sql)
    & $applicationQueryCommand -Sql $Sql -ExecutablePath $mysqlExecutablePath `
        -Username $applicationUsername -Password $applicationPassword
}.GetNewClosure()
$createDatabase = {
    param([string]$Sql)
    & $adminQueryCommand -Sql $Sql -ExecutablePath $mysqlExecutablePath `
        -Username $adminUsername -Password $adminPassword | Out-Null
}.GetNewClosure()
$flywayRunner = {
    & $migrationValidationCommand -JavaExecutable $javaExecutable `
        -JarPath $jarPath -TestResourcesUri $testResourcesUri `
        -JdbcUrl ([string]$settings.BINGO_TEST_MYSQL_URL) `
        -DatabaseUsername $applicationUsername -DatabasePassword $applicationPassword `
        -OutputDirectory $bootstrapOutputDirectory
}.GetNewClosure()

try {
    $bootstrapResult = Invoke-AndroidTestFirstTimeDatabaseBootstrap `
        -AdminUsername $adminUsername -ApplicationUsername $applicationUsername `
        -AdminQueryInvoker $adminQueryInvoker -ApplicationQueryInvoker $applicationQueryInvoker `
        -CreateDatabase $createDatabase -RunFlywayAndJpaValidation $flywayRunner `
        -ExpectedVersions $expectedVersions -ResumeEmptySchema:$ResumeEmptySchema
    if ($bootstrapResult.ResumedExistingSchema) {
        Write-Host "PASS: resumed existing empty $($bootstrapResult.Schema) with $($bootstrapResult.CharacterSet)/$($bootstrapResult.Collation), applied and validated Flyway V$($bootstrapResult.CurrentFlywayVersion) ($($bootstrapResult.SuccessfulMigrations) migrations), and completed Hibernate schema validation."
    } else {
        Write-Host "PASS: created only $($bootstrapResult.Schema) with $($bootstrapResult.CharacterSet)/$($bootstrapResult.Collation), applied and validated Flyway V$($bootstrapResult.CurrentFlywayVersion) ($($bootstrapResult.SuccessfulMigrations) migrations), and completed Hibernate schema validation."
    }
    Write-Host "Source commit: $(([string]$commit).Trim()); source fingerprint: $sourceFingerprint; artifact SHA-256: $artifactSha256."
    Write-Host "No fixtures, read-only accounts, existing databases, application accounts, or grants were changed. Sanitized raw bootstrap logs: $bootstrapOutputDirectory."
} catch {
    if (Test-Path -LiteralPath $bootstrapOutputDirectory) {
        Write-Warning "Bootstrap/resume stopped without cleanup or repair. Existing databases and all schema/history are preserved. Run-specific local logs: $bootstrapOutputDirectory."
    }
    throw
} finally {
    $adminPassword.Dispose()
    $applicationPassword.Dispose()
    $settings = $null
}
