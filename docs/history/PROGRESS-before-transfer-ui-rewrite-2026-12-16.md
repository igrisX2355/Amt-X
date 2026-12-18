# Progress

## Latest hardware failure and upstream compatibility repair — 2026-12-16

This section supersedes the earlier repair's hardware expectations, not its
recorded automated results. The user tested the updated Android app: unsupported
SLA signer failure persists, and a short-lived MediaTek USB identity repeatedly
requires permission. The user confirms the same DA works with actual official
Antumbra. Android and Windows remain in scope; do not mark either physical MTK
workflow resolved. Do not monitor Windows CI or download its EXE here.

- [x] Compare actual official release source, rather than assume key coverage explains official success. Pinned official v2.0.0 `f72152076bb4c0a3fd0f2febefdde40935a2e4c5`, `tui/Cargo.toml:13`, enables both `localslakeyring` and `exploits`. Text-only release sources were fetched via `gh api` into `build/official-sla-audit/`; no executable was downloaded.
- [x] Locate the remaining behavioral difference: official XFlash and XML no-signer paths attempt a zero-filled signature under the `exploits` feature; upload paths also run upstream patch/extension techniques. Amt-X's signer-only build excluded all those branches. This is a source-supported discrepancy, not evidence of which technique succeeded on the user's device.
- [x] Correct the earlier stage inference: the `Could not enter Download Agent mode` prefix identifies DA-upload authentication. XFlash checks SLA after DA2; XML checks it in DA1 and again after DA2. The prefix alone does not establish DA2 boot. Earlier descriptions asserting post-DA2 were too strong.
- [x] Restore the explicit official upstream `exploits` feature alongside local signing on both platforms, without enabling unrelated/default USB backends. Automatic patching, preloader recovery, dummy-signature and extension side effects are documented. Locked Rust regression tests passed (32 tests; `build/upstream-feature-parity-rust.log`); fresh Android build and artifact checks also passed as recorded below.
- [x] Correct Android permission lifecycle: serialize requests; correlate `EXTRA_DEVICE` with the requested attachment; reject stale grants; distinguish physical detach from user denial; clean receiver/PendingIntent on every outcome. Retry detection only for the typed detach case, not authentication failures.
- [x] Register narrow supported MediaTek USB attach/default-handler filters and avoid duplicate activities. Android's OS permission remains attachment-scoped: new attachments may need another OS decision. No permanent grant or ability to pause the preloader is promised.
- [x] Complete available Android build and artifact verification: 32 Rust tests; 241 desktop JVM/JNI tests across 20 suites with zero failures/errors/skips; Android APK build; 11 APK-native tests, JNI smoke and artifact audit. This verifies source/build boundaries, not physical USB behavior.
- [ ] Physical retest the exact same DA/device against official Antumbra and Amt-X, capture protocol/driver stage, permission detach/reconnect behavior, successful GPT, retained-session readback/hash, disposable image writes and raw erase. No success is claimed.

The official feature is broad: Unfused/Linecode/Carbonara/HeapBait are attempted
where their upstream protocol paths call them, modified DAs may be uploaded,
missing preloader data may be read from device SRAM, and optional extensions may
boot. These are automatic upstream behaviors, not merely a different error
message or an extra local signer. A failed technique can be ignored by upstream
before another path runs. There is still no universal-device compatibility claim.
The previous policy of disabling those paths differed materially from official
Antumbra; source/tests must now describe the enabled behavior accurately.

Permission evidence: Android's `UsbManager.requestPermission` documentation says
temporary access lasts only until disconnect and returns `EXTRA_DEVICE` plus
`EXTRA_PERMISSION_GRANTED`. Current work must honor that lifecycle. The previous
app awaited a captured device's permission result without attachment correlation
or detach handling. Repeated prompts can reflect physical USB cycling; the
precise cause/timing on this device is not yet captured. Automatic in-session
Android DA reenumeration remains unsupported and is separate from detection
resuming after a pre-grant detach.

### Fresh verification of upstream compatibility and permission repair

- `build/upstream-feature-parity-rust.log`: 32 tests passed. The resolved graph adds only `md5` and `sha1` for the explicit upstream feature; no existing package upgrade is implied.
- `build/upstream-feature-parity-gradle.log`: combined desktop tests and Android ARM64 debug build succeeded in 5m 52s. Desktop XML totals: 241 tests / 20 suites, zero failures/errors/skips. Includes permission-denial versus detach/stale-grant regression coverage; it does not execute Android permission dialogs on ART.
- `build/upstream-feature-parity-artifact-audit.log`: APK ZIP/integrity checks, v2 signature, both packaged native libraries aligned to 16 KiB, staged/embedded native equality, stripped native debug data, system-only dependencies, 11 APK-extracted native tests and API/parser/invalid-input plus 128 concurrent JNI calls passed under Termux JVM `-Xcheck:jni`. This is not physical/ART validation.
- APK `composeApp/build/outputs/apk/debug/composeApp-debug.apk`: **15,330,442 bytes**, SHA-256 `ab487f4b7b2896d2e9f042bc995fca5420953b2abe15ac94bcdd956be5aa4a95`. Native `libamtx_native.so`: **2,157,664 bytes**, SHA-256 `46de9da42e5fdcfb79fdfe3adb56123aa1ea7432f0b8ccfe9176d9516ad49b6f`.
- `build/upstream-feature-parity-packaged-audit.log`: actual APK fallback markers, feature notices/new licenses, compiled narrow 12-identity USB XML, manifest resource reference and singleTop checks passed. Exact target Cargo graphs prove Android excludes native USB/serial backends; Windows has nusb/native COM with no rusb/libusb (`build/upstream-feature-parity-windows-graph.log`). Android notice metadata conservatively overincludes a Windows-only serial dependency. An extra audit's overly strict notice assertion was corrected to inspect the target graph; no production dependency defect was established by that assertion.
- Independent source review checked the explicit features, pinned release behavior, permission correlation/cleanup and narrow 12-identity attach filter. Physical SLA/EMI/GPT/write/read/erase, short-preloader permission behavior, and current Windows compile/package/USB execution remain unverified. This repair is included in the private source update; Windows CI is deliberately not monitored here and no new Windows build success is claimed.

