"""Builds android/app/src/main/assets/emoji.txt for the keyboard's emoji panel from the Unicode
emoji list (emoji-test.txt, https://unicode.org/Public/emoji/15.1/emoji-test.txt; Unicode License).

Groups in the order Telegram's emoji panel shows them: smileys and people, animals and nature,
food and drink, activity, travel and places, objects, symbols, flags. Each emoji once, without
skin-tone variants (the phone's font decides what it can draw).

    python android/tools/build_emoji.py path/to/emoji-test.txt
"""
import pathlib
import sys

OUT = pathlib.Path(__file__).resolve().parents[1] / "app" / "src" / "main" / "assets" / "emoji.txt"
ORDER = [
    ("smileys", ["Smileys & Emotion", "People & Body"]),
    ("animals", ["Animals & Nature"]),
    ("food", ["Food & Drink"]),
    ("activity", ["Activities"]),
    ("travel", ["Travel & Places"]),
    ("objects", ["Objects"]),
    ("symbols", ["Symbols"]),
    ("flags", ["Flags"]),
]
TONES = {chr(c) for c in range(0x1F3FB, 0x1F400)}


def main(src):
    groups = {}
    group = None
    for line in pathlib.Path(src).read_text(encoding="utf-8").splitlines():
        if line.startswith("# group:"):
            group = line.split(":", 1)[1].strip()
            continue
        if not line or line.startswith("#") or "; fully-qualified" not in line:
            continue
        emoji = line.split("#", 1)[1].strip().split(" ", 1)[0]
        if any(ch in TONES for ch in emoji):
            continue
        groups.setdefault(group, []).append(emoji)
    rows = []
    for name, parts in ORDER:
        items = [e for p in parts for e in groups.get(p, [])]
        rows.append(name + "\t" + " ".join(items))
    OUT.write_text("# Unicode emoji 15.1 (emoji-test.txt), in Telegram's group order. android/tools/build_emoji.py\n"
                   + "\n".join(rows) + "\n", encoding="utf-8", newline="\n")
    print({n: len(r.split("\t")[1].split(" ")) for n, r in zip([o[0] for o in ORDER], rows)}, "->", OUT)


if __name__ == "__main__":
    main(sys.argv[1])
