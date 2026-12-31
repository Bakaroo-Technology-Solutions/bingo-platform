Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$testRoot = Join-Path ([System.IO.Path]::GetTempPath()) ('bingo-qa-entrypoints-' + [guid]::NewGuid().ToString('N'))
$childScript = Join-Path $testRoot 'entrypoint-child.ps1'
$migrationSource = Join-Path $testRoot 'QaMigrationProbe.java'
$migrationClasses = Join-Path $testRoot 'classes'
$migrationJar = Join-Path $testRoot 'qa-migration-probe.jar'
$javac = Get-Command javac.exe -ErrorAction Stop
$jar = Get-Command jar.exe -ErrorAction Stop
$pwsh = Get-Command pwsh.exe -ErrorAction Stop
$runToken = [guid]::NewGuid().ToString('N')
$runDirectory = Join-Path $repoRoot "test-results\qa-runs\QA_PLATFORM_20991231_$runToken"
$scenarios = @('bootstrap', 'resume-empty', 'resume-objects', 'account-create', 'account-existing')

$childSource = @'
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
if ($PSVersionTable.PSVersion.Major -lt 7) { throw 'The integration child must run under PowerShell 7.' }
Microsoft.PowerShell.Core\Import-Module (Join-Path $env:QA_REPO_ROOT 'scripts\qa\AndroidTestBackendPolicy.psm1') -Force

$mockState = @{
    Calls = [System.Collections.Generic.List[string]]::new()
    ReadHostPrompts = [System.Collections.Generic.List[string]]::new()
    SchemaCreated = $env:QA_SCENARIO -like 'resume-*'
    Accounts = @{}
    Grants = @{}
}

function Get-Command {
    [CmdletBinding()]
    param(
        [Parameter(Position = 0)][string[]]$Name,
        [System.Management.Automation.CommandTypes]$CommandType
    )
    if ($Name.Count -eq 1 -and $Name[0] -ieq 'mysql.exe') {
        return [pscustomobject]@{ Source = $env:QA_FAKE_MYSQL }
    }
    $parameters = @{}
    foreach ($key in $PSBoundParameters.Keys) { $parameters[$key] = $PSBoundParameters[$key] }
    Microsoft.PowerShell.Core\Get-Command @parameters
}

$mockGetContent = {
    [CmdletBinding()]
    param(
        [Parameter(Position = 0)][string[]]$Path,
        [string[]]$LiteralPath,
        [switch]$Raw,
        [int]$Tail
    )
    $requestedPath = if (@($LiteralPath).Count -gt 0) { $LiteralPath[0] } elseif (@($Path).Count -gt 0) { $Path[0] } else { '' }
    if ($requestedPath -ceq $env:QA_ENVFILE) {
        return @(
            'BINGO_TEST_MYSQL_URL=jdbc:mysql://127.0.0.1:3306/bingo_qa_test?createDatabaseIfNotExist=false&serverTimezone=UTC',
            'BINGO_TEST_MYSQL_USERNAME=bingo_qa_test_runner',
            "BINGO_TEST_MYSQL_PASSWORD=$env:QA_SYNTHETIC_APP_PASSWORD"
        )
    }
    $parameters = @{}
    if (@($Path).Count -gt 0) { $parameters.Path = $Path }
    if (@($LiteralPath).Count -gt 0) { $parameters.LiteralPath = $LiteralPath }
    if ($PSBoundParameters.ContainsKey('Raw')) { $parameters.Raw = $Raw }
    if ($PSBoundParameters.ContainsKey('Tail')) { $parameters.Tail = $Tail }
    Microsoft.PowerShell.Management\Get-Content @parameters
}.GetNewClosure()

function Get-NetTCPConnection {
    [CmdletBinding()]
    param([int]$LocalPort, [string]$State)
    [pscustomobject]@{ LocalAddress = '127.0.0.1'; LocalPort = 3306; OwningProcess = 711 }
}

function Get-CimInstance {
    [CmdletBinding()]
    param([Parameter(Position = 0)][string]$ClassName, [string]$Filter)
    if ($ClassName -eq 'Win32_Service') {
        return [pscustomobject]@{
            Name = 'MySQL80'
            State = 'Running'
            ProcessId = 711
            PathName = '"C:\synthetic\mysqld.exe" --defaults-file="' + $env:QA_MYSQL_CONFIG + '"'
        }
    }
    if ($ClassName -eq 'Win32_Process' -and $Filter -like 'ProcessId=711') {
        return [pscustomobject]@{ Name = 'mysqld.exe'; ParentProcessId = 0 }
    }
    if ($ClassName -eq 'Win32_Process') {
        return [pscustomobject]@{ Name = 'mysqld.exe'; ParentProcessId = 711 }
    }
    throw "Unexpected mocked CIM query: $ClassName"
}

function Get-Date {
    [CmdletBinding()]
    param([string]$Format)
    if ($Format -eq 'yyyyMMdd_HHmmss') { return "20991231_$env:QA_TEST_RUN_TOKEN" }
    Microsoft.PowerShell.Utility\Get-Date @PSBoundParameters
}

