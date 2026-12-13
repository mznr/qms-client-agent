<#
.SYNOPSIS
    Provision or rotate Zafta QMS client-agent DPAPI vaults (counter settings, agent credentials, and Settings UI password).

.DESCRIPTION
    Encrypts sensitive workstation data using Windows DPAPI ([System.Security.Cryptography.ProtectedData])
    into two independent vaults without touching read-only config/application.yml:
      - agent-credentials.dpapi : counterId, serverUrl, clientId, clientSecret
      - settings-auth.dpapi     : salted PBKDF2-HMAC-SHA256 hash of the Settings UI access password

.PARAMETER CounterId
    Counter ID (e.g. "3"). Preserves existing DPAPI value or omits if not specified.

.PARAMETER ServerUrl
    QMS backend URL (e.g. "http://192.168.1.10:6600"). Preserves existing DPAPI value or omits if not specified.

.PARAMETER ClientId
    Counter agent client identifier provisioned in QMS Admin (/admin/agent-clients).

.PARAMETER ClientSecret
    One-time or rotated client secret. Prompted cleanly if ClientId is supplied interactively without secret.

.PARAMETER SettingsPassword
    Password to lock Settings UI access (must satisfy QMS complexity policy: 8+ chars, A-Z, a-z, 0-9, special).

.PARAMETER PromptSettingsPassword
    Prompts securely (with confirmation) for the Settings UI access password.

.PARAMETER ResetSettingsPassword
    Deletes settings-auth.dpapi at the target scope so an operator can set a new Settings password cleanly.

.PARAMETER Scope
    DPAPI protection scope: 'CurrentUser' (default -> %LOCALAPPDATA%\Zafta\client-agent\)
    or 'LocalMachine' (config\ or app\config\ next to application.yml for shared PC provisioning).

.PARAMETER TargetPath
    Optional explicit file path (for single-vault automation/testing). If both vaults are written,
    settings-auth.dpapi is placed in the same directory unless writing settings-auth.dpapi alone.

.PARAMETER Verify
    Decrypts written DPAPI vaults cleanly after saving and confirms PBKDF2 / payload readability without displaying secrets.
