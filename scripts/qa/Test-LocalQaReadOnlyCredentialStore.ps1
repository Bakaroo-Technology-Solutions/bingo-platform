$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$oldLocalAppData = $env:LOCALAPPDATA
$runId = [Guid]::NewGuid().ToString('N')
$testRoot = Join-Path $oldLocalAppData "BingoPlatform\QA-StoreTest-$runId"
$securePassword = $null
$environmentNames = @(
    'BINGO_QA_READONLY_MYSQL_URL',
    'BINGO_QA_READONLY_MYSQL_USERNAME',
    'BINGO_QA_READONLY_MYSQL_PASSWORD',
    'BINGO_QA_MAVEN_READONLY_MYSQL_URL',
    'BINGO_QA_MAVEN_READONLY_MYSQL_USERNAME',
    'BINGO_QA_MAVEN_READONLY_MYSQL_PASSWORD'
)
$sensitiveEnvironmentNames = @($environmentNames + 'MYSQL_PWD')
$oldEnvironment = @{}
foreach ($name in $sensitiveEnvironmentNames) {
    $oldEnvironment[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
}

try {
    $env:LOCALAPPDATA = $testRoot
    Import-Module (Join-Path $PSScriptRoot 'LocalQaReadOnlyCredentialStore.psm1') -Force
    $store = Get-LocalQaReadOnlyCredentialStore
    $syntheticPassword = 'synthetic-only-' + $runId
    $securePassword = ConvertTo-SecureString $syntheticPassword -AsPlainText -Force
    Add-LocalQaReadOnlyCredential -Lane Functional -Password $securePassword -Store $store
    Add-LocalQaReadOnlyCredential -Lane Maven -Password $securePassword -Store $store
    try {
        Add-LocalQaReadOnlyCredential -Lane Functional -Password $securePassword -Store $store
        throw 'Credential store allowed replacing an existing lane.'
    } catch {
        if ($_.Exception.Message -notmatch 'Refusing to replace') { throw }
    }

    Save-LocalQaReadOnlyCredentialStore -Store $store
    $storePath = Get-LocalQaReadOnlyCredentialStorePath
    $storedText = Get-Content -LiteralPath $storePath -Raw
    if ($storedText.Contains($syntheticPassword)) {
        throw 'Credential store contains a plaintext synthetic password.'
    }

    $loadedStore = Get-LocalQaReadOnlyCredentialStore
    foreach ($lane in @('Functional', 'Maven')) {
        $roundTrip = Get-LocalQaReadOnlyCredentialSecureString -Lane $lane -Store $loadedStore
        $pointer = [IntPtr]::Zero
        try {
            $pointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($roundTrip)
            $actual = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($pointer)
            if ($actual -cne $syntheticPassword) {
                throw "$lane protected credential did not round-trip under the current Windows account."
            }
        } finally {
            if ($pointer -ne [IntPtr]::Zero) {
                [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($pointer)
            }
            $roundTrip.Dispose()
        }
    }

    $null = Import-LocalQaReadOnlyCredentials
    foreach ($name in $environmentNames) {
        if ([string]::IsNullOrWhiteSpace([Environment]::GetEnvironmentVariable($name, 'Process'))) {
            throw 'Protected credentials were not imported into the current PowerShell process.'
        }
    }

    $env:MYSQL_PWD = 'synthetic-mysql-pwd-' + $runId
    $suspendedEnvironment = Suspend-LocalQaReadOnlyCredentialEnvironment
    if (@($sensitiveEnvironmentNames | Where-Object {
        -not [string]::IsNullOrWhiteSpace([Environment]::GetEnvironmentVariable($_, 'Process'))
    }).Count -ne 0) {
        throw 'Read-only verifier credentials were not removed from a child-process environment.'
    }
    Restore-LocalQaReadOnlyCredentialEnvironment -SavedEnvironment $suspendedEnvironment
    if ($env:MYSQL_PWD -cne ('synthetic-mysql-pwd-' + $runId)) {
        throw 'Credential environment restoration did not preserve the synthetic MYSQL_PWD value.'
    }
    $modulePath = Join-Path $PSScriptRoot 'LocalQaReadOnlyCredentialStore.psm1'
    $escapedModulePath = $modulePath.Replace("'", "''")
    $childCommand = @"
`$ErrorActionPreference = 'Stop'
`$names = @('$($sensitiveEnvironmentNames -join "','")')
`$credentialNames = @('$($environmentNames -join "','")')
if (@(`$names | Where-Object { -not [string]::IsNullOrWhiteSpace([Environment]::GetEnvironmentVariable(`$_, 'Process')) }).Count -ne 0) {
    throw 'Parent read-only verifier credentials leaked into the fresh process.'
}
Import-Module '$escapedModulePath' -Force
`$null = Import-LocalQaReadOnlyCredentials
if (@(`$credentialNames | Where-Object { [string]::IsNullOrWhiteSpace([Environment]::GetEnvironmentVariable(`$_, 'Process')) }).Count -ne 0) {
    throw 'Fresh process did not load protected verifier credentials.'
}
Write-Output 'FRESH_PROCESS_CREDENTIAL_LOAD_PASS'
"@
    Restore-LocalQaReadOnlyCredentialEnvironment -SavedEnvironment $suspendedEnvironment
    foreach ($name in $sensitiveEnvironmentNames) {
        [Environment]::SetEnvironmentVariable($name, $null, 'Process')
    }
    $powershell = Get-Command powershell.exe -ErrorAction Stop
    $childOutput = @(& $powershell.Source -NoProfile -NonInteractive -ExecutionPolicy Bypass -Command $childCommand 2>&1)
    if ($LASTEXITCODE -ne 0 -or
        ($childOutput -join "`n") -notmatch 'FRESH_PROCESS_CREDENTIAL_LOAD_PASS' -or
        ($childOutput -join "`n").Contains($syntheticPassword)) {
        throw 'Fresh PowerShell process failed protected credential loading or exposed a verifier value.'
    }
    Write-Host 'PASS: current-user DPAPI protection, no plaintext persistence, duplicate protection, and process-scoped import.'
} finally {
    foreach ($name in $sensitiveEnvironmentNames) {
        [Environment]::SetEnvironmentVariable($name, $oldEnvironment[$name], 'Process')
    }
    $env:LOCALAPPDATA = $oldLocalAppData
    if ($null -ne $securePassword) { $securePassword.Dispose() }
    $securePassword = $null
    $loadedStore = $null
    $store = $null
    if (Test-Path -LiteralPath $testRoot -PathType Container) {
        Remove-Item -LiteralPath $testRoot -Recurse -Force
    }
}
