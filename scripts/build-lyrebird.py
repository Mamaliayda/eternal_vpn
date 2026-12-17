#!/usr/bin/env python3
"""Build the pinned Lyrebird managed-PT executable for Android; no APK is produced here."""
from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path, PurePosixPath
import re
import shutil
import subprocess
import sys
import tarfile
import tempfile
import urllib.request

ROOT = Path(__file__).resolve().parents[1]
LOCK_PATH = ROOT / "third_party/lyrebird/source-lock.json"
BUILD_ROOT = ROOT / "app/build/lyrebird"
OUTPUT_ROOT = ROOT / "app/build/generated/lyrebird-jniLibs"
# goptlib assembles its managed-PT completion line at runtime, so validate that
# handshake in the host smoke test rather than searching for one contiguous ELF string.
MARKERS = (
    b"TOR_PT_CLIENT_TRANSPORTS",
    b"obfs2",
    b"obfs3",
    b"scramblesuit",
    b"obfs4",
    b"meek_lite",
    b"snowflake",
    b"webtunnel",
)
ABIS = {
    "arm64-v8a": {
        "goarch": "arm64", "goarm": None, "cc": "aarch64-linux-android24-clang", "elf_class": 2, "machine": 183,
    },
    "armeabi-v7a": {
        "goarch": "arm", "goarm": "7", "cc": "armv7a-linux-androideabi24-clang", "elf_class": 1, "machine": 40,
    },
}
MAX_ARCHIVE_BYTES = 100 * 1024 * 1024


def parse_version(text: str) -> tuple[int, int, int]:
    match = re.fullmatch(r"(?:go)?(\d+)\.(\d+)(?:\.(\d+))?", text.strip())
    if not match:
        raise ValueError(f"invalid Go version: {text!r}")
    return tuple(int(value or 0) for value in match.groups())


def load_lock() -> dict:
    lock = json.loads(LOCK_PATH.read_text(encoding="utf-8"))
    commit = lock.get("commit", "")
    digest = lock.get("archiveSha256", "")
    if len(commit) != 40 or not re.fullmatch(r"[0-9a-f]{40}", commit):
        raise ValueError("Lyrebird source lock has an invalid commit")
    if not re.fullmatch(r"[0-9a-f]{64}", digest):
        raise ValueError("Lyrebird source lock has an invalid archive SHA-256")
    if lock.get("repository") != "gh4rib/lyrebird":
        raise ValueError("unexpected Lyrebird source repository")
    if lock.get("module") != "gitlab.torproject.org/tpo/anti-censorship/pluggable-transports/lyrebird":
        raise ValueError("unexpected Lyrebird Go module path")
    parse_version(lock.get("minimumGoVersion", ""))
    if not re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+\+[0-9a-f]{7}", lock.get("versionString", "")):
        raise ValueError("Lyrebird build version must identify its pinned source")
    return lock


def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def fetch_archive(lock: dict, destination: Path) -> Path:
    url = f"https://codeload.github.com/{lock['repository']}/tar.gz/{lock['commit']}"
    request = urllib.request.Request(url, headers={"User-Agent": "eternal-vpn-source-builder"})
    with urllib.request.urlopen(request, timeout=90) as response, destination.open("wb") as out:
        total = 0
        while True:
            block = response.read(1024 * 1024)
            if not block:
                break
            total += len(block)
            if total > MAX_ARCHIVE_BYTES:
                raise ValueError("Lyrebird source archive exceeds the 100 MiB safety limit")
            out.write(block)
    if sha256(destination) != lock["archiveSha256"]:
        raise ValueError("Lyrebird source archive SHA-256 mismatch")
    return destination


