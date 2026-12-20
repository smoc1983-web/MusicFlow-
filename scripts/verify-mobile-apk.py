"""Check the exact ARM64 subset of the phone's emulator APK."""
from pathlib import Path
import sys
import zipfile


def verify(compact, universal):
    with zipfile.ZipFile(compact) as phone, zipfile.ZipFile(universal) as full:
        for apk in (phone, full):
            assert len(set(apk.namelist())) == len(apk.namelist()), "duplicate entry"
        # Dependencies such as androidx.graphics.path contribute 32-bit libraries
        # even though we only build Go for the two 64-bit architectures.
        omitted = {x for x in full.namelist() if x.startswith("lib/") and not x.startswith("lib/arm64-v8a/")}
        print("Universal-only libraries", sorted(omitted))
        assert "lib/x86_64/libgojni.so" in omitted
        entries = set(full.namelist()) - omitted
        assert "lib/arm64-v8a/libgojni.so" in entries
        assert set(phone.namelist()) == entries, set(phone.namelist()) ^ entries
        for name in sorted(entries):
            assert phone.read(name) == full.read(name), name
        print(len(entries), "phone entries identical", Path(compact).stat().st_size, "bytes")


if __name__ == "__main__":
    verify(*sys.argv[1:])
