Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$script:qaRoot = $PSScriptRoot
Import-Module (Join-Path $qaRoot 'LocalQaReadOnlyAccountProvisioning.psm1') -Force
Import-Module (Join-Path $qaRoot 'AndroidTestBackendPolicy.psm1') -Force

$freshSessionProbe = @"
`$ErrorActionPreference = 'Stop'
Import-Module '$(Join-Path $qaRoot 'LocalQaMySqlClient.psm1')' -Force
Import-Module '$(Join-Path $qaRoot 'LocalQaReadOnlyAccountProvisioning.psm1')' -Force
if ((Get-Command Invoke-LocalQaMySqlQuery -ErrorAction Stop).Source -ne 'LocalQaMySqlClient') { exit 41 }
if ((Get-Command Invoke-LocalQaReadOnlyAccountProvisioning -ErrorAction Stop).Source -ne 'LocalQaReadOnlyAccountProvisioning') { exit 42 }
"@
$pwsh = Get-Command pwsh -ErrorAction Stop
$null = & $pwsh.Source -NoLogo -NoProfile -Command $freshSessionProbe
if ($LASTEXITCODE -ne 0) {
    throw "Fresh PowerShell module integration failed with exit code $LASTEXITCODE."
}
Write-Host 'PASS: fresh-session MySQL client and provisioning module dependency.'

function Assert-True {
    param([bool]$Condition, [Parameter(Mandatory)][string]$Message)
    if (-not $Condition) { throw $Message }
}

function ConvertTo-TestPlainText {
    param([Parameter(Mandatory)][securestring]$Password)
    $pointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($Password)
    try {
        [Runtime.InteropServices.Marshal]::PtrToStringBSTR($pointer)
    } finally {
        [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($pointer)
    }
}

function Assert-Throws {
    param(
        [Parameter(Mandatory)][scriptblock]$Action,
        [Parameter(Mandatory)][string]$Message
    )
    try {
        $null = & $Action
    } catch {
        return $_.Exception.Message
    }
    throw $Message
}

function New-ProvisioningFixture {
    param(
        [string[]]$AccountRows = @(),
        [string[]]$Schemas = @('bingo_qa_test', 'bingo_qa_maven_test')
    )

    $state = @{
        IdentityRows = @("localhost`t3306`troot@localhost")
        Schemas = $Schemas
        AccountRows = $AccountRows
        GeneratedPassword = 'G!en''@:$word'
        GeneratedResponseColumns = 3
        GeneratedUsername = 'AUTO'
        GeneratedHost = '127.0.0.1'
        GeneratedFactor = '1'
        InvalidGrantUsername = ''
        FailGrantLane = ''
        FailStore = $false
        FailVerificationUsername = ''
        AdminPlaintext = 'Root!synthetic$Pass'
        CreateCount = 0
        GrantCount = 0
        PersistedPlaintexts = @{}
        ProviderCallCount = 0
        ProviderStoredCount = 0
        QueryLog = [System.Collections.Generic.List[string]]::new()
        GrantSqls = [System.Collections.Generic.List[string]]::new()
    }
    $store = @{ credentials = [ordered]@{} }
    $grantRowsProvider = ${function:Get-TestGrantRows}

    $queryInvoker = {
        param($Context, $Username, $Database, $Sql, $Password)
        [void]$Context.QueryLog.Add($Sql)
        $output = @()
        $exitCode = 0
        $diagnostic = ''
        $errorCode = ''
        $sqlState = ''

        if ($Sql -eq 'SELECT @@hostname,@@port,CURRENT_USER()') {
            $output = @($Context.IdentityRows)
        } elseif ($Sql -like 'SELECT schema_name FROM information_schema.schemata*') {
            $output = @($Context.Schemas)
        } elseif ($Sql -like 'SELECT User,Host,account_locked FROM mysql.user*') {
            $output = @($Context.AccountRows)
        } elseif ($Sql -like 'CREATE USER *IDENTIFIED BY RANDOM PASSWORD*') {
            $Context.CreateCount++
            $createdUsername = [regex]::Match($Sql, "CREATE USER '([^']+)'@'127\.0\.0\.1'").Groups[1].Value
            $Context.AccountRows = @($Context.AccountRows) + @("$createdUsername`t127.0.0.1`tN")
            $generatedUsername = if ($Context.GeneratedUsername -eq 'AUTO') {
                $createdUsername
            } else {
                $Context.GeneratedUsername
            }
            $fields = @(
                [string]$generatedUsername,
                [string]$Context.GeneratedHost,
                [string]$Context.GeneratedPassword
            )
            if ($Context.GeneratedResponseColumns -eq 4) {
                $fields += [string]$Context.GeneratedFactor
            }
            $output = @([string]::Join("`t", $fields))
        } elseif ($Sql -like 'GRANT SELECT ON *') {
            $Context.GrantCount++
            $Context.GrantSqls.Add($Sql)
            $createdUsername = [regex]::Match($Sql, "TO '([^']+)'@'127\.0\.0\.1'").Groups[1].Value
            $lane = if ($createdUsername -eq 'bingo_qa_functional_ro') { 'Functional' } else { 'Maven' }
            if ($Context.FailGrantLane -eq $lane) {
                $exitCode = 1
                $diagnostic = 'synthetic grant failure'
                $errorCode = '1044'
                $sqlState = '42000'
            }
        } elseif ($Sql -like "SHOW GRANTS FOR 'bingo_qa_*") {
            $grantee = [regex]::Match($Sql, "SHOW GRANTS FOR '([^']+)'@").Groups[1].Value
            $output = @(& $grantRowsProvider -Context $Context -Username $grantee)
        } elseif ($Sql -eq 'SELECT DATABASE(),CURRENT_USER(),@@hostname,@@port,CURRENT_ROLE()') {
            if ($Context.FailVerificationUsername -eq $Username) {
                $exitCode = 1
                $diagnostic = 'synthetic account authentication failure'
                $errorCode = '1045'
                $sqlState = '28000'
            } else {
                $output = @("$Database`t$Username@127.0.0.1`tlocalhost`t3306`tNONE")
            }
        } elseif ($Sql -eq 'SHOW GRANTS FOR CURRENT_USER()') {
            $output = @(& $grantRowsProvider -Context $Context -Username $Username)
        } elseif ($Sql -eq 'SELECT COUNT(*) FROM flyway_schema_history') {
            $output = @('17')
        } else {
            $exitCode = 1
            $diagnostic = 'unexpected synthetic query'
            $errorCode = '1064'
            $sqlState = '42000'
        }

        if ($Context.FailGrantLane -and $Sql -like 'GRANT SELECT ON *' -and
            -not [string]::IsNullOrEmpty($Context.GeneratedPassword)) {
            $diagnostic = "$diagnostic $($Context.AdminPlaintext) $($Context.GeneratedPassword)"
        }
        [pscustomobject]@{
            ExitCode = $exitCode
            Output = [object[]]$output
            Diagnostic = $diagnostic
            ErrorCode = $errorCode
            SqlState = $sqlState
        }
    }.GetNewClosure()

    $existingCredentialProvider = {
        param($Context, $Lane, $WasStored, $CredentialStore)
        $Context.ProviderCallCount++
        if ($WasStored) { $Context.ProviderStoredCount++ }
        $plain = if ($Context.PersistedPlaintexts.ContainsKey($Lane)) {
            [string]$Context.PersistedPlaintexts[$Lane]
        } else {
            "Existing!$Lane`$Secret"
        }
        ConvertTo-SecureString -String $plain -AsPlainText -Force
    }.GetNewClosure()

    $credentialPersistor = {
        param($Context, $Lane, $Password, $CredentialStore)
        if ($Context.FailStore) {
            throw "synthetic DPAPI failure $($Context.AdminPlaintext) $($Context.GeneratedPassword)"
        }
        $pointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($Password)
        try {
            $Context.PersistedPlaintexts[$Lane] = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($pointer)
        } finally {
            [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($pointer)
        }
        $CredentialStore.credentials[$Lane] = 'protected synthetic marker'
    }.GetNewClosure()

    $grantValidator = {
        param($Context, $Grants, $Schema, $Username, $AuthenticatedHost, $CurrentRole)
        if ($Context.InvalidGrantUsername -eq $Username) {
            $invalid = @("GRANT SELECT ON *.* TO '$Username'@'$AuthenticatedHost'")
            Assert-AndroidTestReadonlyGrants -Grants $invalid -Schema $Schema `
                -Username $Username -AuthenticatedHost $AuthenticatedHost -CurrentRole $CurrentRole
        }
        Assert-AndroidTestReadonlyGrants -Grants $Grants -Schema $Schema `
            -Username $Username -AuthenticatedHost $AuthenticatedHost -CurrentRole $CurrentRole
    }.GetNewClosure()

    [pscustomobject]@{
        State = $state
        Store = $store
        QueryInvoker = $queryInvoker
        ExistingCredentialProvider = $existingCredentialProvider
        CredentialPersistor = $credentialPersistor
        GrantValidator = $grantValidator
    }
}

function Get-TestGrantRows {
    param([hashtable]$Context, [string]$Username)
    if ($Context.InvalidGrantUsername -eq $Username) {
        return @("GRANT USAGE ON *.* TO '$Username'@'127.0.0.1'",
            "GRANT SELECT ON ``bingo_qa_test``.* TO '$Username'@'127.0.0.1'")
    }
    $schema = if ($Username -eq 'bingo_qa_functional_ro') { 'bingo_qa_test' } else { 'bingo_qa_maven_test' }
    $grantSchema = ConvertTo-AndroidTestGrantSchemaIdentifier -Schema $schema
    $usageGrant = if ($Username -eq 'bingo_qa_functional_ro') {
        "GRANT USAGE ON *.* TO ``$Username``@``127.0.0.1``"
    } else {
        "GRANT USAGE ON *.* TO '$Username'@'127.0.0.1'"
    }
    @($usageGrant, "GRANT SELECT ON $grantSchema.* TO '$Username'@'127.0.0.1'")
}

function Invoke-ProvisioningFixture {
    param([Parameter(Mandatory)]$Fixture)
    $adminPassword = ConvertTo-SecureString -String $Fixture.State.AdminPlaintext -AsPlainText -Force
    try {
        Invoke-LocalQaReadOnlyAccountProvisioning `
            -AdminUsername 'root' -AdminPassword $adminPassword `
            -Definitions ([ordered]@{
                Functional = @{ Username = 'bingo_qa_functional_ro'; Schema = 'bingo_qa_test' }
                Maven = @{ Username = 'bingo_qa_maven_ro'; Schema = 'bingo_qa_maven_test' }
            }) `
            -CredentialStore $Fixture.Store `
            -QueryInvoker $Fixture.QueryInvoker `
            -ExistingCredentialProvider $Fixture.ExistingCredentialProvider `
            -CredentialPersistor $Fixture.CredentialPersistor `
            -GrantValidator $Fixture.GrantValidator `
            -Context $Fixture.State
    } finally {
        $adminPassword.Dispose()
    }
}

$testCount = 0
function Invoke-TestCase {
    param([Parameter(Mandatory)][string]$Name, [Parameter(Mandatory)][scriptblock]$Test)
    & $Test
    $script:testCount++
    Write-Host "PASS $Name"
}

Invoke-TestCase 'successful single-row administrator identity and both schemas' {
    $fixture = New-ProvisioningFixture
    $result = Invoke-ProvisioningFixture $fixture
    Assert-True ($result.VerifiedLanes.Count -eq 2) 'Both QA accounts were not verified.'
    Assert-True ($result.CreatedLanes.Count -eq 2) 'Both missing QA accounts were not created.'
    Assert-True ($fixture.State.CreateCount -eq 2) 'Expected both accounts to be created.'
}

Invoke-TestCase 'both designated QA schemas are accepted' {
    $fixture = New-ProvisioningFixture -Schemas @('bingo_qa_test', 'bingo_qa_maven_test')
    $result = Invoke-ProvisioningFixture $fixture
    Assert-True ($result.VerifiedLanes.Count -eq 2) 'Both designated schemas were not accepted.'
}

Invoke-TestCase 'empty administrator identity is rejected' {
    $fixture = New-ProvisioningFixture
    $fixture.State.IdentityRows = @()
    $message = Assert-Throws { Invoke-ProvisioningFixture $fixture } 'Empty identity unexpectedly passed.'
    Assert-True ($message -like '*exactly one row*') 'Empty identity failure was unclear.'
    Assert-True ($fixture.State.CreateCount -eq 0) 'An account was created without verified identity.'
}

Invoke-TestCase 'multiple administrator identity rows are rejected' {
    $fixture = New-ProvisioningFixture
    $fixture.State.IdentityRows = @("localhost`t3306`troot@localhost", "other`t3306`troot@localhost")
    $message = Assert-Throws { Invoke-ProvisioningFixture $fixture } 'Multiple identity rows unexpectedly passed.'
    Assert-True ($message -like '*exactly one row*') 'Multiple identity failure was unclear.'
}

Invoke-TestCase 'missing QA schema prevents account changes' {
    $fixture = New-ProvisioningFixture -Schemas @('bingo_qa_test')
    $message = Assert-Throws { Invoke-ProvisioningFixture $fixture } 'Missing schema unexpectedly passed.'
    Assert-True ($message -like '*schemas are absent*') 'Missing schema failure was unclear.'
    Assert-True ($fixture.State.CreateCount -eq 0) 'An account was created while a schema was missing.'
}

Invoke-TestCase 'no existing verifier accounts creates both accounts' {
    $fixture = New-ProvisioningFixture
    $result = Invoke-ProvisioningFixture $fixture
    Assert-True ($result.CreatedLanes.Count -eq 2) 'Missing accounts were not created.'
    Assert-True ($fixture.Store.credentials.Contains('Functional') -and
        $fixture.Store.credentials.Contains('Maven')) 'Generated credentials were not protected.'
    Assert-True ($fixture.State.GrantSqls -contains
        'GRANT SELECT ON `bingo\_qa\_test`.* TO ''bingo_qa_functional_ro''@''127.0.0.1''') `
        'Functional verifier grant did not escape database-name underscores.'
    Assert-True ($fixture.State.GrantSqls -contains
        'GRANT SELECT ON `bingo\_qa\_maven\_test`.* TO ''bingo_qa_maven_ro''@''127.0.0.1''') `
        'Maven verifier grant did not escape database-name underscores.'
}

Invoke-TestCase 'one existing account creates only its missing peer' {
    $fixture = New-ProvisioningFixture -AccountRows @("bingo_qa_functional_ro`t127.0.0.1`tN")
    $fixture.Store.credentials['Functional'] = 'protected existing marker'
    $result = Invoke-ProvisioningFixture $fixture
    Assert-True ($result.CreatedLanes.Count -eq 1 -and $result.CreatedLanes[0] -eq 'Maven') `
        'Only the missing Maven account should have been created.'
}

Invoke-TestCase 'both existing accounts are verified without recreation' {
    $fixture = New-ProvisioningFixture -AccountRows @(
        "bingo_qa_functional_ro`t127.0.0.1`tN",
        "bingo_qa_maven_ro`t127.0.0.1`tN"
    )
    $fixture.Store.credentials['Functional'] = 'protected existing marker'
    $fixture.Store.credentials['Maven'] = 'protected existing marker'
    $result = Invoke-ProvisioningFixture $fixture
    Assert-True ($fixture.State.CreateCount -eq 0) 'Existing credentials/accounts were recreated.'
    Assert-True ($result.VerifiedLanes.Count -eq 2) 'Both existing accounts were not verified.'
}

Invoke-TestCase 'existing account without stored credential is prompted then protected' {
    $fixture = New-ProvisioningFixture -AccountRows @("bingo_qa_functional_ro`t127.0.0.1`tN")
    $null = Invoke-ProvisioningFixture $fixture
    Assert-True ($fixture.State.ProviderCallCount -eq 1) 'Existing account password was not obtained.'
    Assert-True ($fixture.Store.credentials.Contains('Functional')) `
        'Existing account credential was not protected after verification.'
}

Invoke-TestCase 'three-column generated-password response is accepted' {
    $fixture = New-ProvisioningFixture
    $fixture.State.GeneratedResponseColumns = 3
    $fixture.State.GeneratedUsername = 'AUTO'
    $result = Invoke-ProvisioningFixture $fixture
    Assert-True ($result.CreatedLanes.Count -eq 2) 'Three-column generated response was rejected.'
}

Invoke-TestCase 'four-column generated-password response is accepted' {
    $fixture = New-ProvisioningFixture
    $fixture.State.GeneratedResponseColumns = 4
    $fixture.State.GeneratedUsername = 'AUTO'
    $result = Invoke-ProvisioningFixture $fixture
    Assert-True ($result.CreatedLanes.Count -eq 2) 'Four-column factor response was rejected.'
}

Invoke-TestCase 'generated credentials preserve special characters exactly' {
    $fixture = New-ProvisioningFixture
    $fixture.State.GeneratedPassword = "special !@#`$%^&*()_+-={}[]:;,.?'\"
    $fixture.State.GeneratedUsername = 'AUTO'
    $null = Invoke-ProvisioningFixture $fixture
    $actual = [string]$fixture.State.PersistedPlaintexts['Functional']
    Assert-True ($actual -ceq $fixture.State.GeneratedPassword) 'Generated password was altered.'
}

Invoke-TestCase 'unexpected generated username or host is rejected without grant' {
    foreach ($column in @('GeneratedUsername', 'GeneratedHost')) {
        $fixture = New-ProvisioningFixture
        $fixture.State.GeneratedUsername = 'unexpected_user'
        if ($column -eq 'GeneratedHost') {
            $fixture.State.GeneratedUsername = 'AUTO'
            $fixture.State.GeneratedHost = 'localhost'
        }
        $message = Assert-Throws { Invoke-ProvisioningFixture $fixture } 'Unexpected generated identity passed.'
        Assert-True ($message -like '*exact approved username and host*') 'Identity mismatch failure was unclear.'
        Assert-True ($fixture.State.GrantCount -eq 0) 'A mismatched account received a grant.'
    }
}

Invoke-TestCase 'malformed, empty, ambiguous, and invalid-factor generated responses are rejected' {
    $invalidResponses = @(
        @(),
        @("bingo_qa_functional_ro`t127.0.0.1"),
        @(
            "bingo_qa_functional_ro`t127.0.0.1`tfirst",
            "bingo_qa_functional_ro`t127.0.0.1`tsecond"
        ),
        @("bingo_qa_functional_ro`t127.0.0.1`tpassword`t2"),
        @("bingo_qa_functional_ro`t127.0.0.1`t`t1")
    )
    foreach ($response in $invalidResponses) {
        $null = Assert-Throws {
            Get-LocalQaGeneratedPassword -Output $response `
                -Username 'bingo_qa_functional_ro' -HostName '127.0.0.1'
        } 'Malformed generated-password response unexpectedly passed.'
    }
}

Invoke-TestCase 'grant failure retains account and protected credential without retry' {
    $fixture = New-ProvisioningFixture
    $fixture.State.FailGrantLane = 'Functional'
    $message = Assert-Throws { Invoke-ProvisioningFixture $fixture } 'Grant failure unexpectedly passed.'
    Assert-True ($message -like '*1044*') 'MySQL error code was not reported.'
    Assert-True ($fixture.Store.credentials.Contains('Functional')) 'Credential was not protected before grant.'
    Assert-True ($fixture.State.CreateCount -eq 1 -and $fixture.State.GrantCount -eq 1) `
        'Failure recovery retried or recreated an account.'
}

Invoke-TestCase 'post-creation grant validation failure preserves state' {
    $fixture = New-ProvisioningFixture
    $fixture.State.InvalidGrantUsername = 'bingo_qa_functional_ro'
    $message = Assert-Throws { Invoke-ProvisioningFixture $fixture } 'Excessive grants unexpectedly passed.'
    Assert-True ($message -like '*global, cross-schema*') 'Excessive grant failure was unclear.'
    Assert-True ($fixture.Store.credentials.Contains('Functional')) 'Credential was not protected before validation.'
    Assert-True ($fixture.State.CreateCount -eq 1) 'Failed account was deleted or recreated.'
}

Invoke-TestCase 'credential-store failure blocks grant and preserves account' {
    $fixture = New-ProvisioningFixture
    $fixture.State.FailStore = $true
    $message = Assert-Throws { Invoke-ProvisioningFixture $fixture } 'Credential-store failure unexpectedly passed.'
    Assert-True ($message -like '*could not be protected locally*') 'Credential-store failure was unclear.'
    Assert-True ($fixture.State.CreateCount -eq 1 -and $fixture.State.GrantCount -eq 0) `
        'Grant was attempted before credential storage succeeded.'
    Assert-True (-not $fixture.Store.credentials.Contains('Functional')) 'Failed credential storage was marked successful.'
    Assert-True (-not $message.Contains($fixture.State.GeneratedPassword) -and
        -not $message.Contains($fixture.State.AdminPlaintext)) 'A credential was exposed in the failure message.'
}

Invoke-TestCase 'repeat execution reuses protected credentials without resetting accounts' {
    $fixture = New-ProvisioningFixture
    $null = Invoke-ProvisioningFixture $fixture
    $creationCount = $fixture.State.CreateCount
    $null = Invoke-ProvisioningFixture $fixture
    Assert-True ($fixture.State.CreateCount -eq $creationCount) 'Repeat execution recreated an account.'
    Assert-True ($fixture.State.ProviderStoredCount -eq 2) 'Repeat execution did not load both protected credentials.'
}

Invoke-TestCase 'excessive privileges on existing account block before credential prompt' {
    $fixture = New-ProvisioningFixture -AccountRows @("bingo_qa_functional_ro`t127.0.0.1`tN")
    $fixture.State.InvalidGrantUsername = 'bingo_qa_functional_ro'
    $message = Assert-Throws { Invoke-ProvisioningFixture $fixture } 'Excessive existing privileges unexpectedly passed.'
    Assert-True ($message -like '*unescaped wildcard*') 'Privilege rejection did not identify the unsafe wildcard grant.'
    Assert-True ($fixture.State.ProviderCallCount -eq 0) 'Credential prompt occurred before privilege validation.'
    Assert-True ($fixture.State.CreateCount -eq 0) 'A verifier account was created after unsafe grants were found.'
}

Invoke-TestCase 'diagnostics redact administrator and generated credentials' {
    $fixture = New-ProvisioningFixture
    $fixture.State.FailGrantLane = 'Functional'
    $message = Assert-Throws { Invoke-ProvisioningFixture $fixture } 'Synthetic grant failure unexpectedly passed.'
    Assert-True (-not $message.Contains($fixture.State.GeneratedPassword) -and
        -not $message.Contains($fixture.State.AdminPlaintext)) 'A credential was exposed in diagnostics.'
    Assert-True ($message -like '*1044*') 'Sanitized MySQL failure omitted its error code.'
}

Write-Host "Completed $script:testCount isolated provisioning workflow regression tests."
