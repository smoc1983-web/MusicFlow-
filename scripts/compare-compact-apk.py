#!/usr/bin/env python3
"""Gate the arm64-only output against the exact emulator-tested universal APK."""
import collections
import hashlib
import pathlib
import re
import struct
import sys
import zipfile

BASELINE = 72_516_618
MAX_PHONE = 42_000_000
MAX_UNIVERSAL = 66_000_000
MAX_ICON_CLASSES = 500
ARM = "arm64-v8a"

def signature_entry(name):
    return re.fullmatch(r"META-INF/(?:MANIFEST\.MF|[^/]+\.(?:SF|RSA|DSA|EC))", name, re.I) is not None

def content(z, name):
    return hashlib.sha256(z.read(name)).hexdigest()

def dex_icon_classes(data):
    u = lambda p: struct.unpack_from("<I", data, p)[0]
    strings, types, count, classes = u(60), u(68), u(96), u(100)
    total = 0
    for i in range(count):
        descriptor = u(types + 4 * u(classes + 32 * i))
        offset = u(strings + 4 * descriptor)
        while data[offset] & 128:
            offset += 1
        offset += 1
        end = data.index(0, offset)
        if data[offset:end].startswith(b"Landroidx/compose/material/icons/"):
            total += 1
    return total

def verify(universal, phone):
    with zipfile.ZipFile(universal) as u, zipfile.ZipFile(phone) as p:
        assert len(u.namelist()) == len(set(u.namelist()))
        assert len(p.namelist()) == len(set(p.namelist()))
        unames = {i.filename for i in u.infolist() if not i.is_dir() and not signature_entry(i.filename)}
        pnames = {i.filename for i in p.infolist() if not i.is_dir() and not signature_entry(i.filename)}
        expected = {n for n in unames if not n.startswith("lib/") or n.startswith(f"lib/{ARM}/")}
        assert pnames == expected, f"Payload entry mismatch: missing={expected-pnames}; extra={pnames-expected}"
        for n in sorted(expected):
            assert content(u,n) == content(p,n), f"Payload mismatch: {n}"
        abis = {n.split("/")[1] for n in pnames if n.startswith("lib/")}
        assert abis == {ARM}, abis
        for lib in ("libgojni.so", "libc++_shared.so"):
            assert f"lib/{ARM}/{lib}" in pnames
        icons = sum(dex_icon_classes(p.read(n)) for n in pnames if n.endswith(".dex"))
        assert 0 < icons <= MAX_ICON_CLASSES, f"Icon classes not effectively reduced: {icons}"
        print(f"Icon classes: {icons}; all non-ABI payload entries match emulator-tested APK")
    sizes = [pathlib.Path(x).stat().st_size for x in (universal, phone)]
    print(f"Universal {sizes[0]} B, phone {sizes[1]} B, reduction {(1-sizes[1]/BASELINE)*100:.2f}% vs signed 0.7.85")
    assert sizes[0] <= MAX_UNIVERSAL, sizes[0]
    assert sizes[1] <= MAX_PHONE, sizes[1]

if __name__ == "__main__":
    verify(*sys.argv[1:])
