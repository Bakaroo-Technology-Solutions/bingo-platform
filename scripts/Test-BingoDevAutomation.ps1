#requires -Version 7.4
[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$repo = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$supervisor = Join-Path $PSScriptRoot 'Invoke-BingoDev.ps1'
$originalLocalAppData = $env:LOCALAPPDATA
$testRoot = Join-Path ([IO.Path]::GetTempPath()) ('bingo-dev-automation-' + [Guid]::NewGuid().ToString('N'))
$defaultsFile = Join-Path $repo ('.env.dev-automation-' + [Guid]::NewGuid().ToString('N') + '.local')
$tracked = $null
$unrelated = $null
$admin = $null
try {
    $null = New-Item -ItemType Directory -Path $testRoot
    $env:LOCALAPPDATA = $testRoot
    Import-Module (Join-Path $PSScriptRoot 'BingoDevRuntime.psm1') -Force

    $rejected = $false
    try { & $supervisor -Action Start } catch {
        $rejected = $_.Exception.Message -like '*AllowFlywayMigration*'
    }
    if (-not $rejected -or (Test-Path -LiteralPath (Get-BingoDevStatePath))) {
        throw 'Startup did not fail closed before migration authorization.'
    }

    Set-Content -LiteralPath $defaultsFile -Value @('[client]', 'user=synthetic', 'password=synthetic', 'init-command=SELECT 1')
    $rejected = $false
    try { Test-BingoDevMySql -DefaultsFile $defaultsFile } catch {
        $rejected = $_.Exception.Message -like '*may contain only*'
    }
    if (-not $rejected) { throw 'Unsafe MySQL defaults were not rejected before connecting.' }

    $dummyFile = Join-Path $testRoot 'Start-BingoBackendLocal.ps1'
    Set-Content -LiteralPath $dummyFile -Value 'Start-Sleep -Seconds 180'
    $pwsh = (Get-Process -Id $PID).Path
    $tracked = Start-Process -FilePath $pwsh -ArgumentList @('-NoProfile', '-File', "`"$dummyFile`"") -PassThru -WindowStyle Hidden
    $unrelated = Start-Process -FilePath $pwsh -ArgumentList @('-NoProfile', '-File', "`"$dummyFile`"") -PassThru -WindowStyle Hidden
    Start-Sleep -Seconds 1
    $entry = [pscustomobject]@{ name = 'backend'; pid = $tracked.Id; startTicks = $tracked.StartTime.ToUniversalTime().Ticks }
    if ($tracked.Id -notin @(Get-BingoDevOwnedTree -Entry $entry)) { throw 'Tracked process was not recognized.' }
    $invalidEntry = [pscustomobject]@{ name = 'backend'; pid = $tracked.Id; startTicks = $entry.startTicks + 1 }
    $rejected = $false
    try { $null = Get-BingoDevOwnedTree -Entry $invalidEntry } catch {
        $rejected = $_.Exception.Message -like '*start time changed*'
    }
    if (-not $rejected) { throw 'PID reuse guard did not reject a mismatched process start time.' }

    Write-BingoDevState ([pscustomobject]@{ repository = $repo; processes = @($entry) })
    & $supervisor -Action Stop
    $tracked.WaitForExit(5000) | Out-Null
    $unrelated.Refresh()
    if (-not $tracked.HasExited -or $unrelated.HasExited -or (Test-Path -LiteralPath (Get-BingoDevStatePath))) {
        throw 'Stop did not isolate the tracked process from an unrelated process.'
    }

    if (@(Get-NetTCPConnection -State Listen -LocalPort 5173 -ErrorAction SilentlyContinue).Count -ne 0) {
        throw 'Port 5173 is occupied; the DEV frontend ownership check cannot run safely.'
    }
    $node = (Get-Command node -ErrorAction Stop).Source
    $admin = Start-Process -FilePath $node -WorkingDirectory (Join-Path $repo 'bingo-admin') `
        -ArgumentList @('node_modules\vite\bin\vite.js', '--config', 'vite.config.ts') `
        -Environment @{ VITE_DEPLOY_ENVIRONMENT = 'dev'; VITE_API_BASE_URL = 'http://localhost:8080' } `
        -PassThru -WindowStyle Hidden
    $adminEntry = [pscustomobject]@{ name = 'admin'; pid = $admin.Id; startTicks = $admin.StartTime.ToUniversalTime().Ticks }
    Write-BingoDevState ([pscustomobject]@{ repository = $repo; processes = @($adminEntry) })
    $ready = $false
    $lastError = $null
    for ($attempt = 0; $attempt -lt 20; $attempt++) {
        try {
            Assert-BingoDevOwnedListener -Name admin -Port 5173
            $response = Invoke-WebRequest 'http://127.0.0.1:5173/' -TimeoutSec 2 -UseBasicParsing
            if ($response.StatusCode -eq 200) { $ready = $true; break }
        } catch { $lastError = $_; Start-Sleep -Seconds 1 }
    }
    if (-not $ready) { throw "Tracked DEV Admin did not become ready on its owned port: $lastError" }
    & $supervisor -Action Stop
    $admin.WaitForExit(5000) | Out-Null
    if (-not $admin.HasExited -or (Test-Path -LiteralPath (Get-BingoDevStatePath))) {
        throw 'Tracked DEV Admin did not stop cleanly.'
    }
    Write-Host 'DEV automation safety checks passed.'
} finally {
    foreach ($process in @($tracked, $unrelated, $admin)) {
        if ($null -ne $process) {
            $process.Refresh()
            if (-not $process.HasExited) { Stop-Process -Id $process.Id }
        }
    }
    if (Test-Path -LiteralPath $defaultsFile) { Remove-Item -LiteralPath $defaultsFile }
    $statePath = Get-BingoDevStatePath
    if (Test-Path -LiteralPath $statePath) { Remove-Item -LiteralPath $statePath }
    $stateDirectory = Join-Path $testRoot 'BingoPlatform'
    if (Test-Path -LiteralPath $stateDirectory) { Remove-Item -LiteralPath $stateDirectory }
    $dummyFile = Join-Path $testRoot 'Start-BingoBackendLocal.ps1'
    if (Test-Path -LiteralPath $dummyFile) { Remove-Item -LiteralPath $dummyFile }
    foreach ($directory in @('Microsoft\Windows\Caches', 'Microsoft\Windows', 'Microsoft')) {
        $path = Join-Path $testRoot $directory
        if (Test-Path -LiteralPath $path) { Remove-Item -LiteralPath $path }
    }
    if (Test-Path -LiteralPath $testRoot) { Remove-Item -LiteralPath $testRoot }
    $env:LOCALAPPDATA = $originalLocalAppData
}
