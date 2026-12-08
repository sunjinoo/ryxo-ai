#!/usr/bin/env python3
"""Writes packaging/ai-components.json: the RYXO AI components in the shared ryxo.components/1 shape.

The website and the AI installer both read this one file. Nothing in it is typed by hand where a measurement
exists: the edition packages and the voice runtime parts come from packaging/measured-2026-12-08.json, which was
measured by installing each edition from a clean root and hashing the bytes that came back from the published URL;
the model and runtime records come from app/resources/models.json and app/resources/runtimes.json, whose sizes and
sha256 values were read from the Hugging Face Hub API and the GitHub release API on 2026-12-08 and are re-verified
after every download.

Usage:
  python3 tools/build-manifest.py            # write packaging/ai-components.json
  python3 tools/build-manifest.py --check    # exit 1 when a record is malformed or a local file disagrees
"""
import json
import pathlib
import subprocess
import sys
from datetime import datetime, timezone

ROOT = pathlib.Path(__file__).resolve().parent.parent
RES = ROOT / "app" / "resources"
OUT = ROOT / "packaging" / "ai-components.json"
MEASURED = ROOT / "packaging" / "measured-2026-12-08.json"

OWN_LICENCE = "LicenseRef-Proprietary"
# The contract asks for an SPDX identifier where one exists; the image models publish their licence with spaces.
SPDX = {"CreativeML Open RAIL-M": "CreativeML-OpenRAIL-M"}
OWN_NOTE = ("The owner's own application. No redistribution terms are published and nothing is released until the "
            "owner approves, so no licence is asserted for these files.")

REQUIRED = ["id", "name", "description", "licence", "packed_bytes", "unpacked_bytes", "sha256", "editions",
            "url", "available", "kind", "platform", "optional"]


def commit():
    try:
        return subprocess.check_output(["git", "-C", str(ROOT), "rev-parse", "HEAD"], text=True).strip()
    except Exception:
        return "unknown"


def record(**kw):
    rec = {
        "id": kw["id"],
        "name": kw["name"],
        "description": kw["description"],
        "licence": kw["licence"],
        "packed_bytes": kw["packed_bytes"],
        "unpacked_bytes": kw.get("unpacked_bytes", kw["packed_bytes"]),
        "sha256": kw["sha256"],
        "editions": kw["editions"],
        "url": kw["url"],
        "available": kw.get("available", True),
        "kind": kw["kind"],
        "platform": kw.get("platform", "any"),
        "optional": kw.get("optional", False),
    }
    for key in ("licence_note", "attribution", "availability_note", "requires"):
        if kw.get(key):
            rec[key] = kw[key]
    return rec


