#!/usr/bin/env python3
"""La liste des émojis du panneau de réactions de la messagerie, tirée de la liste officielle d'Unicode.

Usage : python3 -I tools/gen_emojis.py <emoji-test.txt>
  (fichier publié par Unicode : https://unicode.org/Public/emoji/latest/emoji-test.txt, à télécharger à part)

Écrit le même fichier pour les deux apps :
  ios/Packages/Features/MessagesFeature/Sources/MessagesFeature/Resources/emojis.json
  android/feature/messages/src/main/assets/emojis.json

Format : {"unicode": "18.0", "groups": [{"id": "smileys", "emojis": [{"e": "👋", "v": 0.6, "t": [5 teintes], "tv": 1.0}]}]}
- seulement les formes complètes (« fully-qualified ») ; le groupe « Component » (teintes, cheveux seuls) est écarté ;
- « t » : les cinq teintes de peau, de la plus claire à la plus foncée, quand l'émoji les a toutes (une seule teinte pour
  tout l'émoji ; les mélanges, comme deux personnes de teintes différentes, sont écartés) ; « tv » : la version d'Unicode
  la plus récente parmi elles ;
- « v » : la version d'Unicode de l'émoji, pour n'afficher que ce que le téléphone sait dessiner.
"""

import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
OUTPUTS = [
    ROOT / "ios/Packages/Features/MessagesFeature/Sources/MessagesFeature/Resources/emojis.json",
    ROOT / "android/feature/messages/src/main/assets/emojis.json",
]
GROUPS = {
    "Smileys & Emotion": "smileys",
    "People & Body": "people",
    "Animals & Nature": "nature",
    "Food & Drink": "food",
    "Travel & Places": "travel",
    "Activities": "activities",
    "Objects": "objects",
    "Symbols": "symbols",
    "Flags": "flags",
}
TONES = ["light skin tone", "medium-light skin tone", "medium skin tone", "medium-dark skin tone", "dark skin tone"]
LINE = re.compile(r"^([0-9A-F ]+?)\s*;\s*fully-qualified\s*#\s*(\S+)\s+E(\d+\.\d+)\s+(.+)$")


def main(source: Path) -> None:
    text = source.read_text(encoding="utf-8")
    version = re.search(r"^# Version: (\S+)", text, re.M)
    groups: list[dict] = []
    current: dict | None = None
    by_key: dict[tuple[str, str], dict] = {}
    for raw in text.splitlines():
        if raw.startswith("# group:"):
            name = raw.split(":", 1)[1].strip()
            current = {"id": GROUPS[name], "emojis": []} if name in GROUPS else None
            if current is not None:
                groups.append(current)
            continue
        if current is None:
            continue
        match = LINE.match(raw)
        if not match:
            continue
        codes, emoji, emoji_version, name = match.groups()
        expected = "".join(chr(int(code, 16)) for code in codes.split())
        if expected != emoji:
            raise SystemExit(f"ligne incohérente : {raw}")
        base, _, qualifiers = name.partition(": ")
        parts = [q.strip() for q in qualifiers.split(",")] if qualifiers else []
        tones = [q for q in parts if q.endswith("skin tone")]
        others = [q for q in parts if not q.endswith("skin tone")]
        key = (current["id"], base + ": " + ", ".join(others))
        if not tones:
            entry = {"e": emoji, "v": float(emoji_version)}
            by_key[key] = entry
            current["emojis"].append(entry)
            continue
        if len(set(tones)) != 1 or key not in by_key:
            continue  # teintes mélangées, ou sans forme de base : écarté
        entry = by_key[key]
        entry.setdefault("_tones", {})[tones[0]] = (emoji, float(emoji_version))
    for group in groups:
        for entry in group["emojis"]:
            found = entry.pop("_tones", {})
            if all(tone in found for tone in TONES):
                entry["t"] = [found[tone][0] for tone in TONES]
                entry["tv"] = max(found[tone][1] for tone in TONES)
    data = {"unicode": version.group(1) if version else "", "groups": groups}
    payload = json.dumps(data, ensure_ascii=False, separators=(",", ":")) + "\n"
    for output in OUTPUTS:
        output.parent.mkdir(parents=True, exist_ok=True)
        output.write_text(payload, encoding="utf-8")
    count = sum(len(g["emojis"]) for g in groups)
    toned = sum(1 for g in groups for e in g["emojis"] if "t" in e)
    print(f"Unicode {data['unicode']} : {count} émojis, dont {toned} avec les cinq teintes ; {len(payload) // 1024} Ko")


if __name__ == "__main__":
    if len(sys.argv) != 2:
        raise SystemExit(__doc__)
    main(Path(sys.argv[1]))
