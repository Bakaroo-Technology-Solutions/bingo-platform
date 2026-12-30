$ErrorActionPreference = 'Stop'
Import-Module (Join-Path $PSScriptRoot 'LocalQAReadinessPolicy.psm1') -Force

$databaseComponent = Get-LocalQaFunctionalDatabaseComponent
if ($databaseComponent -cne 'Functional QA DB isolation') {
    throw 'The canonical functional QA database result identifier changed unexpectedly.'
}

$initialReadiness = Get-LocalQaReadiness -Results @()
$loginScopeCases = @{
    FunctionalInfrastructure = @()
    MavenIntegrationTests = @()
    Infrastructure = @()
    Backend = @()
    Admin = @('ADMIN')
    Website = @()
    Player = @('PLAYER')
    Gateway = @()
    FinancialScenarios = @()
    ExternalProviderScenarios = @()
    FullPlatformAcceptance = @('ADMIN', 'PLAYER')
}
foreach ($scope in $loginScopeCases.Keys) {
    $actualRoles = @(Get-LocalQaRequestedLoginRoles -RequestedScope $scope)
    if (($actualRoles -join ',') -cne ($loginScopeCases[$scope] -join ',')) {
        throw "The $scope preflight scope requested an unexpected application login."
    }
}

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
$preflightOnlyResults = @(
    $passedResults | Where-Object { $_.Component -notin @('Admin local login', 'Player local login') }
    [pscustomobject]@{
        Component = 'Admin local login'
        Status = 'NOT_EXECUTED'
        Detail = 'Application authentication is outside the functional infrastructure scope.'
    }
    [pscustomobject]@{
        Component = 'Player local login'
        Status = 'NOT_EXECUTED'
        Detail = 'Application authentication is outside the functional infrastructure scope.'
    }
)
$preflightOnlyReadiness = Get-LocalQaReadiness -Results $preflightOnlyResults
if ($preflightOnlyReadiness.Scopes.FunctionalInfrastructure.Status -ne 'READY' -or
    $preflightOnlyReadiness.Scopes.Admin.Status -ne 'BLOCKED' -or
    $preflightOnlyReadiness.Scopes.Player.Status -ne 'BLOCKED') {
    throw 'Skipped application login checks changed functional startup readiness or falsely passed a client scope.'
}