function Read-Host {
    [CmdletBinding()]
    param([string]$Prompt, [switch]$AsSecureString)
    [void]$mockState.ReadHostPrompts.Add($Prompt)
    if (-not $AsSecureString) { return 'root' }
    $value = if ($Prompt -like '*existing Functional*') {
        $env:QA_SYNTHETIC_EXISTING_PASSWORD
    } elseif ($Prompt -like '*existing Maven*') {
        $env:QA_SYNTHETIC_EXISTING_PASSWORD
    } else {
        $env:QA_SYNTHETIC_ADMIN_PASSWORD
    }
    ConvertTo-SecureString -String $value -AsPlainText -Force
}

function mvn {
    [CmdletBinding()]
    param([Parameter(ValueFromRemainingArguments = $true)][string[]]$MavenArguments)
    $buildArgument = @($MavenArguments | Where-Object { $_ -like '-Dbingo.build.directory=*' })
    if ($buildArgument.Count -ne 1) { throw 'Mock Maven did not receive exactly one isolated build directory.' }
    $buildDirectory = $buildArgument[0].Substring('-Dbingo.build.directory='.Length)
    New-Item -ItemType Directory -Path $buildDirectory -Force | Out-Null
    $null = Copy-Item -LiteralPath $env:QA_FAKE_MIGRATION_JAR `
        -Destination (Join-Path $buildDirectory 'bingo-backend-qa-probe.jar')
    $global:LASTEXITCODE = 0
}

function Get-ExpectedFlywayRows {
    $versions = [System.Collections.Generic.List[string]]::new()
    foreach ($location in @('common', 'test', 'history-release')) {
        $directory = Join-Path $env:QA_REPO_ROOT "bingo-backend\src\main\resources\db\migration\$location"
        foreach ($file in Get-ChildItem -LiteralPath $directory -File -Recurse -Filter '*.sql') {
            if ($file.Name -match '^V(?<version>\d+(?:[._]\d+)*)__.+\.sql$') {
                $versions.Add($matches.version.Replace('_', '.'))
            }
        }
    }
    $versions.Sort([System.Comparison[string]] {
        param($left, $right)
        Compare-LocalQaFlywayVersions -Left $left -Right $right
    })
    $rows = [System.Collections.Generic.List[string]]::new()
    for ($index = 0; $index -lt $versions.Count; $index++) {
        $rows.Add("$($versions[$index])`t1`t$($index + 100)`t$($index + 1)`tSQL")
    }
    return $rows.ToArray()
}

$mockState.FlywayRows = @(Get-ExpectedFlywayRows)
$mockQueryInvoker = {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][string]$ExecutablePath,
        [Parameter(Mandatory)][string]$Username,
        [Parameter(Mandatory)][string]$Database,
        [Parameter(Mandatory)][string]$Sql,
        [Parameter(Mandatory)][securestring]$Password
    )
    if ($ExecutablePath -cne $env:QA_FAKE_MYSQL -or (Test-Path -LiteralPath $ExecutablePath)) {
        throw 'The clean-process test refused an unexpected or executable MySQL client.'
    }
    $output = @()
    $kind = 'unclassified'

    if ($env:QA_SCENARIO -in @('bootstrap', 'resume-empty', 'resume-objects')) {
        if ($Sql -like 'SELECT @@port,*') {
            $kind = 'bootstrap-admin-identity'
            $output = @("3306`tqa-local-host`troot@localhost`tutf8mb4`tutf8mb4_0900_ai_ci`t0`t0")
        } elseif ($Sql -eq 'SHOW GRANTS FOR CURRENT_USER()' -and $Username -eq 'root') {
            $kind = 'bootstrap-admin-grants'
            $output = @("GRANT CREATE ON *.* TO 'root'@'localhost'")
        } elseif ($Sql -match '(?s)SELECT schema_name,default_character_set_name,default_collation_name') {
            $kind = if ($mockState.SchemaCreated) { 'bootstrap-schema-after' } else { 'bootstrap-schema-before' }
            $output = @("bingo_qa_maven_test`tutf8mb4`tutf8mb4_0900_ai_ci", "bingo_dev_local`tutf8mb4`tutf8mb4_0900_ai_ci")
            if ($mockState.SchemaCreated) {
                $output += "bingo_qa_test`tutf8mb4`tutf8mb4_0900_ai_ci"
            }
        } elseif ($Sql -match 'information_schema\.tables') {
            $kind = 'bootstrap-object-inventory'
            $output = if ($env:QA_SCENARIO -eq 'resume-objects') {
                @("1`t0`t0`t0")
            } else {
                @("0`t0`t0`t0")
            }
        } elseif ($Sql -like 'SELECT User,Host,account_locked FROM mysql.user*') {
            $kind = 'bootstrap-application-account'
            $output = @("bingo_qa_test_runner`t127.0.0.1`tN")
        } elseif ($Sql -eq "SHOW GRANTS FOR 'bingo_qa_test_runner'@'127.0.0.1'") {
            $kind = 'bootstrap-application-grants'
            $output = @(
                'GRANT USAGE ON *.* TO `bingo_qa_test_runner`@`127.0.0.1`',
                "GRANT ALL PRIVILEGES ON ``bingo\_qa\_test``.* TO 'bingo_qa_test_runner'@'127.0.0.1'"
            )
        } elseif ($Sql -like 'CREATE DATABASE *') {
            if ($env:QA_SCENARIO -ne 'bootstrap') {
                throw 'Empty-schema resume unexpectedly attempted CREATE DATABASE.'
            }
            $kind = 'bootstrap-create-database'
            $mockState.SchemaCreated = $true
        } elseif ($Sql -eq 'SELECT DATABASE(),CURRENT_USER(),@@hostname,@@port,CURRENT_ROLE()') {
            $kind = 'bootstrap-application-runtime-identity'
            $output = @("bingo_qa_test`tbingo_qa_test_runner@127.0.0.1`tqa-local-host`t3306`tNONE")
        } elseif ($Sql -match 'SELECT COALESCE\(version') {
            $kind = 'bootstrap-flyway-history'
            $output = @($mockState.FlywayRows)
        } elseif ($Sql -eq 'SHOW GRANTS FOR CURRENT_USER()' -and $Username -eq 'bingo_qa_test_runner') {
            $kind = 'bootstrap-application-runtime-grants'
            $output = @(
                "GRANT USAGE ON *.* TO 'bingo_qa_test_runner'@'127.0.0.1'",
                "GRANT ALL PRIVILEGES ON ``bingo\_qa\_test``.* TO 'bingo_qa_test_runner'@'127.0.0.1'"
            )
        }
    } else {
        if ($Sql -eq 'SELECT @@hostname,@@port,CURRENT_USER()') {
            $kind = 'account-admin-identity'
            $output = @("qa-local-host`t3306`troot@localhost")
        } elseif ($Sql -like 'SELECT schema_name FROM information_schema.schemata*') {
            $kind = 'account-schema-inventory'
            $output = @('bingo_qa_maven_test', 'bingo_qa_test')
        } elseif ($Sql -like 'SELECT User,Host,account_locked FROM mysql.user*') {
            $kind = 'account-inventory'
            if ($env:QA_SCENARIO -eq 'account-existing') {
                $output = @(
                    "bingo_qa_functional_ro`t127.0.0.1`tN",
                    "bingo_qa_maven_ro`t127.0.0.1`tN"
                )
                    $mockState.Accounts['bingo_qa_functional_ro'] = $true
                    $mockState.Accounts['bingo_qa_maven_ro'] = $true
                    $mockState.Grants['bingo_qa_functional_ro'] = @(
                        "GRANT USAGE ON *.* TO 'bingo_qa_functional_ro'@'127.0.0.1'",
                        "GRANT SELECT ON ``bingo\_qa\_test``.* TO 'bingo_qa_functional_ro'@'127.0.0.1'"
                    )
                    $mockState.Grants['bingo_qa_maven_ro'] = @(
                        "GRANT USAGE ON *.* TO 'bingo_qa_maven_ro'@'127.0.0.1'",
                        "GRANT SELECT ON ``bingo\_qa\_maven\_test``.* TO 'bingo_qa_maven_ro'@'127.0.0.1'"
                    )
            }
        } elseif ($Sql -like 'CREATE USER *IDENTIFIED BY RANDOM PASSWORD*') {
            $kind = 'account-create'
            $match = [regex]::Match($Sql, "CREATE USER '([^']+)'@'127\.0\.0\.1'")
            if (-not $match.Success) { throw 'Mock received an unexpected CREATE USER statement.' }
            $username = $match.Groups[1].Value
            $mockState.Accounts[$username] = $true
            $output = @("$username`t127.0.0.1`t$($env:QA_SYNTHETIC_GENERATED_PASSWORD)`t1")
        } elseif ($Sql -like 'GRANT SELECT ON *') {
            $kind = 'account-grant'
            $match = [regex]::Match($Sql, "TO '([^']+)'@'127\.0\.0\.1'")
            if (-not $match.Success) { throw 'Mock received an unexpected GRANT statement.' }
            $username = $match.Groups[1].Value
            $schema = if ($username -eq 'bingo_qa_functional_ro') { 'bingo_qa_test' } else { 'bingo_qa_maven_test' }
            $grantSchema = ConvertTo-AndroidTestGrantSchemaIdentifier -Schema $schema
            $mockState.Grants[$username] = @(
                "GRANT USAGE ON *.* TO '$username'@'127.0.0.1'",
                "GRANT SELECT ON $grantSchema.* TO '$username'@'127.0.0.1'"
            )
        } elseif ($Sql -like 'SHOW GRANTS FOR *') {
            $kind = 'account-show-grants'
            if ($Sql -eq 'SHOW GRANTS FOR CURRENT_USER()') {
                $output = @($mockState.Grants[$Username])
            } else {
                $match = [regex]::Match($Sql, "SHOW GRANTS FOR '([^']+)'@'127\.0\.0\.1'")
                if (-not $match.Success) { throw 'Mock received an unexpected SHOW GRANTS statement.' }
                $output = @($mockState.Grants[$match.Groups[1].Value])
            }
        } elseif ($Sql -eq 'SELECT DATABASE(),CURRENT_USER(),@@hostname,@@port,CURRENT_ROLE()') {
            $kind = 'account-runtime-identity'
            $output = @("$Database`t$Username@127.0.0.1`tqa-local-host`t3306`tNONE")
        } elseif ($Sql -eq 'SELECT COUNT(*) FROM flyway_schema_history') {
            $kind = 'account-flyway-history'
            $output = @('7')
        }
    }

    if ($kind -eq 'unclassified') {
        throw "The clean-process MySQL mock received an unexpected query category for $Database."
    }
    [void]$mockState.Calls.Add($kind)
    return [pscustomobject]@{
        ExitCode = 0
        Output = [string[]]$output
        Diagnostic = ''
        ErrorCode = ''
        SqlState = ''
    }
}.GetNewClosure()

