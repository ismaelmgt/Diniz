"""Les sources de la bibliothèque libre : Openverse (surtout Jamendo) et Internet Archive, par leurs API publiques.

Les deux sont filtrées deux fois : dans la requête, puis ici, licence par licence (seuls le domaine public, le CC0 et
le CC BY passent). Sans réponse à temps, une source est simplement absente des résultats.
"""

import asyncio
import json
import re
import time
import urllib.error
import urllib.parse
import urllib.request
from dataclasses import dataclass
from pathlib import Path
from typing import Any

from app.modules.music.schemas import LICENSE_LABELS

USER_AGENT = "DINIZ/1.0 (bibliotheque libre)"
MAX_DOWNLOAD_BYTES = 80 * 1024 * 1024
# Internet Archive : de la musique, pas des émissions de radio de deux heures.
ARCHIVE_COLLECTIONS = (
    "(collection:netlabels OR collection:78rpm OR collection:audio_music OR collection:opensource_audio)"
)
MAX_ARCHIVE_SECONDS = 15 * 60


@dataclass(frozen=True)
class FoundTrack:
    provider: str
    provider_id: str
    title: str
    artist: str
    license: str
    source_url: str
    audio_url: str
    duration: float
    genre: str


def license_code(text: str, version: str = "") -> str | None:
    """Notre code de licence (domaine-public, cc0, cc-by-X.Y) depuis un code Openverse ou une adresse de licence ;
    `None` pour tout le reste (NC, ND, SA, inconnu)."""
    value = text.strip().lower()
    if value in ("cc0", "pdm") or "publicdomain/zero" in value:
        return "cc0" if (value == "cc0" or "zero" in value) else "domaine-public"
    if "publicdomain/mark" in value or value == "pdm":
        return "domaine-public"
    match = re.search(r"licenses/by/(\d\.\d)", value)
    if match:
        version = match.group(1)
    elif value != "by":
        return None
    code = f"cc-by-{version}"
    return code if code in LICENSE_LABELS else None


def _title(own: Any, item: Any, name: str) -> str:
    """Le titre d'un fichier d'Internet Archive : le sien, sinon celui de l'archive, sinon son nom de fichier rendu
    lisible (« jukebox-339360_valse-de-concert » → « valse de concert »)."""
    for value in (own, item):
        text = str(value[0] if isinstance(value, list) else value or "").strip()
        if text:
            return text
    stem = re.sub(r"^(jukebox-)?\d+[_-]", "", Path(name).stem)
    return re.sub(r"[_-]+", " ", stem).strip() or "Sans titre"


def _seconds(value: Any) -> float:
    """« 183.4 », « 3:03 » ou « 1:02:03 » en secondes ; 0 si illisible."""
    text = str(value or "").strip()
    try:
        if ":" in text:
            total = 0.0
            for part in text.split(":"):
                total = total * 60 + float(part)
            return total
        return float(text) if text else 0.0
    except ValueError:
        return 0.0


# Le jeton Openverse en cours (pour toute l'application) et quand il expire.
_TOKEN: dict[str, tuple[str, float]] = {}


