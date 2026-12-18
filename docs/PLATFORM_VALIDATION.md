# Platform validation

Historical Windows portable EXE compilation, Rust/JVM/JNI tests, shrunk-release JNI smoke,
concurrent extraction/cache checks, Unicode paths, corruption rejection and two
15-second app launches passed on a Windows 2022 GitHub runner in run 49794951507;
see [build evidence](WINDOWS_BUILD_VERIFICATION.md). That run predates the current
graphite/copper and stress-campaign fixes; it does not validate this revision.
Automated checks do not prove visual layout, Android ART behavior or physical
device operations. Keep device model, SoC, boot mode, DA/auth hashes, host OS,
application build and complete logs with each hardware result. Use a recoverable
test device and preserve backups.

## Windows host

Build prerequisites are JDK 21, Python 3.9+, Git, Rust MSVC, Visual Studio C++
with Windows SDK, and Android SDK platform 36. No preinstalled WiX is required; Compose downloads
its internal WiX tooling. From the
project root in PowerShell:

```powershell
powershell -ExecutionPolicy Bypass -File tools/build_windows.ps1
```

This tests Rust and desktop JVM/JNI, builds `createReleaseDistributable`, runs
JNI smoke against the shrunk JARs, packages one portable EXE, and records sizes,
hashes and a transcript.

The script also runs portable staging unit tests and the loopback TCP differential
against the exact bundled Windows Fastboot binary, before packaging. The latter
uses explicit TCP serials, temporary bounded fixtures and no USB discovery. It
checks resparsification, independent reconstructed bytes, progress and failed
download/flash behavior. Windows execution of this new gate is pending; Termux
results use a separately installed host Fastboot. The deliverable remains one
portable EXE, with no MSI or setup wizard. Low-level diagnostic tasks are:

```powershell
cargo test --locked --manifest-path rust/Cargo.toml --features amtx-native/penumbra-winusb,amtx-native/penumbra-android
.\gradlew.bat --no-daemon :composeApp:desktopTest :composeApp:createReleaseDistributable
```

Run `Amt-X-0.1.0-portable.exe` directly as an ordinary Windows user on a host
without an installed Java runtime. No setup wizard or administrator elevation
should appear. Verify first-run extraction, repeated cache reuse, concurrent
launches, interruption during extraction, cache corruption rejection, read-only
EXE location and paths containing spaces/Unicode. Test extracted cache files and
packed resources for correct native DLL, dependency notices and icon. Verify
the shrunk release has no native debug sidecars or source/line debugging
attributes. Follow `tools/windows-portable/verify.ps1` and its README for the
exact automated cache checks, then test visual layout and window shutdown.

Verify ADB/Fastboot discovery/error reporting with no platform tools on PATH;
the Windows release must use its bundled tools and DLLs. Validate native WinUSB
and existing MediaTek COM/VCOM bindings separately. WinUSB requires its ordinary
driver and registered device-interface GUID; native COM uses the existing serial
driver. No libusb toolkit, filter driver or libusb runtime DLL is required.
Validate each BROM/preloader/DA identity and reenumeration. Connect one supported
device and compare the same driver association with official Antumbra, recording
its version/backend and exact diagnostics. Amt-X tries WinUSB first and native
COM on discovery/opening failure; protocol/DA failures do not switch transports.
See WINDOWS_USB.md for source evidence and remaining physical diagnosis.
Verify that busy operations prevent ordinary window closure and overlapping
MediaTek actions. No physical WinUSB hardware result is recorded.

Start MTK Connect with an ordinary MediaTek MTP/ADB phone attached: it must
remain waiting without opening that interface or flashing transient text. Reboot
or attach in a supported BROM/preloader mode; verify original mode classification,
transient opening-error retry, DA error reporting, Stop detection and reconnect.
Verify a running Amt-X ADB command finishes before MTK discovery, its private
ADB server stops, and app ADB/Fastboot cannot restart during scanning/session.
A separately started global ADB server must remain untouched.

## Android device and USB Host

Install the debug APK on a USB Host capable Android device. Verify permission
grant, denial, revocation, detach and reconnect. Include a short-lived MediaTek
preloader that disconnects before the permission dialog finishes: a detached
attachment must not accept a delayed grant; actual denial must stop detection.
Verify serialized prompts, new attachment identity correlation, receiver cleanup,
USB attach/default-handler selection and single activity reuse. OS permission
lasts only until disconnect; no permanent-grant behavior is claimed. A connection must never open
before permission is granted. Ordinary MediaTek MTP identities and DA-only
0e8d:2001 must not trigger a fresh BROM/preloader permission request. Verify
known Sony/LG/OPPO boot identities do request permission and that explicit
ADB/Fastboot interfaces retain precedence. Connect two supported MediaTek devices and
verify that ambiguous selection is rejected before protocol commands.

