[CmdletBinding()]
param(
    [switch]$ShowEffectiveConfig
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$backendRoot = Join-Path $repoRoot 'bingo-backend'
$settingsFile = Join-Path $env:USERPROFILE '.m2\settings.xml'
$localDatasourceUrl = 'jdbc:mysql://localhost:3307/bingotest'
$localDatasourceArgument = "--spring.datasource.url=$localDatasourceUrl"

if ($ShowEffectiveConfig) {
    Write-Output 'profile=dev mysqlHost=localhost mysqlPort=3307 schema=bingotest'
    return
}

if (-not (Test-Path -LiteralPath (Join-Path $backendRoot 'pom.xml') -PathType Leaf)) {
    throw 'The Bingo backend Maven project was not found.'
}

$maven = Get-Command mvn -ErrorAction SilentlyContinue
if ($null -eq $maven) {
    throw 'Maven was not found on PATH. Install Maven 3.9+ and open a new terminal.'
}

if ([string]::IsNullOrWhiteSpace($env:BINGO_BATCH_SERVICE_TOKEN)) {
    $env:BINGO_BATCH_SERVICE_TOKEN = [Environment]::GetEnvironmentVariable('BINGO_BATCH_SERVICE_TOKEN', 'User')
}
if ([string]::IsNullOrWhiteSpace($env:BINGO_BATCH_BACKEND_TOKEN)) {
    $env:BINGO_BATCH_BACKEND_TOKEN = [Environment]::GetEnvironmentVariable('BINGO_BATCH_BACKEND_TOKEN', 'User')
}

$javaTempDirectory = Join-Path $env:LOCALAPPDATA 'BingoPlatform\java-tmp\backend'
New-Item -ItemType Directory -Force -Path $javaTempDirectory | Out-Null
$javaOptions = @($env:JAVA_TOOL_OPTIONS, "-Djava.io.tmpdir=`"$javaTempDirectory`"") |
    Where-Object { -not [string]::IsNullOrWhiteSpace($_) }
$env:JAVA_TOOL_OPTIONS = $javaOptions -join ' '

$mavenArguments = @()
if (Test-Path -LiteralPath $settingsFile -PathType Leaf) {
    $mavenArguments += @('--settings', $settingsFile)
}
$mavenArguments += @(
    '-Dspring-boot.run.profiles=dev',
    "-Dspring-boot.run.arguments=$localDatasourceArgument",
    'spring-boot:run'
)

Write-Host 'Starting the local Bingo backend with profile=dev, schema=bingotest, port=8080.'
Push-Location $backendRoot
try {
    & $maven.Source @mavenArguments
    if ($LASTEXITCODE -ne 0) {
        throw "Maven backend startup exited with code $LASTEXITCODE."
    }
} finally {
    Pop-Location
}
