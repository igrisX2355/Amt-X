# Penumbra workflow audit — Android and Windows

Source audit dated 2026-12-16. This document records implementation coverage
separately from physical-device evidence. The user confirms Android Fastboot
works and the Android build after restoring the upstream feature set connects
to MediaTek successfully. Reading/saving boot.img then fails with a read
timeout. Connection success does not verify storage operations. Earlier Android
and Windows builds failed DA authentication; the new Windows connection and
transfer behavior still need a user retest. Preserve the earlier Windows
incompatible-driver report until a complete new diagnostic identifies its stage.

The Windows build is not being monitored at the user's request. No Windows
artifact is downloaded into Termux. Existing driver bindings must be preserved.

## Reference and scope

The reviewed source is the vendored Penumbra revision recorded in
[`UPSTREAM_REVISION`](../vendor/penumbra/UPSTREAM_REVISION). Official Antumbra's
TUI connection path is
[`pages/device/worker.rs`](../vendor/penumbra/app/src/pages/device/worker.rs),
and its CLI path is
[`cli/helpers/device.rs`](../vendor/penumbra/app/src/cli/helpers/device.rs).
Both supply DA, optional preloader and optional auth bytes to `DeviceBuilder`.
The TUI retains a device worker; the CLI additionally has persisted DA-state
reinitialization. Amt-X uses its own retained worker and does not implement the
CLI's persisted-state reconnect mechanism.

Official Antumbra v2.0.0 release `f72152076bb4c0a3fd0f2febefdde40935a2e4c5`
(`tui/Cargo.toml:13`) enables `localslakeyring` and `exploits`, plus native USB,
libusb and serial on applicable targets; see
[`app/Cargo.toml`](../vendor/penumbra/app/Cargo.toml). Amt-X explicitly selects
its required transport, local signer and explicit upstream `exploits` features.
The signer-only build was physically retested and still failed. The subsequent
compatibility repair restores automatic upstream patch/fallback behavior; matching
these features still does not establish complete Antumbra or device parity.

## Start-to-end coverage

“Implemented” below means a source path exists; build/test results and hardware
validation are separate gates recorded in [PROGRESS.md](../PROGRESS.md).