Reproduce the build/test gates (after the locked dependency update):

```sh
cargo test --locked --manifest-path rust/Cargo.toml --features amtx-native/penumbra-desktop,amtx-native/penumbra-android
ANDROID_HOME=/data/data/com.termux/files/usr/opt/android-sdk ANDROID_SDK_ROOT=/data/data/com.termux/files/usr/opt/android-sdk ./gradlew --no-daemon -Pandroid.aapt2FromMavenOverride=/data/data/com.termux/files/usr/bin/aapt2 :composeApp:desktopTest :composeApp:assembleDebug
```

## Earlier joint Android and Windows workflow repair — 2026-12-16

This is the earlier signer-only implementation and its automated evidence. The
latest hardware report and feature/permission repair above supersede it. Statements
that exploits were disabled describe that earlier build, not current source.

Latest user direction supersedes the Android deferral below: Android Fastboot
was reported working by the user; now verify its fetched partition picker and
investigate Android MTK authentication. The latest direction requires the shared
Android and Windows workflow audit and repairs. Leave Windows run 49844928580 alone:
the user has now tested a newer Windows build and reports another failure. Do
not monitor CI or download its EXE here.

- [x] Trace the exact Android error through the selected DA/auth documents, USB Host, JNI, retained DA worker and upstream authentication stages.
- [x] Verify Android and Windows share the fetched-partition dropdown and adjacent exact/A/B/both controls. Fastboot uses positively reported variables/size probes; MTK uses the connected DA's partition table. This is inventory discovery, not a full partition-image readback.
- [x] Correct Android Fastboot's stale permission-required snapshot after successful USB permission/inspection; distinguish unsupported getvar replies from transport failures. Added shared regression coverage; combined verification below.
- [x] Restore the official app's built-in SLA signer feature explicitly, retaining its limited key coverage; test actual BROM/DA signature generation, supported/unknown keys and stage-specific failures. Exploit features remain disabled.
- [x] Add optional bounded preloader/EMI input through shared UI, both connectors, new backward-compatible JNI methods and the retained Rust worker. Reject malformed input before USB protocol commands; distinguish missing EMI from missing signer.
- [x] Audit the official workflow end to end and record implemented/partial/missing coverage in `docs/PENUMBRA_WORKFLOW_AUDIT.md`.
- [x] Validate expanded sparse image geometry before partition-write commands while keeping original encoded transfer length. CRC content is not verified.
- [x] Normalize stale Android ADB permission/auth/offline descriptors after successful protocol inspection; retain valid recovery states.
- [x] Rebuild the Android APK, run relevant Rust/shared tests, audit the resulting artifact and record exact evidence.
- [ ] New Windows portable EXE: source is included in the private main update containing this repair; Windows compile/package/startup results are not checked here. User will track and download from PC.
- [ ] Physical retest: Android permission grant/revoke, fetched partitions and individual exact/A/B/both writes; MTK DA authentication, GPT, retained-session write/readback/erase. No such success is claimed yet.

Confirmed cause: `Could not enter Download Agent mode: Auth Error: No signer is
available for this operation` comes from `connect_da -> enter_da_mode -> upload_da
-> XFlash/XML handle_sla`. Correction: XML also checks SLA in DA1; the error
prefix alone does not prove DA2 has booted.
Amt-X disabled dependency defaults and enabled neither `localslakeyring` nor a
custom signer; upstream initializes an empty `AuthManager` in that configuration.
Official Antumbra enables `localslakeyring`; its optional remote provider is
disabled/unconfigured by default. An auth file supplies separate BROM DAA data,
not an SLA signer. This error is therefore not evidence of an Android USB driver
failure. The upstream built-in keyring currently covers one Motorola ODM key
family, not arbitrary DAs/devices; unsupported signing requirements must remain
an explicit failure. No new keys, remote service or device-specific success is
implied by restoring that upstream feature.

The optional preloader/EMI connection path is now implemented (some BROM devices
require it); build and hardware evidence are separate gates. Automatic Android DA
USB reenumeration remains unsupported. Neither is the cause of this reported
DA-upload signer error. Newer Windows “same error” wording is ambiguous between
this SLA failure and the earlier incompatible-driver/I/O report; do not infer a
new Windows driver root cause without its exact diagnostic.

Full command parity is not claimed. Missing/partial workflows include full MTK
security/storage information, active-slot query/set, reboot/shutdown, full upstream
scatter policies, read-all/write-all conveniences, filesystem format and dedicated
GPT management. Advanced upstream commands/extensions remain unintegrated. XML
single-image writes inherit upstream MAX_TIMEOUT rather than the sparse timeout
used by XFlash and XML batch writes; hardware timing is unverified. Disconnect
releases transport; it does not power down the target. See the detailed audit for
source references and remaining tests. Continue here after interruption and
preserve all earlier work.

### Verification of this shared repair

