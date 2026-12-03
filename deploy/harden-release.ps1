param(
    [string]$ProjectDir = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path,
    [string]$SigningCertThumbprint = "",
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

if (-not [string]::IsNullOrWhiteSpace($SigningCertThumbprint)) {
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

    foreach ($exe in $exeFiles) {
        Write-Host "[harden-release] Signing $($exe.Name)..."
        & $signTool sign /fd SHA256 /tr $TimestampUrl /td SHA256 /sha1 $SigningCertThumbprint $exe.FullName
        if ($LASTEXITCODE -ne 0) {
            throw "signtool failed for $($exe.FullName) with exit code $LASTEXITCODE"
        }
    }
} else {
    Write-Host "[harden-release] No -SigningCertThumbprint provided; skipping Authenticode signing."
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
