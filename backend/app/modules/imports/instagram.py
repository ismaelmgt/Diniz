"""Lecture d'une archive Instagram (« Télécharger vos informations », format JSON).

On ne lit que les publications et les reels. Au format JSON, `content/posts_N.json` et `content/reels.json`
donnent les légendes et les dates. Au format HTML (le choix par défaut d'Instagram), on prend directement
les fichiers de `media/posts/` et `media/reels/`, datés par l'archive. Aucune donnée de compte, message ni
abonné n'est lue.
"""

import hashlib
import json
import logging
import re
import zipfile
from dataclasses import dataclass
from datetime import UTC, datetime
from zoneinfo import ZoneInfo

from app.modules.imports import instagram_html

PARIS = ZoneInfo("Europe/Paris")  # dates lisibles pour la France et le Maroc (même jour en pratique)
# Pages de publications : « content/ » dans les anciennes archives, « media/ » dans les récentes.
POSTS = re.compile(r"(^|/)(content|media)/(posts(_\d+)?|reels)\.json$")
MIME = {
    "jpg": "image/jpeg",
    "jpeg": "image/jpeg",
    "png": "image/png",
    "webp": "image/webp",
    "mp4": "video/mp4",
    "mov": "video/quicktime",
}


@dataclass(frozen=True)
class ArchiveFile:
    path: str  # chemin du fichier dans l'archive
    mime: str | None  # None : format non accepté


@dataclass(frozen=True)
class ArchiveMedia:
    """Une publication : un média, ou plusieurs pour un carrousel."""

    files: tuple[ArchiveFile, ...]
    caption: str
    taken_at: datetime
    dated: bool  # vrai si la date vient d'Instagram (JSON), faux si c'est celle de l'archive (HTML)

    @property
    def path(self) -> str:
        return self.files[0].path


def _text(value: object) -> str:
    """Instagram écrit l'UTF-8 comme du Latin-1 échappé : « Ã© » au lieu de « é »."""
    if not isinstance(value, str):
        return ""
    try:
        return value.encode("latin-1").decode("utf-8")
    except (UnicodeEncodeError, UnicodeDecodeError):
        return value


def _when(value: object) -> datetime:
    return (
        datetime.fromtimestamp(int(value), UTC) if isinstance(value, int | float) and value > 0 else datetime.now(UTC)
    )


def _posts(data: object) -> list[dict[str, object]]:
    if isinstance(data, list):
        return [p for p in data if isinstance(p, dict)]
    if isinstance(data, dict):
        for key in ("ig_reels_media", "ig_posts"):
            if isinstance(data.get(key), list):
                return [p for p in data[key] if isinstance(p, dict)]
    return []


log = logging.getLogger("uvicorn.error")
MEDIA_DIRS = re.compile(r"(^|/)media/(posts|reels)/")


POSTS_HTML = re.compile(r"(^|/)(content|media)/(posts(_\d+)?|reels)\.html$")


def _without_copies(archive: zipfile.ZipFile, post: ArchiveMedia) -> ArchiveMedia:
    """Instagram garde parfois deux fois le même fichier sous deux noms : une seule copie par publication."""
    seen: set[str] = set()
    files = []
    for file in post.files:
        digest = hashlib.sha256(archive.read(file.path)).hexdigest()
        if digest not in seen:
            seen.add(digest)
            files.append(file)
    return ArchiveMedia(files=tuple(files), caption=post.caption, taken_at=post.taken_at, dated=post.dated)


def _resolve(src: str, page: str, names: set[str]) -> str | None:
    """Chemin d'un média cité par une page : relatif à la racine de l'archive ou à un dossier parent de la page."""
    src = src.split("?")[0].lstrip("./")
    if src in names:
        return src
    parts = page.split("/")[:-1]
    for depth in range(len(parts), -1, -1):
        candidate = "/".join([*parts[:depth], src]) if depth else src
        if candidate in names:
            return candidate
    tail = [n for n in names if n.endswith("/" + src)]
    return tail[0] if len(tail) == 1 else None


def read(archive: zipfile.ZipFile) -> list[ArchiveMedia]:
    pages = [n for n in archive.namelist() if POSTS.search(n) or POSTS_HTML.search(n)]
    found = [_without_copies(archive, m) for m in _from_json(archive) or _from_html(archive)]
    # Journal de développement : quelles pages de publications l'archive contient, et ce qu'on en tire.
    log.info("import instagram : pages %s, %d publications avec texte", pages, sum(1 for m in found if m.caption))
    known = {f.path for m in found for f in m.files}
    # Sans page de publications lisible : les médias des dossiers de publications, un par un.
    # (Quand les pages sont lues, un fichier qu'elles ne citent pas est autre chose : photo de profil, story…)
    for info in [] if found else archive.infolist():
        if info.is_dir() or info.filename in known or not MEDIA_DIRS.search(info.filename):
            continue
        extension = info.filename.rsplit(".", 1)[-1].lower()
        found.append(
            ArchiveMedia(
                files=(ArchiveFile(info.filename, MIME.get(extension)),),
                caption="",
                taken_at=_zip_date(info),
                dated=False,
            )
        )
    return found


