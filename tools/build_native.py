#!/usr/bin/env python3
"""Build the local Rust JNI library and stage only Cargo's reported artifact."""
import argparse
import json
import os
from pathlib import Path
import platform
import shlex
import shutil
import struct
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
TARGETS = {"arm64-v8a": ("aarch64-linux-android", "aarch64-linux-android"),
           "armeabi-v7a": ("armv7-linux-androideabi", "armv7a-linux-androideabi"),
           "x86_64": ("x86_64-linux-android", "x86_64-linux-android"),
           "x86": ("i686-linux-android", "i686-linux-android")}

def run(command, **kwargs):
    return subprocess.run([str(part) for part in command], check=True, text=True, **kwargs)

def ndk_root():
    configured = os.environ.get("ANDROID_NDK_HOME") or os.environ.get("ANDROID_NDK_ROOT")
    if configured:
        path = Path(configured)
        if not (path / "source.properties").is_file():
            raise RuntimeError("Configured Android NDK has no source.properties")
        return path
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    candidates = list((Path(sdk) / "ndk").glob("*/source.properties")) if sdk else []
    if not candidates:
        raise RuntimeError("Set ANDROID_NDK_HOME, or install an NDK under ANDROID_HOME/ndk")
    return max(candidates, key=lambda p: tuple(int(x) for x in p.parent.name.split('.') if x.isdigit())).parent

def android_linker(target, clang_target, host, folder, env):
    ndk = ndk_root()
    prebuilts = ndk / "toolchains/llvm/prebuilt"
    tags = {"Windows": "windows-x86_64", "Darwin": "darwin-x86_64", "Linux": "linux-x86_64"}
    toolchain = prebuilts / tags.get(platform.system(), "linux-x86_64")
    sysroot = toolchain / "sysroot"
    if not sysroot.is_dir():
        raise RuntimeError(f"NDK sysroot missing: {sysroot}")
    termux = host.endswith("linux-android") and platform.machine() in ("aarch64", "arm64")
    if termux:
        clang = shutil.which("clang")
        if not clang:
            raise RuntimeError("Termux clang is required to use the NDK sysroot on this host")
        # Run the native compiler with NDK API-26 stubs; NDK's host executable is x86_64.
        unwind_arch = {"armv7-linux-androideabi": "arm", "i686-linux-android": "i386"}.get(target, target.split('-')[0])
        unwind_libraries = list((toolchain / "lib/clang").glob("*/lib/linux/" + unwind_arch + "/libunwind.a"))
        if len(unwind_libraries) != 1:
            raise RuntimeError("NDK target libunwind archive is missing or ambiguous")
        command = [clang, "--target=" + clang_target + "26", "--sysroot=" + str(sysroot), "-fuse-ld=lld", "-L" + str(unwind_libraries[0].parent)]
        linker = folder / (target + "-linker.sh")
        linker.write_text("#!/bin/sh\nexec " + shlex.join(command) + ' "$@"\n')
        linker.chmod(0o700)
    else:
        linker = toolchain / "bin" / (clang_target + "26-clang" + (".cmd" if os.name == "nt" else ""))
        if not linker.is_file():
            raise RuntimeError(f"NDK compiler missing: {linker}")
    env["CARGO_TARGET_" + target.upper().replace('-', '_') + "_LINKER"] = str(linker)
    return toolchain

def inspect_android(library, toolchain, abi):
    reader = shutil.which("llvm-readelf") or shutil.which("readelf")
    if not reader:
        candidate = toolchain / "bin" / ("llvm-readelf.exe" if os.name == "nt" else "llvm-readelf")
        reader = str(candidate)
    dynamic = run([reader, "-d", library], capture_output=True).stdout
    if "(RUNPATH)" in dynamic or "(RPATH)" in dynamic:
        patcher = shutil.which("patchelf")
        if not patcher:
            raise RuntimeError("Install patchelf to remove the host compiler's runtime path from Android libraries")
        run([patcher, "--remove-rpath", library])
        dynamic = run([reader, "-d", library], capture_output=True).stdout
    if "(RUNPATH)" in dynamic or "(RPATH)" in dynamic:
        raise RuntimeError("Android library still contains a host runtime search path")
    allowed = {"libc.so", "libdl.so", "libm.so", "liblog.so"}
    import re
    dependencies = set(re.findall(r"\(NEEDED\).*\[(.*?)\]", dynamic))
    if not dependencies <= allowed:
        raise RuntimeError(f"Unpackaged Android dependencies: {dependencies - allowed}")
    data = library.read_bytes()
    if data[:4] != b"\x7fELF" or data[5] != 1:
        raise RuntimeError("Expected a little-endian Android ELF library")
    expected = {"arm64-v8a": (2, 183), "armeabi-v7a": (1, 40), "x86_64": (2, 62), "x86": (1, 3)}
    if (data[4], struct.unpack_from("<H", data, 18)[0]) != expected[abi]:
        raise RuntimeError("Android ELF architecture differs from the selected ABI")
    if data[4] == 2:
        phoff, phentsize, phnum = struct.unpack_from("<Q", data, 32)[0], *struct.unpack_from("<HH", data, 54)
        layout = "<IIQQQQQQ"
    else:
        phoff, phentsize, phnum = struct.unpack_from("<I", data, 28)[0], *struct.unpack_from("<HH", data, 42)
        layout = "<IIIIIIII"
    loads = [struct.unpack_from(layout, data, phoff + i * phentsize) for i in range(phnum)]
    if any(header[0] == 1 and header[-1] < 16384 for header in loads):
        raise RuntimeError("Android ELF load segments must support 16 KB pages")
    print("Android ELF validated: 16 KB load alignment, no host RPATH, system-only dependencies", flush=True)

