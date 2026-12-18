# Replacement workbench: workflow and capability audit

Design investigation only, 2026-12-16. No production sources changed and no build or hardware test performed by this agent. This audit supports the replacement design proposal; it does not certify the rejected UI.

## Source inventory

- `composeApp/src/commonMain/kotlin/dev/amtx/App.kt`: app-owned connection states and Fastboot job controller (43–61); page-local flash drafts (212–227); MTK drafts and operation flags (419–445); retained MTK detection/DA/GPT flow (510–564); read, erase and write handlers (622–726); Fastboot-only activity (738 onward).
- `ConnectionWorkspace.kt`: retained state holders (21–34), ADB/Fastboot detection and inspection (46–73), explicit toolkit gate (85–112), inventory selector (135 onward), device terminal (175 onward).
- `MtkScatterWorkspace.kt`: transient manifest draft, fetched-target matching, bounded nonduplicate plan, full preflight followed by sequential writes; callback values currently discarded at line80.
- `domain/DeviceService.kt`: authoritative connector capabilities and methods. There is no Fastboot readback method, no MTK raw command terminal, and no safe native transfer cancellation API.
- `domain/ToolkitModels.kt`: exact/A/B expansion and factual Fastboot/ADB inventory interpretation; `ConnectionOwnership.kt`: session ownership regardless of visible page.
- `domain/FlashJobController.kt`: app-scoped latest Fastboot job, validation/write events and bounded log. This is not a persisted or resumable job database.
- Android `MainActivity.kt:55` and desktop `Main.kt:28`: Back/window close suppressed while app reports busy. Android `platform/AndroidUsbHost.kt:486–532`: native read to cache, verified-length check, SAF export and failure cleanup.
- `rust/native/src/mtk_session.rs`: JNI registry for serialized retained DA sessions; `rust/native/src/android_mtk.rs`: Android callback transport. Shared Penumbra code lives in `vendor/penumbra/core/src/da/`.

## Capability contract

| Active mode | Device / inventory | Flash | Read image | Erase | Console |
| --- | --- | --- | --- | --- | --- |
| ADB | Authorized shell properties and permission-dependent partition names; names do not prove access or sizes | No general ADB partition-flash API | Not implemented | No dedicated erase API | One bounded device shell command; existing confirmation and output limit |
| Fastboot | Responsive bootloader queries; only reported partition sizes become inventory; partial or empty inventory is possible | Individual image and matched firmware/scatter plan through Fastboot capability | **Not implemented**; do not show MTK Read as a Fastboot action | No dedicated connector method; advanced supported protocol commands remain possible after review | Bounded protocol command, presets/getvar/slot/reboot; not a host shell |
| MTK retained DA | DA connect plus nonempty fetched GPT; selected DA/auth/preloader preserved | Exact individual image or scatter plan; paired slots only after factual inventory validation | Full one exact fetched partition, new destination only | Raw one exact fetched partition after typed-name confirmation | **Not implemented**; do not invent an MTK custom-command terminal |

Read/Flash/Erase in the graphite/copper board must remain explicitly MTK context. The parent proposal already says the board is MTK and does not imply Fastboot readback. Carry that guard into every production navigation/action builder. ADB partition names must never enable write or read controls by association with a common partition component.

## Existing connection path and replacement presentation

### ADB / Fastboot

1. Explicit Connect starts polling ADB and Fastboot; multiple candidates require selection. No source-backed justification exists for silently choosing an arbitrary device.
2. Android USB Host permission is requested if required. ADB target authorization is a separate target-device prompt; neither implies an unlocked bootloader.
3. `inspectDevice` establishes actual protocol access and gathers information/inventory. Connection success may have no partitions; command/info tools still work.
4. Ready unlocks Open toolkit. Snapshot stays in the app-owned state when its overview/toolkit is hidden. Reboot commands invalidate the snapshot and require reconnect.
5. Current UI Disconnect clears the platform snapshot; it does not invoke a general connector platform-disconnect API, which does not exist. Do not advertise that it terminates every underlying ADB server/session or changes target mode.