def _from_html(archive: zipfile.ZipFile) -> list[ArchiveMedia]:
    """Archive HTML : les pages de publications donnent le texte, la date et les carrousels.

    « posts_N.html » et « reels.html » portent le texte et la date ; « posts.html » (archives récentes)
    liste en plus tous les médias de chaque carrousel, dans leur ordre : on fusionne les deux.
    """
    names = set(archive.namelist())
    primary: list[ArchiveMedia] = []
    complete: list[list[ArchiveFile]] = []
    for name in archive.namelist():
        if not POSTS_HTML.search(name):
            continue
        with archive.open(name) as raw:
            page = raw.read().decode("utf-8", errors="replace")
        is_index = name.rsplit("/", 1)[-1] == "posts.html"
        for post in instagram_html.parse(page):
            files: list[ArchiveFile] = []
            for src in post.media:
                path = _resolve(src, name, names)
                if path and path not in {f.path for f in files}:
                    files.append(ArchiveFile(path, MIME.get(path.rsplit(".", 1)[-1].lower())))
            if not files:
                continue
            if is_index:
                complete.append(files)
            else:
                primary.append(
                    ArchiveMedia(
                        files=tuple(files),
                        caption=post.caption,
                        taken_at=post.taken_at or datetime.now(UTC),
                        dated=post.taken_at is not None,
                    )
                )
    merged: list[ArchiveMedia] = []
    used: set[int] = set()
    for entry in primary:
        paths = {f.path for f in entry.files}
        match = next((i for i, files in enumerate(complete) if paths & {f.path for f in files}), None)
        if match is not None:
            used.add(match)
            extra = [f for f in complete[match] if f.path not in paths]
            ordered = complete[match] if paths <= {f.path for f in complete[match]} else [*entry.files, *extra]
            entry = ArchiveMedia(
                files=tuple(ordered), caption=entry.caption, taken_at=entry.taken_at, dated=entry.dated
            )
        merged.append(entry)
    seen = {f.path for m in merged for f in m.files}
    for i, files in enumerate(complete):
        rest = [f for f in files if f.path not in seen]
        if i not in used and rest:
            merged.append(ArchiveMedia(files=tuple(rest), caption="", taken_at=datetime.now(UTC), dated=False))
            seen.update(f.path for f in rest)
    return merged


def _zip_date(info: zipfile.ZipInfo) -> datetime:
    try:
        return datetime(*info.date_time, tzinfo=UTC)
    except ValueError:
        return datetime.now(UTC)


def _from_json(archive: zipfile.ZipFile) -> list[ArchiveMedia]:
    """Archive JSON : « posts_N.json » et « reels.json » donnent texte, date et médias ; « posts.json »
    (archives récentes) cite aussi les médias manquants des carrousels, datés comme leur publication."""
    posts = _from_json_pages(archive)
    if not posts:
        return posts
    names = archive.namelist()
    known = {f.path for m in posts for f in m.files}
    for name in names:
        if name.rsplit("/", 1)[-1] != "posts.json" or not POSTS.search(name):
            continue
        with archive.open(name) as raw:
            data = json.load(raw)
        for uri, stamp in _media_refs(data, None):
            path = _resolve(uri, name, set(names))
            if path is None or path in known:
                continue
            when = _when(stamp)
            index = next(
                (k for k, m in enumerate(posts) if m.dated and abs((m.taken_at - when).total_seconds()) <= 120), None
            )
            if index is None:
                continue
            post = posts[index]
            extra = ArchiveFile(path, MIME.get(path.rsplit(".", 1)[-1].lower()))
            posts[index] = ArchiveMedia(
                files=(*post.files, extra), caption=post.caption, taken_at=post.taken_at, dated=post.dated
            )
            known.add(path)
    return posts


def _media_refs(data: object, stamp: object) -> list[tuple[str, object]]:
    """Tous les médias cités (uri, horodatage) dans une structure JSON d'Instagram, à toute profondeur."""
    out: list[tuple[str, object]] = []
    if isinstance(data, dict):
        stamp = data.get("creation_timestamp") or data.get("timestamp") or stamp
        if isinstance(data.get("uri"), str):
            out.append((str(data["uri"]), stamp))
        for value in data.values():
            out += _media_refs(value, stamp)
    elif isinstance(data, list):
        for value in data:
            out += _media_refs(value, stamp)
    return out


def _from_json_pages(archive: zipfile.ZipFile) -> list[ArchiveMedia]:
    names = archive.namelist()
    found: list[ArchiveMedia] = []
    for name in names:
        if not POSTS.search(name) or name.rsplit("/", 1)[-1] == "posts.json":
            continue
        # L'archive peut avoir un dossier racine : les chemins « media/… » sont relatifs à lui.
        with archive.open(name) as raw:
            data = json.load(raw)
        for post in _posts(data):
            media = post.get("media")
            if not isinstance(media, list):
                continue
            post_caption = _text(post.get("title"))
            files: list[ArchiveFile] = []
            caption = post_caption
            stamp: object = post.get("creation_timestamp")
            for item in media:
                if not isinstance(item, dict) or not isinstance(item.get("uri"), str):
                    continue
                uri = str(item["uri"])
                path = _resolve(uri, name, set(names))
                if path is None:
                    continue
                files.append(ArchiveFile(path, MIME.get(path.rsplit(".", 1)[-1].lower())))
                caption = caption or _text(item.get("title"))
                stamp = stamp or item.get("creation_timestamp")
            if files:
                found.append(ArchiveMedia(files=tuple(files), caption=caption, taken_at=_when(stamp), dated=True))
    return found


def suggested_title(caption: str, taken_at: datetime, *, dated: bool = True) -> str:
    """Le texte d'origine en entier (il tient lieu de titre) ; sans texte, la date d'origine si on la connaît."""
    text = caption.strip()
    if text:
        return text if len(text) <= CAPTION_MAX else text[: CAPTION_MAX - 1].rstrip() + "…"
    if not dated:
        return "Publication importée d'Instagram"
    at = taken_at.astimezone(PARIS)
    return f"Publication du {at.day} {MONTHS[at.month - 1]} {at.year}"


MONTHS = [
    "janvier",
    "février",
    "mars",
    "avril",
    "mai",
    "juin",
    "juillet",
    "août",
    "septembre",
    "octobre",
    "novembre",
    "décembre",
]
CAPTION_MAX = 2200
