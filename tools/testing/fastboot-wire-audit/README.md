# Scripted Android Fastboot control-flow audit

Run after `:composeApp:assembleDebug`:

```sh
python tools/testing/fastboot-wire-audit/run.py --sdk "$ANDROID_HOME"
```

The script compiles only test fixtures with `javac`, then loads the existing compiled
Android application classes. Kotlin2.3.0/coroutine1.9.0 dependencies must already be
in the Gradle cache. Reports go to `build/fastboot-wire-audit` by default. Override
`--classes`, `--gradle-home` or `--report-dir` when necessary. No downloads or Gradle
builds run from this tool.

Evidence: real production Fastboot private helpers and full public flash method,
scripted endpoint return values, actual local file descriptors and sparse filesystem
holes across 2GiB/4GiB boundaries, reviewed command ordering, malformed responses,
short writes, source length changes and cancellation semantics. JVM heap is capped
at128MiB. Large-file fixtures contain filesystem holes and are deleted after use;
logical file size reaches4GiB-1 without allocating a payload array of that size.

Limitations: Android package shims and Unsafe allocation deliberately bypass platform
constructors, permission dialogs, UsbManager services and ART. This is **not Android
runtime, SAF-provider, physical USB, Windows or performance validation**. Simulated
slow-INFO elapsed time is a virtual endpoint accounting value, not a measured wait.
Mid-transfer cancellation currently allows the existing synchronous transfer to finish
and reports cancellation afterward; the app exposes no running-transfer Cancel action.
These fixtures characterize that behavior and do not introduce an abort implementation.

INFO/TEXT regression expectations require the repaired helpers to drain valid progress
to an actual OKAY/FAIL/DATA response, retaining command output within128KiB and marking
truncation explicitly. No completion is inferred from an output limit.