| Stage | Upstream execution | Amt-X coverage and remaining limits |
| --- | --- | --- |
| Select inputs | Official worker validates DA/preloader and builds with `with_da_data`, `with_preloader`, `with_auth`. | Shared UI now accepts DA, optional auth and optional preloader/EMI files. Both platform connectors read bounded bytes; new retained JNI methods forward preloader while old methods remain compatible. Android compilation and host/APK JNI boundary tests passed; Windows execution and physical EMI verification remain pending. |
| Wait for target | `PortType::find_and_open`; TUI polls Auto until attachment or Shutdown. | Implemented: cancellable connection detection, supported BROM/preloader identities, steady waiting text; normal MTP/ADB interfaces are excluded. Transient discovery/opening failures can return to detection; DA/protocol failures stop. |
| Windows transport | Native nusb/WinUSB, libusb and serial are available to official Auto selection. | WinUSB first, then existing native COM/VCOM on discovery/opening failure. No libusb toolkit/filter installation. A successful USB open stops fallback; protocol errors do not reopen another backend. Actual problematic driver compatibility remains unverified. |
| Android transport | Penumbra accepts an `MtkPort`; official host transports are not Android USB Host integration. | Implemented permission-gated Kotlin USB Host bulk/control adapter into Rust. Interface claim/release and preloader CDC setup exist. Permission denial/revocation, detach, OEM interfaces and physical transfers still require testing. |
| BROM/preloader initialization | `Device::init` performs handshake, target configuration, hardware/version, SoC ID and MEID queries. | Delegated to upstream. Standalone Identify exposes a bounded subset. Connected MTK toolkit does not yet expose all security, storage and boot-control information available in `DevInfoData`. |
| Optional auth/DAA | `Device::init` supplies auth data and extracts ToolAuth public key when BROM authorization applies. | Implemented byte forwarding. An auth file is not an SLA signer and must not be presented as a universal auth fix. |
| BROM SLA | `preloader/protocol.rs::sla_challenge` requests a capable `AuthManager` signer. | Amt-X previously had an empty signer registry. Explicit upstream `localslakeyring` support has now been added in shared engine configuration. Its signer rejects unknown keys; overall authorization also follows enabled upstream compatibility handling. No remote provider is configured. |
| Compatible DA selection | `Device::get_da_entry` matches chip/DA code and hardware revisions. `init_da_protocol` chooses V5/XFlash or V6/XML; V3 is unsupported upstream. | Delegated to upstream. User must supply a compatible DA; accepting a file does not establish device compatibility. |
| DA1 and EMI | XFlash `upload_stage1` calls `handle_emi`; agent `preloader` already initialized RAM, otherwise supplied preloader data is parsed for EMI. | Previously missing preloader input was a real integration gap. The new optional preloader path reaches `DeviceBuilder::with_preloader`; missing-input errors now explain the required file. No physical EMI success is claimed. |
| DA-upload SLA | XFlash checks SLA after DA2. XML checks SLA during DA1 initialization and again after DA2. | The reported prefix identifies DA-upload authentication, but cannot establish which XML stage failed. The signer-only repair remained insufficient in the user retest; explicit upstream exploit/fallback features are now enabled on both targets. This diagnostic does not establish a USB-driver failure. |
| DA USB switch | Optional upstream `reenumerate` feature requests a new DA USB identity. | Partial: feature is disabled; Android `MtkPort::reenumerate` explicitly requires a new permission-gated connection. Automatic reconnect and continuation across a physical USB reenumeration remain unsupported. Fresh DA-only IDs are not treated as new BROM sessions. |
| Storage and GPT | `Device::partitions` obtains/caches the DA partition inventory and attempts boot-control discovery. | Implemented bounded inventory response; empty/invalid tables do not unlock the toolkit. The table is not independently refreshed for every operation. MTK storage details and active-slot query/set are not exposed yet. |
| Open toolkit | Official TUI publishes device information and partitions on successful DA preparation. | Shared UI unlocks after a nonempty fetched inventory; Android/Windows share partition dropdowns and adjacent exact/A/B/both controls. Failed authentication leaves no write-ready session. |
| Individual image | `Device::write_partition` selects the protocol's named write. DA handles sparse images and applicable preloader/layout handling. | Implemented inventory/geometry validation, user image selection, explicit confirmation and progress. Exact/A/B/both expansion uses confirmed pairs; shared partitions write once. See sparse preflight below. |
| Scatter | Upstream has protocol-specific `flash_scatter`, image source/sink hooks and options. | Partial parity: Amt-X parses bounded manifest metadata, matches files, validates exact targets and sends ordered named writes. Missing/ambiguous images, duplicate targets and mixed GPT/data plans are rejected. It does not expose all upstream scatter policies/options. |
| Readback | Upstream read operations support partition and raw offset/section access. | Implemented exact matched partition offset, size and section; exclusive destination, bounded streaming, exact length check and partial-file cleanup. Android uses private cache and exports to a new empty SAF document. |
| Erase | Upstream has raw offset erase and protocol partition-format operations. | Implemented full-partition raw offset erase with typed confirmation. Filesystem format is a distinct operation and is not exposed as equivalent. |
| Failure and cleanup | Official retained worker handles errors, device presence and Shutdown; Shutdown asks the device to power off. | Amt-X serializes retained operations; errors invalidate/close the session. PGPT/SGPT mutation forces reconnect before later operations can reuse geometry. Android waits for native work before releasing resources; no forced in-flight abort. Disconnect closes transport and does not power down the target. |

## Transfer timeout follow-up

The later successful Android connection exposed a boot read timeout. The
[transfer reliability audit](TRANSFER_RELIABILITY_AUDIT.md) records the exact
Android framing defect, shared XML completion/status/packet-length repairs,
actual protocol tests and remaining physical checks. Successful DA entry alone
does not validate these storage operations.

## Exact signer failure and limits

The call chain is `connect_da_with_preloader -> Device::enter_da_mode ->
XFlash/XML::upload_da -> handle_sla -> AuthManager::can_sign`. Upstream returns
`AuthError::NoSignerAvailable` when no signer recognizes the challenge's public
key. Previously Amt-X disabled defaults and enabled neither a local signer nor
registered another provider. `AuthManager` therefore initialized empty.

The user confirms the same DA succeeds with official Antumbra. Its release
source additionally enables automatic exploit/patch techniques and the zero-filled
signature fallback when no signer matches. The signer-only Amt-X build excluded
those branches; limited key coverage alone therefore does not explain official
success. The actual successful upstream technique remains unobserved.

