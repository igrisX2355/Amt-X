# Amt-X device workbench — replacement design proposal

Status: graphite/copper approved by the user for Android and Windows. Shared workspaces are implemented and available Android/desktop build, domain-test and APK/JNI checks pass. See the [implementation record](../plans/2026-12-17-graphite-copper-implementation.md) for actual behavior, concept adaptations and outstanding Android/Windows rendering checks. The slate/blue UI in 4dcd340 remains recoverable from publication history. Native engine fixes are independent and remain intact.

## Reviewable visual studies

- [Graphite / titanium / copper — recommended](../../ui-redesign/graphite-copper-concept.png), [editable SVG](../../ui-redesign/graphite-copper-concept.svg).
- [Porcelain / cobalt material alternative](../../ui-redesign/porcelain-cobalt-study.svg).
- [Obsidian / ice material alternative](../../ui-redesign/obsidian-ice-study.svg).

The alternatives deliberately use the same geometry to compare materials. They are palette studies, not three independently implemented UI systems. Example partition counts, sizes and connection labels are illustrative. The boards show an MTK session; they do not imply Fastboot provides readback. The native vector board is deterministic; image generation was rejected with HTTP403 (not enabled), so no generated raster asset or new API dependency is required.

## What changes

Replace the presentation hierarchy, not only colors: one device workspace with an explicit connection family, connection overview, ready gate, then a mode-specific toolkit. Device identity and transport ownership remain visible. Android uses dedicated task screens; Windows uses a partition table, operation inspector and event dock. Large Penumbra/library headings disappear into Settings > About.

Recommendation: satin graphite with warm titanium structure and copper controls. A small modeled phone and USB cable seated in a docking recess gives the connection screen a tangible focus. Connection state changes the adjacent label and small cable accent; the object never asserts a connection before actual state arrives. It becomes a small silhouette after connection and is omitted during dense transfer work. No green theme, neon grids, invented telemetry, repetitive nested cards or marketing text.

The warm porcelain alternative is a bright service-bench direction: readable dense table, dark typography, restrained cobalt selection. It is more legible in daylight but less dramatic. Obsidian/ice is a darker glass-console direction; avoid extensive transparency because it reduces text contrast and makes Windows implementation depend on platform effects. Graphite/copper is the approved palette.

## Visual contract

| Token | Proposed value / role |
| --- | --- |
| Canvas | #111214 |
| Primary surface | #1A1B1E |
| Inset / nav | #202124 / #252629 |
| Primary text | #EAE6DF |
| Secondary text | #B9B2A8 |
| Accent | #EDB892; dark #251B14 text |
| Selected row | #40352D with accent edge and semantic selected state |
| Danger | Reserved warm red, accompanied by icon/text and confirmation |
| Geometry | 4dp base; 8/12/16/24/32dp spacing; 6–10dp control corners |
| Typography | Bundled/platform sans after licensing/packaging review; monospace for targets, byte counts and console. No new font dependency assumed. |
| Icons | Cohesive small vector paths, text labels retained. Board glyphs are placeholders, not production icons. |
| Motion | 140–220ms state/selection transitions; reduced-motion equivalent; no permanent decorative animation. |

Tactile effects use bounded vector paths/gradients and a cached connection illustration; no 3D engine or large bitmap pack. Material effects must work through ordinary Compose rendering on both hosts. Do not promise actual Windows Mica without a separate native integration decision. All text contrast and large-font wrapping must be measured on final tokens, not inferred from this board.

## Android layout and navigation

- Device / Activity / Settings are stable labeled destinations with system safeDrawing and IME insets. Toolkit Back returns to the retained connection overview; it does not disconnect or reset files.
- Under600dp: a single task list with 48dp minimum hit targets; no desktop table. At360dp and412dp, partition rows show name and size/slot beneath; a fixed selected-target tray opens Read, Flash or Erase. Actions use a separate full-height operation screen when keyboard, font scale or short height would crowd a sheet.
- At600–839dp: rail and list/detail only if each pane meets minimum usable width; otherwise retain dedicated screens. At840dp+ use constrained two-pane composition. Font scale takes precedence over raw width.
- Connection: modest device object, one family switch, compact file inputs for DA and optional Auth/Preloader under Advanced, stable waiting text with expandable details, Connect/Stop detection. Android USB permission remains the system dialog; never claim silent permission acceptance.
- Ready: factual identity and inventory status; Open toolkit unlocks after actual success. No partition support means an explicit unavailable inventory and available commands, not a fabricated list.
- Partitions: lazy searchable list, exact-name selection, operation sheet; only flashing has inventory-validated Exact/A/B/Both selection using the existing observed-slot rules. No batch read/erase implied. Selecting a target never writes immediately.
- Firmware: scatter/image assignment rows, match status and review; long manifest list has one scroll owner. Selection and chosen files survive tab/task changes within the same session.
- Console: compact commands/history, selectable output, keyboard-aware Run; unsupported MTK raw terminal is not invented.

