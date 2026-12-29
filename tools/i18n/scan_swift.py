"""Repère, dans les sources Swift de l'app, les textes français que la compilation n'a pas reconnus comme traduisibles.

Xcode note, dans des fichiers .stringsdata, chaque texte traduisible (Text("…"), Button("…"), String(localized:)…) et sa
position. Tout autre littéral qui ressemble à une phrase française est un texte affiché sans traduction possible (passé
à un composant maison, rendu par une propriété…) : à envelopper dans String(localized:).

    python3 scan_swift.py <dossier ios> <dossier DerivedData> <sortie.json>
"""

import json
import re
import sys
from pathlib import Path

FRENCH = re.compile(r"[a-zàâçéèêëîïôûùüÿœæ]", re.I)
ACCENTS = re.compile(r"[àâçéèêëîïôûùüÿœæÀÂÇÉÈÊËÎÏÔÛÙÜŸŒÆ]")
IDENTIFIER = re.compile(r"^[A-Za-z0-9_.:/#%+-]*$")  # clés, symboles SF, chemins, formats


def literals(source: str):
    """Les littéraux chaîne d'un fichier Swift : (ligne, colonne du guillemet ouvrant, texte brut, multiligne)."""
    i, line, col, n = 0, 1, 1, len(source)

    def advance(k: int) -> None:
        nonlocal i, line, col
        for _ in range(k):
            if source[i] == "\n":
                line, col = line + 1, 1
            else:
                col += 1
            i += 1

    while i < n:
        c = source[i]
        if source.startswith("//", i):
            while i < n and source[i] != "\n":
                advance(1)
            continue
        if source.startswith("/*", i):
            depth = 0
            while i < n:
                if source.startswith("/*", i):
                    depth += 1
                    advance(2)
                elif source.startswith("*/", i):
                    depth -= 1
                    advance(2)
                    if depth == 0:
                        break
                else:
                    advance(1)
            continue
        if c == "#" and i + 1 < n and source[i + 1] in '#"':
            # Chaîne brute #"…"# : rarement du texte affiché ; on la saute.
            hashes = 0
            while i < n and source[i] == "#":
                hashes += 1
                advance(1)
            if i < n and source[i] == '"':
                end = '"' + "#" * hashes
                advance(1)
                while i < n and not source.startswith(end, i):
                    advance(1)
                advance(len(end))
            continue
        if c == '"':
            start_line, start_col, start_index = line, col, i
            multiline = source.startswith('"""', i)
            advance(3 if multiline else 1)
            text, depth = [], 0
            while i < n:
                if source[i] == "\\" and i + 1 < n and source[i + 1] == "(":
                    # Interpolation : on garde son texte tel quel, chaînes imbriquées comprises.
                    text.append("\\(")
                    advance(2)
                    depth = 1
                    while i < n and depth:
                        ch = source[i]
                        if ch == '"':
                            text.append(ch)
                            advance(1)
                            while i < n and source[i] != '"':
                                if source[i] == "\\":
                                    text.append(source[i])
                                    advance(1)
                                text.append(source[i])
                                advance(1)
                            text.append('"')
                            advance(1)
                            continue
                        depth += ch == "("
                        depth -= ch == ")"
                        text.append(ch)
                        advance(1)
                    continue
                if source[i] == "\\":
                    text.append(source[i : i + 2])
                    advance(2)
                    continue
                if multiline and source.startswith('"""', i):
                    advance(3)
                    break
                if not multiline and source[i] == '"':
                    advance(1)
                    break
                text.append(source[i])
                advance(1)
            yield start_line, start_col, start_index, i, "".join(text), multiline
            continue
        advance(1)


# Des mots en capitales qui ne s'affichent pas : méthodes HTTP, formats, sigles.
TECHNICAL = {
    "GET",
    "POST",
    "PUT",
    "PATCH",
    "DELETE",
    "HEAD",
    "JPEG",
    "PNG",
    "HEIC",
    "MP4",
    "MOV",
    "AAC",
    "PDF",
    "CSV",
    "JSON",
    "HTTP",
    "HTTPS",
    "URL",
    "UTF",
    "API",
    "UTC",
    "GMT",
    "ISO",
    "DINIZ",
    "Diniz",
    "SIRET",
}


def looks_displayed(text: str) -> bool:
    plain = re.sub(r"\\\([^)]*\)", "", text).strip()
    if len(plain) < 2 or not FRENCH.search(plain):
        return False
    if re.fullmatch(r"[A-ZÀ-Ý][a-zà-ÿ]+", plain):
        return True  # un mot seul, en capitale puis minuscules : une étiquette (« Clair », « Jamais »)
    if re.fullmatch(r"[A-ZÀ-Ý][A-ZÀ-Ý '\u2019·&-]{2,}", plain) and plain not in TECHNICAL:
        return True  # un titre de rubrique en capitales (« COMPTE », « STOCKAGE »)
    if re.search(r"\\\([^)]*\)[\s\u00a0]+[a-zà-ÿ]{3,}|[a-zà-ÿ]{3,}[\s\u00a0]+\\\(", text):
        return True  # une valeur et un mot (« \\(n) photos ») : du texte, même d'un seul mot
    if IDENTIFIER.match(plain) and not ACCENTS.search(plain):
        return False  # un identifiant, une clé, un nom de symbole
    if plain.startswith(("http", "diniz.", "app.diniz", "/v1", "#")):
        return False
    return bool(" " in plain or ACCENTS.search(plain) or (plain[0].isupper() and plain[1:2].islower()))


def main() -> None:
    ios, derived, out = Path(sys.argv[1]), Path(sys.argv[2]), Path(sys.argv[3])
    extracted: set[tuple[str, int, int]] = set()
    keys: dict[str, list[str]] = {}
    for f in derived.rglob("*.stringsdata"):
        if "Debug-iphonesimulator" not in str(f) or "/arm64/" not in str(f):
            continue
        data = json.loads(f.read_text())
        source = data.get("source", "")
        if "/DINIZ/ios/" not in source:
            continue
        for entries in data.get("tables", {}).values():
            for e in entries:
                loc = e.get("location", {})
                extracted.add((source, loc.get("startingLine", 0), loc.get("startingColumn", 0)))
                keys.setdefault(e["key"], []).append(f"{Path(source).name}:{loc.get('startingLine', 0)}")
    found = []
    for path in sorted(ios.rglob("*.swift")):
        s = str(path)
        if "/.build/" in s or "/build/" in s or "/Tests/" in s or "DinizNetwork/Sources/DinizNetwork/Generated" in s:
            continue
        source = path.read_text()
        for line, col, start, end, text, multiline in literals(source):
            if (s, line, col) in extracted or not looks_displayed(text):
                continue
            before = source[max(0, start - 40) : start]
            if re.search(r"(String\(localized:|LocalizedStringKey\(|LocalizationValue\()\s*$", before):
                continue  # déjà traduisible
            found.append(
                {"file": s, "line": line, "col": col, "start": start, "end": end, "text": text, "multiline": multiline}
            )
    out.write_text(json.dumps({"keys": keys, "unlocalized": found}, ensure_ascii=False, indent=1))
    print(f"{len(keys)} textes déjà traduisibles, {len(found)} littéraux à examiner")


if __name__ == "__main__":
    main()