### MediaTek

1. Choose device-compatible DA, optional auth and preloader/EMI. File labels and selections persist during detection and permission reenumeration.
2. `beginMediaTekDetection` acquires family ownership. Polling accepts supported BROM/preloader candidates; transient native discovery failures are diagnostic detail, not rapidly replacing foreground messages.
3. Android permission detachment keeps detection waiting. Denial is explicit. Windows discovery happens in the native backend rather than relying on Android-style USB inventory.
4. `connectMediaTekWithPreloader` enters DA and fetches partitions. Nonempty fetched inventory is the current retained-session success gate. Do not invent separate chip/lock/handshake progress percentages: current connector connect returns one result, not stage events.
5. Adopted DA remains open after detection cleanup. Failed/stopped unadopted attempts disconnect in noncancellable cleanup before `endMediaTekDetection` releases ownership. Stop detection must not visually imply synchronous native I/O abortion.
6. Ready exposes Open toolkit. Explicit Disconnect waits for backend closure before clearing visible inventory. Another family cannot start while this session owns transport, even if Settings or Activity is visible.

## Operation paths

### Individual flash

Fetched target → source image → Exact default → optional factual A/B/Both expansion → immutable concrete-target review → validation → sequential native writes → outcome. Selected target row alone never submits a write. For an observed shared partition, slot choice must not duplicate it. MTK insists all concrete names exist in fetched GPT. Fastboot can also expose `has-slot` metadata; preserve existing domain semantics rather than guessing slot pairs by suffix alone.

Current `ToolkitSlots.targets(EXACT)` returns the validated syntax directly; membership and bounds are callers' responsibilities. The replacement action model must still validate membership where the inventory workflow requires it, not treat the slot helper as authorization.

MTK individual write currently reports each target's callback independently; Both resets the current callback for the second target. Show “target2 of2” plus that target's byte progress. Do not claim a cumulative monotonic two-partition bar unless accumulated totals are explicitly calculated.

### Firmware / scatter

Folder → actual scatter manifest → unambiguous image matching → fetched-target/slot eligibility → explicit selection → bounded unique concrete plan → review → **all files encoded-size/readability preflight first** → per-image sparse validation and write. Stop on first error and report completed count; earlier writes remain. Partition-table image must be an isolated write followed by reconnect. No automatic write retry, rollback or resumed transfer exists.

Current MTK scatter ignores callback samples and offers only image index/result text. The new dock must remain indeterminate inside that image until actual callback samples are wired into state. Fastboot likewise currently reports validation/write phases and image counts, not accurate per-byte throughput.

### Read / save

MTK exact fetched target → create new output → native full-length read → verify native/cache length → Android SAF export and flush/close → successful saved outcome. Native read completion and saved-file completion are distinct. Current Android export has no progress event to UI; an “Exporting” phase needs explicit adapter event support, or display honest “Finishing save” until the suspend call returns. Failed exports may delete incomplete documents; if deletion fails, show its concrete URI/error rather than claiming a valid backup or retryable cached copy. The cache is removed in `finally`; offering “retry export from cache” would require a deliberate new retention API, not UI alone.

### Raw erase

MTK exact target → review name/size/device → type exact name → raw full-partition erase → completion. No A/B/Both picker, filesystem-format claim or background cancellation. GPT erase invalidates geometry. Flash/read/erase errors currently invalidate the retained inventory in UI; reconnect before new operations.

## Retained state gaps to fix in presentation architecture

