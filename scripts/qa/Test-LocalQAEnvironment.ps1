[CmdletBinding()]
param(
    [string]$PlayerSerial,
    [string]$GatewaySerial
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$results = [System.Collections.Generic.List[object]]::new()
$allowedHosts = @('localhost', '127.0.0.1', '::1')

function Add-Result {
    param(
        [Parameter(Mandatory)][string]$Component,
        [Parameter(Mandatory)][ValidateSet('PASS', 'FAIL', 'BLOCKED')][string]$Status,
        [Parameter(Mandatory)][string]$Detail
    )
    $results.Add([pscustomobject]@{
        Component = $Component
        Status = $Status
        Detail = $Detail
    })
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
    $listeners = Test-LoopbackListener -Port 5173 -Component 'Admin'
    if ($null -eq $listeners) { return }

    $pids = @($listeners | Select-Object -ExpandProperty OwningProcess -Unique)
    if ($pids.Count -ne 1) {
        Add-Result 'Admin' 'FAIL' 'Admin port has more than one owning process.'
        return
    }
    $commandLine = Get-ProcessCommandLine -ProcessId ([int]$pids[0])
    if ([string]::IsNullOrWhiteSpace($commandLine) -or
        $commandLine -notmatch '(?i)vite' -or $commandLine -notmatch '(?i)bingo-admin') {
        Add-Result 'Admin' 'FAIL' 'Port 5173 is not owned by the repository Admin Vite process.'
        return
    }

    $hostName = Get-LoopbackRequestHost -Listeners $listeners
    $rootUrl = "http://$hostName`:5173/"
    $page = Invoke-VerifiedLoopbackGet -Url $rootUrl
    if ($page.StatusCode -ne 200 -or $page.Redirect) {
        Add-Result 'Admin' 'FAIL' 'Local Admin did not return HTTP 200 without a redirect.'
        return
    }

    $module = Invoke-VerifiedLoopbackGet -Url "http://$hostName`:5173/src/api/http.ts"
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
    if ($apiUri.Scheme -cne 'http' -or
        -not (Test-LoopbackHost -HostName $apiUri.Host) -or $apiUri.Port -ne 8080) {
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
        -not (Test-LoopbackHost -HostName $uri.Host) -or $uri.Port -ne 3306 -or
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
        $identityOutput = & $mysql.Source --protocol=TCP --host=127.0.0.1 --port=3306 `
            "--user=$username" "--database=$Schema" --batch --raw --skip-column-names `
            --execute 'SELECT DATABASE(), CURRENT_USER(), @@port' 2>$null
        if ($LASTEXITCODE -ne 0 -or @($identityOutput).Count -ne 1) {
            Add-Result $Component 'FAIL' 'Read-only MySQL identity query failed.'
            return
        }
        $identity = ([string]$identityOutput[0]).Split([char]9)
        $account = if ($identity.Count -ge 2) { $identity[1] -split '@', 2 } else { @() }
        if ($identity.Count -ne 3 -or $identity[0] -cne $Schema -or
            $account.Count -ne 2 -or $account[0] -cne $username -or
            $account[1] -notin @('localhost', '127.0.0.1') -or $identity[2] -cne '3306') {
            Add-Result $Component 'FAIL' 'Authenticated database identity does not match the local read-only target.'
            return
        }

        $grantOutput = & $mysql.Source --protocol=TCP --host=127.0.0.1 --port=3306 `
            "--user=$username" "--database=$Schema" --batch --raw --skip-column-names `
            --execute 'SHOW GRANTS FOR CURRENT_USER()' 2>$null
        if ($LASTEXITCODE -ne 0 -or -not $grantOutput) {
            Add-Result $Component 'FAIL' 'Could not verify the read-only database grants.'
            return
        }
        $hasScopedSelect = $false
        foreach ($grant in $grantOutput) {
            $normalized = ([string]$grant).Replace('`', '').Trim().ToUpperInvariant()
            if ($normalized -match '^GRANT USAGE ON \*\.\* ') { continue }
            if ($normalized -match ('^GRANT SELECT ON ' + [regex]::Escape($Schema.ToUpperInvariant()) + '\.\* ')) {
                $hasScopedSelect = $true
                continue
            }
            Add-Result $Component 'FAIL' 'Database account has a grant beyond read-only access to the exact QA schema.'
            return
        }
        if (-not $hasScopedSelect) {
            Add-Result $Component 'FAIL' 'Database account lacks a schema-scoped SELECT grant.'
            return
        }

        $flywayOutput = & $mysql.Source --protocol=TCP --host=127.0.0.1 --port=3306 `
            "--user=$username" "--database=$Schema" --batch --raw --skip-column-names `
            --execute 'SELECT version, success FROM flyway_schema_history ORDER BY installed_rank DESC LIMIT 1' 2>$null
        if ($LASTEXITCODE -ne 0 -or @($flywayOutput).Count -ne 1) {
            Add-Result $Component 'FAIL' 'Read-only Flyway history query failed.'
            return
        }
        $flyway = ([string]$flywayOutput[0]).Split([char]9)
        if ($flyway.Count -ne 2 -or $flyway[1] -ne '1' -or
            [int]$flyway[0] -ne $ExpectedFlyway) {
            Add-Result $Component 'FAIL' 'Database Flyway history is unsuccessful or does not match the expected source version.'
            return
        }
        Add-Result $Component 'PASS' 'Local schema, authenticated read-only identity, exact-schema grants, and Flyway version verified.'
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

$backendRoot = Join-Path $repoRoot 'bingo-backend'
$adminConfig = Join-Path $repoRoot 'bingo-admin\vite.config.ts'
$playerLauncher = Join-Path $repoRoot 'scripts\Run-BingoLocal.ps1'
$gatewayGradle = Join-Path $repoRoot 'bingo-payment-gateway\app\build.gradle.kts'
$androidTestConfig = Join-Path $backendRoot 'src\test\resources\application-android-test.yml'
$startBackendScript = Join-Path $PSScriptRoot 'Start-AndroidTestBackend.ps1'

$adminConfigText = Get-Content -LiteralPath $adminConfig -Raw
$playerLauncherText = Get-Content -LiteralPath $playerLauncher -Raw
$gatewayGradleText = Get-Content -LiteralPath $gatewayGradle -Raw
$gatewayLocalFlavor = [regex]::Match($gatewayGradleText, '(?s)create\("local"\)\s*\{(?<body>.*?)\n\s*\}').Groups['body'].Value
$androidTestConfigText = Get-Content -LiteralPath $androidTestConfig -Raw
$startBackendText = Get-Content -LiteralPath $startBackendScript -Raw

if ($adminConfigText -match "http://localhost:8080" -and
    $playerLauncherText -match '10\.0\.2\.2' -and
    $playerLauncherText -match 'reverse tcp:8080 tcp:8080' -and
    $playerLauncherText -match 'ws://\$\{apiHost\}:8080/ws' -and
    $gatewayLocalFlavor -match 'applicationIdSuffix\s*=\s*"\.local"' -and
    $gatewayLocalFlavor -match 'BACKEND_BASE_URL.*10\.0\.2\.2:8080') {
    Add-Result 'Local client configuration' 'PASS' 'Admin, Player API/WebSocket, approved tunnel, and Gateway localDebug origins match the local-only policy.'
} else {
    Add-Result 'Local client configuration' 'FAIL' 'A tracked local client origin or local build identity differs from the required target.'
}

if ($androidTestConfigText -match '(?m)^\s+host:\s*127\.0\.0\.1\s*$' -and
    $androidTestConfigText -match '(?m)^\s+external-delivery-enabled:\s*false\s*$' -and
    $androidTestConfigText -match '(?s)fcm:\s*\r?\n\s+enabled:\s*false' -and
    $startBackendText -match '--spring\.mail\.host=127\.0\.0\.1' -and
    $startBackendText -match '--app\.notifications\.external-delivery-enabled=false' -and
    $startBackendText -match '--app\.notifications\.fcm\.enabled=false') {
    Add-Result 'Notification routing' 'PASS' 'Android-test mail is loopback-only and external/push delivery is disabled by test profile and guarded launcher.'
} else {
    Add-Result 'Notification routing' 'FAIL' 'Local test profile or guarded launcher does not enforce loopback-only mail and disabled external delivery.'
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
    (Join-Path $sourceMigrationRoot 'test')
)
$sourceFlywayVersions = @(
    foreach ($migrationDirectory in $sourceMigrations) {
        if (Test-Path -LiteralPath $migrationDirectory -PathType Container) {
            Get-ChildItem -LiteralPath $migrationDirectory -File -Recurse |
                ForEach-Object { if ($_.Name -match '^V(\d+)__') { [int]$matches[1] } }
        }
    }
)
$expectedFunctionalFlyway = if ($sourceFlywayVersions.Count -gt 0) {
    ($sourceFlywayVersions | Measure-Object -Maximum).Maximum
} else { 0 }
if ($expectedFunctionalFlyway -gt 0) {
    Test-ReadOnlyDatabase -Component 'Functional QA DB isolation' `
        -Prefix 'BINGO_QA_READONLY_MYSQL' -Schema 'bingo_qa_test' `
        -ExpectedFlyway $expectedFunctionalFlyway -Functional
} else {
    Add-Result 'Functional QA DB isolation' 'BLOCKED' 'Could not determine the current source Flyway version.'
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
    Test-ReadOnlyDatabase -Component 'Maven DB isolation' `
        -Prefix 'BINGO_QA_MAVEN_READONLY_MYSQL' -Schema 'bingo_qa_maven_test' `
        -ExpectedFlyway ([int]$mavenExpectedMatch.Groups['version'].Value)
}

$adminSecrets = Join-Path $repoRoot 'bingo-admin\.env.qa'
$playerSecrets = Join-Path $repoRoot 'bingo-player\e2e-secrets.json'
$accountConfigurationReady = $false
if ((Test-Path -LiteralPath $adminSecrets -PathType Leaf) -and
    (Test-Path -LiteralPath $playerSecrets -PathType Leaf) -and
    (Test-GitIgnoredLocalFile -Path $adminSecrets) -and
    (Test-GitIgnoredLocalFile -Path $playerSecrets)) {
    $adminKeys = @(
        foreach ($line in [System.IO.File]::ReadLines($adminSecrets)) {
            if ($line -match '^\s*(BINGO_E2E_ADMIN_EMAIL|BINGO_E2E_ADMIN_PASSWORD)=(.*?)\s*$' -and
                -not [string]::IsNullOrWhiteSpace($matches[2].Trim().Trim('"').Trim("'"))) {
                $matches[1]
            }
        }
    )
    try {
        $playerConfig = Get-Content -LiteralPath $playerSecrets -Raw | ConvertFrom-Json
        $accountConfigurationReady = @('BINGO_E2E_ADMIN_EMAIL', 'BINGO_E2E_ADMIN_PASSWORD') |
            Where-Object { $_ -notin $adminKeys } | Measure-Object | Select-Object -ExpandProperty Count
        $accountConfigurationReady = $accountConfigurationReady -eq 0 -and
            -not [string]::IsNullOrWhiteSpace([string]$playerConfig.BINGO_QA_PLAYER_001_PHONE) -and
            -not [string]::IsNullOrWhiteSpace([string]$playerConfig.BINGO_QA_PLAYER_001_PIN)
    } catch {
        $accountConfigurationReady = $false
    }
}
if ($accountConfigurationReady) {
    Add-Result 'Test account configuration' 'PASS' 'Ignored local Admin and Player credential files contain the required keys; values were not displayed.'
} else {
    Add-Result 'Test account configuration' 'BLOCKED' 'Required ignored local Admin/Player test account configuration is unavailable or incomplete.'
}
Add-Result 'Test account availability' 'BLOCKED' 'No login was attempted; account validity must be verified only against the verified local application.'

Test-LocalAdmin
Test-LocalWebsite

$backendListeners = @(Get-LocalListeners -Port 8080)
if ($backendListeners.Count -eq 0) {
    Add-Result 'Backend runtime' 'BLOCKED' 'No backend is listening on 127.0.0.1:8080; do not substitute the development launcher.'
} else {
    $backendPidList = @($backendListeners | Select-Object -ExpandProperty OwningProcess -Unique)
    $identityPath = Join-Path $repoRoot 'docs\qa\evidence\module-06a5\backend-identity-preflight.json'
    $nonLoopbackBackendListeners = @($backendListeners | Where-Object {
        $_.LocalAddress -notin @('127.0.0.1', '::1')
    })
    if ($nonLoopbackBackendListeners.Count -gt 0) {
        Add-Result 'Backend runtime' 'FAIL' 'Port 8080 is bound to a wildcard or non-loopback interface.'
    } elseif ($backendPidList.Count -ne 1 -or -not (Test-Path -LiteralPath $identityPath -PathType Leaf)) {
        Add-Result 'Backend runtime' 'BLOCKED' 'Backend listener lacks unique process identity or guarded startup evidence.'
    } else {
        try {
            $backendIdentity = Get-Content -LiteralPath $identityPath -Raw | ConvertFrom-Json
            $commandLine = Get-ProcessCommandLine -ProcessId ([int]$backendPidList[0])
            $artifactExists = Test-Path -LiteralPath ([string]$backendIdentity.artifactPath) -PathType Leaf
            $artifactMatches = $false
            if ($artifactExists) {
                $artifactMatches = (Get-FileHash -LiteralPath ([string]$backendIdentity.artifactPath) -Algorithm SHA256).Hash -eq
                    [string]$backendIdentity.artifactSha256
            }
            $policyModule = Join-Path $PSScriptRoot 'AndroidTestBackendPolicy.psm1'
            Import-Module $policyModule -Force
            $currentSourceFingerprint = Get-AndroidTestBackendSourceFingerprint -RepositoryRoot $repoRoot
            $resourcesPath = Join-Path $backendRoot 'src\test\resources'
            $resourcesUri = ([Uri]::new(($resourcesPath.TrimEnd('\') + '\'))).AbsoluteUri
            $processMatchesArtifact = Test-AndroidTestProcessCommandLine `
                -ProcessId ([int]$backendPidList[0]) `
                -JarPath ([string]$backendIdentity.artifactPath) `
                -TestResourcesUri $resourcesUri
            $runtimeLogDir = Join-Path $env:TEMP 'bingo-platform-module-06a5'
            $runtimeIdentityLine = @(
                Select-String -Path @(
                    (Join-Path $runtimeLogDir 'backend.stdout.log'),
                    (Join-Path $runtimeLogDir 'backend.stderr.log')
                ) -Pattern ('QA_TEST_RUNTIME_IDENTITY pid=' + [int]$backendIdentity.processId + ' ') `
                    -ErrorAction SilentlyContinue
            ) | Select-Object -Last 1
            $runtimeGuardsLine = @(
                Select-String -Path @(
                    (Join-Path $runtimeLogDir 'backend.stdout.log'),
                    (Join-Path $runtimeLogDir 'backend.stderr.log')
                ) -Pattern 'QA_TEST_RUNTIME_GUARDS .*' -ErrorAction SilentlyContinue
            ) | Select-Object -Last 1
            $runtimeIdentityText = [string]$runtimeIdentityLine.Line
            $runtimeGuardText = [string]$runtimeGuardsLine.Line
            $identityPattern = 'QA_TEST_RUNTIME_IDENTITY pid=' + [int]$backendIdentity.processId +
                ' profiles=android-test database=bingo_qa_test jdbcHost=127\.0\.0\.1 jdbcPort=3306 flyway=' +
                [regex]::Escape([string]$backendIdentity.flyway) + ' commit=' +
                [regex]::Escape([string]$backendIdentity.sourceCommit) + ' artifactSha256=' +
                [regex]::Escape([string]$backendIdentity.artifactSha256) + ' sourceSha256=' +
                [regex]::Escape([string]$backendIdentity.sourceSha256)
            $grantCheck = @($results | Where-Object {
                $_.Component -eq 'Functional QA DB isolation' -and $_.Status -eq 'PASS'
            }).Count -eq 1
            $expectedIdentity = $backendIdentity.profile -eq 'android-test' -and
                $backendIdentity.database -eq 'bingo_qa_test' -and
                $backendIdentity.jdbcHost -eq '127.0.0.1' -and
                [int]$backendIdentity.jdbcPort -eq 3306 -and
                $backendIdentity.backendUrl -eq 'http://127.0.0.1:8080' -and
                $backendIdentity.emulatorBackendUrl -eq 'http://10.0.2.2:8080' -and
                $backendIdentity.adminOrigin -eq 'http://127.0.0.1:5174' -and
                $backendIdentity.drawScheduler -eq 'disabled' -and
                $backendIdentity.financialPostingAndSimulation -eq 'disabled' -and
                [int]$backendIdentity.processId -eq [int]$backendPidList[0] -and
                $backendIdentity.mysqlAuthenticatedIdentity -match '^[A-Za-z0-9_]+@(localhost|127\.0\.0\.1)$' -and
                $backendIdentity.mysqlUsername -match '^[A-Za-z0-9_]+$' -and
                $backendIdentity.sourceSha256 -eq $currentSourceFingerprint -and
                $artifactMatches -and $processMatchesArtifact -and $grantCheck -and
                $commandLine -match '--spring\.profiles\.active=android-test' -and
                $commandLine -match '--spring\.flyway\.locations=classpath:db/migration/common,classpath:db/migration/test' -and
                $commandLine -match '--spring\.flyway\.clean-disabled=true' -and
                $commandLine -match '--spring\.jpa\.hibernate\.ddl-auto=validate' -and
                $commandLine -match '--app\.wallet\.deposit-simulation-enabled=false' -and
                $commandLine -match '--app\.wallet\.adjustment-simulation-enabled=false' -and
                $commandLine -match '--app\.qa\.synthetic-financial-tests-enabled=false' -and
                $commandLine -match '--spring\.mail\.host=127\.0\.0\.1' -and
                $commandLine -match '--app\.notifications\.external-delivery-enabled=false' -and
                $commandLine -match '--app\.notifications\.scheduled-dispatch-enabled=false' -and
                $commandLine -match '--app\.notifications\.fcm\.enabled=false' -and
                $runtimeIdentityText -match $identityPattern -and
                $runtimeGuardText -match 'QA_TEST_RUNTIME_GUARDS backendDrawScheduler=removed signupRewardPosting=disabled depositSimulation=disabled adjustmentSimulation=disabled adminCorsOrigin=http://127\.0\.0\.1:5174'
            if (-not $expectedIdentity) {
                Add-Result 'Backend runtime' 'BLOCKED' 'Running process is not fully proven against current source, read-only DB grants, profile, artifact, financial, and notification guards.'
            } else {
                $health = Invoke-VerifiedLoopbackGet -Url 'http://127.0.0.1:8080/actuator/health'
                $healthBody = $health.Body | ConvertFrom-Json
                if ($health.StatusCode -ne 200 -or $healthBody.status -ne 'UP') {
                    Add-Result 'Backend runtime' 'FAIL' 'Verified local backend health is not UP.'
                } elseif ($null -eq $healthBody.components -or $null -eq $healthBody.components.db -or
                    $healthBody.components.db.status -ne 'UP') {
                    Add-Result 'Backend runtime' 'BLOCKED' 'Actuator does not expose a verified local database health status.'
                } else {
                    Add-Result 'Backend runtime' 'PASS' 'Listener PID, guarded android-test identity, loopback-only integrations, and local health match.'
                }
            }
        } catch {
            Add-Result 'Backend runtime' 'BLOCKED' 'Could not verify the active backend against sanitized guarded identity evidence.'
        }
    }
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
    Add-Result 'Player local build' 'BLOCKED' 'Cannot inspect the explicit Player emulator without ADB.'
    Add-Result 'Gateway localDebug build' 'BLOCKED' 'Cannot inspect the explicit Gateway emulator without ADB.'
} else {
    $deviceList = & $adb.Source devices 2>$null
    if ($LASTEXITCODE -ne 0) {
        Add-Result 'Android emulator allocation' 'FAIL' 'ADB device discovery failed.'
        Add-Result 'Player local build' 'BLOCKED' 'ADB device discovery failed.'
        Add-Result 'Gateway localDebug build' 'BLOCKED' 'ADB device discovery failed.'
    } else {
        $connectedSerials = @(
            $deviceList | ForEach-Object {
                if ([string]$_ -match '^(emulator-\d+)\s+device$') { $matches[1] }
            }
        )
        if ($PlayerSerial -and $GatewaySerial -and $PlayerSerial -cne $GatewaySerial) {
            $player = Test-Emulator -Adb $adb.Source -Serial $PlayerSerial -Package 'com.bakaroo.bingo_app'
            $gateway = Test-Emulator -Adb $adb.Source -Serial $GatewaySerial -Package 'com.bakaroo.bingogateway.local' -Gateway
            if ($player.Healthy -and $gateway.Healthy) {
                Add-Result 'Android emulator allocation' 'PASS' 'Two distinct explicitly selected emulators are responsive.'
            } else {
                Add-Result 'Android emulator allocation' 'BLOCKED' "Separate healthy emulators are not available (Player=$PlayerSerial; Gateway=$GatewaySerial)."
            }
            $playerTunnel = Invoke-AdbRead -Adb $adb.Source -Serial $PlayerSerial -Arguments @('reverse', '--list')
            $playerTunnelOk = $playerTunnel.ExitCode -eq 0 -and
                @($playerTunnel.Output | Where-Object { $_ -match '(^|\s)tcp:8080\s+tcp:8080$' }).Count -gt 0
            if (-not $player.Healthy -or -not $player.PackageInstalled) {
                Add-Result 'Player local build' 'BLOCKED' $player.Detail
            } elseif (-not $playerTunnelOk) {
                Add-Result 'Player local build' 'BLOCKED' 'Local debug package is present, but the approved explicit-device reverse tunnel is not verified.'
            } else {
                Add-Result 'Player local build' 'PASS' 'Debuggable Player package and explicit local backend tunnel are present; no app was launched.'
            }
            if (-not $gateway.Healthy -or -not $gateway.PackageInstalled) {
                Add-Result 'Gateway localDebug build' 'BLOCKED' $gateway.Detail
            } else {
                Add-Result 'Gateway localDebug build' 'PASS' 'Local package identity and debuggable build are present; no app was launched.'
            }
        } else {
            Add-Result 'Android emulator allocation' 'BLOCKED' "Supply two distinct responsive emulator serials. Discovered: $($connectedSerials -join ', ')."
            Add-Result 'Player local build' 'BLOCKED' 'No explicit Player emulator serial was supplied.'
            Add-Result 'Gateway localDebug build' 'BLOCKED' 'No explicit Gateway emulator serial was supplied.'
        }
    }
}

Add-Result 'External payment providers' 'BLOCKED' 'No local provider simulator is authorized by this preflight; do not initiate external payment traffic.'

$results | Format-Table -Property Component, Status, Detail -Wrap -AutoSize
$failed = @($results | Where-Object Status -eq 'FAIL').Count
$blocked = @($results | Where-Object Status -eq 'BLOCKED').Count
if ($failed -gt 0) {
    Write-Output 'Overall: NOT READY (FAIL)'
    exit 1
}
if ($blocked -gt 0) {
    Write-Output 'Overall: NOT READY (BLOCKED)'
    exit 2
}
Write-Output 'Overall: READY'
exit 0
