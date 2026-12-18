#requires -Version 5.1
<#
.SYNOPSIS
Verify the final no-install EXE, its extracted cache, and bundled app startup.
.NOTES
Requires its build-only companion JSON manifest. The distributed EXE does not.
Tests never remove an existing cache. All child processes started here are stopped.
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)][string] $Executable,
    [Parameter(Mandatory = $true)][string] $ReportDirectory
)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
if ([Environment]::OSVersion.Platform -ne [PlatformID]::Win32NT) { throw 'Run portable verification on Windows.' }
$exe = (Resolve-Path -LiteralPath $Executable).Path
$manifestPath = [IO.Path]::ChangeExtension($exe, '.json')
$manifest = Get-Content -LiteralPath $manifestPath -Raw | ConvertFrom-Json
if ($manifest.payload_id -notmatch '^[a-f0-9]{64}$' -or $manifest.cache_relative -ne ('Amt-X-portable/' + $manifest.payload_id.Substring(0, 24))) {
    throw 'Unexpected portable cache identity.'
}
$cache = Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) $manifest.cache_relative
$cacheExisted = Test-Path -LiteralPath $cache
$null = New-Item -ItemType Directory -Path $ReportDirectory -Force
$report = (Resolve-Path -LiteralPath $ReportDirectory).Path
$processes = [Collections.Generic.List[Diagnostics.Process]]::new()
$checks = [Collections.Generic.List[string]]::new()