def native_features(target, android=False):
    if android:
        return "amtx-native/penumbra-android"
    backend = "penumbra-winusb" if "windows" in target.split('-') else "penumbra-desktop"
    return "amtx-native/" + backend + ",amtx-native/penumbra-android"


def backend_notice(target, android=False):
    if android:
        return "Backend enabled: Android USB Host callbacks only; libusb, nusb and serial are disabled."
    if "windows" in target.split('-'):
        return "Backend enabled: nusb native WinUSB with native Windows COM fallback; libusb is disabled."
    return "Backend enabled: libusb only; nusb and serial are disabled."


def penumbra_revision():
    revision_file = ROOT / "third_party/native/penumbra/UPSTREAM_REVISION"
    try:
        revision = revision_file.read_text(encoding="utf-8").strip()
    except FileNotFoundError as error:
        raise RuntimeError(
            f"Vendored Penumbra revision metadata is missing: {revision_file}"
        ) from error
    if len(revision) != 40 or any(c not in "0123456789abcdef" for c in revision):
        raise RuntimeError(f"Invalid vendored Penumbra upstream revision: {revision_file}")
    return revision

def rust_notices(target, penumbra=False, android=False):
    command = ["cargo", "metadata", "--locked", "--format-version", "1", "--filter-platform", target, "--manifest-path", ROOT / "rust/Cargo.toml"]
    if penumbra:
        command += ["--features", native_features(target, android)]
    metadata = json.loads(run(command, capture_output=True).stdout)
    if penumbra:
        # Backend choices are separate from Antumbra's shared DA workflows.
        # Fail packaging if a future feature edit silently removes that code.
        penumbra_ids = {package["id"] for package in metadata["packages"] if package["name"] == "penumbra-mtk"}
        enabled = {feature for node in metadata["resolve"]["nodes"] if node["id"] in penumbra_ids for feature in node["features"]}
        if not {"localslakeyring", "exploits"} <= enabled:
            raise RuntimeError("Penumbra signing/DA compatibility features are missing")
    active = {node["id"] for node in metadata["resolve"]["nodes"]}
    output = ["Amt-X Rust dependency notices", "Generated from the locked Cargo dependency graph for " + target,
              "Includes build dependencies conservatively. These notices do not cover Kotlin, Android or desktop runtime dependencies."]
    for package in sorted(metadata["packages"], key=lambda p: (p["name"], p["version"])):
        if package["id"] not in active or package["source"] is None:
            continue
        root = Path(package["manifest_path"]).parent
        prefixes = ("LICENSE", "COPYING", "COPYRIGHT", "NOTICE", "UNICODE")
        licenses = sorted(path for path in root.iterdir() if path.is_file() and path.name.upper().startswith(prefixes))
        if not licenses:
            supplement = ROOT / "third_party/native" / (package["name"] + "-" + package["version"])
            if supplement.is_dir():
                licenses = sorted(path for path in supplement.iterdir() if path.is_file() and path.name.upper().startswith(prefixes))
        if not licenses:
            raise RuntimeError("Dependency license text missing for " + package["name"])
        output += ["", "=" * 72, package["name"] + " " + package["version"], "License: " + str(package["license"]), "Source: " + str(package["source"])]
        for license_file in licenses:
            output += ["", license_file.name, license_file.read_text(encoding="utf-8")]
    if penumbra:
        # A source distribution can vendor Penumbra without its nested Git database.
        # Never report the enclosing application's HEAD as the upstream revision.
        revision = penumbra_revision()
        output += ["", "=" * 72, "penumbra-mtk 2.0.0", "License: AGPL-3.0-or-later", "Source: https://github.com/shomykohai/penumbra", "Vendored source revision: " + revision, backend_notice(target, android), "Compatibility: upstream localslakeyring and exploits enabled, including automatic DA patches/extensions and no-signer fallback; device support is limited and no remote signer is configured.", "Android callback JNI is also compiled on the host for scripted transport verification.", "Local modifications: external-transport feature and conditional built-in port exports permit a caller-supplied MtkPort without a native USB backend; localslakeyring explicitly enables its sha2 dependency; DA completion, status and nonzero packet-length checks are hardened with scripted protocol regressions. See docs/PENUMBRA_PATCHES.md.", "Source license:", (ROOT / "vendor/penumbra/LICENSE").read_text(encoding="utf-8")]
    return '\n'.join(output) + '\n'

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--platform", choices=("host", "android"), required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--abis", default="arm64-v8a")
    args = parser.parse_args()
    args.output = args.output.resolve()
    allowed_outputs = [ROOT / "composeApp/build/generated/rustDesktop", ROOT / "composeApp/build/generated/rustAndroid"]
    if args.output not in allowed_outputs:
        raise RuntimeError("Native output must be the app's generated rustDesktop or rustAndroid directory")
    host = next(line.split(": ", 1)[1] for line in run(["rustc", "-vV"], capture_output=True).stdout.splitlines() if line.startswith("host: "))
    if args.platform == "host":
        targets = [(None, host, None)]
    else:
        abis = args.abis.split(',')
        if len(set(abis)) != len(abis) or any(abi not in TARGETS for abi in abis):
            raise RuntimeError("Unsupported or duplicate Android ABI")
        targets = [(abi, *TARGETS[abi]) for abi in abis]
    staged = []
    notices = {}
    for abi, target, clang_target in targets:
        build_dir = ROOT / "build/native-compile" / args.platform / target
        build_dir.mkdir(parents=True, exist_ok=True)
        env = os.environ.copy()
        # Keep Android and host artifacts isolated, including Cargo's unstable build-dir override.
        env.pop("CARGO_BUILD_BUILD_DIR", None)
        env.pop("CARGO_TARGET_DIR", None)
        flags = env.pop("CARGO_ENCODED_RUSTFLAGS", "").split('\x1f')
        flags = [flag for flag in flags if flag] or shlex.split(env.pop("RUSTFLAGS", ""))
        env.pop("RUSTFLAGS", None)
        toolchain = None
        if abi:
            toolchain = android_linker(target, clang_target, host, build_dir, env)
            flags += ["-C", "link-arg=-Wl,-z,max-page-size=16384", "-C", "link-arg=-Wl,-z,common-page-size=16384", "-C", "link-arg=-Wl,--no-undefined"]
        env["CARGO_ENCODED_RUSTFLAGS"] = '\x1f'.join(flags)
        command = ["cargo", "build", "--locked", "--manifest-path", ROOT / "rust/Cargo.toml", "-p", "amtx-native", "--release", "--target", target, "--target-dir", build_dir]
        command += ["--features", native_features(target, bool(abi))]
        # Keep Cargo's machine-readable artifact records while emitting diagnostics
        # to stderr even when check=True raises before stdout can be inspected.
        command += ["--message-format=json-render-diagnostics"]
        output = run(command, env=env, capture_output=True)
        if output.stderr:
            print(output.stderr, file=sys.stderr, end="")
        artifacts = []
        for line in output.stdout.splitlines():
            try:
                message = json.loads(line)
            except json.JSONDecodeError:
                continue
            if message.get("reason") == "compiler-artifact" and message.get("target", {}).get("name") == "amtx_native":
                artifacts += [Path(p) for p in message["filenames"] if Path(p).suffix in (".so", ".dll", ".dylib")]
        if len(artifacts) != 1 or not artifacts[0].is_file():
            raise RuntimeError("Cargo did not report exactly one native shared library")
        # Validate a temporary copy; never modify Cargo's cached artifacts.
        temp = build_dir / ("staged-" + artifacts[0].name)
        shutil.copy2(artifacts[0], temp)
        if abi:
            inspect_android(temp, toolchain, abi)
        notices[target] = rust_notices(target, True, bool(abi))
        staged.append((abi or "native", artifacts[0].name, temp))
    args.output.mkdir(parents=True, exist_ok=True)
    # Replace generated contents only after every requested ABI has built and passed inspection.
    for child in args.output.iterdir():
        if child.is_dir(): shutil.rmtree(child)
        else: child.unlink()
    for folder, name, source in staged:
        destination = args.output / folder / name
        destination.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(source, destination)
        print(f"Staged {destination}", flush=True)
    notice_path = args.output / ("notices/THIRD_PARTY_RUST.txt" if args.platform == "android" else "THIRD_PARTY_RUST.txt")
    notice_path.parent.mkdir(parents=True, exist_ok=True)
    notice_path.write_text('\n'.join(notices.values()), encoding="utf-8")

if __name__ == "__main__":
    try:
        main()
    except subprocess.CalledProcessError as error:
        if error.stdout: print(error.stdout, file=sys.stderr)
        if error.stderr: print(error.stderr, file=sys.stderr)
        sys.exit(error.returncode)
    except (OSError, RuntimeError) as error:
        sys.exit(str(error))

