"""Traduit automatiquement DINIZ par DeepL (offre gratuite), langue par langue, depuis l'anglais relu à la main.

    uv run --project backend python tools/i18n/translate.py                # ce que le quota du mois permet
    uv run --project backend python tools/i18n/translate.py --dry          # ce qui serait traduit, sans rien envoyer
    uv run --project backend python tools/i18n/translate.py --lang de,it
    uv run --project backend python tools/i18n/translate.py --lang de --redo   # retraduit une langue en entier

- DeepL part de l'anglais, traduit et relu à la main : c'est sa langue la plus sûre, et l'anglais tient déjà le
  glossaire de DINIZ (studio, open call, salon, tier…), qui reste ainsi le même d'une phrase à l'autre. La clé reste
  le français.
- Les langues viennent de tools/i18n/languages.json, dans l'ordre (les plus parlées d'abord). Celles faites à la main
  (« done_by_hand ») ne sont jamais retouchées.
- Une phrase déjà traduite ailleurs (app iPhone, serveur) n'est pas renvoyée : le quota sert au neuf.
- Une langue n'arrive dans l'app que traduite en entier ; si le quota du mois ne suffit pas (une réserve est gardée pour
  les textes à venir), on s'arrête et on reprend le mois suivant. À relancer après chaque nouveau texte.
- Gardés tels quels : les emplacements (%@, %lld, {handle}), les noms Diniz, Collab et Infinite, les espaces en bord,
  le gras (**…**), les retours à la ligne. Chaque emplacement part avec une valeur d'exemple (un nombre, un nom), pour
  que DeepL le place et accorde la phrase autour ; une forme de pluriel part avec un nombre de sa catégorie (few : 3…).
- Les traductions automatiques sont marquées « à relire » dans le catalogue de l'iPhone. Un texte qui revient abîmé
  (emplacement perdu ou collé à un mot, guillemets vides…) est retenté, emplacements tels quels, puis depuis le
  français ; s'il l'est encore, il garde l'anglais et il est listé à la fin : une langue arrive toujours entière.
- Les réponses de DeepL sont gardées dans tools/i18n/.cache (hors git) : relancer l'outil ne repaie rien.

La clé est dans backend/.env (DINIZ_DEEPL_API_KEY) ; elle n'est jamais affichée.
"""

import argparse
import hashlib
import html
import json
import re
import sys
import time
import urllib.error
import urllib.request
from dataclasses import dataclass
from pathlib import Path
from typing import Any

sys.path.insert(0, str(Path(__file__).parent))
import server_check

ROOT = Path(__file__).resolve().parents[2]
LANGUAGES_FILE = ROOT / "tools" / "i18n" / "languages.json"
HINTS_FILE = ROOT / "tools" / "i18n" / "hints.json"
IOS_CATALOG = ROOT / "ios" / "App" / "Localizable.xcstrings"
IOS_PLIST = ROOT / "ios" / "App" / "InfoPlist.xcstrings"
PBXPROJ = ROOT / "ios" / "DINIZ.xcodeproj" / "project.pbxproj"
SERVER_LOCALES = ROOT / "backend" / "app" / "locales"
ENV = ROOT / "backend" / ".env"

