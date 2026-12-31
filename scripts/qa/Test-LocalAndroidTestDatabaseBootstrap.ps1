$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

Import-Module (Join-Path $PSScriptRoot 'LocalAndroidTestDatabaseBootstrap.psm1') -Force

function Assert-Throws {
    param([Parameter(Mandatory)][scriptblock]$Action, [Parameter(Mandatory)][string]$Message)
    $threw = $false
    try { & $Action | Out-Null } catch { $threw = $true }
    if (-not $threw) { throw $Message }
}

$expectedVersions = @('1', '2', '152.1')
$validHistory = @(
    "1`t1`t100`t1`tSQL",
    "2`t1`t200`t2`tSQL",
    "152.1`t1`t300`t3`tSQL"
)
$validApplicationGrants = @(
    'GRANT USAGE ON *.* TO `bingo_qa_test_runner`@`127.0.0.1`',
    'GRANT ALL PRIVILEGES ON `bingo\_qa\_test`.* TO `bingo_qa_test_runner`@`127.0.0.1`'
)
$beforeSchemas = @(
    "bingo`tutf8mb4`tutf8mb4_0900_ai_ci",
    "bingo_qa_maven_test`tutf8mb4`tutf8mb4_0900_ai_ci",
    "bingo_dev_local`tutf8mb4`tutf8mb4_0900_ai_ci"
)
$afterSchemas = @($beforeSchemas) + @(
    "bingo_qa_test`tutf8mb4`tutf8mb4_0900_ai_ci"
)

$identity = Assert-AndroidTestBootstrapServerIdentity -Rows @(
    "3306`tEQUAR-DELL-XPS1`troot@localhost`tutf8mb4`tutf8mb4_0900_ai_ci`t0`t0"
) -AdminUsername 'root'
if ($identity.Port -ne 3306 -or $identity.CurrentUser -cne 'root@localhost') {
    throw 'Valid local MySQL bootstrap identity was not accepted.'
}
Assert-Throws {
    Assert-AndroidTestBootstrapServerIdentity -Rows @(
        "3307`tEQUAR-DELL-XPS1`troot@localhost`tutf8mb4`tutf8mb4_0900_ai_ci`t0`t0"
    ) -AdminUsername 'root'
} 'A nonstandard MySQL port was accepted.'
Assert-Throws {
    Assert-AndroidTestBootstrapServerIdentity -Rows @() -AdminUsername 'root'
} 'An empty MySQL identity result was accepted.'
Assert-Throws {
    Assert-AndroidTestBootstrapServerIdentity -Rows @(
        "3306`tEQUAR-DELL-XPS1`troot@localhost`tutf8mb4`tutf8mb4_0900_ai_ci`t0`t0",
        "3306`tother-host`troot@localhost`tutf8mb4`tutf8mb4_0900_ai_ci`t0`t0"
    ) -AdminUsername 'root'
} 'Multiple MySQL identity rows were accepted.'
Assert-Throws {
    Assert-AndroidTestBootstrapServerIdentity -Rows @(
        "3306`tEQUAR-DELL-XPS1`troot@localhost`tutf8mb4`tutf8mb4_0900_ai_ci`t1`t0"
    ) -AdminUsername 'root'
} 'Binary logging without trusted trigger-creator support was accepted.'

Assert-AndroidTestBootstrapCreatePrivilege -Grants @(
    "GRANT ALL PRIVILEGES ON *.* TO 'root'@'localhost' WITH GRANT OPTION"
)
Assert-Throws {
    Assert-AndroidTestBootstrapCreatePrivilege -Grants @(
        "GRANT SELECT ON *.* TO 'root'@'localhost'"
    )
} 'An administrator without global CREATE authority was accepted.'

$inventory = ConvertFrom-AndroidTestBootstrapSchemaRows -Rows $beforeSchemas
if ($inventory.Count -ne 3 -or -not $inventory.ContainsKey('bingo_qa_maven_test')) {
    throw 'The guarded schema inventory did not retain the existing database lanes.'
}
Assert-AndroidTestBootstrapSchemaPreserved -Before $inventory -AfterRows $afterSchemas
Assert-Throws {
    ConvertFrom-AndroidTestBootstrapSchemaRows -Rows @($beforeSchemas) + @(
        "bingo_qa_test`tutf8mb4`tutf8mb4_0900_ai_ci"
    )
} 'An existing functional QA schema was accepted for first-time bootstrap.'
Assert-Throws {
    ConvertFrom-AndroidTestBootstrapSchemaRows -Rows @(
        "bingo`tutf8mb4`tutf8mb4_0900_ai_ci"
    )
} 'A missing Maven QA schema was accepted.'
$resumeInventory = ConvertFrom-AndroidTestBootstrapSchemaRows `
    -Rows ($beforeSchemas + @("bingo_qa_test`tutf8mb4`tutf8mb4_0900_ai_ci")) `
    -ResumeExistingTarget
