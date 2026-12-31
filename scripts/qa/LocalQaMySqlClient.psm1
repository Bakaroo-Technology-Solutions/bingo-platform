Set-StrictMode -Version Latest

function ConvertTo-LocalQaMySqlPlainText {
    param([Parameter(Mandatory)][securestring]$Password)

    $pointer = [IntPtr]::Zero
    try {
        $pointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($Password)
        return [Runtime.InteropServices.Marshal]::PtrToStringBSTR($pointer)
    } finally {
        if ($pointer -ne [IntPtr]::Zero) {
            [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($pointer)
        }
    }
}

function New-LocalQaMySqlProcessStartInfo {
    param(
        [Parameter(Mandatory)][string]$ExecutablePath,
        [Parameter(Mandatory)][string]$Username,
        [Parameter(Mandatory)]
        [ValidateSet('mysql', 'bingo_qa_test', 'bingo_qa_maven_test')]
        [string]$Database,
        [Parameter(Mandatory)][string]$Sql,
        [Parameter(Mandatory)][securestring]$Password
    )

    if ($Username -notmatch '^[A-Za-z0-9_]+$') {
        throw 'MySQL username contains unsupported characters.'
    }
    if (-not (Test-Path -LiteralPath $ExecutablePath -PathType Leaf)) {
        throw 'The verified MySQL client executable is unavailable.'
    }
    if ($Password.Length -eq 0) {
        throw 'MySQL password is empty.'
    }

    $plainPassword = ConvertTo-LocalQaMySqlPlainText -Password $Password
    try {
        $startInfo = [System.Diagnostics.ProcessStartInfo]::new()
        $startInfo.FileName = $ExecutablePath
        $startInfo.UseShellExecute = $false
        $startInfo.CreateNoWindow = $true
        $startInfo.RedirectStandardOutput = $true
        $startInfo.RedirectStandardError = $true
        $arguments = @(
            '--no-defaults',
            '--protocol=TCP',
            '--host=127.0.0.1',
            '--port=3306',
            "--user=$Username",
            "--database=$Database",
            '--connect-timeout=5',
            '--batch',
            '--raw',
            '--skip-column-names',
            '--execute',
            $Sql
        )
        foreach ($argument in $arguments) {
            $startInfo.ArgumentList.Add($argument)
        }

        $loginPathFile = Join-Path ([System.IO.Path]::GetTempPath()) `
            ('bingo-qa-login-path-disabled-' + [Guid]::NewGuid().ToString('N') + '.cnf')
        if (Test-Path -LiteralPath $loginPathFile) {
            throw 'Could not allocate an isolated MySQL login-path location.'
        }
        $startInfo.Environment['MYSQL_TEST_LOGIN_FILE'] = $loginPathFile
        $startInfo.Environment['MYSQL_PWD'] = $plainPassword
        return $startInfo
    } finally {
        $plainPassword = $null
    }
}

function Invoke-LocalQaNativeProcess {
    param(
        [Parameter(Mandatory)][System.Diagnostics.ProcessStartInfo]$StartInfo,
        [ValidateRange(1, 300)][int]$TimeoutSeconds = 30
    )

    $process = [System.Diagnostics.Process]::new()
    $process.StartInfo = $StartInfo
    try {
        if (-not $process.Start()) {
            throw 'The local MySQL client process could not be started.'
        }
        $stdoutTask = $process.StandardOutput.ReadToEndAsync()
        $stderrTask = $process.StandardError.ReadToEndAsync()
        if (-not $process.WaitForExit($TimeoutSeconds * 1000)) {
            $process.Kill($true)
            $process.WaitForExit()
            $null = $stdoutTask.GetAwaiter().GetResult()
            $null = $stderrTask.GetAwaiter().GetResult()
            return [pscustomobject]@{
                ExitCode = 124
                StandardOutput = ''
                StandardError = 'MySQL client exceeded its execution timeout.'
                TimedOut = $true
            }
        }

        return [pscustomobject]@{
            ExitCode = $process.ExitCode
            StandardOutput = $stdoutTask.GetAwaiter().GetResult()
            StandardError = $stderrTask.GetAwaiter().GetResult()
            TimedOut = $false
        }
    } finally {
        $process.Dispose()
    }
}

function Get-LocalQaMySqlDiagnostic {
    param(
        [AllowEmptyString()][string]$StandardError,
        [AllowEmptyString()][string]$SensitiveValue
    )

    if ([string]::IsNullOrWhiteSpace($StandardError)) { return $null }
    $lines = @(
        $StandardError -split '\r?\n' |
            ForEach-Object { $_.Trim() } |
            Where-Object { -not [string]::IsNullOrWhiteSpace($_) }
    )
    if (-not [string]::IsNullOrEmpty($SensitiveValue)) {
        for ($index = 0; $index -lt $lines.Count; $index++) {
            $lines[$index] = $lines[$index].Replace($SensitiveValue, '[REDACTED]')
        }
    }
    return (@($lines | Select-Object -First 3) -join ' ') -replace '\s{2,}', ' '
}

function Format-LocalQaMySqlFailure {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][psobject]$Result,
        [Parameter(Mandatory)][string]$Context
    )

    $details = "exit code $($Result.ExitCode)"
    if ($Result.ErrorCode -and $Result.SqlState) {
        $details += "; MySQL error $($Result.ErrorCode), SQLSTATE $($Result.SqlState)"
    }
    if (-not [string]::IsNullOrWhiteSpace([string]$Result.Diagnostic)) {
        return "$Context ($details): $($Result.Diagnostic)"
    }
    return "$Context ($details); MySQL returned no diagnostic text."
}

function ConvertTo-LocalQaMySqlQueryResult {
    param(
        [Parameter(Mandatory)][psobject]$ProcessResult,
        [Parameter(Mandatory)][securestring]$Password
    )

    $plainPassword = ConvertTo-LocalQaMySqlPlainText -Password $Password
    try {
        $diagnostic = Get-LocalQaMySqlDiagnostic `
            -StandardError $ProcessResult.StandardError -SensitiveValue $plainPassword
        $errorCode = $null
        $sqlState = $null
        if ($null -ne $diagnostic) {
            $match = [regex]::Match(
                $diagnostic,
                '(?i)\bERROR\s+(?<code>\d+)\s+\((?<state>[A-Z0-9]+)\):'
            )
            if ($match.Success) {
                $errorCode = $match.Groups['code'].Value
                $sqlState = $match.Groups['state'].Value
            }
        }
        $output = @(
            $ProcessResult.StandardOutput -split '\r?\n' |
                Where-Object { $_.Length -gt 0 }
        )
        return [pscustomobject]@{
            ExitCode = $ProcessResult.ExitCode
            Output = $output
            Diagnostic = $diagnostic
            ErrorCode = $errorCode
            SqlState = $sqlState
            TimedOut = $ProcessResult.TimedOut
        }
    } finally {
        $plainPassword = $null
    }
}

function Invoke-LocalQaMySqlQuery {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][string]$ExecutablePath,
        [Parameter(Mandatory)][string]$Username,
        [Parameter(Mandatory)]
        [ValidateSet('mysql', 'bingo_qa_test', 'bingo_qa_maven_test')]
        [string]$Database,
        [Parameter(Mandatory)][string]$Sql,
        [Parameter(Mandatory)][securestring]$Password
    )

    $startInfo = New-LocalQaMySqlProcessStartInfo `
        -ExecutablePath $ExecutablePath -Username $Username `
        -Database $Database -Sql $Sql -Password $Password
    try {
        $processResult = Invoke-LocalQaNativeProcess -StartInfo $startInfo
        return ConvertTo-LocalQaMySqlQueryResult `
            -ProcessResult $processResult -Password $Password
    } finally {
        $startInfo = $null
    }
}

function Invoke-LocalQaReadOnlyMySqlQuery {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][string]$ExecutablePath,
        [Parameter(Mandatory)][string]$Username,
        [Parameter(Mandatory)]
        [ValidateSet('mysql', 'bingo_qa_test', 'bingo_qa_maven_test')]
        [string]$Database,
        [Parameter(Mandatory)][string]$Sql,
        [Parameter(Mandatory)][securestring]$Password,
        [Parameter(Mandatory)][string]$Context
    )

    $statements = @(
        $Sql -split ';' |
            Where-Object { -not [string]::IsNullOrWhiteSpace($_) }
    )
    if ($statements.Count -eq 0 -or @($statements | Where-Object {
        $_ -notmatch '^\s*SELECT\b' -and
        $_ -notmatch '^\s*SHOW GRANTS FOR CURRENT_USER\(\)\s*$'
    }).Count -gt 0) {
        throw 'Local QA database snapshots permit SELECT statements and CURRENT_USER grants only.'
    }

    $result = Invoke-LocalQaMySqlQuery -ExecutablePath $ExecutablePath `
        -Username $Username -Database $Database -Sql $Sql -Password $Password
    if ($result.ExitCode -ne 0) {
        throw (Format-LocalQaMySqlFailure -Result $result -Context $Context)
    }
    return ,@($result.Output | ForEach-Object { [string]$_ })
}

Export-ModuleMember -Function @(
    'Format-LocalQaMySqlFailure',
    'Invoke-LocalQaMySqlQuery',
    'Invoke-LocalQaReadOnlyMySqlQuery'
)