The official local keyring currently contains one Motorola ODM key family;
it is not universal. Amt-X restores that existing upstream implementation
without adding keys or a remote service. Unsupported authentication that also fails upstream compatibility handling
remains an explicit failure.
The optional official remote signer is disabled/unconfigured by default and is
not implemented in Amt-X. Configuring an arbitrary service is not a substitute
for knowing the device's supported authorization requirements.

Relevant source:

- [`auth/sla.rs`](../vendor/penumbra/core/src/auth/sla.rs): signer initialization, matching, authorization and dispatch.
- [`auth/local_keyring.rs`](../vendor/penumbra/core/src/auth/local_keyring.rs): supported-key matching and signing purposes.
- [`preloader/protocol.rs`](../vendor/penumbra/core/src/preloader/protocol.rs): BROM SLA challenge.
- [`da/xflash/protocol.rs`](../vendor/penumbra/core/src/da/xflash/protocol.rs): `handle_emi`, DA upload, DA SLA.
- [`da/xml/protocol.rs`](../vendor/penumbra/core/src/da/xml/protocol.rs): XML DA upload and SLA.
- [`device.rs`](../vendor/penumbra/core/src/device.rs): input builder, init, DA selection and partition access.
- [`app/src/auth/mod.rs`](../vendor/penumbra/app/src/auth/mod.rs): official remote-signer initialization.

## Automatic upstream feature behavior and Android permission

