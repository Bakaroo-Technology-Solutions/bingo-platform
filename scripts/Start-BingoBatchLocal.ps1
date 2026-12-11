[CmdletBinding()]
param(
    [ValidateSet('dev', 'qa', 'performance-test')]
    [string]$Profile = 'dev',
    [switch]$EnableScheduler,
    [switch]$DisableScheduler,
    [switch]$ShowEffectiveConfig
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$batchRoot = Join-Path $repoRoot 'bingo-batch'
$settingsFile = Join-Path $env:USERPROFILE '.m2\settings.xml'

if (-not (Test-Path -LiteralPath (Join-Path $batchRoot 'pom.xml') -PathType Leaf)) {
    throw 'The Bingo batch Maven project was not found.'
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

$schedulerEnabled = $EnableScheduler -or ($Profile -eq 'dev' -and -not $DisableScheduler)
if ($EnableScheduler -and $DisableScheduler) {
    throw 'Choose either -EnableScheduler or -DisableScheduler, not both.'
}

$javaTempDirectory = Join-Path $env:LOCALAPPDATA 'BingoPlatform\java-tmp\batch'
New-Item -ItemType Directory -Force -Path $javaTempDirectory | Out-Null
$javaOptions = @($env:JAVA_TOOL_OPTIONS, "-Djava.io.tmpdir=`"$javaTempDirectory`"") |
    Where-Object { -not [string]::IsNullOrWhiteSpace($_) }
$env:JAVA_TOOL_OPTIONS = $javaOptions -join ' '

if ($schedulerEnabled -and [string]::IsNullOrWhiteSpace($env:BINGO_BATCH_BACKEND_TOKEN)) {
    throw 'Set BINGO_BATCH_BACKEND_TOKEN before enabling scheduled jobs; this token authenticates backend operations.'
}

if ($Profile -eq 'performance-test' -and $schedulerEnabled) {
    throw 'Scheduled jobs cannot be enabled with the performance-test profile.'
}

$env:BINGO_BATCH_SERVER_ADDRESS = '127.0.0.1'
$env:BINGO_BATCH_SERVER_PORT = '8092'
$env:BINGO_BATCH_SCHEDULER_ENABLED = if ($schedulerEnabled) { 'true' } else { 'false' }
$env:BINGO_BATCH_BACKEND_URL = if ([string]::IsNullOrWhiteSpace($env:BINGO_BATCH_BACKEND_URL)) {
    'http://127.0.0.1:8080'
} else {
    $env:BINGO_BATCH_BACKEND_URL
}
$databaseName = switch ($Profile) {
    'qa' {
        if ([string]::IsNullOrWhiteSpace($env:BINGO_QA_MYSQL_DATABASE)) { 'bingo_qa' } else { $env:BINGO_QA_MYSQL_DATABASE }
    }
    'performance-test' {
        if ([string]::IsNullOrWhiteSpace($env:BINGO_PERF_MYSQL_DATABASE)) { 'configured by BINGO_PERF_MYSQL_URL' } else { $env:BINGO_PERF_MYSQL_DATABASE }
    }
    default {
        if ($env:BINGO_BATCH_DATASOURCE_URL -match '^jdbc:mysql://[^/]+/([^?]+)') { $Matches[1] } else { 'bingo' }
    }
}

if ($ShowEffectiveConfig) {
    $schedulerState = if ($schedulerEnabled) { 'enabled' } else { 'disabled' }
    Write-Output "service=bingo-batch profile=$Profile mysqlSchema=$databaseName address=127.0.0.1 port=8092 scheduler=$schedulerState"
    return
}

$mavenArguments = @()
if (Test-Path -LiteralPath $settingsFile -PathType Leaf) {
    $mavenArguments += @('--settings', $settingsFile)
}
$mavenArguments += @("-Dspring-boot.run.profiles=$Profile")
$mavenArguments += @('spring-boot:run')

$schedulerState = if ($schedulerEnabled) { 'enabled' } else { 'disabled' }
Write-Host "Starting bingo-batch with profile=$Profile on 127.0.0.1:8092 with schema=$databaseName and scheduler=$schedulerState."
Push-Location $batchRoot
try {
    & $maven.Source @mavenArguments
    if ($LASTEXITCODE -ne 0) {
        throw "Maven batch startup exited with code $LASTEXITCODE."
    }
} finally {
    Pop-Location
}
