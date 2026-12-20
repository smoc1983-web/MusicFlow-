#!/usr/bin/env python3
"""Archive the exact Go modules linked into the tested Android APK and runtime notices."""
import hashlib
import json
import pathlib
import subprocess
import sys
import tempfile
import zipfile

root, ndk, out = map(pathlib.Path, sys.argv[1:4])
source_sha = sys.argv[4]
prefix = "assets/third_party/torrent-engine/"
apk = root / "build/outputs/apk/release/app-release-unsigned.apk"
go_version = subprocess.check_output(["go", "version"], text=True).split()[2]
assert go_version == "go1.26.11", go_version
with zipfile.ZipFile(apk) as az, tempfile.TemporaryDirectory() as tmp:
    work = pathlib.Path(tmp)
    (work / "go.mod").write_bytes((root / "libs/mfengine-go.mod").read_bytes())
    (work / "go.sum").write_bytes((root / "libs/mfengine-go.sum").read_bytes())
    linked = {tuple(x) for x in json.loads(az.read(prefix + "linked-modules.json"))}
    assert len(linked) == 74, len(linked)
    expected = {}
    for abi in ("arm64-v8a", "x86_64"):
        lines = az.read(prefix + f"linked-{abi}.txt").decode().splitlines()
        assert lines[0].endswith("go1.26.11")
        for line in lines:
            fields = line.strip().split("\t")
            if fields[0] != "dep" or len(fields) < 4:
                continue
            key = tuple(fields[1:3])
            if key not in linked:
                assert key == ("musicflow.example/mfengine", "v0.0.0-00010101000000-000000000000")
                continue
            assert fields[3].startswith("h1:")
            if key in expected:
                assert expected[key] == fields[3]
            expected[key] = fields[3]
    assert set(expected) == linked
    data = subprocess.check_output(["go", "mod", "download", "-json", *[m+"@"+v for m,v in sorted(linked)]], cwd=work, text=True)
    records = []
    decoder = json.JSONDecoder()
    while data.strip():
        data = data.lstrip()
        item, end = decoder.raw_decode(data)
        data = data[end:]
        key = item["Path"], item["Version"]
        assert key in expected and item["Sum"] == expected[key] and not item.get("Error"), key
        records.append(item)
    assert {(r["Path"], r["Version"]) for r in records} == linked
    goroot = pathlib.Path(subprocess.check_output(["go", "env", "GOROOT"], text=True).strip())
    ndk_notices = sorted(p for p in ndk.glob("NOTICE*") if p.is_file())
    assert ndk_notices, "No NDK redistribution notices"
    assert (goroot / "LICENSE").is_file()
    with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as z:
        manifest = []
        for item in records:
            module, version = item["Path"], item["Version"]
            path = pathlib.Path(item["Zip"])
            arc = f"modules/{module}@{version}.zip"
            z.write(path, arc, compress_type=zipfile.ZIP_STORED)
            with zipfile.ZipFile(path) as mz:
                notices = [n for n in mz.namelist() if pathlib.PurePosixPath(n).name.upper().startswith(("LICENSE", "LICENCE", "COPYING", "NOTICE", "COPYRIGHT", "PATENTS", "UNLICENSE"))]
            assert notices, module
            manifest.append({"module":module,"version":version,"sum":item["Sum"],"archive":arc,"license_paths":notices})
        for name in az.namelist():
            if name.startswith(prefix) and not name.endswith("/"):
                z.writestr("notices/"+name[len(prefix):], az.read(name))
        for name in ("go.mod","go.sum"):
            z.write(work/name, "resolved/"+name)
        for name in ("LICENSE","PATENTS"):
            if (goroot/name).is_file():
                z.write(goroot/name, "runtime/go/"+name)
        for notice in ndk_notices:
            z.write(notice, "runtime/ndk/"+notice.name)
        z.write(ndk/"source.properties","runtime/ndk/source.properties")
        adapter = subprocess.check_output(["git","archive", "--format=zip",source_sha,"torrent-engine","scripts/check-torrent-elf.py",".github/workflows/release-signed-musicflow.yml",".github/workflows/android-build.yml",".github/workflows/android-target.yml"])
        z.writestr("musicflow-tested-adapter-source.zip",adapter,compress_type=zipfile.ZIP_STORED)
        z.writestr("module-source-manifest.json",json.dumps(manifest,indent=2)+"\n")
        z.writestr("README.txt","Corresponding source modules for MusicFlow official compact release.\nExact tested revision: "+source_sha+"\nGo runtime source: https://go.dev/dl/go1.26.11.src.tar.gz\nAndroid NDK r28c: https://developer.android.com/ndk/downloads\nUpstream module archives are unmodified; licenses and notices within them remain applicable. MPL-covered source is provided here under its original license. The separate MusicFlow application is not relicensed by this bundle.\n")
print("Source archives verified against embedded module sums:",len(records))
print("Source bundle SHA256:",hashlib.file_digest(out.open("rb"),"sha256").hexdigest())