def safe_extract(archive: Path, destination: Path, expected_root: str) -> Path:
    destination.mkdir(parents=True, exist_ok=True)
    root = destination.resolve()
    total = 0
    with tarfile.open(archive, "r:gz") as bundle:
        for member in bundle.getmembers():
            relative = PurePosixPath(member.name)
            if relative.is_absolute() or ".." in relative.parts or not relative.parts:
                raise ValueError(f"unsafe path in Lyrebird source archive: {member.name!r}")
            if relative.parts[0] != expected_root:
                raise ValueError(f"unexpected top-level source path: {member.name!r}")
            target = (root / Path(*relative.parts)).resolve()
            if root not in target.parents and target != root:
                raise ValueError(f"source archive escapes extraction root: {member.name!r}")
            if member.isdir():
                target.mkdir(parents=True, exist_ok=True)
            elif member.isfile():
                total += member.size
                if total > MAX_ARCHIVE_BYTES:
                    raise ValueError("expanded Lyrebird source exceeds the 100 MiB safety limit")
                target.parent.mkdir(parents=True, exist_ok=True)
                source = bundle.extractfile(member)
                if source is None:
                    raise ValueError(f"could not read source archive member {member.name!r}")
                with source, target.open("wb") as out:
                    shutil.copyfileobj(source, out)
            else:
                # Symlinks, hard links, devices and FIFOs are unnecessary for this Go module.
                raise ValueError(f"unsupported archive entry in Lyrebird source: {member.name!r}")
    source_dir = root / expected_root
    if not (source_dir / "go.mod").is_file() or not (source_dir / "go.sum").is_file():
        raise ValueError("Lyrebird source archive is missing go.mod or go.sum")
    return source_dir


def go_version() -> tuple[int, int, int]:
    result = subprocess.run(["go", "env", "GOVERSION"], check=True, text=True, capture_output=True)
    text = result.stdout.strip().removeprefix("go")
    return parse_version(text)


def validate_source(source: Path, lock: dict) -> None:
    module_match = re.search(r"(?m)^module\s+(\S+)\s*$", (source / "go.mod").read_text(encoding="utf-8"))
    if not module_match or module_match.group(1) != lock["module"]:
        raise ValueError("Lyrebird go.mod module path does not match the source lock")
    go_match = re.search(r"(?m)^go\s+(\d+\.\d+(?:\.\d+)?)\s*$", (source / "go.mod").read_text(encoding="utf-8"))
    if not go_match:
        raise ValueError("Lyrebird go.mod has no Go version directive")
    if parse_version(go_match.group(1)) > go_version():
        raise RuntimeError(f"Lyrebird requires Go {go_match.group(1)} or newer")
    entry = (source / "cmd/lyrebird/lyrebird.go").read_text(encoding="utf-8")
    registry = (source / "transports/transports.go").read_text(encoding="utf-8")
    if "lyrebirdVersion" not in entry or "ClientSetup" not in entry or "CmethodsDone" not in entry:
        raise ValueError("Lyrebird command source is missing its version or managed-PT setup")
    for transport in ("obfs2", "obfs3", "obfs4", "scramblesuit", "meeklite", "snowflake", "webtunnel"):
        if f"transports/{transport}" not in registry:
            raise ValueError(f"Lyrebird source registry is missing {transport}")
    if not (source / "LICENSE").is_file() or not (source / "LICENSE-GPL3.txt").is_file():
        raise ValueError("Lyrebird source archive is missing its license texts")


def validate_binary(path: Path, abi: str) -> None:
    spec = ABIS[abi]
    data = path.read_bytes()
    if len(data) < 1_000_000 or data[:4] != b"\x7fELF":
        raise ValueError(f"{abi} Lyrebird output is not a plausible ELF executable")
    if data[4] != spec["elf_class"] or data[5] != 1:
        raise ValueError(f"{abi} Lyrebird output has wrong ELF class or byte order")
    elf_type = int.from_bytes(data[16:18], "little")
    machine = int.from_bytes(data[18:20], "little")
    if elf_type != 3:
        raise ValueError(f"{abi} output is not a PIE/dynamic ELF (e_type={elf_type})")
    if machine != spec["machine"]:
        raise ValueError(f"{abi} output has wrong ELF machine {machine}")
    missing = [marker.decode("ascii") for marker in MARKERS if marker not in data]
    if missing:
        raise ValueError(f"{abi} output is missing PT contract markers: {', '.join(missing)}")


def build_flags(lock: dict, output: Path) -> list[str]:
    return [
        "go", "build", "-p=1", "-mod=readonly", "-buildmode=pie", "-trimpath", "-buildvcs=false",
        "-ldflags", f"-s -w -checklinkname=0 -X main.lyrebirdVersion={lock['versionString']}",
        "-o", str(output), "./cmd/lyrebird",
    ]


