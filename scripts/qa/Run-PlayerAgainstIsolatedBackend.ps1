[CmdletBinding()]
param(
    [string]$BackendUrl = 'http://127.0.0.1:8080',
    [string]$PlayerSerial = 'emulator-5554'
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$sdk = Join-Path $env:USERPROFILE 'AppData\Local\Android\Sdk'
$env:ANDROID_HOME = $sdk
$env:ANDROID_SDK_ROOT = $sdk
$env:ANDROID_USER_HOME = Join-Path $env:USERPROFILE '.android'
$env:ANDROID_EMULATOR_HOME = $env:ANDROID_USER_HOME
$env:ANDROID_AVD_HOME = Join-Path $env:ANDROID_USER_HOME 'avd'
$env:Path = "$sdk\platform-tools;$sdk\emulator;C:\src\flutter\bin;$env:Path"

$verifiedBackend = Get-VerifiedAndroidTestBackendIdentity -RepositoryRoot $repoRoot
$status = $verifiedBackend.Identity
if ($status.drawScheduler -ne 'disabled' -or $status.financialPostingAndSimulation -ne 'disabled') {
    throw 'Android launch refused: isolated backend identity or disabled financial/scheduler guard is missing.'
}
if ($BackendUrl.TrimEnd('/') -ne ([string]$status.backendUrl).TrimEnd('/')) {
    throw 'Android launch refused: API_BASE_URL must match the verified isolated backend target.'
}
if ($verifiedBackend.BackendHealth -ne 'UP' -or $verifiedBackend.DatabaseHealth -ne 'UP') {
    throw 'Isolated E2E backend or database health is not UP.'
}
$adb = Join-Path $sdk 'platform-tools\adb.exe'
if (-not (Test-Path -LiteralPath $adb)) { throw 'Android SDK adb.exe was not found.' }
$devices = & $adb devices -l
if ($PlayerSerial -notmatch '^emulator-\d+$' -or
    $LASTEXITCODE -ne 0 -or ($devices -join "`n") -notmatch ('(?m)^' + [regex]::Escape($PlayerSerial) + '\s+device\b')) {
    throw "Explicit Player emulator $PlayerSerial is not connected. No app was launched."
}
$flutter = 'C:\src\flutter\bin\flutter.bat'
if (-not (Test-Path -LiteralPath $flutter)) { throw 'Flutter SDK was not found at C:\src\flutter.' }
$flutterDevices = & $flutter devices
if ($LASTEXITCODE -ne 0 -or
    ($flutterDevices -join "`n") -notmatch [regex]::Escape($PlayerSerial)) {
    throw "Flutter does not report the explicit Player emulator $PlayerSerial. No app was launched."
}

$existingReverse = & $adb -s $PlayerSerial reverse --list
if ($LASTEXITCODE -ne 0) { throw 'Could not inspect the explicit Player emulator ADB reverse mappings.' }
$reverseRows = @($existingReverse | Where-Object { $_ -match '(^|\s)tcp:8080\s+tcp:\d+$' })
$matchingReverse = @($reverseRows | Where-Object { $_ -match '(^|\s)tcp:8080\s+tcp:8080$' })
if ($reverseRows.Count -gt 0 -and $matchingReverse.Count -eq 0) {
    throw 'Player emulator tcp:8080 is already mapped to a different host port; refusing to replace it.'
}
$createdReverse = $false
if ($matchingReverse.Count -eq 0) {
    & $adb -s $PlayerSerial reverse tcp:8080 tcp:8080
    if ($LASTEXITCODE -ne 0) { throw 'Could not establish the explicit Player emulator reverse tunnel.' }
    $createdReverse = $true
}
$verifiedReverse = & $adb -s $PlayerSerial reverse --list
if ($LASTEXITCODE -ne 0 -or
    @($verifiedReverse | Where-Object { $_ -match '(^|\s)tcp:8080\s+tcp:8080$' }).Count -eq 0) {
    if ($createdReverse) { & $adb -s $PlayerSerial reverse --remove tcp:8080 | Out-Null }
    throw 'The explicit Player ADB reverse tunnel could not be verified.'
}

Write-Host "Launching the real Player app on $PlayerSerial with API $BackendUrl and WebSocket ws://127.0.0.1:8080/ws."
Write-Host 'The device-scoped ADB reverse mapping was verified. No purchase or fixture is initiated by this command.'
Push-Location (Join-Path $repoRoot 'bingo-player')
try {
    & $flutter run -d $PlayerSerial `
        --dart-define=BINGO_ENVIRONMENT=qa `
        --dart-define="API_BASE_URL=$BackendUrl" `
        --dart-define=WS_BASE_URL=ws://127.0.0.1:8080/ws `
        --dart-define=BINGO_PLAYER_PURCHASES_ENABLED=false
    if ($LASTEXITCODE -ne 0) { throw 'Flutter app launch failed.' }
} finally {
    Pop-Location
    if ($createdReverse) {
        & $adb -s $PlayerSerial reverse --remove tcp:8080 | Out-Null
        if ($LASTEXITCODE -ne 0) { throw 'Could not remove the Player tunnel created by this runner.' }
    }
}
