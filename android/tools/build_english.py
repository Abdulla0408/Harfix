"""Builds android/app/src/main/assets/dict/en.txt: everyday English words for the keyboard, so mixed
Uzbek-English messages are not "corrected" and English words are suggested.

Source: FrequencyWords by Hermit Dave (OpenSubtitles 2018), content CC BY-SA 4.0:
https://github.com/hermitdave/FrequencyWords/blob/master/content/2018/en/en_50k.txt

    python android/tools/build_english.py path/to/en_50k.txt

Words the Uzbek dictionary already has stay Uzbek. Weights are lower than Uzbek ones of the same
rank, so an Uzbek word wins a tie. Offensive words are left out.
"""
import math
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parents[2]
DICT = ROOT / "android" / "app" / "src" / "main" / "assets" / "dict"
OUT = DICT / "en.txt"
LIMIT = 20000

BLOCK = set("""
fuck fucking fucked fucker fuckers fuckin fucks motherfucker motherfuckers shit shits shitty bullshit
bitch bitches asshole assholes ass dick dicks cock cocks pussy cunt bastard bastards whore whores slut
sluts nigger niggers nigga niggas fag fags faggot faggots retard retarded dumbass jackass prick twat
wanker goddamn goddamnit dammit horny porn penis vagina boobs tits
""".split())

# OpenSubtitles splits contractions ("don" "t"): the common ones, written whole.
CONTRACTIONS = """don't i'm it's can't won't didn't doesn't isn't aren't wasn't weren't couldn't
shouldn't wouldn't haven't hasn't i'll you'll we'll i've you've we've you're we're they're that's
what's let's there's he's she's who's i'd you'd""".split()

WORD = re.compile(r"^[a-z]+(?:'[a-z]+)?$")


def uzbek_keys():
    keys = set()
    for name in ("uz.txt", "uz-extra.txt"):
        for line in (DICT / name).read_text(encoding="utf-8").splitlines():
            if not line or line.startswith("#") or "\t" not in line:
                continue
            word = line.split("\t", 1)[0].replace("ʼ", "'")
            if not word[:1].isupper():  # names and titles (London, "Love") do not hide English words
                keys.add(word)
    return keys


def main(src):
    uz = uzbek_keys()
    rows = []
    rank = 0
    for line in pathlib.Path(src).read_text(encoding="utf-8").splitlines():
        parts = line.split()
        if len(parts) != 2:
            continue
        word = parts[0].replace("’", "'")
        rank += 1
        if not WORD.match(word) or word in BLOCK:
            continue
        if len(word) < 2 and word not in ("a", "i"):
            continue
        if word in uz:
            continue
        weight = max(30, round(150 - 25 * math.log10(rank)))
        rows.append((word, weight))
        if len(rows) >= LIMIT:
            break
    have = {w for w, _ in rows}
    rows += [(w, 90) for w in CONTRACTIONS if w not in have]
    OUT.write_text(
        "# Harfix: everyday English words (FrequencyWords by Hermit Dave, OpenSubtitles 2018, CC BY-SA 4.0).\n"
        "# android/tools/build_english.py makes this file.\n"
        + "".join(f"{w}\t{n}\n" for w, n in rows),
        encoding="utf-8",
        newline="\n",
    )
    print(f"{len(rows)} words -> {OUT}")


if __name__ == "__main__":
    main(sys.argv[1])
