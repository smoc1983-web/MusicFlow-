"""Check the TV delivery APK against the matching emulator build."""
from pathlib import Path
import sys
import zipfile

ARM = {"armeabi-v7a": (1, 40), "arm64-v8a": (2, 183)}
REQUIRED = {"libgojni.so", "libc++_shared.so", "libandroidx.graphics.path.so"}


def verify(arm_path, universal_path):
    with zipfile.ZipFile(arm_path) as arm, zipfile.ZipFile(universal_path) as universal:
        names = set(arm.namelist())
        assert len(names) == len(arm.namelist()), "duplicate APK entry"
        abis = {name.split("/")[1] for name in names if name.startswith("lib/")}
        assert abis == set(ARM), f"unexpected native architectures {sorted(abis)}"
        assert "lib/x86/libgojni.so" in universal.namelist(), "missing emulator engine"
        expected = {name for name in universal.namelist()
                    if not name.startswith(("lib/x86/", "lib/x86_64/"))
                    and not (name.startswith("META-INF/") and
                             (name == "META-INF/MANIFEST.MF" or name.endswith((".SF",".RSA",".EC",".DSA"))))}
        assert names == expected, f"unexpected payload changes: {names ^ expected}"
        for abi, (bits, machine) in ARM.items():
            for lib in REQUIRED:
                name = f"lib/{abi}/{lib}"
                info = arm.getinfo(name)
                assert info.compress_type == zipfile.ZIP_DEFLATED, f"uncompressed {name}"
                with arm.open(name) as stream:
                    header = stream.read(20)
                assert header[:5] == b"\x7fELF" + bytes([bits]), name
                assert int.from_bytes(header[18:20], "little") == machine, name
        for name in sorted(names):
            assert arm.read(name) == universal.read(name), f"payload mismatch: {name}"
    size = Path(arm_path).stat().st_size
    assert size < 40_000_000, f"TV APK exceeds 40 MB: {size}"
    print(f"TV ARM package verified: {size} bytes, all retained entries identical")


if __name__ == "__main__":
    verify(*sys.argv[1:])
