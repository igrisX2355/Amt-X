# Local Rust engine

Amt-X switched to an in-process Rust scatter parser so both Android and desktop use the same code. The Kotlin layer delegates through this engine to a small JNI binding. There's no Python runtime, no subprocess engine, no network backend, and no alternate Kotlin parser.

The JNI dependency is jni 0.21.1 with default features disabled. Its implementation was checked for byte-array bounds, copying, exception handling and allocation. Cargo.lock pins the full dependency graph.

Windows desktop uses `amtx-native/penumbra-winusb`: Penumbra's existing backend calls Microsoft WinUSB directly, then tries a native COM fallback if USB discovery fails. Other desktop hosts use libusb. Android builds enable only the external-transport adapter, passing synchronous bulk and control callbacks from a permission-gated USB Host connection into Rust. Native serial runs only on Windows.

Both platforms now explicitly enable the upstream `localslakeyring` and `exploits` features for official-app protocol behavior. Defaults and unrelated transports stay disabled.

## How it works

Connect flow: the user uploads the selected DA/auth data (optionally with a compatible preloader/EMI). The engine gets the partition table and keeps the live device/protocol for toolkit operations. A Rust worker owns the DA/auth/preloader bytes and the Device that borrows them on its stack. Listing, writing, readback and raw erase run serially on that worker and reuse the same uploaded DA.

The JNI registry stores bounded opaque handles, clones the session reference before releasing its lock, and holds no lock during USB work or Java progress callbacks. Progress callbacks cannot synchronously invoke another DA command or close the same session — those calls are rejected to prevent self-deadlock. Status queries stay available.

The active connector keeps its handle until Disconnect or failure. A failed worker operation closes the protocol and marks the session inactive; the connector then releases its handle/USB resources and requires a new Connect. Dropping the last session reference signals worker shutdown.

Each operation validates exact partition names and current connected-table geometry, rejects ambiguous targets and unknown sections, and preflights image/partition sizes. Before named writes, raw/sparse geometry validation checks expanded capacity, headers, chunk lengths and block accounting, then restores the encoded stream position. Encoded size remains the transfer length. CRC contents are not verified; trailing bytes and images larger than the target are conservatively rejected. Named image writes retain the upstream non slot-aware protocol. Readback and raw erase use exact matched address, size and storage section via read_offset/erase_offset, avoiding name/active-slot fallback. Readback creates a new file exclusively, bounds bytes while streaming, checks exact length, syncs output and removes partial files on failure.

## Windows path

The Windows WinUSB path needs the ordinary Microsoft WinUSB driver and a device-interface GUID. The native COM fallback accepts an existing MediaTek VCOM/COM binding. This path requires no libusb toolkit, filter driver or libusb runtime DLL. Automatic driver association depends on firmware descriptors; otherwise an appropriate signed device driver package/INF is needed.

The upstream `localSLA` keyring and explicit `exploits` feature are enabled on both platforms. No remote provider is configured. It covers only its existing supported key family; an auth file does not provide a signer. Unsupported challenges can enter upstream's zero-filled-signature fallback; rejected authorization still fails with stage-specific diagnostics. Connect can automatically attempt upstream DA patching, SRAM preloader recovery and extension loading. The signer-only build was physically retested and still failed; the same DA works in official Antumbra. Optional preloader data is bounded to 64 MiB and parsed before protocol commands.

## Release size and portable Windows delivery

Rust release builds use `debug = 0`, `strip = "debuginfo"`, thin LTO and one codegen unit. Panic unwinding stays enabled because JNI catches Rust panics. Only the reported DLL/shared library enters the portable payload; PDBs and other linker sidecars do not.

Windows packages via `:composeApp:createReleaseDistributable` with ProGuard enabled. ProGuard keeps JNI binding/engine names and the progress callback signature. It preserves runtime annotations and structural metadata, while source/line/local-variable debug attributes are omitted. The pinned Compose 1.10 jlink task strips JVM debug information, commands, headers and man pages and retains a minimal runtime module set. This removes build/debug data without disabling error handling or operational logs. Do not change `panic` to `abort` to save space.

The portable packager embeds this app image and runtime into a single Windows EXE. No MSI, installer or installed Java is required. Windows still loads the expanded JVM/DLL files from a verified per-user cache.