SOURCE = "en"  # la langue d'où part DeepL
IOS_SPEC = re.compile(r"%(\d+\$)?(lld|ld|d|@|s|f|\.\d+f|lf|%)")  # %s : les gabarits Android
SERVER_FIELD = re.compile(r"\{(\w+)\}")
PLACE = re.compile(r"%(\d+\$)?(lld|ld|d|@|s|f|\.\d+f|lf)|\{\w+\}")
INTEGER = re.compile(r"%(\d+\$)?(lld|ld|d)$")
DECIMAL = re.compile(r"%(\d+\$)?(f|\.\d+f|lf)$")
NUMBER_FIELDS = {"n", "count", "points", "max", "min", "minutes", "hours", "days", "size", "total", "rank", "limit"}
NUMBER = re.compile(r"%(\d+\$)?(lld|ld|d)|\{(" + "|".join(sorted(NUMBER_FIELDS)) + r")\}")
BRANDS = ("Diniz", "Collab", "Infinite")
KEEP = {"Aa", "Diniz", "Collab", "Infinite", "LLLL yyyy", "d MMM", "2×", "SIRET", "Instrument Serif", "Inter Tight"}
BATCH = 50  # textes par demande (limite de DeepL)
SHORT_WORDS = 3  # un libellé de 3 mots au plus part en liste avec ses voisins d'écran
GROUP = 40  # libellés par liste
RESERVE = 30_000  # caractères gardés chaque mois pour les textes à venir
DEEPL_CODES = {"fil": "TL"}  # nos codes (ceux d'iOS) → ceux de DeepL, quand ils diffèrent
# Le registre : on tutoie (du, tu, ты…), sauf là où une app ne parle pas en langage familier : en japonais, la forme
# polie (です・ます), celle de toutes les apps, et non la forme simple, qui sonne brusque.
FORMALITY = {"JA": "prefer_more"}
NO_SPACES = {"ja", "zh-Hans", "zh-Hant", "th"}  # langues qui n'écrivent pas d'espace entre les mots
GLUED_OK = NO_SPACES | {"he", "ar"}  # langues où un mot peut se coller à une valeur (préfixes de l'hébreu…)
# Langues où un nombre porte son mot collé, à bon droit : compteurs du coréen (« 5개 »), rangs du turc (« 3. adım »),  # noqa: RUF003
# suffixes du tchèque, du slovaque, du hongrois, du finnois (« 5krát », « 5-ször », « 5:n »).
NUMBER_GLUED_OK = GLUED_OK | {"ko", "tr", "cs", "sk", "hu", "fi"}
# Le nombre d'exemple de chaque catégorie de pluriel (règles CLDR) ; languages.json peut le préciser par langue.
SAMPLES = {"zero": "0", "one": "1", "two": "2", "few": "3", "many": "5", "other": "12"}
UNTRANSLATED = "pas traduite"
EMPTY_QUOTES = re.compile(r"„“|“”|\"\"|«\s*»|‹\s*›|「」|『』|''|‚‘|”“")  # noqa: RUF001 (les guillemets des langues)
CONTEXT = (
    "User interface texts of a mobile app, Diniz: a social network where creators publish their original works "
    "(photo, film, music, art). There are no likes: people give aura to a work, points up or down. Vocabulary: a work "
    "is a published creation; the studio is a creator's profile page; a salon is a themed space (Cinema, Music…); an "
    "open call is a call for entries, a contest, never a phone call; a battle is a duel between works; a tier is a "
    "level; the feed is the stream of works. Text inside x tags is a value filled in by the app (a name, a title, a "
    "number, a date). Short texts are buttons, tabs and titles. Direct and warm tone; address the user informally."
)


# ─── Protéger ce qui ne se traduit pas ───


@dataclass(frozen=True)
class Protected:
    xml: str
    lead: str
    trail: str
    places: list[str]
    core: str  # le texte source, sans ses espaces de bord
    samples: list[str]  # la valeur envoyée dans chaque balise x, qui doit revenir telle quelle


def protect(text: str, count: str = SAMPLES["other"], raw: bool = False) -> Protected:
    """Le texte prêt pour DeepL (XML) : chaque emplacement devient une balise x, avec une valeur d'exemple (le premier
    nombre prend `count`, le nombre d'une forme de pluriel), ou l'emplacement lui-même si `raw`."""
    lead, core, trail = text[: len(text) - len(text.lstrip())], text.strip(), text[len(text.rstrip()) :]
    places: list[str] = []

    def place(match: re.Match[str]) -> str:
        places.append(match.group(0))
        return f"\u0000{len(places) - 1}\u0000"

    xml = IOS_SPEC.sub(place, core)
    xml = SERVER_FIELD.sub(place, xml)
    # L'apostrophe en entité : brute juste après une balise (« %@'s account »), elle fait couper la phrase à DeepL.
    xml = html.escape(xml, quote=False).replace("'", "&apos;")
    numbers = 0
    samples: list[str] = [""] * len(places)

    def tag(match: re.Match[str]) -> str:
        nonlocal numbers
        i = int(match.group(1))
        p = places[i]
        if raw or p == "%%":
            sample = "%" if p == "%%" else html.escape(p)
        elif INTEGER.match(p) or (p.startswith("{") and p[1:-1] in NUMBER_FIELDS):
            sample = count if numbers == 0 else SAMPLES["other"]
            numbers += 1
        elif DECIMAL.match(p):
            sample = "2.5"
        else:
            sample = f"X{i + 1}"
        samples[i] = sample
        return f'<x i="{i}">{sample}</x>'

    xml = re.sub("\u0000(\\d+)\u0000", tag, xml)
    xml = xml.replace("\n", "<br/>")
    xml = re.sub(r"\*\*(.+?)\*\*", r"<b>\1</b>", xml)
    for brand in BRANDS:
        xml = re.sub(rf"\b{brand}\b", f"<k>{brand}</k>", xml)
    return Protected(xml, lead, trail, places, core, samples)


def balanced_break(text: str) -> str:
    """Un retour à la ligne perdu par DeepL, remis à l'espace le plus proche du milieu (« Lancer\\nun projet »)."""
    spaces = [i for i, c in enumerate(text) if c == " "]
    if not spaces:
        return text
    cut = min(spaces, key=lambda i: abs(i - len(text) / 2))
    return text[:cut] + "\n" + text[cut + 1 :]


