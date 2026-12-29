Set-StrictMode -Version Latest

$script:TargetSchema = 'bingo_qa_test'
$script:MavenSchema = 'bingo_qa_maven_test'
$script:TargetCharacterSet = 'utf8mb4'
$script:TargetCollation = 'utf8mb4_0900_ai_ci'

function ConvertFrom-AndroidTestBootstrapRows {
    param(
        [Parameter(Mandatory)][AllowEmptyCollection()][object[]]$Rows,
        [Parameter(Mandatory)][int]$FieldCount,
        [Parameter(Mandatory)][string]$Description
    )

    $parsed = [System.Collections.Generic.List[object]]::new()
    foreach ($row in $Rows) {
        if ($null -eq $row) { throw "$Description contained a null row." }
        $fields = @(([string]$row).Split([char]9, [StringSplitOptions]::None))
        if ($fields.Count -ne $FieldCount -or
            @($fields | Where-Object { [string]::IsNullOrWhiteSpace($_) }).Count -gt 0) {
            throw "$Description contained a malformed row."
        }
        $parsed.Add([pscustomobject]@{ Fields = [string[]]$fields })
    }
    return $parsed.ToArray()
}

function Assert-AndroidTestBootstrapServerIdentity {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][AllowEmptyCollection()][object[]]$Rows,
        [Parameter(Mandatory)][string]$AdminUsername
    )

    if ($AdminUsername -notmatch '^[A-Za-z0-9_]+$') {
        throw 'Local MySQL administrator username is invalid.'
    }
    $parsed = @(ConvertFrom-AndroidTestBootstrapRows -Rows $Rows -FieldCount 7 `
        -Description 'Local MySQL administrator identity')
    if ($parsed.Count -ne 1) {
        throw 'Authenticated MySQL administrator identity must contain exactly one row.'
    }
    $fields = $parsed[0].Fields
    if ($fields[0] -cne '3306' -or
        $fields[1] -notmatch '^[A-Za-z0-9_.-]+$' -or
        $fields[2] -notmatch ('^' + [regex]::Escape($AdminUsername) + '@(localhost|127\.0\.0\.1)$') -or
        $fields[3] -cne 'utf8mb4' -or $fields[5] -notin @('0', '1') -or
        $fields[6] -notin @('0', '1')) {
        throw 'Authenticated MySQL administrator identity is not the verified local port-3306 server.'
    }
    if ($fields[5] -ceq '1' -and $fields[6] -cne '1') {
        throw 'MySQL binary logging requires log_bin_trust_function_creators=1 for the repository trigger migration; no database change was attempted.'
    }
    return [pscustomobject]@{
        Port = 3306
        Server = $fields[1]
        CurrentUser = $fields[2]
        CharacterSet = $fields[3]
        Collation = $fields[4]
        BinaryLogging = $fields[5] -ceq '1'
        TrustFunctionCreators = $fields[6] -ceq '1'
    }
}

function Assert-AndroidTestBootstrapCreatePrivilege {
    [CmdletBinding()]
    param([Parameter(Mandatory)][AllowEmptyCollection()][object[]]$Grants)

    $lines = @($Grants | ForEach-Object { ([string]$_).Replace('`', '').Trim().ToUpperInvariant() })
    $hasCreate = @($lines | Where-Object {
        $_ -match '^GRANT ALL PRIVILEGES ON \*\.\* TO ' -or
        $_ -match '^GRANT (?:[^;]*,\s*)?CREATE(?:,\s*[^;]*)? ON \*\.\* TO '
    }).Count -gt 0
    if (-not $hasCreate) {
        throw 'Authenticated local MySQL administrator lacks the global CREATE privilege required for first-time schema creation.'
    }
}

