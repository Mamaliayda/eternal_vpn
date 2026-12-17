#!/usr/bin/env python3
"""Install Windscribe's pinned Android WStunnel JNI library from its official APK.

The upstream artifact is an APK rather than a standalone library. Verify the whole APK and
both extracted ELF files before writing anything; never treat a same-named library as enough.
"""
from __future__ import annotations

import argparse
import hashlib
import os
from pathlib import Path
import tempfile
import zipfile

APK_SHA256 = "2f763a5f9af3cbdcd551a72bf34d373ce7f71a99a796856b863f95ad39ed76cc"
LIBRARIES = {
    "arm64-v8a": {
        "sha256": "2f483432104d15cde09069e93785ca0d786bd2edf651ca083c867264aa750934",
        "elf_class": 2,
        "machine": 183,
    },
    "armeabi-v7a": {
        "sha256": "b01edfbac43ae568b7c3bc806bc01d1f55e5ad0ab6bf4fe804645b2207686b6f",
        "elf_class": 1,
        "machine": 40,
    },
}
JNI_SYMBOLS = tuple(
    f"Java_com_windscribe_vpn_backend_openvpn_WSTunnelLib_{method}".encode("ascii")
    for method in ("initialise", "startProxy", "socketFd", "stop")
)


def digest(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def validate_elf(data: bytes, abi: str, expected: dict[str, int | str]) -> None:
    if len(data) < 20 or data[:4] != b"\x7fELF":
        raise ValueError(f"{abi}: extracted file is not a complete ELF")
    elf_class = data[4]
    byte_order = data[5]
    if byte_order != 1:
        raise ValueError(f"{abi}: expected little-endian Android ELF")
    machine = int.from_bytes(data[18:20], "little")
    if elf_class != expected["elf_class"] or machine != expected["machine"]:
        raise ValueError(f"{abi}: wrong ELF class or machine ({elf_class}, {machine})")
    missing = [symbol.decode("ascii") for symbol in JNI_SYMBOLS if symbol not in data]
    if missing:
        raise ValueError(f"{abi}: WSTunnelLib JNI contract is missing: {', '.join(missing)}")
    if digest(data) != expected["sha256"]:
        raise ValueError(f"{abi}: extracted library SHA-256 does not match the pinned release")


def install(apk: Path, output: Path) -> None:
    apk_digest = hashlib.sha256()
    with apk.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            apk_digest.update(block)
    if apk_digest.hexdigest() != APK_SHA256:
        raise ValueError("Windscribe APK SHA-256 does not match the pinned v4.3 release")

    with zipfile.ZipFile(apk) as archive:
        extracted: dict[str, bytes] = {}
        for abi in LIBRARIES:
            member = f"lib/{abi}/libwg-go.so"
            matches = [entry for entry in archive.infolist() if entry.filename == member]
            if len(matches) != 1:
                raise ValueError(f"expected exactly one {member} in the official APK")
            data = archive.read(matches[0])
            validate_elf(data, abi, LIBRARIES[abi])
            extracted[abi] = data

    # Stage and atomically replace only after both ABIs have passed every check.
    staged: list[tuple[Path, Path]] = []
    try:
        for abi, data in extracted.items():
            target_dir = output / abi
            target_dir.mkdir(parents=True, exist_ok=True)
            fd, tmp_name = tempfile.mkstemp(prefix=".libwsproxy.", dir=target_dir)
            tmp = Path(tmp_name)
            with os.fdopen(fd, "wb") as stream:
                stream.write(data)
            staged.append((tmp, target_dir / "libwsproxy.so"))
        for tmp, target in staged:
            os.replace(tmp, target)
    finally:
        for tmp, _ in staged:
            tmp.unlink(missing_ok=True)

    for abi in extracted:
        print(f"Installed {output / abi / 'libwsproxy.so'} ({LIBRARIES[abi]['sha256']})")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path, help="official Windscribe Android v4.3 mobile.apk")
    parser.add_argument("--output", type=Path, required=True, help="Android jniLibs directory")
    args = parser.parse_args()
    install(args.apk, args.output)


if __name__ == "__main__":
    main()
