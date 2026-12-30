Set-StrictMode -Version Latest

if (-not ('BingoQaProcessCommandLineProbe' -as [type])) {
    Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;
public static class BingoQaProcessCommandLineProbe {
  [StructLayout(LayoutKind.Sequential)] struct UnicodeString { public ushort Length; public ushort MaximumLength; public IntPtr Buffer; }
  [DllImport("kernel32.dll", SetLastError=true)] static extern IntPtr OpenProcess(uint access, bool inherit, int processId);
  [DllImport("kernel32.dll", SetLastError=true)] static extern bool CloseHandle(IntPtr handle);
  [DllImport("ntdll.dll")] static extern int NtQueryInformationProcess(IntPtr process, int infoClass, IntPtr info, uint length, out uint returned);
  public static bool Matches(int pid, string jar, string resourceUri) {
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
        bool jarMatch=command.Contains("-jar \""+jar+"\"") || command.Contains("-jar "+jar);
        bool profileMatch=command.Contains("--spring.profiles.active=android-test");
        bool configMatch=command.Contains("--spring.config.additional-location="+resourceUri);
        bool bindMatch=command.Contains("--server.address=127.0.0.1");
        return jarMatch && profileMatch && configMatch && bindMatch;
      } finally { Marshal.FreeHGlobal(buffer); }
    } finally { CloseHandle(handle); }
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
        [Parameter(Mandatory)][string]$TestResourcesUri
    )

    try {
        return [BingoQaProcessCommandLineProbe]::Matches($ProcessId, $JarPath, $TestResourcesUri)
    } catch {
        return $false
    }
}

