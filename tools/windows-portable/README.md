# Portable Windows EXE

Build on Windows x64 after creating the complete Compose app image:

```powershell
python tools/windows-portable/package.py --app-image composeApp/build/compose/binaries/main-release/app/Amt-X --output build/windows-portable/Amt-X-0.1.0-portable.exe --work-dir build/windows-portable/work
```

The packager uses Windows makecab (LZX), Visual Studio x64 C++/Windows SDK,
and Python. It discovers Visual Studio through vswhere when needed. It embeds
all app-image files, the private JVM, and the app icon; PDB/MAP/ILK/EXP/LIB build
files are excluded. The launcher uses `/O2 /GL /LTCG /OPT:REF /OPT:ICF /MT`
and produces no PDB. No runtime compiler, Python, Java installation, PowerShell,
installer, administrator elevation, registry edit or network access is needed.

The full build script stages pinned official Platform Tools 37.0.3 before
packaging: adb.exe, fastboot.exe, AdbWinApi.dll, AdbWinUsbApi.dll, complete
NOTICE.txt, source.properties and provenance. The app resolves these only beside
its launcher on Windows. Verification checks both tool versions using absolute
paths with PATH limited to System32, before cache and GUI startup checks.

Windows loads DLLs and the JVM from real files. The one distributed EXE therefore
automatically expands its embedded image into
`%LOCALAPPDATA%\Amt-X-portable\<24-character content identity>` on first run. This is an application
cache, not an installed application. The companion build JSON records the
payload identity, file hashes/sizes, excluded files and compression results.
The launcher verifies SHA-256 of every cached file on every launch. It rejects
reparse points, partial output and modified files. Extraction is serialized
by a cross-session named mutex scoped to the Windows user SID and payload and published by renaming a fully verified staging directory.
Independent releases use separate content identities. Failed extraction cleans
its own staging directory; a killed process can leave a staging directory that
is never reused. Old release caches may be deleted after closing the app.

Double-click the EXE to open Amt-X. The wrapper waits for the child and returns
its exit status. Closing/killing the wrapper also closes its child process job.
Command-line arguments preserve spaces, quotes and Unicode. The current working
directory is inherited. Cached app files have Windows user-profile permissions;
this is not a security boundary against another process running as that user.
Cabinet extraction supports target paths shorter than MAX_PATH; an overly long
profile/cache path reports failure explicitly.

For automated extraction/integrity testing without opening the GUI:

```powershell
$p = Start-Process build/windows-portable/Amt-X-0.1.0-portable.exe -ArgumentList '--amtx-portable-verify-only' -Wait -PassThru
if ($p.ExitCode -ne 0) { throw 'Portable extraction/integrity verification failed' }
```

Repeat to verify reuse. The build JSON `cache_relative` locates the cache under
LOCALAPPDATA. Corrupting one cached file must cause verify-only to return nonzero;
restore the original file or delete the cache while Amt-X is closed to recover.
Normal startup should keep the wrapper and bundled app alive. First extraction,
second-run reuse, cache corruption detection, concurrent launches and a launch
from a path containing spaces/Unicode should be exercised by the Windows CI host.

API references: [SetupIterateCabinet](https://learn.microsoft.com/en-us/windows/win32/api/setupapi/nf-setupapi-setupiteratecabinetw),
[FILEINCABINET callback](https://learn.microsoft.com/en-us/windows/win32/setupapi/spfilenotify-fileincabinet),
[makecab](https://learn.microsoft.com/en-us/windows-server/administration/windows-commands/makecab).

## Active Windows compatibility build

Source commit `018d23eca330bfbd25a55b9845c14409bd97e3ee` adds native COM/VCOM
fallback and fetched partition selectors. Run
[49844928580](https://github.com/Binkans38/Amt-X/actions/runs/49844928580)
was submitted previously. At the user's request it is not monitored here. A new
shared authentication/preloader workflow repair is documented in
[PROGRESS.md](../../PROGRESS.md); physical driver/device verification remains
pending.

## Previous build before COM fallback

Run [49815186403](https://github.com/Binkans38/Amt-X/actions/runs/49815186403)
passed on 2026-12-16 at source commit `8e124c739b14e3ab78858439a6d9cbcad69e595d`.
The portable EXE is **43,671,552 bytes** (41.65 MiB), including the JVM and
Platform Tools. Shrunk-release JNI/tool lookup, bundled ADB/Fastboot 37.0.3 loading
with only System32 on PATH, fresh/concurrent extraction, complete cache hashes,
reuse, Unicode paths, two actual app launches for 15 seconds without a system
JDK, and corruption rejection/restoration passed.
Download the [previous artifact](https://github.com/Binkans38/Amt-X/actions/runs/49815186403/artifacts/17009003453)
on your PC, extract its ZIP and run the EXE. No artifact was downloaded into
Termux. Interactive GUI and physical USB operations remain unverified.
The shutdown check does not yet explicitly assert child exit after wrapper kill.

## Historical Windows build before bundled-tools fixes

Run [49794951507](https://github.com/Binkans38/Amt-X/actions/runs/49794951507)
passed on 2026-12-16: release JNI, portable packaging (39,040,512 bytes), fresh
concurrent extraction, cache hashes/reuse, Unicode paths, two app launches for
15 seconds without a system JDK on PATH, and corruption rejection/restoration.
Download the [artifact](https://github.com/Binkans38/Amt-X/actions/runs/49794951507/artifacts/16998741528)
on your PC; only its EXE is required at runtime. No artifact was downloaded into
Termux. Interactive GUI and physical USB operations remain unverified.
The shutdown check does not yet explicitly assert child exit after wrapper kill.
