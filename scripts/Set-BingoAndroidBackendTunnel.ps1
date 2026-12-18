$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$adbCommand = Get-Command adb -ErrorAction SilentlyContinue
$adb = if ($adbCommand) {
    $adbCommand.Source
} else {
    $sdkPath = $env:ANDROID_HOME
    if ([string]::IsNullOrWhiteSpace($sdkPath)) {
        $sdkPath = $env:ANDROID_SDK_ROOT
    }
    if ([string]::IsNullOrWhiteSpace($sdkPath)) {
        $localProperties = Join-Path $PSScriptRoot '..\bingo-player\android\local.properties'
        if (Test-Path -LiteralPath $localProperties -PathType Leaf) {
            $sdkLine = Get-Content -LiteralPath $localProperties |
                Where-Object { $_ -match '^sdk\.dir=' } |
                Select-Object -First 1
            if ($sdkLine) {
                $sdkPath = ($sdkLine -replace '^sdk\.dir=', '').Replace('\\', '\')
            }
        }
    }
    if ([string]::IsNullOrWhiteSpace($sdkPath)) {
        throw 'Android SDK was not found. Set ANDROID_HOME or ANDROID_SDK_ROOT, or configure bingo-player/android/local.properties.'
    }
    Join-Path $sdkPath 'platform-tools\adb.exe'
}

if (-not (Test-Path -LiteralPath $adb -PathType Leaf)) {
    throw "ADB was not found at '$adb'. Install Android platform tools and retry."
}

$deviceOutput = & $adb devices
if ($LASTEXITCODE -ne 0) {
    throw 'ADB could not list connected devices.'
}
$deviceIds = @(
    $deviceOutput |
        Select-String -Pattern '^emulator-\d+\s+device$' |
        ForEach-Object { ($_ -split '\s+')[0] }
)
if ($deviceIds.Count -eq 0) {
    throw 'No running Android emulators were found. Start an emulator and retry.'
}

foreach ($deviceId in $deviceIds) {
    & $adb -s $deviceId reverse tcp:8080 tcp:8080
    if ($LASTEXITCODE -ne 0) {
        throw "Could not forward emulator port 8080 for '$deviceId'. Reconnect the emulator through ADB and retry."
    }
}
