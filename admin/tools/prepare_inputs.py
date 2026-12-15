#!/usr/bin/env python3
"""Prepare dex inputs + AAR resources from tools/deps/.

- Extracts classes.jar (+ libs/*.jar, e.g. emoji2 repackaged.jar) from each AAR
  and plain jars into work/dexjars/<name>.jar, stripping duplicated classes
  (kept in the preferred jar: -android variants first, then higher version).
- Drops whole artifacts whose classes are old-version internals superseded
  elsewhere (runtime 1.0.1, runtime-saveable 1.0.1, annotation 1.1.0,
  collection-ktx 1.2.0) and non-dex files (compose compiler plugin, lists).
- Extracts res/, AndroidManifest.xml, R.txt of every AAR into work/aar-res/
  for aapt2, and writes work/lib-packages.txt (package per AAR).
Usage: prepare_inputs.py <project-root>
"""
import os, re, shutil, sys, zipfile, io
from collections import defaultdict

ROOT = sys.argv[1]
DEPS = os.path.join(ROOT, "tools", "deps")
WORK = os.path.join(ROOT, "tools", "work")
DEXJARS = os.path.join(WORK, "dexjars")
AARRES = os.path.join(ROOT, "tools", "work", "aar-res")

DROP = {
    "runtime-1.0.1.aar", "runtime-saveable-1.0.1.aar",
    "annotation-1.1.0.jar", "collection-ktx-1.2.0.jar",
    "compose-compiler-1.5.14.jar",
    # تبعيات FCM Push الخاصة بتطبيق الطلاب فقط (tools/deps مشتركة
    # برابط رمزي): الأدمن لا يحتاجها ولا تُحزم في APK الأدمن.
    "firebase-messaging-24.0.0.aar", "firebase-common-21.0.0.aar",
    "firebase-common-ktx-21.0.0.aar", "firebase-components-18.0.0.aar",
    "firebase-annotations-16.2.0.jar", "firebase-datatransport-18.2.0.aar",
    "firebase-encoders-17.0.0.jar", "firebase-encoders-json-18.0.0.aar",
    "firebase-encoders-proto-16.0.0.jar", "firebase-iid-interop-17.1.0.aar",
    "firebase-installations-17.2.0.aar",
    "firebase-installations-interop-17.1.1.aar",
    "firebase-measurement-connector-19.0.0.aar",
    "transport-api-3.1.0.aar", "transport-backend-cct-3.1.9.aar",
    "transport-runtime-3.1.9.aar",
    "play-services-basement-18.3.0.aar", "play-services-tasks-18.1.0.aar",
    "play-services-base-18.0.1.aar",
    "play-services-cloud-messaging-17.2.0.aar",
    "play-services-stats-17.0.2.aar",
    "fragment-1.1.0.aar", "loader-1.0.0.aar", "viewpager-1.0.0.aar",
    "customview-1.0.0.aar", "legacy-support-core-utils-1.0.0.aar",
    "localbroadcastmanager-1.0.0.aar", "documentfile-1.0.0.aar",
    "print-1.0.0.aar", "concurrent-futures-1.1.0.jar",
    "kotlinx-coroutines-play-services-1.6.4.jar",
    "javax.inject-1.jar", "error_prone_annotations-2.26.0.jar",
    # تبعيات media3/ExoPlayer الخاصة بتطبيق الطلاب (تشغيل الصوتيات):
    # الأدمن لا يشغّل وسائط ولا تُحزم في APK الأدمن.
    "media3-common-1.4.1.aar", "media3-container-1.4.1.aar",
    "media3-database-1.4.1.aar", "media3-datasource-1.4.1.aar",
    "media3-decoder-1.4.1.aar", "media3-exoplayer-1.4.1.aar",
    "media3-extractor-1.4.1.aar",
}

def vkey(name):
    m = re.search(r"-(\d+(?:\.\d+)+)", name)
    if not m:
        return (0,)
    return tuple(int(p) for p in m.group(1).split("."))

def score(name):
    # prefer -android variants, then higher version
    return (10 if "-android-" in name else 0, vkey(name))

