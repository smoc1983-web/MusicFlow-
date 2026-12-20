#!/usr/bin/env python3
"""Archive license evidence for modules actually linked into both Android ABIs."""
import json
import pathlib
import shutil
import sys
src, dst = map(pathlib.Path, sys.argv[1:])
inventory = {(r["module"], r["version"]): r for r in json.loads((src / "inventory.json").read_text())}
linked = set()
abis = ["arm64-v8a", "x86_64"] + [a for a in ("x86", "armeabi-v7a") if (src / f"linked-{a}.txt").is_file()]
for abi in abis:
    lines = (src / f"linked-{abi}.txt").read_text().splitlines()
    deps = [line.split() for line in lines if line.lstrip().startswith("dep\t")]
    if not deps:
        raise SystemExit(f"No Go module build info for {abi}")
    linked.update((row[1], row[2]) for row in deps)
# gomobile generates a wrapper module and records our own local adapter as a
# zero-version dependency. This exact first-party identity is not third-party.
first_party = ("musicflow.example/mfengine", "v0.0.0-00010101000000-000000000000")
external = linked - {first_party}
missing = []
for module, version in sorted(external):
    record = inventory.get((module, version))
    if not record or not record["license_files"]:
        missing.append(f"{module}@{version}")
        continue
    root = src / (module + "@" + version)
    target = dst / (module + "@" + version)
    shutil.copytree(root, target, dirs_exist_ok=True)
if missing:
    raise SystemExit("Linked modules missing license evidence: " + ", ".join(missing))
dst.mkdir(parents=True, exist_ok=True)
for name in ["NOTICE.md"] + [f"linked-{a}.txt" for a in abis]:
    shutil.copyfile(src / name, dst / name)
(dst / "linked-modules.json").write_text(json.dumps(sorted(external), indent=2) + "\n")
(dst / "first-party-modules.json").write_text(json.dumps(sorted(linked - external), indent=2) + "\n")
print(f"License evidence packaged for {len(external)} external linked modules across {len(abis)} ABIs; manual review still required")