function Import-Module {
    [CmdletBinding()]
    param(
        [Parameter(Position = 0, Mandatory)][object[]]$Name,
        [switch]$Force,
        [switch]$Global,
        [switch]$PassThru,
        [string]$Scope,
        [switch]$NoClobber,
        [switch]$DisableNameChecking,
        [switch]$NoAssembly,
        [string]$Prefix
    )
    $requestedPassThru = [bool]$PassThru
    $parameters = @{}
    foreach ($key in $PSBoundParameters.Keys) {
        if ($key -ne 'PassThru') { $parameters[$key] = $PSBoundParameters[$key] }
    }
    $parameters.PassThru = $true
    $modules = @(Microsoft.PowerShell.Core\Import-Module @parameters)
    foreach ($module in $modules) {
        if ([System.IO.Path]::GetFileName($module.Path) -ceq 'LocalQaMySqlClient.psm1') {
            Set-Item -Path Function:\script:Invoke-LocalQaMySqlQuery `
                -Value $mockQueryInvoker -Force
            if ($env:QA_SCENARIO -in @('bootstrap', 'resume-empty', 'resume-objects')) {
                Set-Item -Path Function:\script:Get-Content -Value $mockGetContent -Force
            }
        }
    }
    if ($requestedPassThru) { return $modules }
}

function Assert-Child {
    param([bool]$Condition, [string]$Message)
    if (-not $Condition) { throw $Message }
}

try {
    switch ($env:QA_SCENARIO) {
        'bootstrap' {
            $entryPoint = Join-Path $env:QA_REPO_ROOT 'scripts\qa\Initialize-AndroidTestQaDatabase.ps1'
            & $entryPoint
            $required = @(
                'bootstrap-admin-identity',
                'bootstrap-admin-grants',
                'bootstrap-schema-before',
                'bootstrap-application-account',
                'bootstrap-application-grants',
                'bootstrap-create-database',
                'bootstrap-schema-after',
                'bootstrap-application-runtime-identity',
                'bootstrap-application-runtime-grants',
                'bootstrap-flyway-history'
            )
            foreach ($kind in $required) {
                Assert-Child ($mockState.Calls -contains $kind) "Bootstrap production callback did not reach its mocked dependency: $kind"
            }
            $stdoutPath = Join-Path $env:QA_RUN_DIRECTORY 'backend\database-bootstrap\flyway-startup.stdout.log'
            $stdout = Microsoft.PowerShell.Management\Get-Content -LiteralPath $stdoutPath -Raw
            Assert-Child ($stdout -match 'QA_MIGRATION_STDOUT') 'Migration stdout was not collected.'
            Assert-Child ($stdout -match '\[REDACTED\]') 'Migration output did not redact the synthetic application password.'
            Assert-Child (-not $stdout.Contains($env:QA_SYNTHETIC_APP_PASSWORD)) 'A synthetic password was written to the migration log.'
            Assert-Child ($mockState.SchemaCreated) 'The mocked database creation callback was not executed.'
            Write-Output 'PASS bootstrap clean-process production entry point'
        }
        'resume-empty' {
            $entryPoint = Join-Path $env:QA_REPO_ROOT 'scripts\qa\Initialize-AndroidTestQaDatabase.ps1'
            & $entryPoint -ResumeEmptySchema
            foreach ($kind in @(
                'bootstrap-admin-identity',
                'bootstrap-schema-after',
                'bootstrap-object-inventory',
                'bootstrap-application-account',
                'bootstrap-application-grants',
                'bootstrap-application-runtime-identity',
                'bootstrap-application-runtime-grants',
                'bootstrap-flyway-history'
            )) {
                Assert-Child ($mockState.Calls -contains $kind) "Resume production callback did not reach its mocked dependency: $kind"
            }
            Assert-Child (-not ($mockState.Calls -contains 'bootstrap-admin-grants')) 'Resume unnecessarily required global CREATE privilege.'
            Assert-Child (-not ($mockState.Calls -contains 'bootstrap-create-database')) 'Resume attempted to create the existing schema.'
            $stdoutPath = Join-Path $env:QA_RUN_DIRECTORY 'backend\database-bootstrap\flyway-startup.stdout.log'
            $stdout = Microsoft.PowerShell.Management\Get-Content -LiteralPath $stdoutPath -Raw
            Assert-Child ($stdout -match 'QA_MIGRATION_STDOUT') 'Resume migration stdout was not collected.'
            Assert-Child ($stdout -match '\[REDACTED\]') 'Resume migration output did not redact the synthetic application password.'
            Assert-Child (-not $stdout.Contains($env:QA_SYNTHETIC_APP_PASSWORD)) 'Resume migration log exposed a synthetic password.'
            Assert-Child ($mockState.SchemaCreated) 'The resume mock did not begin with the existing schema.'
            Write-Output 'PASS empty-schema resume clean-process production entry point'
        }
        'resume-objects' {
            $entryPoint = Join-Path $env:QA_REPO_ROOT 'scripts\qa\Initialize-AndroidTestQaDatabase.ps1'
            $resumeError = ''
            try { & $entryPoint -ResumeEmptySchema } catch { $resumeError = $_.Exception.Message }
            Assert-Child ($resumeError -match 'unexpected tables/views, routines, triggers, or events') 'Resume did not refuse a schema with unexpected objects.'
            Assert-Child ($mockState.Calls -contains 'bootstrap-object-inventory') 'Resume did not inspect schema objects before refusal.'
            Assert-Child (-not ($mockState.Calls -contains 'bootstrap-create-database')) 'Refused resume attempted to create a schema.'
            Assert-Child (-not ($mockState.Calls -contains 'bootstrap-application-runtime-identity')) 'Refused resume reached application migration validation.'
            Assert-Child (-not (Test-Path -LiteralPath (Join-Path $env:QA_RUN_DIRECTORY 'backend\database-bootstrap\flyway-startup.stdout.log'))) 'Refused resume started Flyway.'
            Write-Output 'PASS unexpected-object resume refusal clean-process production entry point'
        }
        'account-create' {
            $entryPoint = Join-Path $env:QA_REPO_ROOT 'scripts\qa\Initialize-LocalQaReadOnlyAccounts.ps1'
            & $entryPoint
            Assert-Child ($mockState.Calls -contains 'account-admin-identity') 'Account initializer did not invoke its captured MySQL query callback.'
            Assert-Child ($mockState.Calls -contains 'account-create') 'Account initializer did not reach generated-password account creation.'
            Assert-Child ($mockState.Calls -contains 'account-grant') 'Account initializer did not reach its grant callback.'
            Assert-Child ($mockState.Calls -contains 'account-runtime-identity') 'Account initializer did not reach its authenticated verification callback.'
            Assert-Child ($mockState.Calls -contains 'account-flyway-history') 'Account initializer did not verify Flyway history through the mock.'
            Assert-Child ($mockState.ReadHostPrompts.Count -eq 2) 'The account creation path prompted unexpectedly for existing-account credentials.'
            Assert-Child ($env:BINGO_QA_READONLY_MYSQL_PASSWORD -ceq $env:QA_SYNTHETIC_GENERATED_PASSWORD) 'Functional credential was not loaded into the child process.'
            Assert-Child ($env:BINGO_QA_MAVEN_READONLY_MYSQL_PASSWORD -ceq $env:QA_SYNTHETIC_GENERATED_PASSWORD) 'Maven credential was not loaded into the child process.'
            Assert-Child (-not [string]::Join("`n", $mockState.Calls).Contains($env:QA_SYNTHETIC_GENERATED_PASSWORD)) 'Generated credentials leaked into query diagnostics.'
            Write-Output 'PASS account creation clean-process production entry point'
        }
        'account-existing' {
            $entryPoint = Join-Path $env:QA_REPO_ROOT 'scripts\qa\Initialize-LocalQaReadOnlyAccounts.ps1'
            & $entryPoint
            Assert-Child ($mockState.Calls -contains 'account-admin-identity') 'Existing-account path did not invoke its captured MySQL query callback.'
            Assert-Child ($mockState.Calls -contains 'account-runtime-identity') 'Existing-account path did not invoke its authenticated verification callback.'
            Assert-Child (-not ($mockState.Calls -contains 'account-create')) 'Existing verifier accounts were unexpectedly recreated.'
            Assert-Child ($mockState.ReadHostPrompts.Count -eq 2) 'Existing-account credential getter unexpectedly prompted or failed to use the DPAPI store.'
            Assert-Child ($env:BINGO_QA_READONLY_MYSQL_PASSWORD -ceq $env:QA_SYNTHETIC_GENERATED_PASSWORD) 'Functional protected credential was not reused in the child process.'
            Assert-Child ($env:BINGO_QA_MAVEN_READONLY_MYSQL_PASSWORD -ceq $env:QA_SYNTHETIC_GENERATED_PASSWORD) 'Maven protected credential was not reused in the child process.'
            Write-Output 'PASS existing-account clean-process production entry point'
        }
        default { throw 'Unknown integration scenario.' }
    }
} catch {
    $message = $_.Exception.Message
    foreach ($secret in @(
        $env:QA_SYNTHETIC_ADMIN_PASSWORD,
        $env:QA_SYNTHETIC_APP_PASSWORD,
        $env:QA_SYNTHETIC_GENERATED_PASSWORD,
        $env:QA_SYNTHETIC_EXISTING_PASSWORD
    )) {
        if (-not [string]::IsNullOrEmpty($secret)) { $message = $message.Replace($secret, '[REDACTED]') }
    }
    [Console]::Error.WriteLine($message)
    exit 1
}

