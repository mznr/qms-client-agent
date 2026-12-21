<#
.SYNOPSIS
    Prepares code-signing metadata, runs two-stage hardened jpackage packaging, signs JAR/EXE/PS1 artifacts, verifies obfuscation, and emits trust bundle + SHA256SUMS for client-agent.
#>
param(
    [string]$ProjectDir = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path,
    [ValidateSet("VerifyAndSignOnly", "PrepareMetadata", "FullRelease")]
    [string]$Mode = "VerifyAndSignOnly",
    [string]$SigningCertThumbprint = "",
    [string]$PfxPath = "",
    [string]$PfxPassword = "",
    [string]$TimestampUrl = "http://timestamp.digicert.com",
    [string]$CaDir = "",
    [string]$JavaHomeDir = $env:JAVA_HOME,
    [string]$ProjectVersion = "",
    [switch]$SkipSigning,
    [string]$SkipSigningFlag = ""
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

# --- Application-Specific Settings (client-agent) ---
$AppName = "client-agent"
$Vendor = "Zafta"
$MainClass = "org.springframework.boot.loader.launch.JarLauncher"
$IconRelPath = "deploy\branding\human_queue.ico"
$SplashJavaOption = "-splash:app/splash.png"
$UpgradeUuid = "7f3e1b2a-5d4c-4e8f-9a1b-2c3d4e5f6e7d"
$ObfClassWildcard = "BOOT-INF/classes/com/zafta/client/agent/o/*.class"
$CheckDevConfigs = $true

$targetDir = Join-Path $ProjectDir "target"
$distDir = Join-Path $targetDir "dist"
$appImageRoot = Join-Path $targetDir "app-image"
$installerInputDir = Join-Path $targetDir "installer-input"
$installerConfigDir = Join-Path $installerInputDir "config"
$customJreDir = Join-Path $targetDir "custom-jre"
$mapDir = Join-Path $targetDir "proguard-mapping"

$skipSigningEffective = [bool]$SkipSigning -or ("true" -ieq $SkipSigningFlag.Trim())

function Resolve-EffectiveValue {
    param([string]$Explicit, [string[]]$EnvNames, [string]$Default = "")
    if (-not [string]::IsNullOrWhiteSpace($Explicit)) { return $Explicit.Trim() }
    foreach ($name in $EnvNames) {
        $val = [System.Environment]::GetEnvironmentVariable($name)
        if (-not [string]::IsNullOrWhiteSpace($val)) { return $val.Trim() }
    }
    return $Default
}

function Get-CertSha256Hex {
    param([System.Security.Cryptography.X509Certificates.X509Certificate2]$Cert)
    $sha = [System.Security.Cryptography.SHA256]::Create()
    try {
        return ([BitConverter]::ToString($sha.ComputeHash($Cert.RawData)) -replace "-", "").ToUpperInvariant()
    }
    finally {
        $sha.Dispose()
    }
}

function Find-JdkTool {
    param([string]$ToolName, [string]$JavaHome)
    if (-not [string]::IsNullOrWhiteSpace($JavaHome)) {
        $candidate = Join-Path $JavaHome ("bin\" + $ToolName)
        if (Test-Path $candidate) { return $candidate }
    }
    $cmd = Get-Command $ToolName -ErrorAction SilentlyContinue | Select-Object -First 1 -ExpandProperty Source
    if ($cmd) { return $cmd }
    throw "Required JDK tool '$ToolName' not found under JAVA_HOME ('$JavaHome') or PATH."
}

function Find-SignTool {
    $signTool = Get-Command "signtool.exe" -ErrorAction SilentlyContinue | Select-Object -First 1 -ExpandProperty Source
    if (-not $signTool) {
        $signTool = Get-ChildItem -Path "${env:ProgramFiles(x86)}\Windows Kits\10\bin" -Filter "signtool.exe" -Recurse -ErrorAction SilentlyContinue |
            Where-Object { $_.FullName -match "\\x64\\signtool\.exe$" } |
            Sort-Object FullName -Descending |
            Select-Object -First 1 -ExpandProperty FullName
    }
    if (-not $signTool) {
        throw "signtool.exe not found on PATH or in Windows Kits 10 x64 bin."
    }
    return $signTool
}

function Resolve-SigningCredential {
    param([string]$Pfx, [string]$Pass, [string]$Thumb, [bool]$AllowMissing)

    if (-not [string]::IsNullOrWhiteSpace($Pfx)) {
        if (-not (Test-Path $Pfx)) {
            throw "Signing PFX file not found: $Pfx"
        }
        $resolvedPfx = (Resolve-Path $Pfx).Path
        $coll = New-Object System.Security.Cryptography.X509Certificates.X509Certificate2Collection
        $coll.Import($resolvedPfx, $Pass, [System.Security.Cryptography.X509Certificates.X509KeyStorageFlags]::Exportable)
        $leaf = $coll | Where-Object { $_.HasPrivateKey } | Select-Object -First 1
        if (-not $leaf) {
            throw "PFX '$resolvedPfx' does not contain a certificate with a private key."
        }
        $hasCodeSignEku = @($leaf.EnhancedKeyUsageList | Where-Object { $_.ObjectId -eq "1.3.6.1.5.5.7.3.3" }).Count -gt 0
        if (-not $hasCodeSignEku) {
            throw "Certificate in PFX '$resolvedPfx' ($($leaf.Subject)) lacks Code Signing EKU (1.3.6.1.5.5.7.3.3)."
        }
        return @{
            Mode          = "PFX"
            PfxPath       = $resolvedPfx
            PfxPassword   = $Pass
            Thumbprint    = $leaf.Thumbprint.ToUpperInvariant()
            StoreLocation = ""
            Certificate   = $leaf
            Sha256Hex     = (Get-CertSha256Hex -Cert $leaf)
        }
    }

    if (-not [string]::IsNullOrWhiteSpace($Thumb)) {
        $cleanThumb = ($Thumb -replace "\s+", "").ToUpperInvariant()
        $userCert = Get-ChildItem "Cert:\CurrentUser\My" -ErrorAction SilentlyContinue | Where-Object { $_.Thumbprint -eq $cleanThumb } | Select-Object -First 1
        $machineCert = Get-ChildItem "Cert:\LocalMachine\My" -ErrorAction SilentlyContinue | Where-Object { $_.Thumbprint -eq $cleanThumb } | Select-Object -First 1
        $certObj = if ($userCert) { $userCert } else { $machineCert }
        if (-not $certObj) {
            throw "Certificate with SHA-1 thumbprint '$cleanThumb' not found in Cert:\CurrentUser\My or Cert:\LocalMachine\My."
        }
        if (-not $certObj.HasPrivateKey) {
            throw "Certificate '$cleanThumb' does not have an associated private key required for signing."
        }
        $hasCodeSignEku = @($certObj.EnhancedKeyUsageList | Where-Object { $_.ObjectId -eq "1.3.6.1.5.5.7.3.3" }).Count -gt 0
        if (-not $hasCodeSignEku) {
            throw "Certificate '$cleanThumb' ($($certObj.Subject)) lacks Code Signing EKU (1.3.6.1.5.5.7.3.3)."
        }
        return @{
            Mode          = "Thumbprint"
            PfxPath       = ""
            PfxPassword   = ""
            Thumbprint    = $cleanThumb
            StoreLocation = if ($machineCert -and -not $userCert) { "LocalMachine" } else { "CurrentUser" }
            Certificate   = $certObj
            Sha256Hex     = (Get-CertSha256Hex -Cert $certObj)
        }
    }

    if ($AllowMissing) {
        return $null
    }

    throw ("Hardened release code signing requires a certificate credential. " +
           "Run .\deploy\build-signed-release.ps1, set ZAFTA_SIGN_PFX / ZAFTA_SIGN_PFX_PASSWORD or ZAFTA_SIGN_THUMBPRINT, " +
           "pass -Dcodesign.pfx=... or -Dcodesign.thumbprint=..., or pass -Dcodesign.skip=true for an unsigned local build.")
}

function Resolve-CaAssetsDir {
    param([string]$ExplicitCaDir, [string]$PfxPathUsed)
    $candidates = New-Object System.Collections.Generic.List[string]
    if (-not [string]::IsNullOrWhiteSpace($ExplicitCaDir)) { $candidates.Add($ExplicitCaDir) }
    if (-not [string]::IsNullOrWhiteSpace($PfxPathUsed)) {
        $p1 = Split-Path -Parent $PfxPathUsed
        $p2 = Split-Path -Parent $p1
        $candidates.Add($p1)
        $candidates.Add($p2)
    }
    $probe = $ProjectDir
    for ($depth = 0; $depth -lt 8 -and -not [string]::IsNullOrWhiteSpace($probe); $depth++) {
        foreach ($sub in @("qms-front\deploy\ca", "my-projects\react\zafta\qms-front\deploy\ca")) {
            $candidates.Add((Join-Path $probe $sub))
        }
        $probe = Split-Path -Parent $probe
    }
    foreach ($c in $candidates) {
        if (-not [string]::IsNullOrWhiteSpace($c) -and (Test-Path (Join-Path $c "root.crt"))) {
            return (Resolve-Path $c).Path
        }
    }
    return ""
}

function Invoke-SignToolOnBinary {
    param([string]$SignToolExe, [hashtable]$Cred, [string]$TsUrl, [string]$TargetExe)
    # jpackage emits the app-image launcher with ReadOnly attribute set; clear before signing
    $targetItem = Get-Item -Path $TargetExe
    if ($targetItem.IsReadOnly) {
        $targetItem.IsReadOnly = $false
    }
    $args = New-Object System.Collections.Generic.List[string]
    $args.Add("sign")
    $args.Add("/fd")
    $args.Add("SHA256")
    if ($Cred.Mode -eq "PFX") {
        $args.Add("/f"); $args.Add($Cred.PfxPath)
        if (-not [string]::IsNullOrWhiteSpace($Cred.PfxPassword)) {
            $args.Add("/p"); $args.Add($Cred.PfxPassword)
        }
    }
    else {
        if ($Cred.StoreLocation -eq "LocalMachine") { $args.Add("/sm") }
        $args.Add("/sha1"); $args.Add($Cred.Thumbprint)
    }
    if (-not [string]::IsNullOrWhiteSpace($TsUrl)) {
        $args.Add("/tr"); $args.Add($TsUrl)
        $args.Add("/td"); $args.Add("SHA256")
    }
    $args.Add($TargetExe)
    & $SignToolExe @args
    if ($LASTEXITCODE -ne 0) {
        throw "signtool failed for '$TargetExe' with exit code $LASTEXITCODE"
    }
    $sig = Get-AuthenticodeSignature -FilePath $TargetExe
    Write-Host "[harden-release] Signed $(Split-Path -Leaf $TargetExe) -> Status: $($sig.Status) (Signer: $($sig.SignerCertificate.Subject))"
}

function Invoke-SignJarFile {
    param([hashtable]$Cred, [string]$JarPath, [string]$TsUrl, [string]$JavaHome, [string]$CaAssetsDir)
    $jarsigner = Find-JdkTool -ToolName "jarsigner.exe" -JavaHome $JavaHome
    $keytool = Find-JdkTool -ToolName "keytool.exe" -JavaHome $JavaHome

    $tempPfx = $null
    $tempTrust = $null
    try {
        $ksPath = $Cred.PfxPath
        $ksPass = $Cred.PfxPassword
        if ($Cred.Mode -ne "PFX") {
            $ksPass = [Guid]::NewGuid().ToString("N") + "A1!"
            $tempPfx = Join-Path ([System.IO.Path]::GetTempPath()) ("zafta-jarsign-" + [Guid]::NewGuid().ToString("N") + ".pfx")
            $coll = New-Object System.Security.Cryptography.X509Certificates.X509Certificate2Collection
            [void]$coll.Add($Cred.Certificate)
            [System.IO.File]::WriteAllBytes($tempPfx, $coll.Export([System.Security.Cryptography.X509Certificates.X509ContentType]::Pkcs12, $ksPass))
            $ksPath = $tempPfx
        }
        if ([string]::IsNullOrEmpty($ksPass)) {
            throw "jarsigner requires a non-empty PFX passphrase. Specify ZAFTA_SIGN_PFX_PASSWORD or use thumbprint mode."
        }

        $env:ZAFTA_TMP_JARSIGN_PASS = $ksPass
        $ktOut = & $keytool -list -keystore $ksPath -storetype PKCS12 -storepass:env ZAFTA_TMP_JARSIGN_PASS 2>&1
        if ($LASTEXITCODE -ne 0) {
            throw "Failed to inspect keystore '$ksPath' with keytool: $($ktOut -join "`n")"
        }
        $aliasLine = ($ktOut | Select-String "PrivateKeyEntry" | Select-Object -First 1)
        if (-not $aliasLine) {
            throw "No PrivateKeyEntry alias found in '$ksPath'."
        }
        $alias = ($aliasLine.ToString() -split ",")[0].Trim()

        $signArgs = @(
            "-keystore", $ksPath,
            "-storetype", "PKCS12",
            "-storepass:env", "ZAFTA_TMP_JARSIGN_PASS",
            "-digestalg", "SHA-256",
            "-sigalg", "SHA256withRSA"
        )
        if (-not [string]::IsNullOrWhiteSpace($TsUrl)) {
            $signArgs += @("-tsa", $TsUrl)
        }
        $signArgs += @($JarPath, $alias)

        $invokeNative = {
            param([string]$Exe, [string[]]$ToolArgs)
            $prevEap = $ErrorActionPreference
            $ErrorActionPreference = "Continue"
            try {
                $out = & $Exe @ToolArgs 2>&1
                return @{ ExitCode = $LASTEXITCODE; Output = @($out | ForEach-Object { $_.ToString() }) }
            }
            finally {
                $ErrorActionPreference = $prevEap
            }
        }

        $signRes = & $invokeNative $jarsigner $signArgs
        if ($signRes.ExitCode -ne 0) {
            $signRes.Output | ForEach-Object { Write-Host $_ }
            throw "jarsigner failed for '$JarPath' with exit code $($signRes.ExitCode)"
        }

        $rootCertFile = if (-not [string]::IsNullOrWhiteSpace($CaAssetsDir)) { Join-Path $CaAssetsDir "root.crt" } else { "" }
        $tempLeafCer = Join-Path ([System.IO.Path]::GetTempPath()) ("zafta-leaf-" + [Guid]::NewGuid().ToString("N") + ".cer")
        if (-not [string]::IsNullOrWhiteSpace($rootCertFile) -and (Test-Path $rootCertFile)) {
            $tempTrust = Join-Path ([System.IO.Path]::GetTempPath()) ("zafta-trust-" + [Guid]::NewGuid().ToString("N") + ".p12")
            $env:ZAFTA_TMP_TRUST_PASS = [Guid]::NewGuid().ToString("N")
            [System.IO.File]::WriteAllBytes($tempLeafCer, $Cred.Certificate.Export([System.Security.Cryptography.X509Certificates.X509ContentType]::Cert))
            $kt1 = & $invokeNative $keytool @("-importcert", "-noprompt", "-alias", "zafta-root", "-file", $rootCertFile, "-keystore", $tempTrust, "-storetype", "PKCS12", "-storepass:env", "ZAFTA_TMP_TRUST_PASS")
            if ($kt1.ExitCode -ne 0) {
                $kt1.Output | ForEach-Object { Write-Host $_ }
                throw "Failed to build temporary truststore from '$rootCertFile'."
            }
            $kt2 = & $invokeNative $keytool @("-importcert", "-noprompt", "-alias", "zafta-codesign", "-file", $tempLeafCer, "-keystore", $tempTrust, "-storetype", "PKCS12", "-storepass:env", "ZAFTA_TMP_TRUST_PASS")
            if ($kt2.ExitCode -ne 0) {
                $kt2.Output | ForEach-Object { Write-Host $_ }
                throw "Failed to import public leaf cert into temporary truststore."
            }
            $verRes = & $invokeNative $jarsigner @("-verify", "-strict", "-keystore", $tempTrust, "-storetype", "PKCS12", "-storepass:env", "ZAFTA_TMP_TRUST_PASS", $JarPath)
            if ($verRes.ExitCode -ne 0) {
                $verRes.Output | ForEach-Object { Write-Host $_ }
                throw "jarsigner strict verification against Zafta Root CA failed for '$JarPath' (exit $($verRes.ExitCode))."
            }
        }
        else {
            $verRes = & $invokeNative $jarsigner @("-verify", $JarPath)
            if ($verRes.ExitCode -ne 0) {
                $verRes.Output | ForEach-Object { Write-Host $_ }
                throw "jarsigner verification failed for '$JarPath' (exit $($verRes.ExitCode))."
            }
        }
        Write-Host "[harden-release] Signed & strict-verified JAR: $(Split-Path -Leaf $JarPath)"
    }
    finally {
        Remove-Item Env:ZAFTA_TMP_JARSIGN_PASS -ErrorAction SilentlyContinue
        Remove-Item Env:ZAFTA_TMP_TRUST_PASS -ErrorAction SilentlyContinue
        if ($tempPfx -and (Test-Path $tempPfx)) { Remove-Item $tempPfx -Force -ErrorAction SilentlyContinue }
        if ($tempTrust -and (Test-Path $tempTrust)) { Remove-Item $tempTrust -Force -ErrorAction SilentlyContinue }
        if ($tempLeafCer -and (Test-Path $tempLeafCer)) { Remove-Item $tempLeafCer -Force -ErrorAction SilentlyContinue }
    }
}

function Stage-TrustBundle {
    param([string]$DistPath, [string]$CaAssetsDir, [hashtable]$Cred, [string]$TsUrl)
    if ([string]::IsNullOrWhiteSpace($CaAssetsDir)) {
        if ($Cred -and $Cred.Certificate) {
            $trustOut = Join-Path $DistPath "trust"
            New-Item -ItemType Directory -Force -Path $trustOut | Out-Null
            [System.IO.File]::WriteAllBytes((Join-Path $trustOut "Zafta-QMS-CodeSigning.cer"), $Cred.Certificate.Export([System.Security.Cryptography.X509Certificates.X509ContentType]::Cert))
            Write-Warning "[harden-release] CaDir was not resolved; exported CodeSigning CER only into '$trustOut'. Supply -CaDir or ZAFTA_CA_DIR to bundle Root + trust-shared-ca.ps1."
        }
        return @()
    }

    $trustDir = Join-Path $DistPath "trust"
    if (Test-Path $trustDir) { Remove-Item $trustDir -Recurse -Force }
    New-Item -ItemType Directory -Force -Path $trustDir | Out-Null

    $stagedFiles = New-Object System.Collections.Generic.List[string]
    $rootSrc = Join-Path $CaAssetsDir "root.crt"
    if (Test-Path $rootSrc) {
        $dst = Join-Path $trustDir "Zafta-QMS-Root-CA.crt"
        Copy-Item $rootSrc $dst -Force
        $stagedFiles.Add($dst)
    }
    $intSrc = Join-Path $CaAssetsDir "intermediate.crt"
    if (Test-Path $intSrc) {
        $dst = Join-Path $trustDir "Zafta-QMS-Intermediate-CA.crt"
        Copy-Item $intSrc $dst -Force
        $stagedFiles.Add($dst)
    }
    $csSrc = Join-Path $CaAssetsDir "codesign.cer"
    if (Test-Path $csSrc) {
        $dst = Join-Path $trustDir "Zafta-QMS-CodeSigning.cer"
        Copy-Item $csSrc $dst -Force
        $stagedFiles.Add($dst)
    }
    elseif ($Cred -and $Cred.Certificate) {
        $dst = Join-Path $trustDir "Zafta-QMS-CodeSigning.cer"
        [System.IO.File]::WriteAllBytes($dst, $Cred.Certificate.Export([System.Security.Cryptography.X509Certificates.X509ContentType]::Cert))
        $stagedFiles.Add($dst)
    }

    $trustScriptSrc = Join-Path (Split-Path -Parent $CaAssetsDir) "trust-shared-ca.ps1"
    if (Test-Path $trustScriptSrc) {
        $trustScriptDst = Join-Path $trustDir "trust-shared-ca.ps1"
        Copy-Item $trustScriptSrc $trustScriptDst -Force
        if ($Cred) {
            $signArgs = @{ FilePath = $trustScriptDst; Certificate = $Cred.Certificate; HashAlgorithm = "SHA256" }
            if (-not [string]::IsNullOrWhiteSpace($TsUrl)) { $signArgs["TimestampServer"] = $TsUrl }
            $psSig = Set-AuthenticodeSignature @signArgs
            if ($psSig.Status -ne "Valid" -and $psSig.Status -ne "UnknownError") {
                throw "Failed to Authenticode sign trust-shared-ca.ps1: $($psSig.Status) ($($psSig.StatusMessage))"
            }
            Write-Host "[harden-release] Signed trust/trust-shared-ca.ps1 ($($psSig.Status))"
        }
        $stagedFiles.Add($trustScriptDst)
    }

    foreach ($batName in @("install-trust-certs.bat", "uninstall-trust-certs.bat")) {
        $batCandidates = @(
            (Join-Path $PSScriptRoot ("trust\" + $batName)),
            (Join-Path (Split-Path -Parent $CaAssetsDir) $batName)
        )
        $batSrc = $batCandidates | Where-Object { Test-Path $_ } | Select-Object -First 1
        if ($batSrc) {
            $batDst = Join-Path $trustDir $batName
            Copy-Item $batSrc $batDst -Force
            $stagedFiles.Add($batDst)
        }
    }
    return $stagedFiles
}

function Assert-HardenedIntegrity {
    param([System.IO.FileInfo]$FatJar, [string]$DistPath, [string]$InstallerCfgDir, [string]$AppImgDir, [string]$MapDirPath, [string]$TargetDirPath, [string]$ObfWildcard, [bool]$VerifyDevConfigs, [string]$JavaHome)

    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip = [System.IO.Compression.ZipFile]::OpenRead($FatJar.FullName)
    try {
        $entries = $zip.Entries | ForEach-Object { $_.FullName }
        $obfClasses = @($entries | Where-Object { $_ -like $ObfWildcard })
        if ($obfClasses.Count -eq 0) {
            throw "Verification failed: no obfuscated classes matching '$ObfWildcard' inside $($FatJar.Name)."
        }

        if ($VerifyDevConfigs) {
            if ($entries -contains "BOOT-INF/classes/application-dev.yml" -or $entries -contains "BOOT-INF/classes/logback-spring-dev.xml") {
                throw "Verification failed: development config files leaked into hardened JAR $($FatJar.Name)."
            }
            if ((Test-Path $InstallerCfgDir) -or (Test-Path (Join-Path $InstallerCfgDir "application-dev.yml")) -or (Test-Path (Join-Path $InstallerCfgDir "logback-spring-dev.xml"))) {
                throw "Verification failed: unexpected external config artifacts leaked into $InstallerCfgDir."
            }
        }

        $sampleEntryName = $obfClasses | Select-Object -First 1
        $sampleEntry = $zip.GetEntry($sampleEntryName)
        $tmpClass = Join-Path ([System.IO.Path]::GetTempPath()) ("qms-verify-" + [System.Guid]::NewGuid().ToString("N") + ".class")
        try {
            $inStream = $sampleEntry.Open()
            $outStream = [System.IO.File]::Create($tmpClass)
            try { $inStream.CopyTo($outStream) } finally { $outStream.Dispose(); $inStream.Dispose() }

            $javap = Find-JdkTool -ToolName "javap.exe" -JavaHome $JavaHome
            $javapOut = (& $javap -v $tmpClass) -join "`n"
            if ($javapOut -match "LineNumberTable:" -or $javapOut -match "LocalVariableTable:") {
                throw "Verification failed: debug tables (LineNumberTable/LocalVariableTable) still present in $sampleEntryName."
            }
            Write-Host "[harden-release] Verified stripped debug tables & ProGuard repackaging on $sampleEntryName ($($obfClasses.Count) obfuscated classes)."
        }
        finally {
            if (Test-Path $tmpClass) { Remove-Item -Force $tmpClass }
        }
    }
    finally {
        $zip.Dispose()
    }

    $mappingFiles = @()
    if (Test-Path $MapDirPath) { $mappingFiles += Get-ChildItem -Path $MapDirPath -File }
    $legacyMap = Join-Path $TargetDirPath "proguard_map.txt"
    if (Test-Path $legacyMap) { $mappingFiles += Get-Item $legacyMap }
    if ($mappingFiles.Count -eq 0) {
        throw "Verification failed: no ProGuard mapping file found under $MapDirPath or $legacyMap."
    }

    $cfgFile = Join-Path $AppImgDir ("app\" + $AppName + ".cfg")
    if (Test-Path $cfgFile) {
        $cfgText = Get-Content -Raw -Encoding UTF8 $cfgFile
        if ($cfgText -match "com\.sun\.management\.") {
            throw "Verification failed: jpackage cfg contains -Dcom.sun.management.* which requires omitted jdk.management.agent module ($cfgFile)."
        }
    }

    foreach ($scanDir in @($DistPath, $AppImgDir)) {
        if (-not (Test-Path $scanDir)) { continue }
        $leaks = Get-ChildItem -Path $scanDir -Recurse -File | Where-Object {
            ($_.Name -like "*mapping*" -and $_.Name -ne "tzmappings") -or $_.Name -like "proguard*" -or $_.Extension -in @(".pfx", ".p12", ".key", ".dpapi")
        }
        if ($leaks) {
            $names = ($leaks | Select-Object -ExpandProperty FullName) -join ", "
            throw "SECURITY VERIFICATION FAILED: forbidden file(s) found under '$scanDir': $names"
        }
    }

    $archiveDir = Join-Path $TargetDirPath ("proguard-archive\" + (Get-Date -Format "yyyyMMdd-HHmmss"))
    New-Item -ItemType Directory -Force -Path $archiveDir | Out-Null
    foreach ($mf in $mappingFiles) {
        Copy-Item -Force $mf.FullName (Join-Path $archiveDir $mf.Name)
    }
    Write-Host "[harden-release] Archived ProGuard mappings to $archiveDir (keep private for Retrace)."
}

# --- Resolve Inputs & Environment Fallbacks ---
$effectivePfx = Resolve-EffectiveValue -Explicit $PfxPath -EnvNames @("ZAFTA_SIGN_PFX")
$effectivePass = Resolve-EffectiveValue -Explicit $PfxPassword -EnvNames @("ZAFTA_SIGN_PFX_PASSWORD", "QMS_SIGNING_PFX_PASSWORD")
$effectiveThumb = Resolve-EffectiveValue -Explicit $SigningCertThumbprint -EnvNames @("ZAFTA_SIGN_THUMBPRINT")
$effectiveTs = Resolve-EffectiveValue -Explicit $TimestampUrl -EnvNames @("ZAFTA_SIGN_TIMESTAMP_URL") -Default ""
$effectiveCaDir = Resolve-CaAssetsDir -ExplicitCaDir (Resolve-EffectiveValue -Explicit $CaDir -EnvNames @("ZAFTA_CA_DIR")) -PfxPathUsed $effectivePfx

if ($Mode -eq "PrepareMetadata") {
    $classesRawDir = Join-Path $targetDir "classes-raw"
    $destBaseDir = if (Test-Path $classesRawDir) { $classesRawDir } else { Join-Path $targetDir "classes" }
    $classesMetaDir = Join-Path $destBaseDir "META-INF"
    New-Item -ItemType Directory -Force -Path $classesMetaDir | Out-Null
    $metaPath = Join-Path $classesMetaDir "zafta-codesign.properties"

    if ($skipSigningEffective) {
        [System.IO.File]::WriteAllText($metaPath, "codesign.enforced=false`n", [System.Text.UTF8Encoding]::new($false))
        Write-Host "[harden-release] codesign.skip=true -> wrote codesign.enforced=false to $metaPath"
        exit 0
    }

    $cred = Resolve-SigningCredential -Pfx $effectivePfx -Pass $effectivePass -Thumb $effectiveThumb -AllowMissing:$false
    $content = "codesign.enforced=true`nexpected.signer.sha256=$($cred.Sha256Hex)`n"
    [System.IO.File]::WriteAllText($metaPath, $content, [System.Text.UTF8Encoding]::new($false))
    Write-Host "[harden-release] Pinned signer SHA-256 ($($cred.Sha256Hex)) in $metaPath"
    exit 0
}

if (-not (Test-Path $targetDir)) {
    throw "Target directory not found: $targetDir. Run 'mvn clean package -Phardened -DskipTests' first."
}

$fatJar = Get-ChildItem -Path $targetDir -Filter "*.jar" -File |
    Where-Object { $_.Name -notlike "*.jar.original" } |
    Select-Object -First 1
if (-not $fatJar) {
    throw "No executable fat JAR found in $targetDir."
}

$cred = if ($skipSigningEffective) { $null } else {
    Resolve-SigningCredential -Pfx $effectivePfx -Pass $effectivePass -Thumb $effectiveThumb -AllowMissing:($Mode -eq "VerifyAndSignOnly")
}

if ($Mode -eq "FullRelease") {
    if ($cred) {
        Invoke-SignJarFile -Cred $cred -JarPath $fatJar.FullName -TsUrl $effectiveTs -JavaHome $JavaHomeDir -CaAssetsDir $effectiveCaDir
    }
    else {
        Write-Host "[harden-release] Unsigned mode (-Dcodesign.skip=true): skipping jarsigner on $($fatJar.Name)."
    }

    if (-not (Test-Path $installerInputDir)) { New-Item -ItemType Directory -Force -Path $installerInputDir | Out-Null }
    Copy-Item -Force $fatJar.FullName (Join-Path $installerInputDir $fatJar.Name)

    $jpackageExe = Find-JdkTool -ToolName "jpackage.exe" -JavaHome $JavaHomeDir
    $signToolExe = if ($cred) { Find-SignTool } else { $null }

    $cleanVersion = if (-not [string]::IsNullOrWhiteSpace($ProjectVersion)) { $ProjectVersion } else {
        if ($fatJar.BaseName -match "^${AppName}-(.+)$") { $Matches[1] } else { "1.0.0" }
    }
    $cleanVersion = ($cleanVersion -replace "-.*$", "").Trim()

    if (Test-Path $appImageRoot) { Remove-Item -Recurse -Force $appImageRoot }
    New-Item -ItemType Directory -Force -Path $appImageRoot, $distDir | Out-Null
    Get-ChildItem -Path $distDir -Filter "*.exe" -File -ErrorAction SilentlyContinue | Remove-Item -Force

    $stage1Args = @(
        "--type", "app-image",
        "--name", $AppName,
        "--vendor", $Vendor,
        "--app-version", $cleanVersion,
        "--dest", $appImageRoot,
        "--input", $installerInputDir,
        "--main-jar", $fatJar.Name,
        "--main-class", $MainClass,
        "--runtime-image", $customJreDir,
        "--icon", (Join-Path $ProjectDir $IconRelPath),
        "--java-options", "-Dfile.encoding=UTF-8",
        "--java-options", "-Dspring.profiles.active=prod",
        "--java-options", $SplashJavaOption,
        "--java-options", "-XX:+DisableAttachMechanism",
        "--java-options", "-XX:-HeapDumpOnOutOfMemoryError",
        "--java-options", "-Dqms.security.anti-debug.enabled=true"
    )
    if ($cred) {
        $stage1Args += @("--java-options", "-Dqms.security.code-sign.required=true")
    }

    Write-Host "[harden-release] Running jpackage Stage 1 (app-image)..."
    & $jpackageExe @stage1Args
    if ($LASTEXITCODE -ne 0) {
        throw "jpackage Stage 1 (app-image) failed with exit code $LASTEXITCODE"
    }

    $builtAppImageDir = Join-Path $appImageRoot $AppName
    $launcherExe = Join-Path $builtAppImageDir ($AppName + ".exe")
    if (-not (Test-Path $launcherExe)) {
        throw "Expected installed launcher executable was not generated: $launcherExe"
    }
    $launcherItem = Get-Item -Path $launcherExe
    if ($launcherItem.IsReadOnly) {
        $launcherItem.IsReadOnly = $false
    }

    if ($cred) {
        Invoke-SignToolOnBinary -SignToolExe $signToolExe -Cred $cred -TsUrl $effectiveTs -TargetExe $launcherExe
    }

    $wixResourceDir = Join-Path $ProjectDir "deploy\wix"
    $stage2Args = @(
        "--type", "exe",
        "--app-image", $builtAppImageDir,
        "--name", $AppName,
        "--vendor", $Vendor,
        "--app-version", $cleanVersion,
        "--dest", $distDir,
        "--install-dir", "Zafta\$AppName",
        "--icon", (Join-Path $ProjectDir $IconRelPath),
        "--win-dir-chooser",
        "--win-shortcut",
        "--win-shortcut-prompt",
        "--win-menu",
        "--win-menu-group", "Zafta",
        "--win-upgrade-uuid", $UpgradeUuid
    )
    if (Test-Path $wixResourceDir) {
        $stage2Args += @("--resource-dir", $wixResourceDir)
    }

    Write-Host "[harden-release] Running jpackage Stage 2 (Windows EXE installer)..."
    & $jpackageExe @stage2Args
    if ($LASTEXITCODE -ne 0) {
        throw "jpackage Stage 2 (exe installer) failed with exit code $LASTEXITCODE"
    }
}

$exeFiles = @(Get-ChildItem -Path $distDir -Filter "*.exe" -File -ErrorAction SilentlyContinue)
if ($exeFiles.Count -eq 0) {
    throw "No .exe installer found in $distDir."
}

if ($cred) {
    $signToolExe = Find-SignTool
    foreach ($exe in $exeFiles) {
        Invoke-SignToolOnBinary -SignToolExe $signToolExe -Cred $cred -TsUrl $effectiveTs -TargetExe $exe.FullName
    }
}
elseif ($Mode -eq "VerifyAndSignOnly") {
    Write-Host "[harden-release] Neither -SigningCertThumbprint nor -PfxPath provided; skipping Authenticode signing."
}

$stagedTrustFiles = Stage-TrustBundle -DistPath $distDir -CaAssetsDir $effectiveCaDir -Cred $cred -TsUrl $effectiveTs

Assert-HardenedIntegrity -FatJar $fatJar -DistPath $distDir -InstallerCfgDir $installerConfigDir -AppImgDir $appImageRoot -MapDirPath $mapDir -TargetDirPath $targetDir -ObfWildcard $ObfClassWildcard -VerifyDevConfigs $CheckDevConfigs -JavaHome $JavaHomeDir

$checksumLines = New-Object System.Collections.Generic.List[string]
foreach ($exe in $exeFiles) {
    $h = (Get-FileHash -Path $exe.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
    $checksumLines.Add("$h  $($exe.Name)")
}
foreach ($tf in $stagedTrustFiles) {
    $h = (Get-FileHash -Path $tf -Algorithm SHA256).Hash.ToLowerInvariant()
    $checksumLines.Add("$h  trust/$(Split-Path -Leaf $tf)")
}
$jarHash = (Get-FileHash -Path $fatJar.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
$checksumLines.Add("$jarHash  ../$($fatJar.Name)")

$sumPath = Join-Path $distDir "SHA256SUMS"
[System.IO.File]::WriteAllLines($sumPath, $checksumLines, [System.Text.UTF8Encoding]::new($false))
Write-Host "[harden-release] Wrote checksums to $sumPath"
Get-Content $sumPath
