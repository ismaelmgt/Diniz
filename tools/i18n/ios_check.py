"""Contrôle des langues de l'app iPhone, à lancer après une compilation (Xcode ou xcodebuild).

Il vérifie quatre choses, pour que chaque nouveau texte soit traduit sans risque :
1. aucun texte français affiché n'est écrit de façon intraduisible (voir scan_swift.py) ;
2. chaque phrase traduisible de l'app (extraite par Xcode à la compilation) est dans App/Localizable.xcstrings ;
3. chacune y a sa traduction dans toutes les langues de l'app ;
4. aucune traduction ne décale les valeurs de sa phrase (l'app planterait en l'affichant).

    python3 tools/i18n/ios_check.py                      # cherche la dernière compilation dans DerivedData
    python3 tools/i18n/ios_check.py --derived <dossier>  # ou celle-ci (…/Build/Intermediates.noindex)
    python3 tools/i18n/ios_check.py --add-missing        # ajoute au catalogue les phrases nouvelles, à traduire
    python3 tools/i18n/ios_check.py --prune              # retire du catalogue les phrases que l'app n'utilise plus

Sort en erreur (code 1) s'il manque quelque chose : à lancer avec les autres vérifications.
"""

import argparse
import json
import re
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
from scan_swift import literals, looks_displayed

ROOT = Path(__file__).resolve().parents[2]
IOS = ROOT / "ios"
CATALOG = IOS / "App" / "Localizable.xcstrings"
SPEC = re.compile(r"%(\d+\$)?(lld|ld|d|@|f|\.\d+f|lf|%)")
# Les arguments qui prennent un nom technique (« subdirectory: "Fonts" ») : surtout pas String(localized:), qui le
# traduirait (« Schriftarten ») et casserait le chargement.
TECHNICAL_ARGUMENT = re.compile(
    r"(subdirectory|forResource|forResourcesWithExtension|withExtension|ofType|named|systemName|systemImage|forKey|"
    r"identifier|suiteName|withName):\s*$"
)


def latest_build() -> Path:
    found = sorted(
        Path.home().glob("Library/Developer/Xcode/DerivedData/DINIZ-*/Build/Intermediates.noindex"),
        key=lambda p: p.stat().st_mtime,
    )
    if not found:
        sys.exit("Aucune compilation de DINIZ trouvée : compile l'app, ou passe --derived.")
    return found[-1]


def extracted(derived: Path) -> tuple[dict[str, set[str]], set[tuple[str, int, int]]]:
    keys: dict[str, set[str]] = {}
    places: set[tuple[str, int, int]] = set()
    for f in derived.rglob("*.stringsdata"):
        if "Debug-iphonesimulator" not in str(f) and "Debug-iphoneos" not in str(f):
            continue
        data = json.loads(f.read_text())
        source = data.get("source", "")
        # Un fichier supprimé du projet laisse ses traces de compilation : ses phrases ne sont plus dans l'app.
        if str(IOS) not in source or not Path(source).exists():
            continue
        for entries in data.get("tables", {}).values():
            for e in entries:
                loc = e.get("location", {})
                places.add((source, loc.get("startingLine", 0), loc.get("startingColumn", 0)))
                keys.setdefault(e["key"], set()).add(Path(source).name)
    return keys, places


def untranslatable(places: set[tuple[str, int, int]]) -> list[str]:
    found = []
    for path in sorted(IOS.rglob("*.swift")):
        s = str(path)
        if "/.build/" in s or "/build/" in s or "/Tests/" in s or "/DinizNetwork/" in s:
            continue
        source = path.read_text()
        for line, col, start, _end, text, _multi in literals(source):
            if (s, line, col) in places or not looks_displayed(text):
                continue
            before = source[max(0, start - 120) : start]
            if re.search(r"(String\(localized:|LocalizedStringKey\(|LocalizationValue\(|defaultValue:)\s*$", before):
                continue
            if re.search(r"(^|\n)\s*case\s+[^\n]*\b\w+`?\s*=\s*$", before):
                continue  # valeur brute d'enum : son libellé affiché passe par une propriété traduisible
            if re.search(TECHNICAL_ARGUMENT, before):
                continue  # un nom de dossier, de ressource, de clé : il ne s'affiche pas et ne se traduit jamais
            found.append(f"{path.relative_to(ROOT)}:{line}  {text[:70]}")
    return found


def translated_names() -> list[str]:
    """Un nom technique passé par la traduction (« subdirectory: String(localized: "Fonts") ») : traduit, il casse."""
    found = []
    for path in sorted(IOS.rglob("*.swift")):
        if "/.build/" in str(path) or "/build/" in str(path):
            continue
        for number, line in enumerate(path.read_text().splitlines(), 1):
            if re.search(TECHNICAL_ARGUMENT.pattern.rstrip("$") + r"String\(localized:", line):
                found.append(f"{path.relative_to(ROOT)}:{number}  nom technique traduit : {line.strip()[:70]}")
    return found