#>
[CmdletBinding()]
param(
    [string]$CounterId,
    [string]$ServerUrl,
    [string]$ClientId,
    [string]$ClientSecret,
    [string]$SettingsPassword,
    [switch]$PromptSettingsPassword,
    [switch]$ResetSettingsPassword,
    [switch]$SkipRecoveryKey,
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
$ClientVaultFileName = "agent-credentials.dpapi"
$SettingsVaultFileName = "settings-auth.dpapi"
$Pbkdf2Iterations = 120000

function Resolve-VaultDirectory {
    param([string]$RequestedScope)

    if ($RequestedScope -eq "CurrentUser") {
        $localAppData = $env:LOCALAPPDATA
        if ([string]::IsNullOrWhiteSpace($localAppData)) {
            $localAppData = Join-Path $HOME "AppData\Local"
        }
        return Join-Path $localAppData "Zafta\client-agent"
    }

    $installedRoots = @(
        [System.IO.Path]::GetFullPath($PWD.Path),
        [System.IO.Path]::GetFullPath((Join-Path $PSScriptRoot ".."))
    )
    foreach ($root in $installedRoots) {
        if ((Test-Path (Join-Path $root "client-agent.exe")) -and (Test-Path (Join-Path $root "app"))) {
            return [System.IO.Path]::GetFullPath((Join-Path $root "app\config"))
        }
    }
    if (Test-Path (Join-Path $PWD "app\config")) {
        return [System.IO.Path]::GetFullPath((Join-Path $PWD "app\config"))
    }
    return [System.IO.Path]::GetFullPath((Join-Path $PSScriptRoot "..\config"))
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

function Test-SettingsPasswordPolicy {
    param([string]$Password, [string]$ContextIdentifier)

    $violations = New-Object System.Collections.Generic.List[string]
    if ([string]::IsNullOrWhiteSpace($Password)) {
        $violations.Add("Password must not be blank.")
        return $violations
    }

    foreach ($ch in $Password.ToCharArray()) {
        $code = [int]$ch
        if ($code -lt 0x21 -or $code -gt 0x7E) {
            $violations.Add("Password must use printable English ASCII characters without spaces.")
            break
        }
    }

    if ($Password.Length -lt 8 -or $Password.Length -gt 128) {
        $violations.Add("Password length must be between 8 and 128 characters.")
    }

    if ($Password -cnotmatch "[A-Z]") { $violations.Add("Password must include an uppercase letter (A-Z).") }
    if ($Password -cnotmatch "[a-z]") { $violations.Add("Password must include a lowercase letter (a-z).") }
    if ($Password -notmatch "[0-9]") { $violations.Add("Password must include a digit (0-9).") }
    if ($Password -notmatch "[^A-Za-z0-9]") { $violations.Add("Password must include a special character (e.g. !@#$%).") }

    if (-not [string]::IsNullOrWhiteSpace($ContextIdentifier)) {
        $normId = $ContextIdentifier.Trim().ToLowerInvariant()
        $normPass = $Password.ToLowerInvariant()
        if ($normPass -eq $normId -or ($normId.Length -ge 3 -and $normPass.Contains($normId))) {
            $violations.Add("Password must not contain the clientId or counterId.")
        }
    }

    # Identical consecutive run >= 4 (case-insensitive)
    $lowerPass = $Password.ToLowerInvariant()
    $run = 1
    for ($i = 1; $i -lt $lowerPass.Length; $i++) {
        if ($lowerPass[$i] -eq $lowerPass[$i - 1]) {
            $run++
            if ($run -ge 4) {
                $violations.Add("Password must not contain 4 or more identical consecutive characters.")
                break
            }
        }
        else { $run = 1 }
    }

    # Sequential run >= 5
    $tracks = @(
        "abcdefghijklmnopqrstuvwxyz", "zyxwvutsrqponmlkjihgfedcba",
        "01234567890", "09876543210",
        "qwertyuiop", "poiuytrewq",
        "asdfghjkl", "lkjhgfdsa",
        "zxcvbnm", "mnbvcxz"
    )
    if ($lowerPass.Length -ge 5) {
        $seqFound = $false
        for ($i = 0; $i -le ($lowerPass.Length - 5); $i++) {
            $slice = $lowerPass.Substring($i, 5)
            foreach ($t in $tracks) {
                if ($t.Contains($slice)) { $seqFound = $true; break }
            }
            if ($seqFound) { break }
        }
        if ($seqFound) {
            $violations.Add("Password must not contain sequential patterns (e.g. abcde, 12345, qwerty).")
        }
    }

    $weakCores = @("password", "passw0rd", "qwerty", "qwertyui", "letmein", "changeme", "welcome", "admin123", "12345678")
    $alphaOnly = $lowerPass -replace "[^a-z]", ""
    $alnumOnly = $lowerPass -replace "[^a-z0-9]", ""
    foreach ($core in $weakCores) {
        if ($lowerPass.Contains($core) -or $alphaOnly.Contains($core) -or $alnumOnly.Contains($core)) {
            $violations.Add("Password contains a common weak dictionary pattern.")
            break
        }
    }

    return $violations
}

function Write-DpapiEnvelope {
    param([string]$Path, [string]$PlainJson, [System.Security.Cryptography.DataProtectionScope]$DpapiScope, [string]$ScopeLabel)

    $targetDir = Split-Path -Parent $Path
    if (-not [string]::IsNullOrWhiteSpace($targetDir) -and -not (Test-Path $targetDir)) {
        New-Item -ItemType Directory -Path $targetDir -Force | Out-Null
    }

    $plainBytes = [System.Text.Encoding]::UTF8.GetBytes($PlainJson)
    try {
        $protectedBytes = [System.Security.Cryptography.ProtectedData]::Protect($plainBytes, $EntropyBytes, $DpapiScope)
    }
    finally {
        [Array]::Clear($plainBytes, 0, $plainBytes.Length)
    }

    $envelopeObject = [ordered]@{
        version = 1
        format  = "DPAPI"
        scope   = $ScopeLabel
        data    = [Convert]::ToBase64String($protectedBytes)
    }
    $envelopeJson = $envelopeObject | ConvertTo-Json
    $utf8NoBom = [System.Text.UTF8Encoding]::new($false)

    try {
        [System.IO.File]::WriteAllText($Path, $envelopeJson, $utf8NoBom)
    }
    catch [System.UnauthorizedAccessException] {
        Write-Error "Access denied writing to '$Path'. Re-run PowerShell as Administrator for Program Files LocalMachine provisioning, or omit -Scope LocalMachine to use CurrentUser (%LOCALAPPDATA%)."
        exit 1
    }
}

function Read-ExistingClientVault {
    param([string]$Path, [System.Security.Cryptography.DataProtectionScope]$DpapiScope)
    if (-not (Test-Path $Path)) { return $null }
    try {
        $envObj = (Get-Content -Raw -Encoding UTF8 -Path $Path) | ConvertFrom-Json
        $cipher = [Convert]::FromBase64String($envObj.data)
        $plain = [System.Security.Cryptography.ProtectedData]::Unprotect($cipher, $EntropyBytes, $DpapiScope)
        try {
            return ([System.Text.Encoding]::UTF8.GetString($plain)) | ConvertFrom-Json
        }
        finally {
            [Array]::Clear($plain, 0, $plain.Length)
        }
    }
    catch {
        return $null
    }
}

function Get-Pbkdf2HashBase64 {
    param([string]$Password, [byte[]]$SaltBytes, [int]$Iterations)
    $pwBytes = [System.Text.Encoding]::UTF8.GetBytes($Password)
    $kdf = $null
    try {
        $kdf = New-Object System.Security.Cryptography.Rfc2898DeriveBytes(
            $pwBytes,
            $SaltBytes,
            $Iterations,
            [System.Security.Cryptography.HashAlgorithmName]::SHA256
        )
        return [Convert]::ToBase64String($kdf.GetBytes(32))
    }
    finally {
        [Array]::Clear($pwBytes, 0, $pwBytes.Length)
        if ($null -ne $kdf) { $kdf.Dispose() }
    }
}

function New-MasterRecoveryKey {
    $alphabet = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ"
    $bytes = New-Object byte[] 25
    $rng = [System.Security.Cryptography.RNGCryptoServiceProvider]::new()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    $sb = New-Object System.Text.StringBuilder
    for ($i = 0; $i -lt 25; $i++) {
        if ($i -gt 0 -and ($i % 5) -eq 0) {
            [void]$sb.Append('-')
        }
        [void]$sb.Append($alphabet[$bytes[$i] % $alphabet.Length])
    }
    [Array]::Clear($bytes, 0, $bytes.Length)
    return $sb.ToString()
}

$protectionScope = [System.Security.Cryptography.DataProtectionScope]::$Scope
$baseDir = Resolve-VaultDirectory -RequestedScope $Scope

$hasClientParams = (-not [string]::IsNullOrWhiteSpace($CounterId)) `
    -or (-not [string]::IsNullOrWhiteSpace($ServerUrl)) `
    -or (-not [string]::IsNullOrWhiteSpace($ClientId)) `
    -or (-not [string]::IsNullOrWhiteSpace($ClientSecret))
$hasSettingsPwParams = (-not [string]::IsNullOrWhiteSpace($SettingsPassword)) -or $PromptSettingsPassword.IsPresent

if ($ResetSettingsPassword) {
    $resetTarget = if (-not [string]::IsNullOrWhiteSpace($TargetPath) -and -not $hasClientParams) {
        $TargetPath
    } else {
        Join-Path $baseDir $SettingsVaultFileName
    }
    if (Test-Path $resetTarget) {
        Remove-Item -Path $resetTarget -Force
        Write-Host "Removed Settings access password vault: $resetTarget" -ForegroundColor Yellow
    } else {
        Write-Host "No Settings password vault found at: $resetTarget" -ForegroundColor Gray
    }
    $resetLockoutTarget = Join-Path (Split-Path -Parent $resetTarget) "settings-lockout.dpapi"
    if (Test-Path $resetLockoutTarget) {
        Remove-Item -Path $resetLockoutTarget -Force
    }
    $userLockoutTarget = Join-Path (Resolve-VaultDirectory -RequestedScope "CurrentUser") "settings-lockout.dpapi"
    if (Test-Path $userLockoutTarget) {
        Remove-Item -Path $userLockoutTarget -Force
    }
    if (-not $hasClientParams -and -not $hasSettingsPwParams) {
        exit 0
    }
}

$doClientVault = $hasClientParams
$doSettingsPwVault = $hasSettingsPwParams

if (-not $hasClientParams -and -not $hasSettingsPwParams) {
    Write-Host ""
    Write-Host "Zafta QMS Client-Agent DPAPI Setup" -ForegroundColor Cyan
    Write-Host "  [1] Counter settings & Agent Client credentials ($ClientVaultFileName)"
    Write-Host "  [2] Settings access password ($SettingsVaultFileName)"
    Write-Host "  [3] Both"
    $choice = (Read-Host "Choose option [1/2/3]").Trim()
    switch ($choice) {
        "1" { $doClientVault = $true }
        "2" { $doSettingsPwVault = $true; $PromptSettingsPassword = $true }
        "3" { $doClientVault = $true; $doSettingsPwVault = $true; $PromptSettingsPassword = $true }
        default { throw "Invalid selection '$choice'." }
    }
}

$clientVaultPath = if (-not [string]::IsNullOrWhiteSpace($TargetPath) -and $doClientVault) {
    $TargetPath
} elseif (-not [string]::IsNullOrWhiteSpace($TargetPath)) {
    Join-Path (Split-Path -Parent $TargetPath) $ClientVaultFileName
} else {
    Join-Path $baseDir $ClientVaultFileName
}

$settingsVaultPath = if (-not [string]::IsNullOrWhiteSpace($TargetPath) -and -not $doClientVault) {
    $TargetPath
} elseif (-not [string]::IsNullOrWhiteSpace($TargetPath)) {
    Join-Path (Split-Path -Parent $TargetPath) $SettingsVaultFileName
} else {
    Join-Path $baseDir $SettingsVaultFileName
}

$effectiveContextId = ""

if ($doClientVault) {
    $existing = Read-ExistingClientVault -Path $clientVaultPath -DpapiScope $protectionScope

    if (-not $hasClientParams) {
        $existingCounter = if ($null -ne $existing -and $existing.PSObject.Properties["counterId"]) { $existing.counterId } else { "" }
        $existingUrl = if ($null -ne $existing -and $existing.PSObject.Properties["serverUrl"]) { $existing.serverUrl } else { "" }
        $existingCid = if ($null -ne $existing -and $existing.PSObject.Properties["clientId"]) { $existing.clientId } else { "" }

        $CounterId = Read-Host -Prompt "Enter Counter ID (leave blank to keep '$existingCounter')"
        if ([string]::IsNullOrWhiteSpace($CounterId)) { $CounterId = $existingCounter }

        $ServerUrl = Read-Host -Prompt "Enter QMS Server URL e.g. http://192.168.1.10:6600 (leave blank to keep '$existingUrl')"
        if ([string]::IsNullOrWhiteSpace($ServerUrl)) { $ServerUrl = $existingUrl }

        $ClientId = Read-Host -Prompt "Enter Agent Client ID e.g. agent_counter_1 (leave blank to keep '$existingCid')"
        if ([string]::IsNullOrWhiteSpace($ClientId)) { $ClientId = $existingCid }

        if (-not [string]::IsNullOrWhiteSpace($ClientId) -and [string]::IsNullOrWhiteSpace($ClientSecret)) {
            $ClientSecret = Read-PlainSecretFromSecureInput -PromptText "Enter Agent Client Secret"
        }
    }
    else {
        if ([string]::IsNullOrWhiteSpace($CounterId) -and $null -ne $existing -and $existing.PSObject.Properties["counterId"]) {
            $CounterId = $existing.counterId
        }
        if ([string]::IsNullOrWhiteSpace($ServerUrl) -and $null -ne $existing -and $existing.PSObject.Properties["serverUrl"]) {
            $ServerUrl = $existing.serverUrl
        }
        if ([string]::IsNullOrWhiteSpace($ClientId) -and $null -ne $existing -and $existing.PSObject.Properties["clientId"]) {
            $ClientId = $existing.clientId
        }
        if ([string]::IsNullOrWhiteSpace($ClientSecret) -and -not [string]::IsNullOrWhiteSpace($ClientId)) {
            if ($null -ne $existing -and $existing.PSObject.Properties["clientSecret"] -and -not [string]::IsNullOrWhiteSpace($existing.clientSecret)) {
                $ClientSecret = $existing.clientSecret
            }
            elseif (-not $hasClientParams -or ($PSBoundParameters.ContainsKey("ClientId") -and -not $PSBoundParameters.ContainsKey("ClientSecret"))) {
                $ClientSecret = Read-PlainSecretFromSecureInput -PromptText "Enter Agent Client Secret"
            }
        }
    }

    $CounterId = if ($null -ne $CounterId) { $CounterId.Trim() } else { "" }
    $ServerUrl = if ($null -ne $ServerUrl) { $ServerUrl.Trim() } else { "" }
    $ClientId = if ($null -ne $ClientId) { $ClientId.Trim() } else { "" }
    $ClientSecret = if ($null -ne $ClientSecret) { $ClientSecret.Trim() } else { "" }

    if ([string]::IsNullOrWhiteSpace($CounterId) -and [string]::IsNullOrWhiteSpace($ServerUrl) `
        -and [string]::IsNullOrWhiteSpace($ClientId) -and [string]::IsNullOrWhiteSpace($ClientSecret)) {
        throw "At least one counter setting or client credential must be provided."
    }
    if (-not [string]::IsNullOrWhiteSpace($ClientSecret) -and [string]::IsNullOrWhiteSpace($ClientId)) {
        throw "ClientId cannot be empty when ClientSecret is set."
    }

    $payloadMap = [ordered]@{ version = 1 }
    if (-not [string]::IsNullOrWhiteSpace($CounterId)) { $payloadMap.counterId = $CounterId }
    if (-not [string]::IsNullOrWhiteSpace($ServerUrl)) { $payloadMap.serverUrl = $ServerUrl }
    if (-not [string]::IsNullOrWhiteSpace($ClientId)) { $payloadMap.clientId = $ClientId }
    if (-not [string]::IsNullOrWhiteSpace($ClientSecret)) { $payloadMap.clientSecret = $ClientSecret }

    $payloadJson = $payloadMap | ConvertTo-Json -Compress
    Write-DpapiEnvelope -Path $clientVaultPath -PlainJson $payloadJson -DpapiScope $protectionScope -ScopeLabel $Scope
    $effectiveContextId = if (-not [string]::IsNullOrWhiteSpace($ClientId)) { $ClientId } else { $CounterId }

    Write-Host ""
    Write-Host "DPAPI agent vault saved successfully." -ForegroundColor Green
    Write-Host "  Path      : $clientVaultPath"
    Write-Host "  Scope     : $Scope"
    if (-not [string]::IsNullOrWhiteSpace($CounterId)) { Write-Host "  CounterId : $CounterId" }
    if (-not [string]::IsNullOrWhiteSpace($ServerUrl)) { Write-Host "  ServerUrl : $ServerUrl" }
    if (-not [string]::IsNullOrWhiteSpace($ClientId)) { Write-Host "  ClientId  : $ClientId" }

    if ($Verify) {
        $decryptedObj = Read-ExistingClientVault -Path $clientVaultPath -DpapiScope $protectionScope
        if ($null -eq $decryptedObj) {
            throw "Verification failed decrypting client DPAPI vault."
        }
        Write-Host "  Verify    : OK (DPAPI decryption confirmed; secrets not displayed)" -ForegroundColor Cyan
    }
}

