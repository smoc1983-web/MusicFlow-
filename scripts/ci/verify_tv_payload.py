"""Shared ARM checks for both the single-file release and the historical comparison tool."""
from pathlib import Path
import zipfile

ARM = {"armeabi-v7a": (1, 40), "arm64-v8a": (2, 183)}
REQUIRED = {"libgojni.so", "libc++_shared.so", "libandroidx.graphics.path.so"}


def verify_payload(arm_path):
    with zipfile.ZipFile(arm_path) as arm:
        names = set(arm.namelist())
        assert len(names) == len(arm.namelist()), "duplicate APK entry"
        abis = {name.split("/")[1] for name in names if name.startswith("lib/")}
        assert abis == set(ARM), f"unexpected native architectures {sorted(abis)}"
        for abi, (bits, machine) in ARM.items():
            for lib in REQUIRED:
                name = f"lib/{abi}/{lib}"
                info = arm.getinfo(name)
                assert info.compress_type == zipfile.ZIP_DEFLATED, f"uncompressed {name}"
                with arm.open(name) as stream:
                    header = stream.read(20)
                assert header[:5] == b"\x7fELF" + bytes([bits]), name
                assert int.from_bytes(header[18:20], "little") == machine, name
    size = Path(arm_path).stat().st_size
    assert size < 40_000_000, f"TV APK exceeds 40 MB: {size}"
