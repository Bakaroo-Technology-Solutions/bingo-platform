[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$credentialModule = Join-Path $PSScriptRoot 'LocalQaReadOnlyCredentialStore.psm1'
Import-Module $credentialModule -Force
Import-Module (Join-Path $PSScriptRoot 'AndroidTestBackendPolicy.psm1') -Force
Import-Module (Join-Path $PSScriptRoot 'LocalQaMySqlClient.psm1') -Force

function Get-LocalQaGeneratedPassword {
    param(
        [Parameter(Mandatory)][string[]]$Output,
        [Parameter(Mandatory)][string]$Username
    )
    foreach ($line in $Output) {
        $separator = $line.IndexOf([char]9)
        if ($separator -gt 0) {
            $identity = $line.Substring(0, $separator)
            if ($identity -match ('^' + [regex]::Escape($Username) + '@127\.0\.0\.1$')) {
                return $line.Substring($separator + 1)
            }
        }
    }
    return $null
}

function Get-LocalQaAdminText {
    param(
        [Parameter(Mandatory)][string]$Username,
        [Parameter(Mandatory)][string]$Sql,
        [Parameter(Mandatory)][securestring]$Password
    )
    $result = Invoke-LocalQaMySqlQuery -ExecutablePath $script:mysql.Source `
        -Username $Username -Database 'mysql' -Sql $Sql -Password $Password
    if ($result.ExitCode -ne 0) {
        throw (Format-LocalQaMySqlFailure -Result $result `
            -Context 'Local MySQL administrator query failed; the read-only query was not accepted')
    }
    return $result.Output
}

$listeners = @(
    Get-NetTCPConnection -LocalPort 3306 -State Listen -ErrorAction SilentlyContinue |
        Select-Object LocalAddress, LocalPort, OwningProcess -Unique
)
if ($listeners.Count -ne 1 -or $listeners[0].LocalAddress -cne '127.0.0.1') {
    throw 'Refusing account provisioning: MySQL must have exactly one listener on 127.0.0.1:3306.'
}

$service = Get-CimInstance Win32_Service -Filter "Name='MySQL80'" -ErrorAction SilentlyContinue
$serviceProcess = if ($null -ne $service) {
    Get-CimInstance Win32_Process -Filter "ProcessId=$([int]$service.ProcessId)" -ErrorAction SilentlyContinue
} else { $null }
$process = Get-CimInstance Win32_Process -Filter "ProcessId=$([int]$listeners[0].OwningProcess)" `
    -ErrorAction SilentlyContinue
if ($null -eq $service -or $null -eq $serviceProcess -or $null -eq $process) {
    throw 'Refusing account provisioning: local MySQL80 service or listener process identity is unavailable.'
}
$serviceIdentity = $null
try {
    $serviceIdentity = Assert-AndroidTestLocalMysqlServiceIdentity `
        -ListenerAddress ([string]$listeners[0].LocalAddress) `
        -ListenerProcessId ([int]$listeners[0].OwningProcess) `
        -ListenerProcessName ([string]$process.Name) `
        -ListenerParentProcessId ([int]$process.ParentProcessId) `
        -ServiceName ([string]$service.Name) `
        -ServiceState ([string]$service.State) `
        -ServiceProcessId ([int]$service.ProcessId) `
        -ServiceProcessName ([string]$serviceProcess.Name) `
        -ServicePathName ([string]$service.PathName)
} catch {
    throw "Refusing account provisioning: $($_.Exception.Message)"
}
$activeConfig = $serviceIdentity.ActiveConfigPath

$mysql = Get-Command mysql.exe -ErrorAction Stop
$script:mysql = $mysql
Write-Host "Verified local MySQL service: $($service.Name); listener PID: $($listeners[0].OwningProcess); service PID: $($service.ProcessId); config: $activeConfig; listener: 127.0.0.1:3306."
$adminUsername = Read-Host 'Local MySQL administrator username (blank selects root)'
if ([string]::IsNullOrWhiteSpace($adminUsername)) { $adminUsername = 'root' }
if ($adminUsername -notmatch '^[A-Za-z0-9_]+$') {
    throw 'MySQL administrator username contains unsupported characters.'
}
$adminSecurePassword = Read-Host 'Enter the local MySQL administrator password' -AsSecureString
if ($adminSecurePassword.Length -eq 0) { throw 'Administrator password was empty; no database change was attempted.' }

