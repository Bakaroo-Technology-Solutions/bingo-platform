Set-StrictMode -Version Latest

$script:ReadOnlyCredentialDefinitions = [ordered]@{
    Functional = [ordered]@{
        EnvironmentPrefix = 'BINGO_QA_READONLY_MYSQL'
        Username = 'bingo_qa_functional_ro'
        Schema = 'bingo_qa_test'
        Url = 'jdbc:mysql://127.0.0.1:3306/bingo_qa_test?createDatabaseIfNotExist=false&serverTimezone=UTC'
    }
    Maven = [ordered]@{
        EnvironmentPrefix = 'BINGO_QA_MAVEN_READONLY_MYSQL'
        Username = 'bingo_qa_maven_ro'
        Schema = 'bingo_qa_maven_test'
        Url = 'jdbc:mysql://127.0.0.1:3306/bingo_qa_maven_test?createDatabaseIfNotExist=false&serverTimezone=UTC'
    }
}

function Get-LocalQaReadOnlyCredentialDefinitions {
    [CmdletBinding()]
    param()
    return $script:ReadOnlyCredentialDefinitions
}

function Get-LocalQaReadOnlyCredentialStorePath {
    [CmdletBinding()]
    param()
    if ([string]::IsNullOrWhiteSpace($env:LOCALAPPDATA)) {
        throw 'Windows LOCALAPPDATA is required for the protected QA credential store.'
    }
    $profileRoot = [System.IO.Path]::GetFullPath($env:USERPROFILE).TrimEnd('\') + '\'
    $localAppDataPath = [System.IO.Path]::GetFullPath($env:LOCALAPPDATA)
    if ($localAppDataPath.StartsWith('\\') -or
        -not $localAppDataPath.StartsWith($profileRoot, [StringComparison]::OrdinalIgnoreCase)) {
        throw 'The QA credential store must remain under the current local Windows profile.'
    }
    return Join-Path $env:LOCALAPPDATA 'BingoPlatform\QA\local-readonly-mysql.json'
}

function Get-LocalQaReadOnlyCredentialStore {
    [CmdletBinding()]
    param()

    $path = Get-LocalQaReadOnlyCredentialStorePath
    if (-not (Test-Path -LiteralPath $path -PathType Leaf)) {
        return [ordered]@{
            schemaVersion = 1
            ownerSid = [System.Security.Principal.WindowsIdentity]::GetCurrent().User.Value
            credentials = [ordered]@{}
        }
    }

    try {
        $document = Get-Content -LiteralPath $path -Raw | ConvertFrom-Json
    } catch {
        throw 'Protected QA credential store could not be parsed.'
    }
    $currentSid = [System.Security.Principal.WindowsIdentity]::GetCurrent().User.Value
    if ([int]$document.schemaVersion -ne 1 -or [string]$document.ownerSid -cne $currentSid) {
        throw 'Protected QA credential store belongs to a different account or version.'
    }

    $credentials = [ordered]@{}
    foreach ($property in $document.credentials.PSObject.Properties) {
        $credentials[$property.Name] = [ordered]@{
            username = [string]$property.Value.username
            url = [string]$property.Value.url
            encryptedPassword = [string]$property.Value.encryptedPassword
        }
    }
    return [ordered]@{
        schemaVersion = 1
        ownerSid = $currentSid
        credentials = $credentials
    }
}

function Assert-LocalQaReadOnlyCredentialStoreAcl {
    param(
        [Parameter(Mandatory)][string]$Path,
        [Parameter(Mandatory)][ValidateSet('Directory', 'File')][string]$Kind
    )

    $currentSid = [System.Security.Principal.WindowsIdentity]::GetCurrent().User
    $acl = Get-Acl -LiteralPath $Path
    $ownerAccount = [System.Security.Principal.NTAccount]::new($acl.Owner)
    $ownerSid = $ownerAccount.Translate([System.Security.Principal.SecurityIdentifier]).Value
    if ($ownerSid -cne $currentSid.Value) {
        throw 'The protected QA credential store is not owned by the current Windows account.'
    }

    $writeRights = [System.Security.AccessControl.FileSystemRights]::WriteData `
        -bor [System.Security.AccessControl.FileSystemRights]::AppendData `
        -bor [System.Security.AccessControl.FileSystemRights]::Delete `
        -bor [System.Security.AccessControl.FileSystemRights]::WriteAttributes `
        -bor [System.Security.AccessControl.FileSystemRights]::WriteExtendedAttributes `
        -bor [System.Security.AccessControl.FileSystemRights]::ChangePermissions `
        -bor [System.Security.AccessControl.FileSystemRights]::TakeOwnership
    $trustedSids = @(
        $currentSid.Value,
        [System.Security.Principal.SecurityIdentifier]::new('S-1-5-18').Value,
        [System.Security.Principal.SecurityIdentifier]::new('S-1-5-32-544').Value
    )
    foreach ($rule in $acl.Access) {
        if ($rule.AccessControlType -ne [System.Security.AccessControl.AccessControlType]::Allow) { continue }
        $ruleSid = $rule.IdentityReference.Translate(
            [System.Security.Principal.SecurityIdentifier]
        ).Value
        if ($ruleSid -notin $trustedSids -and
            ([System.Security.AccessControl.FileSystemRights]$rule.FileSystemRights -band $writeRights) -ne 0) {
            throw 'The protected QA credential store grants write access to an untrusted principal.'
        }
    }
    $ownerRules = @(
        $acl.Access | Where-Object {
            $_.AccessControlType -eq [System.Security.AccessControl.AccessControlType]::Allow -and
            $_.IdentityReference.Translate([System.Security.Principal.SecurityIdentifier]).Value -ceq $currentSid.Value
        }
    )
    $requiredRights = [System.Security.AccessControl.FileSystemRights]::Modify
    if (@($ownerRules | Where-Object {
        ([System.Security.AccessControl.FileSystemRights]$_.FileSystemRights -band $requiredRights) -eq $requiredRights
    }).Count -eq 0) {
        throw 'The current Windows account lacks modify access to the protected QA credential store.'
    }
}

function Save-LocalQaReadOnlyCredentialStore {
    [CmdletBinding()]
    param([Parameter(Mandatory)][System.Collections.IDictionary]$Store)

    $path = Get-LocalQaReadOnlyCredentialStorePath
    $directory = Split-Path -Parent $path
    if (-not (Test-Path -LiteralPath $directory -PathType Container)) {
        New-Item -ItemType Directory -Path $directory -Force | Out-Null
    }
    Assert-LocalQaReadOnlyCredentialStoreAcl -Path $directory -Kind Directory

    $temporaryPath = Join-Path $directory ('.local-readonly-mysql-' + [Guid]::NewGuid().ToString('N') + '.tmp')
    $json = $Store | ConvertTo-Json -Depth 5
    try {
        [System.IO.File]::WriteAllText(
            $temporaryPath,
            $json + [Environment]::NewLine,
            [System.Text.UTF8Encoding]::new($false)
        )
        Assert-LocalQaReadOnlyCredentialStoreAcl -Path $temporaryPath -Kind File
        Move-Item -LiteralPath $temporaryPath -Destination $path -Force
        Assert-LocalQaReadOnlyCredentialStoreAcl -Path $path -Kind File
    } finally {
        if (Test-Path -LiteralPath $temporaryPath -PathType Leaf) {
            Remove-Item -LiteralPath $temporaryPath -Force
        }
        $json = $null
    }
}

function Add-LocalQaReadOnlyCredential {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][ValidateSet('Functional', 'Maven')][string]$Lane,
        [Parameter(Mandatory)][securestring]$Password,
        [Parameter(Mandatory)][System.Collections.IDictionary]$Store
    )

    if ($env:OS -cne 'Windows_NT') {
        throw 'Windows DPAPI is required to protect the local QA credentials.'
    }
    if ($Store.credentials.Contains($Lane)) {
        throw 'Refusing to replace an existing protected QA credential.'
    }
    $definition = $script:ReadOnlyCredentialDefinitions[$Lane]
    $Store.credentials[$Lane] = [ordered]@{
        username = $definition.Username
        url = $definition.Url
        encryptedPassword = ConvertFrom-SecureString -SecureString $Password
    }
}

