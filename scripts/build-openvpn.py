#!/usr/bin/env python3
"""Fetch pinned OpenVPN sources and build this app's JNI core for Android ARM ABIs.

The source archives are checked against third_party/openvpn3/source-lock.json. Build output is
written to app/src/main/jniLibs so ordinary Gradle packaging includes the generated libraries.
Use --prepare-only to verify/download the source closure without compiling or creating an APK.
"""
from __future__ import annotations

import argparse
import hashlib
import os
from pathlib import Path, PurePosixPath
import shutil
import subprocess
import sys
import tempfile
import urllib.request
import zipfile

ROOT = Path(__file__).resolve().parents[1]
DEPS = ROOT / "third_party/openvpn3"
LOCK = DEPS / "source-lock.json"
SOURCE_TARGETS = {
    "OpenVPN 3": "openvpn3-{coreCommit}",
    "Mbed TLS 3.6.7": "mbedtls-mbedtls-3.6.7",
    "Mbed TLS framework": "mbedtls-mbedtls-3.6.7/framework",
    "Asio 1.30.2": "asio-asio-1-30-2",
    "LZ4 1.10.0": "lz4-1.10.0",
    "fmt 11.1.4": "fmt-11.1.4",
}
ABIS = {"arm64-v8a": (2, 183), "armeabi-v7a": (1, 40)}
JNI_NEEDLES = tuple(
    f"Java_com_mlmvpn_scanner_openvpn_OpenVpnNative_{name}".encode("ascii")
    for name in ("apiVersion", "evaluate", "create", "run", "stop", "release")
)


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest()


def sha256_bytes(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def safe_extract(archive: zipfile.ZipFile, destination: Path) -> Path:
    roots: set[str] = set()
    for info in archive.infolist():
        member = PurePosixPath(info.filename)
        if member.is_absolute() or ".." in member.parts:
            raise ValueError(f"unsafe path in source archive: {info.filename}")
        if member.parts:
            roots.add(member.parts[0])
    if len(roots) != 1:
        raise ValueError(f"expected one top-level folder in source archive, found {sorted(roots)}")
    archive.extractall(destination)
    return destination / roots.pop()


def fetch_source(source: dict, target: Path, marker: Path) -> None:
    expected = source["sha256"].lower()
    if marker.is_file() and marker.read_text().strip() == expected and target.is_dir():
        print(f"Pinned source already prepared: {target.relative_to(ROOT)}")
        return
    empty_placeholder = target.is_dir() and not any(target.iterdir())
    if target.exists() and not empty_placeholder:
        raise RuntimeError(
            f"Refusing to replace existing source tree without its verified cache marker: {target}. "
            "Preserve it and choose a fresh checkout/cache before retrying."
        )
    url = source["url"]
    if not url.startswith("https://codeload.github.com/"):
        raise ValueError(f"source URL is outside the pinned GitHub archive host: {url}")

    cache = DEPS / ".cache"
    cache.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="openvpn-source-", dir=cache) as tmp_name:
        tmp = Path(tmp_name)
        archive_path = tmp / "source.zip"
        request = urllib.request.Request(url, headers={"User-Agent": "EternalVPN-source-builder/1"})
        with urllib.request.urlopen(request, timeout=90) as response, archive_path.open("wb") as out:
            shutil.copyfileobj(response, out)
        actual = sha256_file(archive_path)
        if actual != expected:
            raise ValueError(f"SHA-256 mismatch for {source['name']}: expected {expected}, got {actual}")
        unpacked = tmp / "unpacked"
        unpacked.mkdir()
        with zipfile.ZipFile(archive_path) as archive:
            root = safe_extract(archive, unpacked)
        if not root.is_dir():
            raise ValueError(f"source archive has no directory root: {source['name']}")
        target.parent.mkdir(parents=True, exist_ok=True)
        # Stage on the same filesystem then rename, so interrupted extraction never looks complete.
        staged = target.parent / f".{target.name}.staging-{os.getpid()}"
        if staged.exists():
            raise RuntimeError(f"staging path already exists; refusing to overwrite: {staged}")
        shutil.copytree(root, staged)
        if empty_placeholder:
            target.rmdir()
        os.replace(staged, target)
        marker.parent.mkdir(parents=True, exist_ok=True)
        marker.write_text(expected + "\n")
        print(f"Fetched and verified {source['name']} ({actual})")


