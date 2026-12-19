#!/usr/bin/env python3
"""Build compact completion lists from the bundled Hunspell sources."""
import gzip
import re
from collections import defaultdict
from pathlib import Path
import unicodedata

ROOT = Path(__file__).resolve().parent.parent
WORD = re.compile(r"[^\W\d_]+(?:'[^\W\d_]+)?\Z")
PT_ENDINGS = set(
    "0 ndo mos u s es is ões ães ãos a o as os am em ei ou eu iu ão ando endo indo "
    "ava avam iam ia iais andas endes imos emos amos ada ado ido ida "
    "este iste aste eram iram aram ais eis aria eria iria asse esse isse "
    "aram ermos armos irmos arei erei irei ário".split()
)

def fold(word):
    return "".join(c for c in unicodedata.normalize("NFD", word)
                   if unicodedata.category(c) != "Mn")

def write_language(language):
    rules = defaultdict(list)
    ignored = set()
    hidden = set()
    aff = ROOT / "dictionaries" / f"{language}.aff"
    for line in aff.read_text(encoding="utf-8-sig").splitlines():
        fields = line.split()
        if len(fields) == 2 and fields[0] in {"FORBIDDENWORD", "ONLYINCOMPOUND", "NEEDAFFIX"}:
            ignored.add(fields[1])
        if len(fields) == 2 and fields[0] in {"NOSUGGEST", "WARN"}:
            hidden.add(fields[1])
        if len(fields) < 5 or fields[0] not in {"PFX", "SFX"}:
            continue
        kind, flag, strip, add, condition = fields[:5]
        add = add.split("/")[0]
        if language == "pt_BR" and kind == "SFX" and add not in PT_ENDINGS:
            continue
        strip = "" if strip == "0" else strip
        add = "" if add == "0" else add
        prefix = kind == "PFX"
        pattern = re.compile("^" + condition if prefix else condition + "$")
        rules[flag].append((prefix, strip, add, pattern))

    words = {}
    blocked = set()
    source = ROOT / "dictionaries" / f"{language}.dic"
    with source.open(encoding="utf-8-sig") as stream:
        next(stream)
        for line in stream:
            fields = line.strip().split()
            if not fields:
                continue
            raw, _, flags = fields[0].partition("/")
            original = raw.replace("’", "'")
            word = unicodedata.normalize("NFC", original).lower()
            if hidden.intersection(flags) or ignored.intersection(flags):
                blocked.add(word)
                continue
            if not WORD.fullmatch(word) or len(word) > 24 or (len(word) == 1 and original.isupper()):
                continue
            words[word] = max(words.get(word, 0), 3 if word == original else 1)
            for flag in flags:
                for prefix, strip, add, pattern in rules.get(flag, ()):
                    if not pattern.search(word):
                        continue
                    if prefix and word.startswith(strip):
                        form = add + word[len(strip):]
                    elif not prefix and word.endswith(strip):
                        form = (word[:-len(strip)] if strip else word) + add
                    else:
                        continue
                    if len(form) <= 18 and WORD.fullmatch(form):
                        words.setdefault(form, 1)
    entries = sorted((fold(word), word, weight) for word, weight in words.items()
                     if word not in blocked)
    output = ROOT / "assets" / "dictionaries" / f"{language}.tsv.gz"
    with output.open("wb") as raw, gzip.GzipFile(filename="", fileobj=raw, mode="wb", mtime=0) as gz:
        for plain, word, weight in entries:
            gz.write(f"{plain}\t{word}\t{weight}\n".encode())
    print(f"{language}: {len(entries):,} entries")

for code in ("pt_BR", "en_US"):
    write_language(code)
