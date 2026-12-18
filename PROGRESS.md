# Amt-X — graphite/copper workbench and runtime audit

## Current status — 2026-12-17

- [x] **Requested one-hour multidimensional stress campaign completed before publication.** Environment clock window: `2026-12-16 20:48:07–21:49:16 UTC` (one hour one minute nine seconds through final evidence collection; publication preparation continued afterward). Three parallel specialists covered native Penumbra, Fastboot/large files and platform lifecycle/storage; coordinator covered integration and packaged-library checks. The earlier UI/remediation checkpoint `0022781` is preserved. This source update uses the existing private-main portable Windows EXE workflow; publication revision and remote confirmation are recorded in `build/stress-campaign-publication-receipt.txt` locally. No Windows build-success claim is inferred from source publication.
- [x] Graphite/copper design implemented for shared Android/Windows workspaces; fetched partition selection, slot controls, connection ownership and retained drafts preserved.
- [x] Three parallel workers completed implementation and independent source reviews; the UI checkpoint passed Android assembly, 249 desktop tests and APK-library JNI/packaging checks.
- [x] P-01–P-16 and G1–G6 reverified against current source before remediation; reproduced defects, source concerns and missing coverage are classified separately below.
- [x] Narrow P-15 controller-completion and P-10 desktop output-drain diagnostic fixes implemented after an observed failing regression run.
- [x] Latest Android assembly and **284 desktop tests / 31 suites** passed (`build/stress-20261216/gradle-verified-final.log`), followed by APK packaging/signature/alignment/stripping checks, twelve APK-library JNI tests and concurrent/packet smoke checks (`artifact-final.log`). Historical 261-test checkpoint remains recorded below.
- [ ] Android/Windows rendered UI, Android ART/USB/SAF, Windows WinUSB/COM/portable runtime and physical differential transfer validation.

**Open device issue:** the reported MediaTek boot-read timeout remains unresolved and unattributed. Passing connection, scripted protocols or JNI tests does not prove a correct physical read/flash/erase. The UI phase preserved native protocols; the later stress campaign below reproduces and repairs selected shared protocol defects.

Detailed current evidence starts with “One-hour multidimensional campaign”; earlier phase evidence is under “Graphite/copper implementation verification,” “Current-source audit verification” and “Reproduced-defect remediation” below. Earlier campaigns and their artifact identities are preserved as historical evidence; their read-only/build limitations apply to those campaigns, not to the later fresh build results.

## Force Fastboot implementation and verification — 2026-12-17

- [x] Implemented the explicit preloader-to-Fastboot handshake for Android CDC USB and Windows COM transports. Both send `FASTBOOT`, require the exact `READYTOO` response, enforce a 90-second deadline, support cancellation, and release transport resources.
- [x] Android debug APK assembly and desktop suite passed: **296 tests passed**. APK: `composeApp/build/outputs/apk/debug/amt_x_test_11.apk` (**13,735,268 bytes**, SHA-256 `c71ed7c532fd0983d39e735f6c1064bfbc1f9858c583dcc13144448877db81e9`).
- [ ] Physical Android CDC/USB and Windows COM handshake validation remains open; source/build success does not certify device-specific preloader behavior.

## UI cosmetic follow-up — 2026-12-17 (build deferred)

**User scope:** presentation changes for both Android and Windows; preserve working features and flashing logic. Do not build or publish yet; another requested feature is still to follow.

- [x] Investigated current shared source, root Git limitation, clean publication checkout (`740bcc8`), current differences and existing workflow documentation before editing. Root source is authoritative; the newer Windows-success evidence in this document is preserved.
- [x] Three parallel specialists investigated display grouping, header contrast and safe motion/independent review. One later scatter follow-up worker was rate-limited; the coordinator implemented that bounded-list change and the reviewer checked its actual diff.
- [x] Fixed header foreground: the top title had no explicit color and the bare background container did not supply a theme foreground. Shared theme now supplies readable content color; header explicitly uses `onBackground`. Lifted the existing graphite/copper illustration contrast without changing the global palette.
- [x] Replaced Next/Previous pagination with bounded, internally scrolling partition panels. MediaTek overview, flash and backup/erase use the same selectable inventory presentation. Firmware/scatter mappings also scroll within their own panels; manifest entries and checkboxes remain separate and unchanged.
- [x] Confirmed, unambiguous `_a`/`_b` pairs appear once under the base name; selecting the row retains a real fetched member. Slot chips select actual A/B records; existing flash both-slot expansion remains available. Backup/erase still operate on one exact selected partition. Single suffixes, duplicate/ambiguous records and literal base-name collisions retain their original names rather than hiding real targets. Search matches the base and concrete slot names. No synthetic partition names are passed to operations.
- [x] Removed settings explanatory platform prose; component names and actual engine version/status remain.
- [x] Added restrained selection-color and single-tree entrance motion for shared navigation/toolkits. No `Crossfade`/`AnimatedContent` retaining outgoing transport owners; no additional detection loops. Existing busy gates, callbacks and ownership remain.
- [x] Static verification and independent actual-diff review completed: platform/domain/engine/transport source bytes match the last published checkout; existing read/erase/flash/connect/command call sites retained; no UI pagination remains; all new lazy lists have finite height bounds; whitespace/conflict-marker checks pass. Source snapshots retained locally under `build/ui-cosmetic-baseline`. This is source evidence, not a compiled or rendered validation claim.
- [ ] Build, compiled tests and Android/Windows rendered validation intentionally deferred by user. No APK/EXE built, CI triggered, source published or Windows artifact downloaded for this change. Validate nested scrolling, slot selection, small screens/font scaling, motion cancellation/reduced-motion behavior and settings/header rendering when the next feature is ready for a combined build.

## ADB reconnect and authorization follow-up — 2026-12-17 (build deferred)

**User reproduced:** ADB remains “connecting” on both Android and Windows. Scope is the ADB/Fastboot connection page and ADB support only; MediaTek workflows and utilities are explicitly excluded. The user also requested applying the Oppo Sans font present in the project root.

- [x] Compared shared UI, Android USB ADB, and Windows host ADB implementations with the preserved publication checkout before changes. Confirmed Windows already launches a private loopback ADB daemon and waits for host-command completion; no evidence supports changing its server flags or claiming a reproduced daemon defect.
- [x] Replaced shared inline connection polling with a state-aware workflow: unauthorized, offline, no-permissions, and sideload devices wait without attempting shell inspection; Android USB permission precedes inspection; only a successful inspection opens the toolkit; ADB authorization races return to discovery; cancellation propagates; inspection busy state is released in `finally`; Fastboot inspection remains on its existing path. Stop remains available while inspection is active.
- [x] Fixed the stale-selection trap where a selected device disappeared and one replacement remained: the device chooser is shown when the preferred identifier is absent. Added six common coroutine workflow tests for discovery states, permission order/denial, authorization retry, genuine inspection failure, cancellation, selection replacement, and Fastboot continuation.
- [x] Windows parser now accepts headerless first-device rows and recognizes rescue state. Successful `getprop` inspection can refresh stale discovery authorization; partition listing remains optional and uses stderr-suppressed fallback. Added desktop inspection regression cases. No Windows daemon implementation changed.
- [x] Android ADB USB operations now share a 60-second cancellation/detach-aware deadline across authentication and transfers. Reads poll the same queued `UsbRequest` after timeout instead of issuing a new transfer that could lose partially consumed bytes; writes do not retry ambiguous failed transfers. Property inspection is required, while bounded partition inventory failure is recorded as a note and does not discard device information.
- [x] Independent source review approved the shared workflow and tests; it found and prompted the stale preferred-device chooser repair. The upstream MTKAuthBypassQT repository was reviewed through all 10 reachable commits: it contains no Force Fastboot action. Its `FASTBOOT` constants are unused and its visible reboot action enters META mode; neither is a valid substitute. Implementation of that separate action remains blocked on the actual source/revision that contains it.
- [ ] Android USB request lifecycle, timeout, detachment and physical device behavior remain unverified on hardware. Windows and Android builds/tests are intentionally not run in this continuation. Common tests and desktop inspection tests are source additions only until a build is authorized. User-facing cross-platform ADB behavior is not claimed verified.
- [ ] Oppo Sans resource loading and typography wiring are being checked; the root variable font is 4.9 MB and no adjacent font license/provenance file was found. Validate rendering and packaged size on both targets before marking complete.

**Force Fastboot follow-up:** the implementation previously blocked on locating a valid protocol source is now present for Android CDC and Windows COM. Its build verification is recorded above; physical device validation is still open.

## Windows Actions failure follow-up — 2026-12-17

