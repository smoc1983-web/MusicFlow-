#!/usr/bin/env python3
"""Collect source license evidence, not an automated legal approval."""
import json
import pathlib
import shutil
import sys

source = pathlib.Path(sys.argv[1]).read_text()
out = pathlib.Path(sys.argv[2])
out.mkdir(parents=True, exist_ok=True)
decoder = json.JSONDecoder()
rows = []
while source.strip():
    source = source.lstrip()
    module, index = decoder.raw_decode(source)
    source = source[index:]
    if module.get("Main"):
        continue
    path = module["Path"]
    version = module.get("Version", "")
    directory = module.get("Dir")
    evidence = []
    if directory:
        root = pathlib.Path(directory)
        target = out / (path + "@" + version)
        for file in sorted(root.iterdir()):
            if file.is_file() and file.name.upper().startswith(("LICENSE", "LICENCE", "COPYING", "NOTICE", "COPYRIGHT", "PATENTS", "UNLICENSE")):
                target.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(file, target / file.name)
                evidence.append(file.name)
    rows.append({"module": path, "version": version, "license_files": evidence})
(out / "inventory.json").write_text(json.dumps(rows, indent=2) + "\n")
missing = [r for r in rows if not r["license_files"]]
print(f"Collected evidence for {len(rows) - len(missing)}/{len(rows)} resolved modules; {len(missing)} need manual follow-up")
(out / "REVIEW_REQUIRED.txt").write_text("Inventory includes all resolved modules, not just linked packages. Missing, nested and mixed licenses require manual review; this report does not authorize distribution.\n" + "\n".join(r["module"] + "@" + r["version"] for r in missing) + "\n")
