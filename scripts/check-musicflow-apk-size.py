#!/usr/bin/env python3
"""Measure the universal TEST APK and fail if native size reduction regresses."""
import pathlib
import sys
import zipfile

BASELINE = 142374103
MAX_APK = 118_000_000
MAX_GO = 28_000_000
MAX_CPP = 2_500_000
apk = pathlib.Path(sys.argv[1])
with zipfile.ZipFile(apk) as z:
    sizes = {i.filename: i for i in z.infolist()}
    for abi in ("arm64-v8a", "x86_64"):
        for lib, limit in (("libgojni.so", MAX_GO), ("libc++_shared.so", MAX_CPP)):
            entry = sizes[f"lib/{abi}/{lib}"]
            print(entry.filename, entry.file_size, "bytes")
            assert entry.file_size <= limit, f"{entry.filename} exceeds size budget {limit}"
    native = sum(i.compress_size for i in sizes.values() if i.filename.startswith("lib/"))
    dex = sum(i.compress_size for i in sizes.values() if i.filename.endswith(".dex"))
    print(f"Native {native} B; DEX {dex} B")
size = apk.stat().st_size
print(f"APK {size} B; baseline signed 0.7.83 {BASELINE} B; reduction {(1-size/BASELINE)*100:.2f}%")
assert size <= MAX_APK, f"APK exceeds first-stage budget {MAX_APK} bytes"