The explicitly enabled upstream `exploits` feature is not a signer alias. Protocol
upload paths attempt Unfused/Linecode/Carbonara/HeapBait where applicable; upstream
can patch the DA, read missing preloader data from SRAM, try a zero-filled SLA
signature and boot optional extensions. This changes device operations during
Connect. Amt-X adds no new custom payload or key, but must not describe the build as
exploit-free. Failure/success of these hardware-dependent paths remains unverified.
Release evidence: [manifest](https://github.com/shomykohai/penumbra/blob/f72152076bb4c0a3fd0f2febefdde40935a2e4c5/tui/Cargo.toml),
[XFlash](https://github.com/shomykohai/penumbra/blob/f72152076bb4c0a3fd0f2febefdde40935a2e4c5/core/src/da/xflash/protocol.rs),
[XML](https://github.com/shomykohai/penumbra/blob/f72152076bb4c0a3fd0f2febefdde40935a2e4c5/core/src/da/xml/protocol.rs).

Android permission is valid only for an attachment. The latest user reports
repeated permission prompts while the MediaTek identity cycles. Pending grants
must correlate the actual requested `EXTRA_DEVICE`, detect detach, reject stale
results and release receivers on every outcome. Detection can resume for a typed
pre-grant detach; actual user denial stops. A narrowly registered USB attach/default
handler can reduce repeated manual launch steps, but cannot promise a permanent
grant or prevent the preloader from disconnecting. Automatic DA-session
reenumeration remains unsupported. See
[UsbManager.requestPermission](https://developer.android.com/reference/android/hardware/usb/UsbManager#requestPermission(android.hardware.usb.UsbDevice,%20android.app.PendingIntent)).

## Sparse-image preflight

Penumbra detects sparse magic and forwards the original named-image bytes to
the DA; the host does not expand them. Amt-X previously checked only physical
file length, which cannot establish the expanded image fits a partition.
[`image_geometry.rs`](../rust/engine/src/image_geometry.rs) adds bounded
read/seek validation of sparse v1 headers, header extensions, chunk payload
lengths, output-block accounting and expanded capacity. It restores the stream
position and does not validate CRCs or claim decompression verification. The shared write path now runs it before the named-write command while retaining
the original compressed length for transport and progress.

The parser accepts newer minor versions and rejects unknown chunks, truncation
and trailing bytes. Trailing-byte rejection is an explicit conservative Amt-X
policy; the DA's tolerance has not been established. The existing physical-file
size guard can also reject unusual sparse encodings whose compressed file is
larger than the target. The format reference is AOSP's
[sparse_format.h](https://android.googlesource.com/platform/system/core/+/refs/heads/main/libsparse/sparse_format.h)
and [sparse_read.cpp](https://android.googlesource.com/platform/system/core/+/refs/heads/main/libsparse/sparse_read.cpp).

## Remaining command coverage

The official CLI registry is
[`cli/commands/device/mod.rs`](../vendor/penumbra/app/src/cli/commands/device/mod.rs).
The following are coverage gaps, not claims that these tools are immediately
usable on every chip or available without upstream extensions:

| Command family | Amt-X status |
| --- | --- |
| Read/write named partitions; erase selected partition | Implemented through reviewed retained-session operations. |
| Scatter flashing | Partial manifest-to-named-write implementation; full protocol scatter options absent. |
| Read all/write all; full flash/section and arbitrary offsets | Convenience workflows and arbitrary-offset UI absent. |
| Storage information; MTK getslot/setslot | Not exposed through MTK toolkit. A/B write expansion is separate. |
| Reboot/shutdown | MTK commands absent; ordinary Disconnect only releases resources. ADB/Fastboot reboot tools are separate. |
| Format and PGPT management | Dedicated management workflows absent; raw erase must remain distinctly labeled. |
| RPMB, efuse, peek/poke/register access, seccfg, key derivation | Not integrated; some depend on protocol extensions. No feature-completeness claim. |
| Boot preloader, crash, direct upload/download and XFlash diagnostic commands | Not integrated as user workflows. No raw command passthrough is implied. |

## Validation checklist

- [x] Recompile the Android configuration and check dependency/features after the compatibility feature change: Android excludes native USB/serial backends; Windows excludes libusb/filter dependencies; explicit `localslakeyring` and `exploits` are present. Target-resolved Cargo graphs establish backend selection; conservative notice metadata may overinclude Windows-only serial packages in Android notices. The earlier signer-only build passed automated checks but failed the subsequent physical retest.
- [ ] Compile and execute this repair on Windows (private portable workflow); no new Windows result is claimed here.
- [x] Exercise local-signer public-key matching and local-signer unknown-key rejection; preserve distinct BROM versus DA-SLA errors and the original cause.
- [x] Test nullable/invalid preloader inputs across JNI, bounded reads, parser failure before protocol work, and omitted-input compatibility.
- [x] Test raw and sparse capacity checks, extended headers, malformed/truncated chunks, output count mismatch, stream restoration and rejection before write commands.
- [ ] Test permission grant, denial, revocation, detach, reconnect and activity disposal on Android ART; verify fetched Fastboot inventory remains selectable after first permission grant.
- [ ] Capture the exact new Windows failure and compare official Antumbra with the same device, driver, DA/auth/preloader and boot mode. Record WinUSB versus COM backend selection where observable.
- [ ] On supported hardware verify BROM/preloader handshake, optional EMI, DA2 authentication and GPT discovery. Record model/SoC, application revision, OS, VID/PID and file hashes.
- [ ] Compare partitions against an independent inventory. Verify partial Fastboot inventories are labeled honestly; no names are fabricated.
- [ ] Verify retained-session individual and scatter writes on a disposable partition, exact/A/B/both target review, readback hashes and raw erase outcomes.
- [ ] Exercise failure cleanup, stopped detection, failed authorization, unsupported keys, removal mid-operation and GPT-change invalidation.

Historical signer-only verification: 32 Rust tests, 239 desktop JVM/JNI tests,
Android APK build, 11 APK-extracted native boundary/transport tests and artifact
audit passed, but the user subsequently reported physical failure. Fresh
upstream-feature repair Rust tests passed (32 tests;
`build/upstream-feature-parity-rust.log`). Fresh desktop results: 241 JVM/JNI
tests across 20 suites, zero failures/errors/skips. Android packaging and 11
APK-native tests plus JNI smoke, signature, alignment and stripped-artifact
checks passed; logs `build/upstream-feature-parity-gradle.log` and
`build/upstream-feature-parity-artifact-audit.log`. Packaged fallback/notices,
compiled USB filter/manifest and target backend graphs also passed
(`build/upstream-feature-parity-packaged-audit.log`,
`build/upstream-feature-parity-windows-graph.log`). See PROGRESS.md for exact
revision-specific hashes and evidence. Windows execution and all physical checks
remain pending. Successful
compilation, scripted JNI tests and parser tests do not replace
those physical checks. Use [PLATFORM_VALIDATION.md](PLATFORM_VALIDATION.md) for
the broader reproducible host/device procedures and preserve unresolved items
in [PROGRESS.md](../PROGRESS.md) across interruptions.
