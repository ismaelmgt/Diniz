"""Inscrit l'application chez Openverse et range sa clé dans `backend/.env` (jamais affichée).

    OPENVERSE_EMAIL="ton@adresse" python3 tools/openverse_inscription.py

L'adresse sert seulement à Openverse, qui y envoie un lien de vérification : la clé ne marche qu'une fois ce lien
cliqué. Sans clé, la bibliothèque libre est limitée à 20 recherches par minute et 200 par jour.
"""

import json
import os
import sys
import urllib.error
import urllib.request
from pathlib import Path

REGISTER = "https://api.openverse.org/v1/auth_tokens/register/"
ENV = Path(__file__).resolve().parent.parent / "backend" / ".env"
NAMES = ("DINIZ", "DINIZ App", "DINIZ Musique libre")
DESCRIPTION = "Bibliotheque de musique libre (CC0, CC BY, domaine public) pour une app de creation"


def register(name: str, email: str) -> tuple[int, dict]:
    body = json.dumps({"name": name, "description": DESCRIPTION, "email": email}).encode()
    request = urllib.request.Request(REGISTER, data=body, headers={"Content-Type": "application/json", "User-Agent": "DINIZ/1.0"})
    try:
        with urllib.request.urlopen(request, timeout=30) as response:
            return response.status, json.loads(response.read().decode())
    except urllib.error.HTTPError as error:
        return error.code, json.loads(error.read().decode() or "{}")


def save(client_id: str, secret: str) -> None:
    kept = []
    if ENV.exists():
        kept = [
            line for line in ENV.read_text().splitlines()
            if not line.startswith(("DINIZ_OPENVERSE_CLIENT_ID=", "DINIZ_OPENVERSE_CLIENT_SECRET="))
        ]
    ENV.write_text("\n".join([*kept, f"DINIZ_OPENVERSE_CLIENT_ID={client_id}", f"DINIZ_OPENVERSE_CLIENT_SECRET={secret}"]) + "\n")
    ENV.chmod(0o600)


def main() -> int:
    email = os.environ.get("OPENVERSE_EMAIL", "").strip()
    if "@" not in email and sys.stdin.isatty():
        email = input("Ton adresse e-mail (Openverse y enverra un lien à cliquer) : ").strip()
    if "@" not in email:
        print('Indique ton adresse : OPENVERSE_EMAIL="ton@adresse" python3 tools/openverse_inscription.py')
        return 1
    for name in NAMES:
        status, data = register(name, email)
        if status in (200, 201) and data.get("client_id") and data.get("client_secret"):
            save(data["client_id"], data["client_secret"])
            print(f"Inscrit sous le nom « {data.get('name', name)} ». Clé rangée dans backend/.env (non affichée).")
            print("Dernière étape : clique sur le lien de vérification qu'Openverse vient de t'envoyer par e-mail.")
            return 0
        problems = {k: v for k, v in data.items() if k != "client_secret"}
        print(f"Refus pour « {name} » ({status}) : {problems}")
    print("L'inscription n'a pas abouti : lis le message ci-dessus.")
    return 1


if __name__ == "__main__":
    sys.exit(main())
