#!/usr/bin/env python3
"""Writes the spoken forms of the fixed sentences the application itself says.

Egyptian Arabic is written the way people type it, and a speech model reads letters it was not trained on as words.
The sentences RYXO AI writes itself are a small closed set, so their spoken form is produced once, here, by a local
model, checked against the same shape rule the application applies at runtime, and shipped with the build. Every
edition then says those sentences correctly, including the ones with no model to rewrite text at runtime.

    python3 tools/gen-spoken.py --cli /path/to/llama-cli --model /path/to/qwen2.5-7b-instruct-q5_k_m.gguf

Only lines that pass the shape rule are written. A sentence the model mangles is left out and reported, so a bad
spoken form is never shipped and never spoken: the original text is spoken instead.
"""
import argparse
import datetime
import pathlib
import re
import subprocess
import sys
import tempfile

ROOT = pathlib.Path(__file__).resolve().parent.parent
SYSTEM_PROMPT = (
    "Rewrite the user's Arabic sentence exactly as an Egyptian says it out loud, so that a speech model reads "
    "words rather than letters. Keep the meaning and roughly the length. Do not translate, do not explain, "
    "do not add or remove information. Answer with the rewritten sentence only: no quotes, no notes, no "
    "label. If the sentence is not Arabic, answer with it unchanged."
)
PUNCT = re.compile("[!-/:-@\\[-`{-~\u060C\u061B\u061F\u066B\u066C\u2010-\u2015\u2026]")


def tokens(text):
    return [t for t in PUNCT.sub(" ", text).split() if t]


def overlap(x, y):
    if not x or not y:
        return 0.0
    left = {}
    for c in x:
        left[c] = left.get(c, 0) + 1
    shared = 0
    for c in y:
        if left.get(c, 0) > 0:
            shared += 1
            left[c] -= 1
    return shared / min(len(x), len(y))


def plausible(source, spoken):
    """The same rule the application applies to a runtime rewrite: same words, roughly the same length."""
    if not spoken or spoken == source:
        return False
    ratio = len(spoken) / max(1, len(source))
    if ratio < 0.5 or ratio > 2.0:
        return False
    a, b = tokens(source), tokens(spoken)
    if not a or len(a) != len(b):
        return False
    return all(overlap(x, y) >= 0.5 for x, y in zip(a, b))


def tidy(answer, original):
    s = (answer or "").strip()
    if not s:
        return original
    s = s.splitlines()[0].strip()
    if len(s) > 1 and s[0] == '"' and s[-1] == '"':
        s = s[1:-1].strip()
    if s.startswith("- "):
        s = s[2:].strip()
    return s or original


def rewrite(cli, model, source, temp, tokens_max):
    with tempfile.TemporaryDirectory() as d:
        sysf = pathlib.Path(d, "sys.txt")
        usr = pathlib.Path(d, "user.txt")
        sysf.write_text(SYSTEM_PROMPT, encoding="utf-8")
        usr.write_text(source, encoding="utf-8")
        out = subprocess.run(
            [cli, "-m", model, "-sysf", str(sysf), "-f", str(usr), "-st", "-n", str(tokens_max),
             "--temp", str(temp), "-c", "1024", "--no-warmup", "--simple-io"],
            capture_output=True, text=True, encoding="utf-8", errors="replace", timeout=900,
        )
    lines = out.stdout.splitlines()
    starts = [i for i, line in enumerate(lines) if line.startswith("> ")]
    if not starts:
        return ""
    answer = []
    for line in lines[starts[-1] + 1:]:
        if line.startswith("[ Prompt:"):
            break
        answer.append(line)
    return tidy("\n".join(answer), source)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--cli", required=True, help="path to llama-cli")
    ap.add_argument("--model", required=True, help="path to the local model file, a 7B or larger instruction model")
    ap.add_argument("--sources", default=str(ROOT / "app/resources/voice/spoken-sources.txt"))
    ap.add_argument("--i18n", default=str(ROOT / "app/resources/i18n/ar.tsv"))
    ap.add_argument("--out", default=str(ROOT / "app/resources/voice/spoken-ar.tsv"))
    ap.add_argument("--temp", default="0.2")
    ap.add_argument("--tokens", type=int, default=120)
    args = ap.parse_args()

    strings = {}
    for line in pathlib.Path(args.i18n).read_text(encoding="utf-8").splitlines():
        if "\t" in line:
            key, value = line.split("\t", 1)
            strings[key] = value.replace("\\n", "\n")

    keys = [line.strip() for line in pathlib.Path(args.sources).read_text(encoding="utf-8").splitlines()
            if line.strip() and not line.strip().startswith("#")]
    kept, dropped = [], []
    for key in keys:
        source = strings.get(key)
        if source is None:
            dropped.append((key, "no such key"))
            continue
        answer = rewrite(args.cli, args.model, source, args.temp, args.tokens)
        if plausible(source, answer):
            kept.append((source, answer))
            print(f"kept    {key}: {source} -> {answer}")
        else:
            dropped.append((key, f"not usable: {answer!r}"))
            print(f"dropped {key}: {answer!r}")

    header = [
        "# Spoken forms for the fixed sentences the application itself says.",
        "# One entry per line: the sentence as the application writes it, a tab, the sentence the voice is given.",
        "# Written by tools/gen-spoken.py from a local model, never typed by hand. A line that does not keep the",
        "# words of its source is dropped when the build loads it, so a wrong entry here cannot reach the engine.",
        f"# generated-by: {pathlib.Path(args.model).name}",
        f"# generated-on: {datetime.date.today().isoformat()}",
        f"# entries: {len(kept)} of {len(keys)} sources",
    ]
    body = [f"{source}\t{spoken}" for source, spoken in kept]
    pathlib.Path(args.out).write_text("\n".join(header + body) + "\n", encoding="utf-8")
    print(f"wrote {args.out} with {len(kept)} entries")
    for key, why in dropped:
        print(f"  left out {key}: {why}", file=sys.stderr)
    return 0


if __name__ == "__main__":
    sys.exit(main())
