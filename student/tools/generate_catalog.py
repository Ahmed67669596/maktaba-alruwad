#!/usr/bin/env python3
"""Regenerate the maktaba-app catalog from the real Google Drive folder "المكتبة".

Usage:
    python3 tools/generate_catalog.py [--out app/src/main/assets/catalog.json]
    DRIVE_FOLDER_ID=... python3 tools/generate_catalog.py --out /tmp/catalog.json

How it works
------------
* Calls the Drive CLI ``hatch_gws_cli drive files list`` (subprocess) once per
  folder, breadth-first, up to 6 levels deep and at most 60 calls, so a run
  stays fast and cheap. No credentials are read, stored or embedded here:
  the CLI uses the already-connected Google Workspace account, and the
  catalog only stores public Drive file/folder ids, names, mime types,
  sizes, modified times and webViewLinks.
* Only real names returned by Drive are written into the catalog. Nothing
  is invented: if a folder is empty it is listed as empty, and if a folder
  could not be enumerated it is recorded in the ``unenumerated`` list.
* Per-folder listings are capped at 50 items in the catalog; when a folder
  holds more, ``total_children`` keeps the real count and
  ``truncated: true`` marks the cap.
* EXCLUDED: the Drive folder "القرآن الكريم كاملاً" is excluded from the
  catalog per the owner's request (2026-11-27). It is NOT deleted from
  Drive, only left out of the app catalog, and is recorded in
  ``stats.excluded`` so a future regeneration does not bring it back.

Output schema (catalog.json)
-----------------------------
{"version": 1, "generated_at": ..., "source": {...},
 "stages": [{"id": "primary"|"middle"|"secondary", "name": ...,
             "grades": [{"id": ..., "name": ...,
                         "categories": [{"id": ..., "name": ...,
                                         "items": [{"id": <Drive id>,
                                                    "name": ..., "kind": "folder"|"file",
                                                    "mimeType": ..., "size": ...,
                                                    "modifiedTime": ..., "webViewLink": ...,
                                                    "children": [...]}]}]}]}],
 "root_files": [...]}   # files sitting directly under "المكتبة"
# No "quran" key: "القرآن الكريم كاملاً" is excluded per owner request.

Grades whose Drive folder contains PDF files directly (no sub-folders) get a
single category named "الكتب الدراسية" with a ``source_note`` saying the
files sit directly inside the grade folder in Drive.
"""

import argparse
import json
import os
import subprocess
import sys
from collections import deque
from datetime import datetime, timezone

DEFAULT_FOLDER_ID = "1V6f7enRcBWD9I4lKPbxdYl82Yfh6y1km"
DEFAULT_FOLDER_NAME = "المكتبة"
CLI = "/opt/hatch/bin/hatch_gws_cli"
MAX_CALLS = 60
MAX_DEPTH = 6
PAGE_SIZE = 200          # ask for plenty, then cap at 50 in the catalog
CATALOG_CAP = 50         # max items listed per folder
FOLDER_MIME = "application/vnd.google-apps.folder"
EXCLUDED_NAMES = {"القرآن الكريم كاملاً"}  # excluded from app, not deleted from Drive

STAGE_IDS = {
    "المرحلة الابتدائية": "primary",
    "المرحلة المتوسطة": "middle",
    "المرحلة الثانوية": "secondary",
}


