param(
    [ValidateSet("x64", "arm64")]
    [string]$Arch = "x64",
    [string]$ProjectDir = (Resolve-Path "$PSScriptRoot\..\..").Path,
    [string]$IdentityName = "dev.kairo.DesktopApp",
    [string]$Publisher = "CN=Kairo",
    [string]$DisplayName = "Kairo Desktop",
    [string]$Version = "0.1.0.0",
    [string]$CertPfx = "",
    [string]$CertPassword = ""
)

$ErrorActionPreference = "Stop"

function Find-SdkTool {
    param([string]$ToolName)
    $cmd = Get-Command $ToolName -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }

    $kitsRoots = @(
        "C:\Program Files (x86)\Windows Kits\10\bin",
        "C:\Program Files\Windows Kits\10\bin"
    )
    foreach ($root in $kitsRoots) {
        if (Test-Path $root) {
            $found = Get-ChildItem -Path $root -Filter $ToolName -Recurse -ErrorAction SilentlyContinue | Select-Object -First 1
            if ($found) { return $found.FullName }
        }
    }
    return $ToolName
}

$makeAppxExe = Find-SdkTool "MakeAppx.exe"
$signToolExe = Find-SdkTool "signtool.exe"

$cmakeArch = if ($Arch -eq "arm64") { "ARM64" } else { "x64" }
$cppDir = Join-Path $ProjectDir "libraries\kairo-renderer-windows\src\main\cpp"
$cmakeBuildDir = Join-Path $ProjectDir "libraries\kairo-renderer-windows\build\cmake\$Arch"
$stagingDir = Join-Path $ProjectDir "build\msix\$Arch\staging"
$outputMsix = Join-Path $ProjectDir "build\msix\$Arch\KairoDesktop-$Arch.msix"

New-Item -ItemType Directory -Force -Path $cmakeBuildDir | Out-Null
New-Item -ItemType Directory -Force -Path $stagingDir | Out-Null

Write-Host "[KairoMSIX] Configuring native engine ($cmakeArch)..."
cmake -S $cppDir -B $cmakeBuildDir -A $cmakeArch
cmake --build $cmakeBuildDir --config Release

$nativeOutDir = Join-Path $stagingDir "native\$Arch"
New-Item -ItemType Directory -Force -Path $nativeOutDir | Out-Null
$dllPath = Get-ChildItem -Path $cmakeBuildDir -Filter "kairo_render_win.dll" -Recurse | Select-Object -First 1
if (-not $dllPath) {
    throw "Missing kairo_render_win.dll after CMake build"
}
Copy-Item $dllPath.FullName (Join-Path $nativeOutDir "kairo_render_win.dll") -Force

Write-Host "[KairoMSIX] Creating minimal JDK 17 runtime with jlink..."
$runtimeDir = Join-Path $stagingDir "runtime"
if (Test-Path $runtimeDir) {
    Remove-Item $runtimeDir -Recurse -Force
}
jlink --add-modules java.base,java.logging,java.xml,java.desktop `
    --strip-debug --no-header-files --no-man-pages --compress=2 `
    --output $runtimeDir

$template = Get-Content (Join-Path $PSScriptRoot "AppxManifest.xml.template") -Raw
$manifest = $template `
    -replace "\{\{IDENTITY_NAME\}\}", $IdentityName `
    -replace "\{\{PUBLISHER\}\}", $Publisher `
    -replace "\{\{PUBLISHER_DISPLAY_NAME\}\}", "Kairo" `
    -replace "\{\{VERSION\}\}", $Version `
    -replace "\{\{ARCH\}\}", $Arch `
    -replace "\{\{DISPLAY_NAME\}\}", $DisplayName `
    -replace "\{\{DESCRIPTION\}\}", "Declarative Kairo Desktop Application"
Set-Content -Path (Join-Path $stagingDir "AppxManifest.xml") -Value $manifest -Encoding UTF8

$binDir = Join-Path $stagingDir "bin"
New-Item -ItemType Directory -Force -Path $binDir | Out-Null
@"
@echo off
set APP_ROOT=%~dp0..
"%APP_ROOT%\runtime\bin\java.exe" -Dkairo.windows.nativeLib="%APP_ROOT%\native\$Arch\kairo_render_win.dll" -cp "%APP_ROOT%\app\libs\*" dev.kairo.platform.windows.KairoWindowsApplication --dir "%APP_ROOT%\app" --no-watch
"@ | Set-Content -Path (Join-Path $binDir "KairoLauncher.cmd") -Encoding ASCII

Write-Host "[KairoMSIX] Packaging MSIX via $makeAppxExe..."
New-Item -ItemType Directory -Force -Path (Split-Path $outputMsix -Parent) | Out-Null
& $makeAppxExe pack /o /d $stagingDir /p $outputMsix

if ($CertPfx -and (Test-Path $CertPfx)) {
    Write-Host "[KairoMSIX] Signing package with $signToolExe..."
    if ($CertPassword) {
        & $signToolExe sign /fd SHA256 /f $CertPfx /p $CertPassword $outputMsix
    } else {
        & $signToolExe sign /fd SHA256 /f $CertPfx $outputMsix
    }
}

Write-Host "[KairoMSIX] Package ready: $outputMsix"