VALUE = re.compile(r"%(?:(\d+)\$)?(lld|ld|d|@|f|\.\d+f|lf)")


def shifted(strings: dict) -> list[str]:
    """Une traduction dont les valeurs ne tombent plus sur celles de la phrase : l'app planterait en l'affichant.

    Sans numéros, chaque valeur prend la suivante dans l'ordre de la phrase. Une forme qui en saute une au milieu
    (« %@ ועוד אחד · %@ » pour « %@ et %lld autres · %@ ») lit alors un nombre comme un texte, et l'app plante.
    Il faut numéroter (« %1$@ … %3$@ ») : sauter une valeur numérotée ne pose pas de problème."""
    found = []
    for key, entry in strings.items():
        wanted = [m.group(2) for m in VALUE.finditer(key.replace("%%", ""))]
        if not wanted:
            continue
        for lang, unit in entry.get("localizations", {}).items():
            if "stringUnit" in unit:
                forms = {"": unit["stringUnit"]["value"]}
            else:
                forms = {f: v["stringUnit"]["value"] for f, v in unit.get("variations", {}).get("plural", {}).items()}
            for form, value in forms.items():
                got = [(m.group(1), m.group(2)) for m in VALUE.finditer(value.replace("%%", ""))]
                numbers = [(int(n), t) for n, t in got if n]
                if numbers:
                    ok = len(numbers) == len(got) and all(n <= len(wanted) and wanted[n - 1] == t for n, t in numbers)
                else:
                    ok = [t for _, t in got] == wanted[: len(got)]
                if not ok:
                    found.append(f"{lang}{'.' + form if form else ''} : {key!r} → {value!r}")
    return found


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--derived", type=Path)
    ap.add_argument("--add-missing", action="store_true")
    ap.add_argument("--prune", action="store_true", help="retirer les phrases que l'app n'utilise plus")
    a = ap.parse_args()
    keys, places = extracted(a.derived or latest_build())
    catalog = json.loads(CATALOG.read_text())
    strings = catalog["strings"]
    # Chaque langue présente dans le catalogue doit y être complète (le français est la langue source).
    langs = sorted({lang for v in strings.values() for lang in v.get("localizations", {})} - {"fr"})
    words = {k for k in keys if re.search(r"[A-Za-zÀ-ÿ]", SPEC.sub("", k))}
    missing = sorted(k for k in words if k not in strings)
    untranslated = sorted(
        (k, lang)
        for k in words
        if k in strings and strings[k].get("shouldTranslate", True)
        for lang in langs
        if lang not in strings[k].get("localizations", {})
    )
    loose = untranslatable(places) + translated_names()
    # Une phrase du catalogue que l'app n'emploie plus (réécrite, retirée) : elle coûterait des traductions pour rien.
    unused = sorted(k for k in strings if k not in keys)
    if a.prune and unused:
        for k in unused:
            del strings[k]
        CATALOG.write_text(json.dumps(catalog, ensure_ascii=False, indent=2, sort_keys=True) + "\n")
        print(f"{len(unused)} phrases que l'app n'utilise plus, retirées du catalogue :")
        for k in unused:
            print(f"  RETIRÉE      {k!r}")
        unused = []
    if a.add_missing and missing:
        for k in missing:
            strings[k] = {"localizations": {}}
        CATALOG.write_text(json.dumps(catalog, ensure_ascii=False, indent=2, sort_keys=True) + "\n")
        print(f"{len(missing)} phrases ajoutées au catalogue, à traduire.")
    print(
        f"{len(keys)} phrases dans l'app · {len(missing)} absentes du catalogue · "
        f"{len({k for k, _ in untranslated})} sans toutes leurs traductions · {len(loose)} textes intraduisibles · "
        f"{len(unused)} inutilisées"
    )
    for k in unused[:40]:
        print(f"  INUTILISÉE   {k!r}  (--prune pour la retirer)")
    for k in missing[:40]:
        print(f"  ABSENTE      {k!r}")
    for k, lang in untranslated[:40]:
        print(f"  À TRADUIRE   {lang} : {k!r}")
    for line in loose[:40]:
        print(f"  INTRADUISIBLE {line}")
    wrong = shifted(strings)
    for line in wrong[:40]:
        print(f"  DÉCALÉE      {line}  (numérote les valeurs : %1$@, %2$lld…)")
    if (missing and not a.add_missing) or untranslated or loose or wrong:
        sys.exit(1)


if __name__ == "__main__":
    main()
