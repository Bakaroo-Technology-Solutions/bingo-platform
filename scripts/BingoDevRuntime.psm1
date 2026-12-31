Set-StrictMode -Version Latest

function Get-BingoDevStatePath {
    if ([string]::IsNullOrWhiteSpace($env:LOCALAPPDATA)) {
        throw 'LOCALAPPDATA is required for DEV process tracking.'
    }
    return Join-Path $env:LOCALAPPDATA 'BingoPlatform\dev-session.json'
}

function Read-BingoDevState {
    $path = Get-BingoDevStatePath
    if (-not (Test-Path -LiteralPath $path -PathType Leaf)) { return $null }
    return Get-Content -LiteralPath $path -Raw | ConvertFrom-Json
}

function Write-BingoDevState {
    param([Parameter(Mandatory)]$State)
    $path = Get-BingoDevStatePath
    $directory = Split-Path -Parent $path
    if (-not (Test-Path -LiteralPath $directory -PathType Container)) {
        $null = New-Item -ItemType Directory -Path $directory
    }
    $State | ConvertTo-Json -Depth 6 | Set-Content -LiteralPath $path -Encoding utf8
}

function Get-BingoDevOwnedTree {
    param([Parameter(Mandatory)]$Entry)

    $markers = @{
        backend = 'Start-BingoBackendLocal.ps1'
        admin = 'vite.config.ts'
        website = 'astro.mjs'
        'player-emulator' = '-port 5554'
        'gateway-emulator' = '-port 5556'
    }
    $name = [string]$Entry.name
    if (-not $markers.ContainsKey($name)) { throw "Unknown DEV process type '$name'." }
    $root = Get-Process -Id ([int]$Entry.pid) -ErrorAction SilentlyContinue
    if ($null -eq $root) { return @() }
    if ($root.StartTime.ToUniversalTime().Ticks -ne [long]$Entry.startTicks) {
        throw "Refusing to use PID $($Entry.pid): its start time changed."
    }
    $rootInfo = Get-CimInstance Win32_Process -Filter "ProcessId = $($root.Id)"
    if ($null -eq $rootInfo -or -not $rootInfo.CommandLine -or
        -not $rootInfo.CommandLine.Contains($markers[$name], [StringComparison]::OrdinalIgnoreCase)) {
        throw "Refusing to use PID $($Entry.pid): its command line does not match the tracked DEV process."
    }
    $all = @(Get-CimInstance Win32_Process)
    $tree = [System.Collections.Generic.List[int]]::new()
    $tree.Add($root.Id)
    for ($index = 0; $index -lt $tree.Count; $index++) {
        $parentId = $tree[$index]
        foreach ($child in $all | Where-Object { $_.ParentProcessId -eq $parentId }) {
            $childProcess = Get-Process -Id $child.ProcessId -ErrorAction SilentlyContinue
            if ($null -ne $childProcess -and
                $childProcess.StartTime.ToUniversalTime().Ticks -ge [long]$Entry.startTicks -and
                -not $tree.Contains([int]$child.ProcessId)) {
                $tree.Add([int]$child.ProcessId)
            }
        }
    }
    return $tree.ToArray()
}

function Assert-BingoDevOwnedListener {
    param(
        [Parameter(Mandatory)][ValidateSet('backend', 'admin', 'website')][string]$Name,
        [Parameter(Mandatory)][int]$Port
    )
    $state = Read-BingoDevState
    if ($null -eq $state) { throw 'No tracked DEV session exists; do not use unidentified local services.' }
    $repo = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
    if ([string]$state.repository -cne $repo) { throw 'The tracked DEV session belongs to another checkout.' }
    $entry = @($state.processes | Where-Object name -eq $Name)
    if ($entry.Count -ne 1) { throw "The tracked DEV $Name identity is missing or ambiguous." }
    $owned = @(Get-BingoDevOwnedTree -Entry $entry[0])
    $listeners = @(Get-NetTCPConnection -State Listen -LocalPort $Port -ErrorAction SilentlyContinue)
    if ($listeners.Count -ne 1 -or $listeners[0].LocalAddress -ne '127.0.0.1' -or
        $listeners[0].OwningProcess -notin $owned) {
        throw "Port $Port is not owned exclusively by the tracked loopback DEV $Name process."
    }
}

function Assert-BingoDevBackendOwned {
    Assert-BingoDevOwnedListener -Name backend -Port 8080
}

