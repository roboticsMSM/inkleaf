#!/usr/bin/env python3
"""Packs a notebook.json (see FORMAT.md) and the files it names into a .inkleaf file.

usage: python -I tools/make_note.py note.json out.inkleaf
A "files/x.png" in the JSON is taken from the folder the JSON is in (files/x.png, or x.png beside it).
"""
import json
import os
import re
import sys
import zipfile

if len(sys.argv) != 3:
    raise SystemExit(__doc__)
source, out = sys.argv[1], sys.argv[2]
with open(source, encoding="utf-8-sig") as f:
    text = f.read()
note = json.loads(text)
if note.get("format") != "inkleaf":
    raise SystemExit('the file needs "format": "inkleaf"')
here = os.path.dirname(os.path.abspath(source))
with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as z:
    z.writestr("notebook.json", text)
    for name in sorted(set(re.findall(r'"files/([^"/\\]+)"', text))):
        for path in (os.path.join(here, "files", name), os.path.join(here, name)):
            if os.path.isfile(path):
                z.write(path, "files/" + name)
                break
        else:
            raise SystemExit("missing file: " + name)
print("wrote", out)
