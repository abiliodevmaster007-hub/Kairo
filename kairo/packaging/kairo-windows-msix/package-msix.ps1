param(
    [ValidateSet("x64", "arm64")]
    [string]$Arch = "x64",
    [string]$ProjectDir = (Resolve-Path "$PSScriptRoot\..\..").Path,
    [string]$AppResDir = "",
    [string]$IdentityName = "dev.kairo.LoginApp",
    [string]$Publisher = "CN=Kairo",
    [string]$DisplayName = "Kairo Login",
    [string]$Version = "0.1.0.0",
    [string]$OutputName = "",
    [string]$CertPfx = "",
    [string]$CertPassword = "",
    [switch]$SelfSignedTestCert,
    [switch]$SkipGradleDist
)

$ErrorActionPreference = "Stop"
$ProjectDir = (Resolve-Path $ProjectDir).Path
$msixModuleDir = $PSScriptRoot

function Find-SdkTool {
    param([string]$ToolName)
    $cmd = Get-Command $ToolName -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }

    $hostArchFolder = if ($env:PROCESSOR_ARCHITECTURE -eq "ARM64") { "arm64" } else { "x64" }
    $kitsRoots = @(
        "C:\Program Files (x86)\Windows Kits\10\bin",
        "C:\Program Files\Windows Kits\10\bin"
    )
    $candidates = @()
    foreach ($root in $kitsRoots) {
        if (Test-Path $root) {
            $candidates += Get-ChildItem -Path $root -Filter $ToolName -Recurse -ErrorAction SilentlyContinue
        }
    }
    if ($candidates.Count -gt 0) {
        $preferred = $candidates | Where-Object { $_.FullName -like "*\$hostArchFolder\*" } | Sort-Object FullName -Descending | Select-Object -First 1
        if ($preferred) { return $preferred.FullName }
        $x86Fallback = $candidates | Where-Object { $_.FullName -like "*\x86\*" } | Sort-Object FullName -Descending | Select-Object -First 1
        if ($x86Fallback) { return $x86Fallback.FullName }
        return ($candidates | Sort-Object FullName -Descending | Select-Object -First 1).FullName
    }
    return $ToolName
}