class Enumerator:
    def __init__(self):
        self.calls = 0
        self.unenumerated = []

    def list_folder(self, folder_id):
        """Return the raw list of children of a Drive folder (may be [])."""
        self.calls += 1
        params = json.dumps(
            {
                "q": f"'{folder_id}' in parents and trashed=false",
                "pageSize": PAGE_SIZE,
                "fields": "files(id,name,mimeType,size,modifiedTime,webViewLink)",
            },
            ensure_ascii=False,
        )
        try:
            proc = subprocess.run(
                [CLI, "drive", "files", "list", "--params", params],
                capture_output=True, text=True, timeout=120,
            )
        except Exception as exc:  # noqa: BLE001 - record and continue
            self.unenumerated.append({"id": folder_id, "error": str(exc)})
            return []
        if proc.returncode != 0:
            self.unenumerated.append(
                {"id": folder_id, "error": (proc.stderr or proc.stdout)[:300]}
            )
            return []
        try:
            return json.loads(proc.stdout).get("files", [])
        except Exception as exc:  # noqa: BLE001 - record and continue
            self.unenumerated.append({"id": folder_id, "error": f"bad JSON: {exc}"})
            return []

    def enumerate_tree(self, root_id, root_name):
        """Breadth-first enumeration; returns a nested dict tree."""
        root = {
            "id": root_id, "name": root_name, "kind": "folder",
            "mimeType": FOLDER_MIME, "children": [],
        }
        queue = deque([(root, 0)])
        # Expand the root first, then level by level (breadth before depth).
        while queue and self.calls < MAX_CALLS:
            node, depth = queue.popleft()
            kids = self.list_folder(node["id"])
            node["total_children"] = len(kids)
            node["children"] = [self._node(f) for f in kids]
            if depth < MAX_DEPTH:
                for child in node["children"]:
                    if child["kind"] == "folder":
                        queue.append((child, depth + 1))
            else:
                for child in node["children"]:
                    if child["kind"] == "folder":
                        self.unenumerated.append(
                            {"id": child["id"], "name": child["name"],
                             "error": "depth limit reached, not expanded"}
                        )
        for node, _ in list(queue):
            if node["kind"] == "folder" and "children" not in node:
                self.unenumerated.append(
                    {"id": node["id"], "name": node["name"],
                     "error": "call budget exhausted, not expanded"}
                )
        return root

    @staticmethod
    def _node(f):
        node = {
            "id": f["id"],
            "name": f["name"].strip(),
            "kind": "folder" if f.get("mimeType") == FOLDER_MIME else "file",
            "mimeType": f.get("mimeType"),
        }
        if f.get("size") is not None:
            try:
                node["size"] = int(f["size"])
            except (TypeError, ValueError):
                pass
        if f.get("modifiedTime"):
            node["modifiedTime"] = f["modifiedTime"]
        if f.get("webViewLink"):
            node["webViewLink"] = f["webViewLink"]
        return node


def cap_children(node, cap=CATALOG_CAP):
    """Recursively cap a node's children at `cap`, keeping the real count."""
    kids = node.get("children", [])
    if len(kids) > cap:
        node["truncated"] = True
        node["children"] = kids[:cap]
    for child in node.get("children", []):
        if child["kind"] == "folder":
            cap_children(child, cap)
    return node


def count_tree(node):
    files = folders = 0
    for child in node.get("children", []):
        if child["kind"] == "folder":
            folders += 1
            f, fo = count_tree(child)
            files += f
            folders += fo
        else:
            files += 1
    return files, folders


