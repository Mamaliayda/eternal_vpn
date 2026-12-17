"""Stdlib tests for the generated badvpn/lwIP Android JNI library contract."""
import importlib.util
from pathlib import Path
import tempfile
import unittest


SCRIPT = Path(__file__).with_name("build-tun2socks.py")
SPEC = importlib.util.spec_from_file_location("tun2socks_builder", SCRIPT)
builder = importlib.util.module_from_spec(SPEC)
assert SPEC.loader is not None
SPEC.loader.exec_module(builder)


class Tun2SocksLibraryValidationTest(unittest.TestCase):
    def make_elf(self, abi):
        elf_class, machine = builder.ABIS[abi]
        header = bytearray(64)
        header[:4] = b"\x7fELF"
        header[4] = elf_class
        header[5] = 1
        header[16:18] = (3).to_bytes(2, "little")
        header[18:20] = machine.to_bytes(2, "little")
        return bytes(header) + b"\0".join(builder.JNI_MARKERS) + b"\0" + b"x" * 100_001

    def test_accepts_supported_shared_library_abis(self):
        for abi in builder.ABIS:
            with self.subTest(abi=abi), tempfile.TemporaryDirectory() as temp:
                library = Path(temp) / "libtun2socks.so"
                library.write_bytes(self.make_elf(abi))
                builder.validate_library(library, abi)

    def test_rejects_wrong_architecture_and_missing_jni_contract(self):
        with tempfile.TemporaryDirectory() as temp:
            library = Path(temp) / "libtun2socks.so"
            library.write_bytes(self.make_elf("armeabi-v7a"))
            with self.assertRaisesRegex(ValueError, "expected arm64-v8a"):
                builder.validate_library(library, "arm64-v8a")

            library.write_bytes(self.make_elf("arm64-v8a").replace(b"runTun2Socks", b"wrongMethod"))
            with self.assertRaisesRegex(ValueError, "JNI registration markers missing"):
                builder.validate_library(library, "arm64-v8a")

    def test_rejects_unknown_abi_and_non_elf(self):
        with tempfile.TemporaryDirectory() as temp:
            library = Path(temp) / "libtun2socks.so"
            library.write_bytes(b"not an ELF file")
            with self.assertRaisesRegex(ValueError, "unsupported Android ABI"):
                builder.validate_library(library, "x86_64")
            with self.assertRaisesRegex(ValueError, "not a complete"):
                builder.validate_library(library, "arm64-v8a")


if __name__ == "__main__":
    unittest.main()