- Locked Rust command below: **32 tests passed** (29 engine, 3 native), zero failures; `build/workflow-combined-rust.log`. Includes actual supported BROM/DA signature generation, unknown-key rejection, stage-specific diagnostics, malformed preloader before desktop opening, readback/erase boundaries and five image-geometry tests.
- Final combined Gradle command below: **239 desktop JVM/JNI tests / 19 suites**, zero failures/errors/skips; Android ARM64 debug APK built successfully. Initial build: `build/workflow-combined-gradle.log`; final incremental build after the ADB-state correction: `build/workflow-final-gradle.log`.
- Executed the actual Android-only library extracted from the final APK with `-Xcheck:jni`: **11 tests passed** (7 scripted transport, 4 retained-session/preloader boundary tests), plus API/parser/invalid-input checks and 128 concurrent JNI calls. These run under Termux's JVM/native linker; they do not verify Android ART or physical USB.
- Artifact audit: ZIP CRC, APK v2 signature, exact staged/embedded native-library match, both packaged shared libraries aligned to 16 KiB, both new preloader JNI symbols, absence of native debug sections/RPATH and only Android system runtime dependencies passed. `build/workflow-artifact-audit.log`; reproducible native checks remain in `docs/NATIVE_ENGINE.md`. Both Java smoke sources compile against the new desktop JAR; executing the shrunk Windows smoke awaits Windows CI.
- APK: `composeApp/build/outputs/apk/debug/composeApp-debug.apk`, **13,159,163 bytes**, SHA-256 `d6ae420ed6f817545091c837a946a3b46db9ce320c04ce80fc6a45f3c040d675`. Embedded Rust library: **1,684,816 bytes**, SHA-256 `f5e31a10f218b9679313dcfde006655731fcf0432eedaa2b1c6e65003ff8545b`.
- Actual notice generation passed for Android and Windows including the added signer dependencies. Target feature graphs retain Android callback-only transport and Windows nusb/native COM with no libusb/exploits. All 147 existing locked package versions/checksums are preserved; 18 packages were added for upstream signing. Python builder compilation and diff whitespace checks passed.
- Three actual parallel subagents performed signer/preloader implementation, permission/native regression work, whole-workflow audit and independent review. No source blocker remains from those reviews. The environment supports three workers plus the coordinator, rather than four workers simultaneously.
- GitHub CLI authentication verified as `Binkans38`; target repository `Binkans38/Amt-X` verified private. No token requested or exposed. Only source publication is performed here; no Windows EXE is downloaded and CI is not monitored.
- Still unverified: Windows MSVC/shrunk EXE execution for this repair, Android ART/permission lifecycle, supported/unsupported-device authentication behavior, actual EMI/DA/GPT, partition selection against real firmware, retained write/readback/hash/erase and USB detach/reenumeration. The detailed workflow audit preserves command coverage gaps.

```sh
cargo test --locked --manifest-path rust/Cargo.toml --features amtx-native/penumbra-desktop,amtx-native/penumbra-android
ANDROID_HOME=/data/data/com.termux/files/usr/opt/android-sdk ANDROID_SDK_ROOT=/data/data/com.termux/files/usr/opt/android-sdk ./gradlew --no-daemon -Pandroid.aapt2FromMavenOverride=/data/data/com.termux/files/usr/bin/aapt2 :composeApp:desktopTest :composeApp:assembleDebug
```

## Earlier Windows compatibility and partition selection follow-up — 2026-12-16

This section is historical. The joint workflow repair above supersedes its
Windows-only priority and Android deferral; previous build statuses below are
recorded observations, not fresh CI status.

User retested portable run 49815186403: MTK still reports an incompatible driver,
while the official Penumbra release `antumbra.exe` works with the same device.
The earlier package/startup checks did not establish driver compatibility.
Preserve this comparison and existing work across continuation/compaction.
Windows is the current implementation/verification priority; preserve Android
support, defer Android-specific testing, and do not spend work on Linux.

- [x] Locate the exact Windows failure path and compare official Antumbra release source, build features, dependencies and transport selection. Do not guess or require driver replacement to mask an application difference.
- [x] Implement the source-supported Windows compatibility fix and regression verification; record remaining physical-device evidence separately.
- [x] Fastboot partition flasher: populate a selectable target list from fetched device partitions, with adjacent exact/A/B/both slot controls instead of requiring typed names. Report incomplete firmware inventories honestly.
- [x] MTK partition flasher: populate a selectable target list from the connected DA partition table, with adjacent supported slot controls; preserve validated targets and confirmations.
- [ ] Build and verify a new stripped portable Windows EXE (bundled dependencies, no MSI/setup); publish private PC download without downloading binaries into Termux.
- [ ] Update this checklist only when each implementation/verification step is actually complete. Record exact commands, findings and unresolved hardware checks here.

Parallel assignments: Windows transport/error trace; official release/build
comparison; partition selector implementation. The environment supports three
simultaneous workers plus the coordinating agent.

### Confirmed findings and implementation

