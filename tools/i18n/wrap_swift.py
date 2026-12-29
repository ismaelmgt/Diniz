"""Enveloppe dans String(localized:) les textes français repérés par scan_swift.py, sauf là où Swift exige un littéral
(valeur brute d'un enum, motif de `case`, comparaison, attribut) ou là où le texte n'est pas affiché (journal).

    python3 wrap_swift.py <scan.json>        → réécrit les fichiers, affiche ce qui a été laissé de côté
"""

import json
import re
import sys
from collections import defaultdict
from pathlib import Path

BEFORE_SKIP = [
    (re.compile(r"(^|\n)\s*case\s+[^\n]*\b\w+`?\s*=\s*$"), "valeur brute d'enum"),
    (re.compile(r"(^|\n)\s*case\s+(\"[^\"]*\"\s*,\s*)*$"), "motif de case"),
    (re.compile(r"(==|!=|~=)\s*$"), "comparaison"),
    (re.compile(r"@\w+\(\s*$"), "attribut"),
    (
        re.compile(r"(print|debugPrint|fatalError|assertionFailure|preconditionFailure|precondition|assert)\(\s*$"),
        "journal",
    ),
    (re.compile(r"(logger|log|Logger)\.\w+\(\s*$"), "journal"),
    (re.compile(r"verbatim:\s*$"), "verbatim"),
    (re.compile(r"String\(localized:\s*$"), "déjà traduisible"),
]
AFTER_SKIP = [(re.compile(r"^\s*(==|!=)"), "comparaison")]


def main() -> None:
    scan = json.loads(Path(sys.argv[1]).read_text())
    by_file = defaultdict(list)
    for item in scan["unlocalized"]:
        by_file[item["file"]].append(item)
    wrapped, skipped = 0, []
    for file, items in by_file.items():
        path = Path(file)
        source = path.read_text()
        for item in sorted(items, key=lambda x: x["start"], reverse=True):
            start, end = item["start"], item["end"]
            before = source[max(0, start - 120) : start]
            after = source[end : end + 20]
            reason = next((why for rx, why in BEFORE_SKIP if rx.search(before)), None)
            reason = reason or next((why for rx, why in AFTER_SKIP if rx.search(after)), None)
            if reason:
                skipped.append(f"{path.name}:{item['line']} [{reason}] {item['text'][:70]}")
                continue
            source = source[:start] + "String(localized: " + source[start:end] + ")" + source[end:]
            wrapped += 1
        path.write_text(source)
    print(f"{wrapped} textes rendus traduisibles, {len(skipped)} laissés de côté")
    for line in skipped:
        print("  " + line)


if __name__ == "__main__":
    main()