function Write-KairoLogoAssets {
    param([string]$AssetsDir)
    New-Item -ItemType Directory -Force -Path $AssetsDir | Out-Null

    if (-not ("KairoPngWriter" -as [type])) {
        Add-Type -TypeDefinition @"
using System;
using System.IO;
using System.IO.Compression;

public static class KairoPngWriter {
    public static void WriteBadgePng(string path, int width, int height) {
        int stride = 1 + width * 4;
        byte[] raw = new byte[stride * height];
        double cx = width / 2.0;
        double cy = height / 2.0;
        double size = Math.Min(width, height) * 0.62;
        double half = size / 2.0;
        double inner = size * 0.24;

        for (int y = 0; y < height; y++) {
            int rowStart = y * stride;
            raw[rowStart] = 0; // None filter
            for (int x = 0; x < width; x++) {
                int p = rowStart + 1 + x * 4;
                double dx = Math.Abs((x + 0.5) - cx);
                double dy = Math.Abs((y + 0.5) - cy);
                bool inOuter = dx <= half && dy <= half;
                bool inInner = dx <= inner && dy <= inner;
                if (inInner) {
                    // #818CF8
                    raw[p] = 0x81; raw[p + 1] = 0x8C; raw[p + 2] = 0xF8; raw[p + 3] = 0xFF;
                } else if (inOuter) {
                    // #4F46E5
                    raw[p] = 0x4F; raw[p + 1] = 0x46; raw[p + 2] = 0xE5; raw[p + 3] = 0xFF;
                } else {
                    // #09090B
                    raw[p] = 0x09; raw[p + 1] = 0x09; raw[p + 2] = 0x0B; raw[p + 3] = 0xFF;
                }
            }
        }

        byte[] idatPayload;
        using (var ms = new MemoryStream()) {
            ms.WriteByte(0x78);
            ms.WriteByte(0x9C);
            using (var ds = new DeflateStream(ms, CompressionLevel.Optimal, true)) {
                ds.Write(raw, 0, raw.Length);
            }
            uint adler = Adler32(raw);
            WriteUInt32BE(ms, adler);
            idatPayload = ms.ToArray();
        }

        using (var fs = File.Create(path)) {
            byte[] sig = new byte[] { 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A };
            fs.Write(sig, 0, sig.Length);

            using (var ihdr = new MemoryStream()) {
                WriteUInt32BE(ihdr, (uint)width);
                WriteUInt32BE(ihdr, (uint)height);
                ihdr.WriteByte(8); // bit depth
                ihdr.WriteByte(6); // RGBA
                ihdr.WriteByte(0); // compression
                ihdr.WriteByte(0); // filter
                ihdr.WriteByte(0); // interlace
                WriteChunk(fs, "IHDR", ihdr.ToArray());
            }

            WriteChunk(fs, "IDAT", idatPayload);
            WriteChunk(fs, "IEND", Array.Empty<byte>());
        }
    }

    private static void WriteChunk(Stream output, string type, byte[] data) {
        byte[] typeBytes = System.Text.Encoding.ASCII.GetBytes(type);
        WriteUInt32BE(output, (uint)data.Length);
        output.Write(typeBytes, 0, typeBytes.Length);
        if (data.Length > 0) {
            output.Write(data, 0, data.Length);
        }
        uint crc = Crc32(typeBytes, data);
        WriteUInt32BE(output, crc);
    }

    private static uint Crc32(byte[] a, byte[] b) {
        uint crc = 0xFFFFFFFFu;
        crc = UpdateCrc(crc, a);
        crc = UpdateCrc(crc, b);
        return crc ^ 0xFFFFFFFFu;
    }

    private static uint UpdateCrc(uint crc, byte[] bytes) {
        for (int i = 0; i < bytes.Length; i++) {
            crc ^= bytes[i];
            for (int k = 0; k < 8; k++) {
                crc = (crc & 1u) != 0 ? (crc >> 1) ^ 0xEDB88320u : (crc >> 1);
            }
        }
        return crc;
    }

    private static uint Adler32(byte[] data) {
        const uint mod = 65521u;
        uint s1 = 1u;
        uint s2 = 0u;
        for (int i = 0; i < data.Length; i++) {
            s1 = (s1 + data[i]) % mod;
            s2 = (s2 + s1) % mod;
        }
        return (s2 << 16) | s1;
    }

    private static void WriteUInt32BE(Stream s, uint val) {
        s.WriteByte((byte)((val >> 24) & 0xFF));
        s.WriteByte((byte)((val >> 16) & 0xFF));
        s.WriteByte((byte)((val >> 8) & 0xFF));
        s.WriteByte((byte)(val & 0xFF));
    }
}
"@
    }

    [KairoPngWriter]::WriteBadgePng((Join-Path $AssetsDir "StoreLogo.png"), 50, 50)
    [KairoPngWriter]::WriteBadgePng((Join-Path $AssetsDir "Square44x44Logo.png"), 44, 44)
    [KairoPngWriter]::WriteBadgePng((Join-Path $AssetsDir "Square150x150Logo.png"), 150, 150)
    [KairoPngWriter]::WriteBadgePng((Join-Path $AssetsDir "Wide310x150Logo.png"), 310, 150)
}

$makeAppxExe = Find-SdkTool "MakeAppx.exe"
$signToolExe = Find-SdkTool "signtool.exe"

$cmakeArch = if ($Arch -eq "arm64") { "ARM64" } else { "x64" }
$cppDir = Join-Path $ProjectDir "libraries\kairo-renderer-windows\src\main\cpp"
$cmakeBuildDir = Join-Path $ProjectDir "libraries\kairo-renderer-windows\build\cmake\$Arch"
$msixOutDir = Join-Path $ProjectDir "build\msix\$Arch"
$stagingDir = Join-Path $msixOutDir "staging"
$resolvedOutputName = if ($OutputName) { $OutputName } else { "KairoLogin-$Arch.msix" }
$outputMsix = Join-Path $msixOutDir $resolvedOutputName

New-Item -ItemType Directory -Force -Path $cmakeBuildDir | Out-Null
New-Item -ItemType Directory -Force -Path $msixOutDir | Out-Null
if (Test-Path $stagingDir) {
    Remove-Item $stagingDir -Recurse -Force
}
New-Item -ItemType Directory -Force -Path $stagingDir | Out-Null

Write-Host "[KairoMSIX] Configuring native Direct2D engine ($cmakeArch)..."
cmake -S $cppDir -B $cmakeBuildDir -A $cmakeArch
if ($LASTEXITCODE -ne 0) { throw "CMake configure failed ($LASTEXITCODE)" }
cmake --build $cmakeBuildDir --config Release
if ($LASTEXITCODE -ne 0) { throw "CMake Release build failed ($LASTEXITCODE)" }