function Get-VerifiedAndroidTestBackendIdentity {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][string]$RepositoryRoot,
        [AllowNull()][string]$EvidencePath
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
    $processStartedAt = $process.StartTime.ToUniversalTime()

    $evidenceRoot = Join-Path $RepositoryRoot 'docs\qa\evidence\platform-e2e-runs'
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
    foreach ($property in @(
        'runId', 'profile', 'database', 'jdbcHost', 'jdbcPort', 'flyway', 'drawScheduler',
        'financialPostingAndSimulation', 'processId', 'processStartedAt', 'backendUrl',
        'emulatorBackendUrl', 'adminOrigin', 'bindAddress', 'sourceCommit', 'artifactPath',
        'artifactSha256', 'sourceSha256', 'stdoutLogPath', 'stderrLogPath'
    )) {
        if ($null -eq $identity.PSObject.Properties[$property]) {
            throw "Run-specific backend identity evidence is missing required field: $property."
        }
    }

    $expectedRunDirectory = [System.IO.Path]::GetFullPath((Split-Path -Parent $identityFile.FullName))
    $expectedRunRoot = [System.IO.Path]::GetFullPath((Join-Path $evidenceRoot ([string]$identity.runId)))
    if ($identity.runId -notmatch '^QA_PLATFORM_\d{8}_\d{6}(?:_\d{2})?$' -or
        -not $expectedRunDirectory.Equals($expectedRunRoot, [StringComparison]::OrdinalIgnoreCase) -or
        $identity.profile -cne 'android-test' -or $identity.database -cne 'bingo_qa_test' -or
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

    $evidenceStartedAt = ConvertTo-AndroidTestEvidenceTimestamp $identity.processStartedAt
    if ([Math]::Abs(($evidenceStartedAt.UtcDateTime - $processStartedAt).TotalSeconds) -gt 2) {
        throw 'Saved process start time does not match the live backend process.'
    }

    $git = Get-Command git.exe -ErrorAction Stop
    $currentCommit = & $git.Source -C $RepositoryRoot rev-parse HEAD
    if ($LASTEXITCODE -ne 0 -or ([string]($currentCommit | Select-Object -First 1)).Trim() -cne [string]$identity.sourceCommit) {
        throw 'Backend source commit does not match the current checkout.'
    }
    if ([string]$identity.sourceCommit -notmatch '^[0-9a-fA-F]{40}$' -or
        [string]$identity.artifactSha256 -notmatch '^[0-9a-fA-F]{64}$' -or
        [string]$identity.sourceSha256 -notmatch '^[0-9a-fA-F]{64}$') {
        throw 'Backend source or artifact identity evidence is malformed.'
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
    if ($sourceFingerprint -cne [string]$identity.sourceSha256) {
        throw 'Backend source fingerprint differs from the current source and QA runtime configuration.'
    }

    $resourcesPath = Join-Path $RepositoryRoot 'bingo-backend\src\test\resources'
    $resourcesUri = ([Uri]::new(($resourcesPath.TrimEnd('\') + '\'))).AbsoluteUri
    if (-not (Test-AndroidTestProcessCommandLine -ProcessId $listenerPid -JarPath $artifactPath -TestResourcesUri $resourcesUri)) {
        throw 'Live backend command line does not match the run-specific artifact, android-test profile, resources, and loopback bind.'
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
    $runtimePattern = 'QA_TEST_RUNTIME_IDENTITY pid=' + $listenerPid +
        ' profiles=android-test database=bingo_qa_test jdbcHost=127\.0\.0\.1 jdbcPort=3306 flyway=' +
        [regex]::Escape([string]$identity.flyway) + ' commit=' +
        [regex]::Escape([string]$identity.sourceCommit) + ' artifactSha256=' +
        [regex]::Escape([string]$identity.artifactSha256) + ' sourceSha256=' +
        [regex]::Escape([string]$identity.sourceSha256)
    $runtimeLine = [string]($logs | Where-Object { $_ -match $runtimePattern } | Select-Object -First 1)
    $guardsLine = [string]($logs | Where-Object {
        $_ -match 'QA_TEST_RUNTIME_GUARDS backendDrawScheduler=removed signupRewardPosting=disabled depositSimulation=disabled adjustmentSimulation=disabled adminCorsOrigin=http://127\.0\.0\.1:5174'
    } | Select-Object -First 1)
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
    $null = Assert-AndroidTestBackendIdentityFreshness `
        -BackendIdentity $identity `
        -ListenerProcessId $listenerPid `
        -ListenerProcessStartedAt ([DateTimeOffset]$processStartedAt) `
        -CurrentSourceCommit ([string]($currentCommit | Select-Object -First 1)).Trim() `
        -CurrentSourceFingerprint $sourceFingerprint `
        -ActualArtifactSha256 $artifactHash `
        -RuntimeIdentityLine $runtimeLine `
        -RuntimeGuardsLine $guardsLine `
        -BackendHealth ([string]$health.status) `
        -DatabaseHealth ([string]$health.components.db.status)

    return [pscustomobject]@{
        Identity = $identity
        EvidencePath = $identityFile.FullName
        BackendHealth = [string]$health.status
        DatabaseHealth = [string]$health.components.db.status
        RuntimeIdentityLine = $runtimeLine
        RuntimeGuardsLine = $guardsLine
        SourceFingerprint = $sourceFingerprint
        ArtifactSha256 = $artifactHash
        ProcessStartedAt = $processStartedAt.ToString('o')
        ListenerProcessId = $listenerPid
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
        'runId', 'processId', 'processStartedAt', 'sourceCommit', 'sourceSha256',
        'artifactSha256', 'stdoutLogPath', 'stderrLogPath', 'flyway'
    )) {
        if ($null -eq $BackendIdentity.PSObject.Properties[$property]) {
            throw "Run-specific backend identity evidence is missing required field: $property."
        }
    }
    if ($BackendIdentity.runId -notmatch '^QA_PLATFORM_\d{8}_\d{6}(?:_\d{2})?$' -or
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
        ' profiles=android-test database=bingo_qa_test jdbcHost=127\.0\.0\.1 jdbcPort=3306 flyway=' +
        [regex]::Escape([string]$BackendIdentity.flyway) + ' commit=' +
        [regex]::Escape($CurrentSourceCommit) + ' artifactSha256=' +
        [regex]::Escape($ActualArtifactSha256) + ' sourceSha256=' +
        [regex]::Escape($CurrentSourceFingerprint)
    if ($RuntimeIdentityLine -notmatch $runtimePattern -or
        $RuntimeGuardsLine -notmatch 'QA_TEST_RUNTIME_GUARDS backendDrawScheduler=removed signupRewardPosting=disabled depositSimulation=disabled adjustmentSimulation=disabled adminCorsOrigin=http://127\.0\.0\.1:5174') {
        throw 'Current startup logs do not prove the guarded runtime identity and controls.'
    }
    if ($BackendHealth -cne 'UP' -or $DatabaseHealth -cne 'UP') {
        throw 'Current backend or database health is not UP.'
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

    if ($EnvironmentName -cne 'android-test') {
        throw 'Android E2E environment must be explicitly set to android-test.'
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
        'profile', 'database', 'jdbcHost', 'jdbcPort', 'flyway', 'drawScheduler',
        'financialPostingAndSimulation', 'processId', 'backendUrl',
        'emulatorBackendUrl', 'sourceCommit', 'artifactSha256', 'sourceSha256', 'adminOrigin'
    )) {
        if ($null -eq $BackendIdentity.PSObject.Properties[$property]) {
            throw "Backend identity evidence is missing required field: $property."
        }
    }

    if ($BackendIdentity.profile -ne 'android-test' -or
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

    $identityPattern = 'QA_TEST_RUNTIME_IDENTITY pid={0} profiles=android-test database=bingo_qa_test jdbcHost=127\.0\.0\.1 jdbcPort=3306 flyway={1} commit={2} artifactSha256={3} sourceSha256={4}' -f
        [int]$BackendIdentity.processId,
        [regex]::Escape([string]$BackendIdentity.flyway),
        [regex]::Escape([string]$BackendIdentity.sourceCommit),
        [regex]::Escape([string]$BackendIdentity.artifactSha256),
        [regex]::Escape([string]$BackendIdentity.sourceSha256)
    if ($RuntimeIdentityLine -notmatch $identityPattern) {
        throw 'Running backend startup log does not confirm its actual datasource, profile, schema version, and artifact.'
    }
    if ($RuntimeGuardsLine -notmatch 'QA_TEST_RUNTIME_GUARDS drawScheduler=disabled signupRewardPosting=disabled depositSimulation=disabled adjustmentSimulation=disabled adminCorsOrigin=http://127\.0\.0\.1:5174') {
        throw 'Running backend startup log does not confirm disabled financial and scheduler controls.'
    }

    return [pscustomobject]@{
        ProcessId = [int]$BackendIdentity.processId
        Profile = 'android-test'
        Database = 'bingo_qa_test'
        MysqlHost = '127.0.0.1'
        MysqlPort = 3306
        Flyway = [string]$BackendIdentity.flyway
        DrawScheduler = 'disabled'
        FinancialPostingAndSimulation = 'disabled'
    }
}

Export-ModuleMember -Function ConvertTo-UpperHexString, ConvertTo-AndroidTestGrantSchemaIdentifier, Get-AndroidTestGrantAccountPattern, Get-QAScenarioStatusesFromOutput, Get-AndroidTestBackendSourceFingerprint, Get-AndroidTestTcpListenerPids, Test-AndroidTestProcessCommandLine, Get-VerifiedAndroidTestBackendIdentity, Assert-AndroidTestDatasource, Get-LocalQaFlywayHistorySql, Compare-LocalQaFlywayVersions, Get-LocalQaFlywayVersionMaximum, Assert-LocalQaFlywayHistory, Assert-AndroidTestLocalMysqlServiceIdentity, Assert-AndroidTestMysqlIdentity, Assert-AndroidTestReadonlyGrants, Assert-AndroidTestBackendIdentityFreshness, Assert-AndroidTestE2EEnvironment, Assert-AndroidTestBackendRuntimeIdentity
