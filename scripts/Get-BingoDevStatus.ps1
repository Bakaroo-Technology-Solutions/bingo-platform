[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

foreach ($component in @(
    @{ Name = 'MySQL'; Port = 3306 },
    @{ Name = 'Backend'; Port = 8080 },
    @{ Name = 'Admin DEV'; Port = 5173 },
    @{ Name = 'Website DEV / Admin QA'; Port = 5174 }
)) {
    $listeners = @(Get-NetTCPConnection -State Listen -LocalPort $component.Port -ErrorAction SilentlyContinue)
    if ($listeners.Count -eq 0) {
        Write-Host "$($component.Name) port $($component.Port): not listening"
    } else {
        foreach ($listener in $listeners) {
            Write-Host "$($component.Name) port $($component.Port): $($listener.LocalAddress), PID $($listener.OwningProcess) (identity not verified)"
        }
    }
}

foreach ($tool in @('java', 'mvn', 'node', 'npm', 'flutter')) {
    if (Get-Command $tool -ErrorAction SilentlyContinue) {
        Write-Host "${tool}: available"
    } else {
        Write-Warning "${tool}: not found on PATH"
    }
}

$adbCommand = Get-Command adb -ErrorAction SilentlyContinue
$adb = if ($null -ne $adbCommand) { $adbCommand.Source } elseif ($env:ANDROID_HOME) {
    Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe'
} else { '' }
if (-not $adb -or -not (Test-Path -LiteralPath $adb -PathType Leaf)) {
    Write-Warning 'ADB not found on PATH or in ANDROID_HOME; emulator status is unknown.'
} else {
    Write-Host 'Android devices (status only; no devices are started or modified):'
    & $adb devices
    if ($LASTEXITCODE -ne 0) {
        throw "ADB device enumeration failed with exit code $LASTEXITCODE."
    }
}
Write-Host 'Listeners and devices do not establish profile, database identity, or application readiness.'
