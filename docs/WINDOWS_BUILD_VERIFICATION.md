# Windows portable EXE verification — 2026-12-16

Current Windows delivery is one directly runnable
`Amt-X-0.1.0-portable.exe`. No MSI or installer EXE is built. The application and
its private JVM are embedded in the EXE; no Java installation, setup wizard,
administrator elevation or runtime network download is required. The launcher
expands the runtime files automatically into
`%LOCALAPPDATA%\Amt-X-portable\<content identity>` and verifies cached file
sizes/hashes each launch. See `tools/windows-portable/README.md`.

## Active COM fallback and partition picker build

The user retested run 49815186403 and still got the incompatible-driver error,
while official Antumbra worked. That run is historical packaging evidence,
not validation of the present fix. Current source adds Windows-only native COM
fallback after WinUSB discovery/open failures and fetched partition selectors
with adjacent slot controls in both flash forms. See WINDOWS_USB.md for the
confirmed source difference and limits of the physical diagnosis.

Local locked Rust tests: **24 passed** (21 engine, 3 native), including fallback
regressions; desktop tests: **234 passed across 19 suites**. Windows compilation,
portable package verification and artifact link will be recorded after CI.
Physical driver/USB/transfer verification remains pending. Android-specific
builds are deferred at the user's request; shared UI compiled on desktop.

## Previous regression build before COM fallback

Current source adds bundled ADB/Fastboot/DLLs with strict launcher-relative
lookup, app-private ADB shutdown before MTK scanning, upstream known-port
classification, retry of USB discovery/opening errors, and a steady waiting UI.
The release smoke also tests optimized bundled-tool lookup. Android permission
discovery shares the exact supported boot IDs with its transport and continues
waiting when no supported boot device is attached.

Local Rust verification passed **21 tests** (18 engine, 3 native). Final desktop
tests passed **234 tests in 19 suites**, with zero failures/errors/skips; Android
APK compilation passed after the final shared USB classification change
(`build/mtk-classification-gradle.log`).