$nativeOutDir = Join-Path $stagingDir "native\$Arch"
New-Item -ItemType Directory -Force -Path $nativeOutDir | Out-Null
$dllPath = Get-ChildItem -Path $cmakeBuildDir -Filter "kairo_render_win.dll" -Recurse | Select-Object -First 1
if (-not $dllPath) {
    throw "Missing kairo_render_win.dll after CMake build"
}
Copy-Item $dllPath.FullName (Join-Path $nativeOutDir "kairo_render_win.dll") -Force

if (-not $SkipGradleDist) {
    Write-Host "[KairoMSIX] Building runtime & login app JARs via Gradle installDist..."
    Push-Location $ProjectDir
    try {
        $gradleCmd = if (Test-Path (Join-Path $ProjectDir "gradlew.bat")) { ".\gradlew.bat" } else { "gradle" }
        & $gradleCmd :tools:kairo-cli:installDist --no-daemon
        if ($LASTEXITCODE -ne 0) { throw "Gradle installDist failed ($LASTEXITCODE)" }
    } finally {
        Pop-Location
    }
}

$distLibDir = Join-Path $ProjectDir "tools\kairo-cli\build\install\kairo\lib"
if (-not (Test-Path $distLibDir)) {
    throw "Missing distribution JAR directory: $distLibDir"
}
$appLibsDir = Join-Path $stagingDir "app\libs"
New-Item -ItemType Directory -Force -Path $appLibsDir | Out-Null
Copy-Item (Join-Path $distLibDir "*.jar") $appLibsDir -Force
$copiedJars = Get-ChildItem -Path $appLibsDir -Filter "*.jar"
if ($copiedJars.Count -eq 0) {
    throw "No JARs copied into $appLibsDir"
}
Write-Host "[KairoMSIX] Staged $($copiedJars.Count) runtime & app JARs into app\libs"

if (-not $AppResDir) {
    $defaultKairoRes = Join-Path $ProjectDir "examples\enterprise-dashboard\src\main\res\kairo"
    if (Test-Path $defaultKairoRes) {
        $AppResDir = $defaultKairoRes
    } else {
        $AppResDir = Join-Path $ProjectDir "src\main\res\kairo"
    }
}
if (-not (Test-Path $AppResDir)) {
    throw "Missing declarative app resource directory: $AppResDir"
}
$appKairoDir = Join-Path $stagingDir "app\kairo"
New-Item -ItemType Directory -Force -Path $appKairoDir | Out-Null
Copy-Item (Join-Path $AppResDir "*") $appKairoDir -Recurse -Force
if (-not (Test-Path (Join-Path $appKairoDir "routes.xml"))) {
    throw "Missing routes.xml inside staged app\kairo directory ($appKairoDir)"
}
Write-Host "[KairoMSIX] Staged declarative UI resources from $AppResDir"

Write-Host "[KairoMSIX] Generating MSIX visual logo assets..."
Write-KairoLogoAssets -AssetsDir (Join-Path $stagingDir "Assets")

Write-Host "[KairoMSIX] Creating minimal JDK 17 runtime with jlink..."
$runtimeDir = Join-Path $stagingDir "runtime"
jlink --add-modules java.base,java.logging,java.xml,java.desktop `
    --strip-debug --no-header-files --no-man-pages --compress=2 `
    --output $runtimeDir
if ($LASTEXITCODE -ne 0) { throw "jlink failed ($LASTEXITCODE)" }

