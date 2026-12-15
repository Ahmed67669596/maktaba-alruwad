#!/usr/bin/env python3
"""Assemble the final APK: base.apk (aapt2 link output) + dex files + assets.
Dex entries are written ZIP_STORED (Android requires uncompressed dex for
mmap); assets are DEFLATED. Usage:
  assemble_apk.py <base.apk> <dex-dir> <catalog.json> <out.apk>
"""
import sys, zipfile, os

base, dexdir, catalog, out = sys.argv[1:5]
with zipfile.ZipFile(base) as zin, zipfile.ZipFile(out, "w") as zout:
    for item in zin.infolist():
        zout.writestr(item, zin.read(item.filename))
    for name in sorted(os.listdir(dexdir)):
        if name.startswith("classes") and name.endswith(".dex"):
            with open(os.path.join(dexdir, name), "rb") as f:
                zout.writestr(name, f.read(), compress_type=zipfile.ZIP_STORED)
    with open(catalog, "rb") as f:
        zout.writestr("assets/catalog.json", f.read(),
                      compress_type=zipfile.ZIP_DEFLATED)
    supa = os.path.join(os.path.dirname(catalog), "supabase.json")
    if os.path.exists(supa):
        with open(supa, "rb") as f:
            zout.writestr("assets/supabase.json", f.read(),
                          compress_type=zipfile.ZIP_DEFLATED)
print(f"assembled {out}")