function Start-Verification([string] $Path) {
    $process = Start-Process -FilePath $Path -ArgumentList '--amtx-portable-verify-only' -PassThru
    $processes.Add($process)
    return $process
}
function Complete-Verification([Diagnostics.Process] $Process, [bool] $ExpectedSuccess = $true) {
    if (!$Process.WaitForExit(60000)) { throw 'Portable extraction/verification timed out after 60 seconds.' }
    $Process.Refresh()
    if ($ExpectedSuccess -and $Process.ExitCode -ne 0) { throw "Portable verification failed: $($Process.ExitCode)" }
    if (!$ExpectedSuccess -and $Process.ExitCode -eq 0) { throw 'Modified portable cache was incorrectly accepted.' }
}
function Assert-Cache {
    foreach ($entry in $manifest.files) {
        $relative = [string] $entry.path
        if ([IO.Path]::IsPathRooted($relative) -or $relative -match '(^|[\\/])\.\.([\\/]|$)|:') {
            throw 'Unexpected cache manifest path.'
        }
        $path = Join-Path $cache $relative
        $item = Get-Item -LiteralPath $path
        if ($item.Length -ne $entry.bytes -or (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash.ToLowerInvariant() -ne $entry.sha256) {
            throw "Extracted cache mismatch: $relative"
        }
    }
    $debug = @(Get-ChildItem -LiteralPath $cache -Recurse -File | Where-Object { $_.Extension -in @('.pdb', '.map', '.ilk', '.exp', '.lib') })
    if ($debug.Count -ne 0) { throw 'Debug/linker artifacts were included in portable cache.' }
}

$originalEnvironment = @{}
foreach ($key in @('JAVA_HOME', 'JDK_HOME', 'PATH')) { $originalEnvironment[$key] = [Environment]::GetEnvironmentVariable($key, 'Process') }
$corruptedFile = $null
$backup = $null
$originalTime = $null
$unicodeExe = $null
$unicodeDirectory = $null
try {
    # The app must use its embedded runtime, even with no system JDK on PATH.
    [Environment]::SetEnvironmentVariable('JAVA_HOME', $null, 'Process')
    [Environment]::SetEnvironmentVariable('JDK_HOME', $null, 'Process')
    [Environment]::SetEnvironmentVariable('PATH', (Join-Path $env:SystemRoot 'System32'), 'Process')
    $initial1 = Start-Verification $exe
    $initial2 = Start-Verification $exe
    Complete-Verification $initial1
    Complete-Verification $initial2
    Assert-Cache
    $tools = Join-Path $cache 'platform-tools'
    foreach ($name in @('adb.exe', 'fastboot.exe', 'AdbWinApi.dll', 'AdbWinUsbApi.dll', 'NOTICE.txt', 'source.properties', 'PROVENANCE.txt')) {
        $file = Join-Path $tools $name
        if (!(Test-Path -LiteralPath $file -PathType Leaf) -or (Get-Item -LiteralPath $file).Length -eq 0) { throw "Bundled Platform Tools component missing: $name" }
    }
    foreach ($tool in @('adb', 'fastboot')) {
        $versionArgument = if ($tool -eq 'adb') { 'version' } else { '--version' }
        $versionLog = Join-Path $report ($tool + '-version.txt')
        $probe = Start-Process -FilePath (Join-Path $tools ($tool + '.exe')) -ArgumentList $versionArgument -RedirectStandardOutput $versionLog -RedirectStandardError ($versionLog + '.err') -PassThru
        $processes.Add($probe)
        if (!$probe.WaitForExit(15000)) { throw "Bundled $tool version check timed out" }
        if ($probe.ExitCode -ne 0) { throw "Bundled $tool failed to load with PATH cleared: $($probe.ExitCode)" }
        $version = (Get-Content -LiteralPath $versionLog -Raw) + (Get-Content -LiteralPath ($versionLog + '.err') -Raw)
        if ($version -notmatch '37\.0\.3') { throw "Unexpected bundled $tool version: $version" }
    }
    $checks.Add('Bundled ADB/Fastboot 37.0.3 and required DLLs loaded with PATH limited to System32.')
    $checks.Add($(if ($cacheExisted) { 'Existing cache fully verified (fresh extraction not exercised).' } else { 'Concurrent fresh EXE extraction and complete cache hash verification passed.' }))
    $initialStamp = (Get-Item -LiteralPath (Join-Path $cache 'Amt-X.exe')).LastWriteTimeUtc.Ticks
    Complete-Verification (Start-Verification $exe)
    if ((Get-Item -LiteralPath (Join-Path $cache 'Amt-X.exe')).LastWriteTimeUtc.Ticks -ne $initialStamp) {
        throw 'Repeat launch unexpectedly replaced the cached app.'
    }
    $checks.Add('Repeat verification reused the same immutable cache.')
    $first = Start-Verification $exe
    $second = Start-Verification $exe
    Complete-Verification $first
    Complete-Verification $second
    $checks.Add('Concurrent verification processes both completed successfully.')

    # Use code points so this script works under both Windows PowerShell 5.1 and pwsh.
    $unicodeName = 'Portable ' + [char]0x03a9 + ' ' + [char]0x6d4b + [char]0x8bd5
    $unicodeDirectory = Join-Path $report ($unicodeName + '-' + [Guid]::NewGuid().ToString('N').Substring(0, 8))
    $null = New-Item -ItemType Directory -Path $unicodeDirectory
    $unicodeExe = Join-Path $unicodeDirectory ('Amt-X ' + [char]0x03a9 + '.exe')
    Copy-Item -LiteralPath $exe -Destination $unicodeExe
    Complete-Verification (Start-Verification $unicodeExe)
    $checks.Add('Verification from an EXE path containing spaces, Greek and Chinese characters passed.')

    # Two wrapper processes must remain alive while the bundled GUI is running.
    # Each wrapper owns a kill-on-close job, so stopping it also releases its child.
    $app1 = Start-Process -FilePath $exe -PassThru
    $processes.Add($app1)
    $app2 = Start-Process -FilePath $unicodeExe -PassThru
    $processes.Add($app2)
    Start-Sleep -Seconds 15
    foreach ($app in @($app1, $app2)) {
        $app.Refresh()
        if ($app.HasExited) { throw "Portable app exited before startup check: $($app.ExitCode)" }
        $children = @(Get-CimInstance Win32_Process -Filter "ParentProcessId=$($app.Id)" | Where-Object {
            $_.ExecutablePath -eq (Join-Path $cache 'Amt-X.exe')
        })
        if ($children.Count -ne 1) { throw 'Portable wrapper has no live bundled application child (an error dialog does not count as startup).' }
    }
    foreach ($app in @($app1, $app2)) {
        Stop-Process -Id $app.Id -Force
        $null = $app.WaitForExit(10000)
    }
    Start-Sleep -Seconds 1
    $checks.Add('Two simultaneous portable app launches remained alive for 15 seconds without a system JDK on PATH, including Unicode EXE location.')

    # Corruption is rejected rather than replacing files underneath a running JVM.
    # This test owns only a fresh CI cache; preserve any pre-existing user cache.
    if (!$cacheExisted) {
        $candidate = @($manifest.files | Where-Object { $_.path -like '*.cfg' } | Select-Object -First 1)
        if ($candidate.Count -eq 0) { throw 'No app configuration available for corruption rejection check.' }
        $corruptedFile = Join-Path $cache $candidate[0].path
        $backup = [IO.File]::ReadAllBytes($corruptedFile)
        $originalTime = (Get-Item -LiteralPath $corruptedFile).LastWriteTimeUtc
        [IO.File]::WriteAllBytes($corruptedFile, [byte[]] @(0x00))
        Complete-Verification (Start-Verification $exe) $false
        [IO.File]::WriteAllBytes($corruptedFile, $backup)
        (Get-Item -LiteralPath $corruptedFile).LastWriteTimeUtc = $originalTime
        $corruptedFile = $null
        Complete-Verification (Start-Verification $exe)
        $checks.Add('Modified cache rejected; restored original cache passed verification.')
    } else {
        $checks.Add('Corruption rejection test skipped to preserve pre-existing cache.')
    }
    Assert-Cache
    $result = [ordered]@{
        executable = $exe
        sha256 = (Get-FileHash -LiteralPath $exe -Algorithm SHA256).Hash.ToLowerInvariant()
        cache = $cache
        freshExtraction = !$cacheExisted
        checkedFiles = @($manifest.files).Count
        checks = @($checks.ToArray())
        limitations = 'Startup/process and cache tests only. Interactive GUI, USB devices and physical flashing remain unverified.'
    }
    $result | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath (Join-Path $report 'portable-verification.json') -Encoding UTF8
    $checks | ForEach-Object { Write-Host $_ }
} finally {
    foreach ($process in $processes) {
        try { if (!$process.HasExited) { Stop-Process -Id $process.Id -Force -ErrorAction SilentlyContinue } } catch {}
        $process.Dispose()
    }
    if ($null -ne $corruptedFile -and $null -ne $backup) {
        [IO.File]::WriteAllBytes($corruptedFile, $backup)
        (Get-Item -LiteralPath $corruptedFile).LastWriteTimeUtc = $originalTime
    }
    foreach ($key in $originalEnvironment.Keys) { [Environment]::SetEnvironmentVariable($key, $originalEnvironment[$key], 'Process') }
    if ($null -ne $unicodeExe -and (Test-Path -LiteralPath $unicodeExe)) { Remove-Item -LiteralPath $unicodeExe -Force }
    if ($null -ne $unicodeDirectory -and (Test-Path -LiteralPath $unicodeDirectory)) { Remove-Item -LiteralPath $unicodeDirectory }
}
