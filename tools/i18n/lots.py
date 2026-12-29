"""Traduire Diniz par lots, sans DeepL : ce qui manque à chaque langue part dans des fichiers à remplir, qui reviennent
dans l'iPhone, le serveur et Android une fois vérifiés.

    uv run --project backend python tools/i18n/lots.py exporter          # écrit les lots à traduire
    uv run --project backend python tools/i18n/lots.py verifier de       # ce qui manque ou s'est abîmé ; code 1 sinon
    uv run --project backend python tools/i18n/lots.py importer de,it    # range les langues vérifiées à leur place

Dans tools/i18n/.cache/lots/ (hors git) :
- a-traduire/lot-N.txt : « [id] », le français, l'anglais relu à la main, rangés par écran (l'écran donne le sens) ;
- <langue>/deja.txt : ce que la langue a déjà, une phrase par ligne, pour garder les mêmes mots ;
- <langue>/lot-N.txt : à remplir, « id|traduction » par ligne ; « id.one|… » pour chaque forme d'un pluriel ; un
  retour à la ligne s'écrit \\n ;
- <langue>/corrections.txt (facultatif) : « id|traduction » pour reprendre une phrase de deja.txt.

Les valeurs (%1$@, %2$lld, {handle}) sont numérotées ou nommées : elles peuvent changer d'ordre, jamais se perdre.
Après l'import : android_i18n.py resources, puis les contrôles du README.
"""

import json
import re
import sys
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any

sys.path.insert(0, str(Path(__file__).parent))
import android_i18n
import scan_kotlin
import server_check
import translate as deepl

WORK = deepl.CACHE / "lots"
SOURCES = WORK / "a-traduire"
SIZE = 300  # phrases par lot
NUMBERED = re.compile(r"%(?:(\d+)\$)?(lld|ld|d|@|s|f|\.\d+f|lf)")


@dataclass
class Item:
    """Une phrase : où elle va (« ios », « plist », « serveur », « android »), sa clé, ses textes. Un pluriel a ses
    formes, les autres une seule, sous « »."""

    id: str
    place: str
    key: str
    french: dict[str, str]
    english: dict[str, str]
    screen: str = ""
    plural: bool = False
    langs: list[str] = field(default_factory=list)


def numbered(text: str) -> str:
    """« %@ de %@ » → « %1$@ de %2$@ » ; une seule valeur reste telle quelle."""
    if len(NUMBERED.findall(text.replace("%%", ""))) < 2:
        return text
    count = iter(range(1, 100))
    parts = text.split("%%")
    return "%%".join(
        NUMBERED.sub(lambda m: m.group(0) if m.group(1) else f"%{next(count)}${m.group(2)}", p) for p in parts
    )


def unnumbered(text: str, source: str) -> str:
    """Les numéros retirés quand l'ordre n'a pas changé, qu'aucune valeur n'est sautée et que la source n'en avait
    pas. Une forme qui saute une valeur du milieu (« %1$@ et un autre · %3$@ ») garde ses numéros : sans eux, les
    valeurs suivantes se décaleraient, et l'app plante en lisant un nombre comme un texte."""
    if any(m.group(1) for m in NUMBERED.finditer(source)):
        return text
    order = [int(m.group(1)) for m in NUMBERED.finditer(text) if m.group(1)]
    if order != list(range(1, len(order) + 1)):
        return text
    return re.sub(r"%\d+\$", "%", text)


def values(text: str) -> list[str]:
    return sorted([m.group(0) for m in NUMBERED.finditer(text.replace("%%", ""))] + re.findall(r"\{\w+\}", text))


def one_line(text: str) -> str:
    return text.strip().replace("\n", "\\n")


def languages() -> dict[str, dict[str, Any]]:
    config = json.loads(deepl.LANGUAGES_FILE.read_text())
    return {
        lang["code"]: lang
        for lang in config["languages"]
        if lang["code"] not in config["done_by_hand"] and (deepl.SERVER_LOCALES / f"{lang['code']}.json").exists()
    }


def tables() -> dict[str, dict[str, Any]]:
    return {"ios": json.loads(deepl.IOS_CATALOG.read_text()), "plist": json.loads(deepl.IOS_PLIST.read_text())}


# ─── Exporter ───