def validate_managed_pt_output(output: str, transport: str) -> None:
    lines = [line.strip() for line in output.splitlines()]
    if not any(line == "VERSION 1" for line in lines):
        raise ValueError("Lyrebird smoke test did not announce managed-PT VERSION 1")
    if not any(re.fullmatch(rf"CMETHOD {re.escape(transport)} socks5 127\.0\.0\.1:[0-9]+", line) for line in lines):
        raise ValueError(f"Lyrebird smoke test did not announce a loopback SOCKS listener for {transport}")
    if "CMETHODS DONE" not in lines:
        raise ValueError("Lyrebird smoke test did not terminate its managed-PT method list")


def host_smoke_test(source: Path, lock: dict) -> None:
    """Build and run the actual host executable through Tor's managed-PT handshake."""
    goos = subprocess.run(["go", "env", "GOOS"], check=True, capture_output=True, text=True).stdout.strip()
    goarch = subprocess.run(["go", "env", "GOARCH"], check=True, capture_output=True, text=True).stdout.strip()
    with tempfile.TemporaryDirectory(prefix="lyrebird-host-smoke-") as tmp:
        root = Path(tmp)
        executable = root / ("lyrebird.exe" if goos == "windows" else "lyrebird")
        env = os.environ.copy()
        env.update({"CGO_ENABLED": "0", "GOOS": goos, "GOARCH": goarch, "GOTOOLCHAIN": "local"})
        subprocess.run(build_flags(lock, executable), cwd=source, env=env, check=True)
        version = subprocess.run([str(executable), "-version"], check=True, capture_output=True, text=True, timeout=15)
        if lock["versionString"] not in version.stdout:
            raise ValueError("host Lyrebird --version does not match the pinned source version")
        state = root / "pt-state"
        state.mkdir()
        env.update({
            "TOR_PT_MANAGED_TRANSPORT_VER": "1",
            "TOR_PT_CLIENT_TRANSPORTS": "obfs4",
            "TOR_PT_STATE_LOCATION": str(state),
            "TOR_PT_EXIT_ON_STDIN_CLOSE": "1",
        })
        result = subprocess.run([str(executable)], cwd=source, env=env, input="", capture_output=True, text=True, timeout=30)
        if result.returncode != 0:
            raise RuntimeError(f"host Lyrebird managed-PT smoke test exited {result.returncode}: {result.stdout[-2000:]} {result.stderr[-2000:]}")
        validate_managed_pt_output(result.stdout, "obfs4")


def build(source: Path, lock: dict, output_root: Path) -> None:
    output_root = output_root.resolve()
    output_root.mkdir(parents=True, exist_ok=True)
    for abi, spec in ABIS.items():
        target_dir = output_root / abi
        target_dir.mkdir(parents=True, exist_ok=True)
        fd, tmp_name = tempfile.mkstemp(prefix=".libobfs4proxy.", dir=target_dir)
        os.close(fd)
        temp = Path(tmp_name)
        try:
            env = os.environ.copy()
            ndk = Path(env.get("ANDROID_NDK_HOME", ""))
            toolchain = ndk / "toolchains/llvm/prebuilt/linux-x86_64/bin"
            cc = toolchain / spec["cc"]
            if not cc.is_file():
                raise RuntimeError(f"Android NDK C compiler is unavailable for {abi}: {cc}")
            env.update({
                "CGO_ENABLED": "1", "CC": str(cc), "GOOS": "android",
                "GOARCH": spec["goarch"], "GOTOOLCHAIN": "local", "GOMAXPROCS": "1",
            })
            if spec["goarm"]:
                env["GOARM"] = spec["goarm"]
            else:
                env.pop("GOARM", None)
            result = subprocess.run(build_flags(lock, temp), cwd=source, env=env, capture_output=True, text=True)
            if result.returncode != 0:
                diagnostics = [
                    line[:160] for line in (result.stdout + result.stderr).splitlines()
                    if not line.startswith("go: downloading ")
                ][-4:]
                env_result = subprocess.run(
                    ["go", "env", "GOVERSION", "GOOS", "GOARCH", "CGO_ENABLED"],
                    cwd=source, env=env, capture_output=True, text=True,
                )
                memory_events = ""
                memory_file = Path("/sys/fs/cgroup/memory.events")
                if memory_file.is_file():
                    try:
                        memory_events = memory_file.read_text(encoding="utf-8").replace("\n", "; ")[:240]
                    except OSError:
                        pass
                detail = json.dumps({
                    "go_env": env_result.stdout.splitlines(),
                    "go_output_tail": diagnostics,
                    "memory_events": memory_events,
                }, separators=(",", ":"))
                raise RuntimeError(f"Go build failed for {abi} (exit {result.returncode}); diagnostics={detail}")
            validate_binary(temp, abi)
            os.chmod(temp, 0o755)
            os.replace(temp, target_dir / "libobfs4proxy.so")
        finally:
            temp.unlink(missing_ok=True)


