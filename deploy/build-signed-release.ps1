<#
.SYNOPSIS
    End-to-end hardened + code-signed release builder for client-agent.
.DESCRIPTION
    Runs unit tests (unless -SkipTests), resolves your Zafta Code Signing certificate
    (from -PfxPath / env ZAFTA_SIGN_PFX, -SigningCertThumbprint / env ZAFTA_SIGN_THUMBPRINT, or
    an unambiguous 'Zafta QMS Code Signing' cert in CurrentUser\My), builds obfuscated bytecode +
    custom jlink JRE + signed JAR + two-stage signed EXE installer + signed trust scripts.
#>
[CmdletBinding()]
param(
    [string]$PfxPath = "",
    [string]$PfxPassword = "",
    [string]$SigningCertThumbprint = "",
    [string]$TimestampUrl = "http://timestamp.digicert.com",
    [switch]$NoTimestamp,
    [string]$CaDir = "",
    [switch]$SkipTests,
    [switch]$SkipSigning
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$ProjectDir = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$effectiveTs = if ($NoTimestamp) { "" } else { $TimestampUrl }

$resolvedPfx = if ($PfxPath) { $PfxPath } else { $env:ZAFTA_SIGN_PFX }
$resolvedThumb = if ($SigningCertThumbprint) { $SigningCertThumbprint } else { $env:ZAFTA_SIGN_THUMBPRINT }
$resolvedPass = if ($PfxPassword) { $PfxPassword } elseif ($env:ZAFTA_SIGN_PFX_PASSWORD) { $env:ZAFTA_SIGN_PFX_PASSWORD } else { $env:QMS_SIGNING_PFX_PASSWORD }
$resolvedCaDir = if ($CaDir) { $CaDir } else { $env:ZAFTA_CA_DIR }

if (-not $SkipSigning -and [string]::IsNullOrWhiteSpace($resolvedPfx) -and [string]::IsNullOrWhiteSpace($resolvedThumb)) {
    $candidates = @(Get-ChildItem -Path Cert:\CurrentUser\My, Cert:\LocalMachine\My -CodeSigningCert -ErrorAction SilentlyContinue |
        Where-Object { $_.HasPrivateKey -and $_.Subject -like "*CN=Zafta QMS Code Signing*" -and $_.NotAfter -gt (Get-Date) })
    if ($candidates.Count -eq 1) {
        $resolvedThumb = $candidates[0].Thumbprint
        Write-Host "[build-signed-release] Auto-selected certificate: $($candidates[0].Subject) (Thumbprint: $resolvedThumb)"
    }
    elseif ($candidates.Count -gt 1) {
        throw "Multiple matching 'Zafta QMS Code Signing' certificates found in Windows Cert Store. Pass -SigningCertThumbprint explicitly."
    }
    else {
        $probe = $ProjectDir
        for ($depth = 0; $depth -lt 8 -and -not [string]::IsNullOrWhiteSpace($probe) -and [string]::IsNullOrWhiteSpace($resolvedPfx); $depth++) {
            foreach ($sub in @("qms-front\deploy\ca", "my-projects\react\zafta\qms-front\deploy\ca")) {
                $candCa = Join-Path $probe $sub
                $candidatePfx = Join-Path $candCa "private\codesign.pfx"
                if (Test-Path $candidatePfx) {
                    $resolvedPfx = (Resolve-Path $candidatePfx).Path
                    if (-not $resolvedCaDir) { $resolvedCaDir = (Resolve-Path $candCa).Path }
                    break
                }
            }
            $probe = Split-Path -Parent $probe
        }
        if ([string]::IsNullOrWhiteSpace($resolvedPfx)) {
            throw "No code-signing credential found. Pass -SigningCertThumbprint, -PfxPath, set ZAFTA_SIGN_PFX / ZAFTA_SIGN_THUMBPRINT, or pass -SkipSigning."
        }
    }
}

if (-not $SkipSigning -and -not [string]::IsNullOrWhiteSpace($resolvedPfx) -and [string]::IsNullOrWhiteSpace($resolvedThumb) -and [string]::IsNullOrWhiteSpace($resolvedPass)) {
    $sec = Read-Host -AsSecureString "Enter password for '$resolvedPfx'"
    $bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($sec)
    try { $resolvedPass = [Runtime.InteropServices.Marshal]::PtrToStringAuto($bstr) }
    finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr) }
}