1. The connection states and Fastboot controller are app-owned, but many operation drafts are not. `PlatformPage` holds chosen source, slot and manifest in `remember`; removing its conditional toolkit branch discards them. MTK page holds selected target/image/results locally; changing app section removes that composition and loses them. MTK scatter state is destroyed just by changing its toolkit tab because `MtkScatterWorkspace` is conditional.
2. Device terminal command/output is local to its conditional panel; leaving Commands loses it. It must move to bounded session-owned history if retention is promised.
3. Current Activity stores only the latest Fastboot job; MTK outcomes remain transient local text. A unified replacement activity view needs real operation events and bounded storage. Session-only versus persisted history must be labeled correctly.
4. Picker callbacks can complete after navigation changed. Preserve prior selection on cancellation; bind successful callback to original session/draft and reject stale session identities. Never apply a late picker result to another target device.
5. Current broad busy flags guard navigation. Relaxing them to permit browsing is safe only after running operations and their busy/progress state survive removal of a page composition. Do not remove navigation locks first and accidentally cancel a page coroutine while native I/O continues.

Proposed state ownership: app-session controller owns family, session identity/generation, actual connector snapshot, capability map, operation draft per task, immutable review plan, active operation, bounded event history and transport ownership. Responsive UI owns only pane placement, focus, expansion and scroll. Drafts persist across navigation in the same session; reconnect must revalidate targets/geometry and invalidate pending review. Process-death persistence of an active transfer is not supported and must not be implied.

## Proposed state graph, with honest observability

`Idle → Detecting → PermissionPending? → Opening → Ready → Reviewing → Running → Complete`

`Running(read) → FinishingSave → Complete` only with honest observable boundaries; errors enter either `RecoverableInputError` before transfer or `InvalidatedSession` after protocol/session failure. DA entry and GPT load can be conceptual substates of Opening, but distinct live labels need real source events. `Disconnecting` holds ownership until closure completes. Stop detection can enter `StoppingDetection` until cleanup completes. No native `CancellingTransfer` state exists.

Input validation errors should preserve the connected session when backend evidence says it remains usable; do not blindly turn every future UI validation failure into a disconnected device. Existing conservative adapter invalidation behavior remains until explicitly reviewed.

## Penumbra Android / Windows boundary

The shared vendored XML completion handling (require final CMD:END), XFlash short-status rejection and zero negotiated packet/chunk guards are protocol code used by both hosts. They remain independent of this visual replacement. Android's endpoint-size-aligned receive, buffered remainder and callback timeout changes live in `rust/native/src/android_mtk.rs`; they are not a Windows driver fix. Windows keeps its native WinUSB/COM adapter and bundled tools, portable single EXE, no libusb filter dependency. The source distinction supports answering “Windows too” precisely; it does not prove Windows hardware readback.

The existing test totals and earlier artifact checks are recorded in `PROGRESS.md` and `docs/TRANSFER_RELIABILITY_AUDIT.md`. This design audit ran none again. Still pending: physical Android boot read repeated/hash compared to official Antumbra, SAF failure/reenumeration, disposable-target write/readback and raw erase, Windows WinUSB/COM DA transfer and standalone EXE startup.

## Critical implementation checks

- Capability-derived actions: Fastboot/ADB never inherit MTK Read or raw erase; MTK never gets an unsupported terminal. Unknown inventory remains explicit.
- Exactly one transport family during detection, permission, opening, retained session, stopping and disconnect. Changing destination never releases it.
- Keep drafts and command output on toolkit/back/tab changes; stale picker/session generations cannot target a new device.
- Exact defaults; factual pair expansion; shared partition once; duplicate targets rejected; GPT changes invalidate reviews and inventory.
- Review is immutable and device-specific; confirm cannot double-submit. Only reviewed preflighted source/targets execute; no implicit retry after partial writes.
- Real progress only; MTK Both per-target status; scatter callback wired before byte/rate graphics; zero/unknown totals indeterminate; complete only after native completion and export.
- Stop detection waits for cleanup; no false transfer Cancel; window/Back behavior remains guarded while native operations own resources.
- Read output no-overwrite and incomplete-document cleanup errors preserved; erase typed-name confirmation and exact target retained through modal focus changes.
- Phone/tablet/desktop accessibility and keyboard review must use rendering/runtime evidence, not compile tests alone.
