# Amt-X

Cross-platform Android and Windows device service utility. The current app has a violet/ice-blue shared Material 3 interface and custom AX app icon, desktop ADB/Fastboot discovery and reboot actions, confirmed single and scatter batch Fastboot writes, Android USB Host discovery and permission requests, Android Fastboot USB flashing, native image pickers, conservative scatter metadata utilities, and Penumbra identification, DA based partition discovery, confirmed partition writing, readback and raw erase. Android uses permission-gated USB Host callbacks into Rust; Windows uses native WinUSB through nusb with native COM/VCOM fallback; other desktop hosts use libusb. Windows delivery now targets one portable EXE with a bundled JVM and no installer. The portable release passed Windows build, JNI, extraction/cache and startup checks. Physical device validation remains outstanding.

## Stack

- Compose Multiplatform: shared Material 3 app UI; Android and Windows desktop targets.
- Kotlin platform layer: Android USB Host permissions and desktop ADB/Fastboot process integration. Windows portable packaging/startup checks passed; hardware validation remains outstanding.
- Local Rust engine: bounded scatter parsing and Penumbra device operations through JNI on Android and desktop; no separate backend process. Gradle bundles native libraries and native dependency notices.

## Build

Use JDK 21, Python 3.9+ (build tool only), Cargo/Rust with edition 2024 support, and Gradle. Android builds require SDK platform 36, an NDK and the selected Rust targets. Windows desktop builds require a Windows host and MSVC build tools. Rust checks run with cargo test --locked --manifest-path rust/Cargo.toml.

The Android debug APK is produced at composeApp/build/outputs/apk/debug/composeApp-debug.apk. On ARM64 Termux, set ANDROID_HOME and ANDROID_SDK_ROOT to the local SDK and pass -Pandroid.aapt2FromMavenOverride=/data/data/com.termux/files/usr/bin/aapt2.

Windows users run one `Amt-X-0.1.0-portable.exe` directly. No application setup,
Java installation, administrator elevation or network download is needed. The EXE
contains the app, native engine and private JVM; on first run it expands them into
`%LOCALAPPDATA%\Amt-X-portable\<content identity>` and verifies cached files on
subsequent runs. Close the app before deleting old release caches. Desktop
ADB/Fastboot commands use bundled Platform Tools 37.0.3, including both required
runtime DLLs; Windows never searches PATH for them. Other desktop hosts retain
PATH discovery. Native MediaTek tries Windows WinUSB, then native COM/VCOM with the existing driver binding.

To build on Windows x64, run
`powershell -ExecutionPolicy Bypass -File tools/build_windows.ps1` with JDK 21,
Python 3.9+, Git, Rust MSVC, Visual Studio C++/Windows SDK and Android SDK 36.
Preinstalled WiX is unnecessary (Compose downloads internal WiX tooling). The script tests Rust/JNI, creates a minified release app
image, checks JNI against the shrunk JARs, and embeds it in one compressed EXE at
`composeApp/build/compose/binaries/portable/Amt-X-0.1.0-portable.exe`.
No MSI or installer EXE is built. Release builds omit native/debug sidecars and
JVM debugging attributes; the bundled JVM is already stripped by jlink.

[Download portable Windows EXE](https://github.com/Binkans38/Amt-X/actions/runs/49815186403/artifacts/17009003453)
on your PC, extract the artifact ZIP, and run its `Amt-X-0.1.0-portable.exe`.
The private artifact is retained for 14 days; only the EXE (41.65 MiB) is needed. This build includes bundled ADB/Fastboot/DLLs, a private JVM and the MTK discovery fixes. Windows release/startup checks passed; physical USB validation remains outstanding. Evidence is recorded in docs/WINDOWS_BUILD_VERIFICATION.md.

[Windows build evidence](docs/WINDOWS_BUILD_VERIFICATION.md) distinguishes the
historical installer build from portable verification. The private GitHub
workflow builds on Windows; Termux itself cannot produce a Windows app image.

See ARCHITECTURE.md, PROGRESS.md, docs/NATIVE_ENGINE.md and docs/PLATFORM_VALIDATION.md. The default Android ABI is arm64-v8a; request other installed Rust/NDK targets with -PandroidAbis.


The platform workspace scans the selected firmware folder, parses bounded MTK scatter metadata, and matches exact image filenames. Missing and ambiguous names cannot be selected. Matched images can be selected as an ordered batch; the app preflights every selected image, requires explicit confirmation, and stops on the first failed write. Android single and batch Fastboot writes use USB Host. Penumbra workflows remain under development, and Android ADB/Fastboot still need physical device validation.

Desktop ADB supports device discovery, reboot, and reboot-to-bootloader through bundled Windows platform tools (PATH on other hosts). Amt-X uses a private ADB server port and drains active commands before stopping its server for MTK detection; it does not stop the global ADB server. Android USB ADB discovery, AndroidKeyStore host-key authentication, authorized-device listing, and reboot service streams are implemented; TLS-upgraded peers and physical device verification remain pending.

Android Fastboot accepts single and scatter batch writes through selected document URIs. Each image must have a known size that fits the Fastboot download request; data is streamed in bounded chunks.

Android and desktop MTK partition tools include full-image readback and raw erase. Android stages images and readback in private cache and exports backups to a newly created SAF document. Readback requires a new destination filename; existing files are preserved. Raw erase has a separate partition-name confirmation and does not format a filesystem. Use Connect to wait for a BROM/preloader device and upload the compatible DA once. The fetched partition table unlocks the toolkit; writes, readback and raw erase reuse that live session. Disconnect or a protocol error requires a new connection. Partition-table writes/erases also require reconnect before further operations. Hardware validation remains outstanding.

The platform workspace also uses Connect → fetch device information/partitions → Open toolkit. Android requests USB permission and performs ADB host-key authorization; Fastboot readiness is a responsive protocol handshake, not an authentication or unlock bypass. The compact command console supports ADB shell text and supported Fastboot wire commands, including getvar and locked/slot state. Desktop translates these to platform tools without a host shell. Image commands requiring a DATA phase use the reviewed image workflow. A/B/both targeting expands observed slot pairs or positive bootloader slot declarations; shared partitions are written once. MTK scatter targets must exist in the fetched GPT. Device firmware determines which commands and storage operations it supports.

Windows Penumbra tries native WinUSB through nusb, then native COM/VCOM, with no libusb toolkit, filter driver or libusb DLL. A compatible existing WinUSB or COM driver association is required; see [Windows USB setup and validation](docs/WINDOWS_USB.md). Portable package/startup checks passed; physical USB operations remain unverified.

Icon artwork and regeneration script are in `artwork/` and `tools/create_app_icon.py`. Pillow is only needed to regenerate the artwork; it is not an application dependency.
