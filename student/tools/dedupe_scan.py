#!/usr/bin/env python3
"""Analyse dex-input jars: list classes per jar, report duplicates and
classes that exist ONLY in old-version jars. Usage: dedupe_scan.py <dir>"""
import zipfile, io, glob, os, sys, re

D = sys.argv[1]
jars = {}  # path -> set(classes)
for f in sorted(glob.glob(os.path.join(D, "*"))):
    if f.endswith(".txt") or f.endswith(".py"):
        continue
    try:
        z = zipfile.ZipFile(f)
    except Exception:
        continue
    cls = set()
    for n in z.namelist():
        if n == "classes.jar":
            try:
                cls |= {x for x in zipfile.ZipFile(io.BytesIO(z.read(n))).namelist()
                        if x.endswith(".class")}
            except Exception:
                pass
        elif n.startswith("libs/") and n.endswith(".jar"):
            try:
                cls |= {x for x in zipfile.ZipFile(io.BytesIO(z.read(n))).namelist()
                        if x.endswith(".class")}
            except Exception:
                pass
        elif n.endswith(".class"):
            cls.add(n)
    if cls:
        jars[os.path.basename(f)] = cls

from collections import defaultdict
owner = defaultdict(list)
for j, cs in jars.items():
    for c in cs:
        owner[c].append(j)

print(f"{len(jars)} jars with classes, {len(owner)} distinct classes")
print("\n== jars with NO classes (shells / metadata-only) ==")
for f in sorted(glob.glob(os.path.join(D, "*"))):
    b = os.path.basename(f)
    if b not in jars and (b.endswith(".aar") or b.endswith(".jar")):
        print("  ", b)

print("\n== duplicated classes (in >1 jar) ==")
dups = {c: js for c, js in owner.items() if len(js) > 1}
print(f"  {len(dups)} duplicated class files")
from collections import Counter
cnt = Counter()
for c, js in dups.items():
    for j in js:
        cnt[j] += 1
for j, n in cnt.most_common():
    print(f"  {n:5d} dup classes in {j}")

print("\n== classes unique to each old-version jar (candidates to keep/drop) ==")
for j in sorted(jars):
    uniq = [c for c in jars[j] if len(owner[c]) == 1]
    if uniq:
        print(f"  {j}: {len(uniq)} unique classes, e.g. {sorted(uniq)[:4]}")
