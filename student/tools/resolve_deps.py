#!/usr/bin/env python3
"""Resolve Maven deps (google + central) transitively, BOM-aware, download AAR/JAR.
Usage: resolve_deps.py <outdir>
Roots + BOM are hardcoded from app/build.gradle.kts (lifecycle unified 2.8.2).
"""
import os, re, subprocess, sys, xml.etree.ElementTree as ET

OUT = sys.argv[1]
os.makedirs(OUT, exist_ok=True)
GOOGLE = "https://dl.google.com/dl/android/maven2"
CENTRAL = "https://repo.maven.apache.org/maven2"
NS = "{http://maven.apache.org/POM/4.0.0}"

_cache = {}
def fetch(url, dest):
    if os.path.exists(dest) and os.path.getsize(dest) > 0:
        # validate cached content: a 404 body from an earlier base must not stick
        try:
            with open(dest, "rb") as f:
                head = f.read(4)
            if dest.endswith(".pom") or dest.endswith(".xml"):
                if b"<project" in open(dest, "rb").read(4096) or b"<metadata" in open(dest, "rb").read(4096):
                    return True
            elif head == b"PK\x03\x04":
                return True
            else:
                os.remove(dest)
        except OSError:
            pass
    tmp = dest + ".tmp"
    r = subprocess.run(["curl", "-sL", "--max-time", "120", "-o", tmp, url],
                       capture_output=True, text=True)
    if r.returncode != 0 or not os.path.exists(tmp) or os.path.getsize(tmp) == 0:
        return False
    with open(tmp, "rb") as f:
        head = f.read(4096)
    if dest.endswith(".pom") or dest.endswith(".xml"):
        if b"<project" not in head and b"<metadata" not in head:
            os.remove(tmp); return False
    elif head[:4] != b"PK\x03\x04":
        os.remove(tmp); return False
    os.replace(tmp, dest)
    return True

def get_pom(group, artifact, version):
    key = (group, artifact, version)
    if key in _cache:
        return _cache[key]
    path = f"{group.replace('.', '/')}/{artifact}/{version}/{artifact}-{version}.pom"
    for base in (GOOGLE, CENTRAL):
        dest = os.path.join(OUT, ".pomcache", group, artifact, version, f"{artifact}-{version}.pom")
        os.makedirs(os.path.dirname(dest), exist_ok=True)
        if fetch(f"{base}/{path}", dest):
            try:
                root = ET.parse(dest).getroot()
                _cache[key] = root
                return root
            except ET.ParseError:
                pass
    _cache[key] = None
    return None

def txt(el, tag):
    c = el.find(f"{NS}{tag}")
    return c.text.strip() if c is not None and c.text else None

def props_of(root):
    props = {}
    p = root.find(f"{NS}properties")
    if p is not None:
        for c in p:
            props[c.tag.replace(NS, "")] = (c.text or "").strip()
    return props

def subst(s, props):
    if s is None:
        return None
    for _ in range(5):
        m = re.search(r"\$\{([^}]+)\}", s)
        if not m:
            break
        s = s.replace(m.group(0), props.get(m.group(1), m.group(0)))
    return s

def pom_chain(group, artifact, version):
    """Return (pom_root, props, depMgmt dict) merging parents."""
    root = get_pom(group, artifact, version)
    if root is None:
        return None, {}, {}
    props, mgmt = {}, {}
    parent = root.find(f"{NS}parent")
    if parent is not None:
        pg, pa, pv = (txt(parent, "groupId"), txt(parent, "artifactId"), txt(parent, "version"))
        if pg and pa and pv:
            _, pprops, pmgmt = pom_chain(pg, pa, subst(pv, {}))
            props.update(pprops); mgmt.update(pmgmt)
    props.update(props_of(root))
    # dependencyManagement (incl. BOM imports resolved recursively below)
    dm = root.find(f"{NS}dependencyManagement/{NS}dependencies")
    if dm is not None:
        for d in dm.findall(f"{NS}dependency"):
            g, a = txt(d, "groupId"), txt(d, "artifactId")
            v = subst(txt(d, "version"), props)
            scope = txt(d, "scope")
            if scope == "import" and txt(d, "type") == "pom" and v:
                _, bprops, bmgmt = pom_chain(g, a, v)
                props.update(bprops)
                for k, val in bmgmt.items():
                    mgmt.setdefault(k, val)
            elif g and a and v:
                mgmt.setdefault((g, a), v)
    return root, props, mgmt

def resolve_version(dep, props, mgmt):
    v = subst(txt(dep, "version"), props)
    if v:
        return v
    g, a = txt(dep, "groupId"), txt(dep, "artifactId")
    v = mgmt.get((g, a))
    if v:
        return subst(v, props)
    return None

def vkey(v):
    parts = []
    for p in re.split(r"[.\-+]", v):
        parts.append(int(p) if p.isdigit() else 0)
    return tuple(parts)

