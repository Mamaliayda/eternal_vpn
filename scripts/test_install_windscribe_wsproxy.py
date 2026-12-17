"""Unit tests for the pinned WStunnel APK library installer (stdlib only)."""
import hashlib
import importlib.util
from pathlib import Path
import unittest


SCRIPT = Path(__file__).with_name("install-windscribe-wsproxy.py")
SPEC = importlib.util.spec_from_file_location("wsproxy_installer", SCRIPT)
installer = importlib.util.module_from_spec(SPEC)
assert SPEC.loader is not None
SPEC.loader.exec_module(installer)


class ValidateElfTest(unittest.TestCase):
    def make_elf(self, abi: str, symbols=None) -> bytes:
        expected = installer.LIBRARIES[abi]
        header = bytearray(20)
        header[:4] = b"\x7fELF"
        header[4] = expected["elf_class"]
        header[5] = 1
        header[18:20] = int(expected["machine"]).to_bytes(2, "little")
        return bytes(header) + b"\0".join(installer.JNI_SYMBOLS if symbols is None else symbols)

    def check(self, data: bytes, abi: str) -> None:
        expected = dict(installer.LIBRARIES[abi], sha256=hashlib.sha256(data).hexdigest())
        installer.validate_elf(data, abi, expected)

    def test_accepts_both_supported_abis(self):
        for abi in installer.LIBRARIES:
            with self.subTest(abi=abi):
                self.check(self.make_elf(abi), abi)

    def test_rejects_wrong_machine(self):
        data = bytearray(self.make_elf("arm64-v8a"))
        data[18:20] = (40).to_bytes(2, "little")
        with self.assertRaisesRegex(ValueError, "wrong ELF class or machine"):
            self.check(bytes(data), "arm64-v8a")

    def test_rejects_missing_jni_symbol(self):
        symbols = installer.JNI_SYMBOLS[:-1]
        with self.assertRaisesRegex(ValueError, "JNI contract is missing"):
            self.check(self.make_elf("arm64-v8a", symbols), "arm64-v8a")

    def test_rejects_digest_mismatch(self):
        data = self.make_elf("armeabi-v7a")
        expected = dict(installer.LIBRARIES["armeabi-v7a"], sha256="0" * 64)
        with self.assertRaisesRegex(ValueError, "SHA-256"):
            installer.validate_elf(data, "armeabi-v7a", expected)


if __name__ == "__main__":
    unittest.main()
