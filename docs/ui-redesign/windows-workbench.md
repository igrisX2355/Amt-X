# Windows workbench design investigation

Design only, 2026-12-16. No production source, protocol behavior, packaging or build was changed. This investigation owns this document; the coordinator owns the consolidated specification and visual board. Measurements below are logical Compose units at 100% scaling, not physical display pixels. At 150% scaling a 1920×1080 display has roughly the layout capacity of a 1280×720 window.

## Evidence and diagnosis

Inspected `composeApp/src/commonMain/kotlin/dev/amtx/App.kt`, `ConnectionWorkspace.kt`, `MtkScatterWorkspace.kt`, `domain/ToolkitSlots.kt`, `composeApp/src/desktopMain/kotlin/dev/amtx/Main.kt`, `ARCHITECTURE.md`, and `tools/windows-portable/README.md`.

The current presentation is a 180-unit navigation column next to one vertically scrolling page (`App.kt`). Toolkit navigation is another surface inside that page. Connection, identity, tabs and operations repeatedly restart the same heading/card hierarchy. The MediaTek partition list navigates away to a separate write panel rather than leaving the inventory beside the operation. Information presents partition names as wrapped text; scatter presents vertically stacked entries. The desktop has available space but lacks a stable relationship between selected device, fetched target, source image and pending action. Recoloring those cards would preserve this problem.

The underlying operations already provide the right building blocks: retained DA session; mutually exclusive transport families; exact inventory selection; observed A/B expansion; confirmed writes; ordered batch with stop-on-error; readback; typed raw erase confirmation; bounded console. The replacement should expose these relationships in one stable workspace rather than invent another abstraction above them.

`Main.kt` supplies native file dialogs and a folder chooser, and suppresses ordinary window close while the shared busy signal is true. It does not currently prescribe a desktop window size or minimum usable size. Any exact layout requires explicitly implementing initial/minimum bounds and responsive behavior. Keep ordinary Windows title-bar behavior initially; a custom title bar is separate engineering work.

## Official design references and derived decisions

The web search tool rejected this session with HTTP 400. The following official pages were retrieved directly with Python `urllib.request`; the conclusions below are paraphrases, not screenshots or copied designs.