def collect() -> list[Item]:
    """Toutes les phrases de Diniz qui ont leur anglais, et les langues où chacune manque."""
    langs = languages()
    both = tables()
    places = server_check.messages()
    screens = deepl.screens_of(both["ios"], both["plist"], places, None)
    if not screens:
        print("Pas de compilation de l'app trouvée : les phrases de l'iPhone partent sans leur écran.")
    items: list[Item] = []
    for name, table in both.items():
        for key, entry in table["strings"].items():
            if entry.get("shouldTranslate") is False:
                continue
            forms = deepl.forms_of(entry, "en")
            french = deepl.value_of(entry, "fr") or key
            english = deepl.value_of(entry, "en")
            if forms is None and english is None:
                continue
            absent = [c for c in langs if c not in entry.get("localizations", {})]
            french_forms = deepl.forms_of(entry, "fr") or {"other": key}
            items.append(
                Item(
                    "",
                    name,
                    key,
                    french_forms if forms else {"": french},
                    forms or {"": english or ""},
                    screens.get(french, ""),
                    forms is not None,
                    absent,
                )
            )
    server_en = json.loads((deepl.SERVER_LOCALES / "en.json").read_text())
    server = {c: json.loads((deepl.SERVER_LOCALES / f"{c}.json").read_text()) for c in langs}
    for message, where in places.items():
        absent = [c for c in langs if message not in server[c]]
        items.append(
            Item("", "serveur", message, {"": message}, {"": server_en[message]}, where.rsplit(":", 1)[0], False, absent)
        )
    items += android_items(langs)
    items.sort(key=lambda i: (("ios", "plist", "serveur", "android").index(i.place), i.screen, i.key))
    for n, item in enumerate(items, 1):
        item.id = {"ios": "i", "plist": "p", "serveur": "s", "android": "a"}[item.place] + str(n)
    return items


def android_items(langs: dict[str, dict[str, Any]]) -> list[Item]:
    """Les phrases propres à Android encore employées, sauf celles que l'iPhone ou le serveur donnent déjà."""
    only = json.loads(android_i18n.ANDROID_ONLY.read_text())
    simple, plurals = android_i18n.templates()
    ios_simple, ios_plurals = android_i18n.ios_index()
    server = android_i18n.server_index()
    screens: dict[str, str] = {}
    for path in scan_kotlin.sources():
        source = path.read_text()
        for pattern in (android_i18n.CALL_TR, android_i18n.CALL_PLURAL):
            for m in pattern.finditer(source):
                screens.setdefault(android_i18n.decode(m.group(1)), path.name)
    items = []
    for key, entry in only.items():
        if key not in simple and key not in plurals:
            continue
        canon = android_i18n.canonical_android(key)
        elsewhere = ios_simple.get(canon) or ios_plurals.get(canon) or server.get(canon)
        english = entry.get("en")
        if english is None or (elsewhere and key in simple and canon in ios_simple and "en" in elsewhere):
            continue
        forms = english if isinstance(english, dict) else {"": english}
        french = {"one": plurals.get(key, key), "other": key} if isinstance(english, dict) else {"": key}
        absent = [c for c in langs if c not in entry]
        items.append(Item("", "android", key, french, forms, screens.get(key, ""), isinstance(english, dict), absent))
    return items


def existing(item: Item, lang: str, both: dict[str, Any], server: dict[str, str], only: dict[str, Any]) -> Any:
    if item.place in both:
        entry = both[item.place]["strings"][item.key]
        return deepl.forms_of(entry, lang) if item.plural else deepl.value_of(entry, lang)
    if item.place == "serveur":
        return server.get(item.key)
    return only[item.key].get(lang)


def export() -> None:
    items = collect()
    missing = [i for i in items if i.langs]
    SOURCES.mkdir(parents=True, exist_ok=True)
    for old in SOURCES.glob("lot-*.txt"):
        old.unlink()
    (WORK / "phrases.json").write_text(json.dumps([vars(i) for i in items], ensure_ascii=False, indent=1))
    lots = [missing[n : n + SIZE] for n in range(0, len(missing), SIZE)]
    for n, lot in enumerate(lots, 1):
        lines, screen = [], None
        for item in lot:
            if item.screen != screen:
                screen = item.screen
                lines.append(f"\n## {item.place} · {screen or 'écran inconnu'}")
            few = "" if len(item.langs) == len(languages()) else f"  (seulement : {', '.join(item.langs)})"
            if item.plural:
                lines.append(f"[{item.id}] PLURIEL{few}")
                for form, text in item.english.items():
                    lines.append(
                        f"  {form} FR {one_line(numbered(item.french.get(form, item.key)))}"
                        f"  ⟶  EN {one_line(numbered(text))}"
                    )
            else:
                lines.append(f"[{item.id}]{few} {one_line(numbered(item.french['']))}")
                lines.append(f"  EN {one_line(numbered(item.english['']))}")
        (SOURCES / f"lot-{n}.txt").write_text("\n".join(lines).strip() + "\n")
    both, only = tables(), json.loads(android_i18n.ANDROID_ONLY.read_text())
    for code in languages():
        folder = WORK / code
        folder.mkdir(exist_ok=True)
        server = json.loads((deepl.SERVER_LOCALES / f"{code}.json").read_text())
        lines = []
        for item in items:
            if code in item.langs:
                continue
            have = existing(item, code, both, server, only)
            if isinstance(have, dict):
                text = " / ".join(f"{f}: {one_line(numbered(v))}" for f, v in have.items())
                lines.append(f"{item.id}|{one_line(numbered(item.key))} ⟶ {text}")
            elif have is not None:
                lines.append(f"{item.id}|{one_line(numbered(item.french['']))} ⟶ {one_line(numbered(have))}")
        (folder / "deja.txt").write_text("\n".join(lines) + "\n")
    print(f"{len(items)} phrases en tout, {len(missing)} à traduire, en {len(lots)} lots : {SOURCES}")
    for code in languages():
        print(f"  {code} : {sum(1 for i in missing if code in i.langs)}")