## Windows layout

-1280x800: labeled rail about160px, pinned header, partition list/table minimum440px and operation inspector about300px; event dock collapses when vertical space is limited. Measurements are logical layout targets and must adapt to DPI scaling.
-1440x900: rail176px, flexible table and inspector320px;1920x1080 gives table room and optionally expanded event history without stretching forms edge-to-edge.
- Smaller logical windows: collapse rail to labeled navigation menu, then switch inspector to task detail. Never keep three squeezed columns or rely on default desktop window size.
- Sticky table header, search, keyboard selection, focused-row state, explicit slot/size columns, selected target identity repeated in review. Remember search/selection per session.
- Task rail: Device, Partitions, Firmware, Information/Console as supported, Activity; Settings at foot. MTK has Information and no Console because no such adapter API exists. The active toolkit determines available destinations. ADB controls and Fastboot commands appear only in their modes.
- Keyboard: Tab focus order, Enter opens/reviews, Esc closes idle sheets, Ctrl+F focuses search. Destructive commands never run through a global Enter shortcut. All advertised shortcuts require explicit implementation/tests.

## Workflow and capability contract

Keep the existing platform adapter, retained Rust session and single connection-family ownership policy. Proposed conceptual states: Idle, Detecting, PermissionPending, Opening, Ready, Reviewing, Running, Complete, RecoverableError, Invalidated, Disconnecting. DA entry, inventory loading and exporting can be separate displayed substates only after the adapter exposes actual events; until then show Opening or Finishing save without invented percent/substage transitions. These are UI concepts to be mapped onto existing state, not invented new engine calls.

1. Only one family may detect or own a session. Switching families requires stopping detection or explicit disconnect. ADB/Fastboot transitions refetch mode-specific identity and inventory.
2. Permission pending shows a stable instruction and preserves DA/auth selections. Permission denial returns a factual state. Android cannot automatically grant ordinary USB Host permission.
3. MTK Connect remains disabled until required DA selection is valid. MTK Ready requires retained DA and fetched inventory; Fastboot may expose partial/no inventory. Unknown lock state remains Unknown. Do not label every successful connection authenticated or unlocked.
4. Exact target is default. A/B/Both follow existing ToolkitSlots.targets evidence: a positively reported base hasSlot or observed _a and _b names; preview expands concrete target names. Read and raw erase select one exact fetched MTK target.
5. Flash review includes device/mode, source, encoded size, target names and bounds, nontransactional multi-image behavior. Erase requires exact-name confirmation. Cancel is available before submission.
6. Running MTK operations have no safe cancellation API. Do not present a working Cancel button. Stop detection is distinct, and an in-flight connection callback may still need to finish before ownership releases.
7. Progress comes from real callbacks. Indeterminate is correct when totals are unknown. Scatter currently drops callback samples, so byte/rate visuals require wiring real state first. Never synthesize speed or completion. Readback is not complete until persistence/export completes.
8. A protocol failure invalidates retained session/inventory and requires reconnect; there is no implicit write retry. GPT changes invalidate partition geometry.
9. File-picker cancellation preserves prior selection. SAF export failure does not claim successful saved output; show the concrete error and only offer supported recovery paths.
10. Activity must include MTK outcomes as well as Fastboot jobs. UI-only history must distinguish persisted records from session-only events; do not imply resumable transfer.

## Penumbra parity and verification boundary

Yes: Windows and Android share the repaired XML final CMD:END completion, XFlash short-status validation and zero-packet/chunk guards. Android endpoint-aware buffered reads and USB Host timeouts are specific to its transport. Windows uses native WinUSB with native COM fallback; no libusb toolkit/filter or driver installation. Preserve bundled tools and stripped single portable EXE delivery. See [transfer audit](../../TRANSFER_RELIABILITY_AUDIT.md) and [Windows USB evidence](../../WINDOWS_USB.md).

Already completed tests remain recorded in PROGRESS.md (249 desktop tests,36 workspace Rust tests,13 vendor protocol tests, final artifact/JNI audits). This design stage makes no fresh runtime, USB or Windows build claim. No Windows CI tracking or executable download is authorized for this stage.