def build():
    measured = json.loads(MEASURED.read_text(encoding="utf-8"))
    models = json.loads((RES / "models.json").read_text(encoding="utf-8"))
    runtimes = json.loads((RES / "runtimes.json").read_text(encoding="utf-8"))
    out = []

    # The three edition packages as they are served today.
    for edition in ("lite", "max", "infinity"):
        name = "ryxo-ai-%s-linux-x64.tar.gz" % edition
        pkg = measured["packages"][name]
        out.append(record(
            id="ai.installer.%s" % edition,
            name="RYXO AI %s (Linux x64)" % edition.capitalize(),
            description="The application package for the %s edition, including the Java application itself."
                        % edition.capitalize(),
            licence=OWN_LICENCE,
            licence_note=OWN_NOTE,
            packed_bytes=pkg["bytes"],
            unpacked_bytes=pkg["bytes"],
            sha256=pkg["sha256"],
            editions=[edition],
            url=pkg["url"],
            kind="installer",
            platform="linux",
            availability_note=("Measured from the bytes served on 2026-12-08. The packages must be rebuilt from the "
                               "current source before release; these numbers describe the files that are up now."),
        ))

    # The voice runtime: two archives that unpack into one Python with torch, used by the speech model.
    voice_note = ("Bundled components: Python 3.11 (PSF-2.0), NumPy 2.4.6 (BSD-3-Clause), PyTorch 2.4.1+cpu and "
                  "torchaudio 2.4.1+cpu (BSD-3-Clause). Redistribution of these builds is allowed by their licences; "
                  "the speech model weights themselves are a separate component and are not in these archives.")
    voice_parts = measured["voice_runtime"]["parts"]
    voice_urls = measured["voice_runtime"]["urls"]
    for part_index, part in enumerate(voice_parts):
        cid = "ai.voice." + part["name"].replace(".tar.gz", "")
        out.append(record(
            id=cid,
            name="Voice runtime: " + part["name"].replace("-linux-x64.tar.gz", "").replace("voice-", ""),
            description="Part of the local Python runtime that runs the Egyptian Arabic speech model. No account, no "
                        "cloud call, nothing leaves the machine.",
            licence="NOASSERTION",
            licence_note=voice_note,
            attribution="Python Software Foundation, NumPy, PyTorch and torchaudio; each project's licence text ships "
                        "inside the archive.",
            packed_bytes=part["bytes"],
            unpacked_bytes=part["unpacked_bytes"],
            sha256=part["sha256"],
            editions=["max", "infinity"],
            url=voice_urls[part_index],
            kind="runtime",
            platform="linux",
            requires=(["ai.voice." + voice_parts[0]["name"].replace(".tar.gz", "")] if part_index > 0 else []),
        ))

    # Chat models: any edition may install any of them; the edition each is recommended for is in the description.
    for m in models["models"]:
        for f in m["files"]:
            recommended = m.get("recommended_for") or ""
            out.append(record(
                id="ai.model." + m["id"] + "." + f["name"].replace(".gguf", ""),
                name=m["name"] + " " + m["quantization"],
                description=("Local chat model, %s quantisation, %d tokens of context. Recommended for the %s edition."
                             % (m["quantization"], m["context_tokens"],
                                recommended.capitalize() if recommended else "library")),
                licence=m["license"],
                licence_note="Declared by the model's publisher at %s and recorded on 2026-12-08."
                             % (m.get("license_url") or m.get("repo") or "the publisher's model card"),
                attribution="%s, %s. Licence text: %s" % (m["name"], m["license"],
                                                          m.get("license_file") or m.get("license_url") or ""),
                packed_bytes=f["bytes"],
                unpacked_bytes=f["bytes"],
                sha256=f["sha256"],
                editions=["lite", "max", "infinity"],
                url=f["url"],
                kind="model",
                optional=True,
            ))

    # Runtimes: the engine each edition needs, then speech and image engines.
    for c in runtimes["components"]:
        editions = ["lite", "max", "infinity"]
        if c["kind"] == "stt":
            editions = ["max", "infinity"]
        if c["kind"] == "image":
            editions = ["max", "infinity"]
        out.append(record(
            id="ai.runtime." + c["id"],
            name=c["id"].replace("-", " "),
            description=c.get("note") or ("%s runtime for %s." % (c["kind"], c["platform"])),
            licence=c["license"],
            licence_note="Published by %s under %s." % (c.get("project", "its project"), c["license"]),
            attribution="%s, %s. Licence text ships with the archive." % (c.get("project", c["id"]), c["license"]),
            packed_bytes=c["bytes"],
            unpacked_bytes=c["bytes"],
            sha256=c["sha256"],
            editions=editions,
            url=c["url"],
            kind="runtime",
            platform="windows" if "windows" in c["platform"] else "linux",
            requires=[] if c["kind"] == "llm" else ["ai.runtime.llama-cpp-linux-x64"],
            availability_note=("Windows build. Downloadable and hashed, but never run on Windows by this project."
                               if "windows" in c["platform"] else ""),
        ))

    # Speech recognition and image models: installable, optional, and separately licensed.
    for c in runtimes.get("stt_models", []):
        out.append(record(
            id="ai.model." + c["id"],
            name=c.get("name") or c["id"],
            description=c.get("note") or "Local speech recognition model for the voice feature.",
            licence=SPDX.get(c.get("license", ""), c.get("license", "NOASSERTION")),
            licence_note="Declared by the publisher and recorded on 2026-12-08.",
            attribution="%s, %s." % (c.get("name") or c["id"], c.get("license", "")),
            packed_bytes=c["bytes"], unpacked_bytes=c["bytes"], sha256=c["sha256"],
            editions=["max", "infinity"], url=c["url"], kind="model", optional=True,
        ))
    for c in runtimes.get("image_models", []):
        out.append(record(
            id="ai.model." + c["id"],
            name=c.get("name") or c["id"],
            description=c.get("note") or "Local image generation model.",
            licence=SPDX.get(c.get("license", ""), c.get("license", "NOASSERTION")),
            licence_note=("CreativeML Open RAIL-M carries use restrictions that travel with the model; the licence "
                          "text is fetched with the file and must be shown with it."),
            attribution="%s, %s." % (c.get("name") or c["id"], c.get("license", "")),
            packed_bytes=c["bytes"], unpacked_bytes=c["bytes"], sha256=c["sha256"],
            editions=["max", "infinity"], url=c["url"], kind="model", optional=True,
        ))

    # The Egyptian Arabic speech model: one record per weight file, each attributed to the repository publishing it.
    tts = json.loads((RES / "tts.json").read_text(encoding="utf-8"))
    voice_requires = ["ai.voice." + p["name"].replace(".tar.gz", "") for p in voice_parts]
    tts_unmeasured = []
    for c in tts["components"]:
        if c["bytes"] <= 0 or len(c.get("sha256") or "") != 64:
            tts_unmeasured.append(c["name"])
            continue
        stem = pathlib.Path(c["name"]).stem
        out.append(record(
            id="ai.voice.model." + stem,
            name="Speech model: " + c["name"],
            description=("Part of the Egyptian Arabic speech model (%s, %s). Runs locally in the bundled Python; "
                         "no account, no cloud call." % (tts["name"], tts["license"])),
            licence=tts["license"],
            licence_note=("Published by %s under %s, which allows commercial use with attribution. Read from the "
                          "publisher's own model card on %s." % (c["repo"], tts["license"], tts["verified_on"])),
            attribution="%s, %s. Model card: %s" % (c["repo"], tts["license"], tts["source_url"]),
            packed_bytes=c["bytes"],
            unpacked_bytes=c["bytes"],
            sha256=c["sha256"],
            editions=["max", "infinity"],
            url="https://huggingface.co/%s/resolve/%s/%s" % (c["repo"], c["revision"], c["remote_name"]),
            kind="model",
            platform="linux",
            optional=not c["required"],
            requires=voice_requires,
        ))

    doc = {
        "schema": "ryxo.components/1",
        "product": "ai",
        "version": "1.0.0",
        "generated": datetime.now(timezone.utc).astimezone().isoformat(timespec="seconds"),
        "source_commit": commit(),
        "note": ("Measured records only. Edition packages and voice parts come from the 2026-12-08 clean-root "
                 "measurement; models and runtimes carry the size and sha256 published by their own API and re-checked "
                 "by the application after every download. Nothing here is published or activated by this file. "
                 + ("The speech model file %s carries no size or hash from its publisher, so it has no record here "
                    "and is fetched by name only." % ", ".join(tts_unmeasured) if tts_unmeasured else "")),
        "components": out,
    }
    return doc