if ([string]::IsNullOrWhiteSpace($resolvedCaDir) -and -not [string]::IsNullOrWhiteSpace($resolvedPfx)) {
    $parentCa = Split-Path -Parent (Split-Path -Parent $resolvedPfx)
    if (Test-Path (Join-Path $parentCa "root.crt")) { $resolvedCaDir = $parentCa }
}
if ([string]::IsNullOrWhiteSpace($resolvedCaDir)) {
    $probe = $ProjectDir
    for ($depth = 0; $depth -lt 8 -and -not [string]::IsNullOrWhiteSpace($probe); $depth++) {
        foreach ($sub in @("qms-front\deploy\ca", "my-projects\react\zafta\qms-front\deploy\ca")) {
            $cand = Join-Path $probe $sub
            if (Test-Path (Join-Path $cand "root.crt")) {
                $resolvedCaDir = (Resolve-Path $cand).Path
                break
            }
        }
        if ($resolvedCaDir) { break }
        $probe = Split-Path -Parent $probe
    }
}

$prevPassEnv = $env:ZAFTA_SIGN_PFX_PASSWORD
$prevCaEnv = $env:ZAFTA_CA_DIR
Push-Location $ProjectDir
try {
    if (-not $SkipTests) {
        Write-Host "[build-signed-release] Step 1/2: Running Maven tests..."
        & mvn test
        if ($LASTEXITCODE -ne 0) { throw "mvn test failed with exit code $LASTEXITCODE" }
    }

    if (-not [string]::IsNullOrWhiteSpace($resolvedPass)) {
        $env:ZAFTA_SIGN_PFX_PASSWORD = $resolvedPass
    }
    if (-not [string]::IsNullOrWhiteSpace($resolvedCaDir)) {
        $env:ZAFTA_CA_DIR = $resolvedCaDir
    }

    $mvnArgs = New-Object System.Collections.Generic.List[string]
    $mvnArgs.Add("clean")
    $mvnArgs.Add("package")
    $mvnArgs.Add("-Phardened")
    $mvnArgs.Add("-DskipTests")
    if ($SkipSigning) {
        $mvnArgs.Add("-Dcodesign.skip=true")
    }
    else {
        $mvnArgs.Add("-Dcodesign.skip=false")
        if (-not [string]::IsNullOrWhiteSpace($resolvedPfx)) {
            $mvnArgs.Add("-Dcodesign.pfx=$resolvedPfx")
        }
        elseif (-not [string]::IsNullOrWhiteSpace($resolvedThumb)) {
            $mvnArgs.Add("-Dcodesign.thumbprint=$resolvedThumb")
        }
        $mvnArgs.Add("-Dcodesign.timestampUrl=$effectiveTs")
    }
    if (-not [string]::IsNullOrWhiteSpace($resolvedCaDir)) {
        $mvnArgs.Add("-Dcodesign.caDir=$resolvedCaDir")
    }

    Write-Host "[build-signed-release] Step 2/2: Building hardened signed release..."
    & mvn @mvnArgs
    if ($LASTEXITCODE -ne 0) { throw "Hardened signed build failed with exit code $LASTEXITCODE" }

    Write-Host ""
    Write-Host "[build-signed-release] Completed successfully. Output artifacts under target\dist\:"
    Get-ChildItem -Path (Join-Path $ProjectDir "target\dist") -Recurse -File | ForEach-Object {
        Write-Host "  $($_.FullName)"
    }
}
finally {
    Pop-Location
    if ($null -eq $prevPassEnv) { Remove-Item Env:ZAFTA_SIGN_PFX_PASSWORD -ErrorAction SilentlyContinue } else { $env:ZAFTA_SIGN_PFX_PASSWORD = $prevPassEnv }
    if ($null -eq $prevCaEnv) { Remove-Item Env:ZAFTA_CA_DIR -ErrorAction SilentlyContinue } else { $env:ZAFTA_CA_DIR = $prevCaEnv }
}