## Implementation slices after design review

1. Extract session-owned operation drafts and capability-derived navigation without changing protocol behavior. Fix transient page-local drafts and real MTK activity/progress plumbing.
2. Introduce tokens, accessible icon primitives, connection dock, inset-aware Android shell and responsive Windows shell.
3. Build partition list/table and mode-specific operation detail/review with existing selectors and safeguards; preserve validated advanced console commands when inventory is unavailable; never enable manual image-target writes without the fetched target inventory.
4. Rebuild firmware/scatter mapping, console/ADB tools, activity, settings/about; exercise all current workflows against a feature inventory.
5. Tests: ownership during permission/open/stop/disconnect, retained drafts, exact/paired slots, invalidated geometry, review-before-write/erase, picker cancellation, progress/export/error states; no tests merely mirroring colors.
6. Actual rendering review at360/412/600/840dp and1280/1440/1920 windows, large fonts, keyboard/IME, TalkBack/focus, DPI and reduced motion. Existing compile/tests do not prove visual quality. Build Android and desktop tests, final diff review, then publish Windows source only when implementation is ready.
7. Hardware gates stay separate: read boot twice and compare hashes to official Antumbra, write/readback and erase on disposable targets, Android SAF and DA reenumeration, Windows WinUSB/COM and portable startup. Do not tick these without device evidence.

## Design-process record

Investigation started2026-12-16 18:41:32 UTC. First reviewed vector board inspected18:56:45 UTC:15m13s elapsed before any production implementation. Three parallel specialist agents cover Android experience, Windows workbench and workflow state audit, per latest user instruction. Production sources and published commit4dcd340 are unchanged by this design work.

## Reference research and checks

Official references fetched directly on2026-12-16 after the web-search service rejected the request:

- [Android adaptive list-detail layouts](https://developer.android.com/develop/ui/compose/layouts/adaptive/list-detail): separate list and detail destinations on compact layouts; panes on sufficient width. Use as layout guidance, not evidence of our implementation.
- [Android accessibility](https://developer.android.com/guide/topics/ui/accessibility/apps): accessible targets, labels and focus behavior remain acceptance criteria.
- [Microsoft Mica](https://learn.microsoft.com/en-us/windows/apps/design/style/mica): material reference only; no claim of native Mica in Compose.
- [Microsoft command bars](https://learn.microsoft.com/en-us/windows/apps/design/controls/command-bar): grouped, contextual commands with overflow for less frequent actions.

HTML copies are in build/ui-redesign-references/. Vector XML parsed successfully; local spec artifact links resolved. Calculated solid-color contrast for primary text/background is13.84:1, secondary8.20:1 and primary-button text9.53:1. This calculation does not establish contrast for every state, illustration, font size or alternative palette. The PNG was visually inspected as a concept board. No production build was needed or run for documentation/graphics changes.


## Specialist critique incorporated

All three specialist investigations completed; their source evidence is in [Android experience](../../ui-redesign/android-experience.md), [Windows workbench](../../ui-redesign/windows-workbench.md) and [workflow state map](../../ui-redesign/workflow-state-map.md).

- Gate MediaTek Connect on required DA. The board now shows Select DA to connect while no DA is selected. Optional Auth/Preloader remain reachable under Advanced.
- The board is a scaled study, not dp proof. On360dp Android, reduce illustration height to120–160dp, omit it for the IME, reserve tray space and keep every action at least48dp. Settings has a text label. At600dp prefer a rail plus single task until there is adequate two-pane width.
- Preserve ToolkitSlots.hasSlot semantics, including a positively reported base hasSlot even when both suffix names are not enumerated. Do not infer slots from a suffix alone.
- Hoist draft/console/scatter selections and operation ownership before permitting navigation during work; current conditional-page remember is insufficient.
- Fastboot has image/phase progress, not universal byte throughput. MTK scatter drops callback samples and requires real plumbing; no synthetic rate/ETA.
- Android SAF export has no distinct phase callback and deletes cached temporary content on exit. Do not offer retry export or a distinct live Exporting phase without a reviewed adapter change.
- Connect currently returns a result without separate DA-entry/GPT events; do not animate through those as if observed.

- Windows critique also incorporated: the MTK board uses Information rather than an unsupported Console, shows illustrative device identity, and disables flash review until an image is selected. Its file hint does not constrain supported files to .img/.bin. The pictured desktop viewport is a scaled composition study, not an actual1280px runtime capture. Advanced fallback means validated console commands, never bypassing fetched image-target requirements.
