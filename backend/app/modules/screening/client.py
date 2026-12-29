"""Client de Sightengine (Paris ; RGPD, contrat de sous-traitance), qui examine les images avant toute mise en ligne.

POST https://api.sightengine.com/1.0/check.json, multipart : `media` (le fichier), `models`, `api_user`, `api_secret`
→ {"status": "success", "nudity": {…}, "gore": {…}} ; échec : {"status": "failure", "error": {"type", "code", …}}

Les images partent en fichier, jamais par adresse (rien n'est public avant l'examen), réduites à 1 280 px de côté.
Une image presque unie (un fondu au noir) n'est pas envoyée : il n'y a rien à y voir. Les envois suivent le débit de
l'offre (Free et Starter : une demande par seconde ; Pro : dix). Sans réponse à temps, ou en cas d'échec : `None`.
C'est à l'appelant de décider ; à la publication, rien ne part sans examen.
"""

import asyncio
import io
import json
import logging
import math
import threading
import time
import urllib.error
import urllib.request
import uuid
from collections.abc import Callable
from dataclasses import dataclass
from typing import Any

from PIL import Image, ImageOps, ImageStat

logger = logging.getLogger(__name__)

TOOL = "sightengine"
MODELS = "nudity-2.1,gore-2.0"  # leurs versions sont dans leurs noms : en changer, c'est réexaminer la base
ENDPOINT = "https://api.sightengine.com/1.0/check.json"
TEXT_ENDPOINT = "https://api.sightengine.com/1.0/text/check.json"
TEXT_MODELS = "general"  # sexuel, discriminatoire, insultant, violent, toxique
# Les langues que ses modèles lisent, la plus courante d'abord : il reconnaît celle du texte parmi elles (une langue
# hors de la liste, l'arabe par exemple, serait lue comme la première : elle n'est pas vraiment examinée).
TEXT_LANGS = "fr,en,es,it,pt,ru,tr"
SIDE = 1280  # côté le plus long d'une image envoyée
UNIFORM_STD = 6.0  # écart type des gris (0 à 255) sous lequel une image est « unie »
ATTEMPTS = 3  # débit limité (code 33) ou panne passagère du service : on réessaie un peu, puis on rend la main


@dataclass(frozen=True)
class Scan:
    tool: str
    version: str
    scores: dict[str, dict[str, float]]  # chemin de l'image → ses classes à plat (« nudity.erotica »…) ; {} : unie


class ScreeningError(Exception):
    """Un refus de Sightengine (clés fausses, quota atteint, média illisible…) : le type et le code de sa réponse."""

    def __init__(self, kind: str, code: int) -> None:
        super().__init__(f"{kind} ({code})")
        self.kind = kind
        self.code = code


class Pace:
    """Pas plus de `rate` envois par seconde dans tout le processus : chaque envoi prend le prochain créneau libre, et
    les créneaux sont espacés de 1/rate seconde (publications, attentes et audit se les partagent)."""

    def __init__(self) -> None:
        self._lock = threading.Lock()
        self._next = 0.0

    def wait(self, rate: float) -> None:
        with self._lock:
            now = time.monotonic()
            slot = max(now, self._next)
            self._next = slot + 1.0 / rate
        time.sleep(slot - now)


PACE = Pace()


