#!/usr/bin/env python3
"""Exercise the actual license gate, including gomobile's own module."""
import json
import pathlib
import subprocess
import sys
import tempfile
import unittest

SCRIPT = pathlib.Path(__file__).with_name("collect-linked-license-notices.py")
SELF = ("musicflow.example/mfengine", "v0.0.0-00010101000000-000000000000")
EXT = ("example.org/dependency", "v1.0.0")

class LicenseGateTest(unittest.TestCase):
    def run_gate(self, missing=False, unexpected=False):
        with tempfile.TemporaryDirectory() as td:
            root = pathlib.Path(td)
            src, dst = root / "src", root / "dst"
            src.mkdir()
            (src / "NOTICE.md").write_text("fixture")
            (src / "inventory.json").write_text(json.dumps([
                {"module": EXT[0], "version": EXT[1], "license_files": [] if missing else ["LICENSE"]}
            ]))
            target = src / (EXT[0] + "@" + EXT[1])
            target.mkdir(parents=True)
            (target / "LICENSE").write_text("fixture license")
            for abi in ("arm64-v8a", "x86_64"):
                entries = [SELF, EXT]
                if unexpected:
                    entries.append((SELF[0], "v1.0.0"))
                (src / f"linked-{abi}.txt").write_text("binary\n" + "".join(
                    f"\tdep\t{m}\t{v}\n" for m, v in entries))
            result = subprocess.run([sys.executable, str(SCRIPT), str(src), str(dst)],
                                    capture_output=True, text=True)
            if not missing and not unexpected:
                self.assertEqual(result.returncode, 0, result.stderr)
                self.assertEqual(json.loads((dst / "linked-modules.json").read_text()), [list(EXT)])
                self.assertTrue((dst / (EXT[0] + "@" + EXT[1]) / "LICENSE").is_file())
                self.assertEqual(json.loads((dst / "first-party-modules.json").read_text()), [list(SELF)])
            else:
                self.assertNotEqual(result.returncode, 0)
                self.assertIn("missing license evidence", result.stderr)

    def test_local_adapter_and_licensed_dependency(self):
        self.run_gate()

    def test_external_missing_license_fails(self):
        self.run_gate(missing=True)

    def test_other_adapter_version_not_exempt(self):
        self.run_gate(unexpected=True)

if __name__ == "__main__":
    unittest.main()
