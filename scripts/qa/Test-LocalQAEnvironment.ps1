[CmdletBinding()]
param(
    [string]$PlayerSerial,
    [string]$GatewaySerial,
    [ValidateSet('FunctionalInfrastructure', 'MavenIntegrationTests', 'Infrastructure', 'Backend', 'Admin', 'Website', 'Player', 'Gateway', 'FinancialScenarios', 'ExternalProviderScenarios', 'FullPlatformAcceptance')]
    [string]$RequestedScope = 'FullPlatformAcceptance',
    [ValidateSet('Console', 'Json', 'Both')]
    [string]$OutputFormat = 'Both',
    [string]$ReportPath,
    [Alias('ParentRunId')]
    [string]$RunId,
    [string]$AttemptId
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$results = [System.Collections.Generic.List[object]]::new()
Import-Module (Join-Path $PSScriptRoot 'LocalQAReadinessPolicy.psm1') -Force
$functionalDatabaseComponent = Get-LocalQaFunctionalDatabaseComponent
$allowedHosts = @('localhost', '127.0.0.1', '::1')
$runRoot = Join-Path $repoRoot 'test-results\qa-runs'
$rawRunRoot = $runRoot
if ([string]::IsNullOrWhiteSpace($RunId)) {
    $runBase = 'QA_PLATFORM_' + (Get-Date -Format 'yyyyMMdd_HHmmss')
    $RunId = $runBase
    $suffix = 1
    while ((Test-Path -LiteralPath (Join-Path $runRoot $RunId)) -or
        (Test-Path -LiteralPath (Join-Path $rawRunRoot $RunId))) {
        $suffix++
        $RunId = '{0}_{1:D2}' -f $runBase, $suffix
    }
} elseif ($RunId -notmatch '^QA_PLATFORM_\d{8}_\d{6}(?:_\d{2})?$') {
    throw 'The requested parent run ID is invalid.'
}
$runId = $RunId
$runDirectory = Join-Path $runRoot $runId
$rawRunDirectory = Join-Path $rawRunRoot $runId
$selectedPlayer = $null
$selectedGateway = $null
$selectedPlayerSerial = ''
$selectedGatewaySerial = ''
Import-Module (Join-Path $PSScriptRoot 'AndroidTestBackendPolicy.psm1') -Force
$currentSourceCommit = ''
$gitCommand = Get-Command git.exe -ErrorAction SilentlyContinue
if ($null -ne $gitCommand) {
    $currentSourceCommit = (& $gitCommand.Source -C $repoRoot rev-parse HEAD 2>$null | Out-String).Trim()
    if ($LASTEXITCODE -ne 0) { $currentSourceCommit = '' }
}
try {
    $gatewaySourceFingerprint = Get-LocalQaGatewaySourceFingerprint -RepositoryRoot $repoRoot
} catch {
    $gatewaySourceFingerprint = ''
}
if ($null -eq $gitCommand) { throw 'git.exe is required to establish the QA source baseline.' }
$sourceBaseline = Get-AndroidTestQaSourceFingerprint -RepositoryRoot $repoRoot
if ($currentSourceCommit -cne $sourceBaseline.SourceCommit) {
    throw 'The QA source commit changed while establishing the source baseline.'
}
$backendSourceFingerprint = Get-AndroidTestBackendSourceFingerprint -RepositoryRoot $repoRoot
$runManifestPath = Join-Path $runDirectory 'run-manifest.json'
if (Test-Path -LiteralPath $runDirectory) {
    if (-not (Test-Path -LiteralPath $runManifestPath -PathType Leaf)) {
        throw 'Refusing to resume an existing QA evidence folder without its original run manifest.'
    }
    $runManifest = Get-Content -LiteralPath $runManifestPath -Raw | ConvertFrom-Json
    if ([string]$runManifest.runId -cne $runId -or
        [string]$runManifest.sourceCommit -cne $sourceBaseline.SourceCommit -or
        [string]$runManifest.sourceFingerprint -cne $sourceBaseline.Fingerprint -or
        [string]$runManifest.backendSourceFingerprint -cne $backendSourceFingerprint) {
        throw 'The parent QA run source baseline changed; resume under a new parent run ID.'
    }
} else {
    New-Item -ItemType Directory -Path $runDirectory -Force | Out-Null
    $runManifest = [ordered]@{
        runId = $runId
        sourceCommit = $sourceBaseline.SourceCommit
        sourceFingerprint = $sourceBaseline.Fingerprint
        backendSourceFingerprint = $backendSourceFingerprint
        gatewaySourceFingerprint = $gatewaySourceFingerprint
        createdAt = (Get-Date).ToString('o')
    }
    [System.IO.File]::WriteAllText(
        $runManifestPath,
        ($runManifest | ConvertTo-Json -Depth 4) + [Environment]::NewLine,
        [System.Text.UTF8Encoding]::new($false)
    )
}
if ([string]::IsNullOrWhiteSpace($AttemptId)) {
    if (Test-Path -LiteralPath (Join-Path $runDirectory 'readiness.json')) {
        $AttemptId = '{0}-{1}' -f $RequestedScope, (Get-Date -Format 'yyyyMMdd_HHmmss_fff')
    } else {
        $AttemptId = 'initial'
    }
}
if ($AttemptId -notmatch '^[A-Za-z0-9][A-Za-z0-9._-]{0,79}$') {
    throw 'Readiness attempt ID contains unsupported characters.'
}
if ([string]::IsNullOrWhiteSpace($ReportPath)) {
    if ($AttemptId -ceq 'initial') {
        $ReportPath = Join-Path $runDirectory 'readiness.json'
    } else {
        $ReportPath = Join-Path $runDirectory "attempts\$AttemptId\readiness.json"
    }
}
$reportParent = Split-Path -Parent $ReportPath
if ([string]::IsNullOrWhiteSpace($reportParent)) {
    $reportParent = $runDirectory
    $ReportPath = Join-Path $runDirectory $ReportPath
} elseif (-not [System.IO.Path]::IsPathRooted($ReportPath)) {
    $ReportPath = Join-Path $runDirectory $ReportPath
    $reportParent = Split-Path -Parent $ReportPath
}
$remediationReportPath = Join-Path $reportParent 'remediation-report.md'
if ($null -eq $env:BINGO_QA_READONLY_MYSQL_PASSWORD -or
    $null -eq $env:BINGO_QA_MAVEN_READONLY_MYSQL_PASSWORD) {
    $credentialImportStatus = 'BLOCKED'
    $credentialImportDetail = 'Protected QA verifier credentials were not loaded in this PowerShell process.'
    try {
        Import-Module (Join-Path $PSScriptRoot 'LocalQaReadOnlyCredentialStore.psm1') -Force
        $null = Import-LocalQaReadOnlyCredentials
        $credentialImportStatus = 'PASS'
        $credentialImportDetail = 'DPAPI-protected verifier credentials were loaded into this preflight process under the current Windows user.'
    } catch {
        $credentialImportDetail = 'DPAPI-protected verifier credentials could not be loaded under the current Windows user; read-only database checks will remain blocked.'
    }
} else {
    Import-Module (Join-Path $PSScriptRoot 'LocalQaReadOnlyCredentialStore.psm1') -Force
    $null = Import-LocalQaReadOnlyCredentials
    $credentialImportStatus = 'PASS'
    $credentialImportDetail = 'DPAPI-protected verifier credentials were refreshed in this preflight process under the current Windows user.'
}
$results.Add([pscustomobject]@{
    Component = 'Protected QA credential loading'
    Status = $credentialImportStatus
    Detail = $credentialImportDetail
})

function Add-Result {
    param(
        [Parameter(Mandatory)][string]$Component,
        [Parameter(Mandatory)][ValidateSet('PASS', 'FAIL', 'BLOCKED', 'NOT_EXECUTED')][string]$Status,
        [Parameter(Mandatory)][string]$Detail
    )
    $results.Add([pscustomobject]@{
        Component = $Component
        Status = $Status
        Detail = $Detail
    })
}

function Test-ComponentsPass {
    param([Parameter(Mandatory)][string[]]$Components)
    return Test-LocalQaComponentsPass -Results $results.ToArray() -Components $Components
}

function Invoke-ReadOnlyFlywayCompatibility {
    param(
        [Parameter(Mandatory)][string]$Prefix,
        [Parameter(Mandatory)][string]$Schema,
        [Parameter(Mandatory)][int]$ExpectedVersion
    )
    $maven = Get-Command mvn -ErrorAction SilentlyContinue
    if ($null -eq $maven) {
        return [pscustomobject]@{ Status = 'BLOCKED'; Detail = 'Maven is unavailable for read-only Flyway source validation.' }
    }

    $validationDirectory = Join-Path $env:TEMP "bingo-flyway-validation-$runId-$Schema"
    if (Test-Path -LiteralPath $validationDirectory) {
        return [pscustomobject]@{ Status = 'BLOCKED'; Detail = 'A run-specific Flyway validation directory already exists.' }
    }
    $settingsFile = Join-Path $env:USERPROFILE '.m2\settings.xml'
    $arguments = @('--offline')
    if (Test-Path -LiteralPath $settingsFile -PathType Leaf) {
        $arguments += @('--settings', $settingsFile)
    }
    $arguments += @(
        "-Dbingo.build.directory=$validationDirectory",
        "-Dbingo.qa.readonly.env-prefix=$Prefix",
        "-Dbingo.qa.flyway.version=$ExpectedVersion",
        '-Dtest=ReadOnlyFlywayCompatibilityTest',
        'test'
    )

    $pushed = $false
    try {
        Push-Location $backendRoot
        $pushed = $true
        $validationOutput = & $maven.Source @arguments 2>&1
        $exitCode = $LASTEXITCODE
        if ($exitCode -eq 0) {
            return [pscustomobject]@{
                Status = 'PASS'
                Detail = "Flyway read-only validate() matched source checksums and schema V$ExpectedVersion."
            }
        }
        $outputText = $validationOutput -join "`n"
        if ($outputText -match '(?i)checksum mismatch|FlywayValidateException|failed to validate migration|current schema version does not match') {
            return [pscustomobject]@{
                Status = 'FAIL'
                Detail = "Flyway read-only source compatibility validation failed (Maven exit code $exitCode)."
            }
        }
        return [pscustomobject]@{
            Status = 'BLOCKED'
            Detail = "Flyway read-only validation could not complete (Maven exit code $exitCode); inspect local tool/dependency readiness without exposing credentials."
        }
    } finally {
        if ($pushed) { Pop-Location }
        if (Test-Path -LiteralPath $validationDirectory -PathType Container) {
            Remove-Item -LiteralPath $validationDirectory -Recurse -Force
        }
    }
}

function Get-LocalSetting {
    param(
        [Parameter(Mandatory)][string]$Path,
        [Parameter(Mandatory)][string]$Name
    )
    if (-not (Test-Path -LiteralPath $Path -PathType Leaf)) { return $null }
    foreach ($line in [System.IO.File]::ReadLines($Path)) {
        if ($line -match ('^\s*' + [regex]::Escape($Name) + '\s*=\s*(.*?)\s*$')) {
            return $matches[1].Trim().Trim('"').Trim("'")
        }
    }
    return $null
}

function Test-GitIgnoredLocalFile {
    param([Parameter(Mandatory)][string]$Path)
    $git = Get-Command git.exe -ErrorAction SilentlyContinue
    if ($null -eq $git) { return $false }
    $relativePath = $Path.Substring($repoRoot.Length).TrimStart('\').Replace('\', '/')
    & $git.Source -C $repoRoot check-ignore --quiet $relativePath
    return $LASTEXITCODE -eq 0
}

$gitIgnoreCommand = Get-Command git.exe -ErrorAction SilentlyContinue
if ($null -eq $gitIgnoreCommand) {
    throw 'The run-specific raw evidence directory is not Git-ignored.'
}
$null = & $gitIgnoreCommand.Source -C $repoRoot check-ignore --quiet 'test-results/qa-runs'
if ($LASTEXITCODE -ne 0) { throw 'The run-specific raw evidence directory is not Git-ignored.' }
New-Item -ItemType Directory -Path $rawRunDirectory -Force | Out-Null
if (-not (Test-GitIgnoredLocalFile -Path $rawRunDirectory)) {
    throw 'The run-specific raw evidence directory is not Git-ignored.'
}

function Get-LocalListeners {
    param([Parameter(Mandatory)][ValidateRange(1, 65535)][int]$Port)
    return @(
        Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue |
            Select-Object LocalAddress, LocalPort, OwningProcess -Unique
    )
}

function Test-LoopbackHost {
    param([Parameter(Mandatory)][string]$HostName)
    $normalized = $HostName.Trim('[', ']').TrimEnd('.').ToLowerInvariant()
    return $normalized -in $allowedHosts
}

function Get-LoopbackRequestHost {
    param([Parameter(Mandatory)][object[]]$Listeners)
    if (@($Listeners | Where-Object { $_.LocalAddress -eq '127.0.0.1' }).Count -gt 0) {
        return '127.0.0.1'
    }
    return '[::1]'
}

function Invoke-VerifiedLoopbackGet {
    param([Parameter(Mandatory)][string]$Url)

    $uri = $null
    if (-not [Uri]::TryCreate($Url, [UriKind]::Absolute, [ref]$uri) -or
        $uri.Scheme -cne 'http' -or
        -not (Test-LoopbackHost -HostName $uri.Host) -or
        -not [string]::IsNullOrEmpty($uri.UserInfo)) {
        throw 'Refusing HTTP request: target is not an allowed loopback URL.'
    }

    Add-Type -AssemblyName System.Net.Http -ErrorAction Stop
    $handler = [System.Net.Http.HttpClientHandler]::new()
    $handler.UseProxy = $false
    $handler.AllowAutoRedirect = $false
    $client = [System.Net.Http.HttpClient]::new($handler)
    $client.Timeout = [TimeSpan]::FromSeconds(4)
    try {
        $response = $client.GetAsync($uri).GetAwaiter().GetResult()
        $body = $response.Content.ReadAsStringAsync().GetAwaiter().GetResult()
        return [pscustomobject]@{
            StatusCode = [int]$response.StatusCode
            Body = $body
            Redirect = if ($response.Headers.Location) { [string]$response.Headers.Location } else { '' }
        }
    } catch {
        return [pscustomobject]@{
            StatusCode = 0
            Body = ''
            Redirect = ''
            Error = $_.Exception.Message
        }
    } finally {
        $client.Dispose()
        $handler.Dispose()
    }
}

function Get-ProcessCommandLine {
    param([Parameter(Mandatory)][int]$ProcessId)
    $processInfo = Get-CimInstance Win32_Process -Filter "ProcessId=$ProcessId" -ErrorAction SilentlyContinue
    if ($null -eq $processInfo) { return $null }
    return [string]$processInfo.CommandLine
}

function Test-LoopbackListener {
    param(
        [Parameter(Mandatory)][int]$Port,
        [Parameter(Mandatory)][string]$Component
    )
    $listeners = @(Get-LocalListeners -Port $Port)
    if ($listeners.Count -eq 0) {
        Add-Result $Component 'BLOCKED' "No local listener on port $Port."
        return $null
    }
    $nonLoopback = @($listeners | Where-Object {
        $_.LocalAddress -notin @('127.0.0.1', '::1')
    })
    if ($nonLoopback.Count -gt 0) {
        Add-Result $Component 'FAIL' "Port $Port is bound to a wildcard or non-loopback interface."
        return $null
    }
    return $listeners
}

function Test-LocalAdmin {
    $listeners = Test-LoopbackListener -Port 5174 -Component 'Admin'
    if ($null -eq $listeners) { return }

    $pids = @($listeners | Select-Object -ExpandProperty OwningProcess -Unique)
    if ($pids.Count -ne 1) {
        Add-Result 'Admin' 'FAIL' 'Admin port has more than one owning process.'
        return
    }
    $commandLine = Get-ProcessCommandLine -ProcessId ([int]$pids[0])
    if ([string]::IsNullOrWhiteSpace($commandLine) -or
        $commandLine -notmatch '(?i)vite' -or $commandLine -notmatch '(?i)bingo-admin') {
        Add-Result 'Admin' 'FAIL' 'Port 5174 is not owned by the repository Admin Vite process.'
        return
    }

    $hostName = Get-LoopbackRequestHost -Listeners $listeners
    $rootUrl = "http://$hostName`:5174/"
    $page = Invoke-VerifiedLoopbackGet -Url $rootUrl
    if ($page.StatusCode -ne 200 -or $page.Redirect) {
        Add-Result 'Admin' 'FAIL' 'Local Admin did not return HTTP 200 without a redirect.'
        return
    }

    $module = Invoke-VerifiedLoopbackGet -Url "http://$hostName`:5174/src/api/http.ts"
    if ($module.StatusCode -ne 200 -or $module.Redirect) {
        Add-Result 'Admin' 'BLOCKED' 'Could not verify the effective Admin API origin from its local Vite module.'
        return
    }
    $apiMatch = [regex]::Match(
        $module.Body,
        '"VITE_API_BASE_URL"\s*:\s*"(?<origin>https?://[^"]+)"'
    )
    if (-not $apiMatch.Success) {
        Add-Result 'Admin' 'BLOCKED' 'Vite did not expose a verifiable effective API origin.'
        return
    }
    $apiUri = [Uri]$apiMatch.Groups['origin'].Value
    if ($apiUri.Scheme -cne 'http' -or $apiUri.Host -cne '127.0.0.1' -or $apiUri.Port -ne 8080) {
        Add-Result 'Admin' 'FAIL' 'Effective Admin API origin is outside the approved local backend.'
        return
    }
    Add-Result 'Admin' 'PASS' 'Local Vite page and effective API origin are loopback-only on port 8080.'
}

function Test-LocalWebsite {
    $listeners = Test-LoopbackListener -Port 4321 -Component 'Website'
    if ($null -eq $listeners) { return }

    $pids = @($listeners | Select-Object -ExpandProperty OwningProcess -Unique)
    if ($pids.Count -ne 1) {
        Add-Result 'Website' 'FAIL' 'Website port has more than one owning process.'
        return
    }
    $commandLine = Get-ProcessCommandLine -ProcessId ([int]$pids[0])
    if ([string]::IsNullOrWhiteSpace($commandLine) -or
        $commandLine -notmatch '(?i)astro' -or $commandLine -notmatch '(?i)bingo-website') {
        Add-Result 'Website' 'FAIL' 'Port 4321 is not owned by the repository Astro process.'
        return
    }

    $hostName = Get-LoopbackRequestHost -Listeners $listeners
    $page = Invoke-VerifiedLoopbackGet -Url "http://$hostName`:4321/"
    if ($page.StatusCode -ne 200 -or $page.Redirect) {
        Add-Result 'Website' 'FAIL' 'Local Website did not return HTTP 200 without a redirect.'
        return
    }

    $canonicalTag = [regex]::Match($page.Body, '(?is)<link\b[^>]*\brel=[\x22\x27]canonical[\x22\x27][^>]*>')
    $canonicalMatch = [regex]::Match($canonicalTag.Value, 'href=[\x22\x27](?<url>[^"\x27]+)[\x22\x27]')
    if (-not $canonicalMatch.Success) {
        Add-Result 'Website' 'BLOCKED' 'Could not verify the rendered canonical origin.'
        return
    }
    $canonical = [Uri]$canonicalMatch.Groups['url'].Value
    if ($canonical.Scheme -cne 'http' -or
        -not (Test-LoopbackHost -HostName $canonical.Host) -or $canonical.Port -ne 4321) {
        Add-Result 'Website' 'FAIL' 'Rendered canonical URL is not the local Website origin.'
        return
    }

    $externalResources = @()
    foreach ($tag in [regex]::Matches($page.Body, '(?is)<(?:script|link|img|iframe)\b[^>]*>')) {
        foreach ($attribute in [regex]::Matches($tag.Value, '(?is)(?:src|href)=[\x22\x27](?<url>[^"\x27]+)[\x22\x27]')) {
            $resourceUrl = [string]$attribute.Groups['url'].Value
            if ($resourceUrl -match '^https?://') {
                $resourceUri = [Uri]$resourceUrl
                if (-not (Test-LoopbackHost -HostName $resourceUri.Host)) {
                    $externalResources += $true
                }
            }
        }
    }
    if ($externalResources.Count -gt 0) {
        Add-Result 'Website' 'FAIL' 'Rendered page references a remote auto-loaded resource; no remote request was made.'
        return
    }
    Add-Result 'Website' 'PASS' 'Local Astro page and rendered canonical origin are loopback-only.'
}

function Test-ReadOnlyDatabase {
    param(
        [Parameter(Mandatory)][string]$Component,
        [Parameter(Mandatory)][string]$Prefix,
        [Parameter(Mandatory)][string]$Schema,
        [Parameter(Mandatory)][int]$ExpectedFlyway,
        [Parameter(Mandatory)][string[]]$SourceVersions,
        [switch]$Functional
    )

    $url = [Environment]::GetEnvironmentVariable("${Prefix}_URL", 'Process')
    $username = [Environment]::GetEnvironmentVariable("${Prefix}_USERNAME", 'Process')
    $password = [Environment]::GetEnvironmentVariable("${Prefix}_PASSWORD", 'Process')
    if ([string]::IsNullOrWhiteSpace($url) -or
        [string]::IsNullOrWhiteSpace($username) -or
        [string]::IsNullOrWhiteSpace($password)) {
        Add-Result $Component 'BLOCKED' 'Dedicated process-scoped read-only verification credentials are not configured.'
        return
    }
    if ($username -notmatch '^[A-Za-z0-9_]+$') {
        Add-Result $Component 'FAIL' 'Read-only database username has an unsupported format.'
        return
    }

    $uri = $null
    if (-not $url.StartsWith('jdbc:mysql://', [StringComparison]::OrdinalIgnoreCase) -or
        -not [Uri]::TryCreate(($url -replace '^jdbc:', ''), [UriKind]::Absolute, [ref]$uri) -or
        $uri.Host -cne '127.0.0.1' -or $uri.Port -ne 3306 -or
        $uri.AbsolutePath.Trim('/') -cne $Schema -or
        $url -match '(?i)createDatabaseIfNotExist\s*=\s*true') {
        Add-Result $Component 'FAIL' 'Read-only database URL is outside the approved local schema.'
        return
    }
    if ($Functional) {
        try {
            Import-Module (Join-Path $PSScriptRoot 'AndroidTestBackendPolicy.psm1') -Force
            $null = Assert-AndroidTestDatasource -JdbcUrl $url
        } catch {
            Add-Result $Component 'FAIL' 'Functional QA datasource failed the existing Android-test target guard.'
            return
        }
    }

    $mysql = Get-Command mysql.exe -ErrorAction SilentlyContinue
    if ($null -eq $mysql) {
        Add-Result $Component 'BLOCKED' 'mysql.exe is unavailable for read-only identity and grant verification.'
        return
    }

    $previousPassword = [Environment]::GetEnvironmentVariable('MYSQL_PWD', 'Process')
    $env:MYSQL_PWD = $password
    try {
        $identityOutput = @(& $mysql.Source --protocol=TCP --host=127.0.0.1 --port=3306 `
            "--user=$username" "--database=$Schema" --batch --raw --skip-column-names `
            --execute 'SELECT DATABASE(), CURRENT_USER(), @@hostname, @@port, CURRENT_ROLE()' 2>$null)
        if ($LASTEXITCODE -ne 0 -or @($identityOutput).Count -ne 1) {
            Add-Result $Component 'FAIL' 'Read-only MySQL identity query failed.'
            return
        }
        $identity = ([string]$identityOutput[0]).Split([char]9)
        $account = if ($identity.Count -ge 2) { $identity[1] -split '@', 2 } else { @() }
        if ($identity.Count -ne 5 -or $identity[0] -cne $Schema -or
            $account.Count -ne 2 -or $account[0] -cne $username -or
            $account[1] -notin @('localhost', '127.0.0.1') -or
            [string]::IsNullOrWhiteSpace($identity[2]) -or $identity[3] -cne '3306' -or
            $identity[4] -cne 'NONE') {
            Add-Result $Component 'FAIL' 'Authenticated database identity does not match the local read-only target.'
            return
        }

        $grantOutput = @(& $mysql.Source --protocol=TCP --host=127.0.0.1 --port=3306 `
            "--user=$username" "--database=$Schema" --batch --raw --skip-column-names `
            --execute 'SHOW GRANTS FOR CURRENT_USER()' 2>$null)
        if ($LASTEXITCODE -ne 0 -or -not $grantOutput) {
            Add-Result $Component 'FAIL' 'Could not verify the read-only database grants.'
            return
        }
        try {
            Import-Module (Join-Path $PSScriptRoot 'AndroidTestBackendPolicy.psm1') -Force
            $null = Assert-AndroidTestReadonlyGrants -Grants @($grantOutput) `
                -Schema $Schema -Username $username -AuthenticatedHost $account[1] `
                -CurrentRole $identity[4]
        } catch {
            Add-Result $Component 'FAIL' 'Database account has an unescaped wildcard, global, cross-schema, writable, grant-option, or role-based privilege; review the exact SHOW GRANTS output.'
            return
        }

        $flywayHistorySql = Get-LocalQaFlywayHistorySql -Lane Functional
        $flywayOutput = @(& $mysql.Source --protocol=TCP --host=127.0.0.1 --port=3306 `
            "--user=$username" "--database=$Schema" --batch --raw --skip-column-names `
            --execute $flywayHistorySql 2>$null)
        if ($LASTEXITCODE -ne 0 -or @($flywayOutput).Count -eq 0) {
            Add-Result $Component 'FAIL' 'Read-only Flyway history query failed.'
            return
        }

        try {
            $null = Assert-LocalQaFlywayHistory -Rows $flywayOutput -Lane Functional `
                -SourceVersions $SourceVersions -ExpectedVersion $ExpectedFlyway
        } catch {
            Add-Result $Component 'FAIL' $_.Exception.Message
            return
        }
        $flywayCompatibility = Invoke-ReadOnlyFlywayCompatibility `
            -Prefix $Prefix -Schema $Schema -ExpectedVersion $ExpectedFlyway
        Add-Result $Component $flywayCompatibility.Status `
            "Authenticated local read-only identity, exact-schema SELECT-only grants, no active roles, full successful Flyway history, applied source migrations, and schema version verified. $($flywayCompatibility.Detail)"
    } finally {
        if ($null -eq $previousPassword) {
            Remove-Item Env:\MYSQL_PWD -ErrorAction SilentlyContinue
        } else {
            $env:MYSQL_PWD = $previousPassword
        }
        $password = $null
    }
}

function Invoke-AdbRead {
    param(
        [Parameter(Mandatory)][string]$Adb,
        [Parameter(Mandatory)][string]$Serial,
        [Parameter(Mandatory)][string[]]$Arguments
    )
    $output = & $Adb -s $Serial @Arguments 2>$null
    return [pscustomobject]@{
        ExitCode = $LASTEXITCODE
        Output = @($output | ForEach-Object { [string]$_ })
    }
}

function Test-Emulator {
    param(
        [Parameter(Mandatory)][string]$Adb,
        [Parameter(Mandatory)][string]$Serial,
        [Parameter(Mandatory)][string]$Package,
        [switch]$Gateway
    )
    if ($Serial -notmatch '^emulator-\d+$') {
        return [pscustomobject]@{ Healthy = $false; PackageInstalled = $false; Detail = 'An explicit local emulator serial is required.' }
    }

    $state = Invoke-AdbRead -Adb $Adb -Serial $Serial -Arguments @('get-state')
    if ($state.ExitCode -ne 0 -or ($state.Output -join '').Trim() -ne 'device') {
        return [pscustomobject]@{ Healthy = $false; PackageInstalled = $false; Detail = 'Emulator is not in ADB device state.' }
    }
    $boot = Invoke-AdbRead -Adb $Adb -Serial $Serial -Arguments @('shell', 'getprop', 'sys.boot_completed')
    $services = Invoke-AdbRead -Adb $Adb -Serial $Serial -Arguments @('shell', 'service', 'check', 'window')
    $window = Invoke-AdbRead -Adb $Adb -Serial $Serial -Arguments @('shell', 'dumpsys', 'window')
    $focus = ($window.Output | Where-Object { $_ -match 'mCurrentFocus|mFocusedApp' } | Select-Object -First 1)
    $responsive = $boot.ExitCode -eq 0 -and ($boot.Output -join '').Trim() -eq '1' -and
        $services.ExitCode -eq 0 -and ($services.Output -join "`n") -match 'Service window: found' -and
        $window.ExitCode -eq 0 -and $focus -and $focus -notmatch 'Application Not Responding'

    $packages = Invoke-AdbRead -Adb $Adb -Serial $Serial -Arguments @('shell', 'pm', 'list', 'packages')
    $packageInstalled = $packages.ExitCode -eq 0 -and
        @($packages.Output | Where-Object { $_.Trim() -ceq "package:$Package" }).Count -eq 1
    if ($Gateway -and $focus -match 'com\.bakaroo\.bingogateway\.(dev|qa)|com\.bakaroo\.bingogateway/com\.') {
        $responsive = $false
    }
    if ($packageInstalled) {
        $debugCheck = Invoke-AdbRead -Adb $Adb -Serial $Serial -Arguments @('shell', 'run-as', $Package, 'id')
        $packageInstalled = $debugCheck.ExitCode -eq 0
    }
    $detail = if (-not $responsive) {
        'Emulator is booted but its UI/service responsiveness is not verified.'
    } elseif (-not $packageInstalled) {
        'Required local-debug package is not installed or is not debuggable.'
    } else {
        'Explicit emulator is responsive and the expected debuggable package is installed.'
    }
    return [pscustomobject]@{
        Healthy = [bool]$responsive
        PackageInstalled = [bool]$packageInstalled
        Detail = $detail
    }
}

function Get-InstalledGatewayBaseApkSha256 {
    param(
        [Parameter(Mandatory)][string]$Adb,
        [Parameter(Mandatory)][string]$Serial
    )

    $pathResult = Invoke-AdbRead -Adb $Adb -Serial $Serial `
        -Arguments @('shell', 'pm', 'path', 'com.bakaroo.bingogateway.qa')
    $packagePaths = @(
        $pathResult.Output | ForEach-Object {
            if ($_ -match '^package:(?<path>/\S+\.apk)$') { $matches.path }
        }
    )
    $baseApk = $packagePaths | Where-Object { $_ -match '/base\.apk$' } | Select-Object -First 1
    if ($pathResult.ExitCode -ne 0 -or [string]::IsNullOrWhiteSpace([string]$baseApk)) {
        return ''
    }

    $temporaryApk = [System.IO.Path]::GetTempFileName()
    try {
        $null = & $Adb -s $Serial pull $baseApk $temporaryApk 2>$null
        if ($LASTEXITCODE -ne 0) { return '' }
        return (Get-FileHash -LiteralPath $temporaryApk -Algorithm SHA256).Hash
    } finally {
        Remove-Item -LiteralPath $temporaryApk -Force -ErrorAction SilentlyContinue
    }
}

function Test-GatewayRuntimeEvidence {
    param(
        [Parameter(Mandatory)][string]$DeviceSerial,
        [Parameter(Mandatory)][string]$ApkSha256
    )

    $evidenceDirectory = Join-Path $rawRunDirectory 'mobile\payment-gateway'
    $evidencePath = Join-Path $evidenceDirectory 'gateway-runtime-evidence.json'
    if (-not (Test-Path -LiteralPath $evidencePath -PathType Leaf)) {
        return [pscustomobject]@{
            Verified = $false
            Detail = 'No run-specific Mobile MCP or instrumentation evidence was supplied.'
        }
    }
    if (-not (Test-GitIgnoredLocalFile -Path $evidencePath)) {
        return [pscustomobject]@{ Verified = $false; Detail = 'Gateway runtime evidence is not in ignored raw storage.' }
    }

    try {
        $evidence = Get-Content -LiteralPath $evidencePath -Raw | ConvertFrom-Json
        $capturedAt = [DateTimeOffset]::Parse([string]$evidence.capturedAtUtc)
        $age = [DateTimeOffset]::UtcNow - $capturedAt.ToUniversalTime()
        if ($age -lt [TimeSpan]::Zero -or $age -gt [TimeSpan]::FromHours(4)) {
            return [pscustomobject]@{ Verified = $false; Detail = 'Gateway runtime evidence timestamp is stale or in the future.' }
        }
        if ([string]$evidence.evidenceSource -ceq 'MOBILE_MCP') {
            $screenshotRelativePath = [string]$evidence.screenshotPath
            if ([string]::IsNullOrWhiteSpace($screenshotRelativePath) -or
                [System.IO.Path]::IsPathRooted($screenshotRelativePath)) {
                return [pscustomobject]@{ Verified = $false; Detail = 'Run-specific MCP screenshot path is invalid.' }
            }
            $screenshotPath = [System.IO.Path]::GetFullPath(
                (Join-Path $evidenceDirectory $screenshotRelativePath)
            )
            $rawPrefix = [System.IO.Path]::GetFullPath($evidenceDirectory).TrimEnd('\') + '\'
            if (-not $screenshotPath.StartsWith($rawPrefix, [StringComparison]::OrdinalIgnoreCase) -or
                -not (Test-Path -LiteralPath $screenshotPath -PathType Leaf) -or
                -not (Test-GitIgnoredLocalFile -Path $screenshotPath)) {
                return [pscustomobject]@{ Verified = $false; Detail = 'Run-specific MCP screenshot is missing or outside ignored raw storage.' }
            }
            $screenshotTime = (Get-Item -LiteralPath $screenshotPath).LastWriteTimeUtc
            if ($screenshotTime -lt $capturedAt.UtcDateTime.AddMinutes(-5)) {
                return [pscustomobject]@{ Verified = $false; Detail = 'MCP screenshot predates its declared capture timestamp.' }
            }
        }
        $verification = Test-LocalQaGatewayRuntimeEvidence `
            -Evidence $evidence -RunId $runId -SourceCommit $currentSourceCommit `
            -SourceFingerprint $gatewaySourceFingerprint -DeviceSerial $DeviceSerial `
            -ApkSha256 $ApkSha256
        return $verification
    } catch {
        return [pscustomobject]@{ Verified = $false; Detail = 'Gateway runtime evidence is malformed or could not be validated.' }
    }
}

function Test-PlayerRuntimeDestinationEvidence {
    param(
        [Parameter(Mandatory)][string]$Serial,
        [Parameter(Mandatory)][object]$BackendIdentity
    )

    $evidenceDirectory = Join-Path $rawRunDirectory 'mobile\player'
    if (-not (Test-Path -LiteralPath $evidenceDirectory -PathType Container)) {
        return [pscustomobject]@{ Verified = $false; Detail = 'No guarded Player runtime evidence exists for this parent run.' }
    }
    $sourceFingerprint = Get-LocalQaPlayerRuntimeSourceFingerprint -RepositoryRoot $repoRoot
    foreach ($file in (Get-ChildItem -LiteralPath $evidenceDirectory -Filter '*.json' -File -Recurse |
        Sort-Object LastWriteTimeUtc -Descending)) {
        try {
            $manifest = Get-Content -LiteralPath $file.FullName -Raw | ConvertFrom-Json
            $startedAt = [DateTimeOffset]::Parse([string]$manifest.startedAt)
            $age = [DateTimeOffset]::UtcNow - $startedAt.ToUniversalTime()
            $isCurrent = $age -ge [TimeSpan]::Zero -and $age -le [TimeSpan]::FromHours(4)
            $target = $manifest.target
            $checks = $manifest.checks
            if ($isCurrent -and $manifest.overall -in @('PASS', 'PARTIAL') -and
                $target.emulator -ceq $Serial -and
                [int]$target.backendPid -eq [int]$BackendIdentity.processId -and
                [string]$target.backendSourceCommit -ceq [string]$BackendIdentity.sourceCommit -and
                [string]$target.backendSourceSha256 -ceq [string]$BackendIdentity.sourceSha256 -and
                [string]$target.playerRuntimeSourceSha256 -ceq $sourceFingerprint -and
                [string]$target.playerApiBaseUrl -ceq 'http://127.0.0.1:8080' -and
                [string]$target.playerWebSocketBaseUrl -ceq 'ws://127.0.0.1:8080/ws' -and
                $checks.integrationTestPassed -eq $true -and
                $checks.playerApiRuntimeDestinationVerified -eq $true -and
                $checks.playerWebSocketRuntimeDestinationVerified -eq $true) {
                return [pscustomobject]@{
                    Verified = $true
                    Detail = "Recent guarded Android runtime evidence $($manifest.runId) verified API, WebSocket, emulator, current backend PID, and source fingerprints."
                }
            }
        } catch {
            continue
        }
    }
    return [pscustomobject]@{
        Verified = $false
        Detail = 'No recent guarded Android run in this parent run proves API and WebSocket destinations for the selected emulator and current backend/source fingerprints.'
    }
}

function Invoke-LocalQaLogin {
    param(
        [Parameter(Mandatory)][string]$Path,
        [Parameter(Mandatory)][hashtable]$Credentials,
        [Parameter(Mandatory)][string]$Role
    )

    $handler = [System.Net.Http.HttpClientHandler]::new()
    $handler.UseProxy = $false
    $handler.AllowAutoRedirect = $false
    $client = [System.Net.Http.HttpClient]::new($handler)
    $client.Timeout = [TimeSpan]::FromSeconds(10)
    $content = $null
    $response = $null
    $json = $null
    try {
        $json = $Credentials | ConvertTo-Json -Compress
        $content = [System.Net.Http.StringContent]::new($json, [Text.Encoding]::UTF8, 'application/json')
        $response = $client.PostAsync("http://127.0.0.1:8080$Path", $content).GetAwaiter().GetResult()
        if ([int]$response.StatusCode -ne 200) {
            return [pscustomobject]@{ Authenticated = $false; Detail = 'The authorized local login was rejected.' }
        }
        $body = $response.Content.ReadAsStringAsync().GetAwaiter().GetResult() | ConvertFrom-Json
        if (-not $body.accessToken) {
            return [pscustomobject]@{ Authenticated = $false; Detail = 'The local login response did not establish an authenticated session.' }
        }
        if ($Role -eq 'PLAYER' -and
            ($body.user.status -cne 'ACTIVE' -or $body.user.roles -notcontains 'PLAYER')) {
            return [pscustomobject]@{ Authenticated = $false; Detail = 'The local login did not resolve to an active Player account.' }
        }
        return [pscustomobject]@{ Authenticated = $true; Detail = 'Authorized local login succeeded; no credential or token was retained.' }
    } catch {
        return [pscustomobject]@{ Authenticated = $false; Detail = 'The local login request could not be verified.' }
    } finally {
        if ($content) { $content.Dispose() }
        if ($response) { $response.Dispose() }
        $client.Dispose()
        $handler.Dispose()
        $json = $null
    }
}

$backendRoot = Join-Path $repoRoot 'bingo-backend'
$adminSecrets = Join-Path $repoRoot 'bingo-admin\.env.qa'
$playerSecrets = Join-Path $repoRoot 'bingo-player\e2e-secrets.json'
$accountConfigurationReady = $false
if ((Test-Path -LiteralPath $adminSecrets -PathType Leaf) -and
    (Test-Path -LiteralPath $playerSecrets -PathType Leaf) -and
    (Test-GitIgnoredLocalFile -Path $adminSecrets) -and
    (Test-GitIgnoredLocalFile -Path $playerSecrets)) {
    $adminSettings = @{}
    foreach ($line in [System.IO.File]::ReadLines($adminSecrets)) {
        if ($line -match '^\s*(BINGO_E2E_ADMIN_EMAIL|BINGO_E2E_ADMIN_PASSWORD)=(.*?)\s*$') {
            $adminSettings[$matches[1]] = $matches[2].Trim().Trim('"').Trim("'")
        }
    }
    try {
        $playerSettings = Get-Content -LiteralPath $playerSecrets -Raw | ConvertFrom-Json
        $accountConfigurationReady =
            -not [string]::IsNullOrWhiteSpace([string]$adminSettings['BINGO_E2E_ADMIN_EMAIL']) -and
            -not [string]::IsNullOrWhiteSpace([string]$adminSettings['BINGO_E2E_ADMIN_PASSWORD']) -and
            -not [string]::IsNullOrWhiteSpace([string]$playerSettings.BINGO_QA_PLAYER_001_PHONE) -and
            -not [string]::IsNullOrWhiteSpace([string]$playerSettings.BINGO_QA_PLAYER_001_PIN)
    } catch {
        $accountConfigurationReady = $false
    }
}

$backendRoot = Join-Path $repoRoot 'bingo-backend'
$adminConfig = Join-Path $repoRoot 'bingo-admin\vite.config.ts'
$playerLauncher = Join-Path $repoRoot 'scripts\Run-BingoLocal.ps1'
$playerE2eRunner = Join-Path $PSScriptRoot 'Invoke-AndroidPlayerFunctionalE2E.ps1'
$gatewayGradle = Join-Path $repoRoot 'bingo-payment-gateway\app\build.gradle.kts'
$androidTestConfig = Join-Path $backendRoot 'src\test\resources\qa-functional-overrides.yml'
$startBackendScript = Join-Path $PSScriptRoot 'Start-AndroidTestBackend.ps1'

$adminConfigText = Get-Content -LiteralPath $adminConfig -Raw
$playerLauncherText = Get-Content -LiteralPath $playerLauncher -Raw
$playerE2eRunnerText = Get-Content -LiteralPath $playerE2eRunner -Raw
$gatewayGradleText = Get-Content -LiteralPath $gatewayGradle -Raw
$gatewayQaFlavor = [regex]::Match($gatewayGradleText, '(?s)create\("qa"\)\s*\{(?<body>.*?)\n\s*\}').Groups['body'].Value
$androidTestConfigText = Get-Content -LiteralPath $androidTestConfig -Raw
$startBackendText = Get-Content -LiteralPath $startBackendScript -Raw
$verifiedBackendIdentity = $null

if ($adminConfigText -match "http://localhost:8080" -and
    $playerLauncherText -match '10\.0\.2\.2' -and
    $playerLauncherText -match 'reverse tcp:8080 tcp:8080' -and
    $playerLauncherText -match 'ws://\$\{apiHost\}:8080/ws' -and
    $playerE2eRunnerText -match 'reverse tcp:8080 tcp:8080' -and
    $playerE2eRunnerText -match "API_BASE_URL\s*=\s*'http://127\.0\.0\.1:8080'" -and
    $playerE2eRunnerText -match "WS_BASE_URL\s*=\s*'ws://127\.0\.0\.1:8080/ws'" -and
    $gatewayQaFlavor -match 'applicationIdSuffix\s*=\s*"\.qa"' -and
    $gatewayQaFlavor -match 'BACKEND_BASE_URL.*qaBackendUrl' -and
    $gatewayGradleText -match '(?s)val qaBackendUrl\s*=\s*providers\.gradleProperty\("gatewayQaBackendUrl"\)\s*\.orElse\(""\)' -and
    $gatewayGradleText -match 'QA builds require an explicit -PgatewayQaBackendUrl') {
    Add-Result 'Local client configuration' 'PASS' 'Admin, Player API/WebSocket, approved tunnel, and explicit Gateway QA configuration match local-only policy; compiled and runtime destinations must also be verified.'
} else {
    Add-Result 'Local client configuration' 'FAIL' 'A tracked local client origin or local build identity differs from the required target.'
}

if ($playerLauncherText -match 'reverse tcp:8080 tcp:8080' -and
    $playerE2eRunnerText -match 'reverse tcp:8080 tcp:8080' -and
    $playerE2eRunnerText -match '--remove tcp:8080') {
    Add-Result 'Player ADB reverse policy' 'PASS' 'Player uses explicit-device tcp:8080 reverse mapping to host loopback and removes only a tunnel created by the runner.'
} else {
    Add-Result 'Player ADB reverse policy' 'FAIL' 'Player local launchers do not establish, verify, and scope the approved ADB reverse tunnel.'
}

if ($androidTestConfigText -match '(?m)^\s+show-components:\s*always\s*$' -and
    $androidTestConfigText -match '(?m)^\s+show-details:\s*never\s*$' -and
    $startBackendText -match '--server\.address=127\.0\.0\.1') {
    Add-Result 'QA health and bind policy' 'PASS' 'Health component status is exposed only in the QA profile with details hidden; the guarded launcher binds to IPv4 loopback.'
} else {
    Add-Result 'QA health and bind policy' 'FAIL' 'QA health visibility or explicit loopback binding differs from the required safe configuration.'
}

$nodeVersionPath = Join-Path $repoRoot '.node-version'
$nodeCommand = Get-Command node.exe -ErrorAction SilentlyContinue
if (-not (Test-Path -LiteralPath $nodeVersionPath -PathType Leaf)) {
    Add-Result 'Node.js runtime' 'BLOCKED' 'Node.js or the repository-pinned .node-version file is unavailable.'
} else {
    $requiredNodeVersion = (Get-Content -LiteralPath $nodeVersionPath -Raw).Trim()
    $nodeCandidates = [System.Collections.Generic.List[string]]::new()
    if ($nodeCommand) { $nodeCandidates.Add($nodeCommand.Source) }
    if (-not [string]::IsNullOrWhiteSpace($env:LOCALAPPDATA)) {
        $portableNode = Join-Path $env:LOCALAPPDATA "BingoToolchains\node-v$requiredNodeVersion-win-x64\node.exe"
        if ((Test-Path -LiteralPath $portableNode -PathType Leaf) -and $portableNode -notin $nodeCandidates) {
            $nodeCandidates.Add($portableNode)
        }
    }
    $selectedNode = $null
    $installedNodeVersion = ''
    foreach ($candidate in $nodeCandidates) {
        $candidateVersion = (& $candidate --version 2>$null | Select-Object -First 1).TrimStart('v')
        if ($candidateVersion -ceq $requiredNodeVersion) {
            $selectedNode = $candidate
            $installedNodeVersion = $candidateVersion
            break
        }
        if ([string]::IsNullOrWhiteSpace($installedNodeVersion)) {
            $installedNodeVersion = $candidateVersion
        }
    }
    if ($selectedNode) {
        Add-Result 'Node.js runtime' 'PASS' "Node.js $installedNodeVersion matches .node-version via the selected local toolchain; executable path verified and omitted from evidence."
    } else {
        Add-Result 'Node.js runtime' 'BLOCKED' "No available Node.js executable matches repository .node-version $requiredNodeVersion; first discovered version was $installedNodeVersion."
    }
}

$javaCommand = Get-Command java.exe -ErrorAction SilentlyContinue
$javaVersionOutput = if ($javaCommand) { & $javaCommand.Source -version 2>&1 | Out-String } else { '' }
$javaHomeCandidate = if ($javaCommand) {
    Split-Path -Parent (Split-Path -Parent $javaCommand.Source)
} else { '' }
if ($javaVersionOutput -match 'version "25(?:\.|")' -and
    (Test-Path -LiteralPath (Join-Path $javaHomeCandidate 'bin\javac.exe') -PathType Leaf) -and
    $startBackendText -match 'version "25' -and $startBackendText -match 'JAVA_HOME') {
    Add-Result 'Backend JDK 25' 'PASS' 'JDK 25 is installed; the guarded launcher selects it for Maven and the backend process without changing global Java settings.'
} else {
    Add-Result 'Backend JDK 25' 'BLOCKED' 'An installed JDK 25 and guarded process-scoped selection are required for the Spring Boot backend build.'
}

$gatewayJavaMajor = if ($javaVersionOutput -match 'version "(?<major>\d+)') {
    [int]$Matches.major
} else { 0 }
$gatewayJdkAvailable = $gatewayJavaMajor -in @(17, 25) -and
    (Test-Path -LiteralPath (Join-Path $javaHomeCandidate 'bin\javac.exe') -PathType Leaf)
if ($gatewayJdkAvailable) {
    Add-Result 'Gateway Java runtime' 'PASS' "Payment Gateway Gradle runtime is JDK $gatewayJavaMajor; JDK 17 and validated JDK 25 are supported, with Java/Kotlin bytecode targets remaining 17."
} else {
    Add-Result 'Gateway Java runtime' 'BLOCKED' 'Payment Gateway Gradle requires a JDK 17 or validated JDK 25 selected for this process; set JAVA_HOME to a matching JDK.'
}

$flutterCommand = Get-Command flutter.bat -ErrorAction SilentlyContinue
if ($null -eq $flutterCommand) {
    Add-Result 'Flutter Android toolchain' 'BLOCKED' 'Flutter is unavailable for the Player Android build.'
} else {
    $flutterDoctorOutput = & $flutterCommand.Source doctor -v 2>&1 | Out-String
    $flutterDoctorExitCode = $LASTEXITCODE
    if ($flutterDoctorExitCode -eq 0 -and
        $flutterDoctorOutput -match 'Android toolchain - develop for Android devices' -and
        $flutterDoctorOutput -match 'Android SDK version 36\.0\.0' -and
        $flutterDoctorOutput -match 'Java version .*25') {
        Add-Result 'Flutter Android toolchain' 'PASS' 'Flutter doctor verifies Android SDK 36.0.0 and a compatible process-selected JDK 25.'
    } else {
        Add-Result 'Flutter Android toolchain' 'BLOCKED' 'Flutter doctor did not verify Android SDK 36.0.0 with a compatible Android JDK.'
    }
}

$sdkRoot = if (-not [string]::IsNullOrWhiteSpace($env:ANDROID_SDK_ROOT)) {
    $env:ANDROID_SDK_ROOT
} elseif (-not [string]::IsNullOrWhiteSpace($env:ANDROID_HOME)) {
    $env:ANDROID_HOME
} else {
    Join-Path $env:LOCALAPPDATA 'Android\Sdk'
}
$requiredSdkFiles = @(
    (Join-Path $sdkRoot 'platform-tools\adb.exe'),
    (Join-Path $sdkRoot 'emulator\emulator.exe'),
    (Join-Path $sdkRoot 'platforms\android-36\android.jar'),
    (Join-Path $sdkRoot 'build-tools\36.0.0\aapt.exe')
)
$missingSdkFiles = @($requiredSdkFiles | Where-Object { -not (Test-Path -LiteralPath $_ -PathType Leaf) })
if ($missingSdkFiles.Count -eq 0) {
    Add-Result 'Android SDK components' 'PASS' 'ADB, emulator, Android API 36 platform, and Build Tools 36.0.0 are installed.'
} else {
    Add-Result 'Android SDK components' 'BLOCKED' 'Required Android SDK components are missing; no SDK download was attempted.'
}

if ($androidTestConfigText -match '(?m)^\s+host:\s*127\.0\.0\.1\s*$' -and
    $androidTestConfigText -match '(?m)^\s+external-delivery-enabled:\s*false\s*$' -and
    $androidTestConfigText -match '(?s)fcm:\s*\r?\n\s+enabled:\s*false' -and
    $startBackendText -match '--spring\.mail\.host=127\.0\.0\.1' -and
    $startBackendText -match '--app\.notifications\.external-delivery-enabled=false' -and
    $startBackendText -match '--app\.notifications\.fcm\.enabled=false') {
    Add-Result 'Notification routing' 'PASS' 'Functional QA mail is loopback-only and external/push delivery is disabled by the QA lane and guarded launcher.'
} else {
    Add-Result 'Notification routing' 'FAIL' 'The functional QA lane or guarded launcher does not enforce loopback-only mail and disabled external delivery.'
}

if ($androidTestConfigText -match '(?m)^\s+url:\s*\$\{BINGO_TEST_MYSQL_URL\}\s*$' -and
    $androidTestConfigText -match '(?m)^\s+username:\s*\$\{BINGO_TEST_MYSQL_USERNAME\}\s*$' -and
    $androidTestConfigText -match '(?m)^\s+password:\s*\$\{BINGO_TEST_MYSQL_PASSWORD\}\s*$' -and
    $androidTestConfigText -match '(?m)^\s+schemas:\s*bingo_qa_test\s*$' -and
    $androidTestConfigText -match '(?m)^\s+default-schema:\s*bingo_qa_test\s*$' -and
    $androidTestConfigText -match '(?m)^\s+create-schemas:\s*false\s*$' -and
    $androidTestConfigText -match '(?m)^\s+ddl-auto:\s*validate\s*$' -and
    $androidTestConfigText -match '(?m)^\s+clean-disabled:\s*true\s*$') {
    Add-Result 'Android-test datasource and Flyway scope' 'PASS' 'The local-functional QA lane requires explicit credentials and pins Flyway to bingo_qa_test without schema creation or cleanup.'
} else {
    Add-Result 'Android-test datasource and Flyway scope' 'FAIL' 'The local-functional QA lane does not fail closed on missing datasource credentials or pin safe Flyway/Hibernate behavior to bingo_qa_test.'
}

$databaseListeners = @(Get-LocalListeners -Port 3306)
$databaseListenerVerified = $false
if ($databaseListeners.Count -eq 0) {
    Add-Result 'Database listener binding' 'BLOCKED' 'No local MySQL listener is available on port 3306.'
} elseif ($databaseListeners.Count -ne 1 -or $databaseListeners[0].LocalAddress -cne '127.0.0.1') {
    Add-Result 'Database listener binding' 'FAIL' 'MySQL must have exactly one port 3306 listener bound to 127.0.0.1; no database identity query was sent.'
} else {
    Add-Result 'Database listener binding' 'PASS' 'MySQL port 3306 is bound only to loopback.'
    $databaseListenerVerified = $true
}

$databaseServiceVerified = $false
if (-not $databaseListenerVerified) {
    Add-Result 'MySQL service identity' 'BLOCKED' 'The loopback listener must pass before its local service identity can be verified.'
} else {
    $listenerPid = [int]$databaseListeners[0].OwningProcess
    $mysqlService = Get-CimInstance Win32_Service -Filter "Name='MySQL80'" -ErrorAction SilentlyContinue
    $mysqlServiceProcess = if ($null -ne $mysqlService) {
        Get-CimInstance Win32_Process -Filter "ProcessId=$([int]$mysqlService.ProcessId)" -ErrorAction SilentlyContinue
    } else { $null }
    $mysqlProcess = Get-CimInstance Win32_Process -Filter "ProcessId=$listenerPid" -ErrorAction SilentlyContinue
    if ($null -eq $mysqlService -or $mysqlService.State -cne 'Running' -or
        $null -eq $mysqlServiceProcess -or $null -eq $mysqlProcess) {
        Add-Result 'MySQL service identity' 'BLOCKED' 'Could not verify a running MySQL80 service and both listener/service process identities.'
    } else {
        try {
            $mysqlServiceIdentity = Assert-AndroidTestLocalMysqlServiceIdentity `
                -ListenerAddress ([string]$databaseListeners[0].LocalAddress) `
                -ListenerProcessId $listenerPid `
                -ListenerProcessName ([string]$mysqlProcess.Name) `
                -ListenerParentProcessId ([int]$mysqlProcess.ParentProcessId) `
                -ServiceName ([string]$mysqlService.Name) `
                -ServiceState ([string]$mysqlService.State) `
                -ServiceProcessId ([int]$mysqlService.ProcessId) `
                -ServiceProcessName ([string]$mysqlServiceProcess.Name) `
                -ServicePathName ([string]$mysqlService.PathName)
            Add-Result 'MySQL service identity' 'PASS' 'Port 3306 is owned by or a direct child of the running MySQL80 mysqld service; its active defaults file is present.'
            $databaseServiceVerified = $true
        } catch {
            $message = $_.Exception.Message
            $status = if ($message -match 'defaults file could not be verified') { 'BLOCKED' } else { 'FAIL' }
            Add-Result 'MySQL service identity' $status `
                "The MySQL listener failed local service identity verification; database queries were withheld. $message"
        }
    }
}

$testEnv = Join-Path $backendRoot '.env.test'
if (-not (Test-Path -LiteralPath $testEnv -PathType Leaf)) {
    Add-Result 'Functional QA DB configuration' 'BLOCKED' 'Ignored bingo-backend/.env.test is missing.'
} elseif (-not (Test-GitIgnoredLocalFile -Path $testEnv)) {
    Add-Result 'Functional QA DB configuration' 'FAIL' 'bingo-backend/.env.test is not Git-ignored; target was not read.'
} else {
    $testUrl = Get-LocalSetting -Path $testEnv -Name 'BINGO_TEST_MYSQL_URL'
    try {
        Import-Module (Join-Path $PSScriptRoot 'AndroidTestBackendPolicy.psm1') -Force
        $null = Assert-AndroidTestDatasource -JdbcUrl $testUrl
        Add-Result 'Functional QA DB configuration' 'PASS' 'Configured target matches local 127.0.0.1:3306/bingo_qa_test; credentials were not displayed.'
    } catch {
        Add-Result 'Functional QA DB configuration' 'FAIL' 'Configured target failed the existing Android-test datasource guard.'
    }
}

$sourceMigrationRoot = Join-Path $backendRoot 'src\main\resources\db\migration'
$sourceMigrations = @(
    (Join-Path $sourceMigrationRoot 'common'),
    (Join-Path $sourceMigrationRoot 'test'),
    (Join-Path $sourceMigrationRoot 'history-release')
)
$sourceFlywayVersions = @(
    foreach ($migrationDirectory in $sourceMigrations) {
        if (Test-Path -LiteralPath $migrationDirectory -PathType Container) {
            Get-ChildItem -LiteralPath $migrationDirectory -File -Recurse |
                ForEach-Object { if ($_.Name -match '^V(\d+(?:\.\d+)*)__') { $matches[1] } }
        }
    }
)
$expectedFunctionalFlyway = if ($sourceFlywayVersions.Count -gt 0) {
    Get-LocalQaFlywayVersionMaximum -Versions $sourceFlywayVersions
} else { 0 }
if (-not $databaseListenerVerified -or -not $databaseServiceVerified) {
    Add-Result $functionalDatabaseComponent 'BLOCKED' 'Database identity/grant/Flyway queries were withheld because the loopback listener is not fully verified as the local MySQL80 service.'
} elseif ($expectedFunctionalFlyway -gt 0) {
    Test-ReadOnlyDatabase -Component $functionalDatabaseComponent `
        -Prefix 'BINGO_QA_READONLY_MYSQL' -Schema 'bingo_qa_test' `
        -ExpectedFlyway ([int]$expectedFunctionalFlyway) `
        -SourceVersions $sourceFlywayVersions -Functional
} else {
    Add-Result $functionalDatabaseComponent 'BLOCKED' 'Could not determine the current source Flyway version.'
}

$mavenEnv = Join-Path $backendRoot '.env.maven-test'
$mavenRunner = Join-Path $PSScriptRoot 'Invoke-RewardIntegrationTests.ps1'
$mavenRunnerText = Get-Content -LiteralPath $mavenRunner -Raw
$mavenExpectedMatch = [regex]::Match($mavenRunnerText, "\`$requiredSchemaVersion\s*=\s*'(?<version>\d+)'")
$mavenConfigIgnored = (Test-Path -LiteralPath $mavenEnv -PathType Leaf) -and
    (Test-GitIgnoredLocalFile -Path $mavenEnv)
$mavenUrl = if ($mavenConfigIgnored) {
    Get-LocalSetting -Path $mavenEnv -Name 'BINGO_MAVEN_MYSQL_URL'
} else { $null }
$mavenUsername = if ($mavenConfigIgnored) {
    Get-LocalSetting -Path $mavenEnv -Name 'BINGO_MAVEN_MYSQL_USERNAME'
} else { $null }
$mavenTargetUri = $null
$mavenTargetOk = $mavenUrl -and $mavenUrl.StartsWith('jdbc:mysql://', [StringComparison]::OrdinalIgnoreCase) -and
    [Uri]::TryCreate(($mavenUrl -replace '^jdbc:', ''), [UriKind]::Absolute, [ref]$mavenTargetUri) -and
    (Test-LoopbackHost -HostName $mavenTargetUri.Host) -and
    $mavenTargetUri.Host -ceq '127.0.0.1' -and
    $mavenTargetUri.Port -eq 3306 -and
    $mavenTargetUri.AbsolutePath.Trim('/') -ceq 'bingo_qa_maven_test' -and
    $mavenUsername -ceq 'bingo_qa_maven_runner' -and
    $mavenUrl -notmatch '(?i)createDatabaseIfNotExist\s*=\s*true'
if (-not (Test-Path -LiteralPath $mavenEnv -PathType Leaf)) {
    Add-Result 'Maven DB configuration' 'BLOCKED' 'Ignored .env.maven-test is missing.'
} elseif (-not $mavenConfigIgnored) {
    Add-Result 'Maven DB configuration' 'FAIL' '.env.maven-test is not Git-ignored; target was not used.'
} elseif (-not $mavenTargetOk -or -not $mavenExpectedMatch.Success) {
    Add-Result 'Maven DB configuration' 'FAIL' 'Maven target or existing guarded runner does not match the local disposable schema.'
} else {
    Add-Result 'Maven DB configuration' 'PASS' 'Configured target matches the guarded local bingo_qa_maven_test lane; no integration tests were run.'
    if (-not $databaseListenerVerified -or -not $databaseServiceVerified) {
        Add-Result 'Maven DB isolation' 'BLOCKED' 'Database identity/grant/Flyway queries were withheld because the loopback listener is not fully verified as the local MySQL80 service.'
    } else {
        Test-ReadOnlyDatabase -Component 'Maven DB isolation' `
            -Prefix 'BINGO_QA_MAVEN_READONLY_MYSQL' -Schema 'bingo_qa_maven_test' `
            -ExpectedFlyway ([int]$mavenExpectedMatch.Groups['version'].Value) `
            -SourceVersions @($sourceFlywayVersions | Where-Object {
                (Compare-LocalQaFlywayVersions -Left $_ `
                    -Right $mavenExpectedMatch.Groups['version'].Value) -le 0
            })
    }
}

if ($accountConfigurationReady) {
    Add-Result 'Test account configuration' 'PASS' 'Ignored local Admin and Player credential files contain the required keys; values were not displayed.'
} else {
    Add-Result 'Test account configuration' 'BLOCKED' 'Required ignored local Admin/Player test account configuration is unavailable or incomplete.'
}

Test-LocalAdmin
Test-LocalWebsite

$backendListeners = @(Get-LocalListeners -Port 8080)
if ($backendListeners.Count -eq 0) {
    Add-Result 'Backend runtime' 'BLOCKED' 'No verified backend is listening on 127.0.0.1:8080; do not substitute the development launcher.'
} else {
    try {
        Import-Module (Join-Path $PSScriptRoot 'AndroidTestBackendPolicy.psm1') -Force
        $backendVerification = Get-VerifiedAndroidTestBackendIdentity `
            -RepositoryRoot $repoRoot -ExpectedRunId $runId
        $backendIdentity = $backendVerification.Identity
        $verifiedBackendIdentity = $backendIdentity
        if ($backendIdentity.mysqlUsername -notmatch '^[A-Za-z0-9_]+$' -or
            $backendIdentity.mysqlAuthenticatedIdentity -notmatch '^[A-Za-z0-9_]+@(localhost|127\.0\.0\.1)$') {
            throw 'Runtime MySQL identity is not local.'
        }
        Add-Result 'Backend runtime' 'PASS' 'Live PID/start time, run-specific logs, artifact/hash, source commit/fingerprint, runtime identity, loopback bind, and database health verified.'
    } catch {
        Add-Result 'Backend runtime' 'BLOCKED' 'Current listener lacks a complete run-specific local identity, process, artifact, source, log, or database-health proof.'
    }
}

$requestedLoginRoles = @(Get-LocalQaRequestedLoginRoles -RequestedScope $RequestedScope)
$loginResults = @{}
foreach ($loginRole in @('ADMIN', 'PLAYER')) {
    $component = if ($loginRole -eq 'ADMIN') { 'Admin local login' } else { 'Player local login' }
    if ($loginRole -notin $requestedLoginRoles) {
        Add-Result $component 'NOT_EXECUTED' "Login was not requested by scope '$RequestedScope'; no credential was submitted."
        continue
    }
    if (-not $accountConfigurationReady) {
        Add-Result $component 'BLOCKED' 'Authorized local account configuration is unavailable; no login attempt was sent.'
        continue
    }
    if (-not (Test-ComponentsPass -Components (Get-LocalQaLoginGateComponents))) {
        Add-Result $component 'BLOCKED' 'Login was not attempted because backend runtime, loopback database isolation, notification, and bind safeguards were not all established.'
        continue
    }

    if ($loginRole -eq 'ADMIN') {
        $loginResults[$loginRole] = Invoke-LocalQaLogin -Path '/api/v1/admin/login' `
            -Credentials @{ email = [string]$adminSettings['BINGO_E2E_ADMIN_EMAIL']; password = [string]$adminSettings['BINGO_E2E_ADMIN_PASSWORD'] } `
            -Role 'ADMIN'
        $adminSettings['BINGO_E2E_ADMIN_PASSWORD'] = $null
    } else {
        $loginResults[$loginRole] = Invoke-LocalQaLogin -Path '/api/v1/auth/login' `
            -Credentials @{ phoneNumber = [string]$playerSettings.BINGO_QA_PLAYER_001_PHONE; password = [string]$playerSettings.BINGO_QA_PLAYER_001_PIN } `
            -Role 'PLAYER'
        $playerSettings.BINGO_QA_PLAYER_001_PIN = $null
    }
    $status = if ($loginResults[$loginRole].Authenticated) { 'PASS' } else { 'BLOCKED' }
    Add-Result $component $status $loginResults[$loginRole].Detail
}

if ($requestedLoginRoles.Count -eq 0) {
    Add-Result 'Test account availability' 'NOT_EXECUTED' "Application authentication is outside requested scope '$RequestedScope'."
} elseif (@($loginResults.Values | Where-Object { -not $_.Authenticated }).Count -eq 0 -and
    $loginResults.Count -eq $requestedLoginRoles.Count) {
    Add-Result 'Test account availability' 'PASS' 'Every requested local application login succeeded; no credential or token was retained.'
} elseif (-not $accountConfigurationReady) {
    Add-Result 'Test account availability' 'BLOCKED' 'Login was not attempted because authorized local account configuration is unavailable.'
} elseif (-not (Test-ComponentsPass -Components (Get-LocalQaLoginGateComponents))) {
    Add-Result 'Test account availability' 'BLOCKED' 'Login was not attempted because backend, database, notification, and bind safeguards were not all established.'
} else {
    Add-Result 'Test account availability' 'BLOCKED' 'At least one requested local application login was rejected or could not be verified.'
}

$adb = Get-Command adb.exe -ErrorAction SilentlyContinue
if ($null -eq $adb) {
    foreach ($sdkRoot in @($env:ANDROID_SDK_ROOT, $env:ANDROID_HOME, (Join-Path $env:LOCALAPPDATA 'Android\Sdk'))) {
        if (-not [string]::IsNullOrWhiteSpace($sdkRoot)) {
            $candidate = Join-Path $sdkRoot 'platform-tools\adb.exe'
            if (Test-Path -LiteralPath $candidate -PathType Leaf) {
                $adb = [pscustomobject]@{ Source = $candidate }
                break
            }
        }
    }
}
if ($null -eq $adb) {
    Add-Result 'Android emulator allocation' 'BLOCKED' 'ADB is not available; no emulator was started or modified.'
    Add-Result 'Player emulator readiness' 'BLOCKED' 'Cannot inspect a Player emulator without ADB.'
    Add-Result 'Gateway emulator readiness' 'BLOCKED' 'Cannot inspect a Gateway emulator without ADB.'
    Add-Result 'Player local build' 'BLOCKED' 'Cannot inspect the explicit Player emulator without ADB.'
    Add-Result 'Gateway qaDebug build' 'BLOCKED' 'Cannot inspect the explicit Gateway emulator without ADB.'
    Add-Result 'Gateway runtime configuration' 'BLOCKED' 'Cannot verify an installed Gateway runtime without ADB.'
} else {
    $deviceList = & $adb.Source devices 2>$null
    if ($LASTEXITCODE -ne 0) {
        Add-Result 'Android emulator allocation' 'FAIL' 'ADB device discovery failed.'
        Add-Result 'Player emulator readiness' 'BLOCKED' 'ADB device discovery failed.'
        Add-Result 'Gateway emulator readiness' 'BLOCKED' 'ADB device discovery failed.'
        Add-Result 'Player local build' 'BLOCKED' 'ADB device discovery failed.'
        Add-Result 'Gateway qaDebug build' 'BLOCKED' 'ADB device discovery failed.'
        Add-Result 'Gateway runtime configuration' 'BLOCKED' 'ADB device discovery failed.'
    } else {
        $connectedSerials = @(
            $deviceList | ForEach-Object {
                if ([string]$_ -match '^(emulator-\d+)\s+device$') { $matches[1] }
            }
        )
        $deviceFacts = @(
            foreach ($serial in $connectedSerials) {
                $health = Test-Emulator -Adb $adb.Source -Serial $serial -Package 'qa.health.probe'
                $playerInstall = Test-Emulator -Adb $adb.Source -Serial $serial -Package 'com.bakaroo.bingo_app'
                $gatewayInstall = Test-Emulator -Adb $adb.Source -Serial $serial `
                    -Package 'com.bakaroo.bingogateway.qa' -Gateway
                [pscustomobject]@{
                    Serial = $serial
                    Healthy = [bool]$health.Healthy
                    PlayerInstalled = [bool]$playerInstall.PackageInstalled
                    GatewayInstalled = [bool]$gatewayInstall.PackageInstalled
                    GatewayUseAllowed = [bool]$gatewayInstall.Healthy
                }
            }
        )
        $healthyDevices = @($deviceFacts | Where-Object Healthy)
        $selectedPlayer = if ($PlayerSerial) {
            $deviceFacts | Where-Object Serial -CEQ $PlayerSerial | Select-Object -First 1
        } else {
            @($healthyDevices | Where-Object PlayerInstalled | Select-Object -First 1) +
                @($healthyDevices | Where-Object PlayerInstalled -eq $false | Select-Object -First 1) |
                Select-Object -First 1
        }
        if (-not $selectedPlayer -and -not $PlayerSerial -and $healthyDevices.Count -gt 0) {
            $selectedPlayer = $healthyDevices | Select-Object -First 1
        }
        $selectedPlayerSerial = if ($selectedPlayer) { [string]$selectedPlayer.Serial } else { '' }
        $selectedGateway = if ($GatewaySerial) {
            $deviceFacts | Where-Object Serial -CEQ $GatewaySerial | Select-Object -First 1
        } else {
            @($healthyDevices | Where-Object {
                $_.GatewayUseAllowed -and $_.GatewayInstalled -and $_.Serial -cne $selectedPlayerSerial
            } | Select-Object -First 1) +
                @($healthyDevices | Where-Object {
                    $_.GatewayUseAllowed -and $_.Serial -cne $selectedPlayerSerial
                } | Select-Object -First 1) |
                Select-Object -First 1
        }
        if (-not $selectedGateway -and -not $GatewaySerial -and $selectedPlayer) {
            $selectedGateway = $healthyDevices | Where-Object {
                $_.Serial -cne $selectedPlayer.Serial -and $_.GatewayUseAllowed
            } | Select-Object -First 1
        }
        $selectedGatewaySerial = if ($selectedGateway) { [string]$selectedGateway.Serial } else { '' }
        $twoHealthy = $selectedPlayer -and $selectedGateway -and
            $selectedPlayer.Serial -cne $selectedGateway.Serial -and
            $selectedPlayer.Healthy -and $selectedGateway.Healthy -and $selectedGateway.GatewayUseAllowed
        if ($selectedPlayer -and $selectedPlayer.Healthy) {
            Add-Result 'Player emulator readiness' 'PASS' "Player emulator $($selectedPlayer.Serial) is independently responsive."
        } else {
            Add-Result 'Player emulator readiness' 'BLOCKED' 'No responsive Player emulator is available.'
        }
        if ($selectedGateway -and $selectedGateway.Healthy -and $selectedGateway.GatewayUseAllowed -and
            $selectedGateway.Serial -cne $selectedPlayerSerial) {
            Add-Result 'Gateway emulator readiness' 'PASS' "Gateway emulator $($selectedGateway.Serial) is independently responsive and not showing the development application."
        } else {
            Add-Result 'Gateway emulator readiness' 'BLOCKED' 'No separate responsive Gateway emulator is available without the development app in foreground.'
        }
        if ($twoHealthy) {
            Add-Result 'Android emulator allocation' 'PASS' "Independent responsive emulators selected (Player=$selectedPlayerSerial; Gateway=$selectedGatewaySerial); installation state was checked separately."
        } else {
            Add-Result 'Android emulator allocation' 'BLOCKED' "Two distinct responsive emulators could not be allocated (Player=$selectedPlayerSerial; Gateway=$selectedGatewaySerial)."
        }

        if (-not $selectedPlayer) {
            Add-Result 'Player local build' 'BLOCKED' 'No responsive Player emulator is available.'
            Add-Result 'Player runtime destination' 'BLOCKED' 'No responsive Player emulator is available for run-specific API/WebSocket runtime verification.'
        } else {
            $player = Test-Emulator -Adb $adb.Source -Serial $selectedPlayer.Serial -Package 'com.bakaroo.bingo_app'
            if (-not $player.Healthy) {
                Add-Result 'Player local build' 'BLOCKED' $player.Detail
            } elseif (-not $player.PackageInstalled) {
                Add-Result 'Player local build' 'BLOCKED' 'Expected local-debug Player package is absent or not debuggable.'
            } else {
                Add-Result 'Player local build' 'PASS' 'Expected debuggable Player package is present on a responsive explicit emulator; package identity does not prove its backend destination.'
            }
            if ($verifiedBackendIdentity) {
                $playerRuntimeEvidence = Test-PlayerRuntimeDestinationEvidence `
                    -Serial $selectedPlayer.Serial -BackendIdentity $verifiedBackendIdentity
            } else {
                $playerRuntimeEvidence = [pscustomobject]@{
                    Verified = $false
                    Detail = 'Current guarded backend identity is unavailable; no prior Player evidence can prove the destination.'
                }
            }
            $playerRuntimeStatus = if ($playerRuntimeEvidence.Verified) { 'PASS' } else { 'BLOCKED' }
            Add-Result 'Player runtime destination' $playerRuntimeStatus $playerRuntimeEvidence.Detail
        }

        if (-not $selectedGateway) {
            Add-Result 'Gateway qaDebug build' 'BLOCKED' 'No separate responsive Gateway emulator is available.'
            Add-Result 'Gateway runtime configuration' 'BLOCKED' 'No responsive Gateway runtime is available for destination verification.'
        } else {
            $gateway = Test-Emulator -Adb $adb.Source -Serial $selectedGateway.Serial `
                -Package 'com.bakaroo.bingogateway.qa' -Gateway
            if (-not $gateway.Healthy -or -not $gateway.PackageInstalled) {
                Add-Result 'Gateway qaDebug build' 'BLOCKED' $gateway.Detail
                Add-Result 'Gateway runtime configuration' 'BLOCKED' 'No responsive installed qaDebug Gateway runtime is available for destination verification.'
            } else {
                try {
                    $gatewayApkSha256 = Get-InstalledGatewayBaseApkSha256 `
                        -Adb $adb.Source -Serial $selectedGateway.Serial
                } catch {
                    $gatewayApkSha256 = ''
                }
                $gatewayActivity = Invoke-AdbRead -Adb $adb.Source -Serial $selectedGateway.Serial `
                    -Arguments @('shell', 'dumpsys', 'activity', 'activities')
                $gatewayForeground = $gatewayActivity.ExitCode -eq 0 -and
                    ($gatewayActivity.Output -join "`n") -match 'mResumedActivity.*com\.bakaroo\.bingogateway\.qa'
                if ($gatewayForeground) {
                    $uiDumpPath = "/sdcard/qa-gateway-runtime-$runId.xml"
                    $dumpResult = Invoke-AdbRead -Adb $adb.Source -Serial $selectedGateway.Serial `
                        -Arguments @('shell', 'uiautomator', 'dump', $uiDumpPath)
                    $dumpContent = if ($dumpResult.ExitCode -eq 0) {
                        Invoke-AdbRead -Adb $adb.Source -Serial $selectedGateway.Serial `
                            -Arguments @('shell', 'cat', $uiDumpPath)
                    } else { $null }
                    $null = Invoke-AdbRead -Adb $adb.Source -Serial $selectedGateway.Serial `
                        -Arguments @('shell', 'rm', '-f', $uiDumpPath)
                    $gatewayRuntimeTargetVerified = $dumpContent -and $dumpContent.ExitCode -eq 0 -and
                        ($dumpContent.Output -join "`n") -match '10\.0\.2\.2' -and
                        $gatewayApkSha256 -match '^[0-9A-Fa-f]{64}$' -and
                        $gatewaySourceFingerprint -match '^[0-9A-Fa-f]{64}$' -and
                        $currentSourceCommit -match '^[0-9A-Fa-f]{40}$'
                } else {
                    $gatewayRuntimeTargetVerified = $false
                }
                Add-Result 'Gateway qaDebug build' 'PASS' 'Expected qa-debug package is installed on the selected responsive emulator.'
                if ($gatewayRuntimeTargetVerified) {
                    Add-Result 'Gateway runtime configuration' 'PASS' "Foreground qaDebug UI exposes 10.0.2.2; installed base APK SHA-256=$gatewayApkSha256; source commit=$currentSourceCommit; Gateway source fingerprint=$gatewaySourceFingerprint."
                } else {
                    $gatewayRuntimeEvidence = Test-GatewayRuntimeEvidence `
                        -DeviceSerial $selectedGateway.Serial -ApkSha256 $gatewayApkSha256
                    $gatewayRuntimeStatus = if ($gatewayRuntimeEvidence.Verified) { 'PASS' } else { 'BLOCKED' }
                    Add-Result 'Gateway runtime configuration' $gatewayRuntimeStatus $gatewayRuntimeEvidence.Detail
                }
            }
        }
    }
}

if ($null -eq $adb -or -not $selectedGateway -or
    -not $selectedGateway.Healthy -or -not $selectedGateway.GatewayUseAllowed -or
    -not $verifiedBackendIdentity) {
    Add-Result 'Gateway API connectivity' 'BLOCKED' 'A current guarded backend identity and a separate responsive qaDebug Gateway emulator are required before the API probe is sent.'
} else {
    $gatewayHealthProbe = Invoke-AdbRead -Adb $adb.Source -Serial $selectedGateway.Serial `
        -Arguments @('shell', 'toybox', 'wget', '-T', '8', '-q', '-O', '-', 'http://10.0.2.2:8080/actuator/health')
    if ($gatewayHealthProbe.ExitCode -ne 0) {
        Add-Result 'Gateway API connectivity' 'BLOCKED' 'The Gateway emulator could not complete a local HTTP health request; no API connectivity is inferred from configuration evidence.'
    } else {
        try {
            $gatewayHealth = ($gatewayHealthProbe.Output -join '') | ConvertFrom-Json
            if ($gatewayHealth.status -ceq 'UP' -and $gatewayHealth.components.db.status -ceq 'UP') {
                Add-Result 'Gateway API connectivity' 'PASS' 'A read-only request from the Gateway emulator reached the current guarded backend at 10.0.2.2:8080 and reported backend/database UP; this verifies emulator-to-API reachability, not Gateway enrollment or heartbeat.'
            } else {
                Add-Result 'Gateway API connectivity' 'FAIL' 'The Gateway emulator reached the guarded health endpoint, but backend/database health did not report UP.'
            }
        } catch {
            Add-Result 'Gateway API connectivity' 'BLOCKED' 'The Gateway emulator health response did not contain verifiable backend/database status.'
        }
    }
}

Add-Result 'Financial posting approval' 'BLOCKED' 'Persistent QA has no separate financial posting approval; financial posting, settlement, and wallet credit remain disabled.'
Add-Result 'Local candidate SMS simulation' 'BLOCKED' 'No approved run-specific emulator SMS injection or local candidate-ingestion simulator is configured.'
$null = Add-Result 'External provider simulator' 'BLOCKED' 'No authorized local provider settlement simulator is configured; do not contact an external payment provider.'
$readiness = Get-LocalQaReadiness -Results $results.ToArray()
$componentReadiness = $readiness.Scopes
$requestedReadiness = $componentReadiness[$RequestedScope]
$unresolved = @(
    foreach ($readiness in $componentReadiness.GetEnumerator()) {
        foreach ($item in $readiness.Value.Unresolved) {
            [pscustomobject]@{
                Scope = $readiness.Key
                Component = $item.Component
                Status = $item.Status
                Detail = $item.Detail
            }
        }
    }
)
$approvalsRequired = @(Get-LocalQaApprovalRequirements -Results $results.ToArray())
$readinessReport = [ordered]@{
    generatedAt = [DateTimeOffset]::UtcNow.ToString('o')
    runId = $runId
    parentRunId = $runId
    attemptId = $AttemptId
    requestedScope = $RequestedScope
    requestedScopeStatus = $requestedReadiness.Status
    sourceCommit = $currentSourceCommit
    sourceFingerprint = $sourceBaseline.Fingerprint
    backendSourceFingerprint = $backendSourceFingerprint
    gatewaySourceFingerprint = $gatewaySourceFingerprint
    remediationReportPath = $remediationReportPath
    deviceAllocation = [ordered]@{
        playerSerial = $selectedPlayerSerial
        gatewaySerial = $selectedGatewaySerial
    }
    componentReadiness = $componentReadiness
    results = @($results)
    unresolvedPrerequisites = $unresolved
    approvalsRequired = $approvalsRequired
}

if (Test-Path -LiteralPath $ReportPath) {
    throw "Refusing to overwrite existing readiness evidence: $ReportPath"
}
if (Test-Path -LiteralPath $readinessReport.remediationReportPath) {
    throw "Refusing to overwrite existing remediation evidence: $($readinessReport.remediationReportPath)"
}
if (-not (Test-Path -LiteralPath $reportParent -PathType Container)) {
    New-Item -ItemType Directory -Path $reportParent -Force | Out-Null
}
if (-not (Test-Path -LiteralPath $rawRunDirectory -PathType Container)) {
    New-Item -ItemType Directory -Path $rawRunDirectory -Force | Out-Null
}
$jsonReport = $readinessReport | ConvertTo-Json -Depth 10
$remediationLines = [System.Collections.Generic.List[string]]::new()
$remediationLines.Add('# Local QA Readiness and Remediation Report')
$remediationLines.Add('')
$remediationLines.Add("- Generated: $($readinessReport.generatedAt)")
$remediationLines.Add("- Run: $runId")
$remediationLines.Add("- Attempt: $AttemptId")
$remediationLines.Add("- Source fingerprint: $($sourceBaseline.Fingerprint)")
$remediationLines.Add("- Requested scope: $RequestedScope — $($requestedReadiness.Status)")
$remediationLines.Add('')
$remediationLines.Add('## Scope outcomes')
foreach ($scope in $componentReadiness.GetEnumerator()) {
    $remediationLines.Add("- **$($scope.Key): $($scope.Value.Status)**")
}
$remediationLines.Add('')
$remediationLines.Add('## Observed results')
foreach ($result in $results) {
    $remediationLines.Add("- **$($result.Status)** — $($result.Component): $($result.Detail)")
}
$remediationLines.Add('')
$remediationLines.Add('## Required approvals and unresolved gates')
foreach ($approval in $approvalsRequired) {
    $remediationLines.Add("- $approval")
}
$remediationLines.Add('')
$remediationLines.Add('No result is promoted from static configuration to runtime acceptance. Blocked database checks were not attempted, and no schema, grant, or service configuration was changed by this preflight.')
[System.IO.File]::WriteAllText(
    [System.IO.Path]::GetFullPath($readinessReport.remediationReportPath),
    ($remediationLines -join [Environment]::NewLine) + [Environment]::NewLine,
    [System.Text.UTF8Encoding]::new($false)
)
[System.IO.File]::WriteAllText(
    [System.IO.Path]::GetFullPath($ReportPath),
    $jsonReport + [Environment]::NewLine,
    [System.Text.UTF8Encoding]::new($false)
)

if ($OutputFormat -in @('Console', 'Both')) {
    $results | Format-Table -Property Component, Status, Detail -Wrap -AutoSize
    Write-Output "Infrastructure readiness: $($componentReadiness.Infrastructure.Status)"
    Write-Output "Functional infrastructure readiness: $($componentReadiness.FunctionalInfrastructure.Status)"
    Write-Output "Maven integration-test readiness: $($componentReadiness.MavenIntegrationTests.Status)"
    Write-Output "Backend readiness: $($componentReadiness.Backend.Status)"
    Write-Output "Admin readiness: $($componentReadiness.Admin.Status)"
    Write-Output "Website readiness: $($componentReadiness.Website.Status)"
    Write-Output "Player readiness: $($componentReadiness.Player.Status)"
    Write-Output "Gateway readiness: $($componentReadiness.Gateway.Status)"
    Write-Output "Financial scenario readiness: $($componentReadiness.FinancialScenarios.Status)"
    Write-Output "Financial posting scenario readiness: $($componentReadiness.FinancialPostingScenarios.Status)"
    Write-Output "External provider scenario readiness: $($componentReadiness.ExternalProviderScenarios.Status)"
    Write-Output "Full platform acceptance: $($componentReadiness.FullPlatformAcceptance.Status)"
    Write-Output "Requested scope ($RequestedScope): $($requestedReadiness.Status)"
    Write-Output "Readiness report: $([System.IO.Path]::GetFullPath($ReportPath))"
}
if ($OutputFormat -in @('Json', 'Both')) {
    Write-Output $jsonReport
}

if ($requestedReadiness.Status -eq 'FAIL') { exit 1 }
if ($requestedReadiness.Status -ne 'READY') { exit 2 }
exit 0
exit 0
