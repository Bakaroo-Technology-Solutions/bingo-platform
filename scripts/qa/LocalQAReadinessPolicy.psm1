Set-StrictMode -Version Latest

function Get-LocalQaFunctionalDatabaseComponent {
    return 'Functional QA DB isolation'
}

function Get-LocalQaLoginGateComponents {
    return @(
        'Backend runtime',
        'Database listener binding',
        'MySQL service identity',
        (Get-LocalQaFunctionalDatabaseComponent),
        'Notification routing',
        'QA health and bind policy'
    )
}

function Get-LocalQaRequestedLoginRoles {
    [CmdletBinding()]
    param([Parameter(Mandatory)][string]$RequestedScope)

    switch ($RequestedScope) {
        'Admin' { return @('ADMIN') }
        'Player' { return @('PLAYER') }
        'FullPlatformAcceptance' { return @('ADMIN', 'PLAYER') }
        default { return @() }
    }
}

function Test-LocalQaComponentsPass {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][AllowEmptyCollection()][object[]]$Results,
        [Parameter(Mandatory)][string[]]$Components
    )

    foreach ($component in $Components) {
        $matching = @($Results | Where-Object { $_.Component -CEQ $component })
        if ($matching.Count -eq 0 -or @($matching | Where-Object Status -NE 'PASS').Count -gt 0) {
            return $false
        }
    }
    return $true
}

function Get-LocalQaRequiredStatus {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][AllowEmptyCollection()][object[]]$Results,
        [Parameter(Mandatory)][string[]]$Components
    )

    $componentResults = @(
        foreach ($component in $Components) {
            $matching = @($Results | Where-Object { $_.Component -CEQ $component })
            if ($matching.Count -eq 0) {
                [pscustomobject]@{
                    Component = $component
                    Status = 'BLOCKED'
                    Detail = 'No readiness evidence was produced.'
                }
            } else {
                $matching
            }
        }
    )
    $status = if (@($componentResults | Where-Object Status -EQ 'FAIL').Count -gt 0) {
        'FAIL'
    } elseif (@($componentResults | Where-Object Status -NE 'PASS').Count -gt 0) {
        'BLOCKED'
    } else {
        'READY'
    }
    return [pscustomobject]@{
        Status = $status
        RequiredComponents = @($Components)
        Unresolved = @($componentResults | Where-Object Status -NE 'PASS')
    }
}

