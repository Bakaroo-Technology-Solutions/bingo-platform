Set-StrictMode -Version Latest

function Get-LocalQaFunctionalDatabaseComponent {
    return 'Functional QA DB isolation'
}

function Get-LocalQaLoginGateComponents {
    return @(
        'Backend runtime',
        'Database listener binding',
        (Get-LocalQaFunctionalDatabaseComponent),
        'Notification routing',
        'QA health and bind policy'
    )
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
        'Backend runtime', 'Database listener binding', $functionalDatabase,
        'Gateway emulator readiness', 'Gateway Java runtime',
        'Local client configuration', 'Gateway localDebug build',
        'Gateway runtime destination'
    )
    $requirements = [ordered]@{
        Infrastructure = @(
            'Node.js runtime', 'Backend JDK 25', 'Gateway Java runtime',
            'Flutter Android toolchain', 'Android SDK components',
            'Database listener binding', $functionalDatabase, 'Maven DB isolation',
            'QA health and bind policy'
        )
        Backend = @(
            'Backend runtime', 'Database listener binding', $functionalDatabase,
            'Notification routing', 'QA health and bind policy'
        )
        Admin = @(
            'Backend runtime', 'Database listener binding', $functionalDatabase,
            'Admin', 'Admin local login'
        )
        Website = @('Website')
        Player = @(
            'Backend runtime', 'Database listener binding', $functionalDatabase,
            'Player emulator readiness', 'Flutter Android toolchain',
            'Android SDK components', 'Local client configuration',
            'Player ADB reverse policy', 'Player local build',
            'Player runtime destination', 'Player local login'
        )
        Gateway = $gatewayRuntime
        FinancialScenarios = @(
            'Backend runtime', 'Database listener binding', $functionalDatabase
        )
        FinancialPostingScenarios = @(
            'Backend runtime', 'Database listener binding', $functionalDatabase,
            'Financial posting approval'
        )
        ExternalProviderScenarios = @(
            'Backend runtime', 'Database listener binding', $functionalDatabase,
            'Local candidate SMS simulation', 'External provider simulator'
        )
        FullPlatformAcceptance = @(
            'Node.js runtime', 'Backend JDK 25', 'Gateway Java runtime',
            'Flutter Android toolchain', 'Android SDK components',
            'Database listener binding', $functionalDatabase, 'Maven DB isolation',
            'Backend runtime', 'Notification routing', 'QA health and bind policy',
            'Admin', 'Admin local login', 'Website', 'Android emulator allocation',
            'Player emulator readiness', 'Gateway emulator readiness',
            'Player ADB reverse policy', 'Player local build',
            'Player runtime destination', 'Player local login',
            'Gateway localDebug build', 'Gateway runtime destination',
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
    'Test-LocalQaComponentsPass',
    'Get-LocalQaRequiredStatus',
    'Get-LocalQaReadiness',
    'Get-LocalQaPlayerRuntimeSourceFingerprint'
)
