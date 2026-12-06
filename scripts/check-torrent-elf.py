#!/usr/bin/env python3
"""Verify Android ELF64 PT_LOAD page alignment, independent of readelf formatting."""
import struct
import sys
from pathlib import Path

def check(path):
    data = Path(path).read_bytes()
    if data[:6] != b"\x7fELF\x02\x01":
        raise ValueError(f"{path}: expected little-endian ELF64")
    phoff = struct.unpack_from("<Q", data, 32)[0]
    entsize, count = struct.unpack_from("<HH", data, 54)
    if entsize < 56 or phoff + entsize * count > len(data):
        raise ValueError(f"{path}: invalid program header table")
    loads = []
    for i in range(count):
        kind, flags, offset, vaddr, _, filesz, memsz, align = struct.unpack_from(
            "<IIQQQQQQ", data, phoff + i * entsize)
        if kind != 1:
            continue
        loads.append(align)
        if align < 16384 or offset % 16384 != vaddr % 16384:
            raise ValueError(f"{path}: PT_LOAD[{i}] alignment={align:#x}, offset={offset:#x}, vaddr={vaddr:#x}")
    if not loads:
        raise ValueError(f"{path}: no PT_LOAD segments")
    print(f"{path}: PASS PT_LOAD alignments {[hex(a) for a in loads]}")

if __name__ == "__main__":
    for name in sys.argv[1:]:
        check(name)
