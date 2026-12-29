#!/usr/bin/env python3
"""Exporte le contrat d'API (code-first, ADR 0001) dans api/openapi.json.

Deux contrats : api/openapi.json, celui des apps publiques (iPhone et Android en génèrent leur client), sans les routes
de l'équipe de modération (marquées `x-diniz-equipe`) ; api/openapi-moniteur.json, le contrat entier, pour le moniteur.

Usage (depuis backend/) : uv run python ../tools/export_openapi.py [--check]
  --check : échoue si api/openapi.json n'est pas à jour (utilisé par la CI).
"""
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "backend"))

from app.core.config import Settings  # noqa: E402
from app.core.db import Database  # noqa: E402
from app.main import create_app  # noqa: E402

OUT = ROOT / "api" / "openapi.json"
TEAM_OUT = ROOT / "api" / "openapi-moniteur.json"
# Copie lue par le plugin swift-openapi-generator (il ne lit que les fichiers du module).
IOS_COPY = ROOT / "ios/Packages/DinizNetwork/Sources/DinizNetwork/openapi.json"


def _refs(node: object) -> set[str]:
    """Les schémas nommés qu'un morceau du contrat désigne (« #/components/schemas/X »)."""
    if isinstance(node, dict):
        found = {node["$ref"].rsplit("/", 1)[-1]} if isinstance(node.get("$ref"), str) else set()
        for value in node.values():
            found |= _refs(value)
        return found
    if isinstance(node, list):
        return set().union(*(_refs(v) for v in node)) if node else set()
    return set()


def public(spec: dict) -> dict:
    """Le contrat sans les routes de l'équipe, ni les schémas qu'elles seules utilisaient."""
    spec = json.loads(json.dumps(spec))
    for path in list(spec["paths"]):
        item = spec["paths"][path]
        for method in [m for m, op in item.items() if isinstance(op, dict) and op.get("x-diniz-equipe")]:
            del item[method]
        if not item:
            del spec["paths"][path]
    schemas = spec.get("components", {}).get("schemas", {})
    kept, todo = set(), _refs(spec["paths"])
    while todo:
        name = todo.pop()
        if name not in kept and name in schemas:
            kept.add(name)
            todo |= _refs(schemas[name])
    for name in list(schemas):
        if name not in kept:
            del schemas[name]
    return spec


def _text(spec: dict) -> str:
    return json.dumps(spec, indent=2, ensure_ascii=False, sort_keys=True) + "\n"


def main() -> int:
    app = create_app(Settings(environment="export"), Database("sqlite+aiosqlite:///:memory:"))
    full = app.openapi()
    shared = _text(public(full))
    contents = {OUT: shared, IOS_COPY: shared, TEAM_OUT: _text(full)}
    if "--check" in sys.argv:
        stale = [t for t, c in contents.items() if not t.exists() or t.read_text(encoding="utf-8") != c]
        for t in stale:
            print(f"{t.relative_to(ROOT)} n'est pas à jour : lancer tools/export_openapi.py")
        return 1 if stale else 0
    for t, c in contents.items():
        t.parent.mkdir(parents=True, exist_ok=True)
        t.write_text(c, encoding="utf-8")
    shown = f"{OUT.relative_to(ROOT)} ({len(public(full)['paths'])} routes)"
    print(f"écrit : {shown}, {TEAM_OUT.relative_to(ROOT)} ({len(full['paths'])})")
    return 0


if __name__ == "__main__":
    sys.exit(main())