def jar_classes(path):
    """Return {entry: bytes} for a jar/aar.
    - AAR: entries of classes.jar + libs/*.jar (all entries, not just .class —
      kotlinc needs META-INF/*.kotlin_module to resolve top-level declarations).
    - Plain jar: all of its own entries.
    Only .class entries are ever deduped (see pass 2)."""
    out = {}
    try:
        z = zipfile.ZipFile(path)
    except Exception:
        return out
    if path.endswith(".aar"):
        for n in z.namelist():
            if n == "classes.jar" or (n.startswith("libs/") and n.endswith(".jar")):
                try:
                    inner = zipfile.ZipFile(io.BytesIO(z.read(n)))
                    for c in inner.namelist():
                        if c.endswith("/"):
                            continue
                        out[c] = inner.read(c)
                except Exception:
                    pass
            elif n.endswith(".class"):
                out[n] = z.read(n)
    else:
        for n in z.namelist():
            if n.endswith("/"):
                continue
            out[n] = z.read(n)
    return out

os.makedirs(DEXJARS, exist_ok=True)
os.makedirs(AARRES, exist_ok=True)

# --- pass 1: collect classes per artifact ---
artifacts = {}  # filename -> {class: bytes}
for f in sorted(os.listdir(DEPS)):
    if f in DROP or f.endswith((".txt", ".py")):
        print(f"DROP {f}")
        continue
    p = os.path.join(DEPS, f)
    if not (f.endswith(".aar") or f.endswith(".jar")):
        continue
    cls = jar_classes(p)
    if cls:
        artifacts[f] = cls
    # --- aapt2 inputs for every AAR (even class-less shells) ---
    if f.endswith(".aar"):
        try:
            z = zipfile.ZipFile(p)
        except Exception:
            continue
        dest = os.path.join(AARRES, f[:-4])
        os.makedirs(dest, exist_ok=True)
        has_res = False
        for n in z.namelist():
            if n.startswith("res/") and not n.endswith("/"):
                tgt = os.path.join(dest, n)
                os.makedirs(os.path.dirname(tgt), exist_ok=True)
                with open(tgt, "wb") as fh:
                    fh.write(z.read(n))
                has_res = True
            elif n in ("AndroidManifest.xml", "R.txt", "public.txt"):
                with open(os.path.join(dest, n), "wb") as fh:
                    fh.write(z.read(n))
        print(f"AAR {f}: classes={len(cls)} res={has_res}")

# --- pass 2: decide owner of each duplicated class ---
owner = defaultdict(list)
for f, cls in artifacts.items():
    for c in cls:
        owner[c].append(f)
keep = {}  # filename -> set(classes to keep)
for f in artifacts:
    keep[f] = set(artifacts[f])
dropped_dup = defaultdict(int)
for c, fs in owner.items():
    if len(fs) > 1 and c.endswith(".class"):
        best = max(fs, key=score)
        for f in fs:
            if f != best:
                keep[f].discard(c)
                dropped_dup[f] += 1
for f, n in sorted(dropped_dup.items()):
    print(f"STRIP {n} duplicated classes from {f}")

# --- pass 3: write dex jars ---
for f, classes in sorted(keep.items()):
    if not classes:
        print(f"EMPTY after dedupe (skipped for dex): {f}")
        continue
    out = os.path.join(DEXJARS, f if f.endswith(".jar") else f[:-4] + ".jar")
    with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as z:
        for c in sorted(classes):
            z.writestr(c, artifacts[f][c])
    print(f"DEXJAR {os.path.basename(out)}: {len(classes)} classes")

# --- lib packages for aapt2 --extra-packages ---
pkgs = []
for d in sorted(os.listdir(AARRES)):
    mf = os.path.join(AARRES, d, "AndroidManifest.xml")
    pkg = None
    if os.path.exists(mf):
        try:
            data = open(mf, "rb").read().decode("utf-8", "replace")
            m = re.search(r'package="([^"]+)"', data)
            if m:
                pkg = m.group(1)
        except Exception:
            pass
    resdir = os.path.join(AARRES, d, "res")
    has_res = os.path.isdir(resdir) and any(
        os.scandir(resdir)) if os.path.isdir(resdir) else False
    pkgs.append((d, pkg, has_res))
with open(os.path.join(WORK, "lib-packages.txt"), "w") as fh:
    for d, pkg, has_res in pkgs:
        fh.write(f"{d}\t{pkg or ''}\t{1 if has_res else 0}\n")
print(f"{len(pkgs)} AARs recorded in lib-packages.txt")