- Exact diagnostic: nusb 0.2.7 Windows `device.rs:217–220` rejects services other than WinUSB/USBCCGP; the interface counterpart is `enumeration.rs:267–271`. Amt-X forced `PortBackend::Usb` with nusb only. Official v2.0.0 (`f72152076bb4c0a3fd0f2febefdde40935a2e4c5`) enables nusb/libusb/serial and defaults to Auto; upstream documents MediaTek VCOM for ordinary Windows use. Links and source/build evidence: `docs/WINDOWS_USB.md`. No byte-for-byte official EXE build parity is claimed.
- Restored upstream native COM/VCOM as a **Windows-only** fallback after WinUSB absence, enumeration or opening errors. Uses native COMPort/open_native, with no libusb/filter/toolkit or driver changes. Both backend errors are retained where upstream exposes them. Upstream serial enumeration itself maps errors to no devices; that inherited diagnostic limitation remains. A successful WinUSB open skips COM; no fallback occurs after protocol/DA work begins and writes are never retried automatically.
- Both flash forms now show a bounded fetched-partition dropdown beside exact/A/B/both controls. Individual Fastboot image writes require an inventory member belonging to the inspected device; MTK uses the DA GPT. Confirmed slot pairs expand safely and shared partitions write once. Fastboot firmware may expose only a partial inventory (`getvar all` plus positively confirmed probes); the app reports that limit rather than inventing partitions.
- Three regression tests demonstrated the missing helper first, then passed. Final `cargo test --locked --manifest-path rust/Cargo.toml --features amtx-native/penumbra-desktop,amtx-native/penumbra-android`: **24 passed** (21 engine, 3 native), `build/windows-com-fallback-final-rust.log`; red evidence `build/windows-com-fallback-red.log`. Host tests verify fallback policy, not Windows COM execution.
- Desktop `:composeApp:desktopTest`: **234 tests / 19 suites**, zero failures/errors/skips, `build/partition-selector-desktop-tests.log`. Python native-builder compilation passed. Independent upstream/build review found no blocker; coordinating review checked both UI write paths. Android-only dependency graph excludes serial/nusb/libusb; Windows graph includes nusb 0.2.7 and serialport 4.10.1 without rusb/libusb. Existing locked crate versions were preserved.
- Windows source commit `018d23eca330bfbd25a55b9845c14409bd97e3ee` pushed to the private repository; CI run https://github.com/Binkans38/Amt-X/actions/runs/49844928580 is in progress. No artifact downloaded.
- **Still pending:** Windows compile/package/startup CI and new artifact; physical WinUSB/VCOM detection, restart/reconnect, DA upload, GPT fetch, retained-session readback/hash and disposable write/erase. The successful Antumbra version/backend and exact Windows driver service/VID:PID are not yet known. Do not mark physical compatibility resolved on source/test evidence alone. Android hardware tests remain deferred.

## Bundled commands and MTK detection regression fixes — 2026-12-16

- Preserved all existing work and vendor transport changes. Read/reviewed the current implementation and independently reviewed USB classification, ADB serialization, UI lifecycle and bundled tool handling.
- Windows now stages official pinned Platform Tools 37.0.3 (ADB/Fastboot, both DLLs, notices/provenance) inside the portable EXE. Complete launcher-relative payload required; no Windows PATH fallback. Other hosts retain PATH lookup. Release smoke checks optimized tool resolution; portable verification loads both tools with PATH limited to System32.
- Desktop operations share one lock. MTK detection drains in-flight commands, stops only Amt-X's private-port ADB daemon, and blocks competing ADB/Fastboot until detection/session releases ownership. The private port has a short socket-bind race; external USB consumers remain outside this ownership boundary.
- Native discovery now preserves upstream KNOWN_PORTS classifications rather than overriding the MediaTek VID. Transient discovery/open failures keep scanning at 200 ms with a steady waiting label and optional diagnostic; DA/protocol errors stop. Old identification text is cleared. That historical build used only native WinUSB; the active follow-up above adds native COM fallback without libusb/filter tools.
- Android now continues waiting with zero supported devices, and permission discovery shares the transport's exact 12 BROM/preloader identities (including OEMs), excludes ordinary MediaTek/DA-only IDs and preserves explicit ADB/Fastboot precedence.
- Final local desktop tests: **234 passed, 19 suites, zero failures/errors/skips**. Android debug APK build succeeded after the final shared classification fix: `build/mtk-classification-gradle.log`. Rust tests: **21 passed (18 engine, 3 native)**, `build/mtk-regression-final-rust.log`.
- Windows run **49815186403** succeeded at source commit `8e124c739b14e3ab78858439a6d9cbcad69e595d`: 21 Rust tests, desktop JVM/JNI tests, shrunk-release JNI/tool-lookup smoke and portable packaging passed. EXE: **43,671,552 bytes** (41.65 MiB); bundled ADB/Fastboot 37.0.3 loaded with only System32 on PATH. Fresh/concurrent extraction, complete cache hashes/reuse, Unicode paths, two actual app launches for 15 seconds without a system JDK, and corruption rejection/restoration passed.
- Previous PC download (does not contain COM fallback): https://github.com/Binkans38/Amt-X/actions/runs/49815186403/artifacts/17009003453 (14-day retention). Only the portable EXE is needed to run. No Windows executable/artifact was downloaded here; metadata and text logs were checked. Full evidence: `docs/WINDOWS_BUILD_VERIFICATION.md`, `build/windows-portable-run-49815186403.log`.
- Final Android APK ZIP CRC and v2 signature passed; its embedded ARM64 library matches the staged library. APK SHA-256: `9cfdd99cd89e429f6c58ad2158045afca624eea1adbda182a66bc266dab0fafe`; native library SHA-256: `07c73f4674ebfb69ed8b6ce76d65e80899ae901a0a32231229c86a10525081c3`.
- Prior run 49794951507 below does not include these fixes. Physical WinUSB/VCOM comparison, reconnect, Android permission/USB lifecycle, DA transfers/readback/erase and interactive UI validation remain outstanding.

Reproduce local verification:

```sh
ANDROID_HOME=/data/data/com.termux/files/usr/opt/android-sdk ANDROID_SDK_ROOT=/data/data/com.termux/files/usr/opt/android-sdk ./gradlew --no-daemon -Pandroid.aapt2FromMavenOverride=/data/data/com.termux/files/usr/bin/aapt2 :composeApp:desktopTest :composeApp:assembleDebug
cargo test --locked --manifest-path rust/Cargo.toml --features amtx-native/penumbra-desktop,amtx-native/penumbra-android
```

