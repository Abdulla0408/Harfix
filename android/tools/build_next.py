"""Converts android/tools/next_words.txt (old Latin) to the new alphabet:
android/app/src/main/assets/dict/uz-next.txt ("first<TAB>second<TAB>weight"), the keyboard's
built-in next-word pairs.

    python android/tools/build_next.py
"""
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "core"))
from yangi_alifbo import convert_to  # noqa: E402

SRC = ROOT / "android" / "tools" / "next_words.txt"
OUT = ROOT / "android" / "app" / "src" / "main" / "assets" / "dict" / "uz-next.txt"


def new(word):
    return convert_to(word.replace("'", "ʻ"), "new").lower().replace("ʼ", "'")


rows = []
for line in SRC.read_text(encoding="utf-8").splitlines():
    line = line.strip()
    if not line or line.startswith("#"):
        continue
    parts = line.split()
    weight = int(parts[2]) if len(parts) > 2 else 150
    rows.append((new(parts[0]), new(parts[1]), weight))
OUT.write_text("# Harfix: next-word pairs (android/tools/next_words.txt, CC0).\n"
               + "".join(f"{a}\t{b}\t{n}\n" for a, b, n in rows), encoding="utf-8", newline="\n")
print(f"{len(rows)} pairs -> {OUT}")