def build_catalog(tree, unenumerated):
    stages = []
    excluded = []
    root_files = []
    for child in tree.get("children", []):
        name = child["name"]
        if name.strip() in EXCLUDED_NAMES or "قرآن" in name:
            # Excluded from the app catalog per owner request; NOT deleted from Drive.
            excluded.append(name.strip())
            continue
        elif child["kind"] == "folder" and name in STAGE_IDS:
            stages.append(child)
        elif child["kind"] == "file":
            root_files.append(child)

    # Keep stages in school order: primary, middle, secondary.
    order = {"primary": 0, "middle": 1, "secondary": 2}
    stages.sort(key=lambda s: order[STAGE_IDS[s["name"]]])

    out_stages = []
    for stage in stages:
        stage_id = STAGE_IDS[stage["name"]]
        grades = []
        for gi, grade in enumerate(stage.get("children", []), 1):
            if grade["kind"] != "folder":
                continue
            grade_id = f"{stage_id}-grade-{gi}"
            kids = grade.get("children", [])
            subfolders = [k for k in kids if k["kind"] == "folder"]
            files = [k for k in kids if k["kind"] == "file"]
            categories = []
            if subfolders:
                for ci, cat in enumerate(subfolders, 1):
                    categories.append(
                        {
                            "id": f"{grade_id}-cat-{ci}",
                            "name": cat["name"],
                            "drive_folder_id": cat["id"],
                            "items": [cap_children(c) for c in cat.get("children", [])],
                        }
                    )
            elif files:
                # Grade folder holds files directly (no sub-folders in Drive).
                categories.append(
                    {
                        "id": f"{grade_id}-cat-1",
                        "name": "الكتب الدراسية",
                        "drive_folder_id": grade["id"],
                        "source_note": (
                            "ملفات مباشرة داخل مجلد الصف في Drive؛ "
                            "لا توجد مجلدات فرعية لهذا الصف"
                        ),
                        "items": [cap_children(c) for c in files],
                    }
                )
            grades.append(
                {"id": grade_id, "name": grade["name"],
                 "drive_folder_id": grade["id"], "categories": categories}
            )
        out_stages.append(
            {"id": stage_id, "name": stage["name"],
             "drive_folder_id": stage["id"], "grades": grades}
        )

    # Excluded folders are not counted in the totals.
    total_files, total_folders = count_tree(tree)
    for child in tree.get("children", []):
        if child["name"].strip() in EXCLUDED_NAMES or "قرآن" in child["name"]:
            f, fo = count_tree(child)
            total_files -= f
            # count the excluded folder itself + its subfolders
            total_folders -= (fo + 1)
    return {
        "version": 1,
        "generated_at": datetime.now(timezone.utc).isoformat(),
        "source": {
            "drive_folder_id": tree["id"],
            "drive_folder_name": tree["name"],
            "note": (
                "فهرس حقيقي مبني من أسماء المجلدات والملفات الفعلية في Google Drive؛ "
                "لم تُخترع أي عناوين كتب. أُدرجت أول 50 عنصراً فقط في كل مجلد، "
                "ويُحفظ العدد الحقيقي في total_children عند الاقتضاء. "
                "مجلد القرآن الكريم كاملاً مستبعد من الفهرس بناءً على طلب المالك، "
                "ولم يُحذف من Google Drive."
            ),
        },
        "stages": out_stages,
        "root_files": root_files,
        "unenumerated": unenumerated,
        "stats": {
            "total_files": total_files,
            "total_folders": total_folders,
            "excluded": excluded,
            "drive_calls": None,  # filled in by main()
        },
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--out", default="app/src/main/assets/catalog.json",
        help="path of catalog.json to write",
    )
    parser.add_argument(
        "--root-id", default=os.environ.get("DRIVE_FOLDER_ID", DEFAULT_FOLDER_ID),
        help="Drive folder id of 'المكتبة' (or set DRIVE_FOLDER_ID)",
    )
    args = parser.parse_args()

    enum = Enumerator()
    tree = enum.enumerate_tree(args.root_id, DEFAULT_FOLDER_NAME)
    catalog = build_catalog(tree, enum.unenumerated)
    catalog["stats"]["drive_calls"] = enum.calls

    with open(args.out, "w", encoding="utf-8") as fh:
        json.dump(catalog, fh, ensure_ascii=False, indent=1)
        fh.write("\n")

    n_grades = sum(len(s["grades"]) for s in catalog["stages"])
    n_cats = sum(len(g["categories"]) for s in catalog["stages"] for g in s["grades"])
    print(f"wrote {args.out}")
    print(f"drive calls: {enum.calls}")
    print(f"stages: {len(catalog['stages'])}  grades: {n_grades}  "
          f"categories: {n_cats}")
    print(f"total files: {catalog['stats']['total_files']}  "
          f"total folders: {catalog['stats']['total_folders']}")
    if catalog["stats"].get("excluded"):
        print(f"excluded: {catalog['stats']['excluded']}")
    if enum.unenumerated:
        print(f"WARNING unenumerated folders: {len(enum.unenumerated)}")
        for u in enum.unenumerated:
            print(f"  - {u.get('name', u['id'])}: {u.get('error')}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