function Get-LocalQaReadiness {
    [CmdletBinding()]
    param([Parameter(Mandatory)][AllowEmptyCollection()][object[]]$Results)

    $functionalDatabase = Get-LocalQaFunctionalDatabaseComponent
    $gatewayRuntime = @(
        'Backend runtime', 'Database listener binding', 'MySQL service identity', $functionalDatabase,
        'Gateway emulator readiness', 'Gateway Java runtime',
        'Local client configuration', 'Gateway localDebug build',
        'Gateway runtime configuration', 'Gateway API connectivity'
    )
    $requirements = [ordered]@{
        FunctionalInfrastructure = @(
            'Backend JDK 25', 'Android-test datasource and Flyway scope',
            'Database listener binding', 'MySQL service identity', $functionalDatabase,
            'Notification routing', 'QA health and bind policy'
        )
        MavenIntegrationTests = @(
            'Backend JDK 25', 'Maven DB configuration', 'Maven DB isolation'
        )
        Infrastructure = @(
            'Node.js runtime', 'Backend JDK 25', 'Gateway Java runtime',
            'Flutter Android toolchain', 'Android SDK components',
            'Database listener binding', 'MySQL service identity', $functionalDatabase, 'Maven DB isolation',
            'QA health and bind policy'
        )
        Backend = @(
            'Backend runtime', 'Database listener binding', 'MySQL service identity', $functionalDatabase,
            'Notification routing', 'QA health and bind policy'
        )
        Admin = @(
            'Backend runtime', 'Database listener binding', 'MySQL service identity', $functionalDatabase,
            'Admin', 'Admin local login'
        )
        Website = @('Website')
        Player = @(
            'Backend runtime', 'Database listener binding', 'MySQL service identity', $functionalDatabase,
            'Player emulator readiness', 'Flutter Android toolchain',
            'Android SDK components', 'Local client configuration',
            'Player ADB reverse policy', 'Player local build',
            'Player runtime destination', 'Player local login'
        )
        Gateway = $gatewayRuntime
        FinancialScenarios = @(
            'Backend runtime', 'Database listener binding', 'MySQL service identity', $functionalDatabase
        )
        FinancialPostingScenarios = @(
            'Backend runtime', 'Database listener binding', 'MySQL service identity', $functionalDatabase,
            'Financial posting approval'
        )
        ExternalProviderScenarios = @(
            'Backend runtime', 'Database listener binding', 'MySQL service identity', $functionalDatabase,
            'Local candidate SMS simulation', 'External provider simulator'
        )
        FullPlatformAcceptance = @(
            'Node.js runtime', 'Backend JDK 25', 'Gateway Java runtime',
            'Flutter Android toolchain', 'Android SDK components',
            'Database listener binding', 'MySQL service identity', $functionalDatabase, 'Maven DB isolation',
            'Backend runtime', 'Notification routing', 'QA health and bind policy',
            'Admin', 'Admin local login', 'Website', 'Android emulator allocation',
            'Player emulator readiness', 'Gateway emulator readiness',
            'Player ADB reverse policy', 'Player local build',
            'Player runtime destination', 'Player local login',
            'Gateway localDebug build', 'Gateway runtime configuration',
            'Gateway API connectivity',
            'Financial posting approval', 'Local candidate SMS simulation',
            'External provider simulator'
        )
    }
    $scopes = [ordered]@{}
    foreach ($scope in $requirements.Keys) {
        $scopes[$scope] = Get-LocalQaRequiredStatus `
            -Results $Results -Components $requirements[$scope]
    }
    return [pscustomobject]@{
        Requirements = $requirements
        Scopes = $scopes
    }
}

function Get-LocalQaApprovalRequirements {
    [CmdletBinding()]
    param([Parameter(Mandatory)][AllowEmptyCollection()][object[]]$Results)

    $approvals = [System.Collections.Generic.List[string]]::new()
    $listenerStatus = Get-LocalQaRequiredStatus -Results $Results -Components @('Database listener binding')
    if ($listenerStatus.Status -eq 'FAIL') {
        $approvals.Add('DBA approval is required before changing the local MySQL listener configuration or restarting its service.')
    }

    $emulatorStatus = Get-LocalQaRequiredStatus -Results $Results -Components @('Android emulator allocation')
    if ($emulatorStatus.Status -ne 'READY') {
        $approvals.Add('Android API 36 image installation may require approval only if no suitable responsive emulator is available and an API 36 AVD is confirmed necessary.')
    }

    $financialStatus = Get-LocalQaRequiredStatus -Results $Results -Components @('Financial posting approval')
    if ($financialStatus.Status -ne 'READY') {
        $approvals.Add('Explicit financial approval is required before settlement proof, financial posting, or wallet credit.')
    }

    return $approvals.ToArray()
}

function Get-LocalQaEvidenceValue {
    param(
        [Parameter(Mandatory)][psobject]$Evidence,
        [Parameter(Mandatory)][string]$Name
    )
    $property = $Evidence.PSObject.Properties[$Name]
    if ($null -eq $property -or $null -eq $property.Value) { return '' }
    return [string]$property.Value
}

function Test-LocalQaGatewayRuntimeEvidence {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][psobject]$Evidence,
        [Parameter(Mandatory)][string]$RunId,
        [Parameter(Mandatory)][string]$SourceCommit,
        [Parameter(Mandatory)][string]$SourceFingerprint,
        [Parameter(Mandatory)][string]$DeviceSerial,
        [Parameter(Mandatory)][string]$ApkSha256
    )

    $failures = [System.Collections.Generic.List[string]]::new()
    $evidenceSource = Get-LocalQaEvidenceValue -Evidence $Evidence -Name 'evidenceSource'
    if ((Get-LocalQaEvidenceValue $Evidence 'runId') -cne $RunId) { $failures.Add('evidence is not from the current run') }
    if ((Get-LocalQaEvidenceValue $Evidence 'sourceCommit') -cne $SourceCommit) { $failures.Add('source commit does not match') }
    if ((Get-LocalQaEvidenceValue $Evidence 'sourceFingerprint') -cne $SourceFingerprint) { $failures.Add('Gateway source fingerprint does not match') }
    if ((Get-LocalQaEvidenceValue $Evidence 'deviceSerial') -cne $DeviceSerial) { $failures.Add('emulator serial does not match') }
    if ((Get-LocalQaEvidenceValue $Evidence 'packageName') -cne 'com.bakaroo.bingogateway.local') { $failures.Add('package is not the localDebug Gateway') }
    if ((Get-LocalQaEvidenceValue $Evidence 'environment') -cne 'Local') { $failures.Add('build environment is not Local') }
    if ((Get-LocalQaEvidenceValue $Evidence 'backendBaseUrl') -cne 'http://10.0.2.2:8080') { $failures.Add('configured destination is not the approved local backend') }
    if ((Get-LocalQaEvidenceValue $Evidence 'apkSha256') -cne $ApkSha256) { $failures.Add('installed artifact hash does not match') }
    if ($evidenceSource -cnotin @('MOBILE_MCP', 'INSTRUMENTATION')) {
        $failures.Add('evidence source is unsupported')
    } elseif ($evidenceSource -ceq 'MOBILE_MCP') {
        if ((Get-LocalQaEvidenceValue $Evidence 'observedEnvironment') -cne 'Local') {
            $failures.Add('Mobile MCP did not observe the Local environment label')
        }
        if ((Get-LocalQaEvidenceValue $Evidence 'observedBackendHost') -cne '10.0.2.2') {
            $failures.Add('Mobile MCP did not observe the approved runtime host')
        }
        if ([string]::IsNullOrWhiteSpace((Get-LocalQaEvidenceValue $Evidence 'screenshotPath'))) {
            $failures.Add('run-specific MCP screenshot is missing')
        }
    } else {
        if ((Get-LocalQaEvidenceValue $Evidence 'testClass') -cne 'com.bakaroo.bingogateway.GatewayEnvironmentScreenTest') {
            $failures.Add('instrumentation test class is not the Gateway environment test')
        }
        $testCount = 0
        $failureCount = -1
        $null = [int]::TryParse((Get-LocalQaEvidenceValue $Evidence 'testCount'), [ref]$testCount)
        $null = [int]::TryParse((Get-LocalQaEvidenceValue $Evidence 'failureCount'), [ref]$failureCount)
        if ((Get-LocalQaEvidenceValue $Evidence 'assertedBackendBaseUrl') -cne 'http://10.0.2.2:8080' -or
            $testCount -lt 1 -or $failureCount -ne 0) {
            $failures.Add('instrumentation did not successfully assert the approved runtime destination')
        }
    }

    return [pscustomobject]@{
        Verified = $failures.Count -eq 0
        Detail = if ($failures.Count -eq 0) {
            "Run-specific $evidenceSource evidence verified the localDebug Gateway configuration; this does not prove API connectivity."
        } else {
            'Gateway runtime configuration evidence rejected: ' + ($failures -join '; ') + '.'
        }
    }
}

function Get-LocalQaGatewaySourceFingerprint {
    [CmdletBinding()]
    param([Parameter(Mandatory)][string]$RepositoryRoot)

    $appRoot = Join-Path $RepositoryRoot 'bingo-payment-gateway\app'
    $sourceRoots = @('src\main', 'src\androidTest', 'src\local')
    $files = [System.Collections.Generic.List[System.IO.FileInfo]]::new()
    foreach ($relativeRoot in $sourceRoots) {
        $path = Join-Path $appRoot $relativeRoot
        if (Test-Path -LiteralPath $path -PathType Container) {
            foreach ($file in Get-ChildItem -LiteralPath $path -File -Recurse) {
                $files.Add($file)
            }
        }
    }
    foreach ($relativeFile in @('build.gradle.kts', 'proguard-rules.pro')) {
        $path = Join-Path $appRoot $relativeFile
        if (Test-Path -LiteralPath $path -PathType Leaf) {
            $files.Add((Get-Item -LiteralPath $path))
        }
    }
    $projectRoot = Split-Path -Parent $appRoot
    foreach ($relativeFile in @(
        'build.gradle.kts',
        'settings.gradle.kts',
        'gradle\libs.versions.toml',
        'gradle\wrapper\gradle-wrapper.properties'
    )) {
        $path = Join-Path $projectRoot $relativeFile
        if (Test-Path -LiteralPath $path -PathType Leaf) {
            $files.Add((Get-Item -LiteralPath $path))
        }
    }
    if ($files.Count -eq 0) { throw 'Gateway source files are missing; cannot compute source fingerprint.' }

    $hash = [System.Security.Cryptography.IncrementalHash]::CreateHash(
        [System.Security.Cryptography.HashAlgorithmName]::SHA256
    )
    try {
        foreach ($file in $files | Sort-Object FullName -Unique) {
            $rootPrefix = $RepositoryRoot.TrimEnd('\') + '\'
            if (-not $file.FullName.StartsWith($rootPrefix, [StringComparison]::OrdinalIgnoreCase)) {
                throw 'Gateway source file resolved outside the repository root.'
            }
            $relativePath = $file.FullName.Substring($rootPrefix.Length).Replace('\', '/')
            $pathBytes = [System.Text.Encoding]::UTF8.GetBytes("$relativePath`n")
            $hash.AppendData($pathBytes)
            $hash.AppendData([System.IO.File]::ReadAllBytes($file.FullName))
            $hash.AppendData([byte[]]@(10))
        }
        return [System.BitConverter]::ToString($hash.GetHashAndReset()).Replace('-', '')
    } finally {
        $hash.Dispose()
    }
}

