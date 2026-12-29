"""Registre d'empreintes externe (optionnel), non fourni.

L'atelier, la protection des œuvres et les stories peuvent inscrire l'empreinte SHA-256 d'un fichier dans un registre
horodaté. Aucun registre n'est livré : ce client reste éteint (`enabled` faux), et l'app cache ce qui en dépend.
Pour en brancher un, implémenter ces méthodes avec l'API du registre choisi. Sans réponse : `None`.
"""

from dataclasses import dataclass
from datetime import datetime


@dataclass(frozen=True)
class Registered:
    work_id: str
    registered_at: datetime


@dataclass(frozen=True)
class Checkpoint:
    tree_size: int
    root_hash: str


class RightsClient:
    def __init__(self, url: str, organization_id: str, api_key: str, timeout_s: float = 5.0) -> None:
        self._url = url.rstrip("/")

    @property
    def enabled(self) -> bool:
        return False

    async def register(
        self, title: str, work_type: str, sha256: str, filename: str, external_id: str
    ) -> Registered | None:
        return None

    async def declare(self, work_id: str, policy: str) -> bool:
        return False

    async def checkpoint(self) -> Checkpoint | None:
        return None

    async def find(self, sha256: str) -> list[str] | None:
        return None

    async def healthy(self) -> bool | None:
        return None
