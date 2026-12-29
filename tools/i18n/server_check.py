"""Contrôle des langues du serveur : chaque message écrit pour quelqu'un a sa traduction dans chaque langue.

Les messages sont repérés dans le code (backend/app) :
- le premier argument d'une erreur métier (`…Error("…")`), traduite à la sortie par le gestionnaire d'erreurs ;
- le premier argument de `tr("…")` et de `N_("…")` (voir app/core/i18n.py).

Les catalogues sont backend/app/locales/<langue>.json : {« message français » : traduction}. Une partie variable
(`{handle}`) garde son nom dans la traduction.

    python3 tools/i18n/server_check.py            # ce qui manque ; code 1 s'il manque quelque chose
    python3 tools/i18n/server_check.py --list     # tous les messages, un par ligne

L'essai backend/tests/test_i18n.py fait le même contrôle : un message ajouté sans traduction fait échouer les essais.
"""

import ast
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
APP = ROOT / "backend" / "app"
LOCALES = APP / "locales"
# Chaque langue qui a son catalogue doit être complète (une langue n'arrive que traduite en entier).
LANGUAGES = tuple(sorted(p.stem for p in LOCALES.glob("*.json")))
FIELD = re.compile(r"\{(\w*)[^{}]*\}")


def written_for_people(text: str) -> bool:
    """Une phrase (des mots et des espaces), pas un code interne (« unknown_error »)."""
    return " " in text.strip() and bool(re.search(r"[A-Za-zÀ-ÿ]", text))


def messages() -> dict[str, str]:
    """Chaque message à traduire → l'endroit où il est écrit."""
    found: dict[str, str] = {}
    for path in sorted(APP.rglob("*.py")):
        tree = ast.parse(path.read_text(encoding="utf-8"))
        for node in ast.walk(tree):
            if not isinstance(node, ast.Call) or not node.args:
                continue
            name = getattr(node.func, "id", None) or getattr(node.func, "attr", None) or ""
            first = node.args[0]
            if not (isinstance(first, ast.Constant) and isinstance(first.value, str)):
                continue
            if name in ("tr", "N_") or (name.endswith("Error") and written_for_people(first.value)):
                found.setdefault(first.value, f"{path.relative_to(ROOT)}:{node.lineno}")
    return found


def problems() -> list[str]:
    found = messages()
    out = []
    for lang in LANGUAGES:
        path = LOCALES / f"{lang}.json"
        catalog = json.loads(path.read_text(encoding="utf-8")) if path.exists() else {}
        for message, where in found.items():
            if message not in catalog or not catalog[message].strip():
                out.append(f"{lang} : sans traduction ({where}) {message!r}")
            elif set(FIELD.findall(catalog[message])) != set(FIELD.findall(message)):
                out.append(f"{lang} : parties variables différentes pour {message!r} → {catalog[message]!r}")
    return out


def main() -> None:
    if "--list" in sys.argv:
        for message in messages():
            print(message)
        return
    found = problems()
    print(f"{len(messages())} messages · {len(found)} problèmes")
    for line in found[:60]:
        print("  " + line)
    if found:
        sys.exit(1)


if __name__ == "__main__":
    main()