$template = Get-Content (Join-Path $msixModuleDir "AppxManifest.xml.template") -Raw
$manifest = $template `
    -replace "\{\{IDENTITY_NAME\}\}", $IdentityName `
    -replace "\{\{PUBLISHER\}\}", $Publisher `
    -replace "\{\{PUBLISHER_DISPLAY_NAME\}\}", "Kairo" `
    -replace "\{\{VERSION\}\}", $Version `
    -replace "\{\{ARCH\}\}", $Arch `
    -replace "\{\{DISPLAY_NAME\}\}", $DisplayName `
    -replace "\{\{DESCRIPTION\}\}", "Kairo Login Desktop Application"
Set-Content -Path (Join-Path $stagingDir "AppxManifest.xml") -Value $manifest -Encoding UTF8

$binDir = Join-Path $stagingDir "bin"
New-Item -ItemType Directory -Force -Path $binDir | Out-Null
$launcherExe = Get-ChildItem -Path $cmakeBuildDir -Filter "KairoLauncher.exe" -Recurse | Select-Object -First 1
if (-not $launcherExe) {
    throw "Missing KairoLauncher.exe after CMake build"
}
Copy-Item $launcherExe.FullName (Join-Path $binDir "KairoLauncher.exe") -Force
Copy-Item $launcherExe.FullName (Join-Path $stagingDir "KairoLogin.exe") -Force

$debugCmdContent = @"
@echo off
set APP_ROOT=%~dp0..
"%APP_ROOT%\runtime\bin\java.exe" -Dkairo.windows.nativeLib="%APP_ROOT%\native\$Arch\kairo_render_win.dll" -cp "%APP_ROOT%\app\libs\*" dev.kairo.platform.windows.KairoWindowsApplication --dir "%APP_ROOT%\app" --title "$DisplayName" --app-id kairo-login --no-watch
"@
Set-Content -Path (Join-Path $binDir "KairoLogin-Debug.cmd") -Value $debugCmdContent -Encoding ASCII

Write-Host "[KairoMSIX] Packaging MSIX via $makeAppxExe..."
& $makeAppxExe pack /o /d $stagingDir /p $outputMsix
if ($LASTEXITCODE -ne 0) { throw "MakeAppx pack failed ($LASTEXITCODE)" }

$generatedTempPfx = $null
if ($SelfSignedTestCert -and (-not $CertPfx)) {
    Write-Host "[KairoMSIX] Generating self-signed test certificate for $Publisher..."
    if (-not $CertPassword) {
        $CertPassword = "kairo-test-cert"
    }
    $cert = New-SelfSignedCertificate `
        -Type Custom `
        -Subject $Publisher `
        -KeyUsage DigitalSignature `
        -FriendlyName "$DisplayName Test Installer" `
        -CertStoreLocation "Cert:\CurrentUser\My" `
        -TextExtension @("2.5.29.37={text}1.3.6.1.5.5.7.3.3", "2.5.29.19={text}")
    $cerOut = Join-Path $msixOutDir "KairoTestCert.cer"
    $pfxOut = Join-Path $msixOutDir "kairo-test.pfx"
    Export-Certificate -Cert $cert -FilePath $cerOut | Out-Null
    $secPass = ConvertTo-SecureString -String $CertPassword -Force -AsPlainText
    Export-PfxCertificate -Cert $cert -FilePath $pfxOut -Password $secPass | Out-Null
    $CertPfx = $pfxOut
    $generatedTempPfx = $pfxOut

    $installHelper = @"
`$ErrorActionPreference = "Stop"
`$here = Split-Path -Parent `$MyInvocation.MyCommand.Path
`$cer = Join-Path `$here "KairoTestCert.cer"
`$msix = Join-Path `$here "$resolvedOutputName"
if (-not (Test-Path `$msix)) { throw "MSIX package not found: `$msix" }
if (Test-Path `$cer) {
    Write-Host "Installing Kairo test certificate (TrustedPeople)..."
    try {
        Import-Certificate -FilePath `$cer -CertStoreLocation "Cert:\LocalMachine\TrustedPeople" | Out-Null
    } catch {
        Write-Warning "LocalMachine\TrustedPeople requires Administrator privileges; trying CurrentUser\TrustedPeople..."
        Import-Certificate -FilePath `$cer -CertStoreLocation "Cert:\CurrentUser\TrustedPeople" | Out-Null
    }
}
Write-Host "Installing `$msix..."
Add-AppxPackage -Path `$msix -ForceUpdateFromAnyVersion
Write-Host "Installed! Launch '$DisplayName' from the Windows Start Menu."
"@
    Set-Content -Path (Join-Path $msixOutDir "Install-KairoLogin-Test.ps1") -Value $installHelper -Encoding UTF8
}

if ($CertPfx -and (Test-Path $CertPfx)) {
    Write-Host "[KairoMSIX] Signing package with $signToolExe..."
    if ($CertPassword) {
        & $signToolExe sign /fd SHA256 /f $CertPfx /p $CertPassword $outputMsix
    } else {
        & $signToolExe sign /fd SHA256 /f $CertPfx $outputMsix
    }
    if ($LASTEXITCODE -ne 0) { throw "signtool sign failed ($LASTEXITCODE)" }
    if ($generatedTempPfx -and (Test-Path $generatedTempPfx)) {
        Remove-Item $generatedTempPfx -Force
    }
}

Write-Host "[KairoMSIX] Package ready: $outputMsix"