function Get-LocalQaReadOnlyCredentialSecureString {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][ValidateSet('Functional', 'Maven')][string]$Lane,
        [Parameter(Mandatory)][System.Collections.IDictionary]$Store
    )

    if (-not $Store.credentials.Contains($Lane)) { return $null }
    $entry = $Store.credentials[$Lane]
    $definition = $script:ReadOnlyCredentialDefinitions[$Lane]
    if ($entry.username -cne $definition.Username -or $entry.url -cne $definition.Url) {
        throw 'Protected QA credential metadata does not match the approved lane.'
    }
    try {
        return ConvertTo-SecureString -String $entry.encryptedPassword
    } catch {
        throw 'Protected QA credential could not be decrypted for the current Windows account.'
    }
}

function Import-LocalQaReadOnlyCredentials {
    [CmdletBinding()]
    param()

    $store = Get-LocalQaReadOnlyCredentialStore
    $environmentNames = @(
        'BINGO_QA_READONLY_MYSQL_URL',
        'BINGO_QA_READONLY_MYSQL_USERNAME',
        'BINGO_QA_READONLY_MYSQL_PASSWORD',
        'BINGO_QA_MAVEN_READONLY_MYSQL_URL',
        'BINGO_QA_MAVEN_READONLY_MYSQL_USERNAME',
        'BINGO_QA_MAVEN_READONLY_MYSQL_PASSWORD'
    )
    $previousEnvironment = @{}
    foreach ($name in $environmentNames) {
        $previousEnvironment[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
    }

    try {
        foreach ($lane in @('Functional', 'Maven')) {
            $definition = $script:ReadOnlyCredentialDefinitions[$lane]
            $securePassword = Get-LocalQaReadOnlyCredentialSecureString -Lane $lane -Store $store
            if ($null -eq $securePassword) {
                throw "The protected $lane QA verification credential has not been configured."
            }

            $pointer = [IntPtr]::Zero
            $plainPassword = $null
            try {
                $pointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($securePassword)
                $plainPassword = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($pointer)
                [Environment]::SetEnvironmentVariable(
                    "$($definition.EnvironmentPrefix)_URL", $definition.Url, 'Process'
                )
                [Environment]::SetEnvironmentVariable(
                    "$($definition.EnvironmentPrefix)_USERNAME", $definition.Username, 'Process'
                )
                [Environment]::SetEnvironmentVariable(
                    "$($definition.EnvironmentPrefix)_PASSWORD", $plainPassword, 'Process'
                )
            } finally {
                if ($pointer -ne [IntPtr]::Zero) {
                    [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($pointer)
                }
                $securePassword.Dispose()
                $plainPassword = $null
            }
        }
    } catch {
        foreach ($name in $environmentNames) {
            [Environment]::SetEnvironmentVariable($name, $previousEnvironment[$name], 'Process')
        }
        throw
    }
    $store = $null
    $previousEnvironment = $null
    return $true
}

function Suspend-LocalQaReadOnlyCredentialEnvironment {
    [CmdletBinding()]
    param()

    $names = @(
        'BINGO_QA_READONLY_MYSQL_URL',
        'BINGO_QA_READONLY_MYSQL_USERNAME',
        'BINGO_QA_READONLY_MYSQL_PASSWORD',
        'BINGO_QA_MAVEN_READONLY_MYSQL_URL',
        'BINGO_QA_MAVEN_READONLY_MYSQL_USERNAME',
        'BINGO_QA_MAVEN_READONLY_MYSQL_PASSWORD',
        'MYSQL_PWD'
    )
    $saved = @{}
    foreach ($name in $names) {
        $saved[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
        [Environment]::SetEnvironmentVariable($name, $null, 'Process')
    }
    return $saved
}

function Restore-LocalQaReadOnlyCredentialEnvironment {
    [CmdletBinding()]
    param([Parameter(Mandatory)][System.Collections.IDictionary]$SavedEnvironment)

    foreach ($name in $SavedEnvironment.Keys) {
        [Environment]::SetEnvironmentVariable([string]$name, $SavedEnvironment[$name], 'Process')
    }
}

Export-ModuleMember -Function @(
    'Get-LocalQaReadOnlyCredentialDefinitions',
    'Get-LocalQaReadOnlyCredentialStorePath',
    'Get-LocalQaReadOnlyCredentialStore',
    'Save-LocalQaReadOnlyCredentialStore',
    'Add-LocalQaReadOnlyCredential',
    'Get-LocalQaReadOnlyCredentialSecureString',
    'Import-LocalQaReadOnlyCredentials',
    'Suspend-LocalQaReadOnlyCredentialEnvironment',
    'Restore-LocalQaReadOnlyCredentialEnvironment'
)
