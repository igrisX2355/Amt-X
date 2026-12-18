# Android experience: investigation and replacement map

Design investigation only. No production changes, build, hardware test or visual-runtime validation was performed by this specialist. Reviewed the current shared UI, Android entrypoint, ownership/slot models, progress record, graphite/copper concept PNG and replacement workbench spec. App.kt and ConnectionWorkspace.kt hashes match the publication checkout under build/github-windows. Line references below describe the inspected source and will move after implementation.

## Findings grounded in source

| Evidence | Consequence | Required replacement |
| --- | --- | --- |
| App.kt:62–66 hardcodes slate/blue; 67–69 uses one compact branch below720dp; 114–124 stacks header, scrolling content and text buttons | The phone looks like stacked configuration forms. At600dp it still uses the phone stack without considering useful tablet space | New composition, material and task hierarchy; geometry responds to both available width and font scale |
| App.kt:129–146 has a180dp desktop rail, with the same content inside an outer scrolling column | Current large-screen behavior is only a wider version of the same forms | A dedicated Android600dp adaptation; do not inherit desktop table density |
| App.kt:576 and MtkScatterWorkspace.kt:44 cap inner scroll containers at360/420dp, inside the App outer scroll | Competing scroll surfaces make long inventories and manifests awkward on a small phone | One scrolling owner per task; pinned action tray outside the list |
| App.kt:482–493 uses side-by-side file buttons and filenames; MainActivity.kt:69–95 launches SAF pickers | Long DA/preloader names consume scarce width; a URI substring is not necessarily a friendly display filename | Full-width file objects with separate label, selected-name line and48dp change action; resolve provider display names through existing Android document access |
| ConnectionWorkspace.kt:133–154 uses a dropdown for every partition; App.kt:577–586 exposes a list whose tap changes to Flash | Partition discovery and destructive intent become coupled | Searchable inventory; selecting a row opens a neutral target detail. Flash requires a separate intentional action |
| ConnectionWorkspace.kt:165–176 prints key/value information and a joined partition-name string | Factual data is present but lacks hierarchy | Essentials as a two-column definition list when space permits; full fields as readable rows; partitions in their own inventory view |
| ConnectionWorkspace.kt:180–207 combines presets, command input, output and review in one card | Keyboard can push the command/review below the visible area; output is boxed into220dp | Dedicated console screen, focused command composer above IME, flexible selectable output |
| App.kt:736–754 only displays Fastboot activity; MTK results are local to its page | A universal-looking Activity destination silently omits MTK outcomes | Shared UI event reporting for actual MTK outcomes, explicitly session-only until persistence exists |
| MainActivity.kt:55 blocks Back while busy; 99–103 locks orientation and keeps screen on | Native transfers have no safe cancellation boundary; a cosmetic Cancel button would misrepresent behavior | Cancel review and stop waiting only. Running transfer clearly explains its restriction and preserves lifecycle protection |
| ConnectionOwnership.kt owns transport while waiting or connected, even when toolkit closed | Navigating back is not a disconnect | Keep owner visible; family switch cannot silently steal the transport |
| ToolkitModels.kt:14–30 expands only observed slot pairs; App.kt:620 reads one EXACT target | A/B is a flash-targeting choice, not a universal partition multiplier | Default Exact; preview expanded names; read/erase always one fetched target |
| MtkScatterWorkspace.kt:56–61 checks target uniqueness and GPT constraints;67–85 checks files then sequential writes | Scatter is nontransactional; prior writes remain after later failure | Review every concrete source/target pair, state stop-on-failure behavior, invalidate session after protocol failure |

MainActivity currently has no explicit safeDrawing/IME inset handling in this UI path. This establishes an implementation gap to address, not proof of an observed overlapping screenshot. Existing font, touch and layout quality has not been tested on an actual display here.

## Art direction choices

### A. Graphite instrument dock — recommended with corrections below

Use the reviewed graphite/copper board as a material and composition study: almost-black #111214 canvas, #1A1B1E working surface, warm-white #EAE6DF text, #B9B2A8 secondary text and #EDB892 copper actions with dark text. Titanium is a structural border/illustration material, not low-contrast body text. Active selection needs both a copper edge and semantic selected state. Error remains a separate warm-red token with text/icon; copper must never imply success or failure.