Test supported BROM and preloader VID/PID pairs and their actual interface
descriptors. Verify interface claim/release, CDC configuration, bulk short
packets, timeouts, detach, and successful reconnection after every failure.
Preloader setup currently requires successful 921600-baud CDC line coding
and DTR/RTS control requests; test devices that stall or omit those requests
explicitly. Sparse XFlash writes request a five-minute logical timeout;
verify delayed acknowledgements while individual callbacks remain bounded
to ten seconds, including a detach during that interval.
Exercise rotation, backgrounding and Back during native work. Process death
and cable removal can interrupt device operations and require recovery.
After closing or rotating an idle connected screen, verify the old activity
releases its retained DA and USB interface before reconnecting.

Test ADB host-key generation and persisted authentication on Android ART,
authorized and unauthorized peers, supported reboot streams, and Fastboot
single and scatter writes. TLS-upgraded ADB peers remain unsupported.

## Connection and toolkit interface on both platforms

Verify the rewritten graphite/copper interface manually at narrow Android and wide
Windows sizes, including scrolling, long paths and partition dropdowns. Open
each toolkit from its connection overview and return without losing the session.
A connecting or connected ADB/Fastboot family must disable MediaTek, and vice
versa, until Disconnect releases it.

Start Connect before attaching or restarting a device. Verify detection can
be stopped, ambiguous devices require selection, denied authorization reports
an error, and the toolkit opens only after device inspection succeeds. Check
common information, locked state, getvar output, and the compact custom-command
console against the selected device. Unsupported commands must show the actual
failure. A successful reboot requires reconnect and fresh information.

Compare the fetched inventory with an independent tool. Include bootloaders
that omit `getvar all`, omit `has-slot`, or report only one slot initially.
Only successful size probes may add partition names. Review single-image and
scatter plans for exact, A, B and both slots: confirmed pairs expand once per
slot, shared partitions are written once, and duplicate targets are rejected.
Test filenames containing spaces and Unicode, missing images, and stop after
the first transfer failure. On Android verify the launcher/adaptive icon;
on Windows verify the portable executable and window icon.

## MediaTek DA workflows on both platforms

Use compatible user-supplied DA/auth files and Connect once from BROM/preloader
mode. The toolkit should enable only after successful DA entry and partition
discovery, and successive operations must use that retained DA session without
another upload or cable reconnect. Disconnect releases the session. After a
transport/protocol error, detach, or process death, recover the device to its
required mode and Connect again. The current build explicitly enables upstream
`exploits` alongside local signing for official-app behavior. Connect may attempt
automatic DA patching, missing-preloader recovery, zero-filled-signature fallback
and extension loading. Record the exact technique/stage observable in logs; do
not infer hardware success from the feature flag. XML can authenticate in DA1
and again after DA2; the DA-upload error prefix alone does not locate that stage.
Record devices requiring DA-entry reenumeration separately: an unsupported
transition must report an error rather than success. Automatic Android USB
reenumeration is not implemented.

1. Compare discovered partition names, storage sections, offsets and sizes
   with an independent trusted tool.
2. Read boot twice into new destinations before any destructive test. Compare
   both exact sizes and SHA-256 hashes with official Antumbra using identical
   device/DA inputs. Record endpoint packet size and any timeout stage. Then
   read a disposable partition and compare with independent readback. Existing output
   must survive an attempted name collision. On Android also verify SAF
   export completion and cleanup on provider failure or insufficient space.
3. Write a known image to a disposable partition, then independently read
   it back and compare. Include too-large images and disconnect failures.
4. Exercise typed erase confirmation on a disposable partition. Independently
   verify the device's documented erase behavior. Raw erase is not filesystem
   formatting; erased byte patterns are device dependent.
5. Without disconnecting, perform readback, write, independent verification
   and another readback in the same session. Verify logs/device traces show one
   DA upload, not an upload for every command. No retained-session success is
   established by scripted invalid-handle/DA-input tests.
6. Verify progress, error propagation, failed-output cleanup and interface
   release. After each induced protocol/transport failure the session must
   become inactive and toolkit actions must require reconnect. Verify explicit
   Disconnect is idempotent, navigation does not orphan the session, and
   subsequent Connect establishes a clean new session.
   Induce an initial-connect failure and failure in each cleanup step: preserve
   the original diagnostic, attempt both cleanup steps, keep the other transport
   disabled, and expose Disconnect even with an empty partition list. Only a
   successful explicit cleanup may release that ownership. Double-tap a scatter
   confirmation before recomposition: only one job may be admitted. For both-slot
   writes, an invalid second target must reject the whole plan before any write.
7. Verify readback rejects a partition larger than the Android preflight
   capacity, never writes beyond the partition size, and keeps an existing
   destination untouched. Validate exact table name/geometry matching for all
   commands. Upstream caches the session table. Successful PGPT/SGPT writes
   or raw erases must close the retained session and require reconnect before
   any subsequent command can reuse geometry.

No physical readback, write or erase validation is recorded by this checklist.
