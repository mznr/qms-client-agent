<#
.SYNOPSIS
    Encrypts Zafta QMS client-agent credentials (client-id & client-secret) into a Windows DPAPI vault.

.DESCRIPTION
    Stores agent credentials using Windows DPAPI ([System.Security.Cryptography.ProtectedData]) bound to
    either the current Windows user (-Scope CurrentUser, default) or the local machine (-Scope LocalMachine).
    Produces an 'agent-credentials.dpapi' file readable by Zafta QMS client-agent without storing secrets
    in config/application.yml.

.PARAMETER ClientId
    Counter agent client identifier provisioned in QMS Admin (/admin/agent-clients). Prompted if omitted.

.PARAMETER ClientSecret
    One-time or rotated client secret. Prompted with masked input if omitted.

.PARAMETER Scope
    DPAPI protection scope: 'CurrentUser' (default, saves to %LOCALAPPDATA%\Zafta\client-agent\agent-credentials.dpapi)
    or 'LocalMachine' (saves next to config/application.yml for shared/pre-provisioned installations).

.PARAMETER TargetPath
    Optional explicit output file path for agent-credentials.dpapi.

.PARAMETER Verify
    After writing, decrypts the vault back in memory to confirm DPAPI readability without printing the secret.

.EXAMPLE
    .\deploy\set-agent-credentials.ps1
    Interactive masked prompt saving for the current Windows user (%LOCALAPPDATA%).

.EXAMPLE
    .\deploy\set-agent-credentials.ps1 -ClientId "agent_counter_1" -Scope LocalMachine -Verify
    Pre-provisions a machine-wide DPAPI vault (run in elevated PowerShell if installed in Program Files).
#>
[CmdletBinding()]
param(
    [string]$ClientId,
    [string]$ClientSecret,
    [ValidateSet("CurrentUser", "LocalMachine")]
    [string]$Scope = "CurrentUser",
    [string]$TargetPath,
    [switch]$Verify
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

Add-Type -AssemblyName System.Security

$EntropyText = "Zafta.QMS.ClientAgent.CredentialVault.v1"
$EntropyBytes = [System.Text.Encoding]::UTF8.GetBytes($EntropyText)
$VaultFileName = "agent-credentials.dpapi"

function Resolve-VaultTargetPath {
    param([string]$RequestedScope, [string]$ExplicitPath)

    if (-not [string]::IsNullOrWhiteSpace($ExplicitPath)) {
        return $ExplicitPath
    }

    if ($RequestedScope -eq "CurrentUser") {
        $localAppData = $env:LOCALAPPDATA
        if ([string]::IsNullOrWhiteSpace($localAppData)) {
            $localAppData = Join-Path $HOME "AppData\Local"
        }
        return Join-Path $localAppData "Zafta\client-agent\$VaultFileName"
    }

    $candidates = @(
        (Join-Path $PWD "config"),
        (Join-Path $PWD "app\config"),
        (Join-Path $PSScriptRoot "..\config"),
        (Join-Path $PSScriptRoot "..\app\config")
    )

    foreach ($dir in $candidates) {
        $yml = Join-Path $dir "application.yml"
        if (Test-Path $yml) {
            return (Join-Path ([System.IO.Path]::GetFullPath($dir)) $VaultFileName)
        }
    }

    return (Join-Path ([System.IO.Path]::GetFullPath((Join-Path $PSScriptRoot "..\config"))) $VaultFileName)
}

function Read-PlainSecretFromSecureInput {
    param([string]$PromptText)
    $secure = Read-Host -Prompt $PromptText -AsSecureString
    $ptr = [System.IntPtr]::Zero
    try {
        $ptr = [System.Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)
        return [System.Runtime.InteropServices.Marshal]::PtrToStringBSTR($ptr)
    }
    finally {
        if ($ptr -ne [System.IntPtr]::Zero) {
            [System.Runtime.InteropServices.Marshal]::ZeroFreeBSTR($ptr)
        }
    }
}

if ([string]::IsNullOrWhiteSpace($ClientId)) {
    $ClientId = Read-Host -Prompt "Enter Agent Client ID (e.g. agent_counter_1)"
}
$ClientId = $ClientId.Trim()
if ([string]::IsNullOrWhiteSpace($ClientId)) {
    throw "ClientId cannot be empty."
}

if ([string]::IsNullOrWhiteSpace($ClientSecret)) {
    $ClientSecret = Read-PlainSecretFromSecureInput -PromptText "Enter Agent Client Secret"
}
$ClientSecret = $ClientSecret.Trim()
if ([string]::IsNullOrWhiteSpace($ClientSecret)) {
    throw "ClientSecret cannot be empty."
}

$resolvedPath = Resolve-VaultTargetPath -RequestedScope $Scope -ExplicitPath $TargetPath
$targetDir = Split-Path -Parent $resolvedPath
if (-not (Test-Path $targetDir)) {
    New-Item -ItemType Directory -Path $targetDir -Force | Out-Null
}

$protectionScope = [System.Security.Cryptography.DataProtectionScope]::$Scope

$payloadObject = [ordered]@{
    version      = 1
    clientId     = $ClientId
    clientSecret = $ClientSecret
}
$payloadJson = $payloadObject | ConvertTo-Json -Compress
$payloadBytes = [System.Text.Encoding]::UTF8.GetBytes($payloadJson)

$protectedBytes = [System.Security.Cryptography.ProtectedData]::Protect(
    $payloadBytes,
    $EntropyBytes,
    $protectionScope
)
[Array]::Clear($payloadBytes, 0, $payloadBytes.Length)
$cipherBase64 = [Convert]::ToBase64String($protectedBytes)

$envelopeObject = [ordered]@{
    version = 1
    format  = "DPAPI"
    scope   = $Scope
    data    = $cipherBase64
}
$envelopeJson = $envelopeObject | ConvertTo-Json

$utf8NoBom = [System.Text.UTF8Encoding]::new($false)
try {
    [System.IO.File]::WriteAllText($resolvedPath, $envelopeJson, $utf8NoBom)
}
catch [System.UnauthorizedAccessException] {
    Write-Error "Access denied writing to '$resolvedPath'. Re-run PowerShell as Administrator for Program Files LocalMachine provisioning, or omit -Scope LocalMachine to use CurrentUser (%LOCALAPPDATA%)."
    exit 1
}

Write-Host ""
Write-Host "DPAPI agent credential vault saved successfully." -ForegroundColor Green
Write-Host "  Path     : $resolvedPath"
Write-Host "  Scope    : $Scope"
Write-Host "  ClientId : $ClientId"

if ($Verify) {
    $readEnvelope = (Get-Content -Raw -Encoding UTF8 -Path $resolvedPath) | ConvertFrom-Json
    $cipherBytes = [Convert]::FromBase64String($readEnvelope.data)
    $decryptedBytes = [System.Security.Cryptography.ProtectedData]::Unprotect(
        $cipherBytes,
        $EntropyBytes,
        $protectionScope
    )
    $decryptedObj = ([System.Text.Encoding]::UTF8.GetString($decryptedBytes)) | ConvertFrom-Json
    [Array]::Clear($decryptedBytes, 0, $decryptedBytes.Length)
    if ($decryptedObj.clientId -eq $ClientId -and -not [string]::IsNullOrWhiteSpace($decryptedObj.clientSecret)) {
        Write-Host "  Verify   : OK (DPAPI decryption confirmed; secret not displayed)" -ForegroundColor Cyan
    }
    else {
        throw "Verification failed after writing DPAPI vault."
    }
}