def latest_in_range(group, artifact, rng):
    # Maven ranges: [x] exact; [lo,hi] / [lo,hi) / (lo,hi] / [lo,) etc.
    m = re.fullmatch(r"\[([^\],\)]+)\]", rng.strip())
    if m:
        return m.group(1)
    path = f"{group.replace('.', '/')}/{artifact}/maven-metadata.xml"
    dest = os.path.join(OUT, ".pomcache", group, artifact, "maven-metadata.xml")
    os.makedirs(os.path.dirname(dest), exist_ok=True)
    lo = hi = None; lo_inc = hi_inc = False
    mm = re.match(r"([\[\(])([^,]*),([^]\)]*)([\]\)])", rng.strip())
    if mm:
        lo_inc = mm.group(1) == "["
        lo = mm.group(2) or None
        hi = mm.group(3) or None
        hi_inc = mm.group(4) == "]"
    for base in (GOOGLE, CENTRAL):
        if fetch(f"{base}/{path}", dest):
            try:
                root = ET.parse(dest).getroot()
                vers = [e.text for e in root.iter() if e.tag.endswith("version") and e.text]
                cands = []
                for v in vers:
                    if lo and (vkey(v) < vkey(lo) or (vkey(v) == vkey(lo) and not lo_inc)):
                        continue
                    if hi and (vkey(v) > vkey(hi) or (vkey(v) == vkey(hi) and not hi_inc)):
                        continue
                    cands.append(v)
                if cands:
                    return sorted(cands, key=vkey)[-1]
            except ET.ParseError:
                pass
    return None

resolved = {}   # (g,a) -> (version, packaging)
queue = []
seen = set()

ROOTS = [
    ("androidx.core", "core-ktx", "1.13.1"),
    ("androidx.activity", "activity-compose", "1.9.0"),
    ("androidx.compose.ui", "ui", None),
    ("androidx.compose.ui", "ui-graphics", None),
    ("androidx.compose.ui", "ui-tooling-preview", None),
    ("androidx.compose.foundation", "foundation", None),
    ("androidx.compose.material3", "material3", None),
    ("androidx.compose.material", "material-icons-core", None),
    ("androidx.navigation", "navigation-compose", "2.7.7"),
    ("androidx.lifecycle", "lifecycle-viewmodel-compose", "2.8.2"),
    ("androidx.lifecycle", "lifecycle-runtime-compose", "2.8.2"),
    ("androidx.lifecycle", "lifecycle-livedata-core", "2.8.2"),
    ("androidx.arch.core", "core-runtime", "2.1.0"),
    ("com.tom-roush", "pdfbox-android", "2.0.27.0"),
    ("org.jetbrains.kotlinx", "kotlinx-coroutines-android", "1.8.1"),
    ("androidx.emoji2", "emoji2", "1.2.0"),
    ("com.github.jai-imageio", "jai-imageio-jpeg2000", "1.4.0"),
    ("org.jetbrains.kotlin", "kotlin-stdlib", "1.9.24"),
]
BOM = ("androidx.compose", "compose-bom", "2024.06.00")

def enqueue(g, a, v):
    if (g, a) in seen:
        # keep highest explicit version? first wins (roots first); log conflicts
        if (g, a) in resolved and resolved[(g, a)][0] != v:
            print(f"  CONFLICT {(g, a)}: have {resolved[(g, a)][0]}, also {v} (keeping first)")
        return
    seen.add((g, a))
    queue.append((g, a, v))

_, _, bom_mgmt = pom_chain(*BOM)
for g, a, v in ROOTS:
    enqueue(g, a, v or bom_mgmt.get((g, a)))

while queue:
    g, a, v = queue.pop(0)
    if v is None:
        print(f"  NO VERSION for {g}:{a} -- skipped")
        continue
    if v.startswith("[") or v.startswith("("):
        v = latest_in_range(g, a, v) or v
    root, props, mgmt = pom_chain(g, a, v)
    if root is None:
        print(f"  NO POM for {g}:{a}:{v}")
        continue
    packaging = txt(root, "packaging") or "jar"
    resolved[(g, a)] = (v, packaging)
    merged_mgmt = dict(bom_mgmt); merged_mgmt.update(mgmt)
    deps_el = root.find(f"{NS}dependencies")
    if deps_el is None:
        continue
    for d in deps_el.findall(f"{NS}dependency"):
        dg, da = txt(d, "groupId"), txt(d, "artifactId")
        if not dg or not da:
            continue
        if txt(d, "optional") == "true":
            continue
        scope = txt(d, "scope") or "compile"
        if scope not in ("compile", "runtime"):
            continue
        # exclusions
        dv = resolve_version(d, props, merged_mgmt)
        if dv is None:
            print(f"  NO VERSION for dep {dg}:{da} of {g}:{a}")
            continue
        enqueue(dg, da, dv)

print(f"Resolved {len(resolved)} artifacts")
fails = []
for (g, a), (v, packaging) in sorted(resolved.items()):
    ext = "aar" if packaging == "aar" else "jar"
    path = f"{g.replace('.', '/')}/{a}/{v}/{a}-{v}.{ext}"
    dest = os.path.join(OUT, f"{a}-{v}.{ext}")
    ok = False
    for base in (GOOGLE, CENTRAL):
        if fetch(f"{base}/{path}", dest):
            ok = True; break
    if not ok and ext == "aar":
        # some aars are also published as jar
        path2 = f"{g.replace('.', '/')}/{a}/{v}/{a}-{v}.jar"
        dest2 = os.path.join(OUT, f"{a}-{v}.jar")
        for base in (GOOGLE, CENTRAL):
            if fetch(f"{base}/{path2}", dest2):
                ok = True; dest = dest2; ext = "jar"; break
    print(f"  {'OK ' if ok else 'FAIL'} {g}:{a}:{v} ({ext})")
    if not ok:
        fails.append((g, a, v))
with open(os.path.join(OUT, "resolved.txt"), "w") as f:
    for (g, a), (v, packaging) in sorted(resolved.items()):
        f.write(f"{g}:{a}:{v}:{packaging}\n")
print("FAILURES:", fails)
