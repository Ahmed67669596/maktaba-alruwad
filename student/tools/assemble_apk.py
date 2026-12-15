#!/usr/bin/env python3
"""Assemble the final APK: base.apk (aapt2 link output) + dex files + assets
+ native libs.
Dex entries are written ZIP_STORED (Android requires uncompressed dex for
mmap); assets and .so files are DEFLATED (manifest sets
extractNativeLibs=true, so .so files are extracted at install).
Usage:
  assemble_apk.py <base.apk> <dex-dir> <app-assets-dir> <aar-assets-dir> <jni-dir> <out.apk>
"""
import sys, zipfile, os

base, dexdir, app_assets, aar_assets, jni_dir, out = sys.argv[1:7]


def add_tree(zout, root, arc_prefix):
    count = 0
    if not os.path.isdir(root):
        return count
    for dirpath, _dirs, files in os.walk(root):
        for name in sorted(files):
            full = os.path.join(dirpath, name)
            rel = os.path.relpath(full, root)
            with open(full, "rb") as f:
                zout.writestr(arc_prefix + rel.replace(os.sep, "/"), f.read(),
                              compress_type=zipfile.ZIP_DEFLATED)
            count += 1
    return count


with zipfile.ZipFile(base) as zin, zipfile.ZipFile(out, "w") as zout:
    for item in zin.infolist():
        zout.writestr(item, zin.read(item.filename))
    for name in sorted(os.listdir(dexdir)):
        if name.startswith("classes") and name.endswith(".dex"):
            with open(os.path.join(dexdir, name), "rb") as f:
                zout.writestr(name, f.read(), compress_type=zipfile.ZIP_STORED)
    # App assets first (catalog.json, supabase.json, tessdata/...), then AAR
    # assets (pdfbox fontbox cmap resources). App assets win on collision
    # because they are written first and zip readers take the last entry...
    # actually Android takes the first match, so write AAR assets first and
    # let app assets override by being the later entry only if needed.
    n_aar = add_tree(zout, aar_assets, "assets/")
    n_app = add_tree(zout, app_assets, "assets/")
    n_jni = add_tree(zout, jni_dir, "lib/")
print(f"assembled {out} (aar-assets={n_aar} app-assets={n_app} native-libs={n_jni})")