The connection object is a small modeled USB dock, phone silhouette and cable recessed into a broad material panel. It communicates the actual physical prerequisite without fake brand/model detail. Draw it with bounded vector geometry/gradients and cache the static result; no image pack or3D runtime dependency. The cable only changes emphasis after real connection state changes. Collapse the object into a modest silhouette in Ready and remove it entirely from partition/transfer screens. Its purpose is orientation at connection time, not repeated decoration.

Typography: use the existing system/bundled sans to avoid an unassessed font dependency. Establish a32sp/36sp connection heading,24sp/30sp task heading,16sp/24sp main text,14sp/20sp metadata and12sp/16sp auxiliary labels. Give partition identifiers and byte values a monospace role; do not typeset the whole product in monospace. Title weight600, body400; no all-uppercase paragraphs. Titles may wrap. Preserve exact target names in full at review.

Icons: cohesive20–24dp vector paths inside52dp minimum targets; USB/device, partition stack, document, terminal, history and settings. Avoid numeric destination glyphs, emoji status symbols and a Settings icon without its label. Motion uses140–220ms fades/slides for task transitions and a restrained selection highlight. There is no perpetual phone float or fake scan sweep; reduced-motion skips transform effects.

### B. Porcelain service bench — distinct bright direction

Use warm ivory #F5F2EB canvas, white #FFFEFA raised objects, near-black #22211F text, muted stone #625D55 and deep burnt-orange #8A3F20 primary controls with white text. This alternative deliberately avoids the rejected slate/blue palette. Dark hairline rules and broad whitespace make files and partitions resemble precision labels laid on a bright workbench. A compact cable line drawing replaces the modeled black dock; file selections become raised paper/document tiles. A vertical progress spine replaces the dark dock's inset status well.

Typography uses the same accessible sans/mono roles but a large36sp connection title and restrained editorial whitespace. Selection uses a pale warm-tint row, a dark edge marker and checked state, not color alone. Icons remain thin vector paths; motion is a quiet120–180ms crossfade. Sheets are solid porcelain; no blur, translucent overlays or shadows as the only indication of separation. This creates a genuinely different bright product surface while preserving the same workflow contracts.

Both directions require measured final contrast:4.5:1 for normal text,3:1 for large text and necessary control boundaries. Color values here are proposals, not a contrast certification. Respect system font scale, reduced motion, high contrast needs and TalkBack. Depth and attractive objects belong mainly at entry; exact data and clear controls dominate operational screens.

## Navigation and full-screen map

Stable Android bottom destinations: Device, Activity, Settings. A connected mode-specific toolkit lives inside Device. Back from an idle task returns to toolkit; Back from toolkit returns to retained connection overview; neither disconnects. The active family and factual mode remain visible in the compact top bar. Family selection is available only while no family owns the transport, or after an explicit supported stop/disconnect completes.