function Get-BingoDevAdb {
    $command = Get-Command adb -ErrorAction SilentlyContinue
    if ($null -ne $command) { return $command.Source }
    $sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { $env:ANDROID_SDK_ROOT }
    if ([string]::IsNullOrWhiteSpace($sdk)) { throw 'Set ANDROID_HOME or ANDROID_SDK_ROOT to the Android SDK.' }
    $adb = Join-Path $sdk 'platform-tools\adb.exe'
    if (-not (Test-Path -LiteralPath $adb -PathType Leaf)) { throw 'Android SDK platform-tools/adb.exe was not found.' }
    return $adb
}

function Test-BingoDevMySql {
    param([Parameter(Mandatory)][string]$DefaultsFile)
    $repo = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
    $file = Get-Item -LiteralPath $DefaultsFile -ErrorAction Stop
    if ($file.PSIsContainer -or $file.Attributes -band [IO.FileAttributes]::ReparsePoint -or
        -not $file.FullName.StartsWith($repo + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase)) {
        throw 'The MySQL defaults file must be a regular, ignored file inside this checkout.'
    }
    & git -C $repo check-ignore --quiet -- $file.FullName
    if ($LASTEXITCODE -ne 0) { throw 'The MySQL defaults file must be Git-ignored.' }
    $section = $false
    $seen = @{}
    foreach ($line in Get-Content -LiteralPath $file.FullName) {
        $text = $line.Trim()
        if (-not $text -or $text.StartsWith('#') -or $text.StartsWith(';')) { continue }
        if ($text -ceq '[client]' -and -not $section) { $section = $true; continue }
        if (-not $section -or $text -notmatch '^(user|password)\s*=') {
            throw 'The MySQL defaults file may contain only one [client] section with user and password.'
        }
        $key = $Matches[1]
        if ($seen.ContainsKey($key)) { throw "Duplicate MySQL defaults option '$key'." }
        $seen[$key] = $true
    }
    if (-not $section -or -not $seen.ContainsKey('user') -or -not $seen.ContainsKey('password')) {
        throw 'The MySQL defaults file must contain [client], user, and password.'
    }
    $mysql = Get-Command mysql -ErrorAction SilentlyContinue
    if ($null -eq $mysql) { throw 'mysql.exe is required on PATH for the DEV database identity check.' }
    $info = [Diagnostics.ProcessStartInfo]::new()
    $info.FileName = $mysql.Source
    $info.UseShellExecute = $false
    $info.RedirectStandardOutput = $true
    $info.RedirectStandardError = $true
    $info.CreateNoWindow = $true
    foreach ($argument in @(
        "--defaults-extra-file=$($file.FullName)", '--protocol=TCP', '--host=127.0.0.1',
        '--port=3306', '--database=bingo', '--connect-timeout=5', '--batch',
        '--raw', '--skip-column-names', '--execute=SELECT DATABASE(), @@port, VERSION()'
    )) { $info.ArgumentList.Add($argument) }
    $null = $info.Environment.Remove('MYSQL_PWD')
    $info.Environment['MYSQL_TEST_LOGIN_FILE'] = Join-Path ([IO.Path]::GetTempPath()) `
        ('bingo-dev-no-login-' + [Guid]::NewGuid().ToString('N') + '.cnf')
    $process = [Diagnostics.Process]::new()
    $process.StartInfo = $info
    try {
        if (-not $process.Start()) { throw 'Could not start the MySQL client.' }
        $output = $process.StandardOutput.ReadToEndAsync()
        $errorOutput = $process.StandardError.ReadToEndAsync()
        if (-not $process.WaitForExit(15000)) {
            $process.Kill($true)
            $process.WaitForExit()
            throw 'The local MySQL identity check timed out.'
        }
        $result = $output.GetAwaiter().GetResult().Trim()
        $null = $errorOutput.GetAwaiter().GetResult()
        if ($process.ExitCode -ne 0 -or $result -notmatch '^bingo\t3306\t8\.') {
            throw "Local MySQL identity check failed (client exit $($process.ExitCode)); verify the ignored credentials and MySQL 8 target."
        }
    } finally {
        $process.Dispose()
    }
}

Export-ModuleMember -Function Get-BingoDevStatePath, Read-BingoDevState, Write-BingoDevState, Get-BingoDevOwnedTree, Assert-BingoDevOwnedListener, Assert-BingoDevBackendOwned, Get-BingoDevAdb, Test-BingoDevMySql
