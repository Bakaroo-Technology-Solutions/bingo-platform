Set-StrictMode -Version Latest

if (-not ('BingoQaProcessCommandLineProbe' -as [type])) {
    Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;
using System.Text.RegularExpressions;
public static class BingoQaProcessCommandLineProbe {
  [StructLayout(LayoutKind.Sequential)] struct UnicodeString { public ushort Length; public ushort MaximumLength; public IntPtr Buffer; }
  [DllImport("kernel32.dll", SetLastError=true)] static extern IntPtr OpenProcess(uint access, bool inherit, int processId);
  [DllImport("kernel32.dll", SetLastError=true)] static extern bool CloseHandle(IntPtr handle);
  [DllImport("ntdll.dll")] static extern int NtQueryInformationProcess(IntPtr process, int infoClass, IntPtr info, uint length, out uint returned);
  public static bool Matches(int pid, string jar, string resourceUri, bool legacyShutdown) {
    IntPtr handle=OpenProcess(0x1000,false,pid);
    if(handle==IntPtr.Zero) return false;
    try {
      IntPtr buffer=Marshal.AllocHGlobal(65536);
      try {
        uint returned;
        int status=NtQueryInformationProcess(handle,60,buffer,65536,out returned);
        if(status!=0) return false;
        UnicodeString value=Marshal.PtrToStructure<UnicodeString>(buffer);
        string command=Marshal.PtrToStringUni(value.Buffer,value.Length/2);
        return IsExpectedCommand(command, jar, resourceUri, legacyShutdown);
      } finally { Marshal.FreeHGlobal(buffer); }
    } finally { CloseHandle(handle); }
  }
  public static bool IsExpectedCommand(string command, string jar, string resourceUri, bool legacyShutdown) {
    bool jarMatch=Regex.IsMatch(command, @"(?:^|\s)-jar\s+(?:""" + Regex.Escape(jar) + @"""|" + Regex.Escape(jar) + @")(?=\s|$)");
    bool profileMatch=HasArgument(command, legacyShutdown ? "--spring.profiles.active=android-test" : "--spring.profiles.active=qa");
    bool laneMatch=legacyShutdown || HasArgument(command, "--app.qa.lane=local-functional");
    bool configMatch=HasArgument(command, "--spring.config.additional-location="+resourceUri);
    bool bindMatch=HasArgument(command, "--server.address=127.0.0.1");
    return jarMatch && profileMatch && laneMatch && configMatch && bindMatch;
  }
  static bool HasArgument(string command, string argument) {
    return Regex.IsMatch(command, @"(?:^|\s)" + Regex.Escape(argument) + @"(?=\s|$)");
  }
}
'@
}

function ConvertTo-UpperHexString {
    [CmdletBinding()]
    param([Parameter(Mandatory)][byte[]]$Bytes)

    # Matches Convert.ToHexString while remaining available in Windows PowerShell 5.1.
    return [System.BitConverter]::ToString($Bytes).Replace('-', '')
}

function Get-QAScenarioStatusesFromOutput {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][AllowEmptyString()][string[]]$OutputLines,
        [Parameter(Mandatory)][string[]]$ScenarioNames
    )

    $statuses = @{}
    foreach ($name in $ScenarioNames) { $statuses[$name] = 'NOT RUN' }
    foreach ($line in $OutputLines) {
        $marker = [regex]::Match($line, 'QA_SCENARIO_(START|PASS):([a-z0-9-]+)')
        if (-not $marker.Success) { continue }
        $name = $marker.Groups[2].Value
        if (-not $statuses.ContainsKey($name)) { continue }
        if ($marker.Groups[1].Value -eq 'PASS') { $statuses[$name] = 'PASS' }
        elseif ($statuses[$name] -ne 'PASS') { $statuses[$name] = 'FAIL' }
    }
    return $statuses
}

function Test-AndroidTestProcessCommandLine {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][int]$ProcessId,
        [Parameter(Mandatory)][string]$JarPath,
        [Parameter(Mandatory)][string]$TestResourcesUri,
        [switch]$LegacyShutdown
    )

    try {
        return [BingoQaProcessCommandLineProbe]::Matches($ProcessId, $JarPath, $TestResourcesUri, $LegacyShutdown.IsPresent)
    } catch {
        return $false
    }
}

function Get-VerifiedAndroidTestBackendIdentity {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][string]$RepositoryRoot,
        [AllowNull()][string]$EvidencePath,
        [AllowNull()][string]$ExpectedRunId,
        [switch]$AllowPriorSourceForShutdown
    )

    $listeners = @(
        Get-NetTCPConnection -LocalPort 8080 -State Listen -ErrorAction SilentlyContinue |
            Select-Object LocalAddress, OwningProcess -Unique
    )
    if ($listeners.Count -ne 1 -or $listeners[0].LocalAddress -cne '127.0.0.1' -or
        [int]$listeners[0].OwningProcess -le 0) {
        throw 'Backend must have exactly one listener bound to 127.0.0.1:8080.'
    }

    $listenerPid = [int]$listeners[0].OwningProcess
    $process = Get-Process -Id $listenerPid -ErrorAction Stop
    if ($process.ProcessName -cne 'java' -or
        [System.IO.Path]::GetFileName($process.Path) -cne 'java.exe') {
        throw 'Loopback backend listener is not owned by the expected Java process.'
    }
    $liveProcess = Get-CimInstance Win32_Process -Filter "ProcessId=$listenerPid" -ErrorAction Stop
    $ownerResult = Invoke-CimMethod -InputObject $liveProcess -MethodName GetOwnerSid -ErrorAction Stop
    $currentOwnerSid = [System.Security.Principal.WindowsIdentity]::GetCurrent().User.Value
    if ($ownerResult.ReturnValue -ne 0 -or [string]$ownerResult.Sid -cne $currentOwnerSid) {
        throw 'Loopback backend process is not owned by the current QA orchestrator Windows account.'
    }
    $processStartedAt = $process.StartTime.ToUniversalTime()

    $evidenceRoot = Join-Path $RepositoryRoot 'test-results\qa-runs'
    if ([string]::IsNullOrWhiteSpace($EvidencePath)) {
        $evidenceFiles = @(
            Get-ChildItem -LiteralPath $evidenceRoot -Filter 'backend-identity.json' -File -Recurse -ErrorAction SilentlyContinue
        )
    } else {
        $evidenceFiles = @(Get-Item -LiteralPath $EvidencePath -ErrorAction Stop)
    }
    $matchingEvidence = @(
        foreach ($file in $evidenceFiles) {
            try {
                $candidate = Get-Content -LiteralPath $file.FullName -Raw | ConvertFrom-Json
                if ([int]$candidate.processId -eq $listenerPid -and
                    -not [string]::IsNullOrWhiteSpace([string]$candidate.processStartedAt)) {
                    $candidateStartedAt = ConvertTo-AndroidTestEvidenceTimestamp $candidate.processStartedAt
                    if ([Math]::Abs(($candidateStartedAt.UtcDateTime - $processStartedAt).TotalSeconds) -le 2) {
                        [pscustomobject]@{ File = $file; Identity = $candidate }
                    }
                }
            } catch {
                continue
            }
        }
    )
    if ($matchingEvidence.Count -ne 1) {
        throw 'No unique run-specific backend identity evidence matches the current listener PID and process start time.'
    }

    $identity = $matchingEvidence[0].Identity
    $identityFile = $matchingEvidence[0].File
    $requiredProperties = @(
        'runId', 'profile', 'database', 'jdbcHost', 'jdbcPort', 'flyway', 'drawScheduler',
        'financialPostingAndSimulation', 'processId', 'processStartedAt', 'backendUrl',
        'emulatorBackendUrl', 'adminOrigin', 'bindAddress', 'sourceCommit', 'artifactPath',
        'artifactSha256', 'sourceSha256', 'stdoutLogPath', 'stderrLogPath', 'javaExecutable'
    )
    if (-not $AllowPriorSourceForShutdown) {
        $requiredProperties += 'runtimeJobSettings'
    }
    foreach ($property in $requiredProperties) {
        if ($null -eq $identity.PSObject.Properties[$property]) {
            throw "Run-specific backend identity evidence is missing required field: $property."
        }
    }

    $legacyShutdown = $AllowPriorSourceForShutdown -and $identity.profile -ceq 'android-test'
    $functionalQa = $identity.profile -ceq 'qa' -and
        $null -ne $identity.PSObject.Properties['qaLane'] -and $identity.qaLane -ceq 'local-functional'
    $expectedRunDirectory = [System.IO.Path]::GetFullPath((Split-Path -Parent $identityFile.FullName))
    $expectedRunRoot = [System.IO.Path]::GetFullPath((Join-Path $evidenceRoot ([string]$identity.runId)))
    if ($identity.runId -notmatch '^QA_PLATFORM_\d{8}_\d{6}(?:_\d{2})?$' -or
        (-not [string]::IsNullOrWhiteSpace($ExpectedRunId) -and $identity.runId -cne $ExpectedRunId) -or
        ($null -ne $identity.PSObject.Properties['parentRunId'] -and
            [string]$identity.parentRunId -cne [string]$identity.runId) -or
        -not $expectedRunDirectory.Equals($expectedRunRoot, [StringComparison]::OrdinalIgnoreCase) -or
        (-not $legacyShutdown -and -not $functionalQa) -or $identity.database -cne 'bingo_qa_test' -or
        $identity.jdbcHost -cne '127.0.0.1' -or [int]$identity.jdbcPort -ne 3306 -or
        $identity.drawScheduler -cne 'disabled' -or
        $identity.financialPostingAndSimulation -cne 'disabled' -or
        $identity.backendUrl -cne 'http://127.0.0.1:8080' -or
        $identity.emulatorBackendUrl -cne 'http://10.0.2.2:8080' -or
        $identity.adminOrigin -cne 'http://127.0.0.1:5174' -or
        $identity.bindAddress -cne '127.0.0.1' -or
        [int]$identity.processId -ne $listenerPid) {
        throw 'Current backend identity is outside the approved local android-test target.'
    }
    if ([string]$identity.javaExecutable -cne [string]$process.Path) {
        throw 'Live backend executable does not match the saved run identity.'
    }
    $identityOwner = (Get-Acl -LiteralPath $identityFile.FullName -ErrorAction Stop).Owner
    $identityOwnerAccount = [System.Security.Principal.NTAccount]::new($identityOwner)
    $identityOwnerSid = $identityOwnerAccount.Translate(
        [System.Security.Principal.SecurityIdentifier]
    ).Value
    if ($identityOwnerSid -cne $currentOwnerSid -or
        ($null -ne $identity.PSObject.Properties['ownerSid'] -and
            [string]$identity.ownerSid -cne $currentOwnerSid)) {
        throw 'Backend identity evidence is not owned by the current QA orchestrator Windows account.'
    }
    if ($null -ne $identity.PSObject.Properties['sourceFingerprint']) {
        $manifestPath = Join-Path $expectedRunRoot 'run-manifest.json'
        if (-not (Test-Path -LiteralPath $manifestPath -PathType Leaf)) {
            throw 'Parent QA run manifest is missing from backend identity evidence.'
        }
        $manifest = Get-Content -LiteralPath $manifestPath -Raw | ConvertFrom-Json
        if ([string]$manifest.runId -cne [string]$identity.runId -or
            [string]$manifest.sourceCommit -cne [string]$identity.sourceCommit -or
            [string]$manifest.sourceFingerprint -cne [string]$identity.sourceFingerprint) {
            throw 'Backend identity does not match the immutable parent QA source baseline.'
        }
    }

    $evidenceStartedAt = ConvertTo-AndroidTestEvidenceTimestamp $identity.processStartedAt
    if ([Math]::Abs(($evidenceStartedAt.UtcDateTime - $processStartedAt).TotalSeconds) -gt 2) {
        throw 'Saved process start time does not match the live backend process.'
    }

    if ([string]$identity.sourceCommit -notmatch '^[0-9a-fA-F]{40}$' -or
        [string]$identity.artifactSha256 -notmatch '^[0-9a-fA-F]{64}$' -or
        [string]$identity.sourceSha256 -notmatch '^[0-9a-fA-F]{64}$') {
        throw 'Backend source or artifact identity evidence is malformed.'
    }
    $git = Get-Command git.exe -ErrorAction Stop
    $currentCommit = & $git.Source -C $RepositoryRoot rev-parse HEAD
    if ($LASTEXITCODE -ne 0) { throw 'Could not identify the checked-out source revision.' }
    $currentCommit = ([string]($currentCommit | Select-Object -First 1)).Trim()
    if (-not $AllowPriorSourceForShutdown -and $currentCommit -cne [string]$identity.sourceCommit) {
        throw 'Backend source commit does not match the current checkout.'
    }

    $artifactPath = [System.IO.Path]::GetFullPath([string]$identity.artifactPath)
    $buildRoot = [System.IO.Path]::GetFullPath((Join-Path $env:TEMP "bingo-platform-$($identity.runId)\build") + '\')
    if (-not $artifactPath.StartsWith($buildRoot, [StringComparison]::OrdinalIgnoreCase) -or
        -not (Test-Path -LiteralPath $artifactPath -PathType Leaf)) {
        throw 'Backend artifact is not the exact run-specific build artifact.'
    }
    $artifactHash = (Get-FileHash -LiteralPath $artifactPath -Algorithm SHA256).Hash
    if ($artifactHash -cne [string]$identity.artifactSha256) {
        throw 'Backend artifact hash does not match run-specific identity evidence.'
    }

    $sourceFingerprint = Get-AndroidTestBackendSourceFingerprint -RepositoryRoot $RepositoryRoot
    if (-not $AllowPriorSourceForShutdown -and $sourceFingerprint -cne [string]$identity.sourceSha256) {
        throw 'Backend source fingerprint differs from the current source and QA runtime configuration.'
    }
    if ($AllowPriorSourceForShutdown -and
        ($identity.sourceCommit -ceq $currentCommit -and $sourceFingerprint -cne [string]$identity.sourceSha256)) {
        throw 'A same-commit backend with a different source fingerprint cannot be stopped as a prior run.'
    }

    $resourcesPath = Join-Path $RepositoryRoot 'bingo-backend\src\test\resources'
    $resourcesUri = if ($legacyShutdown) {
        ([Uri]::new(($resourcesPath.TrimEnd('\') + '\'))).AbsoluteUri
    } else {
        ([Uri]::new((Join-Path $resourcesPath 'qa-functional-overrides.yml'))).AbsoluteUri
    }
    if (-not (Test-AndroidTestProcessCommandLine -ProcessId $listenerPid -JarPath $artifactPath -TestResourcesUri $resourcesUri -LegacyShutdown:$legacyShutdown)) {
        throw 'Live backend command line does not match the run-specific artifact, QA lane, resources, and loopback bind.'
    }

    $stdoutPath = [System.IO.Path]::GetFullPath([string]$identity.stdoutLogPath)
    $stderrPath = [System.IO.Path]::GetFullPath([string]$identity.stderrLogPath)
    $runtimeRoot = [System.IO.Path]::GetFullPath((Join-Path $env:TEMP "bingo-platform-$($identity.runId)"))
    if ($stdoutPath -ceq $stderrPath -or
        -not $stdoutPath.StartsWith($runtimeRoot, [StringComparison]::OrdinalIgnoreCase) -or
        -not $stderrPath.StartsWith($runtimeRoot, [StringComparison]::OrdinalIgnoreCase) -or
        -not (Test-Path -LiteralPath $stdoutPath -PathType Leaf) -or
        -not (Test-Path -LiteralPath $stderrPath -PathType Leaf)) {
        throw 'Backend stdout/stderr logs are not unique, present, run-specific evidence.'
    }
    $logs = @(
        Get-Content -LiteralPath $stdoutPath -ErrorAction SilentlyContinue
        Get-Content -LiteralPath $stderrPath -ErrorAction SilentlyContinue
    )
    $runtimeProfilePattern = if ($legacyShutdown) { 'profiles=android-test' } else { 'profiles=qa lane=local-functional' }
    $runtimePattern = 'QA_TEST_RUNTIME_IDENTITY pid=' + $listenerPid + ' ' + $runtimeProfilePattern +
        ' database=bingo_qa_test jdbcHost=127\.0\.0\.1 jdbcPort=3306 flyway=' +
        [regex]::Escape([string]$identity.flyway) + ' commit=' +
        [regex]::Escape([string]$identity.sourceCommit) + ' artifactSha256=' +
        [regex]::Escape([string]$identity.artifactSha256) + ' sourceSha256=' +
        [regex]::Escape([string]$identity.sourceSha256)
    $runtimeLine = [string]($logs | Where-Object { $_ -match $runtimePattern } | Select-Object -First 1)
    $guardsLine = [string]($logs | Where-Object {
        $_ -match 'QA_TEST_RUNTIME_GUARDS backendDrawScheduler=(removed|disabled) signupRewardPosting=disabled depositSimulation=disabled adjustmentSimulation=disabled adminCorsOrigin=http://127\.0\.0\.1:5174'
    } | Select-Object -First 1)
    $runtimeJobSettings = $null
    if (-not $AllowPriorSourceForShutdown) {
        $jobSettingsLine = [string]($logs | Where-Object {
            $_ -match 'QA_TEST_RUNTIME_JOB_SETTINGS \{.*\}$'
        } | Select-Object -First 1)
        $jobSettingsMatch = [regex]::Match($jobSettingsLine, 'QA_TEST_RUNTIME_JOB_SETTINGS (?<json>\{.*\})$')
        if (-not $jobSettingsMatch.Success) {
            throw 'Backend startup logs do not include effective scheduled-job settings.'
        }
        try {
            $runtimeJobSettings = $jobSettingsMatch.Groups['json'].Value | ConvertFrom-Json
            $null = Assert-AndroidTestScheduledJobsDisabled -Settings $runtimeJobSettings
            $null = Assert-AndroidTestScheduledJobsDisabled -Settings $identity.runtimeJobSettings
        } catch {
            throw 'Backend effective scheduled-job settings are missing, unsafe, or malformed.'
        }
    }
    $timestampMatch = [regex]::Match($runtimeLine, '^(?<time>\d{4}-\d{2}-\d{2}T[^\s]+)')
    $runtimeTime = [DateTimeOffset]::MinValue
    if (-not $timestampMatch.Success -or
        -not [DateTimeOffset]::TryParse($timestampMatch.Groups['time'].Value, [ref]$runtimeTime) -or
        $runtimeTime -lt $processStartedAt -or $runtimeTime -gt $processStartedAt.AddMinutes(5) -or
        [string]::IsNullOrWhiteSpace($guardsLine)) {
        throw 'Backend startup logs do not prove a current runtime identity and its disabled controls.'
    }

    Add-Type -AssemblyName System.Net.Http -ErrorAction Stop
    $handler = [System.Net.Http.HttpClientHandler]::new()
    $handler.UseProxy = $false
    $handler.AllowAutoRedirect = $false
    $client = [System.Net.Http.HttpClient]::new($handler)
    $client.Timeout = [TimeSpan]::FromSeconds(5)
    try {
        $healthResponse = $client.GetAsync('http://127.0.0.1:8080/actuator/health').GetAwaiter().GetResult()
        $healthText = $healthResponse.Content.ReadAsStringAsync().GetAwaiter().GetResult()
        if ([int]$healthResponse.StatusCode -ne 200) { throw 'Backend health endpoint did not return HTTP 200.' }
        $health = $healthText | ConvertFrom-Json
    } finally {
        $client.Dispose()
        $handler.Dispose()
    }
    if ($health.status -cne 'UP' -or $health.components.db.status -cne 'UP') {
        throw 'Verified local backend or its database health component is not UP.'
    }
    if ($AllowPriorSourceForShutdown) {
        if ($runtimeLine -notmatch $runtimePattern -or
            $guardsLine -notmatch 'QA_TEST_RUNTIME_GUARDS backendDrawScheduler=removed signupRewardPosting=disabled depositSimulation=disabled adjustmentSimulation=disabled adminCorsOrigin=http://127\.0\.0\.1:5174' -or
            $health.status -cne 'UP' -or $health.components.db.status -cne 'UP') {
            throw 'Prior-run shutdown verification did not match its saved identity, controls, and database health.'
        }
    } else {
        $null = Assert-AndroidTestBackendIdentityFreshness `
            -BackendIdentity $identity `
            -ListenerProcessId $listenerPid `
            -ListenerProcessStartedAt ([DateTimeOffset]$processStartedAt) `
            -CurrentSourceCommit $currentCommit `
            -CurrentSourceFingerprint $sourceFingerprint `
            -ActualArtifactSha256 $artifactHash `
            -RuntimeIdentityLine $runtimeLine `
            -RuntimeGuardsLine $guardsLine `
            -BackendHealth ([string]$health.status) `
            -DatabaseHealth ([string]$health.components.db.status)
    }

    return [pscustomobject]@{
        Identity = $identity
        EvidencePath = $identityFile.FullName
        BackendHealth = [string]$health.status
        DatabaseHealth = [string]$health.components.db.status
        RuntimeIdentityLine = $runtimeLine
        RuntimeGuardsLine = $guardsLine
        RuntimeJobSettings = $runtimeJobSettings
        SourceFingerprint = $sourceFingerprint
        ArtifactSha256 = $artifactHash
        ProcessStartedAt = $processStartedAt.ToString('o')
        ListenerProcessId = $listenerPid
    }
}

function Get-AndroidTestBackendLifecycleDecision {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][string]$ParentRunId,
        [Parameter(Mandatory)][bool]$ListenerPresent,
        [AllowNull()][string]$ExistingRunId,
        [Parameter(Mandatory)][bool]$ExistingIdentityVerified,
        [AllowNull()][string]$RestartOwnedRunId
    )

    if ($ParentRunId -notmatch '^QA_PLATFORM_\d{8}_\d{6}(?:_\d{2})?$') {
        throw 'A valid parent QA run ID is required for backend lifecycle decisions.'
    }
    if (-not $ListenerPresent) {
        if (-not [string]::IsNullOrWhiteSpace($RestartOwnedRunId)) {
            throw 'A prior backend cannot be selected for restart when no listener exists.'
        }
        return 'START'
    }
    if (-not $ExistingIdentityVerified -or
        [string]::IsNullOrWhiteSpace($ExistingRunId) -or
        $ExistingRunId -notmatch '^QA_PLATFORM_\d{8}_\d{6}(?:_\d{2})?$') {
        throw 'An occupied backend port without a verified run identity must not be reused or stopped.'
    }
    if ($ExistingRunId -ceq $ParentRunId) {
        if (-not [string]::IsNullOrWhiteSpace($RestartOwnedRunId)) {
            throw 'The active parent-run backend must be reused, not restarted as a prior run.'
        }
        return 'REUSE'
    }
    if ($RestartOwnedRunId -cne $ExistingRunId) {
        throw 'The verified backend belongs to another run; an exact authorized prior run ID is required to restart it.'
    }
    return 'RESTART'
}

function Assert-AndroidTestBackendParentRunId {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][pscustomobject]$BackendIdentity,
        [Parameter(Mandatory)][string]$ParentRunId
    )

    if ($ParentRunId -notmatch '^QA_PLATFORM_\d{8}_\d{6}(?:_\d{2})?$' -or
        [string]$BackendIdentity.runId -cne $ParentRunId -or
        ($null -ne $BackendIdentity.PSObject.Properties['parentRunId'] -and
            [string]$BackendIdentity.parentRunId -cne $ParentRunId)) {
        throw 'Backend identity does not belong to the requested parent QA run.'
    }
    return $true
}

function Assert-AndroidTestFunctionalParentRunReadiness {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][string]$ParentRunId,
        [Parameter(Mandatory)][pscustomobject]$RunManifest,
        [Parameter(Mandatory)][pscustomobject]$ReadinessReport,
        [Parameter(Mandatory)][string]$CurrentSourceCommit,
        [Parameter(Mandatory)][string]$CurrentSourceFingerprint,
        [int]$MaximumAgeMinutes = 30
    )

    if ($MaximumAgeMinutes -lt 1 -or $MaximumAgeMinutes -gt 120) {
        throw 'Parent QA readiness freshness window is outside the permitted range.'
    }
    if ($ParentRunId -notmatch '^QA_PLATFORM_\d{8}_\d{6}(?:_\d{2})?$' -or
        [string]$RunManifest.runId -cne $ParentRunId -or
        [string]$RunManifest.sourceCommit -cne $CurrentSourceCommit -or
        [string]$RunManifest.sourceFingerprint -cne $CurrentSourceFingerprint -or
        [string]$ReadinessReport.runId -cne $ParentRunId -or
        [string]$ReadinessReport.parentRunId -cne $ParentRunId -or
        [string]$ReadinessReport.sourceCommit -cne $CurrentSourceCommit -or
        [string]$ReadinessReport.sourceFingerprint -cne $CurrentSourceFingerprint) {
        throw 'Functional readiness evidence does not match the current parent QA run and source baseline.'
    }

    $functional = $ReadinessReport.componentReadiness.FunctionalInfrastructure
    if ($null -eq $functional -or [string]$functional.Status -cne 'READY' -or
        @($functional.Unresolved).Count -ne 0) {
        throw 'Parent QA FunctionalInfrastructure readiness is not READY.'
    }
    $generatedAt = ConvertTo-AndroidTestEvidenceTimestamp $ReadinessReport.generatedAt
    $age = [DateTimeOffset]::UtcNow - $generatedAt.ToUniversalTime()
    if ($age -lt [TimeSpan]::Zero -or $age -gt [TimeSpan]::FromMinutes($MaximumAgeMinutes)) {
        throw 'Parent QA FunctionalInfrastructure readiness evidence is stale.'
    }
    return $true
}

function Get-AndroidTestQaSourceFingerprint {
    [CmdletBinding()]
    param([Parameter(Mandatory)][string]$RepositoryRoot)

    $git = Get-Command git.exe -ErrorAction Stop
    $commitOutput = & $git.Source -C $RepositoryRoot rev-parse HEAD
    if ($LASTEXITCODE -ne 0) { throw 'Could not identify the checked-out source revision.' }
    $commit = ([string]($commitOutput | Select-Object -First 1)).Trim()
    if ($commit -notmatch '^[0-9a-fA-F]{40}$') { throw 'The checked-out source revision is malformed.' }

    $changed = @(
        & $git.Source -C $RepositoryRoot diff --name-only --no-renames HEAD -- . `
            ':(exclude)docs/qa/evidence/**' ':(exclude)test-results/**'
    )
    if ($LASTEXITCODE -ne 0) { throw 'Could not inspect tracked source changes for the QA baseline.' }
    $untracked = @(
        & $git.Source -C $RepositoryRoot ls-files --others --exclude-standard
    )
    if ($LASTEXITCODE -ne 0) { throw 'Could not inspect untracked source files for the QA baseline.' }

    $paths = @(
        @($changed) + @($untracked) |
            Where-Object {
                -not [string]::IsNullOrWhiteSpace([string]$_) -and
                [string]$_ -notmatch '^(?:docs/qa/evidence|test-results)/'
            } |
            Sort-Object -Unique
    )
    $entries = [System.Collections.Generic.List[string]]::new()
    $entries.Add($commit.ToLowerInvariant())
    foreach ($relativePath in $paths) {
        $localPath = Join-Path $RepositoryRoot ([string]$relativePath -replace '/', '\')
        if (Test-Path -LiteralPath $localPath -PathType Leaf) {
            $hash = (Get-FileHash -LiteralPath $localPath -Algorithm SHA256).Hash
            $entries.Add("$relativePath`n$hash")
        } elseif (-not (Test-Path -LiteralPath $localPath)) {
            $entries.Add("$relativePath`nDELETED")
        } else {
            throw "A changed source path is not a file: $relativePath"
        }
    }
    $sha = [System.Security.Cryptography.SHA256]::Create()
    try {
        $fingerprint = ConvertTo-UpperHexString -Bytes $sha.ComputeHash(
            [Text.Encoding]::UTF8.GetBytes([string]::Join("`n", $entries))
        )
    } finally {
        $sha.Dispose()
    }
    return [pscustomobject]@{
        SourceCommit = $commit
        Fingerprint = $fingerprint
    }
}

function Open-AndroidTestBackendLifecycleLock {
    [CmdletBinding()]
    param()

    $lockPath = Join-Path $env:TEMP 'bingo-platform-android-test-backend.lock'
    try {
        return [System.IO.File]::Open(
            $lockPath,
            [System.IO.FileMode]::OpenOrCreate,
            [System.IO.FileAccess]::ReadWrite,
            [System.IO.FileShare]::None
        )
    } catch {
        throw 'Another QA orchestrator owns the Android-test backend lifecycle lock.'
    }
}

function Get-AndroidTestBackendSourceFingerprint {
    [CmdletBinding()]
    param([Parameter(Mandatory)][string]$RepositoryRoot)

    $backendRoot = Join-Path $RepositoryRoot 'bingo-backend'
    $sourceRoots = @(
        (Join-Path $backendRoot 'src\main'),
        (Join-Path $backendRoot 'src\test\resources')
    )
    $pomPath = Join-Path $backendRoot 'pom.xml'
    if (@($sourceRoots | Where-Object { -not (Test-Path -LiteralPath $_ -PathType Container) }).Count -gt 0 -or
        -not (Test-Path -LiteralPath $pomPath -PathType Leaf)) {
        throw 'Backend source fingerprint inputs are incomplete.'
    }

    $files = @(
        foreach ($sourceRoot in $sourceRoots) {
            Get-ChildItem -LiteralPath $sourceRoot -File -Recurse
        }
    ) + @(Get-Item -LiteralPath $pomPath)
    $entries = foreach ($file in $files | Sort-Object FullName) {
        $relativePath = $file.FullName.Substring($backendRoot.Length).TrimStart('\').Replace('\', '/')
        $fileHash = (Get-FileHash -LiteralPath $file.FullName -Algorithm SHA256).Hash
        "$relativePath`n$fileHash"
    }
    $manifest = [string]::Join("`n", $entries)
    $sha = [System.Security.Cryptography.SHA256]::Create()
    try {
        return ConvertTo-UpperHexString -Bytes $sha.ComputeHash([Text.Encoding]::UTF8.GetBytes($manifest))
    } finally {
        $sha.Dispose()
    }
}

function Get-AndroidTestTcpListenerPids {
    [CmdletBinding()]
    param([Parameter(Mandatory)][ValidateRange(1, 65535)][int]$Port)

    $netstat = Get-Command netstat.exe -ErrorAction Stop
    $lines = & $netstat.Source -ano -p tcp 2>$null
    if ($LASTEXITCODE -ne 0) { throw 'Could not inspect local TCP listeners with netstat.' }
    $pids = @(
        foreach ($line in $lines) {
            if ([string]$line -match ('^\s*TCP\s+\S+:' + $Port + '\s+\S+\s+LISTENING\s+(\d+)\s*$')) {
                [int]$matches[1]
            }
        }
    ) | Sort-Object -Unique
    if (@($pids).Count -eq 0) {
        try {
            $boundSockets = @(
                Get-NetTCPConnection -LocalPort $Port -ErrorAction Stop |
                    Where-Object { $_.RemotePort -eq 0 -and $_.OwningProcess -gt 0 }
            )
        } catch {
            if ($_.FullyQualifiedErrorId -notlike 'CmdletizationQuery_NotFound_LocalPort,*') {
                throw
            }
            $boundSockets = @()
        }
        if ($boundSockets.Count -gt 0) {
            # Confirm the bound socket accepts TCP before trusting its owning PID.
            $client = [System.Net.Sockets.TcpClient]::new()
            try {
                $client.Connect('127.0.0.1', $Port)
                if ($client.Connected) {
                    $pids = @($boundSockets | Select-Object -ExpandProperty OwningProcess -Unique)
                }
            } catch [System.Net.Sockets.SocketException] {
                $pids = @()
            } finally {
                $client.Dispose()
            }
        }
    }
    return $pids
}

function Assert-AndroidTestDatasource {
    [CmdletBinding()]
    param([Parameter(Mandatory)][string]$JdbcUrl)

    $match = [regex]::Match(
        $JdbcUrl,
        '^jdbc:mysql://(?<host>[^:/?]+)(?::(?<port>\d+))?/(?<schema>[^?]+)\?(?<query>[^#]+)$',
        [System.Text.RegularExpressions.RegexOptions]::IgnoreCase
    )
    if (-not $match.Success) { throw 'QA datasource URL is malformed.' }

    $port = if ($match.Groups['port'].Success) { [int]$match.Groups['port'].Value } else { 3306 }
    if ($match.Groups['host'].Value -ne '127.0.0.1') {
        throw 'QA datasource host must be 127.0.0.1.'
    }
    if ($port -ne 3306) { throw 'QA datasource port must be 3306.' }
    if ($match.Groups['schema'].Value -ne 'bingo_qa_test') {
        throw 'QA datasource schema must be bingo_qa_test.'
    }
    if ($match.Groups['query'].Value -notmatch '(?i)(?:^|&)createDatabaseIfNotExist=false(?:&|$)') {
        throw 'QA datasource must set createDatabaseIfNotExist=false.'
    }

    return [pscustomobject]@{ Host = '127.0.0.1'; Port = 3306; Schema = 'bingo_qa_test' }
}

function Get-LocalQaFlywayHistorySql {
    [CmdletBinding()]
    param([Parameter(Mandatory)][ValidateSet('Functional', 'Maven')][string]$Lane)

    $columns = "COALESCE(version,''), success, COALESCE(checksum,''), installed_rank, type"
    if ($Lane -eq 'Maven') { $columns += ', script' }
    return "SELECT $columns FROM flyway_schema_history ORDER BY installed_rank"
}

function Compare-LocalQaFlywayVersions {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][string]$Left,
        [Parameter(Mandatory)][string]$Right
    )

    foreach ($version in @($Left, $Right)) {
        if ($version -notmatch '^\d+(?:\.\d+)*$') {
            throw "Invalid Flyway version: $version"
        }
    }
    $leftParts = @($Left.Split('.') | ForEach-Object { [long]$_ })
    $rightParts = @($Right.Split('.') | ForEach-Object { [long]$_ })
    $partCount = [Math]::Max($leftParts.Count, $rightParts.Count)
    for ($index = 0; $index -lt $partCount; $index++) {
        $leftPart = if ($index -lt $leftParts.Count) { $leftParts[$index] } else { 0 }
        $rightPart = if ($index -lt $rightParts.Count) { $rightParts[$index] } else { 0 }
        if ($leftPart -lt $rightPart) { return -1 }
        if ($leftPart -gt $rightPart) { return 1 }
    }
    return 0
}

function Get-LocalQaFlywayVersionMaximum {
    [CmdletBinding()]
    param([Parameter(Mandatory)][string[]]$Versions)

    if ($Versions.Count -eq 0) { throw 'No Flyway versions were provided.' }
    $maximum = $null
    foreach ($version in $Versions) {
        if ($null -eq $maximum -or
            (Compare-LocalQaFlywayVersions -Left $version -Right $maximum) -gt 0) {
            $maximum = $version
        }
    }
    return $maximum
}

function Assert-LocalQaFlywayHistory {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][AllowEmptyCollection()][object[]]$Rows,
        [Parameter(Mandatory)][ValidateSet('Functional', 'Maven')][string]$Lane,
        [Parameter(Mandatory)][AllowEmptyCollection()][string[]]$SourceVersions,
        [Parameter(Mandatory)][string]$ExpectedVersion
    )

    $fieldCount = if ($Lane -eq 'Maven') { 6 } else { 5 }
    if ($Rows.Count -eq 0 -or $SourceVersions.Count -eq 0) {
        throw 'Flyway history or repository migration versions are empty.'
    }
    foreach ($sourceVersion in $SourceVersions) {
        if ($sourceVersion -notmatch '^\d+(?:\.\d+)*$') {
            throw 'Repository migration source contains a malformed version.'
        }
    }
    if ($ExpectedVersion -notmatch '^\d+(?:\.\d+)*$') {
        throw 'Expected Flyway version is malformed.'
    }

    $records = [System.Collections.Generic.List[object]]::new()
    $lastRank = 0
    foreach ($row in $Rows) {
        if ($null -eq $row) { throw 'Flyway history contains a null migration record.' }
        $fields = ([string]$row).Split([char]9, [StringSplitOptions]::None)
        $rank = 0
        if ($fields.Count -ne $fieldCount -or $fields[1] -cne '1' -or
            $fields[3] -notmatch '^\d+$' -or
            -not [int]::TryParse($fields[3], [ref]$rank) -or $rank -le $lastRank -or
            [string]::IsNullOrWhiteSpace($fields[4])) {
            throw 'Flyway history contains a failed, malformed, or unordered migration record.'
        }
        if ($fields[4] -ceq 'SQL' -and [string]::IsNullOrWhiteSpace($fields[2])) {
            throw 'Flyway SQL migration history is missing its checksum.'
        }
        $lastRank = $rank
        $records.Add([pscustomobject]@{ Fields = $fields })
    }

    $source = @($SourceVersions | Sort-Object -Unique)
    $appliedVersions = [System.Collections.Generic.List[string]]::new()
    $baselineVersion = '0'
    foreach ($record in $records) {
        $fields = $record.Fields
        if ([string]::IsNullOrWhiteSpace($fields[0])) { continue }
        if ($fields[0] -notmatch '^\d+(?:\.\d+)*$') {
            throw 'Flyway history contains a malformed migration version.'
        }
        $appliedVersions.Add($fields[0])
        if ($fields[4] -ceq 'BASELINE') {
            if ((Compare-LocalQaFlywayVersions -Left $fields[0] -Right $baselineVersion) -gt 0) {
                $baselineVersion = $fields[0]
            }
        } elseif ($fields[0] -notin $source) {
            throw 'Flyway history contains a migration version absent from source.'
        }
    }

    if ($appliedVersions.Count -eq 0 -or
        (Compare-LocalQaFlywayVersions `
            -Left $appliedVersions[$appliedVersions.Count - 1] -Right $ExpectedVersion) -ne 0) {
        throw 'Flyway history schema version does not match the expected source version.'
    }
    $pendingVersions = @(
        $source | Where-Object {
            (Compare-LocalQaFlywayVersions -Left $_ -Right $baselineVersion) -gt 0 -and
            [string]$_ -notin $appliedVersions
        }
    )
    if ($pendingVersions.Count -gt 0) {
        throw 'Flyway source migrations are pending.'
    }

    return [pscustomobject]@{
        AppliedVersions = $appliedVersions.ToArray()
        BaselineVersion = $baselineVersion
        CurrentVersion = $appliedVersions[$appliedVersions.Count - 1]
        RecordCount = $records.Count
    }
}

function Assert-AndroidTestLocalMysqlServiceIdentity {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][string]$ListenerAddress,
        [Parameter(Mandatory)][int]$ListenerProcessId,
        [Parameter(Mandatory)][string]$ListenerProcessName,
        [Parameter(Mandatory)][int]$ListenerParentProcessId,
        [Parameter(Mandatory)][string]$ServiceName,
        [Parameter(Mandatory)][string]$ServiceState,
        [Parameter(Mandatory)][int]$ServiceProcessId,
        [Parameter(Mandatory)][string]$ServiceProcessName,
        [Parameter(Mandatory)][string]$ServicePathName
    )

    if ($ListenerAddress -cne '127.0.0.1') {
        throw 'Local MySQL must have exactly one IPv4 loopback listener.'
    }
    if ($ServiceName -cne 'MySQL80' -or $ServiceState -cne 'Running') {
        throw 'The local MySQL80 service is not running.'
    }
    if ($ListenerProcessName -cne 'mysqld.exe' -or
        $ServiceProcessName -cne 'mysqld.exe') {
        throw 'The MySQL listener and service processes must be mysqld.exe.'
    }
    if ($ListenerProcessId -ne $ServiceProcessId -and
        $ListenerParentProcessId -ne $ServiceProcessId) {
        throw 'The MySQL listener process is not owned by or a direct child of the MySQL80 service.'
    }

    $executableMatch = [regex]::Match(
        $ServicePathName,
        '^\s*(?:"(?<quoted>[^"]+)"|(?<plain>\S+))'
    )
    $serviceExecutable = if ($executableMatch.Groups['quoted'].Success) {
        $executableMatch.Groups['quoted'].Value
    } elseif ($executableMatch.Groups['plain'].Success) {
        $executableMatch.Groups['plain'].Value
    } else {
        ''
    }
    if ([System.IO.Path]::GetFileName($serviceExecutable) -cne 'mysqld.exe') {
        throw 'The MySQL80 service executable is not mysqld.exe.'
    }

    $defaultsMatch = [regex]::Match(
        $ServicePathName,
        '--defaults-file=(?:"(?<quoted>[^"]+)"|(?<plain>\S+))'
    )
    $activeConfigPath = if ($defaultsMatch.Groups['quoted'].Success) {
        $defaultsMatch.Groups['quoted'].Value
    } elseif ($defaultsMatch.Groups['plain'].Success) {
        $defaultsMatch.Groups['plain'].Value
    } else {
        ''
    }
    if ([string]::IsNullOrWhiteSpace($activeConfigPath) -or
        -not (Test-Path -LiteralPath $activeConfigPath -PathType Leaf)) {
        throw 'The active MySQL80 defaults file could not be verified.'
    }

    return [pscustomobject]@{
        ServiceName = $ServiceName
        ServiceProcessId = $ServiceProcessId
        ListenerProcessId = $ListenerProcessId
        ActiveConfigPath = $activeConfigPath
    }
}

function Assert-AndroidTestMysqlIdentity {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][string]$IdentityRow,
        [Parameter(Mandatory)][string]$ConfiguredUsername
    )

    $parts = $IdentityRow.Trim() -split "`t", 4
    if ($parts.Count -ne 4) { throw 'MySQL identity query did not return four tab-separated columns.' }
    $account = $parts[1] -split '@', 2
    if ($account.Count -ne 2 -or $account[0] -cne $ConfiguredUsername) {
        throw 'Authenticated MySQL username does not match the configured local username.'
    }
    if ($account[1] -notin @('localhost', '127.0.0.1')) {
        throw 'Authenticated MySQL account must be a local host account.'
    }
    if ($parts[0] -cne 'bingo_qa_test') { throw 'Connected MySQL schema is not bingo_qa_test.' }
    if ([int]$parts[3] -ne 3306) { throw 'Connected MySQL server port is not 3306.' }

    return [pscustomobject]@{
        Database = $parts[0]
        CurrentUser = $parts[1]
        ServerHost = $parts[2]
        Port = [int]$parts[3]
    }
}

function ConvertTo-AndroidTestGrantSchemaIdentifier {
    [CmdletBinding()]
    param([Parameter(Mandatory)][string]$Schema)

    if ($Schema -notmatch '^(?:bingo_qa_test|bingo_qa_maven_test|bingo_qa_v22_v40_[0-9a-f]{32}|bingo_qa_maven_v26_v40_[0-9a-f]{32})$') {
        throw 'Database grant target is not an approved local QA schema.'
    }
    # With partial_revokes=OFF, underscores are grant-pattern wildcards.
    return '`' + $Schema.Replace('_', '\_') + '`'
}

function Get-AndroidTestGrantAccountPattern {
    param(
        [Parameter(Mandatory)][string]$Username,
        [Parameter(Mandatory)][string]$HostName
    )

    if ($Username -notmatch '^[A-Za-z0-9_]+$' -or
        $HostName -notmatch '^(?:localhost|127\.0\.0\.1)$') {
        throw 'Database grant identity is not an approved local QA account.'
    }
    $user = [regex]::Escape($Username)
    $host = [regex]::Escape($HostName)
    $quotedUser = "(?:'$user'|``$user``)"
    $quotedHost = "(?:'$host'|``$host``)"
    return $quotedUser + '@' + $quotedHost
}

function Assert-AndroidTestReadonlyGrants {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][string[]]$Grants,
        [Parameter(Mandatory)][string]$Schema,
        [Parameter(Mandatory)][string]$Username,
        [Parameter(Mandatory)][ValidateSet('localhost', '127.0.0.1')][string]$AuthenticatedHost,
        [Parameter(Mandatory)][string]$CurrentRole
    )

    if ($Schema -notin @('bingo_qa_test', 'bingo_qa_maven_test') -or
        $Username -notmatch '^[A-Za-z0-9_]+$') {
        throw 'Read-only database verification target is not an approved local QA identity.'
    }
    if ($CurrentRole.Trim() -cne 'NONE') {
        throw 'Read-only database account has an active role; role-based privileges are not accepted.'
    }

    $accountPattern = Get-AndroidTestGrantAccountPattern -Username $Username -HostName $AuthenticatedHost
    $schemaIdentifier = [regex]::Escape((ConvertTo-AndroidTestGrantSchemaIdentifier -Schema $Schema))
    $usagePattern = '(?i)^GRANT USAGE ON \*\.\* TO ' + $accountPattern + '$'
    $selectPattern = '(?i)^GRANT SELECT ON ' + $schemaIdentifier + '\.\* TO ' + $accountPattern + '$'
    $hasScopedSelect = $false
    $hasUsage = $false

    foreach ($grant in $Grants) {
        $normalized = ([string]$grant).Trim()
        if ($normalized -match $usagePattern) {
            if ($hasUsage) { throw 'Read-only database account has duplicate global USAGE grants.' }
            $hasUsage = $true
            continue
        }
        if ($normalized -match $selectPattern) {
            if ($hasScopedSelect) { throw 'Read-only database account has duplicate schema SELECT grants.' }
            $hasScopedSelect = $true
            continue
        }
        throw 'Read-only database account has an unescaped wildcard, global, cross-schema, writable, grant-option, or role privilege.'
    }
    if (-not $hasUsage -or -not $hasScopedSelect) {
        throw 'Read-only database account lacks its exact USAGE and escaped schema-scoped SELECT grants.'
    }

    return [pscustomobject]@{
        Schema = $Schema
        Username = $Username
        CurrentRole = 'NONE'
        HasSchemaSelect = $true
    }
}

function Assert-AndroidTestReadonlyMysqlIdentity {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][string]$IdentityRow,
        [Parameter(Mandatory)][string[]]$Grants,
        [Parameter(Mandatory)][string]$Username,
        [Parameter(Mandatory)][ValidateSet('bingo_qa_test')][string]$Schema
    )

    if ($Username -notmatch '^[A-Za-z0-9_]+$') {
        throw 'Read-only database username has an unsupported format.'
    }
    $parts = $IdentityRow.Trim() -split "`t"
    if ($parts.Count -ne 5) {
        throw 'Read-only QA database identity query returned an unexpected shape.'
    }
    $identity = Assert-AndroidTestMysqlIdentity `
        -IdentityRow ($parts[0..3] -join "`t") -ConfiguredUsername $Username
    if ([string]::IsNullOrWhiteSpace($identity.ServerHost)) {
        throw 'Read-only QA database identity is missing its server hostname.'
    }
    $authenticatedHost = ($identity.CurrentUser -split '@', 2)[1]
    $null = Assert-AndroidTestReadonlyGrants -Grants $Grants `
        -Schema $Schema -Username $Username `
        -AuthenticatedHost $authenticatedHost -CurrentRole $parts[4]

    return [pscustomobject]@{
        Database = $identity.Database
        CurrentUser = $identity.CurrentUser
        ServerHost = $identity.ServerHost
        Port = $identity.Port
        CurrentRole = $parts[4]
    }
}

function ConvertTo-AndroidTestEvidenceTimestamp {
    param([Parameter(Mandatory)][object]$Value)

    if ($Value -is [DateTimeOffset]) { return $Value }
    if ($Value -is [datetime]) {
        if ($Value.Kind -eq [DateTimeKind]::Unspecified) {
            throw 'Backend identity timestamp has no timezone information.'
        }
        return [DateTimeOffset]::new($Value)
    }
    return [DateTimeOffset]::Parse(
        [string]$Value,
        [Globalization.CultureInfo]::InvariantCulture,
        [Globalization.DateTimeStyles]::RoundtripKind
    )
}

function Assert-AndroidTestBackendIdentityFreshness {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][pscustomobject]$BackendIdentity,
        [Parameter(Mandatory)][int]$ListenerProcessId,
        [Parameter(Mandatory)][DateTimeOffset]$ListenerProcessStartedAt,
        [Parameter(Mandatory)][string]$CurrentSourceCommit,
        [Parameter(Mandatory)][string]$CurrentSourceFingerprint,
        [Parameter(Mandatory)][string]$ActualArtifactSha256,
        [Parameter(Mandatory)][string]$RuntimeIdentityLine,
        [Parameter(Mandatory)][string]$RuntimeGuardsLine,
        [Parameter(Mandatory)][string]$BackendHealth,
        [Parameter(Mandatory)][string]$DatabaseHealth
    )

    foreach ($property in @(
        'runId', 'parentRunId', 'processId', 'processStartedAt', 'sourceCommit', 'sourceSha256',
        'artifactSha256', 'stdoutLogPath', 'stderrLogPath', 'flyway', 'runtimeJobSettings', 'profile', 'qaLane'
    )) {
        if ($null -eq $BackendIdentity.PSObject.Properties[$property]) {
            throw "Run-specific backend identity evidence is missing required field: $property."
        }
    }
    if ($BackendIdentity.profile -cne 'qa' -or $BackendIdentity.qaLane -cne 'local-functional' -or
        $BackendIdentity.runId -notmatch '^QA_PLATFORM_\d{8}_\d{6}(?:_\d{2})?$' -or
        [string]$BackendIdentity.parentRunId -cne [string]$BackendIdentity.runId -or
        [int]$BackendIdentity.processId -ne $ListenerProcessId -or
        [string]::IsNullOrWhiteSpace([string]$BackendIdentity.stdoutLogPath) -or
        [string]::IsNullOrWhiteSpace([string]$BackendIdentity.stderrLogPath) -or
        [string]$BackendIdentity.stdoutLogPath -ceq [string]$BackendIdentity.stderrLogPath) {
        throw 'Backend identity evidence does not belong to the current run and listener.'
    }
    $evidenceStart = ConvertTo-AndroidTestEvidenceTimestamp $BackendIdentity.processStartedAt
    if ([Math]::Abs(($evidenceStart.UtcDateTime - $ListenerProcessStartedAt.UtcDateTime).TotalSeconds) -gt 2) {
        throw 'Saved process start time does not match the live backend listener.'
    }
    if ($CurrentSourceCommit -notmatch '^[0-9a-fA-F]{40}$' -or
        [string]$BackendIdentity.sourceCommit -cne $CurrentSourceCommit -or
        [string]$BackendIdentity.sourceSha256 -cne $CurrentSourceFingerprint -or
        [string]$BackendIdentity.artifactSha256 -cne $ActualArtifactSha256) {
        throw 'Backend source commit, source fingerprint, or artifact hash differs from the current verified build.'
    }
    $runtimePattern = 'QA_TEST_RUNTIME_IDENTITY pid=' + $ListenerProcessId +
        ' profiles=qa lane=local-functional database=bingo_qa_test jdbcHost=127\.0\.0\.1 jdbcPort=3306 flyway=' +
        [regex]::Escape([string]$BackendIdentity.flyway) + ' commit=' +
        [regex]::Escape($CurrentSourceCommit) + ' artifactSha256=' +
        [regex]::Escape($ActualArtifactSha256) + ' sourceSha256=' +
        [regex]::Escape($CurrentSourceFingerprint)
    if ($RuntimeIdentityLine -notmatch $runtimePattern -or
        $RuntimeGuardsLine -notmatch 'QA_TEST_RUNTIME_GUARDS backendDrawScheduler=disabled signupRewardPosting=disabled depositSimulation=disabled adjustmentSimulation=disabled adminCorsOrigin=http://127\.0\.0\.1:5174') {
        throw 'Current startup logs do not prove the guarded runtime identity and controls.'
    }
    $null = Assert-AndroidTestScheduledJobsDisabled -Settings $BackendIdentity.runtimeJobSettings
    if ([string]$BackendIdentity.runtimeJobSettings.sourceCommit -cne $CurrentSourceCommit -or
        [string]$BackendIdentity.runtimeJobSettings.artifactSha256 -cne $ActualArtifactSha256 -or
        [string]$BackendIdentity.runtimeJobSettings.sourceSha256 -cne $CurrentSourceFingerprint) {
        throw 'Runtime scheduled-job evidence does not match the verified source and artifact identity.'
    }
    if ($BackendHealth -cne 'UP' -or $DatabaseHealth -cne 'UP') {
        throw 'Current backend or database health is not UP.'
    }
    return $true
}

function Assert-AndroidTestScheduledJobsDisabled {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][pscustomobject]$Settings,
        [string]$ExpectedDatabase = 'bingo_qa_test'
    )

    foreach ($property in @(
        'activeProfile', 'qaLane', 'globalScheduledJobsEnabled', 'appJobsEnabled',
        'springTaskSchedulingEnabled', 'stateChangingJobs', 'unexpectedEnabledJobs',
        'financialPostingState', 'externalProviderState', 'notificationDeliveryState',
        'database', 'jdbcHost', 'jdbcPort', 'sourceCommit', 'artifactSha256', 'sourceSha256'
    )) {
        if ($null -eq $Settings.PSObject.Properties[$property]) {
            throw "Runtime scheduled-job evidence is missing field: $property."
        }
    }
    if ($ExpectedDatabase -cne 'bingo_qa_test' -and
        $ExpectedDatabase -notmatch '^bingo_qa_(?:maven_v26|v22)_v40_[0-9a-f]{32}$') {
        throw 'Runtime scheduled-job evidence database is outside the approved functional test schemas.'
    }
    $expectedJobs = @(
        'game-live-draw', 'scheduled-session-start', 'policy-activation',
        'automatic-claim-sweep', 'overdue-win-report', 'scheduled-reports',
        'payment-gateway-matching-recovery', 'payment-gateway-financial-reconciliation',
        'payment-gateway-retention', 'notification-dispatch', 'game-reminders'
    )
    if ($Settings.activeProfile -cne 'qa' -or $Settings.qaLane -cne 'local-functional' -or
        [bool]$Settings.globalScheduledJobsEnabled -or
        [bool]$Settings.appJobsEnabled -or
        [bool]$Settings.springTaskSchedulingEnabled -or
        $Settings.database -cne $ExpectedDatabase -or
        $Settings.jdbcHost -cne '127.0.0.1' -or [int]$Settings.jdbcPort -ne 3306) {
        throw 'Runtime scheduled-job evidence does not describe the approved safe android-test target.'
    }
    foreach ($job in $expectedJobs) {
        if ($null -eq $Settings.stateChangingJobs.PSObject.Properties[$job] -or
            [bool]$Settings.stateChangingJobs.$job) {
            throw "State-changing scheduled job is missing or enabled: $job."
        }
    }
    if (@($Settings.unexpectedEnabledJobs).Count -ne 0) {
        throw 'Runtime reports unexpected enabled scheduled jobs.'
    }
    foreach ($property in @(
        'depositSimulationEnabled', 'adjustmentSimulationEnabled',
        'syntheticFinancialTestsEnabled', 'scheduledJobsMayPostFunds'
    )) {
        if ($null -eq $Settings.financialPostingState.PSObject.Properties[$property] -or
            [bool]$Settings.financialPostingState.$property) {
            throw 'Runtime financial posting controls are not all disabled.'
        }
    }
    if ($Settings.externalProviderState.paymentProviderOutboundCalls -cne 'not-configured' -or
        [bool]$Settings.externalProviderState.notificationExternalDeliveryEnabled -or
        [bool]$Settings.externalProviderState.fcmEnabled -or
        [bool]$Settings.notificationDeliveryState.scheduledDispatchEnabled -or
        [bool]$Settings.notificationDeliveryState.gameRemindersEnabled -or
        [bool]$Settings.notificationDeliveryState.externalDeliveryEnabled -or
        [bool]$Settings.notificationDeliveryState.fcmEnabled -or
        $Settings.notificationDeliveryState.emailProvider -cne 'smtp' -or
        $Settings.notificationDeliveryState.emailHost -cne '127.0.0.1' -or
        [int]$Settings.notificationDeliveryState.emailPort -ne 1025 -or
        [bool]$Settings.notificationDeliveryState.emailAuthenticationEnabled -or
        [bool]$Settings.notificationDeliveryState.emailStartTlsEnabled -or
        [bool]$Settings.notificationDeliveryState.emailStartTlsRequired) {
        throw 'Runtime external-provider or notification-delivery controls are not safe.'
    }
    if ($Settings.sourceCommit -notmatch '^[0-9a-fA-F]{40}$' -or
        $Settings.artifactSha256 -notmatch '^[0-9a-fA-F]{64}$' -or
        $Settings.sourceSha256 -notmatch '^[0-9a-fA-F]{64}$') {
        throw 'Runtime scheduled-job evidence has malformed source or artifact identity.'
    }
    return $true
}

function Assert-AndroidTestE2EEnvironment {
    [CmdletBinding()]
    param(
        [AllowNull()][string]$EnvironmentName,
        [AllowNull()][string]$BackendUrl,
        [AllowNull()][string]$EmulatorBackendUrl,
        [AllowNull()][string]$JdbcUrl,
        [AllowNull()][string]$MysqlUsername,
        [AllowNull()][string]$MysqlPassword
    )

    if ($EnvironmentName -cne 'qa') {
        throw 'Android E2E environment must be explicitly set to qa.'
    }
    if ($BackendUrl -cne 'http://127.0.0.1:8080' -or
        $EmulatorBackendUrl -cne 'http://10.0.2.2:8080') {
        throw 'Android E2E must target the approved local backend on port 8080.'
    }
    if ([string]::IsNullOrWhiteSpace($MysqlUsername) -or
        $MysqlUsername -notmatch '^[A-Za-z0-9_]+$' -or
        [string]::IsNullOrWhiteSpace($MysqlPassword)) {
        throw 'Android E2E requires a valid isolated MySQL username and password.'
    }
    if ([string]::IsNullOrWhiteSpace($JdbcUrl)) {
        throw 'Android E2E requires the isolated MySQL datasource URL.'
    }

    $target = Assert-AndroidTestDatasource -JdbcUrl $JdbcUrl
    return [pscustomobject]@{
        Environment = $EnvironmentName
        BackendUrl = $BackendUrl
        EmulatorBackendUrl = $EmulatorBackendUrl
        Database = $target.Schema
        MysqlHost = $target.Host
        MysqlPort = $target.Port
    }
}

function Assert-AndroidTestBackendRuntimeIdentity {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][pscustomobject]$BackendIdentity,
        [AllowNull()][string]$RuntimeIdentityLine,
        [AllowNull()][string]$RuntimeGuardsLine,
        [Parameter(Mandatory)][int]$ListenerProcessId,
        [AllowNull()][string]$BackendHealth,
        [AllowNull()][string]$DatabaseHealth,
        [Parameter(Mandatory)][bool]$BackendJarMatches,
        [Parameter(Mandatory)][bool]$BackendSourceMatches
    )

    foreach ($property in @(
        'profile', 'qaLane', 'database', 'jdbcHost', 'jdbcPort', 'flyway', 'drawScheduler',
        'financialPostingAndSimulation', 'runtimeJobSettings', 'processId', 'backendUrl',
        'emulatorBackendUrl', 'sourceCommit', 'artifactSha256', 'sourceSha256', 'adminOrigin'
    )) {
        if ($null -eq $BackendIdentity.PSObject.Properties[$property]) {
            throw "Backend identity evidence is missing required field: $property."
        }
    }

    if ($BackendIdentity.profile -cne 'qa' -or $BackendIdentity.qaLane -cne 'local-functional' -or
        $BackendIdentity.database -ne 'bingo_qa_test' -or
        $BackendIdentity.jdbcHost -ne '127.0.0.1' -or
        [int]$BackendIdentity.jdbcPort -ne 3306 -or
        $BackendIdentity.drawScheduler -ne 'disabled' -or
        $BackendIdentity.financialPostingAndSimulation -ne 'disabled' -or
        $BackendIdentity.backendUrl -ne 'http://127.0.0.1:8080' -or
        $BackendIdentity.emulatorBackendUrl -ne 'http://10.0.2.2:8080' -or
        $BackendIdentity.adminOrigin -ne 'http://127.0.0.1:5174') {
        throw 'Running backend identity is not the approved isolated, no-financial Android test target.'
    }
    if ([int]$BackendIdentity.processId -le 0 -or
        $ListenerProcessId -ne [int]$BackendIdentity.processId) {
        throw 'Port 8080 listener does not match the saved backend process identity.'
    }
    if ($BackendHealth -ne 'UP' -or $DatabaseHealth -ne 'UP') {
        throw 'Running backend or its database health is not UP.'
    }
    if ($BackendIdentity.sourceCommit -notmatch '^[0-9a-fA-F]{40}$' -or
        $BackendIdentity.artifactSha256 -notmatch '^[0-9a-fA-F]{64}$' -or
        $BackendIdentity.sourceSha256 -notmatch '^[0-9a-fA-F]{64}$' -or
        -not $BackendJarMatches -or -not $BackendSourceMatches) {
        throw 'Running backend artifact or executable source does not match its verified build identity.'
    }

    $identityPattern = 'QA_TEST_RUNTIME_IDENTITY pid={0} profiles=qa lane=local-functional database=bingo_qa_test jdbcHost=127\.0\.0\.1 jdbcPort=3306 flyway={1} commit={2} artifactSha256={3} sourceSha256={4}' -f
        [int]$BackendIdentity.processId,
        [regex]::Escape([string]$BackendIdentity.flyway),
        [regex]::Escape([string]$BackendIdentity.sourceCommit),
        [regex]::Escape([string]$BackendIdentity.artifactSha256),
        [regex]::Escape([string]$BackendIdentity.sourceSha256)
    if ($RuntimeIdentityLine -notmatch $identityPattern) {
        throw 'Running backend startup log does not confirm its actual datasource, profile, schema version, and artifact.'
    }
    if ($RuntimeGuardsLine -notmatch 'QA_TEST_RUNTIME_GUARDS backendDrawScheduler=disabled signupRewardPosting=disabled depositSimulation=disabled adjustmentSimulation=disabled adminCorsOrigin=http://127\.0\.0\.1:5174') {
        throw 'Running backend startup log does not confirm disabled financial and scheduler controls.'
    }
    $null = Assert-AndroidTestScheduledJobsDisabled -Settings $BackendIdentity.runtimeJobSettings
    if ([string]$BackendIdentity.runtimeJobSettings.sourceCommit -cne [string]$BackendIdentity.sourceCommit -or
        [string]$BackendIdentity.runtimeJobSettings.artifactSha256 -cne [string]$BackendIdentity.artifactSha256 -or
        [string]$BackendIdentity.runtimeJobSettings.sourceSha256 -cne [string]$BackendIdentity.sourceSha256) {
        throw 'Runtime scheduled-job evidence does not match the saved backend identity.'
    }

    return [pscustomobject]@{
        ProcessId = [int]$BackendIdentity.processId
        Profile = 'qa'
        QaLane = 'local-functional'
        Database = 'bingo_qa_test'
        MysqlHost = '127.0.0.1'
        MysqlPort = 3306
        Flyway = [string]$BackendIdentity.flyway
        DrawScheduler = 'disabled'
        FinancialPostingAndSimulation = 'disabled'
    }
}

Export-ModuleMember -Function ConvertTo-UpperHexString, ConvertTo-AndroidTestEvidenceTimestamp, ConvertTo-AndroidTestGrantSchemaIdentifier, Get-AndroidTestGrantAccountPattern, Get-QAScenarioStatusesFromOutput, Get-AndroidTestBackendSourceFingerprint, Get-AndroidTestQaSourceFingerprint, Get-AndroidTestBackendLifecycleDecision, Assert-AndroidTestBackendParentRunId, Assert-AndroidTestFunctionalParentRunReadiness, Open-AndroidTestBackendLifecycleLock, Get-AndroidTestTcpListenerPids, Test-AndroidTestProcessCommandLine, Get-VerifiedAndroidTestBackendIdentity, Assert-AndroidTestDatasource, Get-LocalQaFlywayHistorySql, Compare-LocalQaFlywayVersions, Get-LocalQaFlywayVersionMaximum, Assert-LocalQaFlywayHistory, Assert-AndroidTestLocalMysqlServiceIdentity, Assert-AndroidTestMysqlIdentity, Assert-AndroidTestReadonlyGrants, Assert-AndroidTestReadonlyMysqlIdentity, Assert-AndroidTestBackendIdentityFreshness, Assert-AndroidTestScheduledJobsDisabled, Assert-AndroidTestE2EEnvironment, Assert-AndroidTestBackendRuntimeIdentity
