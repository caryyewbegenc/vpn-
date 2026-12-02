$ErrorActionPreference = "Stop"

$RootDir = Split-Path -Parent $PSScriptRoot
$GoCoreDir = Join-Path $RootDir "go-core"
$OutputDir = Join-Path $RootDir "app\libs"
$OutputAar = Join-Path $OutputDir "vpncore.aar"

if (-not (Get-Command go -ErrorAction SilentlyContinue)) {
    Write-Error "Go is not installed or not in PATH. Install Go 1.22+ first."
}

if (-not (Get-Command gomobile -ErrorAction SilentlyContinue)) {
    Write-Host "Installing gomobile..." -ForegroundColor Cyan
    go install golang.org/x/mobile/cmd/gomobile@latest
    gomobile init
}

New-Item -ItemType Directory -Force -Path $OutputDir | Out-Null

Push-Location $GoCoreDir
try {
    Write-Host "Ensuring gomobile bind dependency..." -ForegroundColor Cyan
    go get golang.org/x/mobile/bind@latest
    Write-Host "Building vpncore.aar for Android (arm64, arm, x86_64)..." -ForegroundColor Cyan
    gomobile bind -v -target=android -androidapi 24 -o $OutputAar .
    Write-Host "Successfully built: $OutputAar" -ForegroundColor Green
}
finally {
    Pop-Location
}
