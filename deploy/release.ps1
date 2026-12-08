<#
.SYNOPSIS
    Turnkey automated release script for client-agent (preflight -> optional version bump -> test -> hardened build & sign -> verify -> optional git tag).
.EXAMPLE
    .\deploy\release.ps1
.EXAMPLE
    .\deploy\release.ps1 -Bump patch -CommitTag -Push
#>
[CmdletBinding()]
param(
    [ValidateSet("", "patch", "minor", "major")]
    [string]$Bump = "",
    [string]$Version = "",
    [switch]$SkipTests,
    [switch]$SkipSigning,
    [string]$SigningCertThumbprint = "",
    [string]$PfxPath = "",
    [string]$PfxPassword = "",
    [string]$TimestampUrl = "http://timestamp.digicert.com",
    [switch]$NoTimestamp,
    [string]$CaDir = "",
    [switch]$CommitTag,
    [switch]$Push
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$AppName = "client-agent"
$ProjectDir = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$PomPath = Join-Path $ProjectDir "pom.xml"
$BuildScript = Join-Path $PSScriptRoot "build-signed-release.ps1"

function Find-ToolPath {
    param([string]$ExeName, [string[]]$ExtraPaths = @())
    foreach ($ep in $ExtraPaths) {
        if (-not [string]::IsNullOrWhiteSpace($ep) -and (Test-Path $ep)) { return $ep }
    }
    $cmd = Get-Command $ExeName -ErrorAction SilentlyContinue | Select-Object -First 1 -ExpandProperty Source
    if ($cmd) { return $cmd }
    return $null
}

function Find-CaAssetsDir {
    param([string]$Explicit)
    $candidates = New-Object System.Collections.Generic.List[string]
    if (-not [string]::IsNullOrWhiteSpace($Explicit)) { $candidates.Add($Explicit) }
    if (-not [string]::IsNullOrWhiteSpace($env:ZAFTA_CA_DIR)) { $candidates.Add($env:ZAFTA_CA_DIR) }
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

function Get-PomVersion {
    param([string]$Path)
    $doc = New-Object System.Xml.XmlDocument
    $doc.PreserveWhitespace = $true
    $doc.Load($Path)
    $ns = New-Object System.Xml.XmlNamespaceManager($doc.NameTable)
    $ns.AddNamespace("m", "http://maven.apache.org/POM/4.0.0")
    $node = $doc.SelectSingleNode("/m:project/m:version", $ns)
    if (-not $node) { throw "Could not find <project>/<version> in $Path" }
    return $node.InnerText.Trim()
}

function Set-PomVersion {
    param([string]$Path, [string]$NewVersion)
    if ($NewVersion -notmatch '^\d+\.\d+\.\d+(-[A-Za-z0-9.-]+)?$') {
        throw "Invalid SemVer '$NewVersion'. Expected MAJOR.MINOR.PATCH (e.g. 1.3.5)."
    }
    $raw = [System.IO.File]::ReadAllText($Path, [System.Text.Encoding]::UTF8)
    $pattern = "(<artifactId>$([regex]::Escape($AppName))</artifactId>\s*<version>)([^<]+)(</version>)"
    $regex = [System.Text.RegularExpressions.Regex]::new($pattern)
    if (-not $regex.IsMatch($raw)) {
        throw "Could not surgically locate <artifactId>$AppName</artifactId><version> in $Path"
    }
    $updated = $regex.Replace($raw, "`${1}$NewVersion`${3}", 1)
    [System.IO.File]::WriteAllText($Path, $updated, (New-Object System.Text.UTF8Encoding($false)))
}

function Resolve-NextSemVer {
    param([string]$Current, [string]$BumpKind, [string]$ExplicitVersion)
    if (-not [string]::IsNullOrWhiteSpace($ExplicitVersion)) { return $ExplicitVersion.Trim() }
    if ([string]::IsNullOrWhiteSpace($BumpKind)) { return $Current }
    $base = ($Current -replace '-.*$', '').Trim()
    $parts = $base -split '\.'
    if ($parts.Count -ne 3) { throw "Cannot compute '$BumpKind' bump from non-3-part version '$Current'." }
    $maj = [int]$parts[0]; $min = [int]$parts[1]; $pat = [int]$parts[2]
    switch ($BumpKind) {
        "major" { $maj++; $min = 0; $pat = 0 }
        "minor" { $min++; $pat = 0 }
        "patch" { $pat++ }
    }
    return "$maj.$min.$pat"
}

$LogDir = Join-Path $ProjectDir "target\release-logs"
$LogFileName = "release-" + (Get-Date -Format "yyyyMMdd-HHmmss") + ".log"
$ReleaseLogPath = Join-Path $LogDir $LogFileName
$TempTranscriptPath = Join-Path ([System.IO.Path]::GetTempPath()) ("zafta-$AppName-$LogFileName")
$transcriptStarted = $false
try {
    Start-Transcript -Path $TempTranscriptPath -Force | Out-Null
    $transcriptStarted = $true
}
catch {
    Write-Verbose "Transcript not started: $_"
}

try {
Write-Host "============================================================"
Write-Host " $AppName Automated Release Pipeline"
Write-Host "============================================================"

# [Step 1/5] Preflight Check
Write-Host "[Step 1/5] Preflight checks..."
$mvnCmd = Find-ToolPath -ExeName "mvn.cmd"
if (-not $mvnCmd) { $mvnCmd = Find-ToolPath -ExeName "mvn" }
if (-not $mvnCmd) { throw "Maven ('mvn') was not found on PATH." }

$javaBinExtras = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME "bin" } else { "" }
foreach ($jdkTool in @("java.exe", "jlink.exe", "jpackage.exe", "jarsigner.exe", "keytool.exe")) {
    $extra = if ($javaBinExtras) { @((Join-Path $javaBinExtras $jdkTool)) } else { @() }
    if (-not (Find-ToolPath -ExeName $jdkTool -ExtraPaths $extra)) {
        throw "Required JDK tool '$jdkTool' was not found. Configure JAVA_HOME to a full JDK 17+."
    }
}

$signToolPath = $null
if (-not $SkipSigning) {
    $kitBins = @(Get-ChildItem -Path "${env:ProgramFiles(x86)}\Windows Kits\10\bin\*\x64\signtool.exe" -ErrorAction SilentlyContinue | Sort-Object FullName -Descending | Select-Object -ExpandProperty FullName)
    $signToolPath = Find-ToolPath -ExeName "signtool.exe" -ExtraPaths $kitBins
    if (-not $signToolPath) { throw "Windows Kits 'signtool.exe' not found. Install Windows 10/11 SDK or pass -SkipSigning." }
}

$resolvedCa = Find-CaAssetsDir -Explicit $CaDir
if (-not $resolvedCa -and -not $SkipSigning) {
    Write-Warning "qms-front/deploy/ca/ was not auto-detected. Pass -CaDir <path> or set ZAFTA_CA_DIR to bundle Root CA & trust-shared-ca.ps1."
}

if ($CommitTag -or $Push) {
    $dirty = @(git -C $ProjectDir status --porcelain)
    if ($dirty.Count -gt 0) {
        throw "-CommitTag / -Push requires a clean Git working tree beforehand. Commit or stash existing changes first."
    }
}

# [Step 2/5] Version Management
$currentVersion = Get-PomVersion -Path $PomPath
$targetVersion = Resolve-NextSemVer -Current $currentVersion -BumpKind $Bump -ExplicitVersion $Version
if ($targetVersion -ne $currentVersion) {
    Write-Host "[Step 2/5] Updating pom.xml version: $currentVersion -> $targetVersion"
    Set-PomVersion -Path $PomPath -NewVersion $targetVersion
}
else {
    Write-Host "[Step 2/5] Keeping version: $currentVersion"
}

# [Step 3/5] Unit & Integration Tests
if ($SkipTests) {
    Write-Host "[Step 3/5] Skipping Maven tests (-SkipTests)."
}
else {
    Write-Host "[Step 3/5] Running Maven tests (mvn test)..."
    Push-Location $ProjectDir
    try {
        & $mvnCmd test
        if ($LASTEXITCODE -ne 0) { throw "mvn test failed with exit code $LASTEXITCODE" }
    }
    finally {
        Pop-Location
    }
}

# [Step 4/5] Hardened Build, Obfuscation & Signing
Write-Host "[Step 4/5] Running hardened signed release build..."
$buildParams = @{ SkipTests = $true }
if ($SkipSigning) { $buildParams["SkipSigning"] = $true }
if ($SigningCertThumbprint) { $buildParams["SigningCertThumbprint"] = $SigningCertThumbprint }
if ($PfxPath) { $buildParams["PfxPath"] = $PfxPath }
if ($PfxPassword) { $buildParams["PfxPassword"] = $PfxPassword }
if ($NoTimestamp) { $buildParams["NoTimestamp"] = $true }
elseif ($TimestampUrl) { $buildParams["TimestampUrl"] = $TimestampUrl }
if ($resolvedCa) { $buildParams["CaDir"] = $resolvedCa }

& $BuildScript @buildParams

# [Step 5/5] Independent Post-Build Integrity & Signature Verification
Write-Host "[Step 5/5] Verifying SHA256SUMS and Authenticode / JAR signatures..."
$distDir = Join-Path $ProjectDir "target\dist"
$sumsPath = Join-Path $distDir "SHA256SUMS"
if (-not (Test-Path $sumsPath)) { throw "Missing checksum manifest: $sumsPath" }

$sumLines = Get-Content -Path $sumsPath | Where-Object { -not [string]::IsNullOrWhiteSpace($_) }
foreach ($line in $sumLines) {
    if ($line -notmatch '^([0-9a-fA-F]{64})\s+(.+)$') { throw "Malformed SHA256SUMS line: $line" }
    $expectedHash = $Matches[1].ToLowerInvariant()
    $relFile = $Matches[2].Trim() -replace '/', '\'
    $fullFile = [System.IO.Path]::GetFullPath((Join-Path $distDir $relFile))
    if (-not (Test-Path $fullFile)) { throw "Missing file listed in SHA256SUMS: $fullFile" }
    $actualHash = (Get-FileHash -Path $fullFile -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($actualHash -ne $expectedHash) { throw "SHA256 mismatch on '$relFile': expected $expectedHash, actual $actualHash" }
}
Write-Host "  SHA256SUMS verified ($($sumLines.Count) files)."

if (-not $SkipSigning) {
    $launcherExe = Join-Path $ProjectDir "target\app-image\$AppName\$AppName.exe"
    $installerExes = @(Get-ChildItem -Path $distDir -Filter "*.exe" -File)
    foreach ($bin in @($launcherExe) + ($installerExes | ForEach-Object { $_.FullName })) {
        & $signToolPath verify /pa $bin | Out-Null
        if ($LASTEXITCODE -ne 0) { throw "signtool verify /pa failed for '$bin' (exit $LASTEXITCODE)" }
        Write-Host "  signtool /pa OK: $(Split-Path -Leaf $bin)"
    }
    $fatJar = Get-ChildItem -Path (Join-Path $ProjectDir "target") -Filter "$AppName-*.jar" -File | Where-Object { $_.Name -notlike "*.jar.original" } | Select-Object -First 1
    $jarsignerExtra = if ($javaBinExtras) { @((Join-Path $javaBinExtras "jarsigner.exe")) } else { @() }
    $jarsignerExe = Find-ToolPath -ExeName "jarsigner.exe" -ExtraPaths $jarsignerExtra
    & $jarsignerExe -verify $fatJar.FullName | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "jarsigner verify failed for '$($fatJar.Name)'" }
    Write-Host "  jarsigner verify OK: $($fatJar.Name)"
}

if ($CommitTag) {
    Write-Host "  Committing version bump & tagging v$targetVersion..."
    git -C $ProjectDir add pom.xml
    git -C $ProjectDir commit -m "chore(release): v$targetVersion"
    if ($LASTEXITCODE -ne 0) { throw "git commit failed." }
    git -C $ProjectDir tag -a "v$targetVersion" -m "Release v$targetVersion"
    if ($LASTEXITCODE -ne 0) { throw "git tag failed." }
    if ($Push) {
        git -C $ProjectDir push --follow-tags
        if ($LASTEXITCODE -ne 0) { throw "git push --follow-tags failed." }
    }
}

Write-Host ""
Write-Host "$AppName v$targetVersion release complete -> $distDir"
Write-Host "Build log: $ReleaseLogPath"
}
finally {
    if ($transcriptStarted) {
        try { Stop-Transcript | Out-Null } catch { }
        if (Test-Path $TempTranscriptPath) {
            New-Item -ItemType Directory -Force -Path $LogDir | Out-Null
            Move-Item -Path $TempTranscriptPath -Destination $ReleaseLogPath -Force -ErrorAction SilentlyContinue
        }
    }
}
