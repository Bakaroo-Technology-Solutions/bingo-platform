$ErrorActionPreference = 'Stop'
Import-Module (Join-Path $PSScriptRoot 'LocalQAReadinessPolicy.psm1') -Force

$databaseComponent = Get-LocalQaFunctionalDatabaseComponent
if ($databaseComponent -cne 'Functional QA DB isolation') {
    throw 'The canonical functional QA database result identifier changed unexpectedly.'
}

$initialReadiness = Get-LocalQaReadiness -Results @()
$allComponents = @(
    foreach ($requirements in $initialReadiness.Requirements.Values) {
        $requirements
    }
    (Get-LocalQaLoginGateComponents)
) | Sort-Object -Unique
$passedResults = @(
    foreach ($component in $allComponents) {
        [pscustomobject]@{ Component = $component; Status = 'PASS'; Detail = 'synthetic regression fixture' }
    }
    [pscustomobject]@{
        Component = 'Functional DB isolation'
        Status = 'BLOCKED'
        Detail = 'stale identifier must not be used by any dependent scope'
    }
)

$readiness = Get-LocalQaReadiness -Results $passedResults
$databaseDependentScopes = @(
    'Infrastructure', 'Backend', 'Admin', 'Player', 'Gateway',
    'FinancialScenarios', 'FinancialPostingScenarios',
    'ExternalProviderScenarios', 'FullPlatformAcceptance'
)
foreach ($scope in $databaseDependentScopes) {
    if ($databaseComponent -notin $readiness.Requirements[$scope]) {
        throw "$scope does not require the canonical functional database isolation result."
    }
    if ($readiness.Scopes[$scope].Status -ne 'READY') {
        throw "$scope did not recognize the successful functional database isolation result."
    }
}
if (-not (Test-LocalQaComponentsPass -Results $passedResults -Components (Get-LocalQaLoginGateComponents))) {
    throw 'The local account login gate did not recognize successful functional database isolation.'
}
if ($readiness.Scopes.Website.Status -ne 'READY' -or
    'Functional DB isolation' -in $readiness.Requirements.Website) {
    throw 'Website readiness must remain independent of database readiness and stale database labels.'
}

$blockedDatabaseResults = @(
    $passedResults | Where-Object Component -NE $databaseComponent
    [pscustomobject]@{
        Component = $databaseComponent
        Status = 'BLOCKED'
        Detail = 'database isolation was unavailable'
    }
)
$blockedReadiness = Get-LocalQaReadiness -Results $blockedDatabaseResults
foreach ($scope in $databaseDependentScopes) {
    if ($blockedReadiness.Scopes[$scope].Status -ne 'BLOCKED') {
        throw "$scope did not block when functional database isolation was unavailable."
    }
}
if (Test-LocalQaComponentsPass -Results $blockedDatabaseResults -Components (Get-LocalQaLoginGateComponents)) {
    throw 'The local account login gate passed without functional database isolation.'
}
if ($blockedReadiness.Scopes.Website.Status -ne 'READY') {
    throw 'Website readiness was incorrectly blocked by functional database isolation.'
}

Write-Host 'PASS: Functional QA DB isolation is consistently recognized by all dependent scopes and the account-login gate.'