| Screen/state | Content and deliberate next step | Important states |
| --- | --- | --- |
| Device / disconnected | Connection dock, clear family choice, one primary Connect action. MTK shows DA file tile; optional Auth and Preloader under Advanced | No fake connected indicator, partitions, capacity, lock or model. Identification is a secondary diagnostic action, not a successful DA session |
| MTK file preparation | Required DA tile; expandable optional inputs; file name and change/remove affordances | Picker dismissal preserves prior files. Native system picker remains recognizable. Connect disabled until actual capability and DA requirements hold |
| Detecting | Physical connection instruction, stable waiting status, restrained indeterminate indicator, Stop detection, expandable details | No invented percentage, retry counter or promise that stopping an in-flight native callback is instantaneous |
| Android permission | Underlying waiting screen retains selected files; OS USB authorization dialog is authoritative | Distinguish USB permission from target ADB debugging authorization. Device detachment can return to waiting; denial displays actual error |
| Opening / DA entry / inventory | Current real phase, keep-USB instruction, details disclosure | Do not show every proposed phase unless source state can actually distinguish it. Native transfer/connection restrictions take precedence over an idle Back affordance |
| Ready overview | Actual mode/identifier, available information, fetched inventory count when known, Open toolkit; explicit Disconnect | MTK requires fetched nonempty GPT and adopted session. ADB/Fastboot may have valid information without partition inventory; still offer supported console/controls |
| MTK toolkit | Partitions, Flash image, Firmware, Readback tasks; connection identity always visible | Erase is a secondary action inside selected target detail. No unsupported MTK raw terminal |
| ADB toolkit | Information, Console, Device controls; reboot / bootloader actions for selected authorized device | Show unauthorized prompt as target-device action; do not imply USB permission equals ADB authorization. Do not imply ADB listing grants flash/read access |
| Fastboot toolkit | Information, Partitions when fetched, Flash image, Firmware, Console | Read/Erase are not assumed supported. Reboot/mode change invalidates information and requires reconnect/refetch |
| Partition inventory | Search, observed-count label, lazy rows with exact name and factual size/slot metadata, neutral selected-target tray | Empty inventory states explain unavailable inventory. Never fall back to a stock partition list and present it as fetched |
| Selected target | Exact name, known size, observed slot data, actual supported Flash/Read/Erase actions | Selection itself is harmless. Tray repeats target and is excluded from list occlusion |
| Flash image | Selected partition object, real image picker, Exact/A/B/Both control only where valid, expanded concrete targets, Review flash | Shared partitions written once. Slot choice cannot fabricate a partner absent from observed inventory/has-slot evidence |
| Firmware / scatter | Folder object, manifest selector, match summary, lazy assignment rows, selected count, Review writes | Missing/ambiguous image and missing target are different visible reasons. Clear selection/Select available preserve existing strict matching; no automatic write |
| Write review | Device/mode, exact expanded targets and source filenames, known bounds, explicit replacement warning; Cancel and Write N images | Full-height review when content is long. Preserve all-target preflight, per-image sparse validation, stop on failure and prior-write persistence |
| Readback | One exact MTK partition; Save image invokes CreateDocument; show real operation progress, then any actual export phase | No file success until native read and destination export both return success. Picker cancel returns unchanged. Unknown total means indeterminate |
| Erase review | Exact target, known size, actual permanent-data warning, exact-name text entry; Cancel and Erase partition | Keyboard-aware full-height task. No global Enter auto-confirms; enable only on exact match. GPT erasure invalidates fetched geometry |
| Running | Task/target, actual progress callbacks or indeterminate phase, factual status and keep-connected instruction | No unsupported cancel/pause/resume/rate/ETA. Prevent parallel commands and ownership changes. Keep Android screen/orientation/back protections |
| Complete / failure | Actual result, relevant output/destination and supported next step | Never automatically replay a failed write. Protocol failure invalidates session; GPT changes require reconnect. A general error is not automatically recoverable |
| Console | Mode/device identity, compact presets, command composer, Review & run, selectable output | Preserve bounded command validation and confirmation. Only supported ADB/Fastboot console modes; reboot invalidation remains intact |
| Activity | Real chronological operation outcomes, target, mode, failure detail; session-only label unless persisted | Current source only centrally owns Fastboot job state. MTK events need real state plumbing before being advertised as complete history |
| Settings / About | Small useful preferences only when implemented; component/engine status and transport details in About | No fabricated switches for logging, connection policy, theme persistence or device capabilities |

Use existing permission/session/connector methods. These are screen concepts, not proposed new native APIs. A stable connection status indicator does not substitute for revalidation after a known invalidation.

##360dp,412dp and600dp geometry

All sizes are logical dp inside the usable app window. Actual content height excludes system safeDrawing and IME. Width alone cannot force split layout when font scale or short height makes it unusable.

| Available width | Composition | Exact starting dimensions |
| --- | --- | --- |
|360dp | One task per screen, bottom labeled navigation; separate operation detail/review screens |16dp margins =>328dp content.56dp top app bar;64dp bottom navigation plus system bottom inset.52dp minimum action targets,56dp primary CTA,72dp minimum partition rows. Dock illustration120–160dp high and removable for short windows. Tray uses16dp padding and52dp actions |
|412dp | Same one-task hierarchy; more breathing room and readable secondary values |20dp margins =>372dp content. Top/CTA/nav sizes unchanged.84dp partition rows if size+slot need separate lines. File tiles wrap names; do not squeeze Change beside a long name. Three equal tray actions with8dp gaps fit; danger remains secondary |
|600dp | Prefer one large task surface with narrow labeled rail; use list/detail only when each pane remains useful |80dp rail +16dp gutter +24dp left/right content margin leaves456dp task width. Constrain forms to480dp. A forced two-pane list/detail at600dp gives poor pane widths; use dedicated detail. At larger widths, permit split only when inventory>=280dp and detail>=300dp plus gutters fit |

Touch targets are52dp preferred and never below48dp, including back, overflow, clear file, tabs, checkbox row, console preset and settings. The illustrated board's glyphs are not production touch bounds. When four Exact/A/B/Both labels cannot fit at large fonts, use a two-by-two grid or labeled selector, not clipped equal-width pills. Expose Exact as a full label in accessibility, not only an abbreviation.

