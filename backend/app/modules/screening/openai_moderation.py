"""Le modèle de modération d'OpenAI (omni-moderation), second lecteur des textes publics : testé sur 40 langues, il lit
ce que Sightengine ne sait pas lire (l'arabe, entre autres). Gratuit ; clé dans backend/.env (DINIZ_OPENAI_API_KEY).

POST https://api.openai.com/v1/moderations {"model", "input"} → {"results": [{"category_scores": {…}}]}

Ses catégories sont ramenées aux nôtres (voir screening/rules.py) : sexuel, discriminatoire, insultant, violent. Une
description violente (« violence ») ne compte pas : un poème peut raconter une guerre ; seules les menaces comptent.
Sans réponse à temps, ou en cas d'échec : `None`.
"""

import asyncio
import json
import logging
import time
import urllib.error
import urllib.request
from typing import Any

logger = logging.getLogger(__name__)

ENDPOINT = "https://api.openai.com/v1/moderations"
ATTEMPTS = 3  # débit dépassé (429) ou panne passagère : on réessaie un peu, puis on rend la main
OURS = {
    "sexual": ("sexual", "sexual/minors"),
    "discriminatory": ("hate", "hate/threatening"),
    "insulting": ("harassment", "harassment/threatening"),
    "violent": ("harassment/threatening", "hate/threatening"),
}
MINORS = "sexual/minors"


def ours(scores: dict[str, float], minors_threshold: float) -> dict[str, float]:
    """Les scores d'OpenAI ramenés à nos classes. Le moindre signe d'enfants sexualisés compte comme sexuel certain."""
    found = {cause: max(scores.get(k, 0.0) for k in keys) for cause, keys in OURS.items()}
    if scores.get(MINORS, 0.0) >= minors_threshold:
        found["sexual"] = 1.0
    return found


class OpenAIModeration:
    def __init__(self, key: str, model: str, timeout_s: float, minors_threshold: float = 0.3) -> None:
        self._key = key
        self._model = model
        self._timeout = timeout_s
        self._minors = minors_threshold

    @property
    def enabled(self) -> bool:
        return bool(self._key)

    async def check_text(self, text: str) -> dict[str, float] | None:
        """Nos classes (sexual, discriminatory, insulting, violent) pour ce texte, de 0 à 1. `None` : pas de réponse,
        ou lecteur éteint."""
        if not self.enabled:
            return None
        try:
            data = await asyncio.wait_for(asyncio.to_thread(self._send, text), self._timeout)
            raw = data["results"][0]["category_scores"]
            scores = {str(k): float(v) for k, v in raw.items() if isinstance(v, int | float)}
        except (TimeoutError, OSError, ValueError, KeyError, IndexError, TypeError) as e:
            logger.warning("OpenAI ne répond pas : %s", type(e).__name__)
            return None
        return ours(scores, self._minors)

    def _send(self, text: str) -> dict[str, Any]:
        body = json.dumps({"model": self._model, "input": text}).encode()
        headers = {"Content-Type": "application/json", "Authorization": f"Bearer {self._key}"}
        for attempt in range(ATTEMPTS):
            request = urllib.request.Request(ENDPOINT, data=body, headers=headers, method="POST")
            try:
                with urllib.request.urlopen(request, timeout=self._timeout) as response:
                    data: dict[str, Any] = json.loads(response.read().decode("utf-8"))
                    return data
            except urllib.error.HTTPError as e:
                passing = e.code == 429 or e.code >= 500
                if not passing or attempt == ATTEMPTS - 1:
                    raise OSError(f"OpenAI {e.code}") from None
            time.sleep(2**attempt)
        raise OSError("OpenAI : pas de réponse")