def generate_licenses(source: Path, output: Path) -> None:
    """Collect notices for Lyrebird and every linked Go module with google/go-licenses."""
    output = output.resolve()
    if output.exists():
        shutil.rmtree(output)
    output.parent.mkdir(parents=True, exist_ok=True)
    # go-licenses requires --save_path not to exist yet; it creates the directory.
    result = subprocess.run(
        ["go-licenses", "save", "./cmd/lyrebird", "--save_path", str(output)],
        cwd=source, capture_output=True, text=True,
    )
    if result.returncode != 0:
        lines = (result.stdout + "\n" + result.stderr).splitlines()
        relevant = [line for line in lines if re.search(r"license|error|failed|cannot|not found|unsupported", line, re.I)]
        detail = "\n".join((relevant or lines)[-24:])
        raise RuntimeError(f"go-licenses failed (exit {result.returncode}):\n{detail}")
    if not any(path.is_file() for path in output.rglob("*")):
        raise ValueError("go-licenses did not produce any Lyrebird dependency notices")
    for license_name in ("LICENSE", "LICENSE-GPL3.txt"):
        license_path = source / license_name
        if not license_path.is_file():
            raise ValueError(f"Lyrebird source is missing required notice {license_name}")
        shutil.copy2(license_path, output / f"lyrebird-{license_name}")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--archive", type=Path, help="existing source archive; its pinned SHA-256 is still verified")
    parser.add_argument("--output", type=Path, default=OUTPUT_ROOT, help="generated jniLibs directory")
    parser.add_argument("--licenses-output", type=Path, help="generated app-assets directory for all dependency notices (requires go-licenses)")
    parser.add_argument("--check-only", action="store_true", help="verify source pin and Go/module contracts without building")
    args = parser.parse_args()
    lock = load_lock()
    with tempfile.TemporaryDirectory(prefix="lyrebird-source-") as tmp_dir:
        temp_root = Path(tmp_dir)
        archive = args.archive or temp_root / "lyrebird.tar.gz"
        if args.archive:
            if sha256(archive) != lock["archiveSha256"]:
                raise ValueError("Lyrebird source archive SHA-256 mismatch")
        else:
            fetch_archive(lock, archive)
        source = safe_extract(archive, temp_root / "src", f"lyrebird-{lock['commit']}")
        validate_source(source, lock)
        actual_go = go_version()
        minimum = parse_version(lock["minimumGoVersion"])
        if actual_go < minimum:
            raise RuntimeError(f"Go {minimum[0]}.{minimum[1]}.{minimum[2]}+ required; found {actual_go}")
        if args.check_only:
            print(f"Lyrebird source closure verified at {lock['commit']}; Go {actual_go} is available.")
            return 0
        host_smoke_test(source, lock)
        build(source, lock, args.output)
        if args.licenses_output:
            generate_licenses(source, args.licenses_output)
    print(f"Built Lyrebird Android executables under {args.output.resolve()}")
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except (OSError, ValueError, RuntimeError, tarfile.TarError, subprocess.CalledProcessError) as error:
        print(f"Lyrebird build failed: {error}", file=sys.stderr)
        raise SystemExit(1)
