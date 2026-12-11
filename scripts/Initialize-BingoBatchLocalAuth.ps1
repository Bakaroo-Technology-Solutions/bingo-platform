[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

foreach ($variableName in 'BINGO_BATCH_SERVICE_TOKEN', 'BINGO_BATCH_BACKEND_TOKEN') {
    $existingToken = [Environment]::GetEnvironmentVariable($variableName, 'User')
    if ([string]::IsNullOrWhiteSpace($existingToken)) {
        $bytes = [byte[]]::new(32)
        $generator = [Security.Cryptography.RandomNumberGenerator]::Create()
        try {
            $generator.GetBytes($bytes)
        } finally {
            $generator.Dispose()
        }

        $token = [Convert]::ToBase64String($bytes).TrimEnd('=').Replace('+', '-').Replace('/', '_')
        [Environment]::SetEnvironmentVariable($variableName, $token, 'User')
    }
}

Write-Output 'BINGO_BATCH_SERVICE_TOKEN is configured for the current Windows user.'
Write-Output 'BINGO_BATCH_BACKEND_TOKEN is configured for the current Windows user.'
Write-Output 'The local backend and Batch launchers will load it automatically.'
