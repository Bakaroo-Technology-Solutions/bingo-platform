Set-StrictMode -Version Latest
Import-Module (Join-Path $PSScriptRoot 'LocalQaMySqlClient.psm1') -ErrorAction Stop
Import-Module (Join-Path $PSScriptRoot 'AndroidTestBackendPolicy.psm1') -ErrorAction Stop

function ConvertTo-LocalQaProvisioningPlainText {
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

function Protect-LocalQaProvisioningText {
    param(
        [AllowEmptyString()][string]$Text,
        [AllowNull()][securestring[]]$Passwords,
        [AllowNull()][string[]]$PlaintextPasswords
    )

    $safeText = $Text
    foreach ($password in @($Passwords)) {
        if ($null -eq $password) { continue }
        $plaintext = ConvertTo-LocalQaProvisioningPlainText -Password $password
        if (-not [string]::IsNullOrEmpty($plaintext)) {
            $safeText = $safeText.Replace($plaintext, '[REDACTED]')
        }
        $plaintext = $null
    }
    foreach ($plaintext in @($PlaintextPasswords)) {
        if (-not [string]::IsNullOrEmpty($plaintext)) {
            $safeText = $safeText.Replace($plaintext, '[REDACTED]')
        }
    }
    return $safeText
}

function Get-LocalQaGeneratedPassword {
    [CmdletBinding()]
    param(
        [AllowNull()][object[]]$Output,
        [Parameter(Mandatory)][string]$Username,
        [Parameter(Mandatory)][ValidateSet('127.0.0.1')][string]$HostName
    )

    $rows = [System.Collections.Generic.List[object]]::new()
    if ($null -ne $Output) {
        foreach ($row in $Output) { $rows.Add($row) }
    }
    if ($rows.Count -ne 1 -or $null -eq $rows[0]) {
        throw 'MySQL generated-password response must contain exactly one non-null row.'
    }

    $fields = @(([string]$rows[0]).Split([char]9, [StringSplitOptions]::None))
    if ($fields.Count -notin @(3, 4)) {
        throw 'MySQL generated-password response must contain User, Host, password, and optional factor fields.'
    }
    if ($fields[0] -cne $Username -or $fields[1] -cne $HostName) {
        throw 'MySQL generated-password response did not match the exact approved username and host.'
    }
    if ($fields.Count -eq 4 -and $fields[3] -cne '1') {
        throw 'MySQL generated-password response was not for authentication factor 1.'
    }
    if ($fields[2].Length -eq 0) {
        throw 'MySQL generated-password response contained an empty password.'
    }

    return $fields[2]
}

function Get-LocalQaProvisioningQueryResult {
    param(
        [Parameter(Mandatory)][scriptblock]$QueryInvoker,
        [Parameter(Mandatory)][AllowNull()][object]$Context,
        [Parameter(Mandatory)][string]$Username,
        [Parameter(Mandatory)][string]$Database,
        [Parameter(Mandatory)][string]$Sql,
        [Parameter(Mandatory)][securestring]$Password,
        [AllowNull()][securestring[]]$SensitivePasswords,
        [switch]$AllowNonzeroExit
    )

    try {
        $responses = @(& $QueryInvoker $Context $Username $Database $Sql $Password)
    } catch {
        $safeMessage = Protect-LocalQaProvisioningText `
            -Text $_.Exception.Message -Passwords (@($Password) + @($SensitivePasswords))
        throw "Local MySQL query invocation failed: $safeMessage"
    }
    if ($responses.Count -ne 1 -or $null -eq $responses[0]) {
        throw 'Local MySQL query invocation returned no single structured result.'
    }

    $response = $responses[0]
    $exitCodeProperty = $response.PSObject.Properties['ExitCode']
    $outputProperty = $response.PSObject.Properties['Output']
    if ($null -eq $exitCodeProperty -or $null -eq $outputProperty) {
        throw 'Local MySQL query invocation returned a malformed result object.'
    }
    $rows = [System.Collections.Generic.List[object]]::new()
    if ($null -ne $response.Output) {
        foreach ($row in $response.Output) { $rows.Add($row) }
    }
    $diagnostic = if ($response.PSObject.Properties['Diagnostic']) {
        [string]$response.Diagnostic
    } else { '' }
    $errorCode = if ($response.PSObject.Properties['ErrorCode']) {
        [string]$response.ErrorCode
    } else { '' }
    $sqlState = if ($response.PSObject.Properties['SqlState']) {
        [string]$response.SqlState
    } else { '' }
    $result = [pscustomobject]@{
        ExitCode = [int]$response.ExitCode
        Output = $rows.ToArray()
        Diagnostic = $diagnostic
        ErrorCode = $errorCode
        SqlState = $sqlState
    }
    if ($result.ExitCode -ne 0 -and -not $AllowNonzeroExit) {
        $message = Format-LocalQaMySqlFailure -Result $result `
            -Context 'Local MySQL query failed'
        $safeMessage = Protect-LocalQaProvisioningText `
            -Text $message -Passwords (@($Password) + @($SensitivePasswords))
        throw $safeMessage
    }
    return $result
}

function ConvertFrom-LocalQaExistingAccountRows {
    param(
        [Parameter(Mandatory)][AllowNull()][AllowEmptyCollection()][object[]]$Rows,
        [Parameter(Mandatory)][System.Collections.IDictionary]$Definitions
    )

    if ($null -eq $Rows) { $Rows = @() }
    $laneByUsername = @{}
    foreach ($lane in @('Functional', 'Maven')) {
        $laneByUsername[$Definitions[$lane].Username] = $lane
    }
    $accounts = [ordered]@{ Functional = $null; Maven = $null }
    foreach ($row in $Rows) {
        if ($null -eq $row) { throw 'MySQL returned a null account row.' }
        $fields = @(([string]$row).Split([char]9, [StringSplitOptions]::None))
        if ($fields.Count -ne 3) { throw 'MySQL returned a malformed account row.' }
        if (-not $laneByUsername.ContainsKey($fields[0]) -or $fields[1] -cne '127.0.0.1') {
            throw 'MySQL returned an unexpected verifier username or host.'
        }
        if ($fields[2] -cnotin @('N', 'Y')) {
            throw 'MySQL returned an invalid verifier account-lock state.'
        }
        $lane = $laneByUsername[$fields[0]]
        if ($null -ne $accounts[$lane]) { throw "MySQL returned duplicate $lane account rows." }
        $accounts[$lane] = [pscustomobject]@{
            Username = $fields[0]
            Host = $fields[1]
            Locked = $fields[2]
        }
    }
    return $accounts
}

function Invoke-LocalQaReadOnlyAccountProvisioning {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][string]$AdminUsername,
        [Parameter(Mandatory)][securestring]$AdminPassword,
        [Parameter(Mandatory)][System.Collections.IDictionary]$Definitions,
        [Parameter(Mandatory)][System.Collections.IDictionary]$CredentialStore,
        [Parameter(Mandatory)][scriptblock]$QueryInvoker,
        [Parameter(Mandatory)][scriptblock]$ExistingCredentialProvider,
        [Parameter(Mandatory)][scriptblock]$CredentialPersistor,
        [Parameter(Mandatory)][scriptblock]$GrantValidator,
        [AllowNull()][object]$Context
    )

    if ($AdminUsername -notmatch '^[A-Za-z0-9_]+$' -or $AdminPassword.Length -eq 0) {
        throw 'Local MySQL administrator identity or password is invalid.'
    }
    $securePasswords = @{}
    $ownedPasswords = [System.Collections.Generic.List[securestring]]::new()
    $createdLanes = [System.Collections.Generic.List[string]]::new()
    $verifiedLanes = [System.Collections.Generic.List[string]]::new()
    $generatedPassword = $null
    $createResult = $null
    try {
        $identityResult = Get-LocalQaProvisioningQueryResult -QueryInvoker $QueryInvoker `
            -Context $Context -Username $AdminUsername -Database 'mysql' `
            -Sql 'SELECT @@hostname,@@port,CURRENT_USER()' -Password $AdminPassword
        $serverIdentity = @($identityResult.Output)
        if ($serverIdentity.Count -ne 1 -or $null -eq $serverIdentity[0]) {
            throw 'The local MySQL server identity query must return exactly one row.'
        }
        $serverParts = @(([string]$serverIdentity[0]).Split([char]9, [StringSplitOptions]::None))
        if ($serverParts.Count -ne 3 -or [string]::IsNullOrWhiteSpace($serverParts[0]) -or
            $serverParts[1] -cne '3306' -or
            $serverParts[2] -notmatch ('^' + [regex]::Escape($AdminUsername) + '@(localhost|127\.0\.0\.1)$')) {
            throw 'Authenticated administrator identity is not the verified local MySQL target.'
        }

        $schemaResult = Get-LocalQaProvisioningQueryResult -QueryInvoker $QueryInvoker `
            -Context $Context -Username $AdminUsername -Database 'mysql' `
            -Sql "SELECT schema_name FROM information_schema.schemata WHERE schema_name IN ('bingo_qa_test','bingo_qa_maven_test') ORDER BY schema_name" `
            -Password $AdminPassword
        $schemas = @($schemaResult.Output | ForEach-Object { [string]$_ })
        $sortedSchemas = @($schemas | Sort-Object -CaseSensitive)
        if ($sortedSchemas.Count -ne 2 -or
            [string]::Join(',', $sortedSchemas) -cne 'bingo_qa_maven_test,bingo_qa_test') {
            throw 'One or both approved QA schemas are absent or unexpected; no account was created.'
        }

        $accountResult = Get-LocalQaProvisioningQueryResult -QueryInvoker $QueryInvoker `
            -Context $Context -Username $AdminUsername -Database 'mysql' `
            -Sql "SELECT User,Host,account_locked FROM mysql.user WHERE User IN ('bingo_qa_functional_ro','bingo_qa_maven_ro') AND Host='127.0.0.1' ORDER BY User" `
            -Password $AdminPassword
        $accountRows = @()
        if ($null -ne $accountResult.Output) {
            $accountRows = @($accountResult.Output | Where-Object { $null -ne $_ })
        }
        $accountByLane = ConvertFrom-LocalQaExistingAccountRows `
            -Rows $accountRows -Definitions $Definitions

        foreach ($lane in @('Functional', 'Maven')) {
            $definition = $Definitions[$lane]
            $stored = $CredentialStore.credentials.Contains($lane)
            if ($null -eq $accountByLane[$lane]) {
                if ($stored) {
                    throw "A protected $lane credential exists but its exact account is absent; refusing account mutation."
                }
                continue
            }
            if ($accountByLane[$lane].Locked -cne 'N') {
                throw "The existing $lane read-only account is locked; no account setting was changed."
            }

            $grantsResult = Get-LocalQaProvisioningQueryResult -QueryInvoker $QueryInvoker `
                -Context $Context -Username $AdminUsername -Database 'mysql' `
                -Sql "SHOW GRANTS FOR '$($definition.Username)'@'127.0.0.1'" `
                -Password $AdminPassword
            $grants = @($grantsResult.Output | ForEach-Object { [string]$_ })
            $null = & $GrantValidator $Context $grants $definition.Schema `
                $definition.Username '127.0.0.1' 'NONE'

            $passwords = @(& $ExistingCredentialProvider $Context $lane $stored $CredentialStore)
            if ($passwords.Count -ne 1 -or $null -eq $passwords[0] -or
                $passwords[0] -isnot [securestring] -or $passwords[0].Length -eq 0) {
                throw "The existing $lane credential provider did not return one non-empty SecureString."
            }
            $securePasswords[$lane] = $passwords[0]
            $ownedPasswords.Add($securePasswords[$lane])
        }

        foreach ($lane in @('Functional', 'Maven')) {
            if ($null -ne $accountByLane[$lane]) {
                Test-LocalQaVerifierAccount -Context $Context -Lane $lane `
                    -Definition $Definitions[$lane] -Password $securePasswords[$lane] `
                    -AdminUsername $AdminUsername -AdminPassword $AdminPassword `
                    -QueryInvoker $QueryInvoker -GrantValidator $GrantValidator `
                    -ExpectedServerHost $serverParts[0] `
                    -SensitivePasswords @($securePasswords.Values)
                $verifiedLanes.Add($lane)
            }
        }

        foreach ($lane in @('Functional', 'Maven')) {
            if ($null -ne $accountByLane[$lane]) { continue }
            $definition = $Definitions[$lane]
            $createSql = "CREATE USER '$($definition.Username)'@'127.0.0.1' IDENTIFIED BY RANDOM PASSWORD"
            $createResult = Get-LocalQaProvisioningQueryResult -QueryInvoker $QueryInvoker `
                -Context $Context -Username $AdminUsername -Database 'mysql' `
                -Sql $createSql -Password $AdminPassword -AllowNonzeroExit
            try {
                $generatedPassword = Get-LocalQaGeneratedPassword `
                    -Output @($createResult.Output) -Username $definition.Username -HostName '127.0.0.1'
            } catch {
                $safeMessage = Protect-LocalQaProvisioningText -Text $_.Exception.Message `
                    -Passwords @($AdminPassword) -PlaintextPasswords @($generatedPassword)
                $status = if ($createResult.ExitCode -eq 0) { 'succeeded' } else { 'may have succeeded' }
                throw "MySQL account creation $status for $lane but returned an unusable generated-password response; inspect exact account state before retrying. $safeMessage"
            }

            $securePasswords[$lane] = ConvertTo-SecureString -String $generatedPassword -AsPlainText -Force
            $ownedPasswords.Add($securePasswords[$lane])
            try {
                $null = & $CredentialPersistor $Context $lane `
                    $securePasswords[$lane] $CredentialStore
            } catch {
                $safeMessage = Protect-LocalQaProvisioningText -Text $_.Exception.Message `
                    -Passwords @($AdminPassword, $securePasswords[$lane]) `
                    -PlaintextPasswords @($generatedPassword)
                throw "The $lane account was created, but its generated credential could not be protected locally. No grant was attempted and no account recovery mutation was performed. $safeMessage"
            } finally {
                $generatedPassword = $null
            }
            if (-not $CredentialStore.credentials.Contains($lane)) {
                throw "The $lane account was created, but its credential persistor did not confirm protected storage. No grant was attempted."
            }
            $createdLanes.Add($lane)

            if ($createResult.ExitCode -ne 0) {
                $failure = Format-LocalQaMySqlFailure -Result $createResult `
                    -Context "MySQL returned an error while creating the $lane account"
                $safeFailure = Protect-LocalQaProvisioningText -Text $failure `
                    -Passwords @($AdminPassword, $securePasswords[$lane])
                throw "$safeFailure; the generated credential was protected locally, and no grant retry or account repair was attempted."
            }
            $createResult = $null

            $schemaIdentifier = ConvertTo-AndroidTestGrantSchemaIdentifier -Schema $definition.Schema
            $grantSql = "GRANT SELECT ON $schemaIdentifier.* TO '$($definition.Username)'@'127.0.0.1'"
            $null = Get-LocalQaProvisioningQueryResult -QueryInvoker $QueryInvoker `
                -Context $Context -Username $AdminUsername -Database 'mysql' `
                -Sql $grantSql -Password $AdminPassword `
                -SensitivePasswords @($securePasswords.Values)
            $grantsResult = Get-LocalQaProvisioningQueryResult -QueryInvoker $QueryInvoker `
                -Context $Context -Username $AdminUsername -Database 'mysql' `
                -Sql "SHOW GRANTS FOR '$($definition.Username)'@'127.0.0.1'" `
                -Password $AdminPassword -SensitivePasswords @($securePasswords.Values)
            $grants = @($grantsResult.Output | ForEach-Object { [string]$_ })
            $null = & $GrantValidator $Context $grants $definition.Schema `
                $definition.Username '127.0.0.1' 'NONE'

            Test-LocalQaVerifierAccount -Context $Context -Lane $lane `
                -Definition $definition -Password $securePasswords[$lane] `
                -AdminUsername $AdminUsername -AdminPassword $AdminPassword `
                -QueryInvoker $QueryInvoker -GrantValidator $GrantValidator `
                -ExpectedServerHost $serverParts[0] `
                -SensitivePasswords @($securePasswords.Values)
            $verifiedLanes.Add($lane)
        }

        foreach ($lane in @('Functional', 'Maven')) {
            if (-not $CredentialStore.credentials.Contains($lane)) {
                try {
                    $null = & $CredentialPersistor $Context $lane `
                        $securePasswords[$lane] $CredentialStore
                } catch {
                    $safeMessage = Protect-LocalQaProvisioningText `
                        -Text $_.Exception.Message `
                        -Passwords (@($AdminPassword) + @($securePasswords.Values))
                    throw "The existing $lane credential could not be protected locally: $safeMessage"
                }
                if (-not $CredentialStore.credentials.Contains($lane)) {
                    throw "The existing $lane credential persistor did not confirm protected storage."
                }
            }
        }
        return [pscustomobject]@{
            CreatedLanes = [string[]]$createdLanes.ToArray()
            VerifiedLanes = [string[]]$verifiedLanes.ToArray()
            ServerHost = $serverParts[0]
        }
    } finally {
        $generatedPassword = $null
        $createResult = $null
        foreach ($password in $ownedPasswords) {
            if ($null -ne $password) { $password.Dispose() }
        }
        $securePasswords.Clear()
    }
}

function Test-LocalQaVerifierAccount {
    param(
        [Parameter(Mandatory)][AllowNull()][object]$Context,
        [Parameter(Mandatory)][ValidateSet('Functional', 'Maven')][string]$Lane,
        [Parameter(Mandatory)][System.Collections.IDictionary]$Definition,
        [Parameter(Mandatory)][securestring]$Password,
        [Parameter(Mandatory)][string]$AdminUsername,
        [Parameter(Mandatory)][securestring]$AdminPassword,
        [Parameter(Mandatory)][scriptblock]$QueryInvoker,
        [Parameter(Mandatory)][scriptblock]$GrantValidator,
        [Parameter(Mandatory)][string]$ExpectedServerHost,
        [AllowNull()][securestring[]]$SensitivePasswords
    )

    $identityResult = Get-LocalQaProvisioningQueryResult -QueryInvoker $QueryInvoker `
        -Context $Context -Username $Definition.Username -Database $Definition.Schema `
        -Sql 'SELECT DATABASE(),CURRENT_USER(),@@hostname,@@port,CURRENT_ROLE()' `
        -Password $Password -SensitivePasswords (@($AdminPassword) + @($SensitivePasswords))
    $identityRows = @($identityResult.Output)
    if ($identityRows.Count -ne 1 -or $null -eq $identityRows[0]) {
        throw "Authenticated $Lane read-only account identity query must return exactly one row."
    }
    $identityParts = @(([string]$identityRows[0]).Split([char]9, [StringSplitOptions]::None))
    $expectedUser = "$($Definition.Username)@127.0.0.1"
    if ($identityParts.Count -ne 5 -or $identityParts[0] -cne $Definition.Schema -or
        $identityParts[1] -cne $expectedUser -or $identityParts[2] -cne $ExpectedServerHost -or
        $identityParts[3] -cne '3306' -or $identityParts[4] -cne 'NONE') {
        throw "Authenticated $Lane identity, schema, server, or active role did not match the approved target."
    }

    $grantsResult = Get-LocalQaProvisioningQueryResult -QueryInvoker $QueryInvoker `
        -Context $Context -Username $Definition.Username -Database $Definition.Schema `
        -Sql 'SHOW GRANTS FOR CURRENT_USER()' -Password $Password `
        -SensitivePasswords (@($AdminPassword) + @($SensitivePasswords))
    $grants = @($grantsResult.Output | ForEach-Object { [string]$_ })
    $null = & $GrantValidator $Context $grants $Definition.Schema `
        $Definition.Username '127.0.0.1' $identityParts[4]

    $historyResult = Get-LocalQaProvisioningQueryResult -QueryInvoker $QueryInvoker `
        -Context $Context -Username $Definition.Username -Database $Definition.Schema `
        -Sql 'SELECT COUNT(*) FROM flyway_schema_history' -Password $Password `
        -SensitivePasswords (@($AdminPassword) + @($SensitivePasswords))
    $historyRows = @($historyResult.Output)
    if ($historyRows.Count -ne 1 -or [string]$historyRows[0] -notmatch '^\d+$') {
        throw "The $Lane account could not read a valid row count from its designated Flyway history."
    }
}

Export-ModuleMember -Function @(
    'Get-LocalQaGeneratedPassword',
    'Invoke-LocalQaReadOnlyAccountProvisioning'
)