if ($resumeInventory.Count -ne 4) {
    throw 'Guarded resume did not accept the existing schema with approved metadata.'
}
Assert-Throws {
    ConvertFrom-AndroidTestBootstrapSchemaRows -Rows @($beforeSchemas) -ResumeExistingTarget
} 'Resume accepted a missing functional QA schema.'
Assert-Throws {
    ConvertFrom-AndroidTestBootstrapSchemaRows `
        -Rows ($beforeSchemas + @("bingo_qa_test`tlatin1`tlatin1_swedish_ci")) `
        -ResumeExistingTarget
} 'Resume accepted functional QA schema metadata outside the approved configuration.'
Assert-AndroidTestBootstrapEmptySchemaObjects -Rows @("0`t0`t0`t0") | Out-Null
foreach ($unexpectedObjectCounts in @("1`t0`t0`t0", "0`t1`t0`t0", "0`t0`t1`t0", "0`t0`t0`t1")) {
    Assert-Throws {
        Assert-AndroidTestBootstrapEmptySchemaObjects -Rows @($unexpectedObjectCounts)
    } 'Resume accepted a schema containing unexpected objects.'
}
Assert-AndroidTestBootstrapSchemaInventoryUnchanged -Before $resumeInventory `
    -AfterRows ($beforeSchemas + @("bingo_qa_test`tutf8mb4`tutf8mb4_0900_ai_ci"))
Assert-Throws {
    Assert-AndroidTestBootstrapSchemaInventoryUnchanged -Before $resumeInventory `
        -AfterRows ($beforeSchemas + @(
            "bingo_qa_test`tutf8mb4`tutf8mb4_0900_ai_ci",
            "unexpected`tutf8mb4`tutf8mb4_0900_ai_ci"
        ))
} 'Resume accepted a changed server schema inventory.'
Assert-Throws {
    Assert-AndroidTestBootstrapSchemaPreserved -Before $inventory -AfterRows @(
        $afterSchemas | Where-Object { $_ -notmatch '^bingo_qa_maven_test' }
    )
} 'A changed or missing protected schema was accepted.'
Assert-Throws {
    Assert-AndroidTestBootstrapSchemaPreserved -Before $inventory -AfterRows @(
        $afterSchemas
        "unexpected`tutf8mb4`tutf8mb4_0900_ai_ci"
    )
} 'An unexpected new database was accepted.'

if ((Get-AndroidTestBootstrapCreateSql) -cne
    'CREATE DATABASE `bingo_qa_test` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci') {
    throw 'The exact first-time database creation statement changed.'
}
Assert-AndroidTestBootstrapApplicationGrants -Grants $validApplicationGrants `
    -Username 'bingo_qa_test_runner' -HostName '127.0.0.1'
Assert-AndroidTestBootstrapApplicationGrants -Grants @(
    "GRANT USAGE ON *.* TO 'bingo_qa_test_runner'@'127.0.0.1'",
    "GRANT ALL PRIVILEGES ON ``bingo\_qa\_test``.* TO 'bingo_qa_test_runner'@'127.0.0.1'"
) -Username 'bingo_qa_test_runner' -HostName '127.0.0.1'
foreach ($unsafeGrantSet in @(
    @($validApplicationGrants[0], "GRANT ALL PRIVILEGES ON *.* TO 'bingo_qa_test_runner'@'127.0.0.1'"),
    @($validApplicationGrants[0], "GRANT ALL PRIVILEGES ON ``bingo\_qa``.* TO 'bingo_qa_test_runner'@'127.0.0.1'"),
    @($validApplicationGrants[0], "GRANT ALL PRIVILEGES ON ``bingo_qa_test``.* TO 'bingo_qa_test_runner'@'127.0.0.1'"),
    @($validApplicationGrants[0], "GRANT ALL PRIVILEGES ON ``bingo\_qa\_test``.* TO 'bingo_qa_test_runner'@'127.0.0.1' WITH GRANT OPTION"),
    @($validApplicationGrants[0], "GRANT 'qa_admin'@'localhost' TO 'bingo_qa_test_runner'@'127.0.0.1'")
)) {
    Assert-Throws {
        Assert-AndroidTestBootstrapApplicationGrants -Grants $unsafeGrantSet `
            -Username 'bingo_qa_test_runner' -HostName '127.0.0.1'
    } 'An unsafe application account grant set was accepted.'
}

