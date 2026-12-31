#requires -Version 7.4
[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidateSet('Build', 'Emulators', 'Start')][string]$Action,
    [ValidatePattern('^[A-Za-z0-9._-]+$')][string]$PlayerAvd,
    [ValidatePattern('^[A-Za-z0-9._-]+$')][string]$GatewayAvd,
    [switch]$ReplaceExistingDevApps
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
Import-Module (Join-Path $PSScriptRoot 'BingoDevRuntime.psm1') -Force
$repo = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$adb = Get-BingoDevAdb
$playerPackage = 'com.bakaroo.bingo_app.dev'
$gatewayPackage = 'com.bakaroo.bingogateway.dev'

function Invoke-Adb {
    param([Parameter(Mandatory)][string[]]$Arguments)
    $result = & $adb @Arguments 2>&1
    if ($LASTEXITCODE -ne 0) { throw "ADB failed for $($Arguments[0]) (exit code $LASTEXITCODE)." }
    return @($result | ForEach-Object { "$_" })
}

function Assert-ReadyEmulator([string]$Serial) {
    $devices = Invoke-Adb @('devices')
    if (-not ($devices | Where-Object { $_ -match "^$Serial\s+device\s*$" })) {
        throw "$Serial is not an online Android emulator."
    }
    $boot = Invoke-Adb @('-s', $Serial, 'shell', 'getprop', 'sys.boot_completed')
    if (($boot -join '').Trim() -ne '1') { throw "$Serial has not finished booting." }
}

function Start-DevEmulator([string]$Serial, [int]$Port, [string]$Avd, [string]$EntryName) {
    $devices = Invoke-Adb @('devices')
    $line = $devices | Where-Object { $_ -match "^$Serial\s+" } | Select-Object -First 1
    if ($line) {
        Assert-ReadyEmulator $Serial
        if ($Avd) {
            $actual = Invoke-Adb @('-s', $Serial, 'emu', 'avd', 'name')
            if ($actual[0].Trim() -cne $Avd) { throw "$Serial is not the requested AVD '$Avd'." }
        }
        Write-Host "$Serial is already booted; it will not be stopped by this command."
        return
    }
    if (-not $Avd) { throw "$Serial is absent. Supply the corresponding AVD name explicitly." }
    $sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { $env:ANDROID_SDK_ROOT }
    if (-not $sdk) { throw 'Set ANDROID_HOME or ANDROID_SDK_ROOT.' }
    $emulator = Join-Path $sdk 'emulator\emulator.exe'
    if (-not (Test-Path -LiteralPath $emulator -PathType Leaf)) { throw 'Android emulator.exe was not found.' }
    $avds = @(& $emulator -list-avds)
    if ($LASTEXITCODE -ne 0 -or $Avd -cnotin $avds) { throw "AVD '$Avd' is not configured." }
    $state = Read-BingoDevState
    if ($null -eq $state -or [string]$state.repository -cne $repo) {
        throw 'Starting emulators requires a tracked DEV supervisor session from this checkout.'
    }
    $process = Start-Process -FilePath $emulator -ArgumentList @('-avd', $Avd, '-port', "$Port") -PassThru
    try {
        $state.processes = @($state.processes) + @([pscustomobject]@{
            name = $EntryName; pid = $process.Id; startTicks = $process.StartTime.ToUniversalTime().Ticks
        })
        Write-BingoDevState $state
    } catch {
        if (-not $process.HasExited) { Stop-Process -Id $process.Id }
        throw
    }
    for ($attempt = 0; $attempt -lt 90; $attempt++) {
        Start-Sleep -Seconds 2
        $devices = Invoke-Adb @('devices')
        if ($devices | Where-Object { $_ -match "^$Serial\s+device\s*$" }) {
            $boot = Invoke-Adb @('-s', $Serial, 'shell', 'getprop', 'sys.boot_completed')
            if (($boot -join '').Trim() -eq '1') {
                Write-Host "$Serial booted."
                return
            }
        }
        if ($process.HasExited) { throw "The emulator process for $Serial exited during startup." }
    }
    throw "$Serial did not finish booting; inspect the tracked session before stopping or retrying."
}

