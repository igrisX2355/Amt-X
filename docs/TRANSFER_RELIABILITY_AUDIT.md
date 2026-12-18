# Transfer reliability audit — Android and Windows

## Report and evidence boundary

The user confirms Android DA connection now succeeds, then saving boot.img fails
with a read timeout. No trace from the failing device establishes its exact
packet sequence. The defects below were reproduced from source and scripted
peers; whether the Android framing repair resolves that device's timeout needs
a physical retest. No successful physical read/write/erase is claimed.

## End-to-end path

The fetched inventory unlocks the toolkit. A selected exact partition and slot
plan reach the platform connector, retained JNI handle, serialized Rust DA
worker, geometry validation, and upstream XFlash/XML protocol. Android supplies
permission-gated bulk/control callbacks; Windows uses native WinUSB or existing
COM/VCOM. Readback streams through a bounded writer into an exclusively created
file, checks exact length and syncs. Android SAF export starts only after native
read completion. Therefore the reported native read timeout precedes SAF export.
Errors close/invalidate the retained session and require reconnect; failed writes
are not replayed. GPT mutation also invalidates cached geometry.

## Demonstrated defects and repairs

### Android USB framing and timeout semantics

Previously every USB receive requested 16 KiB, even when the protocol required
a small response. A DA can send a complete endpoint packet and wait for host
ACK without a short packet or zero-length packet. An oversized Android bulk
request can then wait for data that the DA will send only after that ACK.
The strict JNI peer records the old request as `16384 > 8`; the old library
fails that regression (`build/mtk-packet-jni-red.log`).

The adapter now reads through the last endpoint packet needed for the current
logical response, rounding up to the selected IN endpoint's maximum packet
size. It retains surplus bytes for subsequent protocol reads and restores
already consumed bytes if a receive fails. `getReadPacketSize()I` is validated
before commands; Kotlin supplies the claimed endpoint's `maxPacketSize`.
Tests cover 512/1024-byte packets, 16 KiB and 1 MiB responses, coalesced data,
fragmentation, timeout preservation, and invalid endpoint sizes.

Read timeout now measures inactivity: successful data resets the idle clock.
Write timeout applies per callback, as in the upstream native transports,
rather than to the aggregate duration of a progressing frame. Individual
callbacks remain bounded to ten seconds; upstream sparse logical waits are
bounded to five minutes. The initial 90-second handshake phase still expires
and DA entry clears that phase bound. Failed writes receive no implicit retry.
No timeout value was increased to hide the original failure.

### Shared DA completion and packet validation

XML previously swallowed a timeout while waiting for final `CMD:END`. A read
could receive all bytes yet falsely report success without DA completion.
The repair requires that final response and retains upstream resumed-session
`CMD:START` timeout tolerance. The later stress campaign reproduced substring
command matches, non-OK completion and early END success. Lifetime checks now
parse exact command elements and require explicit OK for END; START still accepts
its documented no-result form. Named writes require one complete DOWNLOAD-FILE
before END and reject duplicate downloads.

XFlash previously panicked on a one-to-three-byte status payload. It now
returns a protocol length error. Both protocols reject zero negotiated packet
lengths; direct XFlash download rejects zero chunk size. The old XML path was
reproduced entering a nonadvancing loop and explicitly terminated during the
red test (`build/penumbra-zero-packet-red.log`).

The current 27 vendor tests execute real XFlash/XML read, write and erase code, including
checksums, consecutive reads, ACK order, exact offset/section selection, final
errors, truncation and zero-length negotiation. See
[local patch provenance](PENUMBRA_PATCHES.md). These shared changes affect both
platforms. No Windows driver change is inferred from Android bulkTransfer
behavior; official native WinUSB also uses buffered endpoint reads.

Additional reproduced repairs bound download buffers by the smaller of image
and packet size, and prevent XFlash checksum accumulator overflow on a legal
large chunk. The delayed DA1 hardware-init peer verifies the narrow official
timeout update. Engine selected-file guards reject premature EOF instead of
allowing upstream padding to synthesize bytes. Independent transcript/oracle
tests cover fragmented readers, truncation, sparse geometry and a streamed
XFlash image larger than 4 GiB. XML large declared sizes are tested with early
rejection, not successful multi-gigabyte writes. Receive-frame allocations are
still not globally bounded. See [patch provenance](PENUMBRA_PATCHES.md).

## UI integration and independent review

Shared Compose screens use graphite/copper panels, separate connection/toolkit
navigation, task tabs, fetched partition selectors and retained exact/A/B/both
write review. MediaTek has its own partition, image, firmware and backup pages.
Library details reside in Settings/About. A retained or detecting connection
family disables the other; Disconnect releases ownership. Policy tests cover
pending detection, retained sessions, release and invalid overlap.

Three workers handled Android transport, upstream protocol tests and shared UI.
The UI worker independently reviewed framing and protocol changes; its write
timeout finding produced the matching partial-write repair and regression.
The protocol worker independently reviewed final toolkit ownership, navigation, destructive confirmations and the MTK preflight follow-up; no blocker remained. MTK scatter now checks each target with a separate 64-bit file preflight instead of Android Fastboot's 4 GiB check. Native sparse geometry remains checked immediately before each write, and the confirmation explicitly describes partial completion on later failure.
The coordinator reviewed retained-worker/resource handling, readback persistence,
SAF ordering, ownership integration and final changes. Headless Termux cannot
establish visual appearance or interaction correctness on Android/Windows.

The later lifecycle campaign reproduced a pre-native validation failure that
left a live connector while the UI released ownership, and duplicate scatter
confirmation before recomposition. All slot targets are now prevalidated before
the first write; a scatter review is consumed synchronously. Error/GPT/disconnect
cleanup waits in NonCancellable before releasing ownership. Failed cleanup retains
ownership even without an inventory and offers explicit Disconnect; detection
finalization attempts session and detection cleanup independently and retains the
initial failure. No failed transfer is automatically replayed. Deterministic
helper/callback tests do not constitute a successful physical retained session.

## Remaining validation

Follow [platform procedures](PLATFORM_VALIDATION.md). First read boot twice into
new destinations and compare exact lengths and SHA-256 against official
Antumbra using identical device/DA inputs. Then use a disposable partition for
write/readback and erase verification. Repeat on Windows with existing drivers.
Record build, SoC, VID/PID, endpoint packet size, DA/auth/preloader hashes and
complete failure stage. No forced retries or destructive tests run here.

Android ART permission and SAF-provider behavior, physical detach timing,
DA-entry USB reenumeration, native Windows driver execution, and manual visual
layout remain unverified. DA-advertised unbounded receive-frame allocations remain
an upstream robustness concern. Full successful DA initialization/EMI/auth/GPT
and retained storage peers, same-device official comparisons and Android
Fastboot automatic re-sparsification remain open. Current phase-aware XML
validation has strict-peer coverage, but physical DA compatibility still needs
the platform retests below.

Current commands, counts and artifact hashes are recorded in [PROGRESS.md](../PROGRESS.md).