def recover(translated: str, p: Protected) -> str:
    """Une balise x perdue par DeepL, sa valeur d'exemple restée seule dans le texte (« 没有与“X1”匹配 ») : remise
    autour de cette valeur, si elle n'y paraît qu'une fois hors des balises."""
    present = {int(i) for i in re.findall(r'<x i="(\d+)"', translated)}
    for i, sample in enumerate(p.samples):
        if i in present or not sample or sample in ("%",):
            continue
        outside = re.sub(r"<x[^>]*>.*?</x>", lambda m: "\0" * len(m.group(0)), translated, flags=re.S)
        hits = list(re.finditer(rf"(?<![A-Za-z0-9]){re.escape(sample)}(?![0-9])", outside))
        if len(hits) == 1:
            at = hits[0]
            translated = translated[: at.start()] + f'<x i="{i}">{sample}</x>' + translated[at.end() :]
    return translated


def restore(translated: str, p: Protected, spaced: bool = True) -> str:
    """Le texte traduit, ses emplacements remis (numérotés s'ils ont changé d'ordre), ses espaces de bord rendus."""
    translated = recover(translated, p)
    order = [int(i) for i in re.findall(r'<x i="(\d+)"', translated)]
    if sorted(order) != list(range(len(p.places))):
        raise ValueError("emplacements perdus ou doublés")
    arguments = [i for i, place in enumerate(p.places) if place != "%%" and not place.startswith("{")]
    explicit = any(re.match(r"%\d+\$", place) for place in p.places)
    moved = [i for i in order if i in arguments] != arguments
    positional = moved and not explicit

    def back(match: re.Match[str]) -> str:
        i = int(match.group(1) or match.group(2))
        original = p.places[i]
        if positional and i in arguments:
            original = re.sub(r"^%", f"%{arguments.index(i) + 1}$", original)
        if match.group(2) is None:
            return original
        # Les balises x ne sont pas « à ignorer » (DeepL y collerait des terminaisons : « 1er », « 12-Spots ») : il les
        # lit, et y range parfois ce qui suit la valeur (« <x>„X1“</x> », « <x>12件</x> », « <x>X1を</x> »).
        # Chacune doit rendre sa valeur, à la mise en forme d'un nombre près ; ce qui l'entoure dans la balise reste
        # autour.
        content = html.unescape(match.group(3))
        sample = html.unescape(p.samples[i])
        at, size = content.find(sample), len(sample)
        if at < 0 and re.fullmatch(r"[\d.,]+", sample) and (number := re.search(r"\d[\d.,]*", content)):
            at, size = number.start(), len(number.group(0))
        if at < 0 or content[:at][-1:].isdigit() or content[at + size :][:1].isdigit():
            raise ValueError("valeur d'exemple changée")  # absente, ou devenue un autre nombre (« 112 »)
        return html.escape(content[:at], quote=False) + original + html.escape(content[at + size :], quote=False)

    text = re.sub(r"<k>(.*?)</k>", r"\1", translated)
    text = re.sub(r"<b>(\s*)(.+?)(\s*)</b>", r"\1**\2**\3", text)
    text = re.sub(r"[ \t]*<br\s*/>[ \t]*", "\n", text)
    text = re.sub(r'<x i="(\d+)"\s*/>|<x i="(\d+)">(.*?)</x>', back, text, flags=re.S)
    text = html.unescape(text).strip()
    if p.core.count("\n") == 1 and "\n" not in text and spaced:
        text = balanced_break(text)
    if "\u00a0" in p.core and "\u00a0" not in text:
        # Une espace insécable de la source (« 4 suites » jamais coupé) : rendue entre le nombre et le mot qui suit.
        text = re.sub(r"(%(?:\d+\$)?(?:lld|ld|d)|\d) (?=\S)", "\\1\u00a0", text, count=p.core.count("\u00a0"))
    return p.lead + text + p.trail