[Actions run 49815186403](https://github.com/Binkans38/Amt-X/actions/runs/49815186403)
succeeded on Windows Server 2022 x64 at source commit
`8e124c739b14e3ab78858439a6d9cbcad69e595d`.

- Windows locked Rust tests: **21 passed** (18 engine, 3 native); desktop JVM/JNI
  tests and ProGuard release image tasks passed.
- The shrunk release passed bundled-tool lookup, embedded DLL loading, API,
  parser, 128 concurrent parser calls, session-boundary and error-recovery smoke
  checks under `-Xcheck:jni`.
- Portable EXE: **43,671,552 bytes** (41.65 MiB), with 200 embedded files totaling
  125,383,891 uncompressed bytes. Bundled ADB/Fastboot **37.0.3** and required DLLs
  loaded successfully with PATH restricted to System32.
- Concurrent fresh extraction, all cached-file hashes, immutable cache reuse,
  concurrent verification, Unicode/space paths and corruption rejection/restoration passed.
- Two simultaneous portable wrappers and their bundled application children stayed
  alive for 15 seconds with JAVA_HOME/JDK_HOME cleared and only System32 on PATH.
- [Previous portable artifact](https://github.com/Binkans38/Amt-X/actions/runs/49815186403/artifacts/17009003453):
  `Amt-X-windows-portable-x64`, retained for 14 days. Extract the ZIP on your PC;
  only `Amt-X-0.1.0-portable.exe` is required to run.

No EXE or artifact was downloaded into Termux. Run metadata and text logs were
checked (`build/windows-portable-run-49815186403.log`). Uploaded artifact ZIP
SHA-256: `daeb043b7887a64955231fd26f5d645ba19da890c06db88d38807f8db14d65a6`.
This is the ZIP hash; the complete EXE hash remains in the runner manifests.
The Windows job took 16m31s: build/package 15m34s and portable verification 22s.
Interactive GUI, driver/device compatibility and physical transfers remain unverified.
Run 49794951507 below is historical evidence and does not contain these fixes.

## Previous portable build before regression fixes

[Actions run 49794951507](https://github.com/Binkans38/Amt-X/actions/runs/49794951507)
succeeded on Windows Server 2022 x64 at source commit
`7db854edbda5d07ea768ef15aaeec99206fd9b15`.

- Locked Rust tests: **20 passed** (17 engine, 3 native). Desktop JVM/JNI test task passed.
- ProGuard release image and native WinUSB notice validation passed. The shrunk
  release loaded its embedded DLL and passed API/parser/error/session-boundary
  checks, including 128 concurrent parser calls under `-Xcheck:jni`.
- Portable EXE: **39,040,512 bytes** (37.23 MiB). The embedded image contains
  193 files, totaling 112,851,819 uncompressed bytes. Debug/linker sidecars are excluded.
- Concurrent fresh extraction, all cached-file hashes, repeated cache reuse,
  concurrent verification and paths containing spaces/Greek/Chinese passed.
- Two simultaneous wrappers and their actual bundled app children remained alive
  for 15 seconds with JAVA_HOME/JDK_HOME cleared and only System32 on PATH.
- Modified cache rejection and verification after restoring the original passed.
- [Portable artifact](https://github.com/Binkans38/Amt-X/actions/runs/49794951507/artifacts/16998741528):
  `Amt-X-windows-portable-x64`, retained for 14 days. Its ZIP contains the EXE
  plus build manifests, test XML and startup/cache reports; only the EXE is needed to run.

No EXE or artifact was downloaded into Termux. Evidence was checked through
GitHub run metadata and text logs (`build/windows-portable-run-49794951507.log`).
The full EXE SHA-256 is in the runner's `artifacts.json`, companion package JSON
and `portable-verification.json`; the console table truncates it, so no full
EXE hash or local binary comparison is claimed here. Uploaded artifact ZIP
SHA-256: `e28f1732b5946787958e6c5a0f9a9dd94aa0cc69c5fc6785652817477d1c61a7`.

The job took about 15 minutes; the build/package step took 14m32s and portable
verification took 20s. Visual interaction, wrapper-kill child-exit assertion,
interrupted extraction, read-only EXE location and physical USB validation remain
separate. No physical flashing result is implied.

## Current build and retrieval

Windows build tools: JDK 21 x64, Python 3.9+, Git, Rust MSVC, Visual Studio C++
and Windows SDK, Android SDK platform 36. Preinstalled WiX is unnecessary; Compose still runs
internal `downloadWix`/`unzipWix` tasks when creating the image. End users only run
the resulting portable EXE. Windows ADB/Fastboot operations use bundled Platform
Tools 37.0.3 and both runtime DLLs, with no PATH fallback. MediaTek tries native
WinUSB then native COM/VCOM with the existing driver association.

```powershell
powershell -ExecutionPolicy Bypass -File tools/build_windows.ps1
```

The script runs Rust/JVM/JNI tests, creates a ProGuard-shrunk release image,
checks the JNI API against the shrunk JARs, and embeds the full image with LZX
compression. Rust release debug information and native sidecars are omitted;
the JVM runtime and class debugging attributes are stripped. Output:
`composeApp/build/compose/binaries/portable/Amt-X-0.1.0-portable.exe`.
Build logs/manifests are under `build/windows-validation/` and
`build/windows-portable/`.

Download the current artifact from run 49815186403 on your PC, extract the ZIP, and run
`composeApp/build/compose/binaries/portable/Amt-X-0.1.0-portable.exe`.
Alternatively, run these commands on your PC (do not download into Termux):

```sh
gh run view 49815186403 -R Binkans38/Amt-X
gh run download 49815186403 -R Binkans38/Amt-X -n Amt-X-windows-portable-x64 -D build/windows-portable-artifacts/49815186403
```

Use a new download directory to preserve previous artifacts. Visual UI and
physical ADB/Fastboot/WinUSB/DA transfers remain unverified. Follow
PLATFORM_VALIDATION.md and WINDOWS_USB.md, including single-device selection
and WinUSB association requirements. No physical DA upload, retained-session
readback, flash or erase success is claimed by package checks.

---

# Historical installer verification — 2026-12-16

The private repository is [Binkans38/Amt-X](https://github.com/Binkans38/Amt-X).
[Actions run 49789914782](https://github.com/Binkans38/Amt-X/actions/runs/49789914782)
succeeded on Windows Server 2022 x64 at source commit
`5656d44b37e14426afba00204dda200e4632038d`.
The workflow uses JDK 21, Rust 1.100.1 MSVC, Python 3.13 and WiX 3.
Termux dispatched and downloaded this build; compilation and packaging ran on Windows.

## Results

- Locked Rust tests: **20 passed** (17 engine, 3 native).
- Desktop JVM/JNI tests: **228 passed** across 18 JUnit suites; zero failures,
  errors or skips. Tests load the Windows native engine and exercise JNI boundaries;
  they do not establish successful physical device operations.
- `createDistributable`, `packageExe` and `packageMsi` completed.
- Native notice validation confirms nusb WinUSB and excludes rusb/libusb notices.
- The packaged application remained running for 15 seconds with empty stdout/stderr.
  This is a startup check, not interactive GUI or installer validation.
- Downloaded EXE and MSI sizes and SHA-256 hashes match the Windows build manifest.
  The EXE is an AMD64 PE (`0x8664`); MSI has the expected compound-file header.

| Installer | Bytes | SHA-256 |
| --- | ---: | --- |
| Amt-X-0.1.0.exe | 62,999,040 | `c22b465caf7bd10398eee9839b6ce9c08d85fe19ec31800f396fbffc2738d8c1` |
| Amt-X-0.1.0.msi | 62,374,205 | `793003900bc0a35690d8ac7ba1f42323221c3672de6824f2104f4147c40ef87f` |

The historical manifest recorded these sizes and hashes. The current workspace
does not contain those installer downloads; full Actions logs remain in
`build/github-windows-run-49789914782.log`. Retrieve historical evidence from
GitHub if needed; the current task will not download Windows executables here.
The private Actions artifact `Amt-X-windows-x64` has a 14-day retention period.

## Retrieve historical evidence

The current build script now produces only a portable EXE. To retrieve the earlier
installer run on your PC through an authenticated GitHub CLI environment:

```sh
gh run view 49789914782 -R Binkans38/Amt-X
gh run download 49789914782 -R Binkans38/Amt-X -n Amt-X-windows-x64 -D build/windows-artifacts/49789914782
```

Use a new download directory when reproducing to preserve existing artifacts.
The vendor revision is recorded independently in
`vendor/penumbra/UPSTREAM_REVISION`, so notices retain correct upstream provenance
when the vendor tree is copied without its nested Git metadata.

## Historical validation limits

These installers are retained as prior work and are not the current delivery.
Interactive installation/uninstallation of EXE and MSI, visual layout/icon checks,
ADB/Fastboot discovery, native WinUSB access and all physical USB transfers remain
unverified. Follow PLATFORM_VALIDATION.md and WINDOWS_USB.md; the historical
installer predates the discovery/classification fixes. Android ART/SAF/USB tests
also remain outstanding. No DA upload, retained hardware session, physical
readback, flash or erase success is claimed by this build.
