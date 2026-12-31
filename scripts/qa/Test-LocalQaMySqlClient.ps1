$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$modulePath = Join-Path $PSScriptRoot 'LocalQaMySqlClient.psm1'
Import-Module $modulePath -Force
$policyModulePath = Join-Path $PSScriptRoot 'AndroidTestBackendPolicy.psm1'
Import-Module $policyModulePath -Force
$module = Get-Module LocalQaMySqlClient
$testRoot = Join-Path $env:TEMP "BingoQA-MySqlClientTest-$([Guid]::NewGuid().ToString('N'))"
$null = New-Item -ItemType Directory -Path $testRoot
$probePath = Join-Path $testRoot 'mysql-process-probe.ps1'
$capturePath = Join-Path $testRoot 'process.json'
$pwshPath = (Get-Process -Id $PID).Path
$previousMysqlPassword = [Environment]::GetEnvironmentVariable('MYSQL_PWD', 'Process')
$sql = 'SELECT "quoted value", ''semi;colon'', ''amp&dollar$'';'
$passwords = @(
    'synthetic !; $value=two words&more',
    'synthetic "quotes" and \backslashes\ plus-utf8-é'
)
$passwordSecure = $null
$loginPaths = [System.Collections.Generic.List[string]]::new()

try {
    $probeSource = @'
$record = [ordered]@{
    Arguments = @($args)
    Password = $env:MYSQL_PWD
    LoginFile = $env:MYSQL_TEST_LOGIN_FILE
    LoginFileExists = Test-Path -LiteralPath $env:MYSQL_TEST_LOGIN_FILE
}
[System.IO.File]::WriteAllText(
    $env:QA_MYSQL_PROBE_PATH,
    ($record | ConvertTo-Json -Compress -Depth 4),
    [System.Text.UTF8Encoding]::new($false)
)
[Console]::Out.WriteLine('synthetic-stdout')
[Console]::Error.WriteLine("ERROR 1045 (28000): synthetic diagnostic $env:MYSQL_PWD")
exit 7
'@
    [System.IO.File]::WriteAllText(
        $probePath,
        $probeSource,
        [System.Text.UTF8Encoding]::new($false)
    )

    foreach ($password in $passwords) {
        $passwordSecure = ConvertTo-SecureString -String $password -AsPlainText -Force
        $mysqlStartInfo = & $module {
            param($ExecutablePath, $Sql, $Password)
            New-LocalQaMySqlProcessStartInfo -ExecutablePath $ExecutablePath `
                -Username 'root' -Database 'mysql' -Sql $Sql -Password $Password
        } $probePath $sql $passwordSecure

        $argumentList = @($mysqlStartInfo.ArgumentList | ForEach-Object { [string]$_ })
        if ($argumentList[0] -cne '--no-defaults' -or
            '--no-login-paths' -in $argumentList -or
            '--raw' -notin $argumentList -or
            $argumentList[-2] -cne '--execute' -or $argumentList[-1] -cne $sql) {
            throw 'MySQL invocation options or SQL argument were not constructed safely.'
        }
        if (($argumentList -join "`n").Contains($password) -or
            $mysqlStartInfo.Environment['MYSQL_PWD'] -cne $password) {
            throw 'MySQL password was altered or placed in native process arguments.'
        }
        $loginPath = $mysqlStartInfo.Environment['MYSQL_TEST_LOGIN_FILE']
        if ([string]::IsNullOrWhiteSpace($loginPath) -or (Test-Path -LiteralPath $loginPath)) {
            throw 'MySQL login-path isolation did not use a unique absent file.'
        }
        $loginPaths.Add($loginPath)
        $passwordSecure.Dispose()
        $passwordSecure = $null
    }
    if (@($loginPaths | Select-Object -Unique).Count -ne $passwords.Count) {
        throw 'MySQL client invocations reused a login-path override.'
    }

    $escapedGrantOutput = @(
        "GRANT USAGE ON *.* TO 'qa_verify'@'localhost'",
        "GRANT SELECT ON ``bingo\_qa\_test``.* TO 'qa_verify'@'localhost'"
    )
    $null = Assert-AndroidTestReadonlyGrants -Grants $escapedGrantOutput `
        -Schema 'bingo_qa_test' -Username 'qa_verify' `
        -AuthenticatedHost 'localhost' -CurrentRole 'NONE'

    $testPassword = $passwords[0]
    $argumentList = @(
        '-NoLogo', '-NoProfile', '-File', $probePath,
        '--user=root', '--database=mysql', '--execute', $sql
    )
    $startInfo = [System.Diagnostics.ProcessStartInfo]::new()
    $startInfo.FileName = $pwshPath
    $startInfo.UseShellExecute = $false
    $startInfo.CreateNoWindow = $true
    $startInfo.RedirectStandardOutput = $true
    $startInfo.RedirectStandardError = $true
    foreach ($argument in $argumentList) { $startInfo.ArgumentList.Add($argument) }
    $startInfo.Environment['MYSQL_PWD'] = $testPassword
    $startInfo.Environment['MYSQL_TEST_LOGIN_FILE'] = Join-Path $testRoot 'absent-login.cnf'
    $startInfo.Environment['QA_MYSQL_PROBE_PATH'] = $capturePath

    $processResult = & $module {
        param($StartInfo)
        Invoke-LocalQaNativeProcess -StartInfo $StartInfo -TimeoutSeconds 15
    } $startInfo
    $captured = Get-Content -LiteralPath $capturePath -Raw | ConvertFrom-Json
    if ($processResult.ExitCode -ne 7 -or $processResult.TimedOut -or
        $processResult.StandardOutput.Trim() -cne 'synthetic-stdout' -or
        $captured.Password -cne $testPassword -or $captured.LoginFileExists -or
        @($captured.Arguments).Count -ne 4 -or
        $captured.Arguments[3] -cne $sql) {
        throw 'Native MySQL process execution did not preserve exit code, output, environment, or argument boundaries.'
    }

    foreach ($lane in @('Functional', 'Maven')) {
        $database = if ($lane -eq 'Maven') { 'bingo_qa_maven_test' } else { 'bingo_qa_test' }
        $flywaySql = Get-LocalQaFlywayHistorySql -Lane $lane
        $expectedFlywaySql = if ($lane -eq 'Maven') {
            "SELECT COALESCE(version,''), success, COALESCE(checksum,''), installed_rank, type, script FROM flyway_schema_history ORDER BY installed_rank"
        } else {
            "SELECT COALESCE(version,''), success, COALESCE(checksum,''), installed_rank, type FROM flyway_schema_history ORDER BY installed_rank"
        }
        if ($flywaySql -cne $expectedFlywaySql) {
            throw "$lane Flyway history query is missing SQL empty-string literals or lane-specific columns."
        }

        $historyArguments = @(
            '--protocol=TCP', '--host=127.0.0.1', '--port=3306',
            '--user=qa_readonly', "--database=$database",
            '--batch', '--raw', '--skip-column-names', '--execute', $flywaySql
        )
        $historyStartInfo = [System.Diagnostics.ProcessStartInfo]::new()
        $historyStartInfo.FileName = $pwshPath
        $historyStartInfo.UseShellExecute = $false
        $historyStartInfo.CreateNoWindow = $true
        $historyStartInfo.RedirectStandardOutput = $true
        $historyStartInfo.RedirectStandardError = $true
        $historyStartInfo.ArgumentList.Add('-NoLogo')
        $historyStartInfo.ArgumentList.Add('-NoProfile')
        $historyStartInfo.ArgumentList.Add('-File')
        $historyStartInfo.ArgumentList.Add($probePath)
        foreach ($argument in $historyArguments) { $historyStartInfo.ArgumentList.Add($argument) }
        $historyStartInfo.Environment['MYSQL_PWD'] = $testPassword
        $historyStartInfo.Environment['MYSQL_TEST_LOGIN_FILE'] = Join-Path $testRoot 'absent-login.cnf'
        $historyStartInfo.Environment['QA_MYSQL_PROBE_PATH'] = $capturePath

        $historyProcessResult = & $module {
            param($StartInfo)
            Invoke-LocalQaNativeProcess -StartInfo $StartInfo -TimeoutSeconds 15
        } $historyStartInfo
        $historyCapture = Get-Content -LiteralPath $capturePath -Raw | ConvertFrom-Json
        $capturedArguments = @($historyCapture.Arguments)
        if ($historyProcessResult.ExitCode -ne 7 -or $capturedArguments.Count -ne $historyArguments.Count -or
            $capturedArguments[-2] -cne '--execute' -or $capturedArguments[-1] -cne $flywaySql) {
            throw "$lane Flyway SQL was not transmitted as one exact native --execute argument."
        }
        $historyStartInfo = $null
    }

    $safeDiagnostic = & $module {
        param($ErrorText, $Password)
        Get-LocalQaMySqlDiagnostic -StandardError $ErrorText -SensitiveValue $Password
    } $processResult.StandardError $testPassword
    if ($safeDiagnostic.Contains($testPassword) -or
        $safeDiagnostic -notmatch 'ERROR 1045 \(28000\)' -or
        $safeDiagnostic -notmatch '\[REDACTED\]') {
        throw 'MySQL diagnostics did not expose the error code safely or leaked a synthetic password.'
    }
    $passwordSecure = ConvertTo-SecureString -String $testPassword -AsPlainText -Force
    $queryResult = & $module {
        param($ProcessResult, $Password)
        ConvertTo-LocalQaMySqlQueryResult -ProcessResult $ProcessResult -Password $Password
    } $processResult $passwordSecure
    if ($queryResult.ExitCode -ne 7 -or $queryResult.ErrorCode -cne '1045' -or
        $queryResult.SqlState -cne '28000' -or $queryResult.Diagnostic.Contains($testPassword)) {
        throw 'MySQL query result did not preserve exit/error codes while redacting credentials.'
    }
    $formattedAuthFailure = Format-LocalQaMySqlFailure -Result $queryResult `
        -Context 'Synthetic administrator query failed'
    if ($formattedAuthFailure -notmatch 'MySQL error 1045, SQLSTATE 28000' -or
        $formattedAuthFailure.Contains($testPassword)) {
        throw 'MySQL error and SQLSTATE details were not reported safely.'
    }
    $passwordSecure.Dispose()
    $passwordSecure = $null

    $formatted = Format-LocalQaMySqlFailure -Result ([pscustomobject]@{
        ExitCode = 2
        ErrorCode = $null
        SqlState = $null
        Diagnostic = "mysql: [ERROR] unknown option '--no-login-paths'"
    }) -Context 'Local MySQL administrator query failed'
    if ($formatted -notmatch 'exit code 2' -or $formatted -notmatch 'unknown option' -or
        $formatted.Contains($testPassword)) {
        throw 'MySQL failure details were not formatted without credential leakage.'
    }

    $readonlyPassword = ConvertTo-SecureString -String $testPassword -AsPlainText -Force
    $originalQueryFunction = & $module {
        (Get-Item Function:\Invoke-LocalQaMySqlQuery).ScriptBlock
    }
    try {
        & $module {
            Set-Item -Path Function:\Invoke-LocalQaMySqlQuery -Value {
                [pscustomobject]@{
                    ExitCode = 0
                    Output = @('synthetic-read-only-row')
                    Diagnostic = $null
                    ErrorCode = $null
                    SqlState = $null
                    TimedOut = $false
                }
            }
        }
        $readonlyRows = Invoke-LocalQaReadOnlyMySqlQuery `
            -ExecutablePath $probePath -Username 'qa_readonly' `
            -Database 'bingo_qa_test' `
            -Sql 'SELECT 1; SHOW GRANTS FOR CURRENT_USER()' `
            -Password $readonlyPassword -Context 'Synthetic read-only query failed'
        if ($readonlyRows.Count -ne 1 -or $readonlyRows[0] -cne 'synthetic-read-only-row') {
            throw 'Shared read-only MySQL helper did not preserve query output.'
        }
        $writeRejected = $false
        try {
            $null = Invoke-LocalQaReadOnlyMySqlQuery `
                -ExecutablePath $probePath -Username 'qa_readonly' `
                -Database 'bingo_qa_test' -Sql 'SELECT 1; DELETE FROM wallets' `
                -Password $readonlyPassword -Context 'Synthetic read-only query failed'
        } catch {
            $writeRejected = $_.Exception.Message -match 'permit SELECT statements'
        }
        if (-not $writeRejected) {
            throw 'Shared read-only MySQL helper accepted a state-changing statement.'
        }
    } finally {
        & $module {
            param($ScriptBlock)
            Set-Item -Path Function:\Invoke-LocalQaMySqlQuery -Value $ScriptBlock
        } $originalQueryFunction
        $readonlyPassword.Dispose()
    }

    Write-Host 'PASS: PowerShell 7 native argument boundaries, synthetic special-character passwords, isolated login paths, exit/error capture, and password-safe diagnostics.'
} finally {
    if ($null -ne $passwordSecure) { $passwordSecure.Dispose() }
    if ([Environment]::GetEnvironmentVariable('MYSQL_PWD', 'Process') -cne $previousMysqlPassword) {
        [Environment]::SetEnvironmentVariable('MYSQL_PWD', $previousMysqlPassword, 'Process')
        throw 'The MySQL client changed the parent PowerShell MYSQL_PWD environment.'
    }
    $mysqlStartInfo = $null
    $startInfo = $null
    $captured = $null
    if (Test-Path -LiteralPath $testRoot -PathType Container) {
        Remove-Item -LiteralPath $testRoot -Recurse -Force
    }
}