$history = Assert-AndroidTestBootstrapFlywayHistory -Rows $validHistory `
    -ExpectedVersions $expectedVersions
if ($history.SuccessfulMigrations -ne 3 -or $history.CurrentVersion -cne '152.1') {
    throw 'Valid complete Flyway history was not accepted.'
}
foreach ($invalidHistory in @(
    @("1`t0`t100`t1`tSQL", "2`t1`t200`t2`tSQL", "152.1`t1`t300`t3`tSQL"),
    @("1`t1`t100`t1`tSQL", "2`t1`t`t2`tSQL", "152.1`t1`t300`t3`tSQL"),
    @("1`t1`t100`t1`tSQL", "2`t1`t200`t3`tSQL", "152.1`t1`t300`t4`tSQL"),
    @("1`t1`t100`t1`tSQL", "2`t1`t200`t2`tSQL", "999`t1`t300`t3`tSQL"),
    @("1`t1`t100`t1`tSQL", "1`t1`t200`t2`tSQL", "152.1`t1`t300`t3`tSQL"),
    @("1`t1`t100`t1`tSQL", "2`t1`t200`t2`tSQL")
)) {
    Assert-Throws {
        Assert-AndroidTestBootstrapFlywayHistory -Rows $invalidHistory `
            -ExpectedVersions $expectedVersions
    } 'An incomplete, failed, duplicate, or checksum-invalid Flyway history was accepted.'
}

$state = @{
    Created = $false
    MigrationStarted = $false
    CreateCalls = 0
    MigrationCalls = 0
}
$adminQuery = {
    param([string]$Sql)
    if ($Sql -match 'SELECT @@port') {
        return "3306`tEQUAR-DELL-XPS1`troot@localhost`tutf8mb4`tutf8mb4_0900_ai_ci`t0`t0"
    }
    if ($Sql -match 'SHOW GRANTS FOR CURRENT_USER') {
        return "GRANT ALL PRIVILEGES ON *.* TO 'root'@'localhost' WITH GRANT OPTION"
    }
    if ($Sql -match 'information_schema\.schemata') {
        if ($state.Created) { return $afterSchemas }
        return $beforeSchemas
    }
    if ($Sql -match 'FROM mysql\.user') {
        return "bingo_qa_test_runner`t127.0.0.1`tN"
    }
    if ($Sql -match 'SHOW GRANTS FOR') {
        return $validApplicationGrants
    }
    throw 'Mock administrator query received an unexpected statement.'
}.GetNewClosure()
$applicationQuery = {
    param([string]$Sql)
    if ($Sql -match 'SELECT DATABASE\(\)') {
        if (-not $state.Created) { throw 'Application identity was checked before schema creation.' }
        return "bingo_qa_test`tbingo_qa_test_runner@127.0.0.1`tEQUAR-DELL-XPS1`t3306`tNONE"
    }
    if ($Sql -match 'SHOW GRANTS FOR CURRENT_USER') { return $validApplicationGrants }
    if ($Sql -match 'flyway_schema_history') {
        if (-not $state.MigrationStarted) { throw 'Flyway history was read before migrations ran.' }
        return $validHistory
    }
    throw 'Mock application query received an unexpected statement.'
}.GetNewClosure()
$createDatabase = {
    param([string]$Sql)
    if ($state.CreateCalls -ne 0 -or $state.MigrationStarted -or
        $Sql -cne 'CREATE DATABASE `bingo_qa_test` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci') {
        throw 'Bootstrap attempted unexpected or repeated database DDL.'
    }
    $state.CreateCalls++
    $state.Created = $true
}.GetNewClosure()
$migration = {
    if (-not $state.Created -or $state.MigrationCalls -ne 0) {
        throw 'Migrations were not ordered after the single target database creation.'
    }
    $state.MigrationCalls++
    $state.MigrationStarted = $true
    return [pscustomobject]@{ StartupVerified = $true; JpaValidationVerified = $true }
}.GetNewClosure()

$bootstrap = Invoke-AndroidTestFirstTimeDatabaseBootstrap `
    -AdminUsername 'root' -ApplicationUsername 'bingo_qa_test_runner' `
    -AdminQueryInvoker $adminQuery -ApplicationQueryInvoker $applicationQuery `
    -CreateDatabase $createDatabase -RunFlywayAndJpaValidation $migration `
    -ExpectedVersions $expectedVersions
