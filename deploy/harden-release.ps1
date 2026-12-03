param(
    [string]$ProjectDir = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path,
    [string]$SigningCertThumbprint = "",
    [string]$PfxPath = "",
    [string]$PfxPassword = $env:QMS_SIGNING_PFX_PASSWORD,
    [string]$TimestampUrl = "http://timestamp.digicert.com"
)

$ErrorActionPreference = "Stop"

$targetDir = Join-Path $ProjectDir "target"
$distDir = Join-Path $targetDir "dist"
$mapDir = Join-Path $targetDir "proguard-mapping"

if (-not (Test-Path $targetDir)) {
    throw "Target directory not found: $targetDir. Run 'mvn clean package -Phardened -DskipTests' first."
}

$fatJar = Get-ChildItem -Path $targetDir -Filter "*.jar" -File |
    Where-Object { $_.Name -notlike "*.jar.original" } |
    Select-Object -First 1

if (-not $fatJar) {
    throw "No executable fat JAR found in $targetDir."
}

$exeFiles = @()
if (Test-Path $distDir) {
    $exeFiles = Get-ChildItem -Path $distDir -Filter "*.exe" -File
}
if ($exeFiles.Count -eq 0) {
    throw "No .exe installer found in $distDir. Run 'mvn clean package -Phardened -DskipTests' first."
}

if (-not [string]::IsNullOrWhiteSpace($SigningCertThumbprint) -or -not [string]::IsNullOrWhiteSpace($PfxPath)) {
    $signTool = Get-Command "signtool.exe" -ErrorAction SilentlyContinue | Select-Object -ExpandProperty Source
    if (-not $signTool) {
        $signTool = Get-ChildItem -Path "C:\Program Files (x86)\Windows Kits\10\bin" -Filter "signtool.exe" -Recurse -ErrorAction SilentlyContinue |
            Where-Object { $_.FullName -match "\\x64\\signtool\.exe$" } |
            Sort-Object FullName -Descending |
            Select-Object -First 1 -ExpandProperty FullName
    }
    if (-not $signTool) {
        throw "signtool.exe not found on PATH or in Windows Kits 10 x64 bin."
    }

    $signArgsBase = @("sign", "/fd", "SHA256")
    if (-not [string]::IsNullOrWhiteSpace($PfxPath)) {
        if (-not (Test-Path $PfxPath)) {
            throw "Signing PFX file not found: $PfxPath"
        }
        $signArgsBase += @("/f", (Resolve-Path $PfxPath).Path)
        if (-not [string]::IsNullOrWhiteSpace($PfxPassword)) {
            $signArgsBase += @("/p", $PfxPassword)
        }
    } else {
        $cleanThumb = ($SigningCertThumbprint -replace "\s+", "").ToUpperInvariant()
        $userCert = Get-ChildItem "Cert:\CurrentUser\My" -ErrorAction SilentlyContinue | Where-Object { $_.Thumbprint -eq $cleanThumb } | Select-Object -First 1
        $machineCert = Get-ChildItem "Cert:\LocalMachine\My" -ErrorAction SilentlyContinue | Where-Object { $_.Thumbprint -eq $cleanThumb } | Select-Object -First 1
        $certObj = if ($userCert) { $userCert } else { $machineCert }
        if (-not $certObj) {
            throw "Certificate with SHA-1 thumbprint '$cleanThumb' not found in Cert:\CurrentUser\My or Cert:\LocalMachine\My."
        }
        if (-not $certObj.HasPrivateKey) {
            throw "Certificate '$cleanThumb' does not have an associated private key required for signing."
        }
        $hasCodeSignEku = ($certObj.EnhancedKeyUsageList | Where-Object { $_.ObjectId -eq "1.3.6.1.5.5.7.3.3" }).Count -gt 0
        if (-not $hasCodeSignEku) {
            throw "Certificate '$cleanThumb' ($($certObj.Subject)) lacks the Code Signing EKU (1.3.6.1.5.5.7.3.3)."
        }
        if ($machineCert -and -not $userCert) {
            $signArgsBase += "/sm"
        }
        $signArgsBase += @("/sha1", $cleanThumb)
    }

    if (-not [string]::IsNullOrWhiteSpace($TimestampUrl)) {
        $signArgsBase += @("/tr", $TimestampUrl, "/td", "SHA256")
    } else {
        Write-Host "[harden-release] -TimestampUrl is empty; signing without RFC 3161 timestamp."
    }

    foreach ($exe in $exeFiles) {
        Write-Host "[harden-release] Signing $($exe.Name)..."
        $fullArgs = $signArgsBase + @($exe.FullName)
        & $signTool @fullArgs
        if ($LASTEXITCODE -ne 0) {
            throw "signtool failed for $($exe.FullName) with exit code $LASTEXITCODE"
        }
        $sig = Get-AuthenticodeSignature -FilePath $exe.FullName
        Write-Host "[harden-release] Signature status for $($exe.Name): $($sig.Status) (Signer: $($sig.SignerCertificate.Subject), Thumbprint: $($sig.SignerCertificate.Thumbprint))"
    }
} else {
    Write-Host "[harden-release] Neither -SigningCertThumbprint nor -PfxPath provided; skipping Authenticode signing."
}

Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::OpenRead($fatJar.FullName)
try {
    $entries = $zip.Entries | ForEach-Object { $_.FullName }
    $obfClasses = $entries | Where-Object { $_ -like "BOOT-INF/classes/com/zafta/client/agent/o/*.class" }
    if ($obfClasses.Count -eq 0) {
        throw "Verification failed: no obfuscated classes found under BOOT-INF/classes/com/zafta/client/agent/o/ inside $($fatJar.Name)."
    }

    $sampleEntryName = $obfClasses | Select-Object -First 1
    $sampleEntry = $zip.GetEntry($sampleEntryName)
    $tmpClass = Join-Path ([System.IO.Path]::GetTempPath()) ("qms-verify-" + [System.Guid]::NewGuid().ToString("N") + ".class")
    try {
        $inStream = $sampleEntry.Open()
        $outStream = [System.IO.File]::Create($tmpClass)
        try {
            $inStream.CopyTo($outStream)
        } finally {
            $outStream.Dispose()
            $inStream.Dispose()
        }

        $javap = (Get-Command "javap.exe" -ErrorAction SilentlyContinue | Select-Object -ExpandProperty Source)
        if (-not $javap -and $env:JAVA_HOME) {
            $javap = Join-Path $env:JAVA_HOME "bin\javap.exe"
        }
        if ($javap -and (Test-Path $javap)) {
            $javapOut = (& $javap -v $tmpClass) -join "`n"
            if ($javapOut -match "LineNumberTable:" -or $javapOut -match "LocalVariableTable:") {
                throw "Verification failed: debug tables (LineNumberTable/LocalVariableTable) still present in $sampleEntryName."
            }
            Write-Host "[harden-release] Verified stripped debug tables & ProGuard repackaging on $sampleEntryName ($($obfClasses.Count) obfuscated classes)."
        }
    } finally {
        if (Test-Path $tmpClass) { Remove-Item -Force $tmpClass }
    }
} finally {
    $zip.Dispose()
}

