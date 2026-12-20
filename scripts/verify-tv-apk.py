"""Check the TV delivery APK against the matching emulator build."""
from pathlib import Path
import sys
import zipfile

from ci.verify_tv_payload import verify_payload


def verify(arm_path, universal_path):
    verify_payload(arm_path)
    with zipfile.ZipFile(arm_path) as arm, zipfile.ZipFile(universal_path) as universal:
        names = set(arm.namelist())
        assert "lib/x86/libgojni.so" in universal.namelist(), "missing emulator engine"
        expected = {name for name in universal.namelist()
                    if not name.startswith(("lib/x86/", "lib/x86_64/"))}
        assert names == expected, f"unexpected payload changes: {names ^ expected}"
        for name in sorted(names):
            assert arm.read(name) == universal.read(name), f"payload mismatch: {name}"
    size = Path(arm_path).stat().st_size
    print(f"TV ARM package verified: {size} bytes, all retained entries identical")


if __name__ == "__main__":
    verify(*sys.argv[1:])
