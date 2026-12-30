[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$credentialModule = Join-Path $PSScriptRoot 'LocalQaReadOnlyCredentialStore.psm1'
Import-Module $credentialModule -Force
Import-Module (Join-Path $PSScriptRoot 'AndroidTestBackendPolicy.psm1') -Force
Import-Module (Join-Path $PSScriptRoot 'LocalQaMySqlClient.psm1') -Force
Import-Module (Join-Path $PSScriptRoot 'LocalQaReadOnlyAccountProvisioning.psm1') -Force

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
if ($adminSecurePassword.Length -eq 0) {
    $adminSecurePassword.Dispose()
    throw 'Administrator password was empty; no database change was attempted.'
}

$store = $null
$mysqlExecutablePath = $script:mysql.Source
$mysqlQueryCommand = Get-Command Invoke-LocalQaMySqlQuery -CommandType Function -ErrorAction Stop
$credentialGetterCommand = Get-Command Get-LocalQaReadOnlyCredentialSecureString -CommandType Function -ErrorAction Stop
$credentialAdderCommand = Get-Command Add-LocalQaReadOnlyCredential -CommandType Function -ErrorAction Stop
$credentialSaverCommand = Get-Command Save-LocalQaReadOnlyCredentialStore -CommandType Function -ErrorAction Stop
$readHostCommand = Get-Command Read-Host -CommandType Cmdlet,Function -ErrorAction Stop
$grantValidatorCommand = Get-Command Assert-AndroidTestReadonlyGrants -CommandType Function -ErrorAction Stop
try {
    $definitions = Get-LocalQaReadOnlyCredentialDefinitions
    $store = Get-LocalQaReadOnlyCredentialStore
    $queryInvoker = {
        param($Context, $Username, $Database, $Sql, $Password)
        & $mysqlQueryCommand -ExecutablePath $mysqlExecutablePath -Username $Username `
            -Database $Database -Sql $Sql -Password $Password
    }.GetNewClosure()
    $existingCredentialProvider = {
        param($Context, $Lane, $WasStored, $CredentialStore)
        if ($WasStored) {
            & $credentialGetterCommand -Lane $Lane -Store $CredentialStore
        } else {
            & $readHostCommand "Enter the existing $Lane read-only account password (masked)" -AsSecureString
        }
    }.GetNewClosure()
    $credentialPersistor = {
        param($Context, $Lane, $Password, $CredentialStore)
        & $credentialAdderCommand -Lane $Lane -Password $Password -Store $CredentialStore
        & $credentialSaverCommand -Store $CredentialStore
    }.GetNewClosure()
    $grantValidator = {
        param($Context, $Grants, $Schema, $Username, $AuthenticatedHost, $CurrentRole)
        & $grantValidatorCommand -Grants @($Grants) -Schema $Schema `
            -Username $Username -AuthenticatedHost $AuthenticatedHost -CurrentRole $CurrentRole
    }.GetNewClosure()
    $workflow = Invoke-LocalQaReadOnlyAccountProvisioning `
        -AdminUsername $adminUsername -AdminPassword $adminSecurePassword `
        -Definitions $definitions -CredentialStore $store -QueryInvoker $queryInvoker `
        -ExistingCredentialProvider $existingCredentialProvider `
        -CredentialPersistor $credentialPersistor -GrantValidator $grantValidator `
        -Context $null
    $null = Import-LocalQaReadOnlyCredentials
    foreach ($lane in $workflow.VerifiedLanes) {
        $definition = $definitions[$lane]
        Write-Host "Verified $lane read-only account against $($definition.Schema): authenticated identity, exact schema, CURRENT_ROLE=NONE, scoped SELECT grants, and Flyway history SELECT."
    }
    Write-Host 'Both dedicated verifier credentials are DPAPI-protected for this Windows account and loaded into this process only.'
} finally {
    $adminSecurePassword.Dispose()
    $store = $null
}
