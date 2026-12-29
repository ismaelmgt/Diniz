"""Le client du service de sens (`sens/`), sur la même machine que le serveur : il reçoit des
images réduites et un texte, et rend un vecteur. Le service ne garde rien."""

import base64
from dataclasses import dataclass

import httpx


@dataclass(frozen=True)
class Read:
    model: str
    vector: list[float]


class SensClient:
    def __init__(self, base_url: str, timeout_s: float) -> None:
        self._base = base_url.rstrip("/")
        self._timeout = timeout_s

    @property
    def enabled(self) -> bool:
        return bool(self._base)

    async def read(self, images: list[bytes], text: str) -> Read | None:
        """Le sens de ces images (JPEG) et de ce texte ; `None` : le service ne répond pas ou refuse."""
        body = {"images": [base64.b64encode(i).decode("ascii") for i in images], "text": text}
        try:
            async with httpx.AsyncClient(timeout=self._timeout) as http:
                response = await http.post(self._base + "/v1/sens", json=body)
            response.raise_for_status()
            data = response.json()
            return Read(model=str(data["model"]), vector=[float(x) for x in data["vector"]])
        except (httpx.HTTPError, ValueError, KeyError, TypeError):
            return None
