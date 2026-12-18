# Installed Fastboot differential over loopback TCP

```sh
python tools/testing/fastboot-tcp-audit/differential.py --fastboot /path/to/fastboot
```

Requires an already-installed Fastboot; this script downloads nothing and contacts
only its own 127.0.0.1 TCP peer. It supplies explicit `-s tcp:127.0.0.1:PORT`, never
USB discovery. Reports, tool version/hash and exact commands are recorded under
`build/fastboot-tcp-audit`. Fixtures are temporary and bounded in encoded size.

Scenarios compare raw256KiB and encoded128KiB/expanded8GiB sparse images under an
advertised64KiB download limit,64/129 progress packets before OKAY, download FAIL
and flash FAIL. An independent sparse decoder verifies all actual raw extents,
nonoverlap, expanded block geometry and reconstructed bytes after re-sparsification.
The peer never allocates8GiB; it stores only the bounded encoded frames and raw
131072/262144-byte expected payloads.

2026-12-16 local execution used `fastboot37.0.1-android-tools`, SHA256
`a0f838388e537fc5aac40760035f5d31e83df836c0be710700c6a8c05c9c8688`.
It is **not** the bundled Windows37.0.3 binary, a Windows/USB run, or a device
storage benchmark. Six cases and96 explicit checks passed locally.

`tools/build_windows.ps1` now runs this same differential against the exact
bundled `fastboot.exe` before portable packaging and preserves the JSON report
under its Windows validation directory. This integration has been reviewed from
source; its Windows execution is pending. The host result above is not evidence
that the bundled Windows binary passed.

Official AOSP comparison pinned revision
`a3b721a32242006b59cb12bd62c9133632af3a2d`:

- https://android.googlesource.com/platform/system/core/+/a3b721a32242006b59cb12bd62c9133632af3a2d/fastboot/README.md
- https://android.googlesource.com/platform/system/core/+/a3b721a32242006b59cb12bd62c9133632af3a2d/fastboot/fastboot.cpp
- https://android.googlesource.com/platform/system/core/+/a3b721a32242006b59cb12bd62c9133632af3a2d/fastboot/fastboot_driver.cpp
- https://android.googlesource.com/platform/system/core/+/a3b721a32242006b59cb12bd62c9133632af3a2d/libsparse/include/sparse/sparse.h

At that revision `fastboot.cpp:1031–1088` queries max-download-size, computes sparse
expanded image geometry and re-sparsifies when needed; the driver resets its
inactivity clock on INFO/TEXT (`fastboot_driver.cpp:464–505`). Android Amt-X's
single-download path lacks automatic re-sparsification. That capability gap remains
open; the focused progress-frame compatibility repair does not implement it.

Shutdown portability regressions: `python -B tools/testing/fastboot-tcp-audit/test_differential.py`.
These fault-injected tests require no Fastboot installation or USB. Windows Fastboot
may reset the socket after consuming an intentional FAIL. The peer accepts that
only at an empty next-command boundary after sending that rejection; premature
resets, truncated frames and commands after rejection fail. The build executes
these regressions before compilation. Both failure cases additionally require
the exact completed payload, intentional rejection and expected client message.
The 2026-12-17 host rerun passed six cases / 102 checks. Bundled Windows
execution remains a separate CI gate.
