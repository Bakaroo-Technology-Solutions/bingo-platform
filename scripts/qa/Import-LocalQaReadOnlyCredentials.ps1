[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
$storeModule = Join-Path $PSScriptRoot 'LocalQaReadOnlyCredentialStore.psm1'
Import-Module $storeModule -Force
$null = Import-LocalQaReadOnlyCredentials
Write-Host 'Loaded both protected read-only QA database credentials into this PowerShell process only.'
