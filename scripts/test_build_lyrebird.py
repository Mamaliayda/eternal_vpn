#!/usr/bin/env python3
"""Unit tests for the pinned Lyrebird Android build contract."""
from __future__ import annotations

import importlib.util
from pathlib import Path
import tempfile
import tarfile
import unittest
from unittest.mock import patch

SCRIPT = Path(__file__).with_name("build-lyrebird.py")
SPEC = importlib.util.spec_from_file_location("build_lyrebird", SCRIPT)
assert SPEC and SPEC.loader
builder = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(builder)


class SourceLockTest(unittest.TestCase):
    def test_lock_pins_repo_commit_archive_module_and_build_version(self):
        lock = builder.load_lock()
        self.assertEqual("gh4rib/lyrebird", lock["repository"])
        self.assertEqual("ca49fa715c8cd78d7263d790fbb79a88657748a2", lock["commit"])
        self.assertEqual(64, len(lock["archiveSha256"]))
        self.assertTrue(lock["versionString"].endswith("+ca49fa7"))

    def test_go_build_flags_allow_the_pinned_anet_runtime_linkname(self):
        flags = builder.build_flags(builder.load_lock(), Path("/tmp/lyrebird-test"))
        ldflags = flags[flags.index("-ldflags") + 1]
        self.assertIn("-checklinkname=0", ldflags)

    def test_rejects_go_versions_that_do_not_parse(self):
        with self.assertRaises(ValueError):
            builder.parse_version("latest")

    def test_managed_pt_handshake_requires_selected_method_and_completion(self):
        builder.validate_managed_pt_output(
            "VERSION 1\nCMETHOD obfs4 socks5 127.0.0.1:42913\nCMETHODS DONE\n", "obfs4"
        )
        for output in (
            "CMETHOD obfs4 socks5 127.0.0.1:42913\nCMETHODS DONE\n",
            "VERSION 1\nCMETHOD snowflake socks5 127.0.0.1:42913\nCMETHODS DONE\n",
            "VERSION 1\nCMETHOD obfs4 socks5 0.0.0.0:42913\nCMETHODS DONE\n",
            "VERSION 1\nCMETHOD obfs4 socks5 127.0.0.1:42913\n",
        ):
            with self.assertRaises(ValueError):
                builder.validate_managed_pt_output(output, "obfs4")

    def test_source_contract_requires_every_registered_transport_and_licenses(self):
        with tempfile.TemporaryDirectory() as tmp:
            source = Path(tmp)
            (source / "cmd/lyrebird").mkdir(parents=True)
            (source / "transports").mkdir()
            (source / "go.mod").write_text(
                "module gitlab.torproject.org/tpo/anti-censorship/pluggable-transports/lyrebird\n"
                "go 1.22.0\n"
            )
            (source / "cmd/lyrebird/lyrebird.go").write_text(
                "var lyrebirdVersion string\npt.ClientSetup(transports.Transports())\npt.CmethodsDone()\n"
            )
            (source / "transports/transports.go").write_text(
                " ".join(f'\"transports/{name}\"' for name in (
                    "obfs2", "obfs3", "obfs4", "scramblesuit", "meeklite", "snowflake", "webtunnel"
                ))
            )
            (source / "LICENSE").write_text("BSD license\n")
            (source / "LICENSE-GPL3.txt").write_text("GPL license\n")
            original_go_version = builder.go_version
            builder.go_version = lambda: (1, 26, 5)
            try:
                builder.validate_source(source, builder.load_lock())
                registry = source / "transports/transports.go"
                registry.write_text(registry.read_text().replace('transports/snowflake', 'transports/missing'))
                with self.assertRaisesRegex(ValueError, "snowflake"):
                    builder.validate_source(source, builder.load_lock())
            finally:
                builder.go_version = original_go_version