class MusicProviders:
    def __init__(
        self, openverse_url: str, archive_url: str, timeout_s: float, client_id: str = "", client_secret: str = ""
    ) -> None:
        self._openverse = openverse_url.rstrip("/")
        self._archive = archive_url.rstrip("/")
        self._timeout = timeout_s
        self._client_id = client_id
        self._client_secret = client_secret

    async def search(self, query: str, limit: int = 30) -> list[FoundTrack]:
        """Les deux sources à la fois, mêlées une à une."""
        results = await asyncio.gather(self._from_openverse(query, limit), self._from_archive(query, limit // 2))
        merged: list[FoundTrack] = []
        for pair in zip(*results, strict=False):
            merged += pair
        longest = max(results, key=len)
        merged += longest[len(min(results, key=len)) :]
        return merged[:limit]

    async def download(self, url: str, destination: Path) -> Path:
        """Télécharge le fichier d'un morceau (le temps d'une fabrication)."""
        await asyncio.wait_for(asyncio.to_thread(self._save, url, destination), self._timeout * 6)
        return destination

    # ─── Openverse ───

    async def _from_openverse(self, query: str, limit: int) -> list[FoundTrack]:
        params = {"q": query, "license": "cc0,pdm,by", "category": "music", "page_size": str(min(limit, 20))}
        data = await self._json(f"{self._openverse}/v1/audio/?{urllib.parse.urlencode(params)}", openverse=True)
        found = []
        for item in (data or {}).get("results", []):
            code = license_code(str(item.get("license", "")), str(item.get("license_version", "")))
            if code is None or not item.get("url") or not item.get("id"):
                continue
            found.append(
                FoundTrack(
                    provider="openverse",
                    provider_id=str(item["id"]),
                    title=str(item.get("title") or "Sans titre")[:200],
                    artist=str(item.get("creator") or "Artiste inconnu")[:200],
                    license=code,
                    source_url=str(item.get("foreign_landing_url") or item["url"])[:600],
                    audio_url=str(item["url"])[:800],
                    duration=float(item.get("duration") or 0) / 1000,
                    genre=", ".join(item.get("genres") or [])[:80],
                )
            )
        return found

    # ─── Internet Archive ───

    async def _from_archive(self, query: str, limit: int) -> list[FoundTrack]:
        # Les « / » s'échappent dans la recherche d'Internet Archive (sinon, elle échoue sans rien dire).
        licences = r"(licenseurl:*publicdomain* OR licenseurl:*licenses\/by\/*)"
        q = f"({query}) AND mediatype:audio AND {ARCHIVE_COLLECTIONS} AND {licences}"
        params = [("q", q), ("rows", str(min(limit, 12))), ("output", "json")]
        params += [("fl[]", f) for f in ("identifier", "title", "creator", "licenseurl")]
        data = await self._json(f"{self._archive}/advancedsearch.php?{urllib.parse.urlencode(params)}")
        docs = (data or {}).get("response", {}).get("docs", [])
        items = await asyncio.gather(*(self._archive_item(doc) for doc in docs))
        return [track for item in items for track in item]

    async def _archive_item(self, doc: dict[str, Any]) -> list[FoundTrack]:
        identifier = str(doc.get("identifier", ""))
        licence = doc.get("licenseurl")
        code = license_code(str(licence[0] if isinstance(licence, list) else licence or ""))
        if not identifier or code is None:
            return []
        meta = await self._json(f"{self._archive}/metadata/{urllib.parse.quote(identifier)}")
        tracks = []
        for file in (meta or {}).get("files", []):
            name = str(file.get("name", ""))
            seconds = _seconds(file.get("length"))
            if "mp3" not in str(file.get("format", "")).lower() or not 15 <= seconds <= MAX_ARCHIVE_SECONDS:
                continue
            creator = file.get("creator") or file.get("artist") or doc.get("creator") or "Artiste inconnu"
            tracks.append(
                FoundTrack(
                    provider="archive",
                    provider_id=f"{identifier}/{name}"[:300],
                    title=_title(file.get("title"), doc.get("title"), name)[:200],
                    artist=str(creator[0] if isinstance(creator, list) else creator)[:200],
                    license=code,
                    source_url=f"{self._archive}/details/{identifier}"[:600],
                    audio_url=f"{self._archive}/download/{urllib.parse.quote(identifier)}/{urllib.parse.quote(name)}"[
                        :800
                    ],
                    duration=seconds,
                    genre=str(file.get("genre") or "")[:80],
                )
            )
            if len(tracks) == 2:
                break
        return tracks

    # ─── HTTP ───

    async def _json(self, url: str, openverse: bool = False) -> dict[str, Any] | None:
        try:
            return await asyncio.wait_for(asyncio.to_thread(self._get_json, url, openverse), self._timeout)
        except (TimeoutError, OSError, ValueError, urllib.error.URLError):
            return None

    def _get_json(self, url: str, openverse: bool = False) -> dict[str, Any]:
        headers = {"User-Agent": USER_AGENT, "Accept": "application/json"}
        token = self._token() if openverse else None
        if token:
            headers["Authorization"] = f"Bearer {token}"
        try:
            with urllib.request.urlopen(
                urllib.request.Request(url, headers=headers), timeout=self._timeout
            ) as response:
                result: dict[str, Any] = json.loads(response.read().decode("utf-8"))
                return result
        except urllib.error.HTTPError as error:
            if error.code == 401 and token:
                # Jeton expiré ou refusé : on en redemande un au prochain appel.
                _TOKEN.pop(self._client_id, None)
            raise

    def _token(self) -> str | None:
        """Le jeton d'application Openverse (redemandé avant qu'il expire) ; `None` sans clé configurée."""
        if not self._client_id or not self._client_secret:
            return None
        known = _TOKEN.get(self._client_id)
        if known and known[1] > time.time():
            return known[0]
        body = urllib.parse.urlencode(
            {"grant_type": "client_credentials", "client_id": self._client_id, "client_secret": self._client_secret}
        ).encode()
        request = urllib.request.Request(
            f"{self._openverse}/v1/auth_tokens/token/",
            data=body,
            headers={"User-Agent": USER_AGENT, "Content-Type": "application/x-www-form-urlencoded"},
        )
        try:
            with urllib.request.urlopen(request, timeout=self._timeout) as response:
                data = json.loads(response.read().decode("utf-8"))
        except (OSError, ValueError, urllib.error.URLError):
            return None  # sans jeton, la recherche passe quand même, avec les limites sans clé
        value = str(data.get("access_token") or "")
        if not value:
            return None
        _TOKEN[self._client_id] = (value, time.time() + max(float(data.get("expires_in") or 3600) - 60, 60))
        return value

    def _save(self, url: str, destination: Path) -> None:
        # Seulement le web : ni fichier local (file://), ni FTP, ni autre protocole. Le HTTP reste permis : certaines
        # sources d'Openverse ne servent leurs sons qu'en clair (forcer le HTTPS les rendrait introuvables).
        if urllib.parse.urlsplit(url).scheme not in ("http", "https"):
            raise ValueError("Ce morceau n'est pas disponible.")
        request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
        written = 0
        with urllib.request.urlopen(request, timeout=self._timeout * 3) as response, destination.open("wb") as out:
            while chunk := response.read(1024 * 1024):
                written += len(chunk)
                if written > MAX_DOWNLOAD_BYTES:
                    raise ValueError("Ce morceau est trop lourd.")
                out.write(chunk)
