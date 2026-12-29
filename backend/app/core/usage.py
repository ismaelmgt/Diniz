"""Ce que Diniz consomme des services payés à l'usage (Sightengine…), compté par Diniz lui-même, jour par jour (UTC).

Le compte est gardé dans un petit fichier JSON à côté des médias, pour un seul processus (la machine du serveur) : l'app de
modération le lit pour prévenir avant qu'un quota soit atteint. À passer dans la base quand le serveur en aura
plusieurs.
"""

import json
import threading
from datetime import UTC, datetime
from pathlib import Path

from app.core.config import Settings

# Au-delà, les jours les plus anciens sont oubliés (on garde un peu plus d'un mois pour le total du mois).
_DAYS_KEPT = 40


class UsageBook:
    def __init__(self, path: Path) -> None:
        self._path = path
        self._lock = threading.Lock()

    def add(self, service: str, amount: int) -> None:
        if amount <= 0:
            return
        day = _today()
        with self._lock:
            book = self._read()
            days = book.setdefault(service, {})
            days[day] = int(days.get(day, 0)) + amount
            for old in sorted(days)[:-_DAYS_KEPT]:
                del days[old]
            self._path.parent.mkdir(parents=True, exist_ok=True)
            self._path.write_text(json.dumps(book, sort_keys=True))

    def today(self, service: str) -> int:
        return int(self._read().get(service, {}).get(_today(), 0))

    def month(self, service: str) -> int:
        prefix = _today()[:7]
        return sum(int(n) for day, n in self._read().get(service, {}).items() if day.startswith(prefix))

    def _read(self) -> dict[str, dict[str, int]]:
        try:
            data = json.loads(self._path.read_text())
        except (OSError, ValueError):
            return {}
        return data if isinstance(data, dict) else {}


def _today() -> str:
    return datetime.now(UTC).strftime("%Y-%m-%d")


_BOOKS: dict[Path, UsageBook] = {}


def usage_book(settings: Settings) -> UsageBook:
    """Le compte de ce serveur : un fichier à côté du dossier des médias (jamais dedans : ils sont servis)."""
    path = Path(settings.media_dir).resolve().parent / "diniz-usage.json"
    if path not in _BOOKS:
        _BOOKS[path] = UsageBook(path)
    return _BOOKS[path]