function Build-DevApps {
    $flutter = Get-Command flutter -ErrorAction SilentlyContinue
    if ($null -eq $flutter) { throw 'Flutter was not found on PATH.' }
    Push-Location (Join-Path $repo 'bingo-player')
    try {
        & $flutter.Source build apk --debug --no-pub "--android-project-arg=playerApplicationId=$playerPackage" `
            '--dart-define=BINGO_ENVIRONMENT=dev' '--dart-define=API_BASE_URL=http://10.0.2.2:8080' `
            '--dart-define=WS_BASE_URL=ws://10.0.2.2:8080/ws'
        if ($LASTEXITCODE -ne 0) { throw "Player DEV build failed with exit code $LASTEXITCODE." }
    } finally { Pop-Location }
    Assert-ApkPackage (Join-Path $repo 'bingo-player\build\app\outputs\flutter-apk\app-debug.apk') $playerPackage

    Push-Location (Join-Path $repo 'bingo-payment-gateway')
    try {
        & .\gradlew.bat ':app:testDevDebugUnitTest' '--tests' '*PaymentMessageParsingTest' ':app:assembleDevDebug' `
            '-PgatewayDevBackendUrl=http://10.0.2.2:8080' '--no-daemon'
        if ($LASTEXITCODE -ne 0) { throw "Gateway DEV build or synthetic parser tests failed with exit code $LASTEXITCODE." }
    } finally { Pop-Location }
    Assert-ApkPackage (Join-Path $repo 'bingo-payment-gateway\app\build\outputs\apk\dev\debug\app-dev-debug.apk') $gatewayPackage
}

function Assert-ApkPackage([string]$Apk, [string]$ExpectedPackage) {
    if (-not (Test-Path -LiteralPath $Apk -PathType Leaf)) { throw "DEV APK was not found for $ExpectedPackage." }
    $sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { $env:ANDROID_SDK_ROOT }
    if (-not $sdk) { throw 'Set ANDROID_HOME or ANDROID_SDK_ROOT.' }
    $buildTools = Join-Path $sdk 'build-tools'
    if (-not (Test-Path -LiteralPath $buildTools -PathType Container)) { throw 'Android SDK build-tools are required.' }
    $aapt = Get-ChildItem -LiteralPath $buildTools -Directory | Sort-Object Name -Descending |
        ForEach-Object { Join-Path $_.FullName 'aapt.exe' } |
        Where-Object { Test-Path -LiteralPath $_ -PathType Leaf } | Select-Object -First 1
    if (-not $aapt) { throw 'Android SDK aapt.exe is required to verify DEV APK identities.' }
    $badging = @(& $aapt dump badging $Apk)
    if ($LASTEXITCODE -ne 0 -or -not ($badging | Where-Object { $_ -match "^package: name='$([regex]::Escape($ExpectedPackage))'(\s|$)" })) {
        throw "APK package identity does not match $ExpectedPackage; installation refused."
    }
}

function Install-DevApp([string]$Serial, [string]$Package, [string]$Apk, [string]$Activity) {
    Assert-ReadyEmulator $Serial
    Assert-ApkPackage $Apk $Package
    $packages = Invoke-Adb @('-s', $Serial, 'shell', 'pm', 'list', 'packages', $Package)
    if (($packages -contains "package:$Package") -and -not $ReplaceExistingDevApps) {
        throw "$Package already exists on $Serial. Use -ReplaceExistingDevApps only after verifying its state."
    }
    $install = Invoke-Adb @('-s', $Serial, 'install', '-r', $Apk)
    if (($install -join "`n") -notmatch '\bSuccess\b') { throw "Installation of $Package on $Serial was not confirmed." }
    $launch = Invoke-Adb @('-s', $Serial, 'shell', 'am', 'start', '-W', '-n', "$Package/$Activity")
    if (($launch -join "`n") -notmatch '(?m)^Status:\s*ok\s*$') { throw "Launch of $Package on $Serial was not confirmed." }
    Write-Host "$Package installed and launched on $Serial."
}

switch ($Action) {
    'Build' { Build-DevApps }
    'Emulators' {
        Start-DevEmulator 'emulator-5554' 5554 $PlayerAvd 'player-emulator'
        Start-DevEmulator 'emulator-5556' 5556 $GatewayAvd 'gateway-emulator'
    }
    'Start' {
        Assert-BingoDevBackendOwned
        Start-DevEmulator 'emulator-5554' 5554 $PlayerAvd 'player-emulator'
        Start-DevEmulator 'emulator-5556' 5556 $GatewayAvd 'gateway-emulator'
        Build-DevApps
        Assert-BingoDevBackendOwned
        Install-DevApp 'emulator-5554' $playerPackage `
            (Join-Path $repo 'bingo-player\build\app\outputs\flutter-apk\app-debug.apk') `
            'com.bakaroo.bingo_app.MainActivity'
        Install-DevApp 'emulator-5556' $gatewayPackage `
            (Join-Path $repo 'bingo-payment-gateway\app\build\outputs\apk\dev\debug\app-dev-debug.apk') `
            'com.bakaroo.bingogateway.MainActivity'
        foreach ($serial in @('emulator-5554', 'emulator-5556')) {
            $health = Invoke-Adb @('-s', $serial, 'shell', 'toybox', 'wget', '-T', '5', '-q', '-O', '-', 'http://10.0.2.2:8080/actuator/health')
            if (($health -join '') -notmatch '"status"\s*:\s*"UP"') { throw "$serial could not verify DEV backend health." }
            Write-Host "${serial}: DEV backend health UP via 10.0.2.2"
        }
    }
}