if ($doSettingsPwVault) {
    if ([string]::IsNullOrWhiteSpace($SettingsPassword)) {
        $pw1 = Read-PlainSecretFromSecureInput -PromptText "Enter new Settings access password"
        $pw2 = Read-PlainSecretFromSecureInput -PromptText "Confirm new Settings access password"
        if ($pw1 -cne $pw2) {
            throw "Settings password and confirmation do not match."
        }
        $SettingsPassword = $pw1
    }

    $violations = @(Test-SettingsPasswordPolicy -Password $SettingsPassword -ContextIdentifier $effectiveContextId)
    if ($violations.Count -gt 0) {
        throw ("Settings password does not meet complexity policy:`n - " + ($violations -join "`n - "))
    }

    $saltBytes = New-Object byte[] 16
    $rng = [System.Security.Cryptography.RNGCryptoServiceProvider]::new()
    try { $rng.GetBytes($saltBytes) } finally { $rng.Dispose() }

    $hashB64 = Get-Pbkdf2HashBase64 -Password $SettingsPassword -SaltBytes $saltBytes -Iterations $Pbkdf2Iterations
    $saltB64 = [Convert]::ToBase64String($saltBytes)
    [Array]::Clear($saltBytes, 0, $saltBytes.Length)

    $recordMap = [ordered]@{
        version                     = 2
        type                        = "SETTINGS_PASSWORD"
        recordId                    = [guid]::NewGuid().ToString()
        algorithm                   = "PBKDF2WithHmacSHA256"
        iterations                  = $Pbkdf2Iterations
        saltBase64                  = $saltB64
        hashBase64                  = $hashB64
        failedAttempts              = 0
        lockoutUntilEpochSec        = 0
        hardLocked                  = $false
        recoveryFailedAttempts      = 0
        recoveryLockoutUntilEpochSec= 0
        recoveryHardLocked          = $false
        updatedAtEpochSec           = [DateTimeOffset]::UtcNow.ToUnixTimeSeconds()
    }

    $generatedRecoveryKey = $null
    if (-not $SkipRecoveryKey) {
        $generatedRecoveryKey = New-MasterRecoveryKey
        $normalizedRecKey = $generatedRecoveryKey.Replace("-", "").ToUpperInvariant()
        $recSalt = New-Object byte[] 16
        $recRng = [System.Security.Cryptography.RNGCryptoServiceProvider]::new()
        try { $recRng.GetBytes($recSalt) } finally { $recRng.Dispose() }
        $recHashB64 = Get-Pbkdf2HashBase64 -Password $normalizedRecKey -SaltBytes $recSalt -Iterations $Pbkdf2Iterations
        $recordMap.recoverySaltBase64 = [Convert]::ToBase64String($recSalt)
        $recordMap.recoveryHashBase64 = $recHashB64
        [Array]::Clear($recSalt, 0, $recSalt.Length)
    }

    $recordJson = $recordMap | ConvertTo-Json -Compress

    Write-DpapiEnvelope -Path $settingsVaultPath -PlainJson $recordJson -DpapiScope $protectionScope -ScopeLabel $Scope
    $sidecarNextToTarget = Join-Path (Split-Path -Parent $settingsVaultPath) "settings-lockout.dpapi"
    if (Test-Path $sidecarNextToTarget) {
        Remove-Item -Path $sidecarNextToTarget -Force
    }

    Write-Host ""
    Write-Host "DPAPI Settings access password saved successfully." -ForegroundColor Green
    Write-Host "  Path  : $settingsVaultPath"
    Write-Host "  Scope : $Scope"
    if ($null -ne $generatedRecoveryKey) {
        Write-Host "  Master Recovery Key (SAVE THIS OFFLINE - shown once): $generatedRecoveryKey" -ForegroundColor Yellow
    }

    if ($Verify) {
        $readRecord = Read-ExistingClientVault -Path $settingsVaultPath -DpapiScope $protectionScope
        if ($null -eq $readRecord -or $readRecord.type -ne "SETTINGS_PASSWORD") {
            throw "Verification failed reading settings-auth DPAPI vault."
        }
        $checkSalt = [Convert]::FromBase64String($readRecord.saltBase64)
        $recomputed = Get-Pbkdf2HashBase64 -Password $SettingsPassword -SaltBytes $checkSalt -Iterations ([int]$readRecord.iterations)
        if ($recomputed -cne $readRecord.hashBase64) {
            throw "PBKDF2 hash verification mismatch in settings-auth.dpapi."
        }
        $hasRecKey = ($null -ne $readRecord.PSObject.Properties["recoveryHashBase64"]) -and (-not [string]::IsNullOrWhiteSpace($readRecord.recoveryHashBase64))
        Write-Host "  Verify : OK (DPAPI + PBKDF2-HMAC-SHA256 verified, version=$($readRecord.version), hasRecoveryKey=$hasRecKey)" -ForegroundColor Cyan
    }
}