if ($env:QA_SCENARIO -in @('bootstrap', 'resume-empty', 'resume-objects')) {
    $runDirectory = $env:QA_RUN_DIRECTORY
    if (Test-Path -LiteralPath $runDirectory -PathType Container) {
        Remove-Item -LiteralPath $runDirectory -Recurse -Force
    }
}
'@

function Invoke-CleanPowerShellChild {
    param(
        [Parameter(Mandatory)][string]$Scenario,
        [Parameter(Mandatory)][string]$LogDirectory,
        [Parameter(Mandatory)][string]$RunDirectory,
        [Parameter(Mandatory)][string]$UserProfilePath
    )

    $environment = @{
        QA_REPO_ROOT = $repoRoot
        QA_TEST_ROOT = $testRoot
        QA_TEST_RUN_TOKEN = $runToken
        QA_SCENARIO = $Scenario
        QA_ENVFILE = Join-Path $repoRoot 'bingo-backend\.env.test'
        QA_FAKE_MYSQL = Join-Path $testRoot 'mysql-must-not-run.exe'
        QA_FAKE_MIGRATION_JAR = $migrationJar
        QA_RUN_DIRECTORY = $RunDirectory
        QA_MYSQL_CONFIG = Join-Path $testRoot 'my.ini'
        QA_SYNTHETIC_ADMIN_PASSWORD = 'QA-Admin!$x:;''[]"'
        QA_SYNTHETIC_APP_PASSWORD = 'QA-App!$x:;''[]"'
        QA_SYNTHETIC_GENERATED_PASSWORD = 'QA-Generated!$x:;''[]"'
        QA_SYNTHETIC_EXISTING_PASSWORD = 'QA-Existing!$x:;''[]"'
        USERPROFILE = $UserProfilePath
        LOCALAPPDATA = Join-Path $UserProfilePath 'AppData\Local'
        TEMP = Join-Path $testRoot 'temp'
    }
    $saved = @{}
    foreach ($name in $environment.Keys) {
        $saved[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
        [Environment]::SetEnvironmentVariable($name, [string]$environment[$name], 'Process')
    }
    try {
        $process = Start-Process -FilePath $pwsh.Source `
            -ArgumentList @('-NoLogo', '-NoProfile', '-NonInteractive', '-File', "`"$childScript`"") `
            -Wait -PassThru -WindowStyle Hidden `
            -RedirectStandardOutput (Join-Path $LogDirectory "$Scenario.stdout.txt") `
            -RedirectStandardError (Join-Path $LogDirectory "$Scenario.stderr.txt")
        $stdoutPath = Join-Path $LogDirectory "$Scenario.stdout.txt"
        $stderrPath = Join-Path $LogDirectory "$Scenario.stderr.txt"
        $stdout = if (Test-Path -LiteralPath $stdoutPath) { [string](Microsoft.PowerShell.Management\Get-Content -LiteralPath $stdoutPath -Raw) } else { '' }
        $stderr = if (Test-Path -LiteralPath $stderrPath) { [string](Microsoft.PowerShell.Management\Get-Content -LiteralPath $stderrPath -Raw) } else { '' }
        if ($null -eq $stdout) { $stdout = '' }
        if ($null -eq $stderr) { $stderr = '' }
        foreach ($secret in @(
            $environment.QA_SYNTHETIC_ADMIN_PASSWORD,
            $environment.QA_SYNTHETIC_APP_PASSWORD,
            $environment.QA_SYNTHETIC_GENERATED_PASSWORD,
            $environment.QA_SYNTHETIC_EXISTING_PASSWORD
        )) {
            $stdout = $stdout.Replace($secret, '[REDACTED]')
            $stderr = $stderr.Replace($secret, '[REDACTED]')
        }
        if ($process.ExitCode -ne 0) {
            $output = (@($stdout, $stderr) -join "`n")
            throw "Clean PowerShell entry-point scenario $Scenario failed with exit code $($process.ExitCode):`n$output"
        }
        Write-Host $stdout
    } catch {
        [Console]::Error.WriteLine($_.ScriptStackTrace)
        throw
    } finally {
        foreach ($name in $environment.Keys) {
            [Environment]::SetEnvironmentVariable($name, $saved[$name], 'Process')
        }
    }
}

$successCount = 0
try {
    New-Item -ItemType Directory -Path $testRoot, $migrationClasses, (Join-Path $testRoot 'temp'),
        (Join-Path $testRoot 'logs'), (Join-Path $testRoot 'profile\AppData\Local') -Force | Out-Null
    $credentialDirectory = Join-Path $testRoot 'profile\AppData\Local\BingoPlatform\QA'
    New-Item -ItemType Directory -Path $credentialDirectory -Force | Out-Null
    $currentSid = [System.Security.Principal.WindowsIdentity]::GetCurrent().User
    $credentialAcl = [System.Security.AccessControl.DirectorySecurity]::new()
    $credentialAcl.SetOwner($currentSid)
    $credentialAcl.SetAccessRuleProtection($true, $false)
    $inheritance = [System.Security.AccessControl.InheritanceFlags]::ContainerInherit `
        -bor [System.Security.AccessControl.InheritanceFlags]::ObjectInherit
    foreach ($trustedSid in @(
        $currentSid,
        [System.Security.Principal.SecurityIdentifier]::new('S-1-5-18'),
        [System.Security.Principal.SecurityIdentifier]::new('S-1-5-32-544')
    )) {
        $rule = [System.Security.AccessControl.FileSystemAccessRule]::new(
            $trustedSid,
            [System.Security.AccessControl.FileSystemRights]::FullControl,
            $inheritance,
            [System.Security.AccessControl.PropagationFlags]::None,
            [System.Security.AccessControl.AccessControlType]::Allow
        )
        $credentialAcl.AddAccessRule($rule)
    }
    Set-Acl -LiteralPath $credentialDirectory -AclObject $credentialAcl
    Set-Content -LiteralPath (Join-Path $testRoot 'my.ini') -Value '[mysqld]' -Encoding ASCII
    Set-Content -LiteralPath $migrationSource -Encoding ASCII -Value @'
public final class QaMigrationProbe {
    public static void main(String[] args) throws Exception {
        System.out.println("QA_MIGRATION_PID=" + ProcessHandle.current().pid());
        System.out.println("QA_MIGRATION_SECRET=" + System.getenv("BINGO_TEST_MYSQL_PASSWORD"));
        for (String arg : args) {
            System.out.println("QA_MIGRATION_ARG=" + arg);
        }
        System.out.flush();
        System.err.println("QA_MIGRATION_STDERR");
        System.err.flush();
        String mode = System.getenv("QA_MIGRATION_MODE");
        if ("failure".equals(mode)) {
            System.err.println("QA_MIGRATION_FAILURE");
            System.exit(7);
        }
        if ("timeout".equals(mode)) {
            System.out.println("QA_MIGRATION_TIMEOUT_MARKER");
            System.out.flush();
            Thread.sleep(30000);
            return;
        }
        System.out.println("QA_MIGRATION_STDOUT");
        System.out.println("Started QaMigrationProbe in 0.01 seconds");
        System.out.flush();
        Thread.sleep(30000);
    }
}
'@
    & $javac.Source -d $migrationClasses $migrationSource
    if ($LASTEXITCODE -ne 0) { throw "Harmless migration probe compilation failed with exit code $LASTEXITCODE." }
    & $jar.Source --create --file $migrationJar --main-class QaMigrationProbe -C $migrationClasses .
    if ($LASTEXITCODE -ne 0) { throw "Harmless migration probe packaging failed with exit code $LASTEXITCODE." }
    Set-Content -LiteralPath $childScript -Value $childSource -Encoding UTF8

    $profile = Join-Path $testRoot 'profile'
    foreach ($scenario in $scenarios) {
        Invoke-CleanPowerShellChild -Scenario $scenario -LogDirectory (Join-Path $testRoot 'logs') `
            -RunDirectory $runDirectory -UserProfilePath $profile
        $successCount++
    }

    $modulePath = Join-Path $repoRoot 'scripts\qa\LocalAndroidTestDatabaseBootstrap.psm1'
    Import-Module $modulePath -Force
    $migrationOutput = Join-Path $testRoot 'migration-success'
    New-Item -ItemType Directory -Path $migrationOutput -Force | Out-Null
    $migrationPassword = ConvertTo-SecureString -String 'QA-ProcessSecret!$;''[]"' -AsPlainText -Force
    try {
        $env:QA_MIGRATION_MODE = 'success'
        try {
            $success = Start-AndroidTestMigrationValidation -JavaExecutable (Join-Path (Split-Path -Parent $javac.Source) 'java.exe') `
                -JarPath $migrationJar -TestResourcesUri ([Uri]::new(($repoRoot.TrimEnd('\') + '\')).AbsoluteUri) `
                -JdbcUrl 'jdbc:mysql://127.0.0.1:3306/bingo_qa_test' -DatabaseUsername 'synthetic' `
                -DatabasePassword $migrationPassword -OutputDirectory $migrationOutput -TimeoutSeconds 10
        } catch {
            $diagnostic = Microsoft.PowerShell.Management\Get-Content `
                -LiteralPath (Join-Path $migrationOutput 'flyway-startup-failure-sanitized.txt') -Raw
            throw "$($_.Exception.Message) Sanitized startup output: $diagnostic"
        }
        if (-not $success.StartupVerified -or -not $success.JpaValidationVerified -or
            -not $success.ProcessStoppedByBootstrap) {
            throw 'Migration helper did not verify startup and clean up the harmless process.'
        }
        $successStdout = Microsoft.PowerShell.Management\Get-Content `
            -LiteralPath (Join-Path $migrationOutput 'flyway-startup.stdout.log') -Raw
        $successStderr = Microsoft.PowerShell.Management\Get-Content `
            -LiteralPath (Join-Path $migrationOutput 'flyway-startup.stderr.log') -Raw
        if ($successStdout -notmatch 'QA_MIGRATION_STDOUT' -or
            $successStderr -notmatch 'QA_MIGRATION_STDERR' -or
            $successStdout.Contains('QA-ProcessSecret') -or
            $successStderr.Contains('QA-ProcessSecret')) {
            throw 'Migration helper did not safely collect and redact both output streams.'
        }
        foreach ($requiredArgument in @(
            '--spring.profiles.active=qa',
            '--app.qa.lane=local-functional',
            '--spring.datasource.url=jdbc:mysql://127.0.0.1:3306/bingo_qa_test',
            '--spring.datasource.username=synthetic',
            '--spring.flyway.schemas=bingo_qa_test',
            '--spring.flyway.default-schema=bingo_qa_test',
            '--spring.flyway.create-schemas=false',
            '--spring.flyway.clean-disabled=true',
            '--spring.flyway.validate-on-migrate=true',
            '--spring.jpa.hibernate.ddl-auto=validate'
        )) {
            if (-not $successStdout.Contains("QA_MIGRATION_ARG=$requiredArgument")) {
                throw "Migration helper did not explicitly pin a required android-test datasource/Flyway setting: $requiredArgument"
            }
        }
        $successCount++

        $timeoutOutput = Join-Path $testRoot 'migration-timeout'
        New-Item -ItemType Directory -Path $timeoutOutput -Force | Out-Null
        $env:QA_MIGRATION_MODE = 'timeout'
        $timeoutMessage = ''
        try {
            $null = Start-AndroidTestMigrationValidation -JavaExecutable (Join-Path (Split-Path -Parent $javac.Source) 'java.exe') `
                -JarPath $migrationJar -TestResourcesUri ([Uri]::new(($repoRoot.TrimEnd('\') + '\')).AbsoluteUri) `
                -JdbcUrl 'jdbc:mysql://127.0.0.1:3306/bingo_qa_test' -DatabaseUsername 'synthetic' `
                -DatabasePassword $migrationPassword -OutputDirectory $timeoutOutput -TimeoutSeconds 2
        } catch {
            $timeoutMessage = $_.Exception.Message
        }
        $timeoutStdout = Microsoft.PowerShell.Management\Get-Content `
            -LiteralPath (Join-Path $timeoutOutput 'flyway-startup.stdout.log') -Raw
        if ($timeoutMessage -notmatch 'Timed out' -or
            $timeoutStdout -notmatch 'QA_MIGRATION_TIMEOUT_MARKER') {
            throw 'Migration timeout did not preserve captured output or report the timeout.'
        }
        $timeoutPidMatch = [regex]::Match($timeoutStdout, 'QA_MIGRATION_PID=(\d+)')
        if (-not $timeoutPidMatch.Success) { throw 'Migration timeout output did not include the harmless probe PID.' }
        try {
            $null = Get-Process -Id ([int]$timeoutPidMatch.Groups[1].Value) -ErrorAction Stop
            throw 'The migration process remained alive after timeout cleanup.'
        } catch {
            if ($_.Exception.Message -eq 'The migration process remained alive after timeout cleanup.') { throw }
        }
        $timeoutDiagnostics = Microsoft.PowerShell.Management\Get-Content `
            -LiteralPath (Join-Path $timeoutOutput 'flyway-startup-failure-sanitized.txt') -Raw
        if ($timeoutDiagnostics.Contains('QA-ProcessSecret')) {
            throw 'Migration timeout diagnostics exposed the synthetic password.'
        }
        $successCount++

        $failureOutput = Join-Path $testRoot 'migration-failure'
        New-Item -ItemType Directory -Path $failureOutput -Force | Out-Null
        $env:QA_MIGRATION_MODE = 'failure'
        $failureMessage = ''
        try {
            $null = Start-AndroidTestMigrationValidation -JavaExecutable (Join-Path (Split-Path -Parent $javac.Source) 'java.exe') `
                -JarPath $migrationJar -TestResourcesUri ([Uri]::new(($repoRoot.TrimEnd('\') + '\')).AbsoluteUri) `
                -JdbcUrl 'jdbc:mysql://127.0.0.1:3306/bingo_qa_test' -DatabaseUsername 'synthetic' `
                -DatabasePassword $migrationPassword -OutputDirectory $failureOutput -TimeoutSeconds 10
        } catch {
            $failureMessage = $_.Exception.Message
        }
        $failureStderr = Microsoft.PowerShell.Management\Get-Content `
            -LiteralPath (Join-Path $failureOutput 'flyway-startup.stderr.log') -Raw
        if ($failureMessage -notmatch 'code 7' -or
            $failureStderr -notmatch 'QA_MIGRATION_FAILURE') {
            throw "Migration nonzero exit did not preserve stderr or report the exit code. Message: $failureMessage; stderr: $failureStderr"
        }
        $successCount++

        $startupFailureOutput = Join-Path $testRoot 'migration-start-failure'
        New-Item -ItemType Directory -Path $startupFailureOutput -Force | Out-Null
        $startupMessage = ''
        try {
            $null = Start-AndroidTestMigrationValidation -JavaExecutable (Join-Path $testRoot 'missing-java.exe') `
                -JarPath $migrationJar -TestResourcesUri ([Uri]::new(($repoRoot.TrimEnd('\') + '\')).AbsoluteUri) `
                -JdbcUrl 'jdbc:mysql://127.0.0.1:3306/bingo_qa_test' -DatabaseUsername 'synthetic' `
                -DatabasePassword $migrationPassword -OutputDirectory $startupFailureOutput -TimeoutSeconds 2
        } catch {
            $startupMessage = $_.Exception.Message
        }
        if ([string]::IsNullOrWhiteSpace($startupMessage)) {
            throw 'Migration process startup failure was not surfaced.'
        }
        $successCount++
    } finally {
        $env:QA_MIGRATION_MODE = $null
        $migrationPassword.Dispose()
    }

    Write-Host "PASS: $successCount clean-process entry-point and migration-process checks."
} finally {
    if (Test-Path -LiteralPath $runDirectory -PathType Container) {
        Remove-Item -LiteralPath $runDirectory -Recurse -Force
    }
    if (Test-Path -LiteralPath $testRoot -PathType Container) {
        Remove-Item -LiteralPath $testRoot -Recurse -Force
    }
}