## Historical portable-only Windows release before bundled-tools fixes — 2026-12-16

The current requirement is one directly runnable EXE, without setup or MSI.
The regression build above supersedes this earlier portable build.
The earlier successful installer run below remains historical evidence and
is not a portable-release validation result.

- Removed installer target formats; Windows builds use `createReleaseDistributable` and a native self-contained EXE wrapper. The private JVM and app expand automatically into a content-specific per-user LocalAppData cache, with cached-file hash verification. No application installation or Java setup is required.
- Removed the preinstalled WiX requirement; Compose still downloads internal WiX tooling while creating the app image. Desktop ADB/Fastboot still use installed platform tools; physical USB access still needs the existing driver association.
- Enabled ProGuard release shrinking/optimization with JNI/callback keep rules and omitted debug attributes. Rust release uses no debug information, debug stripping, thin LTO and one codegen unit; panic unwinding is retained. The Compose jlink runtime is already stripped of debugging data, headers, commands and manuals.
- Configuration check passed: `./gradlew --no-daemon :composeApp:tasks --all` (`build/portable-release-tasks.log`), confirming `createReleaseDistributable` and `proguardReleaseJars`, with installer tasks absent.
- Windows run `49794951507` succeeded at commit `7db854edbda5d07ea768ef15aaeec99206fd9b15`: 20 Rust tests, desktop JVM/JNI tests, shrunk-release JNI smoke (128 concurrent calls), portable packaging and WinUSB notices passed.
- Portable EXE is **39,040,512 bytes**. Concurrent fresh extraction, complete cache hashes, immutable reuse, Unicode/space paths, two real app launches for 15 seconds without a system JDK on PATH, and corruption rejection/restoration passed. Artifact: https://github.com/Binkans38/Amt-X/actions/runs/49794951507/artifacts/16998741528 (14 days).
- No Windows EXE/artifact was downloaded into Termux. Run metadata and text logs were inspected; full hashes remain in runner manifests. Evidence: `docs/WINDOWS_BUILD_VERIFICATION.md`. Interactive GUI, child-exit assertion after wrapper kill, interrupted extraction/read-only location and physical USB results remain unverified.

## Windows installers verified — 2026-12-16

This result supersedes earlier statements that Windows builds were unavailable.
Existing work remains intact; the root still has no Git metadata. An isolated
source checkout in `build/github-windows` was pushed to the explicitly requested
private repository, https://github.com/Binkans38/Amt-X.

- Windows Actions run `49789914782` succeeded at commit `5656d44b37e14426afba00204dda200e4632038d`.
- Windows x64 Rust tests: **20 passed**. Desktop JVM/JNI tests: **228 passed**, zero failures/errors/skips.
- Native WinUSB DLL, desktop app image, EXE and MSI packaging passed. Packaged app stayed running for 15 seconds with empty stdout/stderr; interactive GUI and installer behavior remain unverified.
- Historical installer hashes and run evidence are recorded in `docs/WINDOWS_BUILD_VERIFICATION.md`. Installer downloads are absent from the current workspace; current delivery is the portable EXE above.
- Fixed native notice provenance for flattened vendor checkouts using `vendor/penumbra/UPSTREAM_REVISION`; Python compilation and actual Windows notice validation passed.
- Source review found desktop MediaTek discovery may classify an explicitly filtered BROM as Preloader and selects the first matching VID. Recorded in `docs/WINDOWS_USB.md`; physical compatibility is not established by build success.
- Remaining: interactive Windows installation, physical ADB/Fastboot/WinUSB/MediaTek validation and Android ART/SAF/USB lifecycle validation. No physical readback, write or erase result is claimed.

## Current verified toolkit upgrade — 2026-12-16

This section supersedes the earlier build hashes and transient-session descriptions below.