if (-not $state.Created -or $state.CreateCalls -ne 1 -or
    $state.MigrationCalls -ne 1 -or $bootstrap.Schema -cne 'bingo_qa_test' -or
    $bootstrap.CurrentFlywayVersion -cne '152.1') {
    throw 'Mocked first-time bootstrap did not create only the isolated schema and validate migrations.'
}

$resumeState = @{ MigrationStarted = $false; CreateCalls = 0; MigrationCalls = 0 }
$resumeAdminQuery = {
    param([string]$Sql)
    if ($Sql -match 'SELECT @@port') {
        return "3306`tEQUAR-DELL-XPS1`troot@localhost`tutf8mb4`tutf8mb4_0900_ai_ci`t0`t0"
    }
    if ($Sql -match 'information_schema\.schemata') {
        return ($beforeSchemas + @("bingo_qa_test`tutf8mb4`tutf8mb4_0900_ai_ci"))
    }
    if ($Sql -match 'information_schema\.tables') { return "0`t0`t0`t0" }
    if ($Sql -match 'FROM mysql\.user') { return "bingo_qa_test_runner`t127.0.0.1`tN" }
    if ($Sql -match 'SHOW GRANTS FOR') { return $validApplicationGrants }
    throw 'Mock resume administrator query received an unexpected statement.'
}.GetNewClosure()
$resumeApplicationQuery = {
    param([string]$Sql)
    if ($Sql -match 'SELECT DATABASE\(\)') {
        return "bingo_qa_test`tbingo_qa_test_runner@127.0.0.1`tEQUAR-DELL-XPS1`t3306`tNONE"
    }
    if ($Sql -match 'SHOW GRANTS FOR CURRENT_USER') { return $validApplicationGrants }
    if ($Sql -match 'flyway_schema_history') {
        if (-not $resumeState.MigrationStarted) { throw 'Flyway history was read before resume migrations ran.' }
        return $validHistory
    }
    throw 'Mock resume application query received an unexpected statement.'
}.GetNewClosure()
$resumeCreate = { throw 'Empty-schema resume attempted database creation.' }.GetNewClosure()
$resumeMigration = {
    if ($resumeState.CreateCalls -ne 0 -or $resumeState.MigrationCalls -ne 0) {
        throw 'Resume attempted database DDL or repeated migrations.'
    }
    $resumeState.MigrationCalls++
    $resumeState.MigrationStarted = $true
    return [pscustomobject]@{ StartupVerified = $true; JpaValidationVerified = $true }
}.GetNewClosure()
$resumed = Invoke-AndroidTestFirstTimeDatabaseBootstrap `
    -AdminUsername 'root' -ApplicationUsername 'bingo_qa_test_runner' `
    -AdminQueryInvoker $resumeAdminQuery -ApplicationQueryInvoker $resumeApplicationQuery `
    -CreateDatabase $resumeCreate -RunFlywayAndJpaValidation $resumeMigration `
    -ExpectedVersions $expectedVersions -ResumeEmptySchema
if (-not $resumed.ResumedExistingSchema -or $resumeState.CreateCalls -ne 0 -or
    $resumeState.MigrationCalls -ne 1 -or $resumed.CurrentFlywayVersion -cne '152.1') {
    throw 'Guarded resume did not migrate the existing empty schema without creation.'
}