# ─── Vérifier et importer ───


def read_items() -> list[Item]:
    return [Item(**i) for i in json.loads((WORK / "phrases.json").read_text())]


def read_answers(path: Path) -> tuple[dict[str, str], list[str]]:
    out: dict[str, str] = {}
    problems = []
    for number, line in enumerate(path.read_text().splitlines(), 1):
        if not line.strip() or line.startswith("#"):
            continue
        name, bar, text = line.partition("|")
        if not bar or not re.fullmatch(r"[ipsa]\d+(\.\w+)?", name.strip()):
            problems.append(f"{path.name}:{number} ligne illisible : {line[:60]!r}")
        elif name.strip() in out:
            problems.append(f"{path.name}:{number} {name} déjà donné")
        else:
            out[name.strip()] = text.strip()
    return out, problems


def check_text(item: Item, form: str, text: str, code: str) -> tuple[str | None, str | None]:
    """(défaut qui empêche l'import, doute à regarder) pour une traduction."""
    pick = form if form in item.english else "other"
    english = numbered(item.english["" if not item.plural else pick])
    if not text:
        return "vide", None
    wanted = values(english)
    got = values(text)
    if got != wanted:
        # Une forme du singulier ou du duel peut dire son nombre en toutes lettres ; elle garde les autres valeurs.
        numbers = {v for v in wanted if re.search(r"(lld|ld|d)$", v)}
        if not (item.plural and form in ("zero", "one", "two") and set(wanted) - set(got) <= numbers and set(got) <= set(wanted)):
            return f"valeurs {got} au lieu de {wanted}", None
    if len(re.findall(r"%%", text)) != len(re.findall(r"%%", english)):
        return "« %% » perdu ou ajouté", None
    if text.count("**") != english.count("**"):
        return "gras (**) perdu", None
    if "\\n" not in text and "\n" in english.strip() and code not in deepl.NO_SPACES:
        return None, "retour à la ligne perdu"
    reason = deepl.doubt(english.strip(), text.replace("\\n", "\n"), code)
    return None, reason


def check(code: str) -> tuple[dict[str, dict[str, str]], list[str], list[str]]:
    """Les traductions de la langue par phrase (forme → texte), ce qui est faux, ce qui est douteux."""
    items = {i.id: i for i in read_items()}
    forms = languages()[code]["plural"]
    folder = WORK / code
    answers: dict[str, str] = {}
    wrong: list[str] = []
    for path in sorted(folder.glob("lot-*.txt")):
        found, problems = read_answers(path)
        wrong += problems
        wrong += [f"{path.name} : {k} déjà donné dans un autre lot" for k in found if k in answers]
        answers.update(found)
    fixes, problems = read_answers(folder / "corrections.txt") if (folder / "corrections.txt").exists() else ({}, [])
    wrong += problems
    for name in fixes:
        item = items.get(name.partition(".")[0])
        if item is not None and code in item.langs:
            wrong.append(f"corrections.txt : {name} n'a pas encore de traduction, elle va dans son lot")
    answers.update(fixes)
    out: dict[str, dict[str, str]] = {}
    doubts: list[str] = []
    for name, text in answers.items():
        ident, _, form = name.partition(".")
        item = items.get(ident)
        if item is None or item.plural != bool(form) or (form and form not in forms):
            wrong.append(f"{name} : inconnu, ou mauvaise forme de pluriel (attendu : {', '.join(forms)})")
            continue
        bad, doubt = check_text(item, form, text, code)
        source = item.english.get(form or "", item.english.get("other", ""))
        if bad:
            wrong.append(f"{name} : {bad} — EN {one_line(numbered(source))!r} → {text!r}")
        elif doubt:
            doubts.append(f"{name} : {doubt} — EN {one_line(numbered(source))!r} → {text!r}")
        out.setdefault(ident, {})[form] = text
    for item in items.values():
        wanted = forms if item.plural else [""]
        if code in item.langs or item.id in out:
            lost = [f for f in wanted if f not in out.get(item.id, {})]
            if lost:
                wrong.append(f"{item.id} : sans traduction{' (' + ', '.join(lost) + ')' if item.plural else ''}")
    return out, wrong, doubts