- [x] Inspected failed private-main run [49913612737](https://github.com/Binkans38/Amt-X/actions/runs/49913612737), revision `b8a0e6e`, using authenticated GitHub CLI. Two independent specialists checked the failure against actual source; the lifecycle specialist inspected XML reports in memory without downloading an executable.
- [x] **Exact cause:** `ProcessHostCommandStressTest.collectsSlowSmallOutputThroughNormalEof` hardcoded LF in its expected output, while its real Windows `println` child emitted CRLF. The XML contains all sixteen lines: expected 38 bytes, actual 54 bytes. Production output capture intentionally preserves child bytes. This is a test portability defect, not evidence of broken transport or output draining.
- [x] Windows executed **284 JVM tests: 283 passed, one failed**, zero errors/skips. All sixteen lifecycle/individual-write/scatter regressions passed. Windows package-staging tests, 37 engine tests, seven native tests and release DLL compilation passed before Gradle stopped. Portable packaging, bundled Fastboot differential and launch verification were not reached in this run.
- [x] Corrected the expected output to use the platform line separator. Added a separate real-child regression that explicitly requests LF and CRLF via a JVM argument and requires exact preserved output for both. No production code or test gate was removed or relaxed.
- [x] Final local desktop suite: **285 tests / 31 suites passed**, zero failures/errors/skips; `build/windows-newline-fix-desktop.log`, Gradle 2m 2s. Independent actual-patch review passed. Corrective source publication uses the existing private-main portable EXE workflow. Exact revision/remote confirmation is recorded locally in `build/windows-newline-fix-publication-receipt.txt`. The replacement Windows run still has to execute; no EXE success is inferred from the repair.

## Windows TCP gate failure follow-up — 2026-12-17

- [x] Inspected failed run [49974572979](https://github.com/Binkans38/Amt-X/actions/runs/49974572979), revision `edc9fa9`. The earlier newline correction passed on Windows: desktop tests and `createReleaseDistributable` completed (`BUILD SUCCESSFUL in 12m 24s`), as did 37 engine and seven native tests. Failure moved to the bundled Fastboot loopback gate, before JNI smoke/portable packaging/launch.
- [x] **Exact cause:** after the peer fully received the download and sent intentional `FAILdownload rejected`, Windows Fastboot correctly exited 1 without flashing, then closed TCP with `ConnectionResetError(10054)`. The peer incorrectly treated that terminal teardown as a protocol failure. Two independent specialists confirmed the source/log path; a real local TCP abortive-close reproduction produced the equivalent reset (104).
- [x] Test harness accepts reset only after a successfully sent intentional terminal download/flash FAIL, with zero bytes received at the next command boundary. Resets before rejection, during handshake/header/payload and after success remain errors. Commands after terminal FAIL are still recorded and rejected. Truncated EOF now fails instead of being silently accepted; incomplete peer-thread termination cannot report success.
- [x] Added 13 fault-injected socket/lifecycle regression tests, run by the Windows build before expensive compilation. Baseline execution reproduced nine failing assertions across the initial ten test methods; final 13 pass (`build/fastboot-tcp-shutdown-baseline-red.log`, `build/windows-reset-fix-tests-final.log`). Independent review and two real local socket terminal-FAIL/reset cases passed. No production transport/flashing code changed; no checks disabled.
- [x] Strengthened both intentional-failure differential cases to require a completed rejection, exact received payload and the expected rejection message, preventing unrelated early exits from passing. Full installed-host Fastboot differential: six cases / 102 checks passed (`build/windows-reset-fix-tcp-final/results.json`); portable staging: two tests passed (`build/windows-reset-fix-staging.log`). This local Fastboot is 37.0.1, not Windows bundled 37.0.3.
- [x] Independent downstream review found no additional concrete blocker; launcher, portable verifier and release JNI probe are unchanged from the last successful Windows revision. Source review does not replace Windows execution.
- [x] Replacement Windows run [49978470748](https://github.com/Binkans38/Amt-X/actions/runs/49978470748), revision `740bcc81223151ea3ce15556ff17868e4e941c7b`, **passed end to end**: 13 socket regressions, 37 engine/seven native tests, desktop tests/release distributable, bundled Fastboot 37.0.3 six cases / 102 checks, shrunk JNI smoke, single EXE packaging and portable extraction/cache/Unicode/concurrent launch verification. EXE size **44,134,400 bytes**; artifact `Amt-X-windows-portable-x64` uploaded. Full logs retained locally at `build/windows-reset-fix-action-success.log`. No EXE downloaded; interactive GUI/physical USB validation remains separate. Publication/run details are recorded locally in `build/windows-reset-fix-publication-receipt.txt`.

## One-hour multidimensional campaign — 2026-12-17

**Completed minimum one-hour investigation/implementation/verification window before publication.** Environment UTC start: `2026-12-16 20:48:07`; the clock was rechecked after `21:48:07`. This is an engineering window, not one hour of uninterrupted device transfers. Three simultaneous specialists cover native DA protocols, Fastboot wire/large-file behavior, and application lifecycle/storage; the coordinator integrates fixes, tests the packaged JNI library, reviews Windows packaging and maintains this record. The environment supports four active agents including the coordinator. Official source comparisons use the recorded Penumbra base `7eb337f1f76685c41ff2b09044637b1300e12e76`, narrow DA1 timeout update `ce1d4a9c05bd96730aceacd182517313d0e1ca83`, and AOSP Fastboot `a3b721a32242006b59cb12bd62c9133632af3a2d`.

### Reproductions and current repairs

- [x] **P-02, XML false completion:** strict peers reproduced successful END before any download and duplicate DOWNLOAD-FILE acceptance. Named writes now require exactly one download of the declared image size before END; duplicate downloads fail before replaying the image.
- [x] **P-03, XML lifetime validation:** strict peers reproduced command-substring/non-OK completion acceptance. Parsed command elements must match START/END exactly; END requires explicit OK. START without a result and resumed START timeout remain accepted. Initial native RED: five failures / thirteen controls passed, `build/stress-20261216-native-initial-red.log`.
- [x] **P-05, delayed DA1 initialization:** a strict delayed-init peer reproduced the short-timeout regression. The narrow official update retains the long timeout through hardware setup/SyncSignal, restoring the normal timeout afterward, including invalid sync. This is unrelated evidence to the reported later boot-read timeout.
- [x] **P-16, selected-file shortening:** XML transcript reproduced synthesized zero padding and false write completion. Production `ExactImageReader` now rejects premature EOF before the generic padding helper can fabricate bytes, and verifies consumption/final source length. Fragmented/erroring reader tests and a real file truncated after its first chunk cover the engine guard. The shared upstream padding helper remains unchanged for its other contracts. Same-size mutation, post-consumption shrinkage and rollback after device writes are not solved. Protocol strict-source peers and the production wrapper are tested separately, not as a complete successful retained DA session.
- [x] **P-01 partial repair, excessive download allocation:** tiny image + `usize::MAX` negotiated packet reproduced capacity overflow. XML/XFlash allocate `min(image, packet)`, verified by two focused regressions (`build/stress-20261217-bounded-chunk-{red,green}.log`). Unbounded incoming Flow/Message frames remain open; this does not establish an absolute memory ceiling.
- [x] **Large-chunk checksum overflow:** a legal 16,843,010-byte all-FF XFlash chunk reproduced u32 overflow in a diagnostic build (`build/stress-20261217-checksum-red.log`). Wrapping accumulation now matches a wide independent 16-bit checksum oracle, exact transmitted bytes, ACKs and progress.
- [x] **Fastboot long progress streams:** actual compiled Android transfer helpers rejected otherwise valid long INFO/TEXT streams under fixed intermediate-reply limits. Those limits and the progressing exchange's fixed wall-clock cutoff are replaced by progress draining with per-read inactivity bounds. The asynchronous exchange checks coroutine cancellation; synchronous transfer helpers do not cooperatively cancel mid-write. A peer emitting valid progress forever can still retain ownership indefinitely. Terminal replies and failure gates are still required. Inventory inspection retains its separate timeout. Synchronous public flash cancellation drains the active transfer before surfacing cancellation; there is no new mid-write abort/retry behavior.
- [x] **Fastboot captured-output bound:** actual compiled helpers reproduced 131,523 bytes from malformed UTF-8 terminal output and 163,509 bytes from newline separators, exceeding the intended 128 KiB bound. Retention now counts UTF-8 bytes and separators, reserves terminal/marker space and drains all progress even when no more text is retained. REDs: `build/stress-20261216/fastboot-wire-final-red` and `fastboot-wire-newline-red`.
- [x] **MTK both-slot preflight:** a 768-byte image with 1024-byte A / 512-byte B targets previously wrote A before B validation failed. All real, unique selected targets are now prevalidated before the first write. Five deterministic individual-write tests cover zero-write rejection and ordering.
- [x] **Duplicate scatter confirmation:** invoking the production confirmation twice before recomposition queued duplicate work. The review is now consumed synchronously and busy/stale callbacks reject admission. Three actual compiled callback tests cover queued duplicate, consumed review and parent-busy rejection. This is headless callback testing, not a rendered Compose interaction.
- [x] **MTK ownership before cleanup:** a real desktop connector seeded with a sentinel live handle rejected an existing read destination before native operation entry, while the UI released its ownership. Error/GPT/disconnect paths now await NonCancellable cleanup before clearing inventory. Failed cleanup retains ownership and blocks toolkit operations until explicit Disconnect succeeds. No automatic replay/reconnect was added. Initial-connect finalization independently attempts session/detection cleanup, preserves original errors, retains ownership with empty inventory and exposes Disconnect retry. Eight cleanup tests cover suspension, cancellation, original/cleanup errors, successful adoption and explicit retry. The initial-connect cleanup branch was identified by source review and tested with deterministic helpers; it was not a physical failure reproduction.
- [x] **Windows staging identity/memory:** source mutation after copying reproduced a manifest describing source bytes rather than staged bytes. Manifest size/hash now use the staged payload; hashing uses bounded 1 MiB reads. Two regression tests and an independent six-size boundary check passed. The Windows build script runs these tests and the exact bundled Fastboot loopback differential before packaging.

### Executed evidence and exact boundaries

| Verification | Fresh result | Scope / limits |
| --- | --- | --- |
| Rust engine/native/vendor matrix | **71 passed:** 37 engine, 7 Android-native framing, 27 real vendor protocol tests; zero failures/ignored | `build/stress-20261217-native-complete-final.log`. Includes 189 XML source/chunk/progress combinations, synthetic successful XFlash streaming beyond 4 GiB, 16 MiB checksum case, near-u64 geometry rejection, and real temporary-file truncation. The final vendor suite including the streamed 4 GiB case took 53.19 s. No USB/storage device is involved. |
| Actual compiled Android Fastboot wire/public/compatibility helpers | **192 scenarios / 437 checks passed** | `build/stress-20261216/fastboot-wire-artifact-final` (fresh after final Android compilation): private 105/197, public 27/80, compatibility 60/160. Includes 4 GiB−1 streaming without image allocation, exact DATA/EOF/FAIL ordering, progress, malformed UTF-8 retention and cancellation semantics. Android APIs are JVM shims; no ART/controller. |
| Installed host Fastboot TCP differential | **6 cases / 96 checks passed** | `build/stress-20261216-fastboot-tcp-final/results.json` (repeated after adding the 10-second version-probe bound). Installed `37.0.1-android-tools`, not Windows bundled 37.0.3. Raw 256 KiB and encoded ~128 KiB / expanded 8 GiB sparse fixtures re-sparsified under a 64 KiB target limit; independent decoder checks exact RAW extents/bytes. INFO 64/129 and download/flash FAIL tested. No USB or 8 GiB allocation. |
| Portable staging | **2 tests passed**, independent six-size boundary review passed | `build/stress-20261216/windows-staging-green.log`, `build/stress-20261217-package-independent-review.log`. Does not run MSVC, Cabinet or the EXE. |
| Earlier packaged-library constrained-heap soak | **1200.018 s**, 2,852,034 scatter cases, 44,565 scripted Identify probes, 2,852,034 invalid-handle checks; zero errors | `build/stress-20261216/jni-apk-soak.log`; two workers, `-Xcheck:jni -Xmx96m`, deterministic seeds. Uses the earlier native hash `074de93a…`; repetitions do not add DA-write or hardware coverage. This earlier run is preserved separately from the final-library result below. |
| Final packaged-library constrained-heap soak | **1200.011 s**, 2,846,380 scatter cases, 44,475 scripted Identify probes, 2,846,380 invalid-handle checks; zero errors | `build/stress-20261216/jni-final-soak.log`; two workers, `-Xcheck:jni -Xmx96m`, seed base `0x2026121651a7`. Uses final native SHA-256 `7dd8348467a1da9820bc21215c4f4155a665cd86fc6ed7538d6706f644f36042`, identical to the APK. JNI/generated metadata/scripted callbacks only; no ART, physical USB, successful DA storage session or Windows execution. Workload counters are not distinct unit-test counts. |

The combined Gradle run at `build/stress-20261216/gradle-final.log` compiled Android but failed 3 of 280 desktop tests. All three failures were the new scatter reflection fixture passing an inferred Function1 where the actual capture expects Function0, verified in bytecode. An explicitly typed `() -> Unit` fixture property fixes that mismatch. The next run exposed swapped same-erasure `MutableState` captures (pending list passed as busy Boolean); bytecode confirmed busy precedes pending. Correcting the fixture made all three focused tests pass, followed by the full 284-test suite. These are test-fixture defects, not production defects. An earlier build compiled tests while a worker's new helper was not yet in main classes; that timing failure is retained in `gradle-first.log`. Source ownership was stable for the final successful run.

Latest APK: `composeApp/build/outputs/apk/debug/composeApp-debug.apk`, **15,330,922 bytes**, SHA-256 `24a137224e2850faf00d9d274eb27e9fb1cdcbecc9b94a3908f8abd3bdd1a204`. Its actual native library is **2,158,144 bytes**, SHA-256 `7dd8348467a1da9820bc21215c4f4155a665cd86fc6ed7538d6706f644f36042`; exact match to staged release library. Native dependencies are only libc/libdl/libm, no debug sections or RPATH. Both APK native libraries are stored uncompressed with 16 KiB aligned data. APK Signature Scheme v2 verification passed. The APK uses a debug application signature; native code is release/stripped. No release Android signing identity is claimed.

Reproducible commands (SDK override is specific to this Termux environment):

```sh
cargo test --locked --manifest-path rust/Cargo.toml \
  -p amtx-engine -p amtx-native -p penumbra-mtk --lib \
  --features amtx-native/penumbra-desktop,amtx-native/penumbra-android
ANDROID_HOME=/data/data/com.termux/files/usr/opt/android-sdk \
ANDROID_SDK_ROOT=/data/data/com.termux/files/usr/opt/android-sdk \
./gradlew --no-daemon -Pkotlin.incremental=false \
  -Pandroid.aapt2FromMavenOverride=/data/data/com.termux/files/usr/bin/aapt2 \
  :composeApp:assembleDebug :composeApp:desktopTest
python tools/testing/fastboot-wire-audit/run.py \
  --sdk /data/data/com.termux/files/usr/opt/android-sdk \
  --report-dir build/stress-20261216/fastboot-wire-final-green
python tools/testing/fastboot-tcp-audit/differential.py --fastboot "$(command -v fastboot)"
python -B tools/windows-portable/test_package.py
java -Xcheck:jni -Xmx96m \
  -cp build/stress-20261216:composeApp/build/libs/composeApp-desktop.jar \
  RuntimeBoundaryStress \
  "$PWD/composeApp/build/generated/rustAndroid/arm64-v8a/libamtx_native.so" 1200 2
```

Compile the final soak harness with `javac -cp composeApp/build/libs/composeApp-desktop.jar -d build/stress-20261216 tools/AndroidMtkPacketSmoke.java tools/RuntimeBoundaryStress.java`. Its logical fixtures and reproducible seeds are in the durable Java source. Local logs are not claimed to be published artifacts.

### P-01–P-16 and G1–G6 disposition after this campaign

| Finding | Current disposition |
| --- | --- |
| P-01 | Partial download-allocation repair reproduced/tested; incoming Flow/Message allocations remain source concerns without OOM reproduction. |
| P-02 / P-03 / P-05 | Reproduced and repaired with strict protocol/time-policy regressions. Physical DA compatibility pending. |
| P-04 | Open successful full init/auth/EMI/DA2/GPT/retained-storage coverage gap. |
| P-06 | Android DA reenumeration/persisted session restore unsupported. |
| P-07 | Existing cleared callback exceptions and native NonCancellable semantics remain. Cleanup tests improve UI ownership proof, not all retained-worker race/latency coverage. |
| P-08 | Android Fastboot max-download-size/resparsification and expanded sparse-capacity preflight remain absent. Desktop official-tool behavior tested over host TCP; no Android parity claim. |
| P-09 | Fixed finite progress-reply limits and captured-output overflow with actual compiled helper tests. Long progressing transfers intentionally continue; inactivity/cancellation semantics are tested, physical latency is not. |
| P-10 | Earlier actionable drain-error repair retained; new real-JVM child cases verify 8 MiB pipe draining with bounded retained output, gradual output and direct-child timeout/termination. Windows execution and full descendant cleanup remain open. |
| P-11 | ART/UsbManager/SAF/Windows-driver environment gaps remain. |
| P-12 | Conservative Android 64-byte command limit remains, versus the inspected official 4096-byte command allowance. |
| P-13 | Negative Android USB callbacks still map to generic Timeout; the physical report cannot be attributed from that string alone. |
| P-14 | Amt-X bounded raw-offset versus official named read path still needs same-device differential evidence. |
| P-15 | Earlier job-completion admission repair retained and covered by the desktop suite. |
| P-16 | Selected-file engine guard reproduced/tested; global padding semantics and concurrent same-size mutation remain unchanged. |

G1 full-session peer and G6 physical differential remain open. G2 now has substantially deeper strict protocol, geometry, EOF, checksum, progress and lifecycle coverage. A new XFlash named-write success/failure pair verifies exact packets and failed EndDlInfo propagation after full payload/100% progress (`build/stress-20261217-xflash-final-completion.log`). Unbounded incoming frames and complete successful retained flows remain untested. G3 still requires Android ART/USB/SAF. G4 adds real-child and packaging-source checks plus a new Windows bundled-Fastboot gate, but this environment does not execute the current EXE/MSVC/WinUSB/COM. G5 now has compiled Android wire helpers and official host TCP coverage; bootloader/fastbootd physical USB and Android resparsification remain open.

Independent review found a source-only desktop error-retention edge: a secondary JNI/registry failure during close could replace an earlier exception. Ordinary native operation errors mark the session closed before returning and subsequent close succeeds. Existing hooks cannot faithfully force the exceptional close branch; no speculative connector change or reproduced-incident claim is made. The reader final-probe regression now verifies finite Interrupted retry followed by EOF, and exact preservation of an I/O failure without extra reads (`build/stress-20261217-image-final-probe.log`); it is included in the final 71-test matrix. A fully integrated successful production file-wrapper-to-retained-DA-write path remains a coverage gap.

**The reported physical boot-read timeout remains unresolved and unattributed.** No physical writes/erases or Windows runtime operations were performed during this campaign. The source changes are shared by Android/Windows where applicable; neither a full-hour campaign nor large synthetic byte counts certify every device.


## Deep Penumbra runtime audit — original independent campaign

Requested scope: compare the actual official [shomykohai/penumbra source](https://github.com/shomykohai/penumbra) with Amt-X stage by stage, execute available regression/stress tests, and identify missing or improper implementation on Android and Windows. Three parallel specialists cover native protocols, Android/JNI lifecycle, and upstream/Windows/Fastboot parity. Application code is not edited by this audit. The user's later request to record progress authorizes this document update only; the UI refactor in the other chat remains separate.

**Evidence boundary:** this checkout has no usable root Git metadata. Existing executable artifacts are tested directly, without Cargo, Gradle, application rebuilds, device writes, or generated on-disk fixtures. The original campaign used existing test binaries only; the follow-up below additionally compiled Java test harnesses in anonymous memory. File-writing test cases are deliberately excluded. These are fresh executions against existing artifacts, not a fresh build of every current source file. `App.kt` is newer than the compiled desktop test classes. Inspected Rust sources are older than the native test executable, but timestamps alone do not establish source identity. Physical Android/ART/USB, Windows DLL/WinUSB/COM, and official Antumbra hardware comparison remain unexecuted. This audit does not certify all components or exact physical runtime equivalence.

### Verified official baseline and artifact identity

- Official repository owner is `shomykohai`; the manifest identifies `Shomy <git@itssho.my>`. Local vendor pin is [`7eb337f1f76685c41ff2b09044637b1300e12e76`](https://github.com/shomykohai/penumbra/commit/7eb337f1f76685c41ff2b09044637b1300e12e76), “core(xflash): Fix hang on some DAs due to patching.”
- An independent GitHub-tree/blob comparison found **419 upstream files identical, seven modified, zero missing**. Modified files: `core/Cargo.toml`, `core/src/da/mod.rs`, XFlash/XML `protocol.rs`, `core/src/lib.rs`, `core/src/port/backend/mod.rs`, and `core/src/port/mod.rs`. Additional source: `UPSTREAM_REVISION` and `core/src/da/transfer_tests.rs`. Generated target contents are excluded. This verifies provenance, not behavioral equivalence.
- Current official main observed during research is [`ce1d4a9c05bd96730aceacd182517313d0e1ca83`](https://github.com/shomykohai/penumbra/commit/ce1d4a9c05bd96730aceacd182517313d0e1ca83), “core(xflash): Allow hw to init for longer.” It retains the longer timeout through hardware initialization/SyncSignal. Amt-X's pinned source restores the shorter timeout immediately after the DA1 sync byte (`vendor/penumbra/core/src/da/xflash/protocol.rs:242`), before SetupHwInitParams at line 269. This is an unapplied upstream compatibility change requiring a delayed-init regression; it is not evidence for the later boot-read timeout's cause.
- Tested APK: `composeApp/build/outputs/apk/debug/composeApp-debug.apk`, **15,331,130 bytes**, SHA-256 `d639579ae9385fbba30557550ab4a88ad7a3f3beb3606794092a134112ac73f3`. ZIP CRC check passed freshly.
- APK `lib/arm64-v8a/libamtx_native.so`: **2,158,352 bytes**, SHA-256 `074de93a1bcd2642f2929fff55e959cbde29c10b7c92d8ce3123751270dc87ee`. This matches the existing extracted library used for JNI runs. Both APK native libraries are ARM64 ELF, stored uncompressed, with ZIP data offsets aligned to 16 KiB. The Amt-X library needs only `libdl.so`, `libm.so`, and `libc.so`.
- All **22** Kotlin external method names have matching exported JNI symbols, with no missing or extra bindings. This is a symbol-name check, not proof that every JNI signature/branch executed.
- Existing desktop JAR SHA-256: `4c35b30a3c745641b42e1dc867dc5013a0e649e124de871edae978996d2352b9`.
- Rust native test executable SHA-256: `2b7760879d3350c2dd95266610c5ce63a18af03acdde89bab554cf2a0a98f39c`; engine: `0d62486918740c2d373038a916601588ed9d7e1d9896fdab2d521deaf62abdbc`; vendor protocol: `44fc74a407c2ca1c0c8c20931af9c735155545bab4561c244e9673586a350e79`.
- Browser access was rejected by the tool. Official repository/commit/tree evidence was retrieved read-only through Python HTTP requests by the upstream specialist. No remote application was modified.

### Fresh test evidence

| Executed suite | Fresh result | What it actually establishes |
| --- | --- | --- |
| Vendored real XFlash/XML protocol loops | **1,313 passes: 13 cases × 101** | Baseline plus 100 shuffled repetitions. Strict in-memory scripted wire peers exercise real transfer methods; no DA upload, USB controller or device storage. |
| Android native framing/deadline helpers | **707 passes: 7 cases × 101** | Baseline plus 100 shuffled repetitions. Packet/ACK receive boundaries, partial writes, buffering, inactivity/deadline handling and transport failures; no actual Android USB callbacks. |
| Engine memory-only allowlist | 22/22 passed | Validation, signer/backend policy and session guard cases. Seven cases were initially excluded: two write files and five memory-only geometry cases were conservatively omitted. The follow-up executes those five. |
| APK-library JUnit/JNI | **2,121 passes: 21 cases × 101** | AndroidMtkTransportTest (8), MtkSessionNativeTest (4), NativeEngineTest (9), under `-Xcheck:jni`; no JNI warnings/stderr. Successful retained DA storage operations are absent. |
| Existing NativeSmoke | Passed | API/parser/boundaries, invalid UTF-8/null/oversize and 128 concurrent parser calls; no physical connect. |
| Existing AndroidMtkPacketSmoke | **101 runs passed** | 1,212 valid endpoint/fragment combinations, 404 invalid endpoint sizes rejected, and 101 progressing-frame checks longer than one second, through actual JNI and scripted Java callbacks. Counted separately from JUnit/Rust cases. |
| Shared domain + ADB matrix | **188/188 cases per run, 25 runs, 4,700 case executions passed** | Thirteen suites: connection ownership, scatter parser/matching, MTK response parsers, permission policy, toolkit slots, ADB framing/session/message, device parsing and 128 ADB negotiation combinations. Suite order shuffled with seeds 12017–12041. Elapsed 25.428 s; no stderr. These are repeated cases, not 4,700 unique scenarios. |
| Fastboot response parser and flash planner | **909 passes: 9 cases × 101** | FastbootResponseTest (4) and FastbootFlashPlanTest (5). Baseline 0.422 s; 900-case repeated JUnit run 2.695 s / 3.986 s wall. Deterministic memory-only parser/planner tests, not Fastboot USB or subprocess execution. |

**Total: 9,772 passing Rust/JUnit case invocations, zero test failures**: 1,313 + 707 + 22 + 2,121 + 4,700 + 909. Baselines are already included in each repeat total. Separate smoke checks above are not added to that number. Repetitions are not unique scenarios or additional hardware coverage.

Native/vendor stress used seeds 2026121700–2026121799, shuffling alphabetical `--list` test names in Python and running each `--exact` in a fresh process. The two campaigns ran concurrently: native 16.837 s, vendor 11.835 s, combined wall 16.854 s. Stable libtest rejected its built-in shuffle option before running tests; that rejected invocation contributes zero cases. JNI stress ran 100 additional rounds in 169.18 s with three bounded runners and six suite-order permutations; each round launched fresh JVMs for JUnit and packet smoke. All 200 additional JVMs exited successfully, with empty stderr and no JNI warnings. These are repeated loading/boundary checks, not a same-process leak soak or 100 retained hardware sessions. An earlier Fastboot run with lost output is excluded from all totals.

The 13 executed vendor regressions are in `vendor/penumbra/core/src/da/transfer_tests.rs`. Each was invoked 101 times, including its baseline:

| Exact test name | Covered behavior |
| --- | --- |
| `xflash_multichunk_read_and_following_transfer_preserve_ack_boundaries` | Multi-chunk raw read and following transfer ACK boundaries. |
| `xflash_download_sends_exact_per_chunk_checksums_and_rejects_error_status` | Download chunk/checksum transcript and failing status. |
| `xflash_read_timeout_does_not_ack_missing_data_or_report_completion` | No ACK or completion after missing payload timeout. |
| `xflash_progress_tracks_erase_ticks_and_rejects_failed_completion` | Erase progress interpretation and failing completion status; not the full raw erase command sequence. |
| `xml_raw_read_uses_exact_geometry_and_completes_lifetime` | Raw read geometry, bytes, command lifetime and required acknowledgements. |
| `xml_named_write_runs_download_handshake_then_checks_final_result` | Named download handshake and final-result failure, including full progress before failure. |
| `xml_erase_runs_progress_and_requires_final_success` | Raw erase/progress flow and required successful final result. |
| `xml_read_must_not_succeed_when_final_da_acknowledgement_is_missing` | Missing final command completion is a failure. |
| `xml_command_start_still_accepts_resume_timeout_but_end_does_not` | Resume-compatible START timeout is distinct from required END. |
| `xflash_short_status_is_rejected_without_panicking` | Short status payload returns an error. |
| `xflash_rejects_zero_negotiated_packet_lengths_before_transfer_loop` | Zero negotiated lengths rejected before transfer. |
| `xml_rejects_zero_packet_length_before_sending_empty_download_chunks` | Zero download packet length rejected without empty-chunk loop. |
| `xflash_direct_download_rejects_zero_chunk_without_consuming_or_sending_data` | Zero direct chunk rejected before consuming/sending payload. |

### Runtime path comparison, one stage at a time

| Component/stage | Official execution | Amt-X implementation and evidence gap |
| --- | --- | --- |
| DA/auth/preloader inputs | Official CLI/TUI supply bytes to DeviceBuilder; TUI parses DA/preloader before discovery. | Shared engine validates DA/auth byte limits, parses optional preloader, and forwards all three inputs. Existing boundary tests pass; compatible DA selection, real EMI and valid auth interaction still need hardware/full-session peers. |
| Feature selection | Official application enables local keyring, exploits and platform transports. | Engine explicitly enables upstream `localslakeyring` and `exploits`. Android external transport is separate from desktop backends; Windows additionally selects serial. Feature parity does not prove device compatibility or universal signer support. |
| Discovery/identity | TUI uses Auto discovery and probes presence while idle; CLI can persist location/device metadata. | Windows uses known-ID native USB then COM fallback; Android selects permission-gated bulk interfaces. Multiple devices, detach/replacement and stale identity need runtime verification. No persisted CLI DA-state restore exists. |
| Android permission/CDC | Official host transports do not implement Android UsbManager. | Amt-X-specific transport must claim/release interfaces and configure CDC. Common permission policy tests cannot exercise BroadcastReceiver, attachment grant, actual control transfers, or OEM permission behavior. |
| BROM/preloader handshake | DeviceBuilder -> build -> Device::init, target/security/hardware queries. | Same core methods are called (`rust/engine/src/penumbra.rs:125`). Scripted JNI Identify covers only a subset, not successful full initialization on each chip. |
| BROM auth/SLA | Upstream authentication and local signer dispatch. | Delegated unchanged, with limited supported keys and stage-specific errors. Auth data is not a signer. Real supported/unsupported signer challenges and automatic compatibility branches remain hardware-dependent. |
| DA compatibility/EMI | Core matches DA entries, selects XFlash/XML, loads DA1, initializes RAM and DA2, applies enabled upstream handling. | Delegated; V3 remains unsupported upstream. Current 13 wire tests instantiate ready protocols and bypass this entire path. New upstream delayed-init timeout behavior is not integrated. |
| DA SLA/extensions | XFlash/XML have different stage placement and optional extension paths. | Shared upstream methods/features are enabled, but no inspected test proves successful real DA-SLA or extension setup through Android/JNI or Windows. |
| Reenumeration | Upstream has optional reconnect support and CLI persisted-state reinit. | Android explicitly errors on reenumerate; automatic permission-aware reconnect/continuation is absent. Feature is disabled. A known unsupported path must not be described as validated. |
| GPT/storage inventory | Device::partitions caches inventory and attempts boot-control discovery. | Engine rejects empty/oversized tables and unsafe operation geometry, but cached inventory is not re-read for every operation. Full storage/security/boot-control details are not exposed. Successful full-GPT JNI sessions remain untested. |
| Retained worker | Official TUI retains Device and periodically checks presence. | Amt-X serial worker owns DA/auth lifetimes, rejects callback reentry and invalidates on error or GPT mutation. No idle physical-presence probe equivalent is visible in the worker; unplug may be discovered at the next I/O. Tests construct guards rather than successful lifecycle/race scenarios. |
| Named write | Upstream protocol write_partition; DA consumes original image bytes. | Amt-X validates actual target and sparse expanded geometry before calling upstream. Success still depends on upstream completion semantics; no independent readback verifier is built into the tested command. |
| Readback | Core partition/raw-offset reads to writer. | Amt-X uses exact partition geometry, bounded output and exclusive file creation, then exact-size/flush/sync. Disk tests were intentionally not rerun; physical SHA-256 correctness and Android SAF persistence remain unverified. |
| Erase | Upstream supports raw-offset erase and partition formatting. | Amt-X uses full-partition raw-offset erase, which is distinct from filesystem format. Scripted protocol loops pass; physical erased-media semantics are unverified. |
| Scatter | Official protocol scatter has image hooks and policy/options. | Amt-X parses manifests and runs ordered named writes, with target checks. This is partial scatter parity. No atomic rollback exists; an early successful write remains if a later write fails. |
| Completion/progress | Core callbacks and official activity/events feed operator feedback. | Amt-X JNI forwards progress but clears callback exceptions (`rust/native/src/mtk_session.rs:148`). A callback exception cannot be assumed to cancel wire I/O. Activity/device-log setup from official CLI/TUI is not fully forwarded. |
| Cancel/disconnect | Official worker Shutdown powers off; operations have action-specific behavior. | Amt-X closes the port; MTK shutdown/reboot commands are absent. Android uses NonCancellable native sections and waits before resource release. A 10-second callback cap is not a 10-second cancellation/operation bound. |
| Windows delivery | Native backend and application run on Windows. | These fresh tests run on ARM64 Android/Termux. No Windows EXE/DLL startup, WinUSB claim, COM transfer, driver fallback or portable-cache behavior was executed. Existing driver bindings remain untouched. |

### Every registered official command: exposure and semantic differences

The pinned official [CLI registry](https://github.com/shomykohai/penumbra/blob/7eb337f1f76685c41ff2b09044637b1300e12e76/app/src/cli/mod.rs) contains **29 device commands and one offline command**. Amt-X's retained MTK worker exposes only `List`, `Write`, `Read`, `Erase`, `Close` (`rust/engine/src/penumbra/session.rs:17–23`). The table inventories every registered command, not every internal function. “Missing” means absent from the Amt-X MTK boundary, even when its implementation exists in the vendored core. Scope gaps are not automatically defects.

Official command paths below are relative to `vendor/penumbra/app/src/cli/commands/`.

| Official command | Official call / source evidence | Amt-X capability |
| --- | --- | --- |
| Download | `device/download.rs:74`, `write_partition` | Closest match: named write, with additional target/sparse-capacity checks. |
| Upload | `device/upload.rs:63`, `read_partition` | Readback exposed, but uses different raw-offset protocol path. |
| Format | `device/format.rs:53`, `erase_partition` | Missing; raw erase is not named formatting. |
| WriteFlash | `device/writeflash.rs:67`, `write_flash` | Distinct raw write mode missing; Amt-X uses named write. |
| ReadFlash | `device/readflash.rs:62`, `read_partition` | Despite its name, official command uses named read; Amt-X uses raw-offset read. |
| WriteOffset | `device/writeoffset.rs:66`, `write_offset` | No arbitrary address/length interface. |
| ReadOffset | `device/readoffset.rs:65`, `read_offset` | Primitive used internally for exact selected partition geometry only. |
| Erase | `device/erase.rs:53`, `erase_flash` | Comparable raw full-partition erase through `erase_offset`. |
| EraseOffset | `device/eraseoffset.rs:57`, `erase_offset` | Primitive used internally; arbitrary address/length interface absent. |
| WriteAll | `device/writeall.rs:114`, repeated `write_partition` | Selected/scatter batch writing is a subset; equivalent directory command absent. |
| ReadAll | `device/readall.rs:65`, partition iteration | Individual readback exists; equivalent batch-read native command absent. |
| Scatter | `device/scatter.rs:68`, `flash_scatter` | Partial: Amt-X parses/matches and performs ordered named writes; no native scatter command. |
| Seccfg | `device/seccfg.rs:49,57`, lock/unlock | Missing. |
| Pgpt | `device/pgpt.rs:40`, `partitions` | List exposes name/address/size; official storage Section output at lines 45–50 is absent. |
| Peek | `device/peek.rs:61`, memory read | Missing. |
| Poke | `device/poke.rs:68`, memory write | Missing. |
| Peek32 | `device/peek32.rs:44`, register read | Missing. |
| Poke32 | `device/poke32.rs:47`, register write | Missing. |
| Rpmb | `device/rpmb.rs:80,102`, read/write/erase/auth/info | Missing. |
| Shutdown | `device/shutdown.rs:35` | Missing in MTK; host disconnect is a different operation. |
| Reboot | `device/reboot.rs:62` | Missing in MTK; ADB/Fastboot reboot does not supply this capability. |
| XFlash | `device/xflash.rs:60–74`, V5 RscFlash | Missing. |
| StorageInfo | `device/storageinfo.rs:36`, type/sizes/regions/CID/GP/RPMB | Partial partition geometry only; dedicated storage inspection absent. |
| SetActiveSlot | `device/setslot.rs:61,75`, boot control and misc write | Missing in MTK; selecting suffixed partitions does not change active slot. |
| GetActiveSlot | `device/getslot.rs:39`, boot control | Explicit MTK query missing. |
| Keys | `device/keys.rs:46–53`, fuse reads and key derivation | Missing. |
| Efuse | `device/efuse.rs:67,100`, read/write | Missing. |
| Crash | `device/crash.rs:47,51`, dummy DA and BROM reenumeration | Missing. |
| BootPl | `device/bootpl.rs:96–101`, exploit/send/jump | Explicit command missing; automatic recovery during connect is separate. |
| PatchDa | `cli/patchda.rs:64–99`, offline patch/export | Missing; automatic connect-time patching is not a patched-DA export workflow. |

The named/raw distinction was independently checked in `vendor/penumbra/core/src/device.rs`: `write_flash` forwards address/size/section at line 745; `write_partition` forwards name/encoded size at line 984; `read_offset` forwards address/size/section at line 837; `read_partition` forwards the name at line 1028. Readback comparison must identify which operation the official tool actually executed.

Windows backend parity is partial. Official Auto tries **nusb → libusb → serial**, where compiled (`vendor/penumbra/core/src/port/mod.rs:128–148`). Amt-X enables **nusb → native COM** (`rust/engine/src/penumbra.rs:466–480`, `rust/engine/Cargo.toml:13,23–24`), with no libusb backend on this path and no CLI VID/PID/backend override. Amt-X continues fallback on discovery/open errors; official Auto propagates discovery errors but can continue after an open failure. Both stop selecting backends once a port is returned: neither inspected path establishes automatic retry on another backend after handshake/DA failure. These are source-confirmed compatibility differences, not Windows test results.

Official CLI restores persisted matching DA state through `reinit` (`app/src/cli/helpers/device.rs:46–85`); Amt-X always performs fresh `init`/`enter_da_mode` when connecting. Official TUI connects DeviceActivity and publishes DevInfoData (`app/src/pages/device/worker.rs:151–184`), polls presence every second (188–198), and can keep a still-attached session after an operation error (216–225). Amt-X lacks equivalent stage/log forwarding and idle probing, and deliberately closes after any error or GPT mutation. Those recovery policies differ without establishing that the conservative close policy is wrong. Official prompt cancellation is not evidence of safe mid-flash abort.

### Findings: missing and improper behavior

Priorities below are audit priorities, not claims of reproduced device failures. “Source-observed” means the control flow was inspected; it is distinct from an adversarial executable reproducer or hardware trace.

| ID / priority | Finding and evidence | Classification / required next proof |
| --- | --- | --- |
| P-01 / high | XFlash and XML `read_data` convert peer frame length and allocate `vec![0; len]` without an upper bound (`xflash/protocol.rs:464`, `xml/protocol.rs:668`). XML download also allocates the peer's nonzero packet_length (`xml/protocol.rs:401`). Numeric conversion and zero rejection do not bound allocation. | Source-observed upstream-inherited robustness gap. A malformed peer can request excessive memory. No OOM experiment was run. Add bounded-frame tests at limit-1/limit/limit+1 and reject before allocation. |
| P-02 / high | XML named-write loop accepts a response containing CMD:END plus result OK and exits, without requiring any DOWNLOAD-FILE branch or cumulative sent-byte count (`xml/flash.rs:158–199`). | Source-observed upstream-inherited permissive completion. An early successful END can produce a success return with no image download. Needs a strict early-END executable regression; no device incident is attributed to it. |
| P-03 / high | XML lifetime checks reject literal `<result>ERR</result>` and search for CMD:START/END anywhere in the data; they do not require an exact command element or explicit OK result (`xml/protocol.rs:199–216`). | Source-observed upstream-inherited weak message validation. Add command-in-message, missing result, FAIL/non-OK result and malformed XML cases. Check compatibility before tightening the schema. Accepting a timeout instead of the final CMD:END is already repaired/tested locally. |
| P-04 / high | Full successful builder/init/DA1/EMI/DA2/auth/GPT/retained storage path has no inspected end-to-end test. Vendor tests create ready protocols; JNI Identify peers implement only identification. | Confirmed coverage gap explaining why green isolated tests cannot certify runtime. Build an independently specified stateful peer and then compare real hardware with official Antumbra. |
| P-05 / high | Current upstream includes a longer XFlash hardware-init timeout absent from the pin. | Confirmed upstream difference. Reproduce delayed initialization against both revisions with identical inputs. Do not merge unrelated upstream changes during the UI refactor. |
| P-06 / medium | Android cannot automatically continue a DA session across USB reenumeration; CLI persisted DA restore is absent. | Confirmed unsupported integration behavior, not a newly reproduced regression. Verify explicit failure and clean reconnect; future support needs new-attachment permission and device identity checks. |
| P-07 / medium | Progress callback exceptions are cleared; cancellation waits for native completion. Continuing positive reads reset inactivity timing after DA entry, which has no remaining phase deadline. | Confirmed semantics with untested latency/resource consequences. Test slow-progress peers, callback exceptions/reentry, canceled queued operations, close races and reconnect. No infinite-loop or leak is claimed from inspection alone. |
| P-08 / medium | Android Fastboot sends one complete encoded DATA download, without max-download-size/resparse handling or expanded sparse-geometry preflight (`AndroidUsbHost.kt:655–675`). Desktop delegates to platform-tools. | Confirmed platform capability difference. Oversized/sparse image behavior requires real transfer tests; parser/planning tests do not cover it. |
| P-09 / medium | Android Fastboot acknowledgement helpers allow 64 intermediate replies, each with a 30-second USB call (`AndroidUsbHost.kt:813–841`). The separate 60-second exchange guard does not cover these helper loops. | Source-derived responsiveness risk, approximately 32 minutes in a slow-INFO case. Needs elapsed-time/cancellation regression; not an observed hang. |
| P-10 / medium | Desktop output-drain test uses a memory stream; runner argument/preflight tests use fake HostCommandRunner. | Confirmed coverage gap for actual child process termination/output pipes, including a descendant keeping stdout open. Need real controlled child tests on Windows and a supported host. |
| P-11 / medium | No inspected tests exercise Android ART, UsbManager, real USB detach/grants/control transfers, SAF providers, or Windows native drivers. | Environment and coverage limit. Existing compiled Kotlin/JNI code on Termux is not a substitute. |
| P-12 / low | Application Fastboot command limit is 64 bytes; current official protocol permits up to 4096-byte commands and 256-byte responses. | Conservative application restriction, not a current protocol requirement. Verify documentation and byte-boundary behavior against the [official AOSP protocol](https://android.googlesource.com/platform/system/core/+/refs/heads/main/fastboot/README.md). |
| P-13 / high | Every negative Android USB callback result maps to `Error::Timeout` (`rust/native/src/android_mtk.rs:212–214`); callback Java exceptions are cleared/generalized at lines 268–279. | Confirmed diagnostic limitation. A reported timeout cannot distinguish peer delay from detach/controller/USB failure. Capture the original callback result, requested/returned byte counts, monotonic timing and stage in a targeted reproduction; no physical cause is established here. |
| P-14 / high | Official Upload and ReadFlash call named `read_partition`, but Amt-X calls `read_offset` with selected GPT address/size/kind (`rust/engine/src/penumbra.rs:393`). | Confirmed different protocol path, not proof that either is incorrect. A successful official named read alone does not certify Amt-X raw-offset read. Compare official named and raw-offset reads with Amt-X on identical inputs and verify exact byte counts/hashes. |

Source comparison of ten runtime files independently confirmed that Device, preloader protocol, XFlash/XML flash, three storage modules and native USB backend are byte-identical to the official pin. Only the two protocol files contain the local guard changes. Nine of those ten pinned files also match current main; only XFlash protocol has the newer DA1 timeout adjustment. P-01/P-02/P-03 are therefore inherited source weaknesses, not Amt-X-specific rewrite regressions, and remain in the inspected current upstream paths.

Two additional semantics matter to the test oracle. `BoundedReadback` caps writes after upstream framing, so it cannot prevent a preceding oversized frame allocation. Full byte progress also does not mean operation success: the existing XML named-write regression reaches full progress then receives a failing final result (`transfer_tests.rs:278–282`). Finally, storage discovery tries PGPT then SGPT and can add synthetic PGPT/SGPT recovery entries even when neither GPT parsed (`da/storage.rs:44–58`). A nonempty table must not automatically be interpreted as successful ordinary partition discovery; this can be intentional recovery behavior.

### Required advanced campaign and release gates

| Gate | Cases and oracle | Current state |
| --- | --- | --- |
| G1: Complete stateful DA peer | BROM/preloader -> auth -> DA1/EMI -> DA2 -> GPT -> two reads on one retained session -> close. Cover XFlash/XML and eMMC/UFS; independently specify expected bytes/ACKs. Assert one DA upload, exact offsets/sections, independent output hashes and no false completion. | Not implemented/executed by this read-only audit. Existing ready-protocol peers cover a subset. |
| G2: Fault at every boundary | Split/coalesce every header/body; short/zero/negative writes, timeout before final ACK, invalid checksum/status, early END, non-OK lifetime, oversize frame/packet, progress then stall, callback exception and unplug. Assert bounded memory/time, no failed-write replay, invalid session, resource cleanup and reconnect. | Existing 13+7 tests cover selected cases only. Untested cases remain open. |
| G3: Android lifecycle/storage | Grant/deny/detach during permission; stale grant, recycled path, two devices, CDC failures, background/rotation/cancel/close; provider unknown/changing size, revoked grant, full cache/destination and partial export. Assert correct stage/error, no unrelated deletion, no orphaned native session/interface/cache. | Common policy/JNI tests passed; ART/USB/SAF not executed. |
| G4: Windows native/portable | WinUSB success; absent/incompatible WinUSB -> native COM; both fail; no backend fallback after wire activity. Clean normal-user host without installed Java/PATH tools; Unicode path; concurrent portable startup/cache corruption; real child stalls/oversize output/pipe descendants. | Shared fallback policy tested; MSVC runtime/driver/packaged EXE execution pending. Do not monitor CI or download Windows EXE here. |
| G5: Fastboot wire path | Exact DATA size/short writes/EOF/FAIL at download and flash; slow INFO streams; bootloader vs fastbootd; A/B/logical partitions; max-download-size boundaries; sparse expanded capacity; detach and cancellation. Assert no flash before complete download OKAY and no success without flash OKAY. | Existing parser/plan tests only; platform-wire execution remains open. |
| G6: Physical differential | Exact APK/EXE hash, same device/SoC, boot mode, DA/auth/preloader hashes, driver/backend and cable. Run pinned official Antumbra separately from current-main candidate. Read boot twice and compare exact lengths/SHA-256 with official readback. On disposable hardware only, write/readback/erase with independent verification. | Requires attached hardware and Windows host. No physical write/erase was attempted. |

The following boundary vectors make the pending gates concrete. These are specified tests, **not additional executed results**. A future implementation may require source/test-file changes; none is made in this audit.

| Area | Exact vectors / sequence | Pass oracle |
| --- | --- | --- |
| DA1 init timing | Immediate 0xC0, then setup/status delays 999, 1001, 1500, 5000, 9999, 10001 ms, with controlled timing or explicit tolerance | Demonstrate pinned/current-main difference: one versus ten seconds per transport operation/inactivity during setup, not an aggregate DA1 deadline; restore one-second timeout after success and error. |
| XML completion | END/OK before download, after zero bytes, after partial bytes; marker inside unrelated text; missing result; FAIL; malformed XML | No success receipt without required payload and verified completion; progress is never the success oracle. |
| Frame/packet bounds | 0, 1, 3, 4, 11, 12, negotiated maximum, maximum+1, u32::MAX | Reject impossible/oversized lengths before allocation under controlled resource limits; no host OOM experiment. |
| Transfer chunk boundaries | 1, 3, 4, 511, 512, 513, 16383, 16384, 16385, 32767, 32768, 32769 bytes | Independently specified payload/checksum/ACK transcript; no skipped, repeated or invented bytes. |
| Read output limits | Announced partition size−1, exact size, size+1; last chunk overshoots by one | No extra disk write or short-read success; cleanup only the newly created partial output. |
| GPT/storage | 0/1/4096/4097 entries; duplicate names; zero/overflow geometry; invalid section; each combination of valid/corrupt PGPT and SGPT | Correct fallback; distinguish recovery-only entries from ordinary partitions; reject unsafe operation before any destructive command. |
| DA inputs | DA/auth/preloader allowed size−1/exact/+1; truncated stages; hardware/subcode/version mismatch; unsupported V3 | Deterministic failure at correct phase, no out-of-bounds panic or accidental later phase. |
| Session races | Write/write, write/read, write/close; callback reentry into all operations; error then queued command; PGPT/SGPT mutation then next command | Serialize wire traffic; reject reentry promptly; invalidate after errors/GPT mutation; no stale geometry or failed-write replay. |
| Registry/cleanup | Handles 0/negative/stale; configured session limit and limit+1; concurrent remove/close; worker panic/channel closure | No stale access, leaked worker or JNI unwind; failure reaches caller; open state clears. |
| Android callback values | −1/0/partial/full/overlength; throwing callback; absent method; partial write followed by error | Preserve meaningful cause; no pending JNI exception contamination, committed-byte replay or blind write retry. |
| Android packet/deadline | Endpoint sizes 8/16/32/64/512/1024; every header split and coalesced frame; progress beyond ten seconds; pauses just below/above idle deadline | Byte-perfect output; no ACK-boundary over-read; bounded handshake with inactivity semantics during DA transfers. |
| Android lifecycle | Permission race, detach/replacement, two same-ID devices, CDC failure, background/recreation/process death, cancellation/close during read/write | Correct device ownership; released interfaces/global refs/threads; meaningful error; no unsafe assumed mid-flash cancellation. |
| Android SAF | Unknown/changing provider length, revoked grant, destination full, partial copy, close/flush failure, source cache full | Native failure never presented as export success; existing destination preserved; final content/hash independently checked where provider supports it. |
| Windows backends | WinUSB success/no-match/open error; COM success/failure; protocol failure after open; suspend/hub loss/COM renumbering/second same-ID device | Fallback only at intended discovery boundary; no retry of destructive work; no wrong-device selection; handles released. |
| Fastboot transaction | DATA short/long/malformed, short write, EOF/FAIL at every phase, slow INFO, bootloader/fastbootd, A/B/logical targets, max-download and sparse-capacity edges | No flash before successful complete download; no operation success before final flash OKAY; bounded cancellation/time. |
| Real desktop child | Child stalls, stderr/stdout flood, child exits with descendant holding pipe, timeout/kill, Unicode argv/path | Bounded completion/output; correct exit/error; no orphaned process/pipe wait; execute on Windows as well as supported host. |
| Sustained state | Eight-hour retained read/list/connect-close soak; 24-hour mixed faults against disposable emulated storage | Stable memory/FD/JNI-reference/thread counts after warmup; zero incorrect receipts. Not equivalent to the fresh-process repeats executed above. |

### Reproducing the existing-artifact checks without a build

Run from the project root in this Termux environment. The executable identities above must match before comparing results. The following baseline recipe uses existing artifacts and cached dependencies only; it intentionally excludes disk-writing tests and physical devices. It is a reproducibility recipe, not a claim that the pending fault vectors have been implemented.

```sh
rust/target/debug/build/amtx-native/3d17a2f188bc6e0c/out/amtx_native-3d17a2f188bc6e0c --test-threads=1
rust/target/debug/build/penumbra-mtk/2f70db8b7d14c130/out/penumbra_mtk-2f70db8b7d14c130 --test-threads=1
rust/target/debug/build/amtx-engine/ef929c0f57e3d2da/out/amtx_engine-ef929c0f57e3d2da --test-threads=1 \
  --skip image_geometry:: \
  --skip penumbra::tests::readback_never_overwrites_and_cleans_partial_files \
  --skip penumbra::tests::readback_rejects_oversized_agent_output_before_it_reaches_disk
```

```sh
python -B - <<'PY'
from pathlib import Path
import os, subprocess
root = Path.cwd()
cache = root.parent / '.gradle/caches/modules-2/files-2.1'
versions = [('junit','4.13.2'), ('hamcrest-core','1.3'),
            ('kotlin-stdlib','2.3.0'), ('kotlin-test','2.3.0'),
            ('kotlin-test-junit','2.3.0'),
            ('kotlinx-coroutines-core-jvm','1.9.0'), ('annotations','23.0.0')]
deps = []
for name, version in versions:
    matches = sorted(cache.glob(f'*/{name}/{version}/*/{name}-{version}.jar'))
    assert len(matches) == 1, (name, matches)
    deps.append(str(matches[0]))
test = str(root / 'composeApp/build/classes/kotlin/desktop/test')
main = str(root / 'composeApp/build/classes/kotlin/desktop/main')
jar = str(root / 'composeApp/build/libs/composeApp-desktop.jar')
smoke = str(root / 'build/workflow-apk-smoke')
flags = ['java', '-XX:-UsePerfData', '-XX:-CreateCoredumpOnCrash']
cp = os.pathsep.join([test, jar] + deps)
jni = flags + ['-Xcheck:jni', '-Damtx.native.path=' + smoke + '/libamtx_native.so']
def run(args):
    subprocess.run(args, check=True, timeout=120)
run(jni + ['-cp', cp, 'org.junit.runner.JUnitCore'] + [
    'dev.amtx.platform.AndroidMtkTransportTest',
    'dev.amtx.platform.MtkSessionNativeTest',
    'dev.amtx.platform.NativeEngineTest'])
for name in ['NativeSmoke', 'AndroidMtkPacketSmoke']:
    run(jni + ['-cp', os.pathsep.join([smoke, jar]), name])
run(flags + ['-cp', os.pathsep.join([test, main] + deps),
    'org.junit.runner.JUnitCore', 'dev.amtx.domain.FastbootResponseTest',
    'dev.amtx.domain.FastbootFlashPlanTest'])
shared = ['dev.amtx.domain.' + name for name in [
    'ConnectionOwnershipTest', 'ScatterParserTest', 'AdbMessageTest',
    'PlatformDeviceParserTest', 'ToolkitModelsTest', 'AdbFramedTransportTest',
    'MtkPartitionResponseTest', 'AdbSessionTest', 'MtkOperationResponseTest',
    'ScatterMatcherTest', 'UsbPermissionTest', 'MtkIdentificationResponseTest']]
shared.insert(6, 'dev.amtx.platform.AdbNegotiationMatrixTest')
run(flags + ['-cp', cp, 'org.junit.runner.JUnitCore'] + shared)
PY
```

For repeat reproduction, take the Rust `--list` names ending in `: test`, sort, shuffle with `random.Random(seed).shuffle(names)` for each seed 2026121700–2026121799, and invoke each `--exact` in a fresh process. Repeat the two Fastboot class names 100 times each as JUnitCore arguments in one JVM, in addition to the baseline. Repeat the three JNI suites plus packet smoke for 100 additional rounds, cycling all six class-order permutations and limiting concurrent rounds to three. Shared suites run 25 times after `random.Random(seed).shuffle(classes)` for seeds 12017–12041. Capture return codes/stdout/stderr in memory and count only completed successful runs. Actual campaigns used these bounded schedules; no claim is made about exhaustive concurrency interleavings.

Independent report review by the Android/JNI specialist confirmed the lifecycle evidence, artifact identities, count arithmetic, smoke separation and fresh-process limitations. The native/protocol specialist reviewed the source comparisons, guards and timeout semantics; the upstream/Windows/Fastboot specialist reviewed the complete command inventory, backends and Fastboot evidence. Their wording corrections were incorporated. The coordinator checked the named/raw calls, XML completion branches, allocation paths and native error mapping directly. No important finding is labeled a reproduced hardware defect without a trace.

The campaign is complete only when its missing dynamic gates are executed or explicitly scoped out by the user. Repeating deterministic green tests checks repeatability; it cannot invent coverage for omitted runtime branches. Do not mark the original hardware issue resolved from this report.

### Follow-up: sustained whole-app and Penumbra adversarial campaign

Requested follow-up: spend at least fifteen minutes on stronger tests, retain three parallel specialists, and add findings here without changing application files. Campaign started **2026-12-16 19:35:16 UTC**. Final timing and independent review are recorded below. The coordinator tested application planning/controller state while the three specialists independently covered native protocols, real JNI callbacks, and desktop/Fastboot/ADB. This is an executed extension, not merely a proposed test plan.

Only this Markdown document is edited. No application source, test source, build configuration, APK/JAR/native library, or generated fixture is deliberately changed. Java 21 source-launcher harnesses compile in anonymous Linux memory against existing classes; this is not an application rebuild. One tooling side effect occurred outside the project: `jshell --help` emitted “Created user preferences directory.” JShell was abandoned. Do not describe this campaign as producing absolutely no filesystem writes. No ADB/Fastboot device commands or physical flash/read/erase operations were issued.

#### Additional executed evidence and counting rules

| Lane | Additional completed result | Interpretation |
| --- | --- | --- |
| Native helpers | **16,114 passing case invocations**, 2,302 processes × seven cases | Existing packet/deadline helper cases under randomized suite/thread scheduling. |
| Real vendored protocol methods | **31,811 passes**, 2,447 processes × thirteen cases | Actual XFlash/XML methods with in-memory wire peers, not full DA initialization. |
| Engine allowlist | **53,636 passes**, 2,438 processes × twenty-two cases | Existing safe validation/session/policy cases. |
| Newly included geometry | **Five cases passed** | Memory-only sparse/raw geometry tests, previously conservatively excluded. |
| Additional existing desktop/RSA tests | **25 JUnit cases passed** | Twenty-two safe DesktopPlatformToolsTest methods and all three AdbRsaTest methods; 6.365 s wall. Four temporary-file/directory methods remain excluded. |

This extension adds **101,591 passing Rust/JUnit case invocations**: 101,566 native/engine/protocol plus 25 desktop/RSA. Together with the earlier 9,772, the cumulative count is **111,363**. This is not a count of unique scenarios. Custom property assertions, JNI parser probes, and reproduced defects below use different units and are deliberately not folded into that total. Existing-suite success does not mean the application has no defects.

Native sustained load ran **480.574 seconds**, with four concurrent child-process runners, random selection of the three safe suites, libtest thread counts 1/2/4/8, seed `20261217193516 + worker_index`, and a fifteen-second child timeout. All 7,187 stress processes completed with zero test failures/timeouts/unexpected stderr. The separate geometry process adds five passes, making 7,188 processes including geometry. Child CPU totaled 1,656.052 seconds. This is genuine parallel CPU stress but mostly repeats existing inputs.

Sampled child RSS/FD/thread peaks were native **8,584 KiB / 6 / 8**, protocol **6,128 KiB / 7 / 9**, engine **22,744 KiB / 7 / 10**. `/proc` sampling every 50 ms includes possible fork/exec transients and misses short peaks; these are observed PID-lifetime samples, not steady application RSS or proof of leak freedom. Fresh-process repetitions cannot establish successful retained-session resource behavior. The five newly executed geometry cases exercise raw/empty bounds, expanded sparse-size overflow, RAW/FILL chunks and extended headers, CRC block accounting, malformed/truncated/trailing/unknown sparse chunks, using `Cursor` only. Correction to the original report: only two of the seven previously excluded engine cases write files; the other five are these geometry cases.

#### Actual APK-native JNI callback and retained-JVM checks

These tests load the existing APK-extracted `libamtx_native.so` with `-Xcheck:jni`; Java USB peers invoke the real native callbacks. They execute on Termux/OpenJDK, not Android ART/UsbManager.

| Newly exercised JNI scenario | Result |
| --- | --- |
| Generated scatter oracle | 6,000 randomized valid manifests passed; independent expected records, 1–8 records, quotes/BOM/LF/CRLF, seed `1953516`. |
| Malformed UTF-8 and parser bounds | 6,000 malformed inputs rejected; fifteen exact size/count/field-length boundaries passed. |
| Expanded packet matrix | **342 successful combinations**: six endpoint sizes × nineteen fragment strategies × three transient-read modes; **1,097 invalid endpoint sizes** rejected before writes. |
| Long-lived concurrent JVM | **320,000 parser checks and 320,000 invalid-handle sequences passed**, including **640,000 idempotent close calls**, over forty rounds with eight worker threads. |
| Identify and transient callbacks | **3,273 successful Identify calls**: 3,200 concurrent probes, twenty optional-fault successes, fifty clean fault recoveries and three contract recoveries; **147,610 injected zero/negative transient read results**. Do not sum these again with the fault/contract counts. The separate 342-combination packet matrix is not included in 3,273. |
| Corrected fault profiles | **Fifty passed**: thirty mandatory-query failures rejected, twenty optional metadata failures tolerated, each followed by clean Identify recovery. |
| Callback/DA input contract | Nine cases passed. Six additional invalid-mode inputs were rejected in the preliminary run. |
| Mandatory-stage starvation | Twelve cases, D8/FD/FC × read result 0/−1 × before/after partial read, timed out in **1,051–1,066 ms**. Every subsequent clean Identify succeeded. |
| Slow progressing frames | Two passed in **1,681/1,683 ms**, with three-byte chunks and 125 ms per-read delay: continued progress may exceed the one-second inactivity interval. |

Fault profiles included zero/negative/oversized write results, oversized reads, Java RuntimeException/AssertionError, and faults after partial response consumption. These Identify command writes are one byte, so their short-write case is zero; positive partial-write coverage belongs to the native helper tests. The packet matrix uses endpoint sizes **8/16/32/64/512/1024** and fragment limits **1/2/4/5/7/8/15/16/31/32/63/64/127/255/511/512/1023/16384**, plus seeded random chunking. Concurrent seeds are `1954000 + round*100 + thread`.

The corrected retained-JVM run completed in **57.52 seconds**, exit zero, empty stderr and no `-Xcheck:jni` warnings. All forty post-GC samples showed approximately **5.207–5.230 MB heap, six JVM threads and nine FDs**; initial/final RSS **101,700/101,684 KiB**. This supports bounded resources for the exercised parser/invalid-handle/Identify paths only. It does not prove retained DA storage sessions leak-free. The final starvation/progress harness ran 18.356 seconds, exit zero, without warnings.

**An actual harness failure is retained in the audit:** the first fault oracle incorrectly expected a failed optional SoC-ID query to make Identify fail. `vendor/penumbra/core/src/device.rs:230–233` deliberately uses `unwrap_or_default()` for optional SoC-ID/MEID. The corrected harness distinguishes mandatory D8/FD/FC queries from optional E7/E1 metadata. This was a test expectation error, not a demonstrated product defect; its assertion trace must not be silently described as an empty-stderr successful run. The preliminary harness completed 9,600 concurrent parser/invalid-handle sequences and twenty-one mandatory fault/recovery pairs before this failure; they overlap later coverage and are excluded from the forty-round totals.

#### App operation planning, cancellation, concurrency and ownership

The coordinator called the existing compiled production domain/controller classes from anonymous-memory Java harnesses, with independently checked fake connector transcripts. No physical operation was performed.

* **1,701 flash-plan scenarios:** for sizes 1–40, test ordered success and failure at every validation/write index (1,680 scenarios); add ten validation cancellations, ten write cancellations, and one unsupported-connector case. All validations must precede any write; failures stop the sequence at the first failing image; reported completed count and partition must match; cancellation propagates.
* **10,000 seeded scatter filename/cardinality scenarios**, seed `202612161940`, with independently derived Windows/Unix basename, case, whitespace, duplicate and ambiguous-match expectations.
* All **sixteen connection-ownership truth states**, checking both families’ connecting/connected exclusion rules.
* Controller normal success at **1/10/200/4096 images**, terminal validation/write failures, and a 256-entry log bound.
* **200 concurrent admission rounds**, sixteen callers each: exactly one accepted start and fifteen rejections, no connector I/O before queued dispatch, exactly validation+write for the admitted single-image plan, then terminal success. This is 3,200 competing start calls.
* **256 slot inventory/name/choice combinations** and thirty-six invalid-name/choice rejections: exact name preservation, no duplicates, BOTH order, and deterministic rejection. `hasSlot=true` expanding base `boot` to `boot_a/boot_b` is explicitly intended by `ToolkitModelsTest.kt:52–56`; manual EXACT targeting is likewise intentional at line 62. Do not mislabel either as an invented-partition defect. Advertised slot support does not establish each target's capacity.

The two coordinator harnesses completed with **61,223 and 1,536 explicit checks**, respectively, exit zero. These include assertions that recognize a reproduced defect signature, so “harness passed” does not imply desired product behavior passed.

**P-15 / medium — reproduced controller cancellation defect.** `FlashJobController.start` sets `running=true` at `composeApp/src/commonMain/kotlin/dev/amtx/domain/FlashJobController.kt:29–31` before `scope.launch`. All terminal cleanup is inside the coroutine body. Two executable reproductions prove that cancellation before body entry bypasses it:

1. Create a scope, cancel it, construct the controller and start a valid single-image plan. Returned Job is completed/cancelled; no connector calls occur; controller still reports `running=true`, `failed=false`, message `Validating 1 images`. Another start throws `IllegalStateException: A flash job is already running`.
2. Use an active parent scope with a dispatcher that queues Runnables. Start, cancel the returned Job before draining the queue, then drain. Parent remains active; Job completes cancelled; no connector calls occur; controller remains `running=true`.

Independent protocol-specialist source review confirmed the mechanism. Ordinary page navigation does not by itself establish this condition. `App.kt:52–53` remembers the scope and controller together; composition disposal generally disposes both. Therefore this is a confirmed controller API/state bug, **not proof of a permanent visible UI state after Activity recreation or the reported device timeout's cause**. A future fix should finalize state on Job completion even when the body never starts, with job identity protection against an older completion overwriting a newer operation. No fix was made in this audit.

#### Desktop/Fastboot/ADB properties and real operating-system children

* **17,000 generated Fastboot/parser/argv vectors plus nine invalid-length boundaries, 60,009 assertions passed**, seed `202612171941`, 7.114 seconds. Includes 10,000 unsigned DATA sizes (round trip, case invariance, explicit buffer bounds, nonhex rejection), 4,000 OKAY/FAIL/INFO/TEXT payloads, and 3,000 partition/quoted-Windows-path/literal-metacharacter/device-override vectors.
* **1,024 twenty-byte ADB token vectors, 3,108 assertions passed**, seed `202612171943`, 17.503 seconds. Eight independently generated 2048-bit keys, 128 tokens each; recover exact PKCS#1 DigestInfo+token, deterministic signing, reject double-hash verification; verify wire modulus/RR/n0inv. Two further 1024/4096-bit keys test unsupported-size rejection. Ten keys total.
* **Seven real ProcessHostCommandRunner scenarios, thirteen assertions passed**, 6.480 seconds: Unicode/literal argv, stderr-only exit 7, empty exit 9, 4 MiB output capped at 1 MiB, 16 MiB alternating stdout/stderr fully drained, 150 ms timeout cleanup under three seconds, and a short-lived descendant retaining stdout.
* **120 actual subprocess resource cycles, 241 assertions passed**, 10.006 seconds: ninety-six success/nonzero exits and twenty-four expected timeouts. After warmup FD count stayed **9 → 9**; no live direct/descendant children at checkpoints.

These custom desktop/RSA/property/resource campaigns total **63,371 passing explicit assertions**, kept separate from the twenty-five JUnit cases and the following unexpected failure. All real child execution occurred on Termux/OpenJDK. Windows native runtime and Windows process behavior remain unexecuted.

**P-10 updated / medium — real output-pipe failure now reproduced on a host.** Previously only a coverage gap, this now has an executable counterexample. A Python child forks a descendant that retains inherited stdout for four seconds; the direct parent prints and immediately exits zero. With a 1,000 ms process timeout, `ProcessHostCommandRunner.run` throws **`java.util.concurrent.TimeoutException` with null message after 2,105 ms**, losing the otherwise successful result. Source `composeApp/src/desktopMain/kotlin/dev/amtx/platform/DesktopPlatformTools.kt:41` unconditionally waits only two seconds for EOF via `outputFuture.get(2, TimeUnit.SECONDS)`. A control parent that instead sleeps ten seconds produced the intended `IllegalStateException: Process timed out after 150 ms` in 159 ms. Descendants were short-lived and exited naturally. This demonstrates output-pipe robustness/diagnostic behavior, not that ordinary Fastboot forks or that Windows behaves identically.

Minimal process reproducer against existing production classes:

```java
String child = "import os,time\npid=os.fork()\nif pid==0:\n time.sleep(4);os._exit(0)\nprint('parent exits',flush=True)\n";
new ProcessHostCommandRunner().run(
    "/data/data/com.termux/files/usr/bin/python",
    java.util.List.of("-B", "-c", child), 1000);
```

Recommended follow-up: specify a bounded process/output-drain contract and preserve a meaningful timeout diagnostic, then test both EOF-holding descendants and ordinary timeouts on Windows. No process runner changes were made.

#### Additional source-derived Penumbra concern

**P-16 / high audit priority — source-shortening can synthesize payload zeros.** `vendor/penumbra/core/src/traits.rs:100–114` implements `read_exact_fill` by zero-filling the rest on premature EOF and returning success. XFlash download calls it at `core/src/da/xflash/protocol.rs:350`; XML download at `core/src/da/xml/protocol.rs:416`. If an image becomes shorter after its declared size/preflight is established, the helper can provide synthesized zeros to the transfer loop. This is an upstream-inherited conditional source concern, **not a dynamically reproduced transfer or a demonstrated device incident**. A required test is a mutable/truncating reader after metadata capture, with independent sent-byte transcript; determine whether zero padding is intentionally required for a particular DA contract before changing shared semantics.

No compatible valid DA-container fixture was found among existing artifacts; payload blobs `da_x.bin`/`da_xml.bin` are not valid compatible container fixtures. The APK library exposes the twenty-two JNI entrypoints and emutls support, without a public C ABI for injecting an arbitrary ready protocol. These constraints explain why this read-only campaign cannot manufacture full DA-init/retained-storage coverage by increasing repetition count.

#### Reproduction and remaining release gates

The earlier baseline commands remain applicable. The additional safe geometry command is:

```sh
rust/target/debug/build/amtx-engine/ef929c0f57e3d2da/out/amtx_engine-ef929c0f57e3d2da image_geometry:: --test-threads=4
```

For native stress, run four bounded workers for 480 seconds, each seeded as above, choosing the three existing safe commands and thread counts 1/2/4/8. Give each child fifteen seconds; retain stdout/stderr in memory, parse actual completed libtest counts, and inspect every return code. Stress duration is reproducible; exact throughput is host/load dependent.

Java harnesses used anonymous memory through this ARM64 Linux launch mechanism. The following is a representative recipe: the 256 MiB heap cap was used by the coordinator/JNI harnesses, while the desktop specialist omitted it. Custom source text is in the execution transcript, not saved as a repository test suite.

```python
libc = ctypes.CDLL(None, use_errno=True)
fd = libc.syscall(279, ctypes.c_char_p(b'amtx-memory-source'), 0)
assert fd >= 0
os.write(fd, java_source.encode())
os.lseek(fd, 0, 0)
r = subprocess.run([
    'java', '-XX:-UsePerfData', '-XX:-CreateCoredumpOnCrash', '-Xmx256m',
    '-cp', classpath, '--source', '21', '/proc/self/fd/' + str(fd)
], pass_fds=(fd,), capture_output=True, text=True, timeout=120)
os.close(fd)
assert r.returncode == 0, (r.stdout, r.stderr)
```

`279` is this host's ARM64 `memfd_create` syscall, not a portable syscall number. JNI adds `-Xcheck:jni` and `-Damtx.native.path=<absolute existing extracted library>`. Classpaths use the existing desktop JAR or production classes, existing desktop test classes where needed, Kotlin stdlib/test/test-junit 2.3.0, JUnit 4.13.2, Hamcrest 1.3, coroutines 1.9.0 and annotations 23.0.0 from the cache. The deadline harness additionally loads the existing packet-peer class. JUnit individual methods use `new JUnitCore().run(Request.method(cls, method))` to exclude the four disk-writing desktop cases. Safe-method coverage includes owned-ADB handoff/drain/failure, partial inventory and slot probing, terminal tokenization/UNC/override rejection, unsafe MTK target/envelope checks, selected-peer reboot/inspection, invalid flash preflight, output handling and native disconnect boundaries. The three RSA test methods are `signsExistingDigestWithoutHashingItAgain`, `publicKeyWireFormatHasCorrectLittleEndianRsaAndMontgomeryFields`, and `rejectsMalformedChallengeSizes`.

Corrected JNI harness SHA-256: `43a143492034ce8d8efa55c9d8665a1f1d1beff9d61ab524aad6fba0d1448498`; deadline harness: `0f69b0a3bc7d172710a755a84fd5162c3bf430274f53d932cb24c86d15a2a796`. These identify ephemeral harness text; hashes alone do not make an unavailable saved suite replayable. Seeds, generation algorithms, command mechanism and defect reproducers are recorded here; durable regression tests would require separately authorized test-file changes.

G1 full DA initialization/retained storage, G3 Android ART/UsbManager/SAF, G4 Windows drivers/packaged runtime, G5 Fastboot physical wire, and G6 differential hardware remain open. G2 has materially expanded callback/packet/deadline coverage but does not cover every protocol fault or successful DA operation. G4's controlled real-child portion now runs on Termux; Windows remains pending. Neither the source-shortening concern nor P-01/P-02/P-03/P-05 has gained its required protocol reproducer. The original boot-read timeout is **not resolved or attributed** by this campaign. This is deeper evidence with two reproduced application/host defects, not certification of every component or the latest unbuilt UI sources.

**Campaign timing and final review:** execution, investigation and initial report integration ran **19:35:16–19:51:21 UTC on 2026-12-16: sixteen minutes five seconds**, exceeding the requested fifteen-minute window. This is the total engineering window, not sixteen minutes of continuous device traffic; the sustained native subprocess load itself lasted 480.574 seconds. All three specialists subsequently independently reviewed their respective new report sections. Their corrections to counting boundaries, one-byte short-write wording, representative JVM flags and slot intent were incorporated. The coordinator freshly rehashed the APK, extracted native library, desktop JAR and three Rust test executables: all six match the identities recorded above; APK ZIP CRC passed. The original pre-audit document history remains byte-identical under reconstruction, SHA-256 `da879d22b1e1e9707209f960b19bc3ad23e5dc3443ad88dbdc3096a046e5a39b`. No root Git diff is available because this directory lacks usable root Git metadata.

## Queued after UI verification — audit remediation

User instruction: after completing the graphite/copper UI, read the Deep Penumbra runtime audit and follow-up; verify P-01 through P-16 and G1–G6 against current source before changing anything. Separate reproduced defects (including follow-up P-15 and P-10) from inherited source concerns and unavailable runtime/hardware coverage. Do not treat the audit as proof of the original boot-read timeout cause. Do not merge speculative native changes during the UI refactor.

### Graphite/copper implementation verification — 2026-12-17

- [x] Implement shared graphite/copper theme, vector connection dock, adaptive rail/bottom navigation, retained drafts and separate connected toolkits for Android/Windows.
- [x] Integrate fetched partition search/selection and evidence-based A/B controls; preserve exact MTK read/erase targets and transport exclusion.
- [x] Independently review operation guards, stale file-picker callbacks and accessibility selection semantics with three workers.
- [x] Fresh `:composeApp:assembleDebug :composeApp:desktopTest`: build passed, **249 tests / 22 suites**, zero failures/errors/skips.
- [x] APK packaging/signature/16 KiB alignment/stripped-native checks; twelve APK-library JNI tests and existing smoke harnesses passed under `-Xcheck:jni`.
- [ ] Android/Windows production rendering, large fonts/IME/DPI/accessibility and physical USB/storage validation.

UI checkpoint APK SHA-256: `2c61e464a99b746bfe32fc4e6c9131537b19b6c0c75301a4438d3ca97bf68fdd` (15,331,130 bytes). Build and audit logs: `build/graphite-copper-final-gradle.log`, `build/graphite-copper-artifact-audit.log`. The embedded Rust library is unchanged from the audit identity above. See the [implementation plan](docs/superpowers/plans/2026-12-17-graphite-copper-implementation.md) for implemented behavior, exact commands and remaining concept/runtime differences. These results supersede the old artifact identity only for this new UI build; historical audit artifacts/results remain recorded above.

### Current-source audit verification — 2026-12-17, before remediation

All sixteen findings and six gates were rechecked before making audit fixes. Three independent workers covered protocol/engine, Android/JNI and desktop/Fastboot/controller source; the coordinator checked the critical allocation, XML completion, readback, callback and controller paths directly. This pass is distinct from the historical repeated-artifact campaigns above.

| Finding | Current evidence and classification | Decision before remediation |
| --- | --- | --- |
| P-01 | **Present, inherited source concern.** Unbounded Flow allocations remain at XFlash `protocol.rs:464` and XML `protocol.rs:668`. Additional same-class Message allocations occur at XFlash `:182` and XML `:172`; XML download also allocates peer `packet_length` at `:408`. | No OOM reproduction. Define compatible Flow/Message/negotiated-packet bounds and test rejection before allocation; do not invent a ceiling from writer limits. |
| P-02 | **Present, inherited source concern.** XML `flash.rs:158–199` accepts END/OK without requiring a download; download count is discarded. | Add early-END and duplicate-download strict peers before modifying completion semantics. No successful physical false-write incident established. |
| P-03 | **Present, inherited source concern.** XML `protocol.rs:204–216` rejects literal ERR and searches for marker substrings. | Test exact parsed commands and phase-aware results. Existing START fixture at `transfer_tests.rs:110` intentionally lacks a result; resumed START timeout is intentional. Requiring OK indiscriminately would break that contract. |
| P-04 | **Present, coverage gap.** `AndroidUsbHost.kt:406–424` → retained JNI/worker → `penumbra.rs:118–142` initializes DA, but existing tests do not traverse successful init/auth/EMI/DA2/GPT plus retained storage. | G1 remains open; ready-protocol and Identify peers are insufficient. |
| P-05 | **Present, verified upstream difference.** XFlash timeout resets at `protocol.rs:242` before hardware setup/status at `:267–271`. | Official main freshly checked through `gh api`: still `ce1d4a9c05bd96730aceacd182517313d0e1ca83`. Its narrow change keeps the longer timeout through final sync. Add a delayed-init/time-policy regression first; this does not explain a later read timeout. |
| P-06 | **Present, unsupported integration.** `android_mtk.rs:293–296` rejects reenumeration; enabled engine features omit it. No persisted DA restore. | Permission-aware attachment identity/continuation is required before enabling the feature. Not a newly reproduced regression. |
| P-07 | **Present, source semantics.** `mtk_session.rs:148–158` clears progress exceptions; Android waits in NonCancellable native sections (`AndroidUsbHost.kt:431–440`); DA mode removes the original phase deadline (`android_mtk.rs:353–357`) and progress resets inactivity. | Test retained callback/reentry/cancel/close races. Long progressing operations are intentional; no infinite loop or leak established. Shared worker behavior also affects Windows. |
| P-08 | **Present, capability difference.** Android `AndroidUsbHost.kt:630–675` sends one known-size encoded DATA stream; no max-download-size/resparse or expanded sparse preflight. Desktop delegates to bundled Fastboot (`DesktopPlatformTools.kt:319–323`). | Establish controlled transfer/limit cases before implementation changes. Existing positive ordering requires exact DATA, full input/EOF, download OKAY and final flash OKAY. |
| P-09 | **Present, source responsiveness risk.** Android helpers `:813–834` permit 64 replies with 30-second reads; exchange deadline does not surround them. | Need slow-INFO elapsed-time/cancellation reproducer. No physical hang observed. |
| P-10 | **Freshly reproduced host diagnostic defect.** Current classes throw null-message TimeoutException after 2083 ms when a successful direct child leaves stdout inherited by a four-second descendant; ordinary 150 ms timeout reports correctly in 163 ms. `DesktopPlatformTools.kt:41` is the two-second drain wait. | Keep a documented bounded drain and report an actionable failure with exit code/cause; never treat incomplete output as successful parsed output. Windows descendant/pipe cleanup remains untested. |
| P-11 | **Present, environment/coverage gap.** No actual ART/UsbManager/SAF or Windows driver execution in this pass. | G3/G4/G6 runtime requirements remain open. JVM callback peers do not execute Android platform APIs. |
| P-12 | **Present, conservative restriction.** Android command UTF-8 limit is 64 bytes (`AndroidUsbHost.kt:790–793,838`); shared partition names cap at 58. | Fresh official AOSP README check confirms 4096-byte commands/256-byte responses. Retain current compatibility policy pending byte-boundary and device tests; endpoint packet size is a different limit. |
| P-13 | **Present, diagnostic limitation.** Negative bulk and control callbacks become Timeout at `android_mtk.rs:212–214,253–255`; callback exceptions are generalized/cleared at `:268–279`. | Add stage/length/count/timing fault evidence. A timeout message alone cannot distinguish detach, controller failure and peer inactivity. |
| P-14 | **Present, path difference/coverage gap.** Amt-X retained read resolves GPT and calls raw `read_offset` (`penumbra.rs:389–408`); official Upload/ReadFlash use named read. | Preserve bounded geometry until named/raw official-versus-Amt-X differential reads prove a change necessary. No path is established incorrect by inspection. |
| P-15 | **Freshly reproduced controller defect.** Cancelled scope and cancellation before queued body entry both return completed/cancelled Jobs with zero I/O but leave running=true; next start fails (`FlashJobController.kt:29–31`). | Move terminal-state finalization to Job completion, with busy admission held until the sole atomic final update; test cancellation, concurrent admission and subsequent restart. Not evidence of boot-read timeout or permanent Activity recreation state. |
| P-16 | **Present, inherited conditional source concern.** `traits.rs:100–114` fills premature EOF with zeros; XFlash/XML download use it at `:350`/`:416`. Metadata/geometry preflight does not freeze image contents. | Add independent short/truncating-reader transcripts and establish intentional padding contracts before changing shared semantics. No dynamic file-truncation transfer reproduced here. |

The desktop worker compiled/ran `build/current-readonly-audit-39fqvpmv/CurrentAudit.java` against this fresh UI build: exit zero, ten explicit checks recognizing P-10/P-15 defect signatures. This is reproduction evidence, not a passing desired-behavior regression suite. Official protocol file comparisons at the recorded pin/candidate confirm inherited XML/reader behavior; the candidate timeout change is separate. No native fixes were made during this verification phase.

| Gate | Rechecked current state |
| --- | --- |
| G1 | **Open.** Ready XFlash/XML fixtures bypass DeviceBuilder/init/auth/EMI/DA2/GPT and successful retained-session operations. Need a compatible container fixture and independent complete stateful peer. |
| G2 | **Partial.** Existing ACK/checksum/zero-length/deadline tests pass; oversized Flow/Message/packet, early END/duplicate download, malformed lifetime, delayed initialization and shortening-source cases remain absent. |
| G3 | **Open platform gate.** Android permission/lifecycle/SAF/CDC behavior requires ART and real/instrumented providers/controllers; common/JNI tests cover only subsets. |
| G4 | **Partial.** Controlled real-child host reproduction now confirmed against fresh classes. Current Windows EXE/MSVC/WinUSB/COM and physical transfers remain unexecuted here. Existing portable verification must run on the Windows host; do not track CI or download EXE here. |
| G5 | **Open wire gate.** Parser/planner tests do not execute Android USB flash/download helpers or prove bootloader/fastbootd/sparse/slow-INFO behavior. |
| G6 | **Open physical differential.** Same device, DA/auth/preloader hashes, cable, backend and official revision; two boot reads with exact lengths/independent hashes; write/readback/erase only on disposable targets. |

Additional **source concerns, not reproduced incidents**: SAF/cache/export failures outside `withActiveMtk` may invalidate App inventory while leaving a healthy connector session retained; rejected stale CreateDocument callbacks may leave an empty document/unused one-use authorization; cache-directory creation before the readback try block bypasses destination cleanup on allocation failure. Test these ownership/cleanup contracts before changing them. Do not infer a wrong-device write from recycled-path inspection alone.

The Windows native backend/features, portable launcher/build script and workflow were compared to the publication checkout and remain byte-identical. WinUSB→native COM fallback remains discovery-only (`penumbra.rs:459–504`), with no replay/fallback after wire activity. Windows uses nusb plus native serial, without adding libusb/filter requirements. These are source checks, not Windows driver validation.

Only the two freshly reproduced application/host defects (P-15/P-10) are selected for narrowly scoped remediation now. All other findings retain the evidence classification above. The reported boot-read timeout is still unresolved and unattributed.

### Reproduced-defect remediation — 2026-12-17

- [x] Add durable real-controller and real-JVM-child regressions without changing production code; run the failing tests first.
- [x] Observe the expected red run: **11 tests, five failures** (four P-15 lifecycle/admission cases and one P-10 output-drain diagnostic case); six controls passed. Log: `build/audit-p10-p15-red.log`.
- [x] P-15 implementation: only Job completion releases admission; per-job outcome remains separate until all children complete. Pre-entry cancellation cannot leave the controller busy, and completion failure overrides an earlier successful body result. Nine deterministic controller tests cover cancellation, restart, concurrent admission, ordered preflight/write failures and delayed/failed child completion.
- [x] P-10 implementation: preserve the separate 2000 ms output-drain bound; report exit code, duration and original TimeoutException instead of a blank error. Incomplete output is not accepted as success. Three real-JVM-child tests cover inherited output pipes, ordinary timeout and literal argv/nonzero output.
- [x] Independent actual-patch review by a third worker; coordinator inspected both production diffs. Native sources remain identical to the publication baseline.
- [x] Fresh final `:composeApp:assembleDebug :composeApp:desktopTest` succeeded: **261 tests / 24 suites**, zero failures/errors/skips. Final log: `build/graphite-copper-audit-fixes-final-gradle.log`.
- [x] Final APK audit passed: CRC, signing, stored/16 KiB aligned native libraries, no native debug sections or RPATH, system-only dependencies; twelve APK-library JNI tests, native API/parser/concurrency and endpoint-packet smoke checks passed under `-Xcheck:jni`. Log: `build/graphite-copper-audit-fixes-artifact.log`.

Final APK: `composeApp/build/outputs/apk/debug/composeApp-debug.apk`, **15,331,130 bytes**, SHA-256 `8d1994013fc58abdee2e22e9ea89f4232174b34d82e11f41b66d25f6720d1931`. Embedded Rust SHA-256 remains `074de93a1bcd2642f2929fff55e959cbde29c10b7c92d8ce3123751270dc87ee`. The first post-fix run assembled Android but hit generic type inference in the added child-failure test assertion; an explicit `List<Throwable>` fixed that test compilation, and the final full run above passed. No production source changes were needed for that compilation correction.

These fixes address reproduced application/host defects only. P-10 does not establish a whole-run cleanup deadline or descendant termination: closing pipes can have platform-specific behavior, and cancelling a CompletableFuture does not guarantee interrupting its supplier. The JVM fixtures are designed for Windows but have not executed there. The ninth child-failure test was added after the initial red run; the initial eight-controller/three-runner red count remains recorded without inflation. The native protocol concerns and G1–G6 limitations above remain open. In particular, neither fix resolves or attributes the reported MediaTek boot-read timeout.

### Graphite/copper publication preparation — 2026-12-17

- [x] Independently reviewed final implementation, regression results and documentation; current results and earlier artifact identities remain distinct.
- [x] Prepared 21 reviewed source/design/test/documentation files in the private `Binkans38/Amt-X` publication checkout, preserving all other work. Exact scope: `build/graphite-copper-publication-files.txt` (local).
- [x] Checked staged whitespace and source equality against the working project. The native engine, vendored protocol, Windows driver backend and packaging workflow are unchanged in this publication.
- Delivery uses the existing Windows portable EXE workflow on private main. This source publication does not establish a successful Windows build or physical USB validation. Do not monitor CI or download its EXE here.
- After successful publication, `build/graphite-copper-publication-receipt.txt` (local) records the exact local/remote revision, source equality and final verification identities. The source revision for this record is its containing commit; no build-success claim is inferred from a push.

## Active direction — new design requested 2026-12-16

The user rejected the shipped slate/blue interface in4dcd340. Its code and transfer fixes are preserved; its visual implementation is not accepted. The user approved graphite/copper for Android and Windows. Three parallel implementation workers completed the visual system, application workspaces and connection/partition controls; the coordinator integrated and verified available builds and tests. Physical/rendered validation remains open.

- [x] Inspect current source, publication checkout status/diff and prior test results before repeating work.
- [x] Start three parallel specialists: Android experience, Windows workbench and workflow/capability audit.
- [x] Spend at least15 minutes on source investigation, official design references, design mapping and visual study (18:41:32–18:56:45 UTC,15m13s before implementation).
- [x] Create concrete vector/PNG concept boards for Android and Windows with graphite/copper and alternative material studies.
- [x] Write [replacement design proposal](docs/superpowers/specs/2026-12-16-device-workbench-design.md), including workflow gates, shared Windows fixes and verification requirements.
- [x] Complete all three specialist critiques; incorporate DA gating, capability/slot semantics, draft ownership and honest progress constraints in the proposal.
- [x] User approved graphite/copper for Android and Windows; implementation authorized.
- [x] Implement graphite/copper Android and Windows workspaces and verify available builds/tests. See [implementation plan](docs/superpowers/plans/2026-12-17-graphite-copper-implementation.md) for remaining rendering checks and concept differences.
- [ ] Physical read/flash/erase and Android storage/Windows USB retests, as listed below.

The prior completed-work record follows; it is historical implementation/test evidence, not approval of its UI.

## Current device evidence

The user tested Android source c27709d: MediaTek connection and DA entry now succeed. Reading/saving boot.img fails with a read timeout. Successful connection does not establish working read, write or erase. Windows shares the engine and requires the same regression checks. Do not monitor Windows CI or download its executable into Termux.

This checklist replaces the previous progress document. Historical findings and artifacts are preserved in [the archive](docs/history/PROGRESS-before-transfer-ui-rewrite-2026-12-16.md).

## Required work

- [x] Preserve the previous checklist in an archive and replace the active progress document.
- [x] Start three independent workers for shared protocol tests, Android transport/save handling, and the complete interface rewrite (environment limit: coordinator plus three workers).
- [x] Research professional flasher interfaces online: [qFlipper](https://docs.flipper.net/qflipper), [PixelFlasher](https://github.com/badabing2005/PixelFlasher). Use device overview, task tabs, compact controls, explicit operation review, and separate advanced tools. References cached in build/ui-reference-audit/.
- [x] Trace the boot read timeout across UI, retained DA worker, native USB, upstream packet/ACK loops, file persistence and SAF export. Distinguish proven defects from hardware hypotheses.
- [x] Fix demonstrated transfer defects for Android while checking shared Windows behavior.
- [x] Run actual upstream XFlash and XML read/write/erase protocol loops against strict deterministic scripted peers, including success paths.
- [x] Rewrite navigation, connection screens, both toolkit interiors, scatter workspace, jobs and settings with a restrained slate/blue theme. Library details belong in About.
- [x] Enforce one active connection family: ADB/Fastboot or MediaTek. Prevent competing detection, commands and sessions.
- [x] Preserve fetched partition selection, exact/A/B/both targeting, image/scatter flashing, readback, erase safeguards and command console.
- [x] Build Android APK, run shared/desktop/native tests and inspect the final packaged library.
- [x] Prepare the reviewed source update for private main and the existing portable Windows EXE workflow; publication is recorded in the local receipt. Do not monitor CI or download the EXE here.

## Special transfer testing gates

Record counts and exact commands only after completion. Scripted tests exercise source/protocol behavior; physical transfer correctness remains a separate gate.

| Component | Required evidence | State |
| --- | --- | --- |
| USB read framing | Exact packet payloads, fragments/coalescing, no read-ahead ACK deadlock, endpoint packet-size handling | Native tests and real JNI peers passed; hardware pending |
| USB deadlines | Bounded waits, idle timeout, expired phase deadline, no retry of failed writes | Seven native regressions passed; slow JNI frame passed |
| XFlash transfer | Real read/write/erase loops, ACK ordering, chunk boundaries, truncation and status failures | Vendor scripted protocol tests passed |
| XML transfer | Real read/write/erase loops, command ordering, chunk lengths, truncation and status failures | Vendor scripted protocol tests passed |
| Readback persistence | Exclusive creation, bounded output, exact length, sync, partial cleanup, original-file preservation | Existing engine regressions rerun and passed |
| Android export | Native completion before export, new/empty destination, changed document preservation, partial-export cleanup | Source audited; physical SAF pending |
| Retained session | Sequential operations; stop on protocol failure/GPT change; no implicit write retry | Source audited; sequential protocol peers and JNI boundaries passed; real retained DA operations pending |
| Interface ownership | Connecting/connected family excludes other family; disconnect releases ownership; destructive controls remain guarded | Policy tests passed and independent source review passed; manual interaction pending |
| Windows | Shared protocol tests plus native WinUSB/COM graph; new MSVC/portable execution on Windows | Shared source tested; existing native backend unchanged; new runner/USB validation pending, do not track CI here |
| Physical device | Read boot twice, compare lengths and hashes with official tool; disposable flash/readback hash and erase; repeat on Windows | User hardware required |

## Confirmed repairs and review

See [the transfer audit](docs/TRANSFER_RELIABILITY_AUDIT.md) for the complete execution path and evidence boundary.

- Android previously requested 16 KiB for every receive. Endpoint-sized DA responses can wait for ACK without a terminating short/ZLP packet; an oversized host receive then waits past the ACK boundary. Receive requests now stop at the last required endpoint packet, preserving surplus/partial data. The old library fails the strict JNI peer with `16384 > 8`.
- Progressing read frames now use inactivity timeouts; writes match upstream per-transfer timeout semantics. Callbacks remain bounded, DA entry retains its phase deadline, and failed writes are never replayed.
- Shared XML now requires final `CMD:END` instead of swallowing its timeout. XFlash rejects short status payloads safely. XML/XFlash reject zero packet/chunk lengths before nonadvancing loops. These shared fixes cover both platforms.
- New slate/blue UI separates connection overview from ADB/Fastboot and MediaTek toolkits, with task tabs, fetched partition selection and retained ownership. Source reviewed independently; manual visual validation remains pending.
- MTK scatter uses its own 64-bit image preflight, checking every selected target's readable encoded size before writes. It no longer inherits Android Fastboot's 4 GiB limit. Native sparse geometry is validated per image; a later failure does not undo earlier writes. This limitation is explicit in confirmation.

## Verification commands and evidence

Completed before the final preflight follow-up:

- `cargo test --locked --manifest-path rust/Cargo.toml --features amtx-native/penumbra-desktop,amtx-native/penumbra-android`: **36 passed** (29 engine, 7 native), no failures. `build/transfer-ui-rust-tests.log`.
- `cargo test --locked --manifest-path rust/Cargo.toml -p amtx-native -p penumbra-mtk --lib --features amtx-native/penumbra-android`: **13 real vendor protocol tests + 7 native tests passed**. Seven native tests overlap the workspace run. `build/penumbra-protocol-locked-tests.log`.
- `cargo check --locked --manifest-path rust/Cargo.toml -p amtx-native --no-default-features --features penumbra-android`: passed. `build/transfer-ui-android-check.log`.
- First full desktop suite: **248 tests / 22 suites**, zero failures/errors/skips. `build/mtk-transfer-desktop-tests.log`.
- First rewritten APK built; actual embedded library passed **12 JVM/JNI tests**, parser smoke including 128 concurrent calls, and **12 endpoint/fragment combinations + 4 invalid endpoint sizes + a progressing frame lasting over one second**. Signature, ZIP CRC, 16 KiB library alignment, stripped native debug sections, staged/embedded match and system-only native dependencies passed. `build/transfer-ui-artifact-audit.log`. These are Termux JVM/native-linker checks, not ART or USB-device tests.

Final build including the independently reviewed MTK preflight change **passed** (2m 37s). Desktop results: **249 tests / 22 suites**, zero failures/errors/skips, including the new 64-bit MTK file preflight boundary test. Its reproducible command is:

```sh
ANDROID_HOME=/data/data/com.termux/files/usr/opt/android-sdk \
ANDROID_SDK_ROOT=/data/data/com.termux/files/usr/opt/android-sdk \
./gradlew --no-daemon -Pkotlin.incremental=false \
  -Pandroid.aapt2FromMavenOverride=/data/data/com.termux/files/usr/bin/aapt2 \
  :composeApp:assembleDebug :composeApp:desktopTest
```

Final build log: `build/transfer-ui-final-gradle.log`. Final artifact audit: `build/transfer-ui-final-artifact-audit.log`; all packaged-library, signature and JNI checks above passed again against the final APK and desktop classes (249 test results).

- Android ARM64 debug APK: `composeApp/build/outputs/apk/debug/composeApp-debug.apk`, **15,331,130 bytes**, SHA-256 `d639579ae9385fbba30557550ab4a88ad7a3f3beb3606794092a134112ac73f3`.
- Embedded stripped Rust library: **2,158,352 bytes**, SHA-256 `074de93a1bcd2642f2929fff55e959cbde29c10b7c92d8ce3123751270dc87ee`.
- Final publication receipt: `build/transfer-ui-publication-receipt.txt` (local; contains exact private main commit and source equality verification after push).
- Windows delivery remains the existing single portable EXE workflow with bundled dependencies, stripped release payload and no MSI/setup. This update keeps the native WinUSB/COM backend and previous driver investigation intact. No fresh MSVC build, startup or physical transfer success is claimed.
- No visual renderer or physical USB device is available here. Android ART, USB timing, storage-provider export, Windows driver execution and manual layout validation remain unperformed.

## Limits and continuation

Never claim 100% device compatibility from mocked or scripted peers. The original failure needs a physical retest with this device/DA. No actual USB write/erase is performed in this environment. Android ART, SAF providers and Windows native driver execution cannot be substituted with Termux JVM tests.

Keep this document current across interruptions. Preserve existing source and prior work; do not reset or revert. Publish Windows as a stripped single portable EXE, with bundled dependencies and no MSI/setup.