$unexpectedObjectMigrationCalls = 0
$unexpectedObjectAdminQuery = {
    param([string]$Sql)
    if ($Sql -match 'SELECT @@port') {
        return "3306`tEQUAR-DELL-XPS1`troot@localhost`tutf8mb4`tutf8mb4_0900_ai_ci`t0`t0"
    }
    if ($Sql -match 'information_schema\.schemata') {
        return ($beforeSchemas + @("bingo_qa_test`tutf8mb4`tutf8mb4_0900_ai_ci"))
    }
    if ($Sql -match 'information_schema\.tables') { return "1`t0`t0`t0" }
    throw 'Resume queried beyond a nonempty target object inventory.'
}.GetNewClosure()
$unexpectedObjectBlocked = $false
try {
    Invoke-AndroidTestFirstTimeDatabaseBootstrap `
        -AdminUsername 'root' -ApplicationUsername 'bingo_qa_test_runner' `
        -AdminQueryInvoker $unexpectedObjectAdminQuery -ApplicationQueryInvoker $resumeApplicationQuery `
        -CreateDatabase { throw 'Resume attempted database creation.' } `
        -RunFlywayAndJpaValidation { $unexpectedObjectMigrationCalls++ } `
        -ExpectedVersions $expectedVersions -ResumeEmptySchema | Out-Null
} catch {
    $unexpectedObjectBlocked = $_.Exception.Message -match 'unexpected tables/views, routines, triggers, or events'
}
if (-not $unexpectedObjectBlocked -or $unexpectedObjectMigrationCalls -ne 0) {
    throw 'Resume did not reject unexpected database objects before any migration.'
}

$blockedState = @{ CreateCalls = 0; Created = $false }
$existingSchemaAdminQuery = {
    param([string]$Sql)
    if ($Sql -match 'SELECT @@port') {
        return "3306`tEQUAR-DELL-XPS1`troot@localhost`tutf8mb4`tutf8mb4_0900_ai_ci`t0`t0"
    }
    if ($Sql -match 'SHOW GRANTS FOR CURRENT_USER') {
        return "GRANT ALL PRIVILEGES ON *.* TO 'root'@'localhost' WITH GRANT OPTION"
    }
    if ($Sql -match 'information_schema\.schemata') {
        return $afterSchemas
    }
    throw 'Existing-schema refusal queried beyond the initial database inventory.'
}.GetNewClosure()
Assert-Throws {
    Invoke-AndroidTestFirstTimeDatabaseBootstrap `
        -AdminUsername 'root' -ApplicationUsername 'bingo_qa_test_runner' `
        -AdminQueryInvoker $existingSchemaAdminQuery -ApplicationQueryInvoker $applicationQuery `
        -CreateDatabase { $blockedState.CreateCalls++ } -RunFlywayAndJpaValidation $migration `
        -ExpectedVersions $expectedVersions
} 'First-time bootstrap did not refuse an existing functional QA schema.'
if ($blockedState.CreateCalls -ne 0) { throw 'Existing-schema refusal issued database DDL.' }

$failureState = @{ Created = $false; CreateCalls = 0; MigrationCalls = 0 }
$failureAdminQuery = {
    param([string]$Sql)
    if ($Sql -match 'SELECT @@port') {
        return "3306`tEQUAR-DELL-XPS1`troot@localhost`tutf8mb4`tutf8mb4_0900_ai_ci`t0`t0"
    }
    if ($Sql -match 'SHOW GRANTS FOR CURRENT_USER') {
        return "GRANT ALL PRIVILEGES ON *.* TO 'root'@'localhost' WITH GRANT OPTION"
    }
    if ($Sql -match 'information_schema\.schemata') {
        if ($failureState.Created) { return $afterSchemas }
        return $beforeSchemas
    }
    if ($Sql -match 'FROM mysql\.user') {
        return "bingo_qa_test_runner`t127.0.0.1`tN"
    }
    if ($Sql -match 'SHOW GRANTS FOR') { return $validApplicationGrants }
    throw 'Mock migration-failure administrator query received an unexpected statement.'
}.GetNewClosure()
$failureApplicationQuery = {
    param([string]$Sql)
    if ($Sql -match 'SELECT DATABASE\(\)') {
        return "bingo_qa_test`tbingo_qa_test_runner@127.0.0.1`tEQUAR-DELL-XPS1`t3306`tNONE"
    }
    if ($Sql -match 'SHOW GRANTS FOR CURRENT_USER') { return $validApplicationGrants }
    throw 'Mock migration-failure application query received an unexpected statement.'
}.GetNewClosure()
$failureCreate = {
    param([string]$Sql)
    $failureState.CreateCalls++
    $failureState.Created = $true
}.GetNewClosure()
$failedMigration = {
    $failureState.MigrationCalls++
    return [pscustomobject]@{ StartupVerified = $false; JpaValidationVerified = $false }
}.GetNewClosure()
Assert-Throws {
    Invoke-AndroidTestFirstTimeDatabaseBootstrap `
        -AdminUsername 'root' -ApplicationUsername 'bingo_qa_test_runner' `
        -AdminQueryInvoker $failureAdminQuery -ApplicationQueryInvoker $failureApplicationQuery `
        -CreateDatabase $failureCreate -RunFlywayAndJpaValidation $failedMigration `
        -ExpectedVersions $expectedVersions
} 'A failed Flyway/Hibernate startup was accepted.'
if (-not $failureState.Created -or $failureState.CreateCalls -ne 1 -or
    $failureState.MigrationCalls -ne 1) {
    throw 'A post-create migration failure unexpectedly retried or removed the isolated database.'
}

Write-Output 'PASS: isolated first-time bootstrap and guarded empty-schema resume policy/workflow.'