There is one primary scroll owner per task: LazyColumn for inventories/manifests; normal vertical scrolling for short forms/reviews. Put pinned CTA/tray outside that scroll and add its full measured height as content clearance if overlaying. Do not retain fixed360/420dp inner scroll panes inside the app-wide scroll. Console output can own its flexible viewport, while command composer remains separately pinned.

Apply system safeDrawing to the shell; apply IME-aware bottom padding to focused command/erase/input task content. Avoid applying bottom insets twice through Scaffold and child containers. Hide or reflow nonessential decorative content while IME is shown. Bring focused field and inline validation into view. Navigation may recede while typing but must not cover the composer. A scrollable full-screen erase review is preferable to a cramped dialog on360dp/large-font/landscape configurations.

At200% text scale, wrap titles/filenames and let rows grow. Do not ellipsize exact partition identity in the final review. Long source URIs are details, not a primary title. TalkBack announces mode, selected target, disabled reason and phase; do not flood announcements with every byte callback. A progress label is text as well as color. Focus returns to the initiating action after picker/review dismissal.

## Corrections to the reviewed board/spec

1. The board is attractive enough to develop as a material direction, but its phone panel is a picture, not a360dp layout proof. Its shown Connect action is enabled while DA says Choose file. Actual MTK Connect must be disabled until a DA is selected and connector capability permits it, with a reason adjacent to the action.
2. The partition phone shows Read/Flash/Erase as a universal tray. It is valid only for the illustrated MTK capability set. Derive every action from the connector and current mode; Fastboot and ADB must not inherit a Read button merely through shared geometry.
3. The board's small Settings gear lacks a label. Use three stable labeled destinations and>=48dp hit areas. Check the real system bottom inset; the depicted small navigation bar is not a production measurement.
4. The tall entry object consumes roughly half the board phone's middle. Bound it to120–160dp on360dp phones and collapse it entirely with IME/short height so DA, optional-file entry and Connect remain reachable without awkward scrolling.
5. Preserve optional Auth/Preloader in an explicit Advanced disclosure. The board shows only DA, so it is not a complete functional screen. File tiles must show actual friendly provider names and cancellation must preserve the previous selection.
6. Keep the selected target tray but reserve its measured height in the list. Bottom rows cannot end behind it. A tray action opens a review/detail screen; it does not initiate a transfer immediately.
7. Show slot metadata only if supported by actual inventory; sample42 partitions/64MiB/Slot A are illustrative. Screen readiness never implies physical read/write/erase validation.
8. The spec says A/B/Both only for actual paired names. Preserve current ToolkitSlots handling of positively reported has-slot evidence as well; do not accidentally narrow Fastboot behavior beyond existing verified protocol semantics. MTK still validates concrete targets against fetched GPT.
9. Console/Activity require different handling during a running native MTK operation. Do not loosen the existing navigation/lifecycle protections just because the new shell has a global bottom navigation. Enable observational navigation only after operation state is safely session-owned and independently verified.
10. The spec's Exporting phase must be driven by actual completion boundaries; the current read callback need not expose a separate export phase. If unavailable, show Saving image until the adapter returns and never a made-up second progress bar.

## Preservation and verification gates

Preserve user-confirmed working DA connection. PROGRESS.md records the boot image read timeout and source/scripted repairs, with physical readback retest still pending. The redesign cannot claim to fix physical readback, compatibility or Windows hardware behavior. Do not add extra scans while an owned MTK session is retained.

Keep selected DA/Auth/Preloader and draft image/manifest/slot/search/target across task navigation in the same live session. Scope these drafts by real session/device identity and clear stale inventory when invalidated. Do not persist an opened native handle through process death or restore a fake Ready state from saved UI flags. Android SAF picker detours must not accidentally discard the task's pending state. The UI may describe a task as busy only while actual work is active.

Independent verification should challenge: family switching while permission pending; Back/Stop detection during DA entry; dismissal of every picker; long DA/provider names; zero/partial inventory; multiple devices; exact/shared/paired slot selection; ambiguous scatter matches; duplicate targets/GPT batch prohibition; write failure after earlier success; read failure/export failure; erase exact-name typing with IME; failed command/reboot invalidation; session cleanup and retained drafts. Run existing relevant tests/build after implementation, then inspect real rendered360/412/600dp, large fonts and landscape. A successful compile does not establish these geometry or touch qualities.

This specialist inspected source and the static concept PNG. Android ART rendering, TalkBack, SAF providers, actual USB authorization and physical transfer behavior remain unverified.
