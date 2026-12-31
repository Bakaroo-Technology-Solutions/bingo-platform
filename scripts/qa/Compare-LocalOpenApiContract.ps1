[CmdletBinding()]
param(
    [Parameter(Mandatory)][Alias('RunId')][string]$ParentRunId,
    [string]$AttemptId = ('openapi-' + (Get-Date -Format 'yyyyMMdd_HHmmss_fff'))
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

if ($ParentRunId -notmatch '^QA_PLATFORM_\d{8}_\d{6}(?:_\d{2})?$' -or
    $AttemptId -notmatch '^[A-Za-z0-9][A-Za-z0-9._-]{0,79}$') {
    throw 'The OpenAPI comparison requires a valid parent run ID and attempt ID.'
}

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
Import-Module (Join-Path $PSScriptRoot 'AndroidTestBackendPolicy.psm1') -Force
$backend = Get-VerifiedAndroidTestBackendIdentity -RepositoryRoot $repoRoot -ExpectedRunId $ParentRunId
if ($backend.Identity.profile -cne 'qa' -or $backend.Identity.qaLane -cne 'local-functional' -or
    $backend.Identity.database -ne 'bingo_qa_test' -or
    $backend.Identity.backendUrl -ne 'http://127.0.0.1:8080' -or
    $backend.BackendHealth -ne 'UP' -or $backend.DatabaseHealth -ne 'UP') {
    throw 'OpenAPI comparison requires the verified local-functional QA backend for this parent run.'
}

function Get-CanonicalJson {
    param([AllowNull()][object]$Value)

    if ($null -eq $Value) { return 'null' }
    if ($Value -is [System.Collections.IDictionary]) {
        $members = foreach ($key in @($Value.Keys | ForEach-Object { [string]$_ } | Sort-Object -CaseSensitive)) {
            $encodedKey = ConvertTo-Json -InputObject $key -Compress
            "$encodedKey`:$((Get-CanonicalJson -Value $Value[$key]))"
        }
        return '{' + ($members -join ',') + '}'
    }
    if ($Value -is [System.Collections.IEnumerable] -and $Value -isnot [string]) {
        $members = foreach ($item in $Value) { Get-CanonicalJson -Value $item }
        return '[' + ($members -join ',') + ']'
    }
    return ConvertTo-Json -InputObject $Value -Compress
}

function Get-ContractHash {
    param([AllowNull()][object]$Value)

    $sha = [System.Security.Cryptography.SHA256]::Create()
    try {
        $bytes = [System.Text.Encoding]::UTF8.GetBytes((Get-CanonicalJson -Value $Value))
        return [System.BitConverter]::ToString($sha.ComputeHash($bytes)).Replace('-', '').ToLowerInvariant()
    } finally { $sha.Dispose() }
}

function Get-StringSetDifference {
    param([object[]]$Before, [object[]]$After)
    $beforeSet = [System.Collections.Generic.HashSet[string]]::new(
        [string[]]@($Before | ForEach-Object { [string]$_ }),
        [StringComparer]::Ordinal
    )
    $afterSet = [System.Collections.Generic.HashSet[string]]::new(
        [string[]]@($After | ForEach-Object { [string]$_ }),
        [StringComparer]::Ordinal
    )
    $added = @($After | ForEach-Object { [string]$_ } | Where-Object { -not $beforeSet.Contains($_) } | Sort-Object -Unique)
    $removed = @($Before | ForEach-Object { [string]$_ } | Where-Object { -not $afterSet.Contains($_) } | Sort-Object -Unique)
    return [pscustomobject]@{ Added = $added; Removed = $removed }
}

function Get-SchemaTypeSummary {
    param([AllowNull()][object]$Schema)

    if ($null -eq $Schema -or $Schema -isnot [System.Collections.IDictionary]) {
        return [ordered]@{}
    }
    $summary = [ordered]@{}
    foreach ($field in @('type', 'format', '$ref')) {
        if ($Schema.Contains($field)) {
            $value = $Schema[$field]
            $summary[$field] = if ($value -is [array]) { @($value) } else { $value }
        }
    }
    if ($Schema.Contains('items') -and $Schema.items -is [System.Collections.IDictionary]) {
        $summary['items'] = Get-SchemaTypeSummary -Schema $Schema.items
    }
    return $summary
}

$snapshotPath = Join-Path $repoRoot 'bingo-backend\openapi.json'
$snapshot = Get-Content -LiteralPath $snapshotPath -Raw | ConvertFrom-Json -AsHashtable -Depth 100
$liveResponse = Invoke-WebRequest -Uri 'http://127.0.0.1:8080/v3/api-docs' `
    -Method Get -TimeoutSec 20 -MaximumRedirection 0
if ($liveResponse.StatusCode -ne 200) { throw 'Local OpenAPI endpoint did not return HTTP 200.' }
$live = $liveResponse.Content | ConvertFrom-Json -AsHashtable -Depth 100

$pathChanges = [System.Collections.Generic.List[object]]::new()
$operationChanges = [System.Collections.Generic.List[object]]::new()
$snapshotPaths = $snapshot.paths
$livePaths = $live.paths
$pathDifference = Get-StringSetDifference -Before @($snapshotPaths.Keys) -After @($livePaths.Keys)
foreach ($path in $pathDifference.Added) {
    $pathChanges.Add([pscustomobject]@{ change = 'added'; path = $path })
}
foreach ($path in $pathDifference.Removed) {
    $pathChanges.Add([pscustomobject]@{ change = 'removed'; path = $path })
}

$httpMethods = @('get', 'put', 'post', 'delete', 'patch', 'options', 'head', 'trace')
foreach ($path in @($snapshotPaths.Keys | Where-Object { $_ -in $livePaths.Keys })) {
    $pathSections = @(
        @('$ref', 'summary', 'description', 'servers', 'parameters') | Where-Object {
            (Get-ContractHash -Value $snapshotPaths[$path][$_]) -cne
            (Get-ContractHash -Value $livePaths[$path][$_])
        }
    )
    if ($pathSections.Length -gt 0) {
        $pathChanges.Add([pscustomobject]@{
            change = 'changed'
            path = $path
            sections = $pathSections
        })
    }
    foreach ($method in $httpMethods) {
        $snapshotHasOperation = $snapshotPaths[$path].Contains($method)
        $liveHasOperation = $livePaths[$path].Contains($method)
        if ($snapshotHasOperation -and -not $liveHasOperation) {
            $operationChanges.Add([pscustomobject]@{ change = 'removed'; method = $method.ToUpperInvariant(); path = $path })
            continue
        }
        if (-not $snapshotHasOperation -and $liveHasOperation) {
            $operationChanges.Add([pscustomobject]@{ change = 'added'; method = $method.ToUpperInvariant(); path = $path })
            continue
        }
        if (-not $snapshotHasOperation) { continue }

        $changedSections = @(
            @(
            'operationId', 'parameters', 'requestBody', 'responses',
            'security', 'tags', 'deprecated', 'summary', 'description'
            ) | Where-Object {
            (Get-ContractHash -Value $snapshotPaths[$path][$method][$_]) -cne
            (Get-ContractHash -Value $livePaths[$path][$method][$_])
            }
        )
        if ($changedSections.Length -gt 0) {
            $operationChanges.Add([pscustomobject]@{
                change = 'changed'
                method = $method.ToUpperInvariant()
                path = $path
                sections = @($changedSections)
            })
        }
    }
}

$componentChanges = [System.Collections.Generic.List[object]]::new()
$schemaDetails = [System.Collections.Generic.List[object]]::new()
$snapshotComponents = $snapshot.components
$liveComponents = $live.components
$componentCategories = @('schemas', 'parameters', 'requestBodies', 'responses', 'headers', 'securitySchemes')
foreach ($category in $componentCategories) {
    $snapshotEntries = if ($snapshotComponents.Contains($category)) { $snapshotComponents[$category] } else { @{} }
    $liveEntries = if ($liveComponents.Contains($category)) { $liveComponents[$category] } else { @{} }
    $difference = Get-StringSetDifference -Before @($snapshotEntries.Keys) -After @($liveEntries.Keys)
    foreach ($name in $difference.Added) {
        $componentChanges.Add([pscustomobject]@{ category = $category; change = 'added'; name = $name })
    }
    foreach ($name in $difference.Removed) {
        $componentChanges.Add([pscustomobject]@{ category = $category; change = 'removed'; name = $name })
    }
    foreach ($name in @($snapshotEntries.Keys | Where-Object { $_ -in $liveEntries.Keys })) {
        if ((Get-ContractHash -Value $snapshotEntries[$name]) -cne (Get-ContractHash -Value $liveEntries[$name])) {
            $componentChanges.Add([pscustomobject]@{ category = $category; change = 'changed'; name = $name })
            if ($category -eq 'schemas') {
                $snapshotSchema = $snapshotEntries[$name]
                $liveSchema = $liveEntries[$name]
                $snapshotProperties = if ($snapshotSchema.Contains('properties')) { $snapshotSchema.properties } else { @{} }
                $liveProperties = if ($liveSchema.Contains('properties')) { $liveSchema.properties } else { @{} }
                $snapshotRequired = if ($snapshotSchema.Contains('required')) { @($snapshotSchema['required']) } else { @() }
                $liveRequired = if ($liveSchema.Contains('required')) { @($liveSchema['required']) } else { @() }
                $propertyDifference = Get-StringSetDifference `
                    -Before @($snapshotProperties.Keys) -After @($liveProperties.Keys)
                $requiredDifference = Get-StringSetDifference `
                    -Before $snapshotRequired -After $liveRequired
                $addedProperties = @(
                    foreach ($propertyName in $propertyDifference.Added) {
                        [pscustomobject]@{
                            name = $propertyName
                            type = Get-SchemaTypeSummary -Schema $liveProperties[$propertyName]
                        }
                    }
                )
                $removedProperties = @(
                    foreach ($propertyName in $propertyDifference.Removed) {
                        [pscustomobject]@{
                            name = $propertyName
                            type = Get-SchemaTypeSummary -Schema $snapshotProperties[$propertyName]
                        }
                    }
                )
                $changedProperties = @(
                    foreach ($propertyName in @($snapshotProperties.Keys |
                            Where-Object { $_ -in $liveProperties.Keys })) {
                        if ((Get-ContractHash -Value $snapshotProperties[$propertyName]) -cne
                            (Get-ContractHash -Value $liveProperties[$propertyName])) {
                            [pscustomobject]@{
                                name = $propertyName
                                snapshotType = Get-SchemaTypeSummary -Schema $snapshotProperties[$propertyName]
                                liveType = Get-SchemaTypeSummary -Schema $liveProperties[$propertyName]
                            }
                        }
                    }
                )
                $schemaDetails.Add([pscustomobject]@{
                    name = $name
                    schemaTypeChanged = (
                        (Get-ContractHash -Value (Get-SchemaTypeSummary -Schema $snapshotSchema)) -cne
                        (Get-ContractHash -Value (Get-SchemaTypeSummary -Schema $liveSchema))
                    )
                    requiredAdded = @($requiredDifference.Added)
                    requiredRemoved = @($requiredDifference.Removed)
                    propertiesAdded = $addedProperties
                    propertiesRemoved = $removedProperties
                    propertiesChanged = $changedProperties
                    otherDefinitionChanged = (
                        $propertyDifference.Added.Count -eq 0 -and
                        $propertyDifference.Removed.Count -eq 0 -and
                        $changedProperties.Length -eq 0 -and
                        $requiredDifference.Added.Count -eq 0 -and
                        $requiredDifference.Removed.Count -eq 0
                    )
                })
            }
        }
    }
}

$documentSectionsChanged = @(
    @('info', 'servers', 'tags', 'externalDocs') | Where-Object {
        (Get-ContractHash -Value $snapshot[$_]) -cne
        (Get-ContractHash -Value $live[$_])
    }
)
$globalSecurityChanged = (Get-ContractHash -Value $snapshot.security) -cne
    (Get-ContractHash -Value $live.security)
$isDrift = $pathChanges.Count -gt 0 -or $operationChanges.Count -gt 0 -or
    $componentChanges.Count -gt 0 -or $globalSecurityChanged -or
    $documentSectionsChanged.Length -gt 0
$report = [ordered]@{
    parentRunId = $ParentRunId
    attemptId = $AttemptId
    sourceCommit = [string]$backend.Identity.sourceCommit
    backendSourceFingerprint = [string]$backend.Identity.sourceSha256
    backendProcessId = [int]$backend.Identity.processId
    target = 'http://127.0.0.1:8080/v3/api-docs'
    httpStatus = [int]$liveResponse.StatusCode
    correlationId = [string]$liveResponse.Headers['X-Correlation-Id']
    snapshotVersion = [string]$snapshot.openapi
    liveVersion = [string]$live.openapi
    snapshotSha256 = Get-ContractHash -Value $snapshot
    liveSha256 = Get-ContractHash -Value $live
    status = if ($isDrift) { 'DRIFT' } else { 'IN_SYNC' }
    globalSecurityChanged = $globalSecurityChanged
    pathChanges = @($pathChanges)
    operationChanges = @($operationChanges)
    componentChanges = @($componentChanges)
    schemaDetails = @($schemaDetails)
    documentSectionsChanged = $documentSectionsChanged
    comparedAt = (Get-Date).ToString('o')
}

$outputDirectory = Join-Path $repoRoot "test-results\qa-runs\$ParentRunId\backend\$AttemptId"
$outputPath = Join-Path $outputDirectory "openapi-drift-$AttemptId.json"
if (Test-Path -LiteralPath $outputPath) { throw 'Refusing to overwrite an existing OpenAPI comparison report.' }
$null = New-Item -ItemType Directory -Path $outputDirectory -Force
[System.IO.File]::WriteAllText(
    $outputPath,
    ($report | ConvertTo-Json -Depth 12) + [Environment]::NewLine,
    [System.Text.UTF8Encoding]::new($false)
)
Write-Host "OpenAPI comparison: $($report.status); report: $outputPath"
if ($isDrift) { exit 1 }
