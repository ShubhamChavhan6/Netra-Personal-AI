# Packages NETRA backend (and Flutter Windows app if present) for Windows distribution.
# Run from repo root:  .\scripts\package_windows.ps1
$ErrorActionPreference = "Stop"

$root = Split-Path -Parent $PSScriptRoot
$dist = Join-Path $root "dist"
if (-not (Test-Path $dist)) { New-Item -ItemType Directory -Path $dist -Force | Out-Null }

Write-Host "==> Building Spring Boot backend JAR..." -ForegroundColor Cyan
Push-Location $root
.\mvnw.cmd package -DskipTests
$jar = Get-ChildItem -Path (Join-Path $root "target") -Filter "*.jar" | Where-Object { $_.Name -notlike "*original*" } | Select-Object -First 1
if (-not $jar) { throw "Backend JAR not found in target/" }

# Bundle standalone Windows app-image with JRE if jpackage is available
if (Get-Command jpackage -ErrorAction SilentlyContinue) {
    Write-Host "==> Bundling standalone backend with jpackage..." -ForegroundColor Cyan
    $jpkgInput = Join-Path $dist "_jpackage_input"
    if (Test-Path $jpkgInput) { Remove-Item -Recurse -Force $jpkgInput }
    New-Item -ItemType Directory -Path $jpkgInput -Force | Out-Null
    Copy-Item $jar.FullName -Destination $jpkgInput

    $outDir = Join-Path $dist "netra-backend"
    if (Test-Path $outDir) { Remove-Item -Recurse -Force $outDir }
    jpackage --type app-image `
        --name "NETRA-Backend" `
        --input $jpkgInput `
        --main-jar $jar.Name `
        --dest $dist `
        --java-options "-Dsun.java2d.d3d=false -Dsun.java2d.noddraw=true"
    Remove-Item -Recurse -Force $jpkgInput
} else {
    Write-Host "==> jpackage not found; copying runnable JAR to dist\" -ForegroundColor Yellow
    Copy-Item $jar.FullName -Destination $dist -Force
}

# Build Flutter Windows client if the windows runner exists
$flutterDir = Join-Path $root "netra_flutter"
if ((Test-Path (Join-Path $flutterDir "windows")) -and (Get-Command flutter -ErrorAction SilentlyContinue)) {
    Write-Host "==> Building Flutter Windows release client..." -ForegroundColor Cyan
    Push-Location $flutterDir
    flutter build windows --release
    Pop-Location
} else {
    Write-Host "==> Skipping Flutter Windows build (runner or flutter CLI missing)." -ForegroundColor Yellow
}

Pop-Location
Write-Host "==> Packaging complete. Output in: $dist" -ForegroundColor Green