| Official reference | Verified principle | Amt-X decision |
| --- | --- | --- |
| [Microsoft Mica](https://learn.microsoft.com/en-us/windows/apps/design/style/mica) | Foundation, commanding layer and contiguous content layer create hierarchy; Mica is opaque, has fallback states and is not arbitrary blur. | Use three restrained opaque surfaces in Compose. A continuous table and inspector establish hierarchy. Native Mica is optional future integration, not a promised material in a Compose drawing. |
| [Microsoft navigation basics](https://learn.microsoft.com/en-us/windows/apps/design/basics/navigation-basics) | Flat peer destinations and list/detail relationships should not require repeated up/down navigation. | Keep device context pinned while changing Partitions, Firmware and Console. Selecting another partition updates the inspector without pushing another desktop page. |
| [JetBrains Rider new UI](https://www.jetbrains.com/help/rider/New_UI.html) | Tool-window visibility, placement and compact mode let density follow task and available space. | Permit collapsing the event dock and changing table density. Do not build arbitrary IDE docking; two sensible presets suffice. |
| [VS Code user interface](https://code.visualstudio.com/docs/getstarted/userinterface) | Primary work region, side regions, panel and status bar have distinct responsibilities. | Inventory is the primary work region; inspector is operation preparation; bottom dock holds command output and events; status bar holds transport state. |
| [Microsoft keyboard interactions](https://learn.microsoft.com/en-us/windows/apps/design/input/keyboard-interactions) | Keyboard navigation, access keys and shortcuts are distinct parts of keyboard support. | Implement focus traversal and visible focus before advertising accelerators. No shortcut submits a destructive operation globally. |

These references establish practical desktop conventions, not evidence that a particular color or illustration is attractive. The proposed material treatment remains a design judgment to review in rendered artifacts.

## Direction A: graphite and copper instrument bench — recommended

A contiguous dark working plane framed by a warm graphite navigation strip. Copper marks the active task, selected row and single primary review action. Typography, fine rules, aligned numeric columns and consistent vertical rhythm carry the density. The connection overview has a tangible phone/cable object; the working toolkit uses a compact silhouette and factual identity instead of a hero illustration.

Stable left destinations: Device, Partitions, Firmware, Console, Activity; Settings at the foot. Show mode/capability-derived destinations. In an MTK session Console is absent or explicitly unavailable because the connector exposes no MTK raw terminal. ADB uses Device controls and Console; Fastboot uses Partitions/Firmware and Console. Activity is a view of actual operation events, not an invented job scheduler.

Device overview contains the connection-family switch, identification, DA file, optional auth/preloader files, Connect/Stop detection and diagnostics. Connected overview contains actual information and Open toolkit. The mode switch cannot silently disconnect or acquire an occupied transport. Returning to overview preserves the retained session and draft files.

The primary Partitions view is inventory left and operation inspector right. Table selection only changes the selected target. Inspector tabs Flash, Read and Erase appear according to capabilities. Fastboot has Flash only; MTK has all three; ADB offers information/controls rather than a misleading flash table. Read and erase always target one exact fetched partition. Slot selection belongs solely to Flash.

### Exact default geometry

Coordinates include a reserved 32-unit native title bar for specification purposes; actual OS decoration insets must be measured. Bounds are `(x, y, width, height)`. Pane separators sit in the stated gaps. Each pane owns its own scrolling; the entire application does not scroll.

| Region | 1280×800 | 1440×900 | 1920×1080 |
| --- | --- | --- | --- |
| Native title | 0,0,1280,32 | 0,0,1440,32 | 0,0,1920,32 |
| Navigation | 0,32,160,744 | 0,32,176,844 | 0,32,208,1024 |
| Pinned identity band | 160,32,1120,104 | 176,32,1264,104 | 208,32,1712,120 |
| Inventory search/toolbar | 184,152,728,40 | 200,152,848,40 | 240,176,1232,40 |
| Sticky table column header | 184,208,728,32 | 200,208,848,32 | 240,232,1232,32 |
| Table row viewport | 184,240,728,384 | 200,240,848,452 | 240,264,1232,536 |
| Operation inspector | 936,152,320,472 | 1072,152,344,540 | 1504,176,384,624 |
| Event/output dock | 184,648,1072,128 | 200,716,1216,160 | 240,824,1648,232 |
| Global status strip | 0,776,1280,24 | 0,876,1440,24 | 0,1056,1920,24 |

At 1280 the default dock shows a header, actual current state and two or three event lines; expanding it reduces the table viewport. At 1920 the additional height is useful history, never enormous controls. Inspector form content has a maximum width of 384 and uses a local scrollbar at large font scale, with its review action in a separate sticky footer. No field or target name may be clipped behind that footer.

Inventory columns at 1280: Name 280, Size 112, Slot 64, Offset 176, remaining 96 for padding/status. At 1440 add 120 to Name. At 1920 Name 464, Size 144, Slot 80, Offset 240, Status 240, padding 64. Offset is MTK-only because that geometry exists in fetched GPT. Fastboot unknown size is written as Unknown; unavailable address is omitted. Slot A/B is a syntactic suffix unless a matching pair was positively observed; only a confirmed pair unlocks paired target expansion. No invented partition type, read speed or health metric.

Identity band: left title plus connected mode, device identifier and inventory completeness; right Connection overview and Disconnect. On narrow or high-font layouts, secondary details move into an information disclosure without hiding the target identity. Fastboot and MTK labels are session facts, not a claim that the device is unlocked or fully authenticated.

Below 1120 logical width, navigation becomes a labeled menu and table+inspector remain only if Name has at least 240 and inspector at least 300. Below approximately 900, selecting a row opens a dedicated operation detail view; Back returns to the same selection/filter. Below 720 use the Android-style single-task composition with desktop keyboard/file-dialog behavior. Height below 720 collapses the dock to a 32-unit summary and moves long operation forms to full detail. Font scaling can trigger these changes earlier.

### Operation surfaces

**Partitions:** search is local over actual fetched names; default order preserves device inventory. Keyboard selection and sort do not modify the prepared write plan until explicit selection. The inspector repeats exact target, size, address where available, operation and source file. A/B/Both expands concrete names immediately beneath the selector. Double-clicking a row opens/prepares detail, never starts a transfer.

**Firmware:** reuse inventory/table geometry, replacing rows with manifest mapping: checkbox, manifest partition, matched image, expanded target names and match status. Folder/manifest controls are pinned above the mapping; Select available and Clear act only on eligible matched rows. Inspector shows selected count, ordered plan and concrete rejection reasons. Missing image, ambiguous filename and target absent from inventory are distinct row states. Preserve the full source filename with tooltip/copy rather than presenting only a generic extension.

The reviewed batch is immutable and ordered. The final confirmation shows mode/device, source→target mapping, actual size information available, overwrite warning, and stop-on-first-failure behavior with earlier writes retained. A PGPT/SGPT mutation must stand alone and requires fresh geometry afterward. Do not introduce arbitrary drag-to-reorder until the planner supports and validates that explicitly.

**Console:** promoted to a full work area for ADB/Fastboot commands. Presets fill the editor; Review & run retains existing confirmation and command validation. Device mode and identifier sit beside the prompt. Long output is selectable monospace text in a bounded scrolling region. Firmware DATA transfers remain in reviewed image workflows. The global bottom dock shows events for the same session; it does not become a host shell. The current output bound is 128 KiB and command length bound is 4096 characters.

**Transfer dock:** tabs Events / Output, plus a persistent operation summary. Real callbacks can supply completed/total bytes and progress. Missing totals remain indeterminate. Fastboot currently supplies job step/log state, not trustworthy per-byte telemetry; MTK scatter currently discards byte callbacks. Wiring shared observable progress is required before showing those figures. Speed/ETA are omitted by default. Any later speed display must be derived from real monotonic samples and suppressed while insufficient samples exist. Completing write bytes does not complete readback persistence/export.

During running MTK work, disable target changes, family switching, disconnect and ordinary close according to existing ownership rules. Preserve navigation restrictions until verified state ownership allows safe viewing. No Cancel transfer button: no safe cancellation API exists. Stop detection is a separate pre-operation control. On error retain completed targets and exact error; require reconnect when the session is invalidated. No automatic retry, rollback or resumability claim.

## Direction B: porcelain job folio — structurally different alternative

A bright document-oriented service desk: ivory canvas, navy text and cobalt rules. Top navigation replaces the permanent left rail. The central object is a prepared operation folio, with explicit Source → Targets → Review stages. Partition browsing is a full-width destination, while preparing an operation replaces it with a bounded two-column document. There is no simultaneous target table/right inspector and no permanent event dock. An execution strip expands into a full-height run sheet only after confirmation. This changes navigation and task emphasis, not just palette.

| Region | 1280×800 | 1440×900 | 1920×1080 |
| --- | --- | --- | --- |
| Native title | height 32 | height 32 | height 32 |
| Top task navigation | 0,32,1280,64 | 0,32,1440,64 | 0,32,1920,64 |
| Device identity | 48,112,1184,80 | 64,112,1312,80 | 160,120,1600,88 |
| Stage navigation | 48,216,1184,40 | 64,216,1312,40 | 160,232,1600,40 |
| Folio body | 48,280,1184,416 | 64,280,1312,516 | 160,296,1600,680 |
| Execution summary | 0,720,1280,56 | 0,820,1440,56 | 0,1000,1920,56 |
| Status | bottom 24 | bottom 24 | bottom 24 |

At 1280 the operation document uses two 576-unit columns separated by 32: source and exact target selection left, summary/review right. At 1440 columns are 640 each; at 1920 use 760 each with an 80 gap. Documents stay centered and capped at 1600. Inventory itself uses full-width rows; selecting Prepare opens the operation folio and Back restores inventory. Firmware has one assignment table followed by a dedicated review stage. Console is a full-width terminal document. Activity is an explicit run-sheet destination.

Advantages: strong editorial hierarchy, daylight readability, fewer persistent panes, useful for occasional operators following a staged procedure. Risks: additional navigation during repeated partition work, loss of simultaneous inventory context, potential wizard fatigue. Recommend direction A for the current repeated device-service workflows; keep B as the meaningful alternate if the user prefers a calmer document workflow. The root board's porcelain/cobalt artifact intentionally shares A's geometry and is only a material study; it does not visualize this alternative layout.

## Recommended tokens and interaction contract

Align direction A with the coordinator's graphite/copper board:

| Token | Value / use |
| --- | --- |
| Canvas | `#111214` |
| Main working plane | `#1A1B1E` |
| Navigation | `#202124` |
| Fields / inset regions | `#252629` |
| Primary text | `#EAE6DF` |
| Secondary text | `#B9B2A8` |
| Copper / primary | `#EDB892`, foreground `#251B14` |
| Selected row | `#40352D`, 3-unit copper leading rule |
| Divider / control boundary | `#47484D` / `#73747A`, adjusted after contrast measurement |
| Danger | `#FFA39E`, text/icon plus explicit confirmation |
| Warning / partial inventory | `#F0CB83`, text/icon |
| Successful result | copper check plus Completed label; no green theme |
| Focus | 2-unit warm white outer outline, 2-unit separation from control |
| Spacing | 4-unit base; 8, 12, 16, 24, 32 |
| Corners | 4 fields, 6 controls, 8 transient surfaces; no pill-shaped table rows |
| Elevation | flat table/inspector; only menus/dialogs receive a soft bounded shadow |

Windows typography: Segoe UI through installed system font if supported by the actual Compose host resolver; verify fallback instead of assuming a family string resolves. Body/control 13–14sp, section 18sp semibold, connection title 26sp, metadata 12sp. Monospace 12–13sp for partition names, paths, addresses and console; verify an installed family or bundle a reviewed licensed font. Android uses its native platform font with shared hierarchy rather than importing Windows fonts. At large font scale controls grow and metadata wraps. Tiny uppercase section captions never contain essential operation instructions.

Icons are a cohesive local vector set: device, partition stack, firmware document, terminal, activity, settings, folder, reconnect, disconnect, warning and copy. Use 18/20-unit icons with adjacent labels. Do not depend on Unicode symbols having identical shapes across Windows/Android. No icon pack dependency is needed for this set. Mode-specific capability determines visibility and enabled state, not icon styling.

Control states: hover adds a subtle neutral fill; pressed darkens the same fill; focus has an independent outline; selected has a persistent leading rule and accessibility selected semantics; disabled retains a legible label and nearby reason; busy keeps width and label stable with a small indicator. Error is attached to the relevant source/target field and repeated in operation summary when submission fails. No state depends only on color.

Keyboard: Tab/Shift+Tab between navigation, search, table, inspector and dock; arrow keys and Home/End inside table; Space selects an eligible firmware checkbox; Ctrl+F focuses current view search; Ctrl+1…5 selects available destinations only while allowed; Ctrl+J toggles dock; F6 cycles regions; Esc dismisses idle transient UI or returns from operation detail. Enter on an operation opens review; final destructive submission requires focused explicit confirmation. Typed erase confirmation remains exact and case-sensitive. Native pickers retain ordinary Windows shortcuts. Context menus may duplicate visible actions, never be their only location. All proposed shortcuts require implementation and verification.

Motion: 120ms hover/focus, 160ms selection/pane disclosure, 200ms connection state transition. No animated rows rearranging under pointer; no continuous cable flow, rotating object or particles. Reduced motion uses immediate state changes. Progress may animate only to actual reported values; no easing that fabricates advancement or reverses completion.

## Embedded device object: useful boundary

On idle connection overview, a local vector phone and USB cable seated in a small recess provides recognizable physical context. Adjacent text states Not connected / Waiting / Permission needed / DA opening / Ready; the object itself is not a status authority. Highlight the cable only when the transport really owns a session. Do not infer handset make/model, USB topology or boot state from the generic silhouette.

On Windows, constrain this object to roughly 180×180 within the connection overview beside actual file/setup fields; at 1280×800 keep total connection artwork height under 200. On Android it can occupy a compact 160–200-unit region before connection; collapse it when DA/auth/preloader fields, large fonts or the keyboard require space. During dense toolkit and transfer work it becomes a 24–32-unit device silhouette or disappears. A full-screen 3D hero during writes is ornamental and displaces the target/source facts needed to prevent mistakes. Use cached Compose vector/gradient rendering; no live 3D engine, video, web view or external asset download.

## Complete current operation mapping

| Existing behavior / entry | Proposed home | Capability and preservation constraint |
| --- | --- | --- |
| ADB/Fastboot detect, preferred device, connect/reconnect, stop detection | Device overview | Multiple candidates require explicit selection; permission/unauthorized instructions remain factual. |
| Android USB permission | Device overview and system dialog | Preserve OS prompt; Windows must not show a fake Android permission action. |
| Toolkit open / connection overview / disconnect | Pinned device band | Returning to overview preserves session; explicit disconnect releases ownership. |
| Device essentials/all fields and inventory notes | Device overview | Unknown/partial information stays explicit. |
| ADB reboot and reboot-to-bootloader | Device > Controls | Current connected authorized target; mode change requires fresh inspection. |
| ADB presets: getprop, lock property, by-name links, storage, battery, kernel | Console | Presets fill command; Review & run before execution. |
| Fastboot presets: getvar all/unlocked/current-slot/is-userspace, reboot/bootloader, set active A/B | Console | Preserve supported command validation and review; output may be partial. |
| Custom bounded ADB/Fastboot command | Console | Device command, never host shell; image DATA operations stay elsewhere. |
| Single Fastboot partition/image write | Partitions > Flash | Exact fetched target, source picker, observed A/B expansion and confirmation. |
| Platform firmware folder/manifest/matched rows, select/clear, single-row Select | Firmware | Selecting a row prepares inspector; never starts a write. |
| Fastboot batch review / sequential run / bounded event log | Firmware > Review and dock/Activity | Ordered plan, preflight, stop-on-first-error and earlier writes preserved. |
| MTK identify | Device > MediaTek overview | Available before DA session; show actual probe result and details. |
| MTK DA/auth/preloader choose/change/clear | Device > Connection files | DA required; auth/preloader optional, preserved between idle views. |
| MTK connect/wait/stop, session diagnostics | Device overview | Retain serialized DA worker; do not overlap Platform discovery. |
| MTK fetched partition name/address/size | Partitions table | Actual GPT only; invalidation removes write eligibility. |
| MTK single image write and exact/A/B/Both | Partitions > Flash | Confirm concrete expanded names and actual bounds. |
| MTK firmware folder/manifest/select available/clear/batch | Firmware | Reject ambiguous/missing targets, duplicate expanded targets and combined GPT mutation. |
| MTK save image/readback | Partitions > Read | One exact target and native save dialog; exclusive output and completion after persistence/export. |
| MTK raw erase | Partitions > Erase | One exact fetched target; typed exact name before submission. |
| Fastboot activity | Activity and event dock | Existing job controller supplies actual log. |
| MTK write/read/erase/scatter results | Activity and event dock | Requires shared event plumbing; currently mostly page-local text, not already durable history. |
| Engine availability, versions, platform components, license/about information | Settings > About | Penumbra/library identity belongs here, not as a dominant workspace heading. |

## Delivery and Android relationship

Keep native Windows WinUSB and COM/VCOM fallback. No UI concept introduces a libusb filter, driver wizard, installed runtime, elevation requirement, external adb/fastboot selection or PATH fallback. Preserve bundled tools and DLLs, the private JVM, cache integrity checks and one portable EXE with no installer. Device driver association can still be required by the OS; show specific connector errors rather than claiming the UI installs drivers. The source documentation itself notes physical WinUSB/COM verification remains outstanding.

Share device/session models, capability derivation, exact planners, operation drafts, event state, tokens and icon paths with Android. Compose the shell separately: desktop shows simultaneous inventory/inspector/dock; Android presents list → operation → review with 48dp targets and keyboard-aware controls. Do not scale the desktop table down, add desktop docking handles on phone, or call a narrower table a mobile layout. Data retention and ownership rules must agree even when the presentation differs.

## Independent review of root visual board and consolidated proposal

Reviewed `graphite-copper-concept.png` visually and its SVG geometry, plus `docs/superpowers/specs/2026-12-16-device-workbench-design.md`. The board successfully replaces repeated cards with a table/inspector relationship and keeps read/erase exact. It is a conceptual window approximately 1055×665 within a larger board, not a verified 1280×800 screenshot. The exact viewport table above should govern implementation and supersedes approximate rail widths in the consolidated prose only after coordinator acceptance.

Corrections required before implementation:

1. Connected header needs a real device identifier/model when supplied, not only MediaTek · Connected; the review must repeat it. Unknown identity is explicit.
2. The board enables Review flash while showing Choose image. That is illustrative, but production must disable review with an attached Select image reason until valid source/target selection exists.
3. The MTK board shows Console in the rail. Hide/mark unavailable under MTK; no raw terminal API is present. The board's Flash/Read/Erase set must not carry over to Fastboot.
4. The slot chips must be visibly eligible only for actual paired targets. A suffix alone does not prove a pair; read/erase must remove the slot control entirely.
5. The board uses a file-extension hint `.img or .bin`. Current desktop picker is not restricted to these and valid MTK inputs may use other names. Use Image file unless verified formats are deliberately specified.
6. Seven rendered rows and a slim activity line do not validate dense table usability, long paths, 200% text or active-transfer feedback. Produce those populated states during implementation and measure layout, focus and contrast.
7. The consolidated proposal says manual advanced fallback when inventory is unavailable. Preserve the existing validated console fallback; do not introduce manual image-target writes without inventory under that phrase. Current single-image flash readiness requires fetched partition membership.
8. Native title controls in the board are sketches. Retain genuine OS controls until resize, maximize, snap, focus and close interception are explicitly implemented/tested.

No compile, Gradle, CI, Git operation or hardware test was run for this design investigation. Verification at this stage is source/capability tracing, official reference retrieval, geometry arithmetic and visual review of the coordinator's board. Rendering at exact viewport/DPI sizes and real USB operation verification remain implementation gates.
