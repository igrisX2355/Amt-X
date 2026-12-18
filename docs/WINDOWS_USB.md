# Windows USB transport

## Confirmed application gap — 2026-12-16

The user reports Amt-X still says an incompatible driver is installed while
an official `antumbra.exe` works with the same device. Earlier package/startup
checks did not validate physical USB compatibility.

Amt-X previously enabled only nusb and explicitly selected `PortBackend::Usb`.
Locked nusb 0.2.7 emits the exact incompatible-driver diagnostic in
`src/platform/windows_winusb/device.rs:217–220` when the device service is neither
`winusb` nor `usbccgp`; the interface equivalent is in `enumeration.rs:267–271`.
Official Antumbra v2.0.0 (`f72152076bb4c0a3fd0f2febefdde40935a2e4c5`)
enables nusb, libusb and serial and defaults to Auto, which tries alternative
backends after USB open fails. Upstream documents MediaTek VCOM for normal
Windows operation. Excluding native COM was a concrete compatibility gap.
The successful backend on the user's device has not yet been captured; do not
claim that source comparison alone proves the physical failure is resolved.

Source evidence:

- [Official release manifest](https://github.com/shomykohai/penumbra/blob/f72152076bb4c0a3fd0f2febefdde40935a2e4c5/tui/Cargo.toml)
- [Official backend selection](https://github.com/shomykohai/penumbra/blob/f72152076bb4c0a3fd0f2febefdde40935a2e4c5/core/src/port/mod.rs)
- [Official CLI default](https://github.com/shomykohai/penumbra/blob/f72152076bb4c0a3fd0f2febefdde40935a2e4c5/tui/src/cli/mod.rs)
- [Official Windows requirements](https://github.com/shomykohai/penumbra/blob/f72152076bb4c0a3fd0f2febefdde40935a2e4c5/README.md)

## Current transport selection

Windows builds retain feature `amtx-native/penumbra-winusb` and enable nusb plus
Penumbra's native serial backend through a Windows-only Cargo dependency.
Opening tries WinUSB first; no match, enumeration failure or open failure falls
back to native Windows COM/VCOM. Both failures remain in Connection details.
After a port opens, protocol/DA failures stop that session; no transport fallback
or automatic write retry occurs. Discovery still polls while awaiting a device.

nusb calls Microsoft WinUSB directly through windows-sys. The native serial
backend uses `serialport::COMPort` and `open_native()` with the existing Windows
COM driver. Neither path installs or changes drivers, ships libusb, or requires
a libusb toolkit/filter. Existing driver association still determines whether a
WinUSB or COM interface is available. WinUSB needs its ordinary driver and a
registered device-interface GUID; VCOM uses the existing MediaTek COM binding.
Shared engine builds explicitly enable upstream local signing and `exploits`,
matching official Antumbra's automatic DA patch/fallback behavior. That is a
protocol feature, independent of WinUSB/COM driver selection. A DA-upload SLA
error must not be relabeled as an incompatible driver. The user confirms the same
DA works with official Antumbra, but the successful technique remains unknown.
Android continues using permission-gated USB Host
callbacks; its build excludes nusb, serial and libusb.

References:

- [nusb 0.2.7 Windows documentation](https://docs.rs/nusb/0.2.7/nusb/#windows)
- [Microsoft WinUSB requirements](https://learn.microsoft.com/en-us/windows-hardware/drivers/usbcon/winusb-installation)

Build notices must include nusb and serialport and exclude rusb/libusb1-sys.
Unit tests cover WinUSB short-circuiting, fallback on absence/open errors,
no devices and retention of both diagnostics. Windows compilation/package
results are recorded in [build evidence](WINDOWS_BUILD_VERIFICATION.md).
Termux host tests do not execute the actual Windows COM implementation.

## Discovery isolation and remaining hardware validation

Known-port discovery has no VID/PID override, preserving upstream BROM,
preloader and supported OEM classifications. Ordinary MediaTek MTP/ADB devices
do not match by vendor alone. Transient discovery/open errors retain their
original diagnostic behind Connection details with a steady waiting label.
Before detection, desktop commands drain and Amt-X stops only its own private
ADB server. App ADB/Fastboot actions stay blocked until MTK releases transport.
External tools can still hold interfaces; the private-port bind has a short race.

Upstream selects the first known matching device: test with one MediaTek device.
On the same Windows machine and driver association as successful Antumbra, verify
both WinUSB and native VCOM detection, BROM/preloader/DA transitions,
restart/detach/reconnect, DA upload, partition inventory and retained-session
readback before disposable write/erase. Record exact VID:PID, driver service,
Antumbra version/backend, Amt-X diagnostics and readback hashes. None of these
physical checks has been performed here. Follow PLATFORM_VALIDATION.md.