## Boundary and validation

- JNI API 1 exposes version negotiation and scatter byte-array parsing. Kotlin converts strict UTF-8; Rust independently validates UTF-8 and checks the 4 MiB limit before copying the array. JNI translates invalid data into exceptions and contains Rust unwinding.
- Rust accepts indexed scatter records only, resets fields at each record, handles BOM/quotes/inline comments, and emits enabled records with conservative ASCII names. It skips missing, disabled, NONE, unsafe and incomplete entries. A later invalid filename clears an earlier valid filename in the same record.
- Output preserves order, has a versioned header, and is limited to 4096 records. Kotlin checks the returned contract again before using entries to plan writes. Fastboot plan validation, confirmation, complete image preflight and stop-on-failure behavior remain in place.
- Scatter parser state is per-call; concurrent parses do not share mutable records. DA state is retained only inside its serialized session worker. Folder scanning runs on an IO dispatcher on both platforms.
- The native binding's names are preserved by the app shrinker rules. A missing or incompatible library is reported; Settings shows the native engine version or loading failure.

## Reproducible builds

Requires: JDK 21, Python 3.9+, Cargo/Rust supporting edition 2024, Android SDK 36 and an Android NDK.

Desktop: install Rust's MSVC toolchain and Visual Studio C++ build tools. The desktop build packages its host DLL automatically. Use the NDK and installed Rust Android targets for Android cross compilation. Default APK ABI is `arm64-v8a`; opt into installed targets with `-PandroidAbis=arm64-v8a,x86_64,armeabi-v7a,x86`. The build fails if a requested target cannot compile.

On Termux ARM64, NDK host tools are x86_64. The builder uses the native Termux clang with the NDK API-26 sysroot and matching static NDK unwind library. Undefined native symbols fail linking. The staged library is checked for architecture, 16 KB load alignment, host runtime search paths and unbundled dependencies. `patchelf` removes the compiler's injected host search path.

Commands used here (SDK environment must already be set):

~~~sh
cargo test --locked --manifest-path rust/Cargo.toml --features amtx-native/penumbra-desktop,amtx-native/penumbra-android
cargo test --locked --manifest-path rust/Cargo.toml -p amtx-engine --no-default-features --features penumbra-external
./gradlew --no-daemon -Pandroid.aapt2FromMavenOverride=/data/data/com.termux/files/usr/bin/aapt2 :composeApp:desktopTest :composeApp:assembleDebug :composeApp:createDistributable
~~~

Desktop tests use -Xcheck:jni and load the packaged resource. NativeEngineTest exercises JNI versioning, UTF-8/size errors, recovery after exceptions, scatter records and 128 concurrent parses. Existing scatter tests now exercise Rust through the actual JNI bridge. PenumbraNativeTest checks the packaged desktop dependency notice for the AGPL source and platform backend scope. MtkSessionNativeTest checks missing handles, idempotent close, invalid DA preflight and JNI recovery. These tests do not connect to a physical MediaTek device.

The APK library was extracted and executed directly on this ARM64 Android host with tools/NativeSmoke.java. To reproduce after extracting `lib/arm64-v8a/libamtx_native.so` to `build/apk-jni-smoke`:

~~~sh
javac -cp composeApp/build/libs/composeApp-desktop.jar -d build/apk-jni-smoke tools/NativeSmoke.java
java -Xcheck:jni -cp build/apk-jni-smoke:composeApp/build/libs/composeApp-desktop.jar NativeSmoke /absolute/path/to/extracted/libamtx_native.so
~~~

This verifies JNI on Android's native linker under Termux's JVM. It does not establish Android ART behavior, USB descriptors, device timing, successful DA upload or storage operations on physical hardware. Those remain platform validation requirements.

AndroidMtkTransportTest runs real Penumbra identification through scripted JVM USB callbacks, including fragmented/coalesced reads, invalid lengths and callback exceptions. Its tests also reject invalid DA-operation inputs before USB commands and verify recovery. The host library includes this callback path for testing; the Windows USB backend tries native WinUSB through nusb, then native COM and other desktop hosts use libusb. The same tests can load the APK-extracted library with `-Damtx.native.path=/absolute/path/to/libamtx_native.so`. These tests do not validate Android ART, USB descriptors, device timing, successful DA upload or storage operations on physical hardware.