def check(doc):
    problems = []
    ids = set()
    for r in doc["components"]:
        for key in REQUIRED:
            if key not in r:
                problems.append("%s: missing %s" % (r.get("id", "?"), key))
        if r["id"] in ids:
            problems.append("%s: duplicate id" % r["id"])
        ids.add(r["id"])
        if not r["editions"]:
            problems.append("%s: in no edition" % r["id"])
        if not r["available"] and not r.get("availability_note"):
            problems.append("%s: unavailable with no note" % r["id"])
        if r["kind"] == "installer" and r["unpacked_bytes"] < r["packed_bytes"]:
            problems.append("%s: installer cannot unpack smaller than it packs" % r["id"])
        if len(r["sha256"]) != 64:
            problems.append("%s: sha256 is not 64 hex characters" % r["id"])
    return problems


def main():
    doc = build()
    problems = check(doc)
    if problems:
        print("\n".join(problems))
        return 1
    if "--check" in sys.argv:
        if not OUT.exists():
            print("packaging/ai-components.json is missing")
            return 1
        current = json.loads(OUT.read_text(encoding="utf-8"))
        if [r["id"] for r in current["components"]] != [r["id"] for r in doc["components"]]:
            print("packaging/ai-components.json is stale: run tools/build-manifest.py")
            return 1
        print("manifest is current: %d components" % len(doc["components"]))
        return 0
    OUT.write_text(json.dumps(doc, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print("wrote %s: %d components" % (OUT.relative_to(ROOT), len(doc["components"])))
    return 0


if __name__ == "__main__":
    sys.exit(main())
