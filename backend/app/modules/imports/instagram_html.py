"""Lecture des pages HTML d'une archive Instagram (le format proposé par défaut).

Chaque publication est un bloc de la page `content/posts_N.html` (ou `reels.html`) : son texte, ses médias
(un carrousel en compte plusieurs) et sa date. On reconstruit l'arbre de la page avec la bibliothèque standard,
puis on descend jusqu'au conteneur dont les enfants portent chacun leurs médias : ce sont les publications.
"""

import re
from dataclasses import dataclass, field
from datetime import UTC, datetime
from html.parser import HTMLParser

MEDIA_SRC = re.compile(r"(^|/)media/[^/]+/")  # media/posts, media/reels, media/other…
VOID = {"img", "br", "hr", "meta", "link", "input", "source", "wbr"}
MONTHS = {
    # anglais
    "jan": 1,
    "feb": 2,
    "mar": 3,
    "apr": 4,
    "may": 5,
    "jun": 6,
    "jul": 7,
    "aug": 8,
    "sep": 9,
    "oct": 10,
    "nov": 11,
    "dec": 12,
    # français (abrégés et entiers)
    "janv": 1,
    "févr": 2,
    "fevr": 2,
    "mars": 3,
    "avr": 4,
    "mai": 5,
    "juin": 6,
    "juil": 7,
    "août": 8,
    "aout": 8,
    "sept": 9,
    "déc": 12,
    "janvier": 1,
    "février": 2,
    "avril": 4,
    "juillet": 7,
    "septembre": 9,
    "octobre": 10,
    "novembre": 11,
    "décembre": 12,
}
# « nov. 19, 2023 5:04 pm », « Nov 19, 2023, 5:04 PM », « 19 nov. 2023 17:04 »
DATE_MDY = re.compile(r"([A-Za-zéûè]+)\.?\s+(\d{1,2}),?\s+(\d{4})(?:,?\s+(\d{1,2}):(\d{2})\s*([ap]m)?)?", re.I)
DATE_DMY = re.compile(r"(\d{1,2})\s+([A-Za-zéûè]+)\.?\s+(\d{4})(?:,?\s+(\d{1,2}):(\d{2}))?", re.I)


@dataclass
class Node:
    tag: str
    classes: str = ""
    children: list["Node"] = field(default_factory=list)
    text: list[str] = field(default_factory=list)
    media: list[str] = field(default_factory=list)  # médias de ce nœud seulement

    def all_media(self) -> list[str]:
        out = list(self.media)
        for child in self.children:
            out += child.all_media()
        return out

    def all_text(self) -> list[str]:
        out = [t for t in self.text if t]
        for child in self.children:
            out += child.all_text()
        return out


class _Builder(HTMLParser):
    def __init__(self) -> None:
        super().__init__(convert_charrefs=True)
        self.root = Node("root")
        self.stack = [self.root]

    def handle_starttag(self, tag: str, attrs: list[tuple[str, str | None]]) -> None:
        node = Node(tag, dict(attrs).get("class") or "")
        self.stack[-1].children.append(node)
        if tag in ("img", "video", "source"):
            src = dict(attrs).get("src") or ""
            if MEDIA_SRC.search(src):
                node.media.append(src)
        if tag in ("script", "style"):
            node.tag = "skip"
        if tag not in VOID:
            self.stack.append(node)

    def handle_endtag(self, tag: str) -> None:
        for index in range(len(self.stack) - 1, 0, -1):
            if self.stack[index].tag in (tag, "skip"):
                del self.stack[index:]
                return

    def handle_data(self, data: str) -> None:
        if self.stack[-1].tag != "skip":
            text = " ".join(data.split())
            if text:
                self.stack[-1].text.append(text)


@dataclass(frozen=True)
class HtmlPost:
    media: tuple[str, ...]
    caption: str
    taken_at: datetime | None


def parse(html: str) -> list[HtmlPost]:
    builder = _Builder()
    builder.feed(html)
    node = builder.root
    # On descend tant qu'un seul enfant porte des médias ; là où plusieurs en portent, ce sont les publications.
    while True:
        carriers = [c for c in node.children if c.all_media()]
        if len(carriers) == 1 and not node.media:
            node = carriers[0]
            continue
        break
    carriers = [c for c in node.children if c.all_media()]
    # Une seule publication en carrousel : ses médias sont des frères sans texte ; on garde le bloc entier.
    if len(carriers) > 1 and not any(_caption(c) or _date(c) for c in carriers):
        carriers = [node]
    return [HtmlPost(tuple(dict.fromkeys(c.all_media())), _caption(c), _date(c)) for c in carriers or [node]]


def _date(node: Node) -> datetime | None:
    for text in reversed(node.all_text()):
        found = _parse_date(text)
        if found:
            return found
    return None


def _caption(node: Node) -> str:
    """Le texte de la publication : le titre `h2` du bloc. Les tableaux de métadonnées (lieu, appareil) sont ignorés."""
    heading = _first(node, "h2")
    if heading is not None:
        return "\n".join(heading.all_text()).strip()
    parts = [t for t in _text_outside_tables(node) if not _parse_date(t) and not MEDIA_SRC.search(t)]
    return "\n".join(parts).strip()


def _first(node: Node, tag: str) -> Node | None:
    for child in node.children:
        if child.tag == tag:
            return child
        found = _first(child, tag)
        if found is not None:
            return found
    return None


def _text_outside_tables(node: Node) -> list[str]:
    if node.tag == "table":
        return []
    out = [t for t in node.text if t]
    for child in node.children:
        out += _text_outside_tables(child)
    return out


def _parse_date(text: str) -> datetime | None:
    text = text.strip()
    if len(text) > 40:
        return None
    for pattern, order in ((DATE_MDY, "mdy"), (DATE_DMY, "dmy")):
        m = pattern.fullmatch(text)
        if not m:
            continue
        if order == "mdy":
            month_name, day, year, hour, minute, ampm = m.groups()
        else:
            day, month_name, year, hour, minute = m.groups()
            ampm = None
        month = MONTHS.get(month_name.lower().rstrip("."))
        if not month:
            continue
        h = int(hour or 12)
        if ampm:
            h = h % 12 + (12 if ampm.lower() == "pm" else 0)
        try:
            return datetime(int(year), month, int(day), h, int(minute or 0), tzinfo=UTC)
        except ValueError:
            return None
    return None
