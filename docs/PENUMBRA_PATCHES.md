# Local Penumbra changes

The vendored source is based on upstream commit
`7eb337f` (`core(xflash): Fix hang on some DAs due to patching`).
The upstream license and copyright files remain present.

Amt-X adds the `external-transport` feature in `core/Cargo.toml`.
It permits an application-supplied `MtkPort` without selecting a built-in
USB backend. `core/src/port/backend/mod.rs` accepts that feature; the
built-in `PortType` enum, its enum-dispatch implementation and its public
export are conditional on the existing backend features. The generic
`MtkPort` and device builder remain available in external-only builds.

Android uses this feature with its permission-gated USB Host JNI callbacks.
Windows selects nusb native WinUSB with native COM/VCOM fallback; other desktop hosts continue to select libusb. No new exploit or authentication-bypass implementation is added by this vendor patch. The transfer reliability changes below harden existing DA protocols.

The `localslakeyring` feature also explicitly enables `dep:sha2`, which its
existing RSA implementation imports. Upstream previously obtained that dependency
indirectly from `exploits`; Amt-X enables the official app's built-in signer
independently of exploits. The current application also explicitly enables the
upstream `exploits` feature to match official Antumbra protocol behavior. This
enables its existing automatic patch, fallback, preloader-recovery and extension
paths; the vendor patch adds no such implementations. The upstream key material
and signing implementation
are unchanged. This restores upstream's limited supported-key coverage; it does
not supply signatures for arbitrary devices or Download Agents.

Inspect the exact local vendor diff with:

```sh
git diff -- vendor/penumbra/core
```

Generated native notices record the upstream revision, local patch scope,
enabled backends and upstream AGPL license text.

`UPSTREAM_REVISION` records the full upstream commit for source checkouts that
vendor these files without a nested Git database. The notice builder reads
that file rather than accidentally identifying the application's Git HEAD.

## DA transfer hardening

The Android boot read-timeout report triggered an audit of the real XFlash/XML
loops. Local changes in `core/src/da` are deliberately narrow:

- XML `check_lifetime` preserves the existing resumed-session `CMD:START`
  timeout tolerance, but a missing final `CMD:END` now fails rather than
  reporting completion. Commands are parsed as exact command elements, not
  substring matches. END requires an explicit OK result; ERR, FAIL, UNKNOWN,
  malformed and missing results fail. START still permits a missing result
  and the existing resumed-session timeout. Strict peers reproduced the old
  permissive completion before this phase-aware repair.
- XML named write requires exactly one DOWNLOAD-FILE of the declared image
  size before accepting END. An early successful END or duplicate download
  now fails instead of reporting a write or transmitting the image again.
- XML and XFlash download buffers use the smaller of the image size and the
  negotiated packet length. A tiny image with a `usize::MAX` packet no longer
  attempts an enormous allocation. This is not a general receive-frame cap;
  peer-controlled Flow/Message allocations remain an open robustness concern.
- XFlash chunk checksums accumulate with wrapping arithmetic before truncating
  to sixteen bits. A legal 16,843,010-byte all-FF chunk previously overflowed
  its u32 accumulator in diagnostic builds. A wide independent checksum oracle
  verifies the corrected bytes and checksum.
- XFlash keeps the long DA1 timeout through hardware setup and SyncSignal,
  then restores the short timeout, including on an invalid sync byte. This
  narrowly incorporates official commit `ce1d4a9c05bd96730aceacd182517313d0e1ca83`;
  the vendor base revision remains unchanged. A delayed-init peer reproduces
  the old timeout and verifies the repair. This does not establish the cause
  of a later physical boot-read timeout.
- XFlash `get_status` rejects a one-to-three-byte response before slicing it,
  preventing a panic on a malformed DA response.
- Negotiated zero packet lengths are rejected in XML/XFlash, and direct
  XFlash download rejects a zero chunk size. Previously these could cause a
  transfer loop to stop making progress.

`core/src/da/transfer_tests.rs` exercises the actual protocol implementations
through a deterministic `MtkPort` peer: multi-chunk and consecutive reads,
checksummed writes, erase progress, exact offset/section commands, truncation,
status errors and completion acknowledgement failures. Tests are included only
under `cfg(test)` from `da/mod.rs`; no new runtime dependency is introduced.
These changes apply to Android and Windows. They do not establish physical
USB correctness or prove the user's exact hardware timeout cause.

Amt-X's engine separately wraps selected image files in `ExactImageReader`.
Premature EOF becomes an error before the generic upstream zero-padding helper
can fabricate image bytes. A final source check rejects unread bytes or growth.
The upstream padding helper is unchanged because other contracts may require it.
The guard cannot freeze same-size mutations or roll back bytes already written.

Run against the application's pinned dependency graph:

```sh
cargo test --locked --manifest-path rust/Cargo.toml -p amtx-engine -p amtx-native -p penumbra-mtk --lib --features amtx-native/penumbra-android
```

Android endpoint-aware USB framing lives in Amt-X's `rust/native/src/android_mtk.rs`,
outside this vendor patch. The upstream native Windows WinUSB/COM backend is
unchanged by that Android-specific repair. See [transfer audit](TRANSFER_RELIABILITY_AUDIT.md).