- Preserved existing sources and the vendor's original four-file external-transport patch. Root still has no Git metadata; comparisons use `build/toolkit-baseline/` snapshots, with reviewed diffs in `build/toolkit-{ui,android,desktop}.diff`. Vendor `git diff --check` passes.
- Shared Android/desktop interface now uses violet/ice-blue colors, connection preparation followed by Open toolkit, common information/partition inventories, locked/slot state and a compact reviewed ADB/Fastboot command console. Connect waits for attachment/restart. Android requests USB permission and ADB host-key authorization; Fastboot is a responsive handshake rather than authentication bypass. Available commands depend on device firmware.
- Single and scatter writes support exact, A, B and both slots using observed pairs or positive slot declarations. Shared partitions are written once; duplicate scatter targets are rejected. Android Fastboot now normalizes one slot suffix before `has-slot` queries and probes possible counterparts when declarations are unavailable; only positive size replies enter the inventory. This final Android fix compiled and packaged but still needs device testing.
- MediaTek Connect retains one DA session for partition listing, image writes, readback and typed raw erase. Rust workers serialize operations and invalidate on failure or PGPT/SGPT mutation; UI requires reconnect. Scatter plans reject mixed GPT/data writes. Callback reentry rejects before acquiring the operation lock. Android cancellation waits for active native work, avoids starting canceled queued work, and closes idle sessions on activity disposal. Desktop disconnects on ordinary idle window close.
- Windows native builds select nusb 0.2.7 native WinUSB, without rusb/libusb1-sys/serialport in the resolved Windows graph. Correct WinUSB driver association and device-interface GUIDs are still required. No filter/toolkit is installed. References and setup limits: `docs/WINDOWS_USB.md`.
- Added original AX microchip icon artwork, Android density/adaptive resources, desktop window icon and Windows ICO packaging. Artwork regeneration uses Pillow only as a development tool.
- Combined Gradle verification passed: **228 JVM tests, zero failures/errors/skips**, Android debug APK and host desktop distributable (`build/toolkit-final-build.log`). Combined Rust tests passed **20 tests: 17 engine + 3 native** (`build/toolkit-rust-tests.log`). Android-only native `cargo check` passed (`build/toolkit-android-check.log`). Python build/icon scripts compile.
- Final Android rebuild after the slot-discovery correction passed (`build/toolkit-android-windows-build.log`). The same run requested `:composeApp:packageExe`, which was **SKIPPED on this Android/Termux host**; build success does not represent a Windows EXE. No Windows installer was produced.
- Final APK audit passed ZIP CRC, v2 debug signature, native-library staged equality, 16 KiB ELF/ZIP alignment, no host RPATH, system-only dependencies, 12 transient/retained Android JNI exports and backend/license notices. Desktop JAR/distribution library, notices and icon match staged files. Extracted APK library passed parser smoke with 128 concurrent calls and **nine scripted JNI tests** under Termux JVM `-Xcheck:jni`; no ART or hardware success is implied. Log: `build/toolkit-artifact-audit.log`.
- APK: `composeApp/build/outputs/apk/debug/composeApp-debug.apk`. SHA-256: `953aeb6bc5ca5de1d6acb6056079a664022cbc5a7900f0af7c5f2982c28b4871`.
- APK native library SHA-256: `2b25e46faa7bd93181a529b103f57dd6d8e286f9b0dc10f9ed9372bc68ae75ff`.
- Added `tools/build_windows.ps1` to validate Windows x64 prerequisites, run locked Rust/desktop JNI tests, build EXE/MSI, reject absent/stale artifacts and record hashes/transcript. Whitespace/source review passed; PowerShell execution remains unverified because no Windows/PowerShell runner is available here. Windows needs JDK 21, MSVC/Rust x64, Python, Git, Android SDK platform 36 and WiX 3. No root remote is configured to dispatch CI.
- Remaining: actual Windows DLL/EXE/MSI build and launch; Android ART/SAF/USB permission/lifecycle behavior; physical ADB/Fastboot and BROM/preloader/DA workflows on both platforms, retained-session upload reuse, readback hashes, disposable writes and raw erase. Automatic Android DA USB reenumeration and safe native transfer cancellation remain unsupported. Reproducible procedures are in `docs/NATIVE_ENGINE.md` and `docs/PLATFORM_VALIDATION.md`.

Final Android rebuild/Windows-task check (with the same SDK environment as below):

```sh
./gradlew --no-daemon -Pandroid.aapt2FromMavenOverride=/data/data/com.termux/files/usr/bin/aapt2 :composeApp:assembleDebug :composeApp:packageExe
```

Native Windows build command, to run on a Windows x64 host:

```powershell
powershell -ExecutionPolicy Bypass -File tools/build_windows.ps1
```

## Framework milestones

- [x] Define Android and JVM desktop Compose Multiplatform targets with a responsive dark Material 3 navigation shell.
- [x] Add Rust engine workspace and typed job/image/device models.
- [x] Integrate the local Rust scatter engine through JNI on Android and desktop, with Gradle native build/packaging tasks and no duplicate Kotlin parser.
- [x] Check the Android native library architecture, API-26 NDK linkage, 16 KB ELF load alignment, system dependencies and removal of host RPATH.
- [ ] Validate the JNI engine under Android ART on physical devices/API levels and as a Windows DLL.
- [x] Add conservative scatter metadata parsing and filename matching, including traversal rejection.
- [x] Add Android SAF and desktop folder catalog scanning with bounded file/manifest counts; report matched, missing, and duplicate image names explicitly.
- [x] Add Android USB Host discovery, explicit permission request, and open-device adapter; wire discovery and per-device permission action into Android UI. USB devices remain listed while permission is pending.
- [x] Add PATH-aware desktop ADB/Fastboot connector with injectable runner and Windows .exe lookup; wire device refresh into the desktop UI.
- [x] Add device-scoped desktop ADB reboot and reboot-to-bootloader UI actions with NUL/blank ID checks and argument-vector tests.
- [x] Add guarded desktop Fastboot single-partition writing: explicit connected target, partition-name validation, existing image-file check, and confirmation dialog.
- [x] Build Android debug APK at composeApp/build/outputs/apk/debug/composeApp-debug.apk; validate its debug signature and ZIP archive.
- [x] Document architecture and external source review status.
- [x] Add Android Storage Access Framework image selection and desktop native image selection. Android reads are granted persistently.
- [x] Add Android USB Fastboot interface discovery and a bounded single-partition download/flash transport with explicit OS permission, image-size checks, response handling, and confirmed UI writes. Hardware compatibility remains unverified.
- [x] Add Android USB ADB interface detection and permission-gated, app-scoped 2048-bit host keys with RSA challenge signing and ADB public-key payload generation. Private key material is held in AndroidKeyStore.
- [x] Add the shared bounded ADB frame codec and transfer-boundary-aware USB framing with payload checksum, length, command magic, and zero-length packet handling.
- [x] Add ADB CNXN/AUTH negotiation, device banner parsing, authorized-device discovery, and reboot/reboot-to-bootloader streams with output drain and explicit “completion not verified” status.
- [ ] Physical Android ADB authentication and reboot workflow validation (USB hardware unavailable). TLS-only ADB peers are reported as unsupported.
- [x] Add scatter row selection and a validated, ordered Fastboot batch plan for matched images. All selected images preflight before the first write; execution stops on failure.
- [x] Keep one flash job at app scope so progress, result, and the bounded activity log survive navigation to Jobs & logs.
- [x] Integrate the vendored Penumbra core for BROM/preloader identification and DA-mode operations. Windows selects nusb native WinUSB; other desktop hosts select libusb. The upstream app, serial and exploit backends remain disabled.
- [x] Add desktop Download Agent and optional authentication-file selection, bounded file reads, Penumbra DA-mode partition discovery, strict versioned partition-response validation and UI listing.
- [x] Add a confirmed desktop single-partition image write with current-table partition lookup, image-to-partition size preflight, streamed data and JNI progress callbacks. The UI warns that this direct path is not slot aware.
- [x] Add desktop Penumbra full-partition readback to an exclusively created file with exact-length checks, sync and partial-file cleanup; expose raw full-partition erase with a typed partition-name confirmation. Serialize MTK UI operations and prevent navigation during transfers.
- [x] Integrate permission-gated Android USB Host Penumbra callbacks and DA partition discovery/write/readback/raw-erase workflows. Raw erase is explicitly distinct from filesystem format.
- [ ] Provide safe cancellation where upstream permits it; current native work retains resources through coroutine cancellation and blocks ordinary navigation while busy.
- [ ] Verify Windows desktop package on a Windows host.
- [ ] Add Windows and Android hardware-in-loop validation.