def doubt(source: str, result: str, lang: str) -> str | None:
    """Ce qui semble mal revenu de DeepL, ou None."""
    if lang not in GLUED_OK:
        source_glued = any(m.start() > 0 and source[m.start() - 1].isalpha() for m in PLACE.finditer(source))
        if not source_glued and any(m.start() > 0 and result[m.start() - 1].isalpha() for m in PLACE.finditer(result)):
            return "emplacement collé à un mot"
        # Un nombre suivi d'une espace dans l'anglais, collé dans la traduction : « %llder Urheber », « %lld-Anfragen »,
        # ou devenu un rang (« %lld. Fortsetzung »).
        spaced_numbers = [m for m in NUMBER.finditer(source) if source[m.end() : m.end() + 1].isspace()]
        if (
            lang not in NUMBER_GLUED_OK
            and spaced_numbers
            and any(
                result[m.end() : m.end() + 1].isalpha()
                or result[m.end() : m.end() + 2] in (". ", ".\u00a0")
                or (result[m.end() : m.end() + 1] == "-" and result[m.end() + 1 : m.end() + 2].isalpha())
                for m in NUMBER.finditer(result)
            )
        ):
            return "nombre collé à un mot"
    if len(result.strip()) > 2.5 * len(source.strip()) + 10:
        return "bien plus longue que l'anglais"
    if result.strip() == source.strip() and len(re.sub(r"[^A-Za-zÀ-ÿ]", "", source)) >= 3:
        return UNTRANSLATED  # « Clear » laissé tel quel : retenté depuis le français (« Effacer » → « Löschen »)
    if EMPTY_QUOTES.search(result) and not EMPTY_QUOTES.search(source):
        return "guillemets vides"
    if result.count("**") != source.count("**"):
        return "gras perdu"
    if source.count("\n") != result.count("\n") and lang not in NO_SPACES:
        return "retour à la ligne perdu"
    return None


# ─── DeepL ───


class RefusedError(Exception):
    """DeepL refuse la demande pour cette langue (réglage non pris en charge…)."""


class DeepL:
    def __init__(self, key: str) -> None:
        self._key = key
        self._base = "https://api-free.deepl.com" if key.endswith(":fx") else "https://api.deepl.com"

    def _call(self, path: str, body: dict[str, Any] | None = None) -> Any:
        headers = {"Authorization": f"DeepL-Auth-Key {self._key}"}
        data = None
        if body is not None:
            headers["Content-Type"] = "application/json"
            data = json.dumps(body).encode()
        for attempt in range(4):
            request = urllib.request.Request(self._base + path, data=data, headers=headers)
            try:
                with urllib.request.urlopen(request, timeout=60) as response:
                    return json.loads(response.read().decode("utf-8"))
            except urllib.error.HTTPError as e:
                if e.code in (429, 500, 502, 503, 504) and attempt < 3:
                    time.sleep(2 * (attempt + 1))
                    continue
                if e.code == 456:
                    raise SystemExit("Quota DeepL du mois atteint : on reprendra le mois prochain.") from None
                if e.code == 403:
                    raise SystemExit("Clé DeepL refusée : vérifie DINIZ_DEEPL_API_KEY dans backend/.env.") from None
                if e.code == 400:
                    raise RefusedError(e.read().decode("utf-8", "replace")[:200]) from None
                raise
        raise SystemExit("DeepL ne répond pas.")

    def targets(self) -> set[str]:
        return {lang["language"].upper() for lang in self._call("/v2/languages?type=target")}

    def remaining(self) -> int:
        usage = self._call("/v2/usage")
        return int(usage["character_limit"]) - int(usage["character_count"])

    def translate(self, texts: list[str], target: str, source: str = SOURCE, cache: "Cache | None" = None) -> list[str]:
        """Les textes traduits ; ceux déjà dans le cache ne sont pas renvoyés (ni payés une seconde fois)."""
        cache = cache or Cache(None)
        todo = [t for t in dict.fromkeys(texts) if cache.get(source, t) is None]
        for start in range(0, len(todo), BATCH):
            batch = todo[start : start + BATCH]
            body = {**settings_for(target), "text": batch, "source_lang": source.upper(), "target_lang": target}
            for text, result in zip(batch, self._call("/v2/translate", body)["translations"], strict=True):
                cache.put(source, text, result["text"])
            cache.save()
        return [cache.get(source, t) or "" for t in texts]


# Les réglages de chaque demande ; en changer vide le cache (les réponses gardées ne vaudraient plus).
SETTINGS: dict[str, Any] = {
    "tag_handling": "xml",
    "ignore_tags": ["k"],
    "formality": "prefer_less",
    "context": CONTEXT,
}
CACHE = ROOT / "tools" / "i18n" / ".cache"


def settings_for(target: str) -> dict[str, Any]:
    """Les réglages d'une demande vers une langue de DeepL (« JA ») : SETTINGS, et son registre s'il diffère."""
    return {**SETTINGS, "formality": FORMALITY.get(target, SETTINGS["formality"])}