def prepare_sources(lock: dict) -> Path:
    core_commit = lock["coreCommit"]
    if len(core_commit) != 40 or any(c not in "0123456789abcdef" for c in core_commit):
        raise ValueError("source-lock coreCommit must be a full lowercase Git SHA")
    cache = DEPS / ".cache"
    cache.mkdir(parents=True, exist_ok=True)
    sources = {source["name"]: source for source in lock["sources"]}
    if set(sources) != set(SOURCE_TARGETS):
        raise ValueError("source-lock source names differ from the builder's pinned dependency set")
    for name, relative in SOURCE_TARGETS.items():
        relative = relative.format(coreCommit=core_commit)
        target = DEPS / relative
        marker = cache / (relative.replace("/", "__") + ".sha256")
        fetch_source(sources[name], target, marker)
    core = DEPS / SOURCE_TARGETS["OpenVPN 3"].format(coreCommit=core_commit)
    mbedtls = DEPS / SOURCE_TARGETS["Mbed TLS 3.6.7"]
    required = (
        core / "client/ovpncli.cpp",
        mbedtls / "CMakeLists.txt",
        mbedtls / "framework/CMakeLists.txt",
        DEPS / SOURCE_TARGETS["Asio 1.30.2"] / "asio/include/asio.hpp",
        DEPS / SOURCE_TARGETS["LZ4 1.10.0"] / "lib/lz4.c",
        DEPS / SOURCE_TARGETS["fmt 11.1.4"] / "CMakeLists.txt",
    )
    missing = [path for path in required if not path.is_file()]
    if missing:
        raise RuntimeError("pinned source closure is incomplete:\n" + "\n".join(map(str, missing)))
    return core


def validate_library(path: Path, abi: str) -> None:
    expected_class, expected_machine = ABIS[abi]
    with path.open("rb") as stream:
        head = stream.read(64)
    if len(head) < 64 or head[:4] != b"\x7fELF" or head[5] != 1:
        raise ValueError(f"{path}: not a complete little-endian ELF")
    elf_class = head[4]
    machine = int.from_bytes(head[18:20], "little")
    if (elf_class, machine) != (expected_class, expected_machine):
        raise ValueError(f"{path}: expected ABI {abi}, found ELF class {elf_class}, machine {machine}")
    data = path.read_bytes()
    missing = [needle.decode() for needle in JNI_NEEDLES if needle not in data]
    if missing:
        raise ValueError(f"{path}: JNI API markers are missing: {', '.join(missing)}")
    if path.stat().st_size < 100_000:
        raise ValueError(f"{path}: unexpectedly small OpenVPN core ({path.stat().st_size} bytes)")


def build_abi(abi: str, core: Path, ndk: Path, build_root: Path, output: Path) -> None:
    toolchain = ndk / "build/cmake/android.toolchain.cmake"
    if not toolchain.is_file():
        raise FileNotFoundError(f"Android NDK CMake toolchain not found: {toolchain}")
    build_dir = build_root / abi
    source_dir = ROOT / "app/src/main/cpp/openvpn"
    cmake_args = [
        "cmake", "-S", str(source_dir), "-B", str(build_dir),
        "-DCMAKE_BUILD_TYPE=Release",
        f"-DCMAKE_TOOLCHAIN_FILE={toolchain}",
        f"-DANDROID_NDK={ndk}",
        f"-DANDROID_ABI={abi}",
        "-DANDROID_PLATFORM=android-24",
        "-DANDROID_STL=c++_static",
        f"-DOPENVPN_CORE_DIR={core}",
        "-DMLM_PROFILE_CHECK=OFF",
    ]
    subprocess.run(cmake_args, cwd=ROOT, check=True)
    subprocess.run(["cmake", "--build", str(build_dir), "--config", "Release", "--parallel", "2"], cwd=ROOT, check=True)
    built = build_dir / "libmlmopenvpn.so"
    if not built.is_file():
        # CMake generators may place shared-library outputs under a configuration folder.
        candidates = list(build_dir.rglob("libmlmopenvpn.so"))
        if len(candidates) != 1:
            raise FileNotFoundError(f"expected one built libmlmopenvpn.so under {build_dir}")
        built = candidates[0]
    validate_library(built, abi)
    target = output / abi / "libmlmopenvpn.so"
    target.parent.mkdir(parents=True, exist_ok=True)
    temp = target.with_name(f".{target.name}.tmp-{os.getpid()}")
    shutil.copy2(built, temp)
    os.replace(temp, target)
    print(f"Built {target.relative_to(ROOT)} ({target.stat().st_size} bytes)")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--prepare-only", action="store_true", help="fetch and verify sources, but do not compile")
    parser.add_argument("--ndk", type=Path, help="Android NDK root (defaults to ANDROID_NDK_HOME/ANDROID_NDK_ROOT)")
    parser.add_argument("--build-root", type=Path, default=ROOT / "app/build/openvpn-native")
    parser.add_argument("--output", type=Path, default=ROOT / "app/src/main/jniLibs")
    args = parser.parse_args()

    import json
    lock = json.loads(LOCK.read_text(encoding="utf-8"))
    core = prepare_sources(lock)
    if args.prepare_only:
        print("OpenVPN pinned source closure is ready; no native compilation was run.")
        return 0

    ndk_value = args.ndk or os.environ.get("ANDROID_NDK_HOME") or os.environ.get("ANDROID_NDK_ROOT")
    if not ndk_value:
        raise RuntimeError("set ANDROID_NDK_HOME or pass --ndk")
    ndk = Path(ndk_value)
    ndk = ndk.resolve()
    for abi in ABIS:
        build_abi(abi, core, ndk, args.build_root.resolve(), args.output.resolve())
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except (OSError, ValueError, RuntimeError, zipfile.BadZipFile, subprocess.CalledProcessError) as error:
        print(f"OpenVPN build failed: {error}", file=sys.stderr)
        raise SystemExit(1)
