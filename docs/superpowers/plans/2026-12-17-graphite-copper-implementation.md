# Graphite copper workbench implementation

Goal: implement the user-approved graphite/copper interface on Android and Windows, retaining existing transport and destructive-operation safeguards.
Architecture: shared Compose theme and vector device dock; adaptive application shell; connection, inventory and firmware controls backed by existing real adapters. No new dependencies or changes to USB protocol behavior.
Tech: Kotlin 2.3, Compose Multiplatform 1.10, Android and desktop JVM, existing in-process Rust engine.
Spec: ../specs/2026-12-16-device-workbench-design.md

## Ownership and execution
- Worker copper_visuals: WorkbenchDesign.kt only. AmtWorkbenchTheme(content), WorkbenchDeviceIllustration(modifier, compact), WorkbenchPalette.
- Worker copper_app: App.kt and its own extracted workspace files. Adaptive navigation, operation workspace, retained drafts.
- Worker copper_controls: ConnectionWorkspace.kt and MtkScatterWorkspace.kt. Inventory selection, connection details, truthful scatter progress.
- Coordinator: platform entrypoints, integration, documentation, independent review and serialized builds.

## Constraints
Preserve all existing work. Root has no Git metadata; compare against the clean publication checkout without resetting either tree. No concurrent Gradle processes. Preserve explicit connection ownership, observed slot semantics, preflight validation, error invalidation and non-cancellable native operations. No fake stage/progress/cancel controls. Native fixes apply to both platforms. No Windows CI monitoring or executable downloads.

## Verification checklist
- [x] Review integrated controls against capability/slot rules and operation guards.
- [x] Compile desktop and assemble Android; run shared/desktop tests.
- [x] Inspect APK contents and final source diff.
- [x] Independent worker reviews of integrated changes.
- [x] Record physical Android and Windows runtime/USB and visual validation still required.

## Verified implementation

Shared graphite/copper surfaces, platform sans-serif typography, a vector device dock and labeled icon navigation replace the previous theme. App-owned drafts retain image, firmware, terminal and partition-search state. Both transport families have connection gates and toolkit workspaces. Inventory selection uses fetched names, searchable pages and evidence-based A/B controls; MTK read/erase retain exact targets. Pending file-picker callbacks are checked against the active session/inventory generation. Desktop uses a navigation rail and session-facts inspector; compact layouts use bottom navigation and one scrolling content area. Busy native operations lock navigation.

Fresh verification on 2026-12-17:

```sh
ANDROID_HOME=/data/data/com.termux/files/usr/opt/android-sdk \
ANDROID_SDK_ROOT=/data/data/com.termux/files/usr/opt/android-sdk \
./gradlew --no-daemon -Pkotlin.incremental=false \
-Pandroid.aapt2FromMavenOverride=/data/data/com.termux/files/usr/bin/aapt2 \
:composeApp:assembleDebug :composeApp:desktopTest
python -B build/workflow-artifact-audit.py
```

Build passed in 4m31s; 249 shared/desktop tests in 22 suites passed with no failures, errors or skips. APK audit verified signing, CRC, 16 KiB native-library alignment, stripped native debug sections and system-only dependencies. Twelve additional APK-library JNI tests and the existing native/parser and endpoint-packet smoke harnesses passed under `-Xcheck:jni`. Logs: `build/graphite-copper-final-gradle.log` and `build/graphite-copper-artifact-audit.log`.

UI checkpoint APK: `composeApp/build/outputs/apk/debug/composeApp-debug.apk`, 15,331,130 bytes, SHA-256 `2c61e464a99b746bfe32fc4e6c9131537b19b6c0c75301a4438d3ca97bf68fdd`. Embedded Rust library remains byte-identical to the prior verified native build, SHA-256 `074de93a1bcd2642f2929fff55e959cbde29c10b7c92d8ce3123751270dc87ee`. No protocol/driver behavior was changed by the UI implementation.

The first integration build exposed a ScatterMatcher.Entry/ScatterParser.Entry type mismatch. Matching by partition and filename corrected it before the successful build. Independent workers reviewed slot evidence, ownership, delayed picker callbacks, layout thresholds and accessibility selection semantics. Coordinator inspected the integrated source diff and whitespace checks.

## Runtime and design limits

No production UI was rendered on Android or Windows here. Phone/tablet sizes, large fonts, keyboard/IME, TalkBack, Windows DPI and physical USB/storage validation remain required. The desktop inspector currently shows session facts; it is not the full operation-review pane in the concept board. Partition headers scroll with content. Compact navigation currently has four labeled transport/activity/settings tabs rather than the proposed three destinations, and toolkits use in-page workspaces rather than full-height sheets. Keyboard shortcuts and exact concept-board fidelity are not certified. Existing capabilities and safeguards take precedence over decorative or unimplemented controls.

The subsequent P-01–P-16/G1–G6 verification is a separate phase. UI build/test success does not close those native/runtime/hardware gates or explain the reported boot-read timeout.

## Subsequent verified audit remediations

All P-01–P-16 and G1–G6 were rechecked against current code after UI verification; the full evidence matrix is in PROGRESS.md. Two reproduced application/host defects were fixed with independent review: P-15 now holds job admission until actual completion, including children and cancellation before body entry; P-10 retains a separate two-second output-drain bound and reports an actionable exit-code/cause diagnostic without accepting incomplete output.

The initial durable red run had eleven cases and five expected failures. A further child-failure-after-body test brings new coverage to twelve cases. Final `:composeApp:assembleDebug :composeApp:desktopTest` passed with **261 tests in 24 suites**, zero failures/errors/skips. The final APK/JNI audit also passed with twelve additional APK-library JNI cases and existing smoke checks. Logs: `build/audit-p10-p15-red.log`, `build/graphite-copper-audit-fixes-final-gradle.log`, `build/graphite-copper-audit-fixes-artifact.log`.

Final APK remains 15,331,130 bytes; SHA-256 `8d1994013fc58abdee2e22e9ea89f4232174b34d82e11f41b66d25f6720d1931`. Native bytes remain unchanged. The earlier UI checkpoint identity above is historical. These fixes do not resolve or attribute the MediaTek boot-read timeout or close native/platform/physical audit gates. Windows process/driver/portable tests must still execute on Windows; CI will not be monitored and its EXE will not be downloaded here.
