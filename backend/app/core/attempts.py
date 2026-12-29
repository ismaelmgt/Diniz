"""Freiner les essais répétés (connexion, code de secours, inscription) sans jamais bloquer un compte.

On compte les essais de la machine qui essaie : par son adresse, et par le couple adresse + identifiant. Quelqu'un qui
tape cinq faux mots de passe sur ton identifiant se freine lui-même ; toi, tu te connectes toujours depuis ton
téléphone. Un frein large par identifiant (toutes adresses confondues) ne joue que sous une vraie attaque.

Gardé en mémoire, pour un seul processus (la machine du serveur) : à passer dans Redis quand le serveur en aura plusieurs.
"""

from collections import deque
from dataclasses import dataclass
from datetime import UTC, datetime, timedelta

# Au-delà, les clés sans essai récent sont oubliées (la mémoire ne grossit pas indéfiniment).
_MAX_KEYS = 50_000


@dataclass(frozen=True)
class Limit:
    """Au plus `count` essais dans `window`."""

    count: int
    window: timedelta


def now() -> datetime:
    """Horloge du module (remplacée dans les essais pour simuler le temps qui passe)."""
    return datetime.now(UTC)


class Attempts:
    def __init__(self) -> None:
        self._seen: dict[str, deque[datetime]] = {}

    def _recent(self, key: str, window: timedelta) -> int:
        times = self._seen.get(key)
        if not times:
            return 0
        at = now()
        while times and at - times[0] > window:
            times.popleft()
        return len(times)

    def blocked(self, checks: list[tuple[str, Limit]]) -> bool:
        """Vrai si l'une des limites est déjà atteinte."""
        return any(self._recent(key, limit.window) >= limit.count for key, limit in checks)

    def record(self, keys: list[str]) -> None:
        at = now()
        for key in keys:
            self._seen.setdefault(key, deque()).append(at)
        if len(self._seen) > _MAX_KEYS:
            horizon = at - timedelta(days=1)
            self._seen = {k: v for k, v in self._seen.items() if v and v[-1] > horizon}

    def clear(self, keys: list[str]) -> None:
        for key in keys:
            self._seen.pop(key, None)