class Cache:
    """Les réponses de DeepL déjà payées, par langue (tools/i18n/.cache, hors git) : relancer l'outil, après un arrêt
    ou un essai raté, ne les repaie pas."""

    def __init__(self, lang: str | None) -> None:
        self._path = CACHE / f"{lang}.json" if lang else None
        settings = settings_for(deepl_code(lang)) if lang else SETTINGS
        self._stamp = hashlib.sha256(json.dumps(settings, sort_keys=True).encode()).hexdigest()[:16]
        self._data: dict[str, str] = {}
        if self._path and self._path.exists():
            saved = json.loads(self._path.read_text(encoding="utf-8"))
            if saved.get("settings") == self._stamp:
                self._data = saved["results"]

    def get(self, source: str, text: str) -> str | None:
        return self._data.get(f"{source}|{text}")

    def put(self, source: str, text: str, result: str) -> None:
        self._data[f"{source}|{text}"] = result

    def save(self) -> None:
        if self._path:
            self._path.parent.mkdir(exist_ok=True)
            payload = {"settings": self._stamp, "results": self._data}
            self._path.write_text(json.dumps(payload, ensure_ascii=False), encoding="utf-8")


def deepl_code(code: str) -> str:
    return DEEPL_CODES.get(code, code).upper()


def read_key() -> str:
    if ENV.exists():
        for line in ENV.read_text().splitlines():
            if line.startswith("DINIZ_DEEPL_API_KEY=") and line.split("=", 1)[1].strip():
                return line.split("=", 1)[1].strip()
    raise SystemExit("Pas de clé DeepL : ajoute DINIZ_DEEPL_API_KEY dans backend/.env.")


# ─── Ce qu'il y a à traduire ───


def value_of(entry: dict[str, Any], lang: str) -> str | None:
    unit = entry.get("localizations", {}).get(lang, {}).get("stringUnit")
    return unit["value"] if unit else None


def forms_of(entry: dict[str, Any], lang: str) -> dict[str, str] | None:
    plural = entry.get("localizations", {}).get(lang, {}).get("variations", {}).get("plural")
    return {f: v["stringUnit"]["value"] for f, v in plural.items()} if plural else None


@dataclass(frozen=True)
class Job:
    """Un texte à faire traduire : sa clé de mémoire (le texte français ; « clé␁forme » pour une forme de pluriel),
    l'anglais envoyé, le français d'origine (envoyé si l'anglais revient abîmé), le nombre d'exemple."""

    memo: str
    english: str
    french: str
    count: str = SAMPLES["other"]


# Les essais successifs d'un texte : l'anglais avec ses valeurs d'exemple ; l'anglais, emplacements tels quels ; le
# français d'origine. Ce qui revient abîmé des trois garde l'anglais, signalé à relire : une langue arrive entière.
ATTEMPTS = ((SOURCE, False), (SOURCE, True), ("fr", False))


def unit(value: str) -> dict[str, Any]:
    return {"stringUnit": {"state": "needs_review", "value": value}}


def add_region(code: str) -> None:
    text = PBXPROJ.read_text()
    block = re.search(r"knownRegions = \((.*?)\);", text, re.S)
    if block is None or re.search(rf'[\s,]"?{re.escape(code)}"?,', block.group(1)):
        return
    name = f'"{code}"' if "-" in code else code
    text = text.replace(block.group(0), block.group(0).replace("Base,", f"{name},\n\t\t\t\tBase,"))
    PBXPROJ.write_text(text)


def short(job: Job) -> bool:
    """Un libellé de quelques mots, sans valeur ni mise en forme (« Clair », « Candidatures ») : seul, il est ambigu."""
    text = job.french
    return (
        "\u0001" not in job.memo
        and len(text.split()) <= SHORT_WORDS
        and not IOS_SPEC.search(text)
        and not SERVER_FIELD.search(text)
        and "\n" not in text
        and "**" not in text
    )


def lists(jobs: list[Job], screens: dict[str, str]) -> tuple[list[str], list[list[tuple[Job, Protected]]]]:
    """Les listes de libellés courts, une (ou plusieurs, par GROUP) par écran, et leurs membres."""
    by_screen: dict[str, list[Job]] = {}
    for job in jobs:
        if short(job) and job.memo in screens:
            by_screen.setdefault(screens[job.memo], []).append(job)
    texts: list[str] = []
    members: list[list[tuple[Job, Protected]]] = []
    for _, items in sorted(by_screen.items()):
        items.sort(key=lambda j: j.memo)
        for start in range(0, len(items), GROUP):
            chunk = [(j, protect(j.english)) for j in items[start : start + GROUP]]
            texts.append(", ".join(f'<l i="{i}">{p.xml}</l>' for i, (_, p) in enumerate(chunk)))
            members.append(chunk)
    return texts, members


