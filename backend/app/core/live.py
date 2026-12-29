"""Le temps réel : les connexions ouvertes par l'app, compte par compte.

Un évènement ne transporte que l'essentiel (« un message est arrivé dans telle conversation ») : l'app va chercher le
reste par l'API, qui le rend pour elle seule (sa langue, ce qu'elle a le droit de voir). Une seule instance du serveur
pour l'instant : les connexions vivent en mémoire.
"""

import uuid
from collections import defaultdict
from collections.abc import Iterable
from typing import Any

from starlette.websockets import WebSocket


class LiveHub:
    def __init__(self) -> None:
        self._sockets: dict[uuid.UUID, set[WebSocket]] = defaultdict(set)

    def add(self, account_id: uuid.UUID, socket: WebSocket) -> None:
        self._sockets[account_id].add(socket)

    def remove(self, account_id: uuid.UUID, socket: WebSocket) -> None:
        sockets = self._sockets.get(account_id)
        if sockets is None:
            return
        sockets.discard(socket)
        if not sockets:
            del self._sockets[account_id]

    def is_connected(self, account_id: uuid.UUID) -> bool:
        return account_id in self._sockets

    async def send(self, account_ids: Iterable[uuid.UUID], event: dict[str, Any]) -> None:
        """Envoie l'évènement à toutes les connexions de ces comptes ; une connexion coupée est oubliée."""
        for account_id in set(account_ids):
            for socket in list(self._sockets.get(account_id, ())):
                try:
                    await socket.send_json(event)
                except Exception:
                    self.remove(account_id, socket)
