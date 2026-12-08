#!/usr/bin/env python3
"""Assembles one edition's jar: the application minus the classes of capabilities the edition does not carry.

Reads editions.json for what the edition removes and packaging/edition-classes.json for which classes serve which
capability. Writes the jar, an edition.txt stamp, and fails if a class left in the jar still names a class that was
removed, so an exclusion cannot ship a page that dies on open.
"""
import json
import pathlib
import sys
import zipfile

root = pathlib.Path(__file__).resolve().parent.parent
editions = json.loads((root / "app/resources/editions.json").read_text(encoding="utf-8"))
classes_map = json.loads((root / "packaging/edition-classes.json").read_text(encoding="utf-8"))["classes"]


def main():
    if len(sys.argv) < 4:
        print("usage: edition_jar.py <edition> <classes-dir> <out-dir>", file=sys.stderr)
        return 2
    edition_id, classes_dir, out_dir = sys.argv[1], pathlib.Path(sys.argv[2]), pathlib.Path(sys.argv[3])
    edition = next((e for e in editions["editions"] if e["id"] == edition_id), None)
    if edition is None:
        print(f"no edition {edition_id} in editions.json", file=sys.stderr)
        return 2
    removed = edition.get("removes", [])
    all_caps = list(editions.get("capabilities", {}).keys())
    prefixes = [p for cap in removed for p in classes_map.get(cap, [])]
    kept, dropped = [], []
    for path in sorted(classes_dir.rglob("*")):
        if not path.is_file():
            continue
        rel = path.relative_to(classes_dir).as_posix()
        if any(rel.startswith(p) for p in prefixes):
            dropped.append(rel)
        else:
            kept.append((path, rel))
    # A class that stays must not name a class that went.
    removed_names = [rel[:-6] for rel in dropped if rel.endswith(".class")]
    dangling = []
    for path, rel in kept:
        if not rel.endswith(".class"):
            continue
        data = path.read_bytes()
        for name in removed_names:
            if name.encode() in data:
                dangling.append(f"{rel} names {name}")
    out_dir.mkdir(parents=True, exist_ok=True)
    # A fixed timestamp per entry so two builds of the same classes are the same bytes, which is what makes the
    # same-build-under-two-names check meaningful.
    stamp = (1980, 1, 1, 0, 0, 0)
    with zipfile.ZipFile(out_dir / "ryxo-ai.jar", "w", zipfile.ZIP_DEFLATED) as jar:
        info = zipfile.ZipInfo("META-INF/MANIFEST.MF", stamp)
        jar.writestr(info, "Manifest-Version: 1.0\nMain-Class: com.ryxo.ai.ui.Launcher\n\n")
        for path, rel in kept:
            info = zipfile.ZipInfo(rel, stamp)
            info.compress_type = zipfile.ZIP_DEFLATED
            jar.writestr(info, path.read_bytes())
    import hashlib
    fingerprint = hashlib.sha256()
    for path, rel in kept:
        fingerprint.update(rel.encode())
        fingerprint.update(hashlib.sha256(path.read_bytes()).digest())
    print("  classes fingerprint: " + fingerprint.hexdigest())
    cut = sorted({cap for cap in removed if cap in classes_map})
    data_only = sorted(cap for cap in removed if cap not in classes_map)
    stamp = [f"edition={edition_id}"]
    stamp += [f"removed_by_code={cap}" for cap in cut]
    stamp += [f"switched_off_by_data={cap}" for cap in data_only]
    (out_dir / "edition.txt").write_text("\n".join(stamp) + "\n", encoding="utf-8")
    # The same statement, in a form a page can read: every capability this edition names, with how it is absent.
    manifest = {
        "edition": edition_id,
        "name": edition.get("name", edition_id),
        "note": ("removed_by_code: the classes that serve the capability are not in this package. "
                 "switched_off_by_data: the classes are in the package and editions.json turns the capability off."),
        "capabilities": {
            "in_this_build": sorted(set(all_caps) - set(removed)),
            "removed_by_code": cut,
            "switched_off_by_data": data_only,
        },
    }
    (out_dir / "edition.json").write_text(json.dumps(manifest, indent=2, ensure_ascii=False) + "\n",
                                          encoding="utf-8")
    print(f"  classes kept {len(kept)}, left out {len(dropped)}")
    print(f"  removed by code: {', '.join(cut) if cut else 'none'}")
    print(f"  switched off by data only: {len(data_only)} capabilities")
    if dangling:
        for line in dangling[:20]:
            print("  DANGLING " + line)
        print(f"  FAIL {len(dangling)} references from kept classes to removed classes")
        return 1
    print("  ok no kept class names a removed class")
    return 0


if __name__ == "__main__":
    sys.exit(main())