class ScreeningClient:
    def __init__(
        self, user: str, secret: str, timeout_s: float, rate: float = 1.0, on_spend: Callable[[int], None] | None = None
    ) -> None:
        self._user = user
        self._secret = secret
        self._timeout = timeout_s
        self._rate = rate
        # Chaque opération facturée (un modèle sur une image, un texte) est comptée : l'app de modération prévient
        # avant que le quota de l'offre soit atteint.
        self._spend = on_spend or (lambda _n: None)

    @property
    def enabled(self) -> bool:
        return bool(self._user and self._secret)

    async def scan(self, images: list[str]) -> Scan | None:
        if not self.enabled:
            return None
        paths = list(dict.fromkeys(images))
        gate = asyncio.Semaphore(max(1, math.ceil(self._rate)))  # à une demande par seconde : une à la fois

        async def one(path: str) -> tuple[str, dict[str, float]]:
            async with gate:
                return path, await asyncio.to_thread(self._check, path)

        budget = self._timeout + len(paths) / self._rate  # une longue vidéo prend le temps de ses images
        try:
            found = await asyncio.wait_for(asyncio.gather(*(one(p) for p in paths)), budget)
        except ScreeningError as e:
            logger.warning("Sightengine refuse l'examen : %s", e)
            return None
        except (TimeoutError, OSError, ValueError, KeyError, TypeError) as e:
            logger.warning("Sightengine ne répond pas : %s", type(e).__name__)
            return None
        return Scan(TOOL, MODELS, dict(found))

    async def check_text(self, text: str) -> dict[str, float] | None:
        """Les classes d'un texte (sexual, discriminatory, insulting, violent, toxic), de 0 à 1. `None` : pas de
        réponse, ou examen éteint."""
        if not self.enabled:
            return None
        fields = {"text": text, "mode": "ml", "models": TEXT_MODELS, "lang": TEXT_LANGS}
        try:
            data = await asyncio.wait_for(
                asyncio.to_thread(self._send, TEXT_ENDPOINT, fields), self._timeout + 1 / self._rate
            )
        except ScreeningError as e:
            logger.warning("Sightengine refuse l'examen d'un texte : %s", e)
            return None
        except (TimeoutError, OSError, ValueError, KeyError, TypeError) as e:
            logger.warning("Sightengine ne répond pas : %s", type(e).__name__)
            return None
        self._spend(1)
        found = data.get("moderation_classes") or {}
        return {k: float(v) for k, v in found.items() if isinstance(v, int | float) and not isinstance(v, bool)}

    async def version(self) -> tuple[str, str] | None:
        """L'outil et la version qui examinent (pour savoir quoi réexaminer quand ils changent)."""
        return (TOOL, MODELS) if self.enabled else None

    def _check(self, path: str) -> dict[str, float]:
        with Image.open(path) as source:
            image = ImageOps.exif_transpose(source).convert("RGB")
        if uniform(image):
            return {}
        image.thumbnail((SIDE, SIDE))
        buffer = io.BytesIO()
        image.save(buffer, "JPEG", quality=85)
        data = self._send(ENDPOINT, {"models": MODELS}, buffer.getvalue())
        self._spend(len(MODELS.split(",")))
        return {
            name: value for model in ("nudity", "gore") for name, value in flatten(data.get(model, {}), model).items()
        }

    def _send(self, endpoint: str, fields: dict[str, str], jpeg: bytes | None = None) -> dict[str, Any]:
        body, content_type = multipart({**fields, "api_user": self._user, "api_secret": self._secret}, jpeg)
        for attempt in range(ATTEMPTS):
            PACE.wait(self._rate)
            request = urllib.request.Request(endpoint, data=body, headers={"Content-Type": content_type}, method="POST")
            try:
                with urllib.request.urlopen(request, timeout=self._timeout) as response:
                    data: dict[str, Any] = json.loads(response.read().decode("utf-8"))
            except urllib.error.HTTPError as e:
                data = _failure(e)
            if data.get("status") == "success":
                return data
            error = data.get("error") or {}
            kind, code = str(error.get("type", "unknown_error")), int(error.get("code", 0))
            passing = kind in ("server_error", "api_error") or code == 33
            if not passing or attempt == ATTEMPTS - 1:
                raise ScreeningError(kind, code)
            time.sleep(2**attempt)
        raise ScreeningError("unknown_error", 0)


def uniform(image: Image.Image) -> bool:
    """Presque unie (un fondu au noir, un aplat) : rien à examiner."""
    return float(ImageStat.Stat(image.convert("L").resize((64, 64))).stddev[0]) < UNIFORM_STD


def flatten(tree: dict[str, Any], prefix: str) -> dict[str, float]:
    """Les classes d'un modèle à plat : flatten({"erotica": 0.1, "context": {"indoor_other": 0.9}}, "nudity")
    → {"nudity.erotica": 0.1, "nudity.context.indoor_other": 0.9}."""
    flat: dict[str, float] = {}
    for key, value in tree.items():
        name = f"{prefix}.{key}"
        if isinstance(value, dict):
            flat.update(flatten(value, name))
        elif isinstance(value, int | float) and not isinstance(value, bool):
            flat[name] = float(value)
    return flat


def multipart(fields: dict[str, str], jpeg: bytes | None = None) -> tuple[bytes, str]:
    """Le corps multipart/form-data d'un envoi : les champs, puis l'image sous `media` s'il y en a une."""
    boundary = uuid.uuid4().hex
    parts = [
        f'--{boundary}\r\nContent-Disposition: form-data; name="{key}"\r\n\r\n{value}\r\n'.encode()
        for key, value in fields.items()
    ]
    if jpeg is not None:
        parts.append(
            f'--{boundary}\r\nContent-Disposition: form-data; name="media"; filename="image.jpg"\r\n'
            "Content-Type: image/jpeg\r\n\r\n".encode()
            + jpeg
            + b"\r\n"
        )
    parts.append(f"--{boundary}--\r\n".encode())
    return b"".join(parts), f"multipart/form-data; boundary={boundary}"


def _failure(e: urllib.error.HTTPError) -> dict[str, Any]:
    """La réponse d'erreur de Sightengine (du JSON, d'habitude), ou une erreur faite d'après le statut HTTP."""
    try:
        data: dict[str, Any] = json.loads(e.read().decode("utf-8"))
        return data
    except (ValueError, OSError):
        return {
            "status": "failure",
            "error": {"type": "server_error" if e.code >= 500 else "request_error", "code": e.code},
        }