def grouped(deepl: Any, jobs: list[Job], lang: str, cache: Cache | None, screens: dict[str, str]) -> dict[Job, str]:
    """Les libellés courts, envoyés en listes par écran (« Light, Dark, System ») : chacun y prend le sens que lui
    donnent ses voisins (Hell, pas Leicht). Rend ceux revenus intacts ; les autres repartent un par un."""
    texts, members = lists(jobs, screens)
    out: dict[Job, str] = {}
    if not texts:
        return out
    spaced = lang not in NO_SPACES
    for chunk, result in zip(members, deepl.translate(texts, deepl_code(lang), SOURCE, cache), strict=True):
        for m in re.finditer(r'<l i="(\d+)">(.*?)</l>', result, re.S):
            i = int(m.group(1))
            if i >= len(chunk) or "<l" in m.group(2):
                continue
            job, p = chunk[i]
            try:
                value = restore(m.group(2), p, spaced).rstrip(",، ")
            except ValueError:
                continue
            core = value.strip()
            if not core or re.search(r"<[^>]+>", core):
                continue
            # Dans une liste, DeepL met parfois une minuscule ou ôte les capitales : le libellé garde celles de
            # l'anglais.
            first = re.match(r"[A-Za-zÀ-ÿ0-9]+", core)
            if p.core.isupper() and not core.isupper():
                value = value.upper()
            elif p.core[:1].isupper() and core[:1].islower() and not (first and first.group(0) in p.core):
                value = value.replace(core, core[:1].upper() + core[1:], 1)  # pas « iPhone », écrit ainsi en anglais
            out[job] = p.lead + value.strip() + p.trail
    return out


def run(
    deepl: Any, jobs: list[Job], lang: str, cache: Cache | None = None, screens: dict[str, str] | None = None
) -> tuple[dict[Job, str], list[tuple[Job, str, str]]]:
    """Traduit les textes : les libellés courts en listes par écran, puis chaque texte restant, essai après essai
    (ATTEMPTS) ; rend chaque traduction, et ceux qui restent à relire."""
    spaced = lang not in NO_SPACES
    done: dict[Job, str] = {}
    reasons: dict[Job, str] = {}
    if screens:
        for job, value in grouped(deepl, jobs, lang, cache, screens).items():
            if doubt(job.english, value, lang) is None:
                done[job] = value
    todo = [j for j in jobs if j not in done]
    for source, raw in ATTEMPTS:
        if not todo:
            break
        protected = [protect(j.english if source == SOURCE else j.french, j.count, raw) for j in todo]
        results = deepl.translate([p.xml for p in protected], deepl_code(lang), source, cache)
        again: list[Job] = []
        for job, p, result in zip(todo, protected, results, strict=True):
            try:
                value = restore(result, p, spaced)
            except ValueError:
                again.append(job)
                continue
            reason = doubt(p.lead + p.core + p.trail, value, lang)
            if reason is None or job not in done:
                # Un essai net remplace un essai douteux ; entre deux douteux, le premier reste.
                done[job] = value
                if reason is None:
                    reasons.pop(job, None)
                else:
                    reasons[job] = reason
            if reason is not None:
                again.append(job)
        todo = again
    for job in todo:
        if job not in done:
            done[job] = job.english
            reasons[job] = "gardée en anglais, DeepL l'abîmait"
        elif reasons.get(job) == UNTRANSLATED:
            del reasons[job]  # resté pareil après trois essais : un mot qui se dit ainsi (« Studio », « Film »)
    return done, [(j, done[j], reasons[j]) for j in jobs if j in reasons]


def screens_of(
    catalog: dict[str, Any], plist: dict[str, Any], places: dict[str, str], derived: Path | None
) -> dict[str, str]:
    """L'écran de chaque texte français : le fichier Swift où l'app l'emploie (d'après sa dernière compilation), le
    fichier du serveur où il est écrit. Vide sans compilation de l'app."""
    import ios_check

    try:
        keys, _ = ios_check.extracted(derived or ios_check.latest_build())
    except SystemExit:
        return {}
    if not keys:
        return {}
    screens: dict[str, str] = {}
    for table in (catalog, plist):
        for key, entry in table["strings"].items():
            if key in keys:
                screens.setdefault(value_of(entry, "fr") or key, sorted(keys[key])[0])
    for message, where in places.items():
        screens.setdefault(message, where.rsplit(":", 1)[0])
    return screens


ANDROID_ONLY = ROOT / "tools" / "i18n" / "android_only.json"


