"""Unit tests for URnetwork cross-build version and ELF/CLI validation."""
import importlib.util
import json
from pathlib import Path
import tempfile
import unittest


SCRIPT = Path(__file__).with_name("build-urnetwork.py")
SPEC = importlib.util.spec_from_file_location("urnetwork_builder", SCRIPT)
builder = importlib.util.module_from_spec(SPEC)
assert SPEC.loader is not None
SPEC.loader.exec_module(builder)


class GoVersionTest(unittest.TestCase):
    def test_parses_current_module_go_directive(self):
        self.assertEqual(builder.go_directive(builder.CORE / "go.mod"), (1, 26, 5))

    def test_source_lock_has_full_commit_pins_for_every_replacement(self):
        lock = json.loads(builder.SOURCE_LOCK.read_text())
        sources = {entry["name"]: entry for entry in lock["sources"]}
        self.assertEqual(set(sources), {"sdk", "connect", "glog", "goidenticons", "gvisor"})
        for source in sources.values():
            self.assertRegex(source["commit"], r"^[0-9a-f]{40}$")
            self.assertTrue(source["path"].startswith("../"))
        self.assertEqual(lock["goVersion"], "1.26.5")

    def test_ci_checks_out_exact_locked_commits(self):
        lock = json.loads(builder.SOURCE_LOCK.read_text())
        for workflow in (builder.ROOT / ".github/workflows/android-apk.yml", builder.ROOT / ".github/workflows/build.yml"):
            text = workflow.read_text()
            for source in lock["sources"]:
                self.assertIn(f"ref: {source['commit']}", text, f"{workflow}: {source['name']} ref drift")
                self.assertIn(f"path: third_party/{source['name']}", text, f"{workflow}: {source['name']} path drift")


class BinaryValidationTest(unittest.TestCase):
    def test_cli_markers_match_bare_go_flag_names(self):
        source = (builder.CORE / "main.go").read_text(encoding="utf-8")
        for marker, flag_type in ((b"tun-sock", "String"), (b"socks", "String"), (b"control", "Bool")):
            self.assertIn(f'flag.{flag_type}("{marker.decode()}",', source)
            self.assertNotIn(b"-" + marker, builder.CLI_MARKERS)

    def make_binary(self, machine=183, omit=None):
        markers = [marker for marker in builder.CLI_MARKERS if marker != omit]
        header = bytearray(64)
        header[:4] = b"\x7fELF"
        header[4] = 2
        header[5] = 1
        header[18:20] = machine.to_bytes(2, "little")
        return bytes(header) + b"\0".join(markers) + b"\0" + b"x" * 10_000_001

    def test_accepts_arm64_contract_binary(self):
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp) / "liburnetwork.so"
            path.write_bytes(self.make_binary())
            builder.validate_binary(path)

    def test_rejects_wrong_abi_or_missing_contract(self):
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp) / "liburnetwork.so"
            path.write_bytes(self.make_binary(machine=40))
            with self.assertRaisesRegex(ValueError, "not Android arm64"):
                builder.validate_binary(path)
            path.write_bytes(self.make_binary(omit=b"tun-sock"))
            with self.assertRaisesRegex(ValueError, "CLI contract"):
                builder.validate_binary(path)


if __name__ == "__main__":
    unittest.main()