$definitions = Get-LocalQaReadOnlyCredentialDefinitions
$store = Get-LocalQaReadOnlyCredentialStore
$securePasswords = @{}
$passwordsToDispose = [System.Collections.Generic.List[securestring]]::new()
try {
    $serverIdentity = Get-LocalQaAdminText -Username $adminUsername `
        -Sql 'SELECT @@hostname,@@port,CURRENT_USER()' -Password $adminSecurePassword
    if ($serverIdentity.Count -ne 1) {
        throw 'The local MySQL server identity could not be verified.'
    }
    $serverParts = $serverIdentity[0].Split([char]9)
    if ($serverParts.Count -ne 3 -or [string]::IsNullOrWhiteSpace($serverParts[0]) -or
        $serverParts[1] -cne '3306' -or $serverParts[2] -notmatch '^[A-Za-z0-9_]+@(localhost|127\.0\.0\.1)$') {
        throw 'Authenticated administrator identity is not the verified local MySQL target.'
    }

    $schemas = @(Get-LocalQaAdminText -Username $adminUsername -Sql `
        "SELECT schema_name FROM information_schema.schemata WHERE schema_name IN ('bingo_qa_test','bingo_qa_maven_test') ORDER BY schema_name" `
        -Password $adminSecurePassword)
    if (($schemas -join ',') -cne 'bingo_qa_maven_test,bingo_qa_test') {
        throw 'One or both approved QA schemas are absent; no account was created.'
    }

    $accounts = @(Get-LocalQaAdminText -Username $adminUsername -Sql `
        "SELECT User,Host,account_locked FROM mysql.user WHERE User IN ('bingo_qa_functional_ro','bingo_qa_maven_ro') AND Host='127.0.0.1' ORDER BY User" `
        -Password $adminSecurePassword)
    $accountByLane = @{}
    foreach ($lane in @('Functional', 'Maven')) {
        $definition = $definitions[$lane]
        $matches = @(
            $accounts | Where-Object {
                $parts = ([string]$_).Split([char]9)
                $parts.Count -eq 3 -and $parts[0] -ceq $definition.Username
            }
        )
        if ($matches.Count -gt 1) { throw "Multiple exact MySQL account rows were returned for $lane." }
        $accountByLane[$lane] = if ($matches.Count -eq 1) { [string]$matches[0] } else { $null }

        $stored = $store.credentials.Contains($lane)
        if ($null -eq $accountByLane[$lane] -and $stored) {
            throw "A protected $lane credential exists but its exact database account is absent; refusing replacement or account mutation."
        }
        if ($null -ne $accountByLane[$lane]) {
            $parts = $accountByLane[$lane].Split([char]9)
            if ($parts[2] -cne 'N') {
                throw "The existing $lane read-only account is locked; no account setting was changed."
            }
            $grantResult = Get-LocalQaAdminText -Username $adminUsername `
                -Sql "SHOW GRANTS FOR '$($definition.Username)'@'127.0.0.1'" `
                -Password $adminSecurePassword
            $null = Assert-AndroidTestReadonlyGrants -Grants $grantResult `
                -Schema $definition.Schema -Username $definition.Username `
                -AuthenticatedHost '127.0.0.1' -CurrentRole 'NONE'
            if ($stored) {
                $securePasswords[$lane] = Get-LocalQaReadOnlyCredentialSecureString -Lane $lane -Store $store
                $passwordsToDispose.Add($securePasswords[$lane])
            } else {
                $securePasswords[$lane] = Read-Host "Enter the existing $lane read-only account password (masked)" -AsSecureString
                if ($securePasswords[$lane].Length -eq 0) {
                    throw "The existing $lane account password was empty; no database change was attempted."
                }
                $passwordsToDispose.Add($securePasswords[$lane])
            }
        }
    }

    foreach ($lane in @('Functional', 'Maven')) {
        if ($null -ne $accountByLane[$lane]) { continue }
        $definition = $definitions[$lane]
        $createSql = "CREATE USER '$($definition.Username)'@'127.0.0.1' IDENTIFIED BY RANDOM PASSWORD; GRANT SELECT ON $($definition.Schema).* TO '$($definition.Username)'@'127.0.0.1';"
        $createResult = Invoke-LocalQaMySqlQuery -ExecutablePath $script:mysql.Source `
            -Username $adminUsername -Database 'mysql' -Sql $createSql -Password $adminSecurePassword
        $generatedPassword = Get-LocalQaGeneratedPassword -Output $createResult.Output -Username $definition.Username
        if ($createResult.ExitCode -ne 0) {
            if (-not [string]::IsNullOrWhiteSpace($generatedPassword)) {
                $securePasswords[$lane] = ConvertTo-SecureString -String $generatedPassword -AsPlainText -Force
                $generatedPassword = $null
                $passwordsToDispose.Add($securePasswords[$lane])
                Add-LocalQaReadOnlyCredential -Lane $lane -Password $securePasswords[$lane] -Store $store
                Save-LocalQaReadOnlyCredentialStore -Store $store
            }
            $failure = Format-LocalQaMySqlFailure -Result $createResult `
                -Context "MySQL account creation or scoped grant failed for the $lane lane; inspect database state before retrying"
            if ($securePasswords.ContainsKey($lane)) {
                $failure += '; any generated credential was DPAPI-protected locally, and no retry or grant repair was attempted'
            }
            $createResult = $null
            throw $failure
        }
        if ([string]::IsNullOrWhiteSpace($generatedPassword)) {
            $createResult = $null
            throw "MySQL returned success without a generated credential for the new $lane account; inspect the local DBA state before retrying."
        }
        $securePasswords[$lane] = ConvertTo-SecureString -String $generatedPassword -AsPlainText -Force
        $generatedPassword = $null
        $passwordsToDispose.Add($securePasswords[$lane])
        $createResult = $null

        $grantResult = Get-LocalQaAdminText -Username $adminUsername `
            -Sql "SHOW GRANTS FOR '$($definition.Username)'@'127.0.0.1'" `
            -Password $adminSecurePassword
        $null = Assert-AndroidTestReadonlyGrants -Grants $grantResult `
            -Schema $definition.Schema -Username $definition.Username `
            -AuthenticatedHost '127.0.0.1' -CurrentRole 'NONE'
        Add-LocalQaReadOnlyCredential -Lane $lane -Password $securePasswords[$lane] -Store $store
        Save-LocalQaReadOnlyCredentialStore -Store $store
    }

    foreach ($lane in @('Functional', 'Maven')) {
        $definition = $definitions[$lane]
        $identityResult = Invoke-LocalQaMySqlQuery -ExecutablePath $script:mysql.Source `
            -Username $definition.Username -Database $definition.Schema `
            -Sql 'SELECT DATABASE(),CURRENT_USER(),@@hostname,@@port,CURRENT_ROLE()' `
            -Password $securePasswords[$lane]
        if ($identityResult.ExitCode -ne 0) {
            throw (Format-LocalQaMySqlFailure -Result $identityResult `
                -Context "Authenticated $lane read-only account login failed")
        }
        if ($identityResult.Output.Count -ne 1) {
            throw "Authenticated $lane read-only account returned an unexpected identity result."
        }
        $identityParts = $identityResult.Output[0].Split([char]9)
        $currentUser = "$($definition.Username)@127.0.0.1"
        if ($identityParts.Count -ne 5 -or $identityParts[0] -cne $definition.Schema -or
            $identityParts[1] -cne $currentUser -or $identityParts[2] -cne $serverParts[0] -or
            $identityParts[3] -cne '3306' -or $identityParts[4] -cne 'NONE') {
            throw "Authenticated $lane identity, schema, server, or role did not match the exact approved target."
        }
        $grantResult = Invoke-LocalQaMySqlQuery -ExecutablePath $script:mysql.Source `
            -Username $definition.Username -Database $definition.Schema `
            -Sql 'SHOW GRANTS FOR CURRENT_USER()' -Password $securePasswords[$lane]
        if ($grantResult.ExitCode -ne 0) {
            throw (Format-LocalQaMySqlFailure -Result $grantResult `
                -Context "Could not inspect the authenticated $lane account grants")
        }
        $null = Assert-AndroidTestReadonlyGrants -Grants $grantResult.Output `
            -Schema $definition.Schema -Username $definition.Username `
            -AuthenticatedHost '127.0.0.1' -CurrentRole $identityParts[4]
        $historyResult = Invoke-LocalQaMySqlQuery -ExecutablePath $script:mysql.Source `
            -Username $definition.Username -Database $definition.Schema `
            -Sql 'SELECT COUNT(*) FROM flyway_schema_history' -Password $securePasswords[$lane]
        if ($historyResult.ExitCode -ne 0) {
            throw (Format-LocalQaMySqlFailure -Result $historyResult `
                -Context "The $lane account could not read its designated Flyway history")
        }
        if ($historyResult.Output.Count -ne 1 -or $historyResult.Output[0] -notmatch '^\d+$') {
            throw "The $lane account returned malformed designated Flyway history data."
        }
        Write-Host "Verified $lane read-only account against $($definition.Schema): authenticated identity, exact schema, CURRENT_ROLE=NONE, scoped SELECT grants, and Flyway history SELECT."
    }

    foreach ($lane in @('Functional', 'Maven')) {
        if (-not $store.credentials.Contains($lane)) {
            Add-LocalQaReadOnlyCredential -Lane $lane -Password $securePasswords[$lane] -Store $store
        }
    }
    Save-LocalQaReadOnlyCredentialStore -Store $store
    $null = Import-LocalQaReadOnlyCredentials
    Write-Host 'Both dedicated verifier credentials are DPAPI-protected for this Windows account and loaded into this process only.'
} finally {
    $adminSecurePassword.Dispose()
    foreach ($password in $passwordsToDispose) {
        if ($null -ne $password) { $password.Dispose() }
    }
    $generatedPassword = $null
    $securePasswords.Clear()
    $store = $null
}