$databaseDependentScopes = @(
    'FunctionalInfrastructure', 'Infrastructure', 'Backend', 'Admin', 'Player', 'Gateway',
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

$mavenBlockedResults = @(
    $passedResults | Where-Object Component -NE 'Maven DB isolation'
    [pscustomobject]@{
        Component = 'Maven DB isolation'
        Status = 'BLOCKED'
        Detail = 'Maven schema compatibility is unresolved.'
    }
)
$independentReadiness = Get-LocalQaReadiness -Results $mavenBlockedResults
if ($independentReadiness.Scopes.FunctionalInfrastructure.Status -ne 'READY') {
    throw 'Functional startup readiness incorrectly depends on Maven database readiness.'
}
foreach ($component in $independentReadiness.Requirements.FunctionalInfrastructure) {
    $componentBlockedResults = @(
        $passedResults | Where-Object Component -NE $component
        [pscustomobject]@{
            Component = $component
            Status = 'BLOCKED'
            Detail = 'functional startup prerequisite is unavailable.'
        }
    )
    $componentBlockedReadiness = Get-LocalQaReadiness -Results $componentBlockedResults
    if ($componentBlockedReadiness.Scopes.FunctionalInfrastructure.Status -ne 'BLOCKED') {
        throw "Functional startup readiness passed without required prerequisite '$component'."
    }
}
if ($independentReadiness.Scopes.MavenIntegrationTests.Status -ne 'BLOCKED' -or
    'Maven DB isolation' -notin $independentReadiness.Scopes.MavenIntegrationTests.Unresolved.Component) {
    throw 'Maven integration-test readiness did not retain its dedicated database gate.'
}
if ($independentReadiness.Scopes.Infrastructure.Status -ne 'BLOCKED' -or
    'Maven DB isolation' -notin $independentReadiness.Scopes.Infrastructure.Unresolved.Component -or
    $independentReadiness.Scopes.FullPlatformAcceptance.Status -ne 'BLOCKED') {
    throw 'Maven blockage was incorrectly hidden from overall infrastructure or full-platform acceptance.'
}

$gatewayConfigOnlyResults = @(
    $passedResults | Where-Object Component -NE 'Gateway API connectivity'
)
$gatewayConfigOnlyReadiness = Get-LocalQaReadiness -Results $gatewayConfigOnlyResults
if ($gatewayConfigOnlyReadiness.Scopes.Gateway.Status -ne 'BLOCKED' -or
    'Gateway API connectivity' -notin $gatewayConfigOnlyReadiness.Scopes.Gateway.Unresolved.Component) {
    throw 'Gateway configuration evidence incorrectly implied API connectivity.'
}

$readyApprovalResults = @(
    [pscustomobject]@{ Component = 'Database listener binding'; Status = 'PASS'; Detail = '127.0.0.1' }
    [pscustomobject]@{ Component = 'Android emulator allocation'; Status = 'PASS'; Detail = 'two responsive emulators' }
    [pscustomobject]@{ Component = 'Financial posting approval'; Status = 'PASS'; Detail = 'separate approval is present' }
)
$readyApprovals = @(Get-LocalQaApprovalRequirements -Results $readyApprovalResults)
if ($readyApprovals.Count -ne 0) {
    throw 'Resolved MySQL, emulator, or financial approval requirements were reported as current blockers.'
}

$listenerBlockedApprovalResults = @(
    [pscustomobject]@{ Component = 'Database listener binding'; Status = 'BLOCKED'; Detail = 'not checked' }
    [pscustomobject]@{ Component = 'Android emulator allocation'; Status = 'PASS'; Detail = 'two responsive emulators' }
    [pscustomobject]@{ Component = 'Financial posting approval'; Status = 'PASS'; Detail = 'separate approval is present' }
)
$listenerBlockedApprovals = @(Get-LocalQaApprovalRequirements -Results $listenerBlockedApprovalResults)
if ($listenerBlockedApprovals.Count -ne 0) {
    throw 'A blocked, not failed, listener check was incorrectly reported as a required MySQL change.'
}

$unresolvedApprovalResults = @(
    [pscustomobject]@{ Component = 'Database listener binding'; Status = 'FAIL'; Detail = 'wildcard listener' }
    [pscustomobject]@{ Component = 'Android emulator allocation'; Status = 'BLOCKED'; Detail = 'no responsive pair' }
    [pscustomobject]@{ Component = 'Financial posting approval'; Status = 'BLOCKED'; Detail = 'no authorization' }
)
$unresolvedApprovals = @(Get-LocalQaApprovalRequirements -Results $unresolvedApprovalResults)
if ($unresolvedApprovals.Count -ne 3 -or
    @($unresolvedApprovals | Where-Object { $_ -match 'MySQL listener' }).Count -ne 1 -or
    @($unresolvedApprovals | Where-Object { $_ -match 'Android API 36' }).Count -ne 1 -or
    @($unresolvedApprovals | Where-Object { $_ -match 'financial approval' }).Count -ne 1) {
    throw 'Current listener, emulator, or financial blockers were not reported accurately.'
}

$gatewayEvidence = [pscustomobject]@{
    runId = 'QA_PLATFORM_20261229_150000'
    sourceCommit = 'a' * 40
    sourceFingerprint = 'b' * 64
    deviceSerial = 'emulator-5556'
    packageName = 'com.bakaroo.bingogateway.local'
    environment = 'Local'
    backendBaseUrl = 'http://10.0.2.2:8080'
    apkSha256 = 'c' * 64
    evidenceSource = 'MOBILE_MCP'
    observedEnvironment = 'Local'
    observedBackendHost = '10.0.2.2'
    screenshotPath = 'screenshots/gateway-local-debug.png'
    apiConnectivityStatus = 'PASS'
}
$gatewayEvidenceResult = Test-LocalQaGatewayRuntimeEvidence `
    -Evidence $gatewayEvidence -RunId $gatewayEvidence.runId `
    -SourceCommit $gatewayEvidence.sourceCommit `
    -SourceFingerprint $gatewayEvidence.sourceFingerprint `
    -DeviceSerial $gatewayEvidence.deviceSerial -ApkSha256 $gatewayEvidence.apkSha256
if (-not $gatewayEvidenceResult.Verified -or $gatewayEvidenceResult.Detail -notmatch 'does not prove API connectivity') {
    throw 'Valid run-specific MCP evidence did not verify Gateway configuration independently.'
}

$staleGatewayEvidence = $gatewayEvidence | Select-Object *
$staleGatewayEvidence.runId = 'QA_PLATFORM_20261229_145959'
$staleGatewayResult = Test-LocalQaGatewayRuntimeEvidence `
    -Evidence $staleGatewayEvidence -RunId $gatewayEvidence.runId `
    -SourceCommit $gatewayEvidence.sourceCommit `
    -SourceFingerprint $gatewayEvidence.sourceFingerprint `
    -DeviceSerial $gatewayEvidence.deviceSerial -ApkSha256 $gatewayEvidence.apkSha256
if ($staleGatewayResult.Verified) {
    throw 'Stale Gateway runtime evidence was accepted for the current run.'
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
if ($blockedReadiness.Scopes.MavenIntegrationTests.Status -ne 'READY') {
    throw 'Maven integration-test readiness was incorrectly coupled to functional database isolation.'
}
if (Test-LocalQaComponentsPass -Results $blockedDatabaseResults -Components (Get-LocalQaLoginGateComponents)) {
    throw 'The local account login gate passed without functional database isolation.'
}
if ($blockedReadiness.Scopes.Website.Status -ne 'READY') {
    throw 'Website readiness was incorrectly blocked by functional database isolation.'
}

$mismatchedServiceResults = @(
    $passedResults | Where-Object Component -NE 'MySQL service identity'
    [pscustomobject]@{
        Component = 'MySQL service identity'
        Status = 'FAIL'
        Detail = 'listener is owned by a different MySQL process'
    }
)
$mismatchedServiceReadiness = Get-LocalQaReadiness -Results $mismatchedServiceResults
foreach ($scope in $databaseDependentScopes) {
    if ($mismatchedServiceReadiness.Scopes[$scope].Status -eq 'READY') {
        throw "$scope passed without matching the MySQL listener to the verified local service."
    }
}
if (Test-LocalQaComponentsPass -Results $mismatchedServiceResults -Components (Get-LocalQaLoginGateComponents)) {
    throw 'The local account login gate passed with an unverified MySQL service identity.'
}
if ($mismatchedServiceReadiness.Scopes.Website.Status -ne 'READY') {
    throw 'An unverified MySQL service identity incorrectly blocked independent Website readiness.'
}

Write-Host 'PASS: Functional readiness is independent of Maven; functional DB guards and overall acceptance gates remain enforced.'
