[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$backendRoot = Join-Path $repoRoot 'bingo-backend'
$envFile = Join-Path $backendRoot '.env.test'
$testResources = Join-Path $backendRoot 'src\test\resources'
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

function Start-AndroidTestMigrationValidation {
    param(
        [Parameter(Mandatory)][string]$JavaExecutable,
        [Parameter(Mandatory)][string]$JarPath,
        [Parameter(Mandatory)][string]$TestResourcesUri,
        [Parameter(Mandatory)][string]$JdbcUrl,
        [Parameter(Mandatory)][string]$DatabaseUsername,
        [Parameter(Mandatory)][securestring]$DatabasePassword,
        [Parameter(Mandatory)][string]$OutputDirectory
    )

    $stdoutPath = Join-Path $OutputDirectory 'flyway-startup.stdout.log'
    $stderrPath = Join-Path $OutputDirectory 'flyway-startup.stderr.log'
    $passwordPointer = [IntPtr]::Zero
    $plainPassword = $null
    $process = $null
    $startupVerified = $false
    $processStoppedByBootstrap = $false
    $processExitCode = $null
    $failureReason = $null
    $stdoutLines = [System.Collections.Concurrent.ConcurrentQueue[string]]::new()
    $stderrLines = [System.Collections.Concurrent.ConcurrentQueue[string]]::new()
    $stdoutHandler = $null
    $stderrHandler = $null
    try {
        $passwordPointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($DatabasePassword)
        $plainPassword = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($passwordPointer)
        $startInfo = [System.Diagnostics.ProcessStartInfo]::new()
        $startInfo.FileName = $JavaExecutable
        $startInfo.UseShellExecute = $false
        $startInfo.CreateNoWindow = $true
        $startInfo.RedirectStandardOutput = $true
        $startInfo.RedirectStandardError = $true
        foreach ($argument in @(
            '-jar',
            $JarPath,
            "--spring.config.additional-location=$TestResourcesUri",
            '--spring.profiles.active=android-test',
            '--spring.main.web-application-type=none',
            '--spring.main.keep-alive=false',
            '--spring.datasource.url=' + $JdbcUrl,
            '--spring.datasource.username=' + $DatabaseUsername,
            '--spring.flyway.enabled=true',
            '--spring.flyway.locations=classpath:db/migration/common,classpath:db/migration/test',
            '--spring.flyway.create-schemas=false',
            '--spring.flyway.clean-disabled=true',
            '--spring.flyway.validate-on-migrate=true',
            '--spring.jpa.hibernate.ddl-auto=validate',
            '--app.qa.test-runtime-identity-reporting-enabled=false',
            '--app.qa.android-test-fixtures-bootstrap-enabled=false',
            '--app.qa.synthetic-financial-tests-enabled=false',
            '--app.wallet.deposit-simulation-enabled=false',
            '--app.wallet.adjustment-simulation-enabled=false',
            '--app.notifications.scheduled-dispatch-enabled=false',
            '--app.notifications.external-delivery-enabled=false',
            '--CORS_ALLOWED_ORIGINS=http://127.0.0.1:5174'
        )) {
            $startInfo.ArgumentList.Add([string]$argument)
        }
        $startInfo.Environment['BINGO_TEST_MYSQL_URL'] = $JdbcUrl
        $startInfo.Environment['BINGO_TEST_MYSQL_USERNAME'] = $DatabaseUsername
        $startInfo.Environment['BINGO_TEST_MYSQL_PASSWORD'] = $plainPassword
        $startInfo.Environment['SPRING_PROFILES_ACTIVE'] = 'android-test'
        $startInfo.Environment['LOG_FILE'] = Join-Path $OutputDirectory 'flyway-startup.log'

        $process = [System.Diagnostics.Process]::new()
        $process.StartInfo = $startInfo
        $stdoutHandler = [System.Diagnostics.DataReceivedEventHandler]({
            param($sender, $eventArgs)
            if ($null -ne $eventArgs.Data) { $null = $stdoutLines.Enqueue($eventArgs.Data) }
        }.GetNewClosure())
        $stderrHandler = [System.Diagnostics.DataReceivedEventHandler]({
            param($sender, $eventArgs)
            if ($null -ne $eventArgs.Data) { $null = $stderrLines.Enqueue($eventArgs.Data) }
        }.GetNewClosure())
        $process.add_OutputDataReceived($stdoutHandler)
        $process.add_ErrorDataReceived($stderrHandler)
        if (-not $process.Start()) {
            throw 'The guarded android-test Flyway validation process did not start.'
        }
        $process.BeginOutputReadLine()
        $process.BeginErrorReadLine()
        $deadline = [DateTimeOffset]::UtcNow.AddMinutes(5)
        while ([DateTimeOffset]::UtcNow -lt $deadline) {
            $consoleText = [string]::Join("`n", $stdoutLines.ToArray()) + "`n" +
                [string]::Join("`n", $stderrLines.ToArray())
            if ($consoleText -match '(?m)\bStarted\s+\w+\s+in\s+') {
                $startupVerified = $true
                break
            }
            if ($consoleText -match '(?m)APPLICATION FAILED TO START|Migration .* failed|Schema-validation:') {
                $failureReason = 'Backend Flyway migration or Hibernate schema validation reported a startup failure.'
                break
            }
            if ($process.HasExited) {
                $process.WaitForExit()
                $processExitCode = $process.ExitCode
                $consoleText = [string]::Join("`n", $stdoutLines.ToArray()) + "`n" +
                    [string]::Join("`n", $stderrLines.ToArray())
                $startupVerified = $consoleText -match '(?m)\bStarted\s+\w+\s+in\s+'
                break
            }
            Start-Sleep -Milliseconds 500
        }
        if (-not $startupVerified -and -not $process.HasExited -and
            [DateTimeOffset]::UtcNow -ge $deadline) {
            $failureReason = 'Timed out waiting for Flyway migration and Hibernate schema validation to complete.'
        }
        if (($startupVerified -or -not [string]::IsNullOrWhiteSpace($failureReason)) -and
            -not $process.HasExited) {
            $process.Kill($true)
            $process.WaitForExit()
            $processStoppedByBootstrap = $true
        } elseif ($process.HasExited -and $null -eq $processExitCode) {
            $processExitCode = $process.ExitCode
        }
        $process.WaitForExit()
        $stdout = [string]::Join("`n", $stdoutLines.ToArray())
        $stderr = [string]::Join("`n", $stderrLines.ToArray())
        if (-not [string]::IsNullOrEmpty($plainPassword)) {
            $stdout = $stdout.Replace($plainPassword, '[REDACTED]')
            $stderr = $stderr.Replace($plainPassword, '[REDACTED]')
        }
        [System.IO.File]::WriteAllText($stdoutPath, $stdout, [System.Text.Encoding]::UTF8)
        [System.IO.File]::WriteAllText($stderrPath, $stderr, [System.Text.Encoding]::UTF8)
        if (-not $startupVerified -or
            ($null -ne $processExitCode -and $processExitCode -ne 0)) {
            if ([string]::IsNullOrWhiteSpace($failureReason)) {
                $failureReason = "Backend migration process exited with code $processExitCode before successful schema validation."
            }
            $logText = $stdout + "`n" + $stderr
            $safeTail = @($logText -split '\r?\n' | Select-Object -Last 30)
            $diagnosticPath = Join-Path $OutputDirectory 'flyway-startup-failure-sanitized.txt'
            [System.IO.File]::WriteAllLines($diagnosticPath, $safeTail, [System.Text.Encoding]::UTF8)
            throw "$failureReason The new bingo_qa_test schema was preserved without cleanup; inspect sanitized local diagnostics at $diagnosticPath."
        }
        return [pscustomobject]@{
            StartupVerified = $true
            JpaValidationVerified = $true
            ProcessExitCode = $processExitCode
            ProcessStoppedByBootstrap = $processStoppedByBootstrap
        }
    } finally {
        if ($null -ne $process -and -not $process.HasExited) {
            $process.Kill($true)
            $process.WaitForExit()
        }
        if ($null -ne $process) {
            if ($null -ne $stdoutHandler) { $process.remove_OutputDataReceived($stdoutHandler) }
            if ($null -ne $stderrHandler) { $process.remove_ErrorDataReceived($stderrHandler) }
            $process.Dispose()
        }
        if ($passwordPointer -ne [IntPtr]::Zero) {
            [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($passwordPointer)
        }
        $plainPassword = $null
    }
}

if ([System.Security.Principal.WindowsIdentity]::GetCurrent().Name -match 'CodexSandboxOffline') {
    throw 'Run this script from the normal interactive VS Code PowerShell session under your Windows user account.'
}
if (-not (Test-Path -LiteralPath $envFile -PathType Leaf) -or
    -not (Test-Path -LiteralPath $testResources -PathType Container)) {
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
    (Join-Path $migrationRoot 'test')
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
$bootstrapOutputDirectory = Join-Path $rawEvidenceDirectory 'database-bootstrap'
New-Item -ItemType Directory -Path $bootstrapOutputDirectory -Force | Out-Null
Write-Host "Verified first-time bootstrap target: 127.0.0.1:3306/$($datasource.Schema); run $runId."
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
$testResourcesUri = ([Uri]::new(($testResources.TrimEnd('\') + '\'))).AbsoluteUri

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
$adminQueryInvoker = {
    param([string]$Sql)
    Invoke-AndroidTestBootstrapAdminQuery -Sql $Sql -ExecutablePath $mysqlExecutablePath `
        -Username $adminUsername -Password $adminPassword
}.GetNewClosure()
$applicationQueryInvoker = {
    param([string]$Sql)
    Invoke-AndroidTestBootstrapApplicationQuery -Sql $Sql -ExecutablePath $mysqlExecutablePath `
        -Username $applicationUsername -Password $applicationPassword
}.GetNewClosure()
$createDatabase = {
    param([string]$Sql)
    Invoke-AndroidTestBootstrapAdminQuery -Sql $Sql -ExecutablePath $mysqlExecutablePath `
        -Username $adminUsername -Password $adminPassword | Out-Null
}.GetNewClosure()
$flywayRunner = {
    Start-AndroidTestMigrationValidation -JavaExecutable $javaExecutable `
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
        -ExpectedVersions $expectedVersions
    Write-Host "PASS: created only $($bootstrapResult.Schema) with $($bootstrapResult.CharacterSet)/$($bootstrapResult.Collation), applied and validated Flyway V$($bootstrapResult.CurrentFlywayVersion) ($($bootstrapResult.SuccessfulMigrations) migrations), and completed Hibernate schema validation."
    Write-Host "Source commit: $(([string]$commit).Trim()); source fingerprint: $sourceFingerprint; artifact SHA-256: $artifactSha256."
    Write-Host "No fixtures, read-only accounts, existing databases, application accounts, or grants were changed. Sanitized raw bootstrap logs: $bootstrapOutputDirectory."
} catch {
    if (Test-Path -LiteralPath $bootstrapOutputDirectory) {
        Write-Warning "Bootstrap stopped without cleanup or repair. Existing databases and all created schema/history are preserved. Run-specific local logs: $bootstrapOutputDirectory."
    }
    throw
} finally {
    $adminPassword.Dispose()
    $applicationPassword.Dispose()
    $settings = $null
}
