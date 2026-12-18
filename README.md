<p align="center">
  <img src="thumbnail.jpg" alt="Amt-X banner" width="720">
</p>

# Amt-X 😄

**Amt-X isn't a copy — it's a carefully chosen name. Yes, It works similar to the tool you're thinking.**

An Open-Source tool for MediaTek devices. Works on Android and Windows. No root required. just OTG. 

## What it does

- **MTK DA Flasher** — upload DA, read partition table, write / read back / erase partitions
- **Fastboot** — single file or scatter batch flashing, reboot to bootloader
- **ADB** — device discovery, reboot, reboot-to-bootloader (bundled tools on Windows)
- **Scatter parsing** — built-in Rust parser, handles batch selection and preflight checks

**DISCLAIMER:** Use this tool at your own risk. Flashing operations may brick your device, cause data loss, or result in permanent damage. I, the developer, and any contributors take absolutely no responsibility for any damage or loss caused by using this tool. You are solely responsible for your actions and their consequences.

## Platforms

| Platform | USB Backend | Notes |
|----------|-------------|-------|
| Android | USB Host | APK install, no root |
| Windows | WinUSB → COM/VCOM fallback | One portable EXE, bundled JVM + Platform Tools |
| Linux/macOS | libusb | Desktop build |

## Quick start

**Android:** Install the APK from `composeApp/build/outputs/apk/debug/composeApp-debug.apk`. Grant USB permission when prompted.

**Windows:** Download `Amt-X-0.1.0-portable.exe` and run it. Expands to `%LOCALAPPDATA%\Amt-X-portable\`. No installer, no system Java needed.

## Build

Requires: JDK 21, Python 3.9+, Cargo/Rust 2024, Gradle.

```bash
# Rust tests
cargo test --locked --manifest-path rust/Cargo.toml

# Android APK
./gradlew :composeApp:assembleDebug

# Windows portable EXE
powershell -ExecutionPolicy Bypass -File tools/build_windows.ps1
```

Default Android ABI: `arm64-v8a`. Override with `-PandroidAbis=arm64-v8a,x86_64`.

## Documentation

- `docs/NATIVE_ENGINE.md` — how the Rust engine works across platforms
- `docs/PENUMBRA_PATCHES.md` — local changes to the Penumbra vendor
  
## Licenses & credits

Banner credit: https://t.me/Srijanisntonline

Amt-X bundles several open-source components:

| Component | License | Role |
|-----------|---------|------|
| [Penumbra](https://github.com/shomykohai/penumbra) | AGPL-3.0 | MediaTek DA protocol, scatter, XFlash/XML |
| nusb | MIT/Apache-2.0 | Windows WinUSB backend |
| [libusb](https://libusb.info/) | LGPL-2.1 | Linux/macOS USB backend |
| [Compose Multiplatform](https://github.com/JetBrains/compose-multiplatform) | Apache-2.0 | Shared UI (Android + Desktop) |
| [Kotlin](https://kotlinlang.org/) | Apache-2.0 | Platform layer |
| [Rust](https://www.rust-lang.org/) | MIT/Apache-2.0 | Native engine |
| [Gradle](https://gradle.org/) | Apache-2.0 | Build system |

Full license texts are packaged in the build output (`THIRD_PARTY_RUST.txt` for native deps).

**Manifested & Integrated by Srijan!!!** 😉 (RKTRAV)
