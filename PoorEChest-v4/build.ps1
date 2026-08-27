# PoorEChest - one-click build for Windows.
#
# Downloads a private copy of Gradle into .gradle-dist\ (first run only, ~130 MB)
# and builds the plugin. Nothing is installed system-wide, nothing touches PATH.
#
# Run it with:   powershell -ExecutionPolicy Bypass -File build.ps1
#
# Requires JDK 25 on PATH (check with: java -version).

$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot

Write-Host ""
Write-Host "=== PoorEChest build ===" -ForegroundColor Cyan
Write-Host ""

# --- sanity check: are we in the right folder? -----------------------------
if (-not (Test-Path (Join-Path $PSScriptRoot "build.gradle.kts"))) {
    Write-Host "ERROR: build.gradle.kts is not next to this script." -ForegroundColor Red
    Write-Host "Move build.ps1 into the folder that contains build.gradle.kts and src\." -ForegroundColor Red
    exit 1
}

# --- find a JDK, even one that is not on PATH ------------------------------
function Find-JavaHome {
    # 1. Already on PATH?
    $onPath = Get-Command java -ErrorAction SilentlyContinue
    if ($onPath) {
        return (Split-Path (Split-Path $onPath.Source -Parent) -Parent)
    }

    # 2. JAVA_HOME set but not on PATH?
    if ($env:JAVA_HOME -and (Test-Path (Join-Path $env:JAVA_HOME "bin\java.exe"))) {
        return $env:JAVA_HOME
    }

    # 3. Hunt through the usual install locations.
    $roots = @(
        "$env:ProgramFiles\Eclipse Adoptium",
        "$env:ProgramFiles\Java",
        "$env:ProgramFiles\Microsoft",
        "$env:ProgramFiles\Amazon Corretto",
        "$env:ProgramFiles\Zulu",
        "$env:ProgramFiles\BellSoft",
        "${env:ProgramFiles(x86)}\Java",
        "$env:LOCALAPPDATA\Programs\Eclipse Adoptium",
        "$env:LOCALAPPDATA\Programs\Microsoft",
        "$env:USERPROFILE\.jdks"
    )

    $candidates = @()
    foreach ($root in $roots) {
        if (-not (Test-Path $root)) { continue }
        $candidates += Get-ChildItem $root -Directory -ErrorAction SilentlyContinue |
            Where-Object { Test-Path (Join-Path $_.FullName "bin\java.exe") }
    }
    if ($candidates.Count -eq 0) { return $null }

    # Prefer the highest version number in the folder name.
    $best = $candidates | Sort-Object {
        if ($_.Name -match '(\d+)') { [int]$Matches[1] } else { 0 }
    } -Descending | Select-Object -First 1

    return $best.FullName
}

$javaHome = Find-JavaHome
if (-not $javaHome) {
    Write-Host "ERROR: No JDK found on this machine." -ForegroundColor Red
    Write-Host ""
    Write-Host "Install one, then run this script again:" -ForegroundColor Yellow
    Write-Host "    winget install EclipseAdoptium.Temurin.25.JDK" -ForegroundColor Yellow
    Write-Host ""
    Write-Host "or download it from https://adoptium.net (pick Temurin 25, .msi)." -ForegroundColor Yellow
    exit 1
}

# Hand it to Gradle explicitly, so nothing depends on PATH being right.
$env:JAVA_HOME = $javaHome
$env:Path = (Join-Path $javaHome "bin") + ";" + $env:Path

Write-Host "JDK:  $javaHome"
$javaVersion = (& java -version 2>&1) -join " "
Write-Host "      $javaVersion"

if ($javaVersion -notmatch '"(2[5-9]|[3-9][0-9])') {
    Write-Host ""
    Write-Host "WARNING: Minecraft 26.1 needs Java 25. This JDK looks older -" -ForegroundColor Yellow
    Write-Host "the build may fail. Install Temurin 25 if it does." -ForegroundColor Yellow
}
Write-Host ""

# --- fetch Gradle if we do not have it yet ---------------------------------
$gradleVersion = "9.1.0"
$distDir = Join-Path $PSScriptRoot ".gradle-dist"
$gradleBat = Join-Path $distDir "gradle-$gradleVersion\bin\gradle.bat"

if (-not (Test-Path $gradleBat)) {
    Write-Host "Downloading Gradle $gradleVersion (one time, about 130 MB)..." -ForegroundColor Yellow
    New-Item -ItemType Directory -Force -Path $distDir | Out-Null
    $zipPath = Join-Path $distDir "gradle.zip"
    $url = "https://services.gradle.org/distributions/gradle-$gradleVersion-bin.zip"

    $ProgressPreference = "SilentlyContinue"   # much faster download
    Invoke-WebRequest -Uri $url -OutFile $zipPath

    Write-Host "Extracting..." -ForegroundColor Yellow
    Expand-Archive -Path $zipPath -DestinationPath $distDir -Force
    Remove-Item $zipPath

    if (-not (Test-Path $gradleBat)) {
        Write-Host "ERROR: Gradle did not extract as expected. Delete .gradle-dist and retry." -ForegroundColor Red
        exit 1
    }
    Write-Host "Gradle ready." -ForegroundColor Green
    Write-Host ""
}

# --- build -----------------------------------------------------------------
& $gradleBat build
if ($LASTEXITCODE -ne 0) {
    Write-Host ""
    Write-Host "Build failed - copy the error text above and send it over." -ForegroundColor Red
    exit $LASTEXITCODE
}

Write-Host ""
$jar = Get-ChildItem (Join-Path $PSScriptRoot "build\libs") -Filter "*.jar" -ErrorAction SilentlyContinue |
       Select-Object -First 1
if ($jar) {
    Write-Host "DONE. Your plugin is here:" -ForegroundColor Green
    Write-Host "  $($jar.FullName)" -ForegroundColor Green
    Write-Host ""
    Write-Host "Copy it into your server's plugins\ folder and restart the server."
} else {
    Write-Host "Build succeeded but no jar was found in build\libs - odd. Send me the output." -ForegroundColor Yellow
}
Write-Host ""