class BinaryValidationTest(unittest.TestCase):
    def test_android_abis_define_external_linker_compilers(self):
        self.assertEqual("aarch64-linux-android24-clang", builder.ABIS["arm64-v8a"]["cc"])
        self.assertEqual("armv7a-linux-androideabi24-clang", builder.ABIS["armeabi-v7a"]["cc"])

    def synthetic_elf(self, abi: str, machine: int | None = None, elf_class: int | None = None) -> bytes:
        spec = builder.ABIS[abi]
        data = bytearray(1_100_000)
        data[:4] = b"\x7fELF"
        data[4] = elf_class or spec["elf_class"]
        data[5] = 1
        data[16:18] = (3).to_bytes(2, "little")
        data[18:20] = (machine or spec["machine"]).to_bytes(2, "little")
        offset = 100
        for marker in builder.MARKERS:
            data[offset:offset + len(marker)] = marker
            offset += len(marker) + 1
        return bytes(data)

    def test_accepts_android_pie_contract_for_each_abi(self):
        with tempfile.TemporaryDirectory() as tmp:
            for abi in builder.ABIS:
                path = Path(tmp) / f"{abi}.so"
                path.write_bytes(self.synthetic_elf(abi))
                builder.validate_binary(path, abi)

    def test_rejects_wrong_machine_or_non_pie(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "bad.so"
            path.write_bytes(self.synthetic_elf("arm64-v8a", machine=40))
            with self.assertRaisesRegex(ValueError, "machine"):
                builder.validate_binary(path, "arm64-v8a")
            data = bytearray(self.synthetic_elf("arm64-v8a"))
            data[16:18] = (2).to_bytes(2, "little")
            path.write_bytes(data)
            with self.assertRaisesRegex(ValueError, "PIE"):
                builder.validate_binary(path, "arm64-v8a")


class LicenseGenerationTest(unittest.TestCase):
    def test_go_licenses_receives_a_not_yet_existing_save_path(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            source = root / "source"
            source.mkdir()
            (source / "LICENSE").write_text("BSD license\\n")
            (source / "LICENSE-GPL3.txt").write_text("GPL license\\n")
            output = root / "generated" / "licenses"

            def fake_go_licenses(command, cwd, capture_output, text):
                self.assertEqual(source, cwd)
                self.assertFalse(output.exists())
                output.mkdir(parents=True)
                (output / "dependency.LICENSE").write_text("dependency notice\\n")
                return builder.subprocess.CompletedProcess(command, 0, "", "")

            with patch.object(builder.subprocess, "run", side_effect=fake_go_licenses):
                builder.generate_licenses(source, output)
            self.assertTrue((output / "dependency.LICENSE").is_file())
            self.assertTrue((output / "lyrebird-LICENSE").is_file())
            self.assertTrue((output / "lyrebird-LICENSE-GPL3.txt").is_file())


class SafeArchiveTest(unittest.TestCase):
    def test_extracts_pinned_root(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            archive = root / "source.tar.gz"
            source = root / "tree"
            (source / "cmd/lyrebird").mkdir(parents=True)
            (source / "go.mod").write_text("module example\n")
            (source / "go.sum").write_text("")
            (source / "cmd/lyrebird/main.go").write_text("package main\n")
            with tarfile.open(archive, "w:gz") as tar:
                tar.add(source, arcname="lyrebird-pinned")
            out = builder.safe_extract(archive, root / "out", "lyrebird-pinned")
            self.assertTrue((out / "go.mod").is_file())
            self.assertTrue((out / "cmd/lyrebird/main.go").is_file())

    def test_rejects_path_traversal(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            archive = root / "evil.tar.gz"
            evil = root / "evil"
            evil.write_text("x")
            with tarfile.open(archive, "w:gz") as tar:
                tar.add(evil, arcname="lyrebird-pinned/../../escaped")
            with self.assertRaisesRegex(ValueError, "unsafe path"):
                builder.safe_extract(archive, root / "out", "lyrebird-pinned")


if __name__ == "__main__":
    unittest.main()
