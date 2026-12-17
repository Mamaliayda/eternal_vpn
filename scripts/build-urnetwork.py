#!/usr/bin/env python3
"""Build the pinned URnetwork Android CLI for arm64; no APK is produced by this script."""
from __future__ import annotations

import argparse
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parents[1]
CORE = ROOT / "third_party/urnetwork-core"
SOURCE_LOCK = CORE / "source-lock.json"
OUTPUT = ROOT / "app/src/main/jniLibs/arm64-v8a/liburnetwork.so"
# flag.String stores the bare option names; Go's flag package adds the leading
# dash at runtime, so the linker image contains `tun-sock` and `socks`, not `-...`.
CLI_MARKERS = (b"[ur] ", b"tun-sock", b"socks", b"control", b"listening")


def go_directive(path: Path) -> tuple[int, int, int]:
    match = re.search(r"(?m)^go\s+(\d+)\.(\d+)(?:\.(\d+))?\s*$", path.read_text())
    if not match:
        raise ValueError(f"missing Go version directive in {path}")
    return tuple(int(value or 0) for value in match.groups())


def go_version() -> tuple[int, int, int]:
    result = subprocess.run(["go", "env", "GOVERSION"], check=True, text=True, capture_output=True)
    match = re.fullmatch(r"go(\d+)\.(\d+)(?:\.(\d+))?", result.stdout.strip())
    if not match:
        raise ValueError(f"cannot parse `go env GOVERSION`: {result.stdout.strip()!r}")
    return tuple(int(value or 0) for value in match.groups())


def validate_sources(lock: dict) -> None:
    seen = set()
    for source in lock.get("sources", []):
        name = source.get("name", "")
        commit = source.get("commit", "")
        relative = source.get("path", "")
        if not name or name in seen or len(commit) != 40 or any(c not in "0123456789abcdef" for c in commit):
            raise ValueError(f"invalid or duplicate source pin: {source}")
        seen.add(name)
        path = (CORE / relative).resolve()
        if not path.is_dir():
            raise FileNotFoundError(f"pinned URnetwork source checkout missing: {path}")
        actual = subprocess.run(["git", "-C", str(path), "rev-parse", "HEAD"], check=True, text=True, capture_output=True).stdout.strip()
        if actual != commit:
            raise ValueError(f"{name} checkout is {actual}, expected pinned commit {commit}")
    expected = {"sdk", "connect", "glog", "goidenticons", "gvisor"}
    if seen != expected:
        raise ValueError(f"source-lock entries differ from required replacements: {sorted(seen)}")


def validate_binary(path: Path) -> None:
    if not path.is_file() or path.stat().st_size < 10_000_000:
        size = path.stat().st_size if path.exists() else 0
        raise ValueError(f"URnetwork binary missing or implausibly small ({size} bytes)")
    with path.open("rb") as stream:
        header = stream.read(64)
    if len(header) < 64 or header[:4] != b"\x7fELF" or header[4] != 2 or header[5] != 1:
        raise ValueError("URnetwork output is not a 64-bit little-endian ELF")
    machine = int.from_bytes(header[18:20], "little")
    if machine != 183:
        raise ValueError(f"URnetwork output is not Android arm64 (ELF machine {machine})")
    data = path.read_bytes()
    missing = [marker.decode("ascii") for marker in CLI_MARKERS if marker not in data]
    if missing:
        raise ValueError("URnetwork CLI contract markers missing: " + ", ".join(missing))


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, default=OUTPUT, help="generated output path (default: app jniLibs arm64)")
    parser.add_argument("--check-only", action="store_true", help="validate Go version and pinned sibling sources without compiling")
    args = parser.parse_args()

    lock = json.loads(SOURCE_LOCK.read_text(encoding="utf-8"))
    validate_sources(lock)
    if not (CORE / "go.sum").is_file():
        raise FileNotFoundError(f"missing module checksums: {CORE / 'go.sum'}")
    required_go = go_directive(CORE / "go.mod")
    lock_go = tuple(int(part) for part in lock["goVersion"].split("."))
    if required_go != lock_go:
        raise ValueError(f"source-lock Go version {lock_go} does not match go.mod {required_go}")
    actual_go = go_version()
    if actual_go < required_go:
        raise RuntimeError(f"Go {required_go[0]}.{required_go[1]}.{required_go[2]}+ required; found {actual_go}")
    if args.check_only:
        print(f"URnetwork source closure present; Go {actual_go[0]}.{actual_go[1]}.{actual_go[2]} satisfies module requirement.")
        return 0

    target = args.output.resolve()
    target.parent.mkdir(parents=True, exist_ok=True)
    fd, tmp_name = tempfile.mkstemp(prefix=".liburnetwork.", dir=target.parent)
    os.close(fd)
    temp = Path(tmp_name)
    try:
        env = os.environ.copy()
        env.update({"CGO_ENABLED": "0", "GOOS": "android", "GOARCH": "arm64", "GOTOOLCHAIN": "local"})
        command = [
            "go", "build", "-mod=readonly", "-trimpath", "-buildvcs=false",
            "-ldflags", "-s -w -checklinkname=0 -buildid=", "-o", str(temp), ".",
        ]
        result = subprocess.run(command, cwd=CORE, env=env, capture_output=True, text=True)
        if result.returncode != 0:
            lines = [
                line[:180] for line in (result.stdout + "\n" + result.stderr).splitlines()
                if not line.startswith("go: downloading ")
            ][-6:]
            message = json.dumps({"go": go_version(), "output": lines}, separators=(",", ":"))
            message = message.replace("%", "%25").replace("\r", "%0D").replace("::", "%3A%3A")
            print(f"::error title=URnetwork Go build diagnostics::{message}", file=sys.stderr)
            raise RuntimeError(f"Go build failed (exit {result.returncode}): {message}")
        validate_binary(temp)
        os.chmod(temp, 0o755)
        os.replace(temp, target)
    finally:
        temp.unlink(missing_ok=True)
    print(f"Built {target.relative_to(ROOT) if target.is_relative_to(ROOT) else target} ({target.stat().st_size} bytes)")
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except (OSError, ValueError, RuntimeError, subprocess.CalledProcessError) as error:
        message = str(error).replace("%", "%25").replace("\r", "%0D").replace("::", "%3A%3A")
        print(f"::error title=URnetwork build failure::{message}", file=sys.stderr)
        print(f"URnetwork build failed: {error}", file=sys.stderr)
        raise SystemExit(1)
