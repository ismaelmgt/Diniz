"""Le catalogue Epidemic Sound (API partenaires) : de vrais morceaux, dont les droits sont réglés par Epidemic.

Essayé le 28 nov. 2026 avec la clé gratuite (prototypage : 25 téléchargements une seule fois, pas de mise en ligne).
Chercher et écouter ne coûtent rien ; seul le téléchargement, au moment de fabriquer une publication, compte.
La clé reste sur le serveur (jamais dans les apps) ; chaque appel porte un identifiant anonyme de l'utilisateur
(`x-partner-user-id`), jamais son nom ni son adresse. Les appels passent par httpx : depuis la machine du serveur, la
protection anti-robots d'Epidemic (Fastly) renvoie une page « Client Challenge » aux requêtes d'urllib.
"""

import hashlib
import urllib.parse
import uuid
from typing import Any

import httpx

from app.modules.music.providers import USER_AGENT, FoundTrack

SOURCE = "epidemic"
NAME = "Epidemic Sound"
LICENSE = "epidemic"
SITE = "https://www.epidemicsound.com/"


def listener_id(account_id: uuid.UUID | str) -> str:
    """L'identifiant anonyme d'un compte pour Epidemic : stable, sans rien qui permette de le retrouver."""
    return hashlib.sha256(f"diniz-epidemic:{account_id}".encode()).hexdigest()[:32]


class EpidemicCatalogue:
    def __init__(self, base_url: str, api_key: str, timeout_s: float) -> None:
        self._base = base_url.rstrip("/")
        self._key = api_key
        self._timeout = timeout_s

    async def search(self, words: str, limit: int, listener: str) -> list[FoundTrack]:
        """Les morceaux qui correspondent ; sans mot, ceux du moment (leur première collection, « Now Trending »)."""
        if words:
            data = await self._json("/v0/tracks/search", listener, term=words, limit=min(limit, 60))
            items = (data or {}).get("tracks", [])
        else:
            data = await self._json("/v0/collections", listener, limit=1, excludeField="tracks")
            collections = (data or {}).get("collections", [])
            if not collections:
                return []
            detail = await self._json(f"/v0/collections/{collections[0]['id']}", listener, limit=min(limit, 60))
            items = (detail or {}).get("tracks", [])
        return [self._track(item) for item in items if item.get("id") and item.get("title")][:limit]

    async def stream_url(self, track_id: str, listener: str) -> str | None:
        """Le lien d'écoute du morceau entier (HLS, valable un jour) ; ne coûte pas de téléchargement."""
        data = await self._json(f"/v0/tracks/{urllib.parse.quote(track_id)}/stream", listener)
        return str((data or {}).get("url") or "") or None

    async def download_url(self, track_id: str, listener: str) -> str | None:
        """Le lien du fichier MP3, le temps d'une fabrication : chaque appel compte un téléchargement."""
        data = await self._json(
            f"/v0/tracks/{urllib.parse.quote(track_id)}/download", listener, format="mp3", quality="normal"
        )
        return str((data or {}).get("url") or "") or None

    @staticmethod
    def _track(item: dict[str, Any]) -> FoundTrack:
        artists = [*item.get("mainArtists", []), *item.get("featuredArtists", [])]
        genres = item.get("genres") or []
        return FoundTrack(
            provider=SOURCE,
            provider_id=str(item["id"])[:300],
            title=str(item["title"])[:200],
            artist=(", ".join(str(a) for a in artists) or NAME)[:200],
            license=LICENSE,
            source_url=SITE,
            # Le son s'écoute par un lien demandé au moment de l'écoute (GET /v1/music/tracks/{id}/listen).
            audio_url="",
            duration=float(item.get("length") or 0),
            genre=str(genres[0].get("name", "") if genres else "")[:80],
        )

    async def _json(self, path: str, listener: str, **query: Any) -> dict[str, Any] | None:
        headers = {
            "User-Agent": USER_AGENT,
            "Accept": "application/json",
            "Authorization": f"Bearer {self._key}",
            "x-partner-user-id": listener,
        }
        try:
            async with httpx.AsyncClient(timeout=self._timeout) as http:
                response = await http.get(self._base + path, params=query or None, headers=headers)
            response.raise_for_status()
            result = response.json()
        except (httpx.HTTPError, ValueError):
            return None
        return result if isinstance(result, dict) else None
