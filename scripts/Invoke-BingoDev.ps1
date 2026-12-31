#requires -Version 7.4
[CmdletBinding()]
param(
    [Parameter(Mandatory)]
    [ValidateSet('Start', 'Stop', 'Status', 'Verify')]
    [string]$Action,
    [string]$MySqlDefaultsFile,
    [switch]$AllowFlywayMigration,
    [ValidatePattern('^[A-Za-z0-9._-]+$')][string]$PlayerAvd,
    [ValidatePattern('^[A-Za-z0-9._-]+$')][string]$GatewayAvd,
    [switch]$ReplaceExistingDevApps
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
Import-Module (Join-Path $PSScriptRoot 'BingoDevRuntime.psm1') -Force
$repo = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$statePath = Get-BingoDevStatePath

function Assert-SameRepository($State) {
    if ([string]$State.repository -cne $repo) {
        throw 'The tracked DEV session belongs to another checkout; use that checkout to stop it.'
    }
}

function Test-DevRestAndWebSocket {
    Assert-BingoDevBackendOwned
    $health = Invoke-RestMethod -Uri 'http://127.0.0.1:8080/actuator/health' -TimeoutSec 5
    if ($health.status -ne 'UP') { throw 'The DEV backend health endpoint is not UP.' }
    Write-Host 'Backend REST health: UP'

    $socket = [Net.WebSockets.ClientWebSocket]::new()
    $timeout = [Threading.CancellationTokenSource]::new([TimeSpan]::FromSeconds(5))
    try {
        $socket.Options.SetRequestHeader('Origin', 'http://localhost:5173')
        $socket.ConnectAsync([Uri]'ws://127.0.0.1:8080/ws', $timeout.Token).GetAwaiter().GetResult()
        if ($socket.State -ne [Net.WebSockets.WebSocketState]::Open) {
            throw 'The DEV WebSocket handshake did not open.'
        }
        Write-Host 'Backend WebSocket: handshake OK (authenticated STOMP not tested)'
    } finally {
        $socket.Dispose()
        $timeout.Dispose()
    }
}

function Add-TrackedProcess($State, [string]$Name, [string]$Executable, [string[]]$Arguments,
        [string]$WorkingDirectory, [hashtable]$Environment) {
    $process = Start-Process -FilePath $Executable -ArgumentList $Arguments -WorkingDirectory $WorkingDirectory `
        -Environment $Environment -PassThru
    try {
        $State.processes = @($State.processes) + @([pscustomobject]@{
            name = $Name
            pid = $process.Id
            startTicks = $process.StartTime.ToUniversalTime().Ticks
        })
        Write-BingoDevState $State
    } catch {
        if (-not $process.HasExited) { Stop-Process -Id $process.Id }
        throw
    }
}

function Assert-DevFrontends {
    foreach ($target in @(@{ Name = 'admin'; Port = 5173 }, @{ Name = 'website'; Port = 5174 })) {
        $port = $target.Port
        Assert-BingoDevOwnedListener -Name $target.Name -Port $port
        $response = Invoke-WebRequest -Uri "http://127.0.0.1:$port/" -UseBasicParsing -TimeoutSec 5
        if ($response.StatusCode -ne 200) { throw "DEV frontend on port $port did not return HTTP 200." }
        Write-Host "DEV frontend port ${port}: HTTP 200"
    }
}

function Wait-DevServices($State) {
    $deadline = [DateTime]::UtcNow.AddSeconds(120)
    $lastError = $null
    do {
        foreach ($entry in $State.processes) {
            if (@(Get-BingoDevOwnedTree -Entry $entry).Count -eq 0) {
                throw "Tracked $($entry.name) exited before DEV services became ready."
            }
        }
        try {
            Test-DevRestAndWebSocket
            Assert-DevFrontends
            return
        } catch {
            $lastError = $_
            Start-Sleep -Seconds 2
        }
    } while ([DateTime]::UtcNow -lt $deadline)
    throw "DEV readiness timed out; inspect the tracked processes. Last check: $lastError"
}

$mutex = [Threading.Mutex]::new($false, 'Local\BingoPlatformDevSupervisor')
$acquired = $false
try {
    $acquired = $mutex.WaitOne([TimeSpan]::FromSeconds(5))
    if (-not $acquired) { throw 'Another DEV supervisor command is running.' }
    $state = Read-BingoDevState
    if ($null -ne $state) { Assert-SameRepository $state }

    switch ($Action) {
        'Status' {
            & (Join-Path $PSScriptRoot 'Get-BingoDevStatus.ps1')
            if ($null -eq $state) { Write-Host 'DEV supervisor: no tracked session'; break }
            foreach ($entry in $state.processes) {
                $tree = @(Get-BingoDevOwnedTree -Entry $entry)
                $status = if ($tree.Count -gt 0) { 'running' } else { 'not running' }
                Write-Host "Tracked $($entry.name): $status (PID $($entry.pid))"
            }
        }
        'Stop' {
            if ($null -eq $state) { Write-Host 'DEV supervisor: no tracked session'; break }
            $entries = @($state.processes)
            [array]::Reverse($entries)
            foreach ($entry in $entries) {
                $ids = @(Get-BingoDevOwnedTree -Entry $entry)
                if ($ids.Count -eq 0 -and $entry.name -in @('player-emulator', 'gateway-emulator')) {
                    $port = if ($entry.name -eq 'player-emulator') { 5554 } else { 5556 }
                    if (@(Get-NetTCPConnection -State Listen -LocalPort $port -ErrorAction SilentlyContinue).Count -gt 0) {
                        throw "The tracked $($entry.name) process exited but port $port remains occupied; refusing to stop an unidentified process."
                    }
                }
                $snapshot = @($ids | ForEach-Object {
                    $p = Get-Process -Id $_ -ErrorAction SilentlyContinue
                    if ($null -ne $p) {
                        [pscustomobject]@{ id = $p.Id; ticks = $p.StartTime.ToUniversalTime().Ticks }
                    }
                })
                [array]::Reverse($snapshot)
                foreach ($item in $snapshot) {
                    $p = Get-Process -Id $item.id -ErrorAction SilentlyContinue
                    if ($null -ne $p -and $p.StartTime.ToUniversalTime().Ticks -eq $item.ticks) {
                        Stop-Process -Id $item.id
                    }
                }
                Write-Host "Stopped tracked $($entry.name)."
            }
            Remove-Item -LiteralPath $statePath
        }
        'Verify' {
            if (-not $MySqlDefaultsFile) { throw 'Provide -MySqlDefaultsFile for the read-only DEV database identity check.' }
            Test-BingoDevMySql -DefaultsFile $MySqlDefaultsFile
            Write-Host 'MySQL: local MySQL 8, schema bingo'
            Test-DevRestAndWebSocket
            Assert-DevFrontends
            $adb = Get-BingoDevAdb
            foreach ($serial in @('emulator-5554', 'emulator-5556')) {
                Assert-BingoDevBackendOwned
                $health = & $adb -s $serial shell toybox wget -T 5 -q -O - 'http://10.0.2.2:8080/actuator/health'
                if ($LASTEXITCODE -ne 0 -or ($health -join '') -notmatch '"status"\s*:\s*"UP"') {
                    throw "$serial could not verify the DEV backend over the emulator bridge."
                }
                Write-Host "${serial}: DEV backend health UP via 10.0.2.2"
            }
        }
        'Start' {
            if (-not $AllowFlywayMigration) {
                throw 'Backend startup can apply migrations to bingo. Explicit -AllowFlywayMigration authorization is required.'
            }
            if (-not $MySqlDefaultsFile) { throw 'Provide -MySqlDefaultsFile for the read-only DEV database identity check.' }
            if ($null -ne $state) { throw 'A DEV session record already exists. Inspect Status and use Stop before starting another.' }
            foreach ($port in @(8080, 5173, 5174)) {
                if (@(Get-NetTCPConnection -State Listen -LocalPort $port -ErrorAction SilentlyContinue).Count -ne 0) {
                    throw "Port $port is already occupied. No existing process will be stopped or reused."
                }
            }
            $mysqlListeners = @(Get-NetTCPConnection -State Listen -LocalPort 3306 -ErrorAction SilentlyContinue)
            if ($mysqlListeners.Count -ne 1 -or $mysqlListeners[0].LocalAddress -ne '127.0.0.1') {
                throw 'MySQL must have exactly one loopback listener on port 3306.'
            }
            $mysqlServer = Get-Process -Id $mysqlListeners[0].OwningProcess -ErrorAction Stop
            if ($mysqlServer.ProcessName -ine 'mysqld') { throw 'Port 3306 is not owned by mysqld.' }
            Test-BingoDevMySql -DefaultsFile $MySqlDefaultsFile
            foreach ($tool in @('node', 'mvn', 'java')) {
                if (-not (Get-Command $tool -ErrorAction SilentlyContinue)) { throw "$tool is required on PATH." }
            }
            $node = (Get-Command node).Source
            $nodeVersion = (& $node --version).TrimStart('v')
            if ([version]$nodeVersion -lt [version]'22.23.4' -or [version]$nodeVersion -ge [version]'23.0.0') {
                throw 'Node 22.23.4 or newer within major version 22 is required.'
            }
            $admin = Join-Path $repo 'bingo-admin'
            $website = Join-Path $repo 'bingo-website'
            foreach ($file in @('node_modules\vite\bin\vite.js', '..\bingo-website\node_modules\astro\bin\astro.mjs')) {
                if (-not (Test-Path -LiteralPath (Join-Path $admin $file) -PathType Leaf)) {
                    throw "Missing frontend dependency '$file'; install dependencies using the component guide."
                }
            }
            $state = [pscustomobject]@{ repository = $repo; processes = @() }
            Write-BingoDevState $state
            $pwsh = (Get-Process -Id $PID).Path
            $backendScript = Join-Path $PSScriptRoot 'Start-BingoBackendLocal.ps1'
            Add-TrackedProcess $state 'backend' $pwsh @('-NoProfile', '-File', "`"$backendScript`"") $repo @{
                APP_EMAIL_PROVIDER = 'smtp'
                DEV_SMTP_HOST = '127.0.0.1'
                DEV_SMTP_PORT = '1025'
                APP_NOTIFICATIONS_EXTERNAL_DELIVERY_ENABLED = 'false'
                APP_NOTIFICATIONS_FCM_ENABLED = 'false'
                SERVER_PORT = '8080'
            }
            Add-TrackedProcess $state 'admin' $node @('node_modules\vite\bin\vite.js', '--config', 'vite.config.ts') $admin @{
                VITE_DEPLOY_ENVIRONMENT = 'dev'; VITE_API_BASE_URL = 'http://localhost:8080'
            }
            Add-TrackedProcess $state 'website' $node @('node_modules\astro\bin\astro.mjs', 'dev') $website @{
                PUBLIC_DEPLOY_ENVIRONMENT = 'dev'; PUBLIC_SITE_URL = 'http://localhost:5174'; PUBLIC_SITE_INDEXABLE = 'false'
                PUBLIC_ANDROID_AVAILABILITY = 'comingSoon'; PUBLIC_IOS_AVAILABILITY = 'comingSoon'
            }
            Wait-DevServices $state
            $androidArgs = @{ Action = 'Start'; ReplaceExistingDevApps = $ReplaceExistingDevApps }
            if ($PlayerAvd) { $androidArgs.PlayerAvd = $PlayerAvd }
            if ($GatewayAvd) { $androidArgs.GatewayAvd = $GatewayAvd }
            & (Join-Path $PSScriptRoot 'Invoke-BingoDevAndroid.ps1') @androidArgs
            Write-Host 'DEV services and Android applications started. Stop affects only processes started by the supervisor.'
        }
    }
} finally {
    if ($acquired) { $mutex.ReleaseMutex() }
    $mutex.Dispose()
}
