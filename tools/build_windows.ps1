#requires -Version 5.1
<#
.SYNOPSIS
Build and verify a portable Amt-X Windows x64 executable.
.EXAMPLE
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-21'
$env:ANDROID_HOME = 'C:\Android\Sdk'
.\tools\build_windows.ps1 -PythonExe 'C:\Python313\python.exe'
.NOTES
Requires JDK 21 x64, Python 3.9+, Rust x86_64-pc-windows-msvc,
Visual Studio C++ build tools with a Windows SDK, Git and Android SDK 36.
End users need no Java or installer. No tools or drivers are installed.
#>
[CmdletBinding()]
param(
    [string] $PythonExe = 'python'
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

function Require-Application([string] $Name) {
    $command = Get-Command -Name $Name -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($null -eq $command) { throw "Required executable not found: $Name" }
    return $command.Source
}

function Invoke-Checked([string] $Executable, [string[]] $Arguments) {
    Write-Host ("Running: {0} {1}" -f $Executable, ($Arguments -join ' '))
    & $Executable @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$Executable failed with exit code $LASTEXITCODE" }
}

function Assert-FileSignature([string] $Path, [byte[]] $Signature) {
    $file = Get-Item -LiteralPath $Path
    if ($file.Length -lt $Signature.Length) { throw "Missing or empty artifact: $Path" }
    $stream = [System.IO.File]::OpenRead($file.FullName)
    try {
        foreach ($expected in $Signature) {
            if ($stream.ReadByte() -ne $expected) { throw "Unexpected artifact signature: $Path" }
        }
    } finally { $stream.Dispose() }
}

if ([Environment]::OSVersion.Platform -ne [PlatformID]::Win32NT) {
    throw 'Run this script on Windows; the portable Windows EXE must be built on Windows.'
}
if ([IntPtr]::Size -ne 8) { throw 'Use 64-bit PowerShell with the Windows x64 toolchain.' }
if ([string]::IsNullOrWhiteSpace($env:JAVA_HOME)) { throw 'Set JAVA_HOME to an x64 JDK 21 installation.' }
$javaDirectory = $env:JAVA_HOME.Trim('"')
$releaseFile = Join-Path $javaDirectory 'release'
if (!(Test-Path -LiteralPath $releaseFile -PathType Leaf)) { throw 'JAVA_HOME has no JDK release file.' }
$javaRelease = Get-Content -LiteralPath $releaseFile -Raw
if ($javaRelease -notmatch '(?m)^JAVA_VERSION="21(?:[.+\-"]|$)' -or $javaRelease -notmatch '(?m)^OS_ARCH="(?:amd64|x86_64)"') {
    throw 'JAVA_HOME must select JDK 21 for Windows x64.'
}
foreach ($tool in @('java.exe', 'javac.exe', 'jlink.exe', 'jpackage.exe')) {
    if (!(Test-Path -LiteralPath (Join-Path $javaDirectory "bin\$tool") -PathType Leaf)) {
        throw "JAVA_HOME is missing bin\$tool"
    }
}

$python = Require-Application $PythonExe
$cargo = Require-Application 'cargo.exe'
$rustc = Require-Application 'rustc.exe'
$null = Require-Application 'git.exe'
# Rust discovers MSVC through Visual Studio even outside a Developer PowerShell.
$vswhere = Join-Path ${env:ProgramFiles(x86)} 'Microsoft Visual Studio\Installer\vswhere.exe'
if (Test-Path -LiteralPath $vswhere -PathType Leaf) {
    $visualStudio = & $vswhere -latest -products '*' -requires Microsoft.VisualStudio.Component.VC.Tools.x86.x64 -property installationPath
    if ($LASTEXITCODE -ne 0 -or [string]::IsNullOrWhiteSpace(($visualStudio -join ''))) {
        throw 'Install Visual Studio C++ build tools (x64/x86) and a Windows SDK.'
    }
} elseif ($null -eq (Get-Command cl.exe -CommandType Application -ErrorAction SilentlyContinue)) {
    throw 'MSVC tools not found. Install Visual Studio C++ build tools and a Windows SDK, or use its Developer PowerShell.'
}
Invoke-Checked $python @('-c', "import struct,sys; assert sys.version_info >= (3,9), 'Python 3.9+ required'; assert struct.calcsize('P') == 8, 'Use x64 Python'; print(sys.version)")
$rustInformation = & $rustc -vV
if ($LASTEXITCODE -ne 0 -or ($rustInformation -join "`n") -notmatch '(?m)^host: x86_64-pc-windows-msvc\s*$') {
    throw 'Select the x86_64-pc-windows-msvc Rust toolchain; Gradle builds the active Rust host target.'
}
$sdkDirectory = $env:ANDROID_HOME
if ([string]::IsNullOrWhiteSpace($sdkDirectory)) { $sdkDirectory = $env:ANDROID_SDK_ROOT }
if ([string]::IsNullOrWhiteSpace($sdkDirectory) -or !(Test-Path -LiteralPath (Join-Path $sdkDirectory 'platforms\android-36\android.jar') -PathType Leaf)) {
    throw 'Set ANDROID_HOME or ANDROID_SDK_ROOT to an SDK with platform android-36 (required for project configuration).'
}

$projectDirectory = Split-Path -Parent $PSScriptRoot
$runId = [DateTime]::UtcNow.ToString('yyyyMMdd-HHmmss-fff') + '-' + [Guid]::NewGuid().ToString('N').Substring(0, 8)
$reportDirectory = Join-Path $projectDirectory "build\windows-validation\$runId"
$null = New-Item -ItemType Directory -Path $reportDirectory
$transcribing = $false
Push-Location $projectDirectory
try {
    Start-Transcript -Path (Join-Path $reportDirectory 'build.log') | Out-Null
    $transcribing = $true
    Write-Host 'Building Windows x64 with native WinUSB and COM fallback; no driver changes are performed.'
    $started = [DateTime]::UtcNow
    Invoke-Checked $python @('-B', 'tools/windows-portable/test_package.py')
    Invoke-Checked $python @('-B', 'tools/testing/fastboot-tcp-audit/test_differential.py')
    Invoke-Checked $cargo @('test', '--locked', '--target', 'x86_64-pc-windows-msvc', '--manifest-path', 'rust/Cargo.toml', '--features', 'amtx-native/penumbra-winusb,amtx-native/penumbra-android')
    # Tests remain diagnostic; only the release app image enters the portable EXE.
    Invoke-Checked (Join-Path $projectDirectory 'gradlew.bat') @(
        '--no-daemon', '--rerun-tasks', "-PpythonExe=$python",
        ':composeApp:desktopTest', ':composeApp:createReleaseDistributable'
    )
    $nativeDirectory = Join-Path $projectDirectory 'composeApp\build\generated\rustDesktop'
    Assert-FileSignature (Join-Path $nativeDirectory 'native\amtx_native.dll') ([byte[]](0x4d, 0x5a))
    $notice = Get-Content -LiteralPath (Join-Path $nativeDirectory 'THIRD_PARTY_RUST.txt') -Raw
    if ($notice -notmatch 'Backend enabled: nusb native WinUSB with native Windows COM fallback; libusb is disabled\.' -or $notice -notmatch 'Compatibility: upstream localslakeyring and exploits enabled' -or $notice -notmatch '(?m)^nusb [0-9]' -or $notice -notmatch '(?m)^serialport [0-9]' -or $notice -match '(?m)^rusb [0-9]|^libusb1-sys [0-9]') {
        throw 'Packaged native notices do not match the intended Windows WinUSB/native COM backends.'
    }
    $appImage = Join-Path $projectDirectory 'composeApp\build\compose\binaries\main-release\app\Amt-X'
    # Bundle only the open source Windows command tools and their complete notices.
    # Pin the archive and verify official repository metadata checksum before extraction.
    $toolsVersion = '37.0.3'
    $toolsUrl = "https://dl.google.com/android/repository/platform-tools_r$toolsVersion-win.zip"
    $toolsArchive = Join-Path $reportDirectory 'platform-tools.zip'
    Invoke-WebRequest -Uri $toolsUrl -OutFile $toolsArchive
    if ((Get-Item -LiteralPath $toolsArchive).Length -ne 8188601 -or (Get-FileHash -LiteralPath $toolsArchive -Algorithm SHA1).Hash.ToLowerInvariant() -ne '7fea85bc18d0480bc81d3603952d666f49496e5a') {
        throw 'Platform Tools archive does not match the pinned official download.'
    }
    $toolsExtraction = Join-Path $reportDirectory 'platform-tools-extracted'
    Expand-Archive -LiteralPath $toolsArchive -DestinationPath $toolsExtraction
    $toolsSource = Join-Path $toolsExtraction 'platform-tools'
    $toolsDestination = Join-Path $appImage 'platform-tools'
    $null = New-Item -ItemType Directory -Path $toolsDestination -Force
    foreach ($name in @('adb.exe', 'fastboot.exe', 'AdbWinApi.dll', 'AdbWinUsbApi.dll', 'NOTICE.txt', 'source.properties')) {
        $source = Join-Path $toolsSource $name
        if (!(Test-Path -LiteralPath $source -PathType Leaf) -or (Get-Item -LiteralPath $source).Length -eq 0) { throw "Platform Tools archive is missing $name" }
        Copy-Item -LiteralPath $source -Destination (Join-Path $toolsDestination $name)
    }
    if ((Get-Content -LiteralPath (Join-Path $toolsDestination 'source.properties') -Raw) -notmatch 'Pkg.Revision\s*=\s*37\.0\.3') { throw 'Unexpected Platform Tools version.' }
    "Official Android Platform Tools $toolsVersion`nSource: $toolsUrl`nArchive SHA1: 7fea85bc18d0480bc81d3603952d666f49496e5a`nOnly adb, fastboot, required DLLs and complete notices are included. See NOTICE.txt for component licenses." | Set-Content -LiteralPath (Join-Path $toolsDestination 'PROVENANCE.txt') -Encoding UTF8
    # Exercise the exact bundled binary against a bounded loopback peer, never USB.
    Invoke-Checked $python @('-B', 'tools/testing/fastboot-tcp-audit/differential.py', '--fastboot', (Join-Path $toolsDestination 'fastboot.exe'), '--report-dir', (Join-Path $reportDirectory 'fastboot-tcp'))
    # Build downloads are temporary; only the selected components enter the EXE/report.
    Remove-Item -LiteralPath $toolsArchive
    Remove-Item -LiteralPath $toolsExtraction -Recurse
    $smokeDirectory = Join-Path $reportDirectory 'jni-smoke'
    $null = New-Item -ItemType Directory -Path $smokeDirectory
    $appJars = Join-Path $appImage 'app\*'
    Invoke-Checked (Join-Path $javaDirectory 'bin\javac.exe') @('-cp', $appJars, '-d', $smokeDirectory, 'tools/ReleaseNativeSmoke.java')
    Invoke-Checked (Join-Path $javaDirectory 'bin\java.exe') @('-Xcheck:jni', '-cp', "$smokeDirectory;$appJars", 'ReleaseNativeSmoke', $appImage)
    $portable = Join-Path $projectDirectory 'composeApp\build\compose\binaries\portable\Amt-X-0.1.0-portable.exe'
    Invoke-Checked $python @('tools/windows-portable/package.py', '--app-image', $appImage, '--output', $portable, '--work-dir', (Join-Path $projectDirectory 'build\windows-portable'))
    Assert-FileSignature $portable ([byte[]](0x4d, 0x5a))
    $package = Get-Item -LiteralPath $portable
    if ($package.LastWriteTimeUtc -lt $started.AddSeconds(-2)) { throw "Portable EXE predates this build: $portable" }
    $artifacts = @([PSCustomObject]@{
        path = $portable
        bytes = $package.Length
        sha256 = (Get-FileHash -LiteralPath $portable -Algorithm SHA256).Hash.ToLowerInvariant()
    })
    $manifest = [PSCustomObject]@{
        target = 'x86_64-pc-windows-msvc'
        backend = 'nusb WinUSB with native Windows COM fallback'
        completedUtc = [DateTime]::UtcNow.ToString('o')
        artifacts = $artifacts
        validation = 'Rust tests, desktop JVM/JNI tests, bundled Fastboot loopback differential, shrunk release JNI smoke and portable EXE packaging completed. Portable launch/cache checks and USB hardware validation remain separate.'
    }
    $manifest | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath (Join-Path $reportDirectory 'artifacts.json') -Encoding UTF8
    $artifacts | Format-Table -AutoSize | Out-Host
    Write-Host "Build report: $reportDirectory"
} finally {
    if ($transcribing) { Stop-Transcript | Out-Null }
    Pop-Location
}
