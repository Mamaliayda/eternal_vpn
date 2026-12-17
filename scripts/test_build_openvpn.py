"""Stdlib tests for OpenVPN source-archive safety and native output validation."""
import importlib.util
from pathlib import Path
import tempfile
import unittest
import zipfile


SCRIPT = Path(__file__).with_name("build-openvpn.py")
SPEC = importlib.util.spec_from_file_location("openvpn_builder", SCRIPT)
builder = importlib.util.module_from_spec(SPEC)
assert SPEC.loader is not None
SPEC.loader.exec_module(builder)


class SourceArchiveTest(unittest.TestCase):
    def test_extracts_one_safe_root(self):
        with tempfile.TemporaryDirectory() as temp:
            archive_path = Path(temp) / "source.zip"
            with zipfile.ZipFile(archive_path, "w") as archive:
                archive.writestr("release/CMakeLists.txt", "project(test)\n")
            destination = Path(temp) / "out"
            destination.mkdir()
            with zipfile.ZipFile(archive_path) as archive:
                root = builder.safe_extract(archive, destination)
            self.assertEqual(root.name, "release")
            self.assertTrue((root / "CMakeLists.txt").is_file())

    def test_rejects_path_traversal(self):
        with tempfile.TemporaryDirectory() as temp:
            archive_path = Path(temp) / "unsafe.zip"
            with zipfile.ZipFile(archive_path, "w") as archive:
                archive.writestr("release/../../outside.txt", "no")
            with zipfile.ZipFile(archive_path) as archive:
                with self.assertRaisesRegex(ValueError, "unsafe path"):
                    builder.safe_extract(archive, Path(temp) / "out")


class NativeValidationTest(unittest.TestCase):
    def make_elf(self, abi):
        elf_class, machine = builder.ABIS[abi]
        header = bytearray(64)
        header[:4] = b"\x7fELF"
        header[4] = elf_class
        header[5] = 1
        header[18:20] = machine.to_bytes(2, "little")
        return bytes(header) + b"\0".join(builder.JNI_NEEDLES) + b"\0" + b"x" * 100_001

    def test_accepts_supported_abis(self):
        for abi in builder.ABIS:
            with self.subTest(abi=abi), tempfile.TemporaryDirectory() as temp:
                output = Path(temp) / "libmlmopenvpn.so"
                output.write_bytes(self.make_elf(abi))
                builder.validate_library(output, abi)

    def test_rejects_wrong_abi_and_missing_jni(self):
        with tempfile.TemporaryDirectory() as temp:
            output = Path(temp) / "libmlmopenvpn.so"
            output.write_bytes(self.make_elf("armeabi-v7a"))
            with self.assertRaisesRegex(ValueError, "expected ABI"):
                builder.validate_library(output, "arm64-v8a")
            output.write_bytes(self.make_elf("arm64-v8a").replace(builder.JNI_NEEDLES[-1], b"missing"))
            with self.assertRaisesRegex(ValueError, "JNI API markers"):
                builder.validate_library(output, "arm64-v8a")


if __name__ == "__main__":
    unittest.main()
