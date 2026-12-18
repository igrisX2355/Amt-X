# Amt-X 😄

**Amt** isn't a copy — it's a carefully chosen name.

Cross-platform Android/Windows device service utility. Shared Material 3 UI, custom AX icon, desktop ADB/Fastboot discovery and reboot, single + scatter batch Fastboot writes, Android USB Host + permissions, native image pickers, scatter metadata utilities, and Penumbra identification with DA-based partition discovery, write, readback, raw erase.

Android: permission-gated USB Host → Rust. Windows: native WinUSB (nusb) + COM/VCOM fallback. Other desktop: libusb. Windows ships as one portable EXE with bundled JVM, no installer.

## Stack

- Compose Multiplatform: shared Material 3 UI (Android + Windows desktop)
- Kotlin platform layer: Android USB Host, desktop ADB/Fastboot
- Rust engine: bounded scatter parsing, Penumbra ops via JNI, no separate backend

## Build

JDK 21, Python 3.9+, Cargo/Rust 2024, Gradle.

```bash
cargo test --locked --manifest-path rust/Cargo.toml
```

Android: SDK 36, NDK, Rust targets → `composeApp/build/outputs/apk/debug/composeApp-debug.apk`

Windows portable: run `Amt-X-0.1.0-portable.exe` directly. Expands to `%LOCALAPPDATA%\Amt-X-portable\`, verifies cache on restart. Bundled Platform Tools 37.0.3 + DLLs.

Build Windows:
```powershell
powershell -ExecutionPolicy Bypass -File tools/build_windows.ps1
```
Needs: JDK 21, Python 3.9+, Git, Rust MSVC, VS C++/Windows SDK, Android SDK 36. Outputs one EXE at `composeApp/build/compose/binaries/portable/`.

See `docs/NATIVE_ENGINE.md` and `docs/PLATFORM_VALIDATION.md`. Default ABI: arm64-v8a (override with `-PandroidAbis`).

## How It Works

Workspace scans firmware folder, parses MTK scatter, matches exact filenames. Batch select → preflight → confirm → write (stops on first failure). Android Fastboot via USB Host. Penumbra WIP; ADB/Fastboot need device validation.

Desktop ADB: discovery, reboot, reboot-to-bootloader (bundled tools on Windows). Private ADB server port, drains before MTK detection — doesn't touch global ADB. Android: USB ADB discovery, AndroidKeyStore auth, authorized devices, reboot streams.

Android Fastboot: single + scatter batch via document URIs, bounded chunk streaming.

MTK partition tools: readback (SAF export, new filename), raw erase (partition confirmation, no FS format). Connect → upload DA → fetch partition table → live session for write/readback/erase. Reconnect on disconnect/error.

Windows Penumbra: WinUSB → COM/VCOM, no libusb/filter driver. Needs existing WinUSB/COM driver (see `docs/WINDOWS_USB.md`). Portable checks passed; physical USB unverified.

Icon artwork + script in `artwork/` and `tools/create_app_icon.py` (Pillow only for regeneration).