## Source review

- Penumbra: source checked out under vendor/penumbra for audit. AGPL-3.0-or-later. Windows links native WinUSB through nusb; other desktop hosts use libusb. The upstream app, serial and exploit features stay disabled. Android uses a caller-supplied USB Host transport without libusb; local vendor changes are recorded in docs/PENUMBRA_PATCHES.md. Generated native notices include Penumbra's source license and provenance.
- MtkClientAndroid: Android USB Host and UI workflow reference; bundled Python engine is GPLv3 per project documentation. No code copied yet.
- libusb: non-Windows desktop backend; LGPL-2.1. Windows uses native WinUSB through nusb, and Android uses native USB Host callbacks.
- 80bee-app: ADB app workflow reference; GPL-3.0. No code copied yet.

## Checks

- [x] Earlier Rust baseline: cargo test --manifest-path rust/Cargo.toml (5 tests; generated malformed parser and filename safety cases).
- [x] Earlier baseline: ./gradlew --no-daemon :composeApp:desktopTest (16 tests passed; 620 generated ADB/Fastboot rows, 256 partition mappings, 768 malformed scatter inputs, 288 filename safety cases, plus USB and connector argument/error/path cases).
- [x] ANDROID_HOME and ANDROID_SDK_ROOT set to the Termux SDK; :composeApp:desktopTest :composeApp:createDistributable :composeApp:assembleDebug all succeeded in the final build.
- [x] Native integration build: desktopTest (190 parameterized and ordinary tests), createDistributable and assembleDebug succeeded with the Termux SDK and aapt2 override. Desktop tests run with -Xcheck:jni and load the packaged Rust library. The generated desktop distribution is for this Termux ARM64 host and is not a Windows MSI/EXE.
- [x] cargo test --locked --manifest-path rust/Cargo.toml (9 tests passed after native parser integration).
- [x] Extracted the APK ARM64 library and ran tools/NativeSmoke.java with -Xcheck:jni: API version, exact scatter output, invalid UTF-8, oversized/null arrays and 128 concurrent calls passed. This is Termux JVM verification, not Android ART or USB hardware validation.
- [x] Package native dependency notices in the APK assets and desktop JAR. Supplement omitted jni-sys-macros license texts from its exact published source commit, recorded under third_party/native. The wider app license audit remains pending.
- [x] Final native integration artifacts: APK ZIP integrity, v2 debug signature, 16 KB ZIP alignment for packaged shared libraries, desktop native resource and license notices verified. The APK-extracted JNI smoke test passed again after the final packaging build.
- [x] Desktop Penumbra-enabled native library builds and stages successfully; generated notices include active libusb/Penumbra dependency licenses. Device operations remain untested on hardware.
- [x] Historical parser-only Android build after Penumbra desktop integration: `:composeApp:desktopTest` passed all 191 tests, `:composeApp:assembleDebug` and `:composeApp:createDistributable` completed. That APK contained no Penumbra code; the Android MediaTek continuation below supersedes it.
- [x] Penumbra partition-discovery validation: `:composeApp:desktopTest` passed all 193 tests and `:composeApp:assembleDebug` succeeded after strict malformed-response checks were added. `cargo test --locked --manifest-path rust/Cargo.toml` passed all 9 Rust tests, and the Penumbra-enabled host `cargo check` succeeded. No MediaTek USB hardware was connected, so on-device discovery remains unverified.
- [x] Confirmed desktop Penumbra write validation: native Rust target/size guard tests pass; Penumbra-enabled `cargo test` passed 10 tests; `:composeApp:desktopTest`, `:composeApp:assembleDebug`, and `:composeApp:createDistributable` all succeeded. JNI invalid-target handling is exercised without hardware. No physical MediaTek write was attempted.
- [x] APK package metadata inspected with Termux aapt2 dump badging: package dev.amtx.app, version 0.1.0, min SDK 26, target SDK 36.
- [ ] AndroidKeyStore ADB key generation and USB ADB session behavior need Android device/emulator verification; this environment has no attached ADB devices.
- [ ] Windows package build and hardware tests (Windows host unavailable here).

## Current readback and erase verification