function ConvertFrom-AndroidTestBootstrapSchemaRows {
    [CmdletBinding()]
    param([Parameter(Mandatory)][AllowEmptyCollection()][object[]]$Rows)

    $parsed = @(ConvertFrom-AndroidTestBootstrapRows -Rows $Rows -FieldCount 3 `
        -Description 'Local MySQL schema inventory')
    $inventory = [System.Collections.Generic.Dictionary[string, string]]::new([StringComparer]::Ordinal)
    foreach ($row in $parsed) {
        $fields = $row.Fields
        if ($fields[0] -in @('information_schema', 'mysql', 'performance_schema', 'sys')) {
            throw 'System schemas must not be present in the local QA schema inventory.'
        }
        if ($inventory.ContainsKey($fields[0])) {
            throw 'Local MySQL schema inventory contains a duplicate schema.'
        }
        $inventory.Add($fields[0], "$($fields[1])`t$($fields[2])")
    }
    if (-not $inventory.ContainsKey($script:MavenSchema)) {
        throw 'The separately isolated bingo_qa_maven_test schema is missing; functional bootstrap is refused.'
    }
    if ($inventory.ContainsKey($script:TargetSchema)) {
        throw 'bingo_qa_test already exists; first-time bootstrap refuses to migrate, reset, or alter an existing schema.'
    }
    return $inventory
}

function Assert-AndroidTestBootstrapSchemaPreserved {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][System.Collections.IDictionary]$Before,
        [Parameter(Mandatory)][AllowEmptyCollection()][object[]]$AfterRows
    )

    $after = @(ConvertFrom-AndroidTestBootstrapRows -Rows $AfterRows -FieldCount 3 `
        -Description 'Post-create local MySQL schema inventory')
    if ($after.Count -ne ($Before.Count + 1)) {
        throw 'Schema creation changed the number of existing databases or added an unexpected schema.'
    }
    $afterByName = [System.Collections.Generic.Dictionary[string, string]]::new([StringComparer]::Ordinal)
    foreach ($row in $after) {
        $fields = $row.Fields
        if ($afterByName.ContainsKey($fields[0])) {
            throw 'Post-create schema inventory contains a duplicate schema.'
        }
        $afterByName.Add($fields[0], "$($fields[1])`t$($fields[2])")
    }
    foreach ($name in $Before.Keys) {
        if (-not $afterByName.ContainsKey([string]$name) -or
            $afterByName[[string]$name] -cne [string]$Before[$name]) {
            throw "Existing schema metadata changed during functional QA bootstrap: $name."
        }
    }
    $targetMetadata = "$($script:TargetCharacterSet)`t$($script:TargetCollation)"
    if (-not $afterByName.ContainsKey($script:TargetSchema) -or
        $afterByName[$script:TargetSchema] -cne $targetMetadata) {
        throw 'The newly created functional schema does not have the approved character set and collation.'
    }
}

function Assert-AndroidTestBootstrapApplicationGrants {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][AllowEmptyCollection()][object[]]$Grants,
        [Parameter(Mandatory)][string]$Username,
        [Parameter(Mandatory)][ValidateSet('localhost', '127.0.0.1')][string]$HostName
    )

    if ($Username -notmatch '^[A-Za-z0-9_]+$' -or $Username -ceq 'root') {
        throw 'Functional QA migrations require the existing dedicated non-root application account.'
    }
    $expectedAccount = [regex]::Escape("'$Username'@'$HostName'")
    $lines = @($Grants | ForEach-Object { ([string]$_).Replace('`', '').Trim() })
    if ($lines.Count -ne 2) {
        throw 'Functional QA application account must have only USAGE and the approved schema-scoped grant.'
    }
    $hasUsage = $false
    $hasTarget = $false
    foreach ($line in $lines) {
        if ($line -match '(?i)^GRANT USAGE ON \*\.\* TO ' + $expectedAccount + '$') {
            $hasUsage = $true
            continue
        }
        if ($line -match '(?i)^GRANT ALL PRIVILEGES ON `?bingo_qa_test`?\.\* TO ' +
            $expectedAccount + '$') {
            $hasTarget = $true
            continue
        }
        throw 'Functional QA application account has a global, cross-schema, role-based, writable-extra, or grant-option privilege.'
    }
    if (-not $hasUsage -or -not $hasTarget) {
        throw 'Functional QA application account lacks its exact bingo_qa_test schema grant.'
    }
}