def android(only: str | None, dry: bool) -> None:
    """Les phrases propres à Android (tools/i18n/android_only.json), depuis leur anglais fait à la main : chaque
    langue de DeepL qui en manque, tant que le quota du mois le permet. Les ressources s'écrivent ensuite avec
    android_i18n.py resources."""
    import android_i18n
    import scan_kotlin

    config = json.loads(LANGUAGES_FILE.read_text())
    entries: dict[str, dict[str, Any]] = json.loads(ANDROID_ONLY.read_text())
    wanted = [lang for lang in config["languages"] if lang["code"] not in config["done_by_hand"]]
    if only:
        wanted = [lang for lang in wanted if lang["code"] in only.split(",")]
    # L'écran de chaque phrase : le fichier Kotlin qui l'emploie (les libellés courts partent en listes).
    screens: dict[str, str] = {}
    for path in scan_kotlin.sources():
        for m in android_i18n.CALL_TR.finditer(path.read_text()):
            screens.setdefault(android_i18n.decode(m.group(1)), path.name)
    deepl = None if dry else DeepL(read_key())
    remaining = deepl.remaining() if deepl else 1_000_000
    print(f"Quota DeepL restant ce mois-ci : {remaining} caractères")
    for lang in wanted:
        code = lang["code"]
        samples = {**SAMPLES, **lang.get("samples", {})}
        jobs: list[Job] = []
        for french, entry in entries.items():
            english = entry.get(SOURCE)
            if code in entry or english is None:
                continue
            if isinstance(english, dict):
                for form in lang["plural"]:
                    pick = "one" if form == "one" and "one" in english else "other"
                    jobs.append(Job(f"{french}\u0001{form}", english[pick], french, samples[form]))
            else:
                jobs.append(Job(french, english, french))
        if not jobs:
            print(f"{code} : déjà complète")
            continue
        size = sum(len(j.english) for j in jobs)
        if size > remaining:
            print(f"{code} : {size} caractères, le quota du mois n'y suffit plus ({remaining}) : le mois prochain")
            break
        print(f"{code} : {len(jobs)} textes à traduire, {size} caractères")
        if dry:
            remaining -= size
            continue
        assert deepl is not None
        try:
            done, doubtful = run(deepl, jobs, code, Cache(code), screens)
        except RefusedError as e:
            print(f"{code} : DeepL refuse la demande ({e}), langue sautée")
            continue
        for job, value in done.items():
            french, _, form = job.memo.partition("\u0001")
            if form:
                entries[french].setdefault(code, {})[form] = value
            else:
                entries[french][code] = value
        ANDROID_ONLY.write_text(json.dumps(entries, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
        remaining = deepl.remaining()
        print(f"{code} : ajoutée ({len(done)} textes)")
        for job, value, reason in doubtful:
            print(f"   à relire ({reason}) : {job.english!r} → {value!r}")


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--dry", action="store_true")
    ap.add_argument("--lang")
    ap.add_argument("--redo", action="store_true", help="retraduire en entier les langues choisies")
    ap.add_argument("--android", action="store_true", help="les phrases propres à Android (android_only.json)")
    ap.add_argument(
        "--derived", type=Path, help="la compilation où lire l'écran de chaque phrase (…/Intermediates.noindex)"
    )
    a = ap.parse_args()
    if a.android:
        android(a.lang, a.dry)
        return
    if a.redo and not a.lang:
        raise SystemExit("--redo se donne avec --lang : retraduire une langue choisie, pas toutes.")
    config = json.loads(LANGUAGES_FILE.read_text())
    wanted = [lang for lang in config["languages"] if lang["code"] not in config["done_by_hand"]]
    if a.lang:
        chosen = set(a.lang.split(","))
        wanted = [lang for lang in wanted if lang["code"] in chosen]
    catalog = json.loads(IOS_CATALOG.read_text())
    plist = json.loads(IOS_PLIST.read_text())
    places = server_check.messages()
    messages = sorted(places)
    english_server = json.loads((SERVER_LOCALES / f"{SOURCE}.json").read_text())
    deepl = None if a.dry else DeepL(read_key())
    supported = deepl.targets() if deepl else None
    remaining = deepl.remaining() if deepl else 1_000_000
    print(f"Quota DeepL restant ce mois-ci : {remaining} caractères (réserve gardée : {RESERVE})")

    # Les textes simples (français → anglais) et les phrases à pluriel (clé → formes anglaises). Une phrase que
    # l'anglais de l'app laisse ambiguë part avec l'anglais de hints.json (« 1 following » → « 1 subscription »).
    hints = json.loads(HINTS_FILE.read_text())["hints"] if HINTS_FILE.exists() else {}
    simple: dict[str, str] = {}
    plurals: dict[str, dict[str, str]] = {}
    for table in (catalog, plist):
        for key, entry in table["strings"].items():
            if entry.get("shouldTranslate") is False:
                continue
            french = value_of(entry, "fr") or key
            if (forms := forms_of(entry, SOURCE)) is not None:
                plurals[key] = hints[key] if isinstance(hints.get(key), dict) else forms
            elif (english := value_of(entry, SOURCE)) is not None:
                simple.setdefault(french, hints[key] if isinstance(hints.get(key), str) else english)
    for message in messages:
        simple.setdefault(message, english_server.get(message, message))
    screens = screens_of(catalog, plist, places, a.derived)
    if not screens:
        print("Pas de compilation de l'app trouvée (--derived) : les libellés courts partiront un par un.")
    missing_english = [m for m in messages if m not in english_server]
    if missing_english:
        print(f"{len(missing_english)} messages du serveur sans anglais : envoyés tels quels (à traduire en anglais)")

    for lang in wanted:
        code = lang["code"]
        if supported is not None and deepl_code(code) not in supported:
            print(f"{code} : DeepL ne propose pas cette langue, sautée")
            continue
        samples = {**SAMPLES, **lang.get("samples", {})}
        server_path = SERVER_LOCALES / f"{code}.json"
        server = {} if a.redo or not server_path.exists() else json.loads(server_path.read_text())
        known: dict[str, str] = dict(server)
        if not a.redo:
            for table in (catalog, plist):
                for key, entry in table["strings"].items():
                    if (value := value_of(entry, code)) is not None:
                        known.setdefault(value_of(entry, "fr") or key, value)
        jobs: list[Job] = [
            Job(french, english, french)
            for french, english in simple.items()
            if french not in known and french not in KEEP and english not in KEEP
        ]
        for key, forms in plurals.items():
            have = None if a.redo else forms_of(catalog["strings"][key], code)
            if have is not None and set(have) == set(lang["plural"]):
                continue
            french_forms = forms_of(catalog["strings"][key], "fr") or {}
            for form in lang["plural"]:
                pick = "one" if form == "one" and "one" in forms else "other"
                jobs.append(Job(f"{key}\u0001{form}", forms[pick], french_forms.get(pick, key), samples[form]))
        cache = Cache(code)
        # Ce qui coûtera : les textes dont la réponse n'est pas déjà dans le cache.
        texts, members = lists(jobs, screens)
        listed = {job for chunk in members for job, _ in chunk}
        size = sum(len(t) for t in texts if cache.get(SOURCE, t) is None) + sum(
            len(j.english)
            for j in jobs
            if j not in listed and cache.get(SOURCE, protect(j.english, j.count).xml) is None
        )
        if not jobs:
            print(f"{code} : déjà complète")
            continue
        # La réserve du mois sert aux textes nouveaux des langues déjà là : elle n'empêche que d'en ouvrir une nouvelle.
        if size > remaining - (RESERVE if not server_path.exists() else 0):
            print(f"{code} : {size} caractères, le quota du mois n'y suffit plus ({remaining}) : le mois prochain")
            break
        print(f"{code} : {len(jobs)} textes à traduire, {size} caractères")
        if a.dry:
            remaining -= size
            continue
        assert deepl is not None
        try:
            done, doubtful = run(deepl, jobs, code, cache, screens)
        except RefusedError as e:
            print(f"{code} : DeepL refuse la demande ({e}), langue sautée")
            continue
        remaining = deepl.remaining()
        for job, value in done.items():
            known[job.memo] = value

        translated = {j.memo for j in done}

        def final(french: str, known: dict[str, str] = known) -> str:
            return french if french in KEEP or simple.get(french) in KEEP else known[french]

        for table in (catalog, plist):
            for key, entry in table["strings"].items():
                if entry.get("shouldTranslate") is False:
                    continue
                if key in plurals:
                    ours = {j.memo.split("\u0001")[1]: v for j, v in done.items() if j.memo.startswith(key + "\u0001")}
                    if ours:
                        entry.setdefault("localizations", {})[code] = {
                            "variations": {"plural": {f: unit(ours[f]) for f in lang["plural"]}}
                        }
                elif SOURCE in entry.get("localizations", {}):
                    french = value_of(entry, "fr") or key
                    if value_of(entry, code) is None or a.redo or french in translated:
                        entry.setdefault("localizations", {})[code] = unit(final(french))
        server_path.write_text(
            json.dumps({m: final(m) for m in messages}, ensure_ascii=False, indent=1) + "\n", encoding="utf-8"
        )
        IOS_CATALOG.write_text(json.dumps(catalog, ensure_ascii=False, indent=2, sort_keys=True) + "\n")
        IOS_PLIST.write_text(json.dumps(plist, ensure_ascii=False, indent=2, sort_keys=True) + "\n")
        add_region(code)
        print(f"{code} : ajoutée à l'app et au serveur ({len(done)} textes)")
        for job, value, reason in doubtful:
            print(f"   à relire ({reason}) : {job.english!r} → {value!r}")


if __name__ == "__main__":
    main()
