"""Parler au serveur LiveKit des directs : qui est dans une salle, en faire sortir quelqu'un, fermer la salle. Son API
« RoomService » (Twirp : un POST JSON par action), signée par un jeton d'administration de la salle ; sans dépendance de
plus (urllib, hors de la boucle du serveur). Un LiveKit injoignable ne casse rien : l'action est notée au journal et
la suivante réessaie."""

import asyncio
import json
import logging
import urllib.error
import urllib.request
from datetime import UTC, datetime
from typing import Any

from app.modules.streams import rules

_log = logging.getLogger("diniz.streams")
_TIMEOUT = 5.0


class LiveKitRooms:
    def __init__(self, url: str, api_key: str, api_secret: str) -> None:
        # ws://hôte:port → http://hôte:port (wss → https) : la même adresse sert l'API.
        self._base = url.replace("wss://", "https://", 1).replace("ws://", "http://", 1).rstrip("/")
        self._key = api_key
        self._secret = api_secret

    async def participants(self, room: str) -> list[str] | None:
        """Les identités dans la salle ; `None` si LiveKit n'a pas répondu (rien n'est alors décidé)."""
        answer = await self._call("ListParticipants", {"room": room}, room)
        if answer is None:
            return None
        return [str(p.get("identity", "")) for p in answer.get("participants", []) if p.get("identity")]

    async def remove(self, room: str, identity: str) -> None:
        await self._call("RemoveParticipant", {"room": room, "identity": identity}, room)

    async def close(self, room: str) -> None:
        """Ferme la salle : tout le monde en sort (le direct est terminé)."""
        await self._call("DeleteRoom", {"room": room}, room, create=True)

    async def _call(
        self, method: str, body: dict[str, str], room: str, *, create: bool = False
    ) -> dict[str, Any] | None:
        token = rules.admin_token(self._key, self._secret, room=room, create=create, now=datetime.now(UTC))
        request = urllib.request.Request(
            f"{self._base}/twirp/livekit.RoomService/{method}",
            data=json.dumps(body).encode(),
            headers={"Authorization": f"Bearer {token}", "Content-Type": "application/json"},
            method="POST",
        )

        def send() -> dict[str, Any]:
            with urllib.request.urlopen(request, timeout=_TIMEOUT) as response:  # l'adresse est la nôtre (réglages)
                raw = response.read()
            return dict(json.loads(raw)) if raw else {}

        try:
            return await asyncio.to_thread(send)
        except urllib.error.HTTPError as error:
            # Une salle déjà fermée, un participant déjà parti : rien à faire.
            if error.code != 404:
                _log.warning("LiveKit %s refusé (%s)", method, error.code)
            return {} if error.code == 404 else None
        except (OSError, ValueError) as error:
            _log.warning("LiveKit %s injoignable (%s)", method, type(error).__name__)
            return None