function Get-LocalQaPlayerRuntimeSourceFingerprint {
    [CmdletBinding()]
    param([Parameter(Mandatory)][string]$RepositoryRoot)

    $paths = @(
        'bingo-player\lib\src\core\config\app_config.dart',
        'bingo-player\integration_test\module_06a9_player_e2e_test.dart',
        'scripts\qa\Invoke-AndroidPlayerFunctionalE2E.ps1'
    )
    $content = [System.Text.StringBuilder]::new()
    foreach ($relativePath in $paths) {
        $path = Join-Path $RepositoryRoot $relativePath
        if (-not (Test-Path -LiteralPath $path -PathType Leaf)) {
            throw "Player runtime destination source is missing: $relativePath."
        }
        [void]$content.Append($relativePath.Replace('\', '/')).Append("`n")
        [void]$content.Append([System.IO.File]::ReadAllText($path)).Append("`n")
    }
    $sha = [System.Security.Cryptography.SHA256]::Create()
    try {
        return [System.BitConverter]::ToString(
            $sha.ComputeHash([System.Text.Encoding]::UTF8.GetBytes($content.ToString()))
        ).Replace('-', '')
    } finally {
        $sha.Dispose()
    }
}

Export-ModuleMember -Function @(
    'Get-LocalQaFunctionalDatabaseComponent',
    'Get-LocalQaLoginGateComponents',
    'Get-LocalQaRequestedLoginRoles',
    'Test-LocalQaComponentsPass',
    'Get-LocalQaRequiredStatus',
    'Get-LocalQaReadiness',
    'Get-LocalQaApprovalRequirements',
    'Test-LocalQaGatewayRuntimeEvidence',
    'Get-LocalQaGatewaySourceFingerprint',
    'Get-LocalQaPlayerRuntimeSourceFingerprint'
)
