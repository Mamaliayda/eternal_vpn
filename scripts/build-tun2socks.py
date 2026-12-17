#!/usr/bin/env python3
"""Build the app's Psiphon-compatible badvpn/lwIP tun2socks JNI library for Android ARM.

The C sources are vendored under app/src/main/cpp/badvpn. Build output is generated in
app/src/main/jniLibs so Gradle packages it into the APK; no prebuilt binary is checked in.
"""
from __future__ import annotations

import argparse
import os
from pathlib import Path
import shutil
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "app/src/main/cpp/badvpn"
LICENSE = SOURCE / "COPYING"
ABIS = {"arm64-v8a": (2, 183), "armeabi-v7a": (1, 40)}
JNI_MARKERS = (
    b"ca/psiphon/Tun2SocksJniLoader",
    b"runTun2Socks",
    b"terminateTun2Socks",
    b"initTun2socksLogger",
)


def validate_library(path: Path, abi: str) -> None:
    if abi not in ABIS:
        raise ValueError(f"unsupported Android ABI: {abi}")
    with path.open("rb") as stream:
        header = stream.read(64)
    if len(header) < 64 or header[:4] != b"\x7fELF" or header[5] != 1:
        raise ValueError(f"{path}: not a complete little-endian ELF shared library")
    expected_class, expected_machine = ABIS[abi]
    elf_class = header[4]
    machine = int.from_bytes(header[18:20], "little")
    if (elf_class, machine) != (expected_class, expected_machine):
        raise ValueError(
            f"{path}: expected {abi} (ELF class {expected_class}, machine {expected_machine}), "
            f"found class {elf_class}, machine {machine}"
        )
    if int.from_bytes(header[16:18], "little") != 3:
        raise ValueError(f"{path}: expected an ET_DYN shared library")
    data = path.read_bytes()
    missing = [marker.decode("ascii") for marker in JNI_MARKERS if marker not in data]
    if missing:
        raise ValueError(f"{path}: JNI registration markers missing: {', '.join(missing)}")
    if path.stat().st_size < 100_000:
        raise ValueError(f"{path}: implausibly small tun2socks library ({path.stat().st_size} bytes)")


def build_abi(abi: str, ndk: Path, build_root: Path, output_root: Path) -> Path:
    build_dir = build_root / abi
    toolchain = ndk / "build/cmake/android.toolchain.cmake"
    if not toolchain.is_file():
        raise FileNotFoundError(f"Android NDK CMake toolchain not found: {toolchain}")
    if not (SOURCE / "CMakeLists.txt").is_file() or not LICENSE.is_file():
        raise FileNotFoundError("vendored badvpn CMake source or license is missing")

    command = [
        "cmake", "-S", str(SOURCE), "-B", str(build_dir),
        "-DCMAKE_BUILD_TYPE=Release",
        f"-DCMAKE_TOOLCHAIN_FILE={toolchain}",
        f"-DANDROID_NDK={ndk}",
        f"-DANDROID_ABI={abi}",
        "-DANDROID_PLATFORM=android-24",
        "-DANDROID_STL=c++_static",
    ]
    subprocess.run(command, cwd=ROOT, check=True)
    subprocess.run(
        ["cmake", "--build", str(build_dir), "--config", "Release", "--parallel", "2"],
        cwd=ROOT,
        check=True,
    )
    candidates = list(build_dir.rglob("libtun2socks.so"))
    if len(candidates) != 1:
        raise FileNotFoundError(f"expected exactly one libtun2socks.so under {build_dir}; found {len(candidates)}")
    built = candidates[0]
    validate_library(built, abi)

    target = output_root / abi / "libtun2socks.so"
    target.parent.mkdir(parents=True, exist_ok=True)
    staged = target.with_name(f".{target.name}.tmp-{os.getpid()}")
    shutil.copy2(built, staged)
    os.replace(staged, target)
    print(f"Built {target.relative_to(ROOT)} ({target.stat().st_size} bytes)")
    return target


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--ndk", type=Path, help="Android NDK root (defaults to ANDROID_NDK_HOME/ANDROID_NDK_ROOT)")
    parser.add_argument("--build-root", type=Path, default=ROOT / "app/build/tun2socks-native")
    parser.add_argument("--output", type=Path, default=ROOT / "app/src/main/jniLibs")
    parser.add_argument(
        "--licenses-output", type=Path,
        default=ROOT / "app/build/generated/tun2socks-license-assets/licenses/tun2socks",
    )
    args = parser.parse_args()

    ndk_value = args.ndk or os.environ.get("ANDROID_NDK_HOME") or os.environ.get("ANDROID_NDK_ROOT")
    if not ndk_value:
        raise RuntimeError("set ANDROID_NDK_HOME or pass --ndk")
    ndk = Path(ndk_value).resolve()
    output = args.output.resolve()
    for abi in ABIS:
        build_abi(abi, ndk, args.build_root.resolve(), output)

    args.licenses_output.mkdir(parents=True, exist_ok=True)
    shutil.copy2(LICENSE, args.licenses_output / "COPYING")
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except (OSError, ValueError, RuntimeError, subprocess.CalledProcessError) as error:
        print(f"tun2socks build failed: {error}", file=sys.stderr)
        raise SystemExit(1)
