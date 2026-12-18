# Amt-X

Cross-platform Android and Windows device service utility. Shared Material 3 UI with a custom AX icon, desktop ADB/Fastboot discovery and reboot actions, single and scatter batch Fastboot writes, Android USB Host discovery and permissions, native image pickers, scatter metadata utilities, and Penumbra identification with DA-based partition discovery, writing, readback, and raw erase.

Android uses permission-gated USB Host callbacks into Rust; Windows uses native WinUSB through nusb with COM/VCOM fallback; other desktop hosts use libusb. Windows delivery targets one portable EXE with a bundled JVM and no installer. The portable release passed build, JNI, extraction/cache, and startup checks. Physical device validation remains outstanding.

## Stack

- Compose Multiplatform: shared Material 3 app UI for Android and Windows desktop
- Kotlin platform layer: Android USB Host permissions and desktop ADB/Fastboot process integration
- Local Rust engine: bounded scatter parsing and Penumbra device operations through JNI; no separate backend process. Gradle bundles native libraries

## Build

Requires JDK 21, Python 3.9+ (build tool only), Cargo/Rust (edition 2024), and Gradle.

Android builds need SDK platform 36, an NDK, and the selected Rust targets. Windows desktop builds need a Windows host and MSVC build tools.

```bash
# Run Rust checks
cargo test --locked --manifest-path rust/Cargo.toml
```

Android debug APK outputs to `composeApp/build/outputs/apk/debug/composeApp-debug.apk`. On ARM64 Termux, set `ANDROID_HOME` and `ANDROID_SDK_ROOT` to the local SDK and pass `-Pandroid.aapt2FromMavenOverride=/data/data/com.termux/files/usr/bin/aapt2`.

### Windows Portable EXE

Run `Amt-X-0.1.0-portable.exe` directly. No setup, Java install, admin rights, or network download needed. The EXE contains the app, native engine, and private JVM. On first run it expands to `%LOCALAPPDATA%\Amt-X-portable\<content identity>` and verifies cached files on subsequent runs. Close the app before deleting old release caches.

Desktop ADB/Fastboot uses bundled Platform Tools 37.0.3 (with required DLLs). Windows never searches PATH for them. Other desktop hosts retain PATH discovery. Native MediaTek tries WinUSB first, then COM/VCOM with the existing driver binding.

To build on Windows x64:

```powershell
powershell -ExecutionPolicy Bypass -File tools/build_windows.ps1
```

Requires JDK 21, Python 3.9+, Git, Rust MSVC, Visual Studio C++/Windows SDK, and Android SDK 36. Preinstalled WiX is unnecessary (Compose downloads internal WiX tooling). The script tests Rust/JNI, creates a minified release app image, checks JNI against the shrunk JARs, and outputs one compressed EXE at `composeApp/build/compose/binaries/portable/Amt-X-0.1.0-portable.exe`. No MSI or installer EXE. Release builds omit native/debug sidecars and JVM debugging attributes; the bundled JVM is already stripped by jlink.

See `docs/NATIVE_ENGINE.md` and `docs/PLATFORM_VALIDATION.md` for details. Default Android ABI is arm64-v8a; request other installed Rust/NDK targets with `-PandroidAbis`.

## How It Works

The platform workspace scans the selected firmware folder, parses bounded MTK scatter metadata, and matches exact image filenames. Missing or ambiguous names cannot be selected. Matched images can be selected as an ordered batch; the app preflights every selected image, requires explicit confirmation, and stops on the first failed write. Android single and batch Fastboot writes use USB Host. Penumbra workflows are under development; Android ADB/Fastboot still need physical device validation.

Desktop ADB supports device discovery, reboot, and reboot-to-bootloader through bundled Windows platform tools (PATH on other hosts). Amt-X uses a private ADB server port and drains active commands before stopping its server for MTK detection; it does not stop the global ADB server. Android USB ADB discovery, AndroidKeyStore host-key authentication, authorized-device listing, and reboot service streams are implemented. TLS-upgraded peers and physical device verification remain pending.

Android Fastboot accepts single and scatter batch writes through selected document URIs. Each image must have a known size that fits the Fastboot download request; data is streamed in bounded chunks.

Android and desktop MTK partition tools include full-image readback and raw erase. Android stages images and readback in private cache and exports backups to a newly created SAF document. Readback requires a new destination filename; existing files are preserved. Raw erase has a separate partition-name confirmation and does not format a filesystem. Use Connect to wait for a BROM/preloader device and upload the compatible DA once. The fetched partition table unlocks the toolkit; writes, readback, and raw erase reuse that live session. Disconnect or a protocol error requires a new connection. Partition-table writes/erases also require reconnect before further operations. Hardware validation remains outstanding.

The platform workspace flow: Connect → fetch device information/partitions → Open toolkit. Android requests USB permission and performs ADB host-key authorization; Fastboot readiness is a responsive protocol handshake, not an authentication or unlock bypass. The compact command console supports ADB shell text and supported Fastboot wire commands, including getvar and locked/slot state. Desktop translates these to platform tools without a host shell. Image commands requiring a DATA phase use the reviewed image workflow. A/B/both targeting expands observed slot pairs or positive bootloader slot declarations; shared partitions are written once. MTK scatter targets must exist in the fetched GPT. Device firmware determines which commands and storage operations it supports.

Windows Penumbra tries native WinUSB through nusb, then native COM/VCOM, with no libusb toolkit, filter driver, or libusb DLL. A compatible existing WinUSB or COM driver association is required (see `docs/WINDOWS_USB.md`). Portable package/startup checks passed; physical USB operations remain unverified.

Icon artwork and regeneration script are in `artwork/` and `tools/create_app_icon.py`. Pillow is only needed to regenerate artwork; it is not an application dependency.