$mappingFiles = @()
if (Test-Path $mapDir) {
    $mappingFiles += Get-ChildItem -Path $mapDir -File
}
$legacyMap = Join-Path $targetDir "proguard_map.txt"
if (Test-Path $legacyMap) {
    $mappingFiles += Get-Item $legacyMap
}
if ($mappingFiles.Count -eq 0) {
    throw "Verification failed: no ProGuard mapping file found under $mapDir or $legacyMap."
}

$distLeak = Get-ChildItem -Path $distDir -Recurse -File | Where-Object { $_.Name -like "*mapping*" -or $_.Name -like "proguard*" }
if ($distLeak) {
    throw "Verification failed: ProGuard mapping file leaked into dist directory!"
}

$archiveDir = Join-Path $targetDir ("proguard-archive\" + (Get-Date -Format "yyyyMMdd-HHmmss"))
New-Item -ItemType Directory -Force -Path $archiveDir | Out-Null
foreach ($mf in $mappingFiles) {
    Copy-Item -Force $mf.FullName (Join-Path $archiveDir $mf.Name)
}
Write-Host "[harden-release] Archived ProGuard mappings to $archiveDir (keep private for Retrace)."

$checksumLines = New-Object System.Collections.Generic.List[string]
foreach ($exe in $exeFiles) {
    $h = (Get-FileHash -Path $exe.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
    $checksumLines.Add("$h  $($exe.Name)")
}
$jarHash = (Get-FileHash -Path $fatJar.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
$checksumLines.Add("$jarHash  ../$($fatJar.Name)")

$sumPath = Join-Path $distDir "SHA256SUMS"
[System.IO.File]::WriteAllLines($sumPath, $checksumLines, [System.Text.UTF8Encoding]::new($false))
Write-Host "[harden-release] Wrote checksums to $sumPath"
Get-Content $sumPath
