"""Verify the shared gallery before a build and in the final compact APK."""
from pathlib import Path
import hashlib
import sys
import zipfile

ROOT = Path(__file__).resolve().parents[1]
FOLDER = ROOT / "app/src/main/assets/scenes"
NAMES = {"obsidian", "arctic", "pearl", "emerald", "solar", "winter"}


def verify(apk=None):
    files = sorted(FOLDER.glob("*.webp"))
    assert {file.stem for file in files} == NAMES, "Expected six different shared theme assets"
    blobs = {file.name: file.read_bytes() for file in files}
    assert len({hashlib.sha256(data).digest() for data in blobs.values()}) == len(files)
    for name, data in blobs.items():
        assert data[:4] == b"RIFF" and data[8:16] == b"WEBPVP8 " and data[23:26] == b"\x9d\x01\x2a", name
        width = int.from_bytes(data[26:28], "little") & 0x3fff
        height = int.from_bytes(data[28:30], "little") & 0x3fff
        assert width >= 1652 and height >= 929, (name, width, height)
        assert abs(width * 9 - height * 16) <= 16, (name, width, height)
    if apk:
        with zipfile.ZipFile(apk) as archive:
            for name, data in blobs.items():
                assert archive.read("assets/scenes/" + name) == data, name
    print("MusicFlow themes verified:", len(files), "landscapes,", sum(map(len, blobs.values())), "bytes")


if __name__ == "__main__":
    verify(*sys.argv[1:])