Android endpoint-aware USB framing lives in Amt-X's `rust/native/src/android_mtk.rs`, outside this vendor patch. The Windows USB backend tries native WinUSB through nusb, then native COM and other desktop hosts use libusb.

~~~sh
python3 - <<'PY'
from pathlib import Path
import os, subprocess, zipfile
root = Path.cwd()
folder = root / 'build/apk-da-smoke'
folder.mkdir(exist_ok=True)
library = folder / 'libamtx_native.so'
with zipfile.ZipFile('composeApp/build/outputs/apk/debug/composeApp-debug.apk') as apk:
    assert apk.testzip() is None
    library.write_bytes(apk.read('lib/arm64-v8a/libamtx_native.so'))
cache = Path(os.environ.get('GRADLE_USER_HOME', Path.home() / '.gradle')) / 'caches/modules-2/files-2.1'
dependencies = [
    'junit/junit/4.13.2/*/junit-4.13.2.jar',
    'org.hamcrest/hamcrest-core/1.3/*/hamcrest-core-1.3.jar',
    'org.jetbrains.kotlin/kotlin-test/2.3.0/*/kotlin-test-2.3.0.jar',
    'org.jetbrains.kotlin/kotlin-test-junit/2.3.0/*/kotlin-test-junit-2.3.0.jar',
]
classpath = [root / 'composeApp/build/classes/kotlin/desktop/test',
             root / 'composeApp/build/libs/composeApp-desktop.jar',
             root / 'composeApp/build/compose/binaries/main/app/Amt-X/lib/app/*']
for pattern in dependencies:
    matches = list(cache.glob(pattern))
    assert len(matches) == 1, (pattern, matches)
    classpath += matches
subprocess.run(['java', '-Xcheck:jni', '-Damtx.native.path=' + str(library),
                '-cp', os.pathsep.join(map(str, classpath)), 'org.junit.runner.JUnitCore',
                'dev.amtx.platform.AndroidMtkTransportTest',
                'dev.amtx.platform.MtkSessionNativeTest'], check=True)
PY
~~~

The standalone packet peer also loads that extracted Android library and checks twelve packet/fragment combinations, invalid packet sizes and a progressing frame longer than one second:

~~~sh
javac -cp composeApp/build/libs/composeApp-desktop.jar -d build/apk-da-smoke tools/AndroidMtkPacketSmoke.java
java -Xcheck:jni -cp build/apk-da-smoke:composeApp/build/libs/composeApp-desktop.jar AndroidMtkPacketSmoke "$PWD/build/apk-da-smoke/libamtx_native.so"
~~~

APK signature verification uses SDK build-tools 36.0.0:

~~~sh
"$ANDROID_HOME/build-tools/36.0.0/apksigner" verify --verbose composeApp/build/outputs/apk/debug/composeApp-debug.apk
llvm-readelf -d build/apk-da-smoke/libamtx_native.so
llvm-nm --dynamic --defined-only build/apk-da-smoke/libamtx_native.so
~~~

The SDK's `zipalign` binary is x86_64 and cannot execute on this ARM64 host. The final audit instead checked each packaged shared library's uncompressed local-header data offset directly for 16 KiB alignment:

~~~sh
python3 - <<'PY'
from pathlib import Path
import struct, zipfile
apk = Path('composeApp/build/outputs/apk/debug/composeApp-debug.apk')
with apk.open('rb') as source, zipfile.ZipFile(apk) as archive:
    libraries = [p for p in archive.infolist() if p.filename.startswith('lib/') and p.filename.endswith('.so')]
    assert libraries
    for entry in libraries:
        assert entry.compress_type == zipfile.ZIP_STORED
        source.seek(entry.header_offset)
        header = source.read(30)
        assert header[:4] == b'PK\x03\x04'
        name, extra = struct.unpack_from('<HH', header, 26)
        offset = entry.header_offset + 30 + name + extra
        assert offset % 16384 == 0, (entry.filename, offset)
        print(entry.filename, offset)
PY
~~~