def verify(codes: list[str]) -> bool:
    clean = True
    for code in codes:
        out, wrong, doubts = check(code)
        print(f"{code} : {len(out)} phrases · {len(wrong)} à corriger · {len(doubts)} à regarder")
        absent = [line.split(" ", 1)[0] for line in wrong if " : sans traduction" in line]
        wrong = [line for line in wrong if " : sans traduction" not in line]
        if absent:
            print(f"  SANS TRADUCTION  {len(absent)} phrases : {', '.join(absent[:30])}{' …' if len(absent) > 30 else ''}")
        for line in wrong[:80]:
            print(f"  À CORRIGER  {line}")
        for line in doubts[:80]:
            print(f"  À REGARDER  {line}")
        clean = clean and not wrong
    return clean


def bring_in(codes: list[str]) -> None:
    if not verify(codes):
        sys.exit("Rien d'importé : corrige d'abord.")
    items = {i.id: i for i in read_items()}
    both = tables()
    only = json.loads(android_i18n.ANDROID_ONLY.read_text())
    messages = list(server_check.messages())
    for code in codes:
        out, _, _ = check(code)
        path = deepl.SERVER_LOCALES / f"{code}.json"
        server = json.loads(path.read_text())
        for ident, forms in out.items():
            item = items[ident]
            done: dict[str, str] = {}
            for form, text in forms.items():
                source = item.english.get(form, item.english.get("other", ""))
                text = unnumbered(text.replace("\\n", "\n"), source)
                core = source.strip()
                if "\u00a0" in core and "\u00a0" not in text:
                    text = re.sub(r"(%(?:\d+\$)?(?:lld|ld|d)|\d) (?=\S)", "\\1\u00a0", text, count=core.count("\u00a0"))
                lead, trail = source[: len(source) - len(source.lstrip())], source[len(source.rstrip()) :]
                done[form] = lead + text + trail
            if item.place in both:
                entry = both[item.place]["strings"][item.key]
                entry.setdefault("localizations", {})[code] = (
                    {"variations": {"plural": {f: deepl.unit(done[f]) for f in languages()[code]["plural"]}}}
                    if item.plural
                    else deepl.unit(done[""])
                )
            elif item.place == "serveur":
                server[item.key] = done[""]
            else:
                only[item.key][code] = done if item.plural else done[""]
        # L'ordre du fichier reste le sien ; les messages nouveaux suivent, dans l'ordre du catalogue anglais.
        before = list(json.loads(path.read_text()))
        english = list(json.loads((deepl.SERVER_LOCALES / "en.json").read_text()))
        order = before + [m for m in english if m not in before] + sorted(m for m in messages if m not in english)
        kept = {m: server[m] for m in dict.fromkeys(order) if m in server}
        path.write_text(json.dumps(kept, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        print(f"{code} : rangée ({len(out)} phrases)")
    for name, file in (("ios", deepl.IOS_CATALOG), ("plist", deepl.IOS_PLIST)):
        text = file.read_text()
        if json.loads(text) != both[name]:
            # La mise en forme du fichier est gardée (Xcode écrit « "clé" : valeur », sans saut de ligne final) :
            # sinon tout le fichier changerait dans git pour quelques traductions.
            separators = (",", " : ") if '" : ' in text else (",", ": ")
            out = json.dumps(both[name], ensure_ascii=False, indent=2, sort_keys=True, separators=separators)
            file.write_text(out + ("\n" if text.endswith("\n") else ""))
    android_i18n.ANDROID_ONLY.write_text(json.dumps(only, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")


def main() -> None:
    command = sys.argv[1] if len(sys.argv) > 1 else ""
    codes = sys.argv[2].split(",") if len(sys.argv) > 2 else list(languages())
    if command == "exporter":
        export()
    elif command == "verifier":
        sys.exit(0 if verify(codes) else 1)
    elif command == "importer":
        bring_in(codes)
    else:
        sys.exit(__doc__)


if __name__ == "__main__":
    main()