function Assert-AndroidTestBootstrapFlywayHistory {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][AllowEmptyCollection()][object[]]$Rows,
        [Parameter(Mandatory)][AllowEmptyCollection()][string[]]$ExpectedVersions
    )

    if ($ExpectedVersions.Count -eq 0 -or
        @($ExpectedVersions | Select-Object -Unique).Count -ne $ExpectedVersions.Count) {
        throw 'Source Flyway migration versions are empty or duplicated.'
    }
    $history = @(ConvertFrom-AndroidTestBootstrapRows -Rows $Rows -FieldCount 5 `
        -Description 'Complete Flyway schema history')
    if ($history.Count -ne $ExpectedVersions.Count) {
        throw 'Flyway history is incomplete or contains an unexpected migration.'
    }
    $expected = [System.Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    foreach ($version in $ExpectedVersions) {
        if ($version -notmatch '^\d+(?:\.\d+)*$') {
            throw 'Source Flyway migration version is malformed.'
        }
        $null = $expected.Add($version)
    }
    $seen = [System.Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    $lastRank = 0
    foreach ($row in $history) {
        $fields = $row.Fields
        $version = $fields[0]
        if (-not $expected.Contains($version) -or -not $seen.Add($version) -or
            $fields[1] -cne '1' -or $fields[2] -notmatch '^-?\d+$' -or
            $fields[3] -notmatch '^\d+$' -or [int]$fields[3] -ne ($lastRank + 1) -or
            $fields[4] -cne 'SQL') {
            throw 'Flyway history contains a failed, malformed, duplicate, incomplete, or out-of-source migration.'
        }
        $lastRank = [int]$fields[3]
    }
    if ($seen.Count -ne $expected.Count) {
        throw 'One or more repository Flyway migrations are absent from the new schema history.'
    }
    return [pscustomobject]@{
        SuccessfulMigrations = $seen.Count
        CurrentVersion = $history[-1].Fields[0]
    }
}

function Invoke-AndroidTestFirstTimeDatabaseBootstrap {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][string]$AdminUsername,
        [Parameter(Mandatory)][string]$ApplicationUsername,
        [Parameter(Mandatory)][scriptblock]$AdminQueryInvoker,
        [Parameter(Mandatory)][scriptblock]$ApplicationQueryInvoker,
        [Parameter(Mandatory)][scriptblock]$CreateDatabase,
        [Parameter(Mandatory)][scriptblock]$RunFlywayAndJpaValidation,
        [Parameter(Mandatory)][AllowEmptyCollection()][string[]]$ExpectedVersions
    )

    if ($ApplicationUsername -notmatch '^[A-Za-z0-9_]+$') {
        throw 'Configured functional QA application username is invalid.'
    }
    $identityRows = @(& $AdminQueryInvoker `
        'SELECT @@port,@@hostname,CURRENT_USER(),@@character_set_server,@@collation_server,@@global.log_bin,@@global.log_bin_trust_function_creators')
    $identity = Assert-AndroidTestBootstrapServerIdentity -Rows $identityRows `
        -AdminUsername $AdminUsername
    $adminGrants = @(& $AdminQueryInvoker 'SHOW GRANTS FOR CURRENT_USER()')
    Assert-AndroidTestBootstrapCreatePrivilege -Grants $adminGrants

    $beforeRows = @(& $AdminQueryInvoker @"
SELECT schema_name,default_character_set_name,default_collation_name
FROM information_schema.schemata
WHERE schema_name NOT IN ('information_schema','mysql','performance_schema','sys')
ORDER BY schema_name
"@)
    $before = ConvertFrom-AndroidTestBootstrapSchemaRows -Rows $beforeRows

    $accountRows = @(& $AdminQueryInvoker (
        "SELECT User,Host,account_locked FROM mysql.user WHERE User='$ApplicationUsername' ORDER BY Host"
    ))
    $accounts = @(ConvertFrom-AndroidTestBootstrapRows -Rows $accountRows -FieldCount 3 `
        -Description 'Functional QA application account inventory')
    if ($accounts.Count -ne 1 -or $accounts[0].Fields[0] -cne $ApplicationUsername -or
        $accounts[0].Fields[1] -notin @('localhost', '127.0.0.1') -or
        $accounts[0].Fields[2] -cne 'N') {
        throw 'The configured functional QA application account must exist once, be unlocked, and use an exact loopback host.'
    }
    $applicationHost = $accounts[0].Fields[1]
    $applicationGrants = @(& $AdminQueryInvoker (
        "SHOW GRANTS FOR '$ApplicationUsername'@'$applicationHost'"
    ))
    Assert-AndroidTestBootstrapApplicationGrants -Grants $applicationGrants `
        -Username $ApplicationUsername -HostName $applicationHost

    $null = & $CreateDatabase (Get-AndroidTestBootstrapCreateSql)
    $afterRows = @(& $AdminQueryInvoker @"
SELECT schema_name,default_character_set_name,default_collation_name
FROM information_schema.schemata
WHERE schema_name NOT IN ('information_schema','mysql','performance_schema','sys')
ORDER BY schema_name
"@)
    Assert-AndroidTestBootstrapSchemaPreserved -Before $before -AfterRows $afterRows

    $applicationIdentityRows = @(& $ApplicationQueryInvoker `
        'SELECT DATABASE(),CURRENT_USER(),@@hostname,@@port,CURRENT_ROLE()')
    $applicationIdentity = @(ConvertFrom-AndroidTestBootstrapRows `
        -Rows $applicationIdentityRows -FieldCount 5 -Description 'Functional QA application identity')
    if ($applicationIdentity.Count -ne 1) {
        throw 'Functional QA application identity must contain exactly one row.'
    }
    $applicationIdentityFields = $applicationIdentity[0].Fields
    if ($applicationIdentityFields[0] -cne $script:TargetSchema -or
        $applicationIdentityFields[1] -cne "$ApplicationUsername@$applicationHost" -or
        $applicationIdentityFields[2] -cne $identity.Server -or
        $applicationIdentityFields[3] -cne '3306' -or
        $applicationIdentityFields[4] -cne 'NONE') {
        throw 'The functional application credential did not authenticate to the exact local schema with no active roles.'
    }
    $applicationRuntimeGrants = @(& $ApplicationQueryInvoker 'SHOW GRANTS FOR CURRENT_USER()')
    Assert-AndroidTestBootstrapApplicationGrants -Grants $applicationRuntimeGrants `
        -Username $ApplicationUsername -HostName $applicationHost

    $migrationResult = & $RunFlywayAndJpaValidation
    if ($null -eq $migrationResult -or
        $migrationResult.PSObject.Properties['StartupVerified'] -eq $null -or
        -not [bool]$migrationResult.StartupVerified -or
        $migrationResult.PSObject.Properties['JpaValidationVerified'] -eq $null -or
        -not [bool]$migrationResult.JpaValidationVerified) {
        throw 'The android-test Flyway migration and Hibernate schema-validation startup was not verified.'
    }
    $historyRows = @(& $ApplicationQueryInvoker @"
SELECT COALESCE(version,''),success,COALESCE(checksum,''),installed_rank,type
FROM flyway_schema_history
ORDER BY installed_rank
"@)
    $history = Assert-AndroidTestBootstrapFlywayHistory -Rows $historyRows `
        -ExpectedVersions $ExpectedVersions

    return [pscustomobject]@{
        ServerIdentity = $identity
        ApplicationIdentity = [string]::Join("`t", $applicationIdentityFields)
        Schema = $script:TargetSchema
        CharacterSet = $script:TargetCharacterSet
        Collation = $script:TargetCollation
        SuccessfulMigrations = $history.SuccessfulMigrations
        CurrentFlywayVersion = $history.CurrentVersion
    }
}

function Get-AndroidTestBootstrapCreateSql {
    return "CREATE DATABASE ``$($script:TargetSchema)`` CHARACTER SET $($script:TargetCharacterSet) COLLATE $($script:TargetCollation)"
}

Export-ModuleMember -Function @(
    'Assert-AndroidTestBootstrapApplicationGrants',
    'Assert-AndroidTestBootstrapCreatePrivilege',
    'Assert-AndroidTestBootstrapFlywayHistory',
    'Assert-AndroidTestBootstrapSchemaPreserved',
    'Assert-AndroidTestBootstrapServerIdentity',
    'ConvertFrom-AndroidTestBootstrapSchemaRows',
    'Invoke-AndroidTestFirstTimeDatabaseBootstrap',
    'Get-AndroidTestBootstrapCreateSql'
)