- Native read/write/raw-erase wrappers share bounded JNI input, progress and exception handling. Native target names are validated before file or USB access. Readback and erase use the exact matched GPT geometry to avoid upstream case-insensitive name/slot fallback.
- `cargo test --locked --manifest-path rust/Cargo.toml --features amtx-native/penumbra-desktop`: 12 tests passed. Readback file tests verify no overwrite, removal of failed output, exact byte length and successful persistence. Default-feature `cargo check` passed.
- Recovered baseline combined Gradle desktop tests (198), Android debug APK and desktop distributable verification passed. Subsequent readback guard tests passed (14 Rust tests). No physical USB readback or erase has been performed.

## Android MediaTek continuation

- Root has no `.git` metadata; Git status/diff are available only for the vendored Penumbra checkout. Existing source and artifacts were preserved. Vendor patch provenance is in `docs/PENUMBRA_PATCHES.md`.
- Added bounded synchronous Rust `MtkPort` callbacks over an already-open Android USB Host connection. Explicit permission, one supported device, default alternate setting and unambiguous bulk/control interfaces are required; all connection paths release resources.
- DA operations share Rust implementation with desktop. Android SAF input bounds are 64 MiB DA / 16 MiB auth; images stage into private cache, and readback uses a new private file plus checked SAF export. Fresh partition size cannot exceed the cached capacity bound. Existing or externally changed backup documents are preserved before export.
- Android Back/rotation are blocked and the screen stays on while busy. Native work finishes within owned resource scope even after coroutine cancellation. Process death/detach remain recovery cases; safe protocol cancellation is not exposed.
- Final integration verification and reproducible commands are recorded below; they supersede the interim 205 JVM tests and Kotlin-only compile.
- No Android ART, Windows DLL/package, physical DA upload, readback, write or erase result is claimed. Remaining procedures are in `docs/PLATFORM_VALIDATION.md`.

## Verified continuation — 2026-12-16

- Final combined Gradle run succeeded after all source changes: **207 JVM tests, zero failures/errors/skips**, Android debug APK and host desktop distributable. Desktop tests use `-Xcheck:jni`. Log: `build/android-da-release-check.log` (despite the log name, the Android task is `assembleDebug`).
- Final combined Rust tests passed **18 tests: 15 engine + 3 native timeout regressions**. Android-only native `cargo check` passed. Logs: `build/android-mtk-timeout-tests.log`, `build/android-mtk-timeout-check.log`. Isolated external-only engine tests passed **14 tests** in `build/android-da-verified-external.log`.
- Readback guards cover exclusive output creation, partial-file removal, exact length, oversized agent output, strict fresh partition geometry and cached-capacity limits. Read/erase use exact current GPT offsets and storage sections; write retains the upstream named-partition protocol after strict fresh-table preflight.
- Corrected Android sparse-image timeout compatibility: upstream requests five minutes, while the original adapter rejected more than ten seconds. Logical waits now allow five minutes with individual callbacks capped at ten seconds, deadline-bounded read polling and no retry of failed writes. Shared UI text now describes Android and desktop USB transport accurately.
- APK audit passed ZIP CRC integrity, v2 debug signature, 16 KiB ELF load alignment, no host RPATH, `libc.so`/`libdl.so` dependencies only, all five Android MediaTek JNI exports, Android backend/license notices and equality with the staged native library. All packaged native libraries are uncompressed and their ZIP local-header data offsets are aligned to 16 KiB. SDK `zipalign` itself cannot run here because it is x86_64; offsets were inspected directly. Desktop JAR/distributable native resource and license notices match the staged host library.
- The APK-extracted Android-only native library passed `tools/NativeSmoke.java` (including 128 concurrent parses) and **all seven existing scripted MediaTek JNI tests**, using `-Xcheck:jni` on the Termux JVM. These exercise identification and failure boundaries, not a successful physical DA/storage session. Audit and exact JUnit command: `build/android-da-artifact-audit.log`; reproducible procedure: `docs/NATIVE_ENGINE.md`.
- APK: `composeApp/build/outputs/apk/debug/composeApp-debug.apk`. SHA-256: `beb5e9177683cb4f5d75a9ea39310579313014880caeee7df665fae402ba25eb`.
- APK ARM64 Rust library SHA-256: `1135f2b6df6214bcd1221b17fb06c1a1429e99a60f2352e9b030eb36e212ebc5`.
- Source/diff audit: root still has no Git metadata. Reviewed available continuation snapshots and current implementations; vendored Penumbra diff is confined to four external-transport/backend-export files and `git diff --check` passes. No existing work was reset or reverted.
- Remaining validation: Windows DLL/MSI/EXE build and execution; Android ART/SAF/lifecycle and USB permission behavior on device; physical BROM/preloader/DA identification, upload, readback/hash comparison, disposable writes and typed raw erase on both platforms. Automatic Android USB reenumeration and safe protocol cancellation remain unsupported. Procedures and required evidence are in `docs/PLATFORM_VALIDATION.md`.

Commands (project root, JDK 21.0.13.1 / Rust 1.100.1 on Termux ARM64):

```sh
export ANDROID_HOME=/data/data/com.termux/files/usr/opt/android-sdk
export ANDROID_SDK_ROOT=/data/data/com.termux/files/usr/opt/android-sdk
cargo test --locked --manifest-path rust/Cargo.toml --features amtx-native/penumbra-desktop,amtx-native/penumbra-android
cargo test --locked --manifest-path rust/Cargo.toml -p amtx-engine --no-default-features --features penumbra-external
cargo check --locked --manifest-path rust/Cargo.toml -p amtx-native --no-default-features --features penumbra-android
./gradlew --no-daemon -Pandroid.aapt2FromMavenOverride=/data/data/com.termux/files/usr/bin/aapt2 :composeApp:desktopTest :composeApp:assembleDebug :composeApp:createDistributable
python3 -m py_compile tools/build_native.py
git -C vendor/penumbra diff --check
```
