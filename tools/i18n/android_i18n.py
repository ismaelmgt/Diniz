"""Les langues de l'app Android, comme sur iPhone : le texte français reste dans le code comme clé, `tr("…")` le
traduit.

    python3 tools/i18n/android_i18n.py rewrite [--dry]   # enveloppe les textes français écrits en dur dans tr("…")
    python3 tools/i18n/android_i18n.py resources         # écrit values/ (français) et values-xx/ (chaque langue)
    python3 tools/i18n/android_i18n.py check             # ce qui manque ; code 1 s'il manque quelque chose

- `tr("Bon retour, %1\\$s", nom)`, `trPlural("%1\\$d œuvres", "%1\\$d œuvre", n, n)` (core:domain, I18n.kt) : le gabarit
  français est la clé ; la ressource s'appelle « t_ » + les 12 premiers chiffres du SHA-1 du gabarit
  (DinizLanguage.resourceName). Les ressources sont dans core/designsystem/src/main/res/values*/diniz_strings.xml.
- Les traductions viennent de l'iPhone (même phrase française, ios/App/Localizable.xcstrings), puis du serveur
  (backend/app/locales), puis de tools/i18n/android_only.json pour les phrases propres à Android (anglais, espagnol,
  arabe à la main ; les autres langues par translate.py --android).
- Une phrase faite de morceaux, ou un texte qui sert aussi de clé, n'est pas touché : `rewrite` le liste, à reprendre
  à la main.
"""

import hashlib
import html
import json
import re
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
import scan_kotlin

ROOT = Path(__file__).resolve().parents[2]
ANDROID = ROOT / "android"
RES = ANDROID / "core" / "designsystem" / "src" / "main" / "res"
APP_RES = ANDROID / "app" / "src" / "main" / "res"
MANIFEST = ANDROID / "app" / "src" / "main" / "AndroidManifest.xml"
IOS_CATALOG = ROOT / "ios" / "App" / "Localizable.xcstrings"
SERVER_LOCALES = ROOT / "backend" / "app" / "locales"
LANGUAGES_FILE = ROOT / "tools" / "i18n" / "languages.json"
ANDROID_ONLY = ROOT / "tools" / "i18n" / "android_only.json"
FILE = "diniz_strings.xml"
DOMAIN_PACKAGE = "app.diniz.core.domain"
# Des textes affichés mais qui ne se traduisent jamais (noms de police, de marque).
KEEP = {"Inter Tight", "Instrument Serif", "Diniz", "Collab", "Infinite", "Aa", "SIRET", "…"}
# Le dossier de ressources de chaque langue (anciens codes d'Android pour l'hébreu et l'indonésien).
FOLDERS = {
    "pt-BR": "values-pt-rBR",
    "pt-PT": "values-pt-rPT",
    "zh-Hans": "values-b+zh+Hans",
    "zh-Hant": "values-b+zh+Hant",
    "he": "values-iw",
    "id": "values-in",
    "nb": "values-nb",
    "fil": "values-b+fil",
}
IOS_PLACE = re.compile(r"%(\d+\$)?(lld|ld|d|@|f|\.\d+f|lf)")
ANDROID_PLACE = re.compile(r"%(\d+)\$([sd])")
SERVER_PLACE = re.compile(r"\{(\w+)\}")


# ─── Lire un texte Kotlin ───


def parts_of(content: str) -> list[tuple[str, str]] | None:
    """Le contenu d'un texte Kotlin en morceaux : ("text", texte tel qu'écrit) et ("arg", expression) ; None s'il
    contient un autre texte entre guillemets dans un ${…} (une phrase faite de morceaux : à reprendre à la main)."""
    out: list[tuple[str, str]] = []
    buf, i, n = "", 0, len(content)
    while i < n:
        c = content[i]
        if c == "\\":
            size = 6 if content[i + 1 : i + 2] == "u" else 2
            buf += content[i : i + size]
            i += size
        elif content.startswith("${", i):
            depth, j = 1, i + 2
            while j < n and depth:
                if content[j] == '"':
                    return None
                depth += {"{": 1, "}": -1}.get(content[j], 0)
                j += 1
            out.append(("text", buf))
            out.append(("arg", content[i + 2 : j - 1].strip()))
            buf, i = "", j
        elif c == "$" and i + 1 < n and (content[i + 1].isalpha() or content[i + 1] == "_"):
            name = re.match(r"[A-Za-z_][A-Za-z0-9_]*", content[i + 1 :])
            assert name
            out.append(("text", buf))
            out.append(("arg", name.group(0)))
            buf, i = "", i + 1 + len(name.group(0))
        else:
            buf += c
            i += 1
    out.append(("text", buf))
    return [p for p in out if p != ("text", "")]


def decode(kotlin: str) -> str:
    """Un morceau de texte Kotlin tel que l'app le voit (échappements résolus)."""
    out, i = "", 0
    simple = {"n": "\n", "t": "\t", "r": "\r", '"': '"', "'": "'", "\\": "\\", "$": "$", "b": "\b"}
    while i < len(kotlin):
        if kotlin[i] == "\\" and i + 1 < len(kotlin):
            if kotlin[i + 1] == "u":
                out += chr(int(kotlin[i + 2 : i + 6], 16))
                i += 6
                continue
            out += simple.get(kotlin[i + 1], kotlin[i + 1])
            i += 2
        else:
            out += kotlin[i]
            i += 1
    return out


def template_of(parts: list[tuple[str, str]], first: int = 1, count: str | None = None) -> tuple[str, str, list[str]]:
    """Le gabarit (écrit en Kotlin, et tel que l'app le voit) et ses valeurs. `count` : l'expression du nombre d'un
    pluriel, toujours %1$d ; les autres valeurs suivent, dans l'ordre."""
    args: list[str] = []
    has_args = any(kind == "arg" for kind, _ in parts)
    source, runtime = "", ""
    for kind, value in parts:
        if kind == "text":
            source += value.replace("%", "%%") if has_args else value
            runtime += decode(value).replace("%", "%%") if has_args else decode(value)
        else:
            if count is not None and value == count:
                source += "%1\\$d"
                runtime += "%1$d"
                continue
            if value not in args:
                args.append(value)
            k = first + args.index(value)
            source += f"%{k}\\$s"
            runtime += f"%{k}$s"
    return source, runtime, args


# ─── Envelopper les textes ───

PLURAL = re.compile(
    r"if \((?P<n>[A-Za-z_][\w.()]*?) (?P<op>==|>|>=|<=|!=) (?P<k>[12])\) "
    r'(?P<a>"(?:[^"\\$]|\\.|\$(?!\{)|\$\{[^"{}]*\})*") else (?P<b>"(?:[^"\\$]|\\.|\$(?!\{)|\$\{[^"{}]*\})*")'
)


def plural_call(m: re.Match[str]) -> str | None:
    """`if (n == 1) "1 œuvre" else "$n œuvres"` → trPlural(…) ; None si la forme n'est pas sûre."""
    n, op, k = m.group("n"), m.group("op"), m.group("k")
    first, second = m.group("a")[1:-1], m.group("b")[1:-1]
    if (op, k) in (("==", "1"), ("<=", "1")):
        one, other = first, second
    elif (op, k) in ((">", "1"), (">=", "2"), ("!=", "1")):
        one, other = second, first
    else:
        return None
    if not (scan_kotlin.looks_displayed(one) or scan_kotlin.looks_displayed(other)):
        return None
    other_parts, one_parts = parts_of(other), parts_of(one)
    if other_parts is None or one_parts is None:
        return None
    bare = n.split(".")[-1]
    names = {n, bare, f"{n}"}
    if not any(kind == "arg" and value in names for kind, value in other_parts):
        return None
    count = next(value for kind, value in other_parts if kind == "arg" and value in names)
    # Le singulier écrit « 1 œuvre » : son 1 devient le nombre.
    one_parts = [
        (kind, re.sub(r"(?<![\d,.])1(?![\d,.])", "%COUNT%", value, count=1)) if kind == "text" else (kind, value)
        for kind, value in one_parts
    ]
    fixed: list[tuple[str, str]] = []
    for kind, value in one_parts:
        if kind == "text" and "%COUNT%" in value:
            before, after = value.split("%COUNT%", 1)
            fixed += [("text", before), ("arg", count), ("text", after)]
        else:
            fixed.append((kind, value))
    one_parts = [(kind, value) for kind, value in fixed if (kind, value) != ("text", "")]
    if not any(kind == "arg" and value == count for kind, value in one_parts):
        return None
    other_source, _, other_args = template_of(other_parts, first=2, count=count)
    one_source, _, one_args = template_of(one_parts, first=2, count=count)
    if set(one_args) - set(other_args):
        return None
    if one_args and one_args != other_args[: len(one_args)]:
        return None
    rest = "".join(f", {a}" for a in other_args)
    return f'trPlural("{other_source}", "{one_source}", {count}{rest}'.rstrip() + ")"


def skip_reason(source: str, lit: scan_kotlin.Literal) -> str | None:
    before = source[max(0, lit.start - 200) : lit.start]
    after = source[lit.end : lit.end + 40]
    line_start = source.rfind("\n", 0, lit.start) + 1
    head = source[line_start : lit.start]
    if lit.raw:
        return "texte sur plusieurs lignes"
    if re.search(r"const\s+val\s+\w+\s*(:\s*String)?\s*=\s*$", before):
        return "constante (const val)"
    if re.search(r"@\w+(\.\w+)*\(\s*[^()]*$", before[-80:]):
        return "annotation"
    if re.match(r"\s*(,\s*\"[^\"]*\"\s*)*->", after) and not re.search(r"->\s*$", head.rstrip()):
        return "clé d'un when"
    if re.search(r"(==|!=)\s*$", before) or re.match(r"\s*(==|!=)", after):
        return "comparaison"
    if re.search(r'\$\{[^}]*"', lit.text):
        return "phrase faite de morceaux"
    return None


def rewrite_file(path: Path, dry: bool) -> tuple[int, list[str]]:
    source = path.read_text()
    manual: list[str] = []
    rel = path.relative_to(ROOT)

    # 1. Les pluriels simples, d'un bloc.
    def plural(m: re.Match[str]) -> str:
        call = plural_call(m)
        return call if call else m.group(0)

    source = PLURAL.sub(plural, source)
    # 2. Chaque texte affiché, du dernier au premier (les positions restent justes).
    count = 0
    found = [lit for lit in scan_kotlin.literals(source) if scan_kotlin.looks_displayed(lit.text)]
    for lit in reversed(found):
        before = source[max(0, lit.start - 120) : lit.start]
        if re.search(r"\b(tr|trPlural)\(\s*$", before) or re.search(r'trPlural\("(?:[^"\\]|\\.)*",\s*$', before):
            continue
        if scan_kotlin.QUIET.search(before):
            continue
        if scan_kotlin.plain(lit.text) in KEEP:
            continue
        line_end = source.find("\n", lit.end)
        if "i18n:" in source[lit.end : line_end if line_end >= 0 else None]:
            continue
        reason = skip_reason(source, lit)
        line = source.count("\n", 0, lit.start) + 1
        if reason:
            manual.append(f"{rel}:{line}  [{reason}]  {lit.text[:80]}")
            continue
        parts = parts_of(lit.text)
        if parts is None:
            manual.append(f"{rel}:{line}  [phrase faite de morceaux]  {lit.text[:80]}")
            continue
        kotlin, _, args = template_of(parts)
        call = f'tr("{kotlin}"' + "".join(f", {a}" for a in args) + ")"
        source = source[: lit.start] + call + source[lit.end :]
        count += 1
    if count or "trPlural(" in source:
        source = add_imports(source)
    if not dry and source != path.read_text():
        path.write_text(source)
    return count, manual


def add_imports(source: str) -> str:
    package = re.search(r"^package\s+([\w.]+)", source, re.M)
    if package and package.group(1) == DOMAIN_PACKAGE:
        return source
    needed = [name for name in ("tr", "trPlural") if re.search(rf"\b{name}\(", source)]
    lines = [f"import {DOMAIN_PACKAGE}.{name}" for name in needed if f"import {DOMAIN_PACKAGE}.{name}\n" not in source]
    if not lines:
        return source
    anchor = re.search(r"^import .*$", source, re.M) or package
    assert anchor
    at = anchor.end()
    return source[:at] + "\n" + "\n".join(lines) + source[at:]


def rewrite(dry: bool) -> None:
    total, manual = 0, []
    for path in scan_kotlin.sources():
        count, todo = rewrite_file(path, dry)
        total += count
        manual += todo
    print(f"{total} textes enveloppés dans tr(…){' (essai, rien écrit)' if dry else ''}")
    print(f"{len(manual)} à reprendre à la main :")
    for line in manual:
        print("  " + line)


# ─── Les gabarits du code ───

CALL_TR = re.compile(r'\btr\("((?:[^"\\]|\\.)*)"')
CALL_PLURAL = re.compile(r'\btrPlural\("((?:[^"\\]|\\.)*)",\s*"((?:[^"\\]|\\.)*)"')


def templates() -> tuple[set[str], dict[str, str]]:
    """Les gabarits du code (tels que l'app les voit) : simples, et pluriels (forme « other » → forme « one »)."""
    simple: set[str] = set()
    plurals: dict[str, str] = {}
    for path in scan_kotlin.sources():
        source = path.read_text()
        for m in CALL_PLURAL.finditer(source):
            plurals[decode(m.group(1))] = decode(m.group(2))
        for m in CALL_TR.finditer(source):
            simple.add(decode(m.group(1)))
    return simple, plurals


def name_of(template: str) -> str:
    return "t_" + hashlib.sha1(template.encode()).hexdigest()[:12]


# ─── Les traductions déjà faites ───


def tidy(text: str) -> str:
    """Pour comparer deux phrases françaises : espaces insécables, apostrophes courbes et « ... » ramenés à un seul
    signe (l'iPhone et Android ne les écrivent pas toujours pareil)."""
    return text.replace("\u00a0", " ").replace("\u202f", " ").replace("\u2019", "'").replace("...", "…")


def canonical_android(text: str) -> str:
    return tidy(ANDROID_PLACE.sub(lambda m: "{" + str(int(m.group(1)) - 1) + "}", text.replace("%%", "%")))


def canonical_ios(text: str) -> str:
    """« %@ de %@ » → « {0} de {1} » (numérotés dans l'ordre, ou par leur numéro)."""
    counter = iter(range(100))

    def sub(m: re.Match[str]) -> str:
        return "{" + str(int(m.group(1)[:-1]) - 1 if m.group(1) else next(counter)) + "}"

    return tidy(IOS_PLACE.sub(sub, text.replace("%%", "%")))


def ios_to_android(text: str, kinds: dict[int, str]) -> str:
    """Une traduction iPhone en gabarit Android : %@ → %1$s (dans l'ordre), %2$@ → %2$s ; %lld du nombre → %1$d."""
    counter = iter(range(100))

    def sub(m: re.Match[str]) -> str:
        k = int(m.group(1)[:-1]) - 1 if m.group(1) else next(counter)
        return f"%{k + 1}${kinds.get(k, 's')}"

    escaped = text.replace("%%", "\u0000")
    out = IOS_PLACE.sub(sub, escaped)
    return out.replace("\u0000", "%%")


def canonical_in_order(text: str) -> str:
    """« %2$s et %1$d autres » → « {0} et {1} autres » : les valeurs numérotées dans l'ordre où elles paraissent."""
    counter = iter(range(100))
    return tidy(ANDROID_PLACE.sub(lambda m: "{" + str(next(counter)) + "}", text.replace("%%", "%")))


def ios_to_android_reordered(text: str, order: list[int], kinds: dict[int, str]) -> str:
    """Une traduction iPhone dont la k-ième valeur est, dans le gabarit Android, la valeur numéro order[k]."""
    counter = iter(range(100))

    def sub(m: re.Match[str]) -> str:
        k = int(m.group(1)[:-1]) - 1 if m.group(1) else next(counter)
        index = order[k] if k < len(order) else k + 1
        return f"%{index}${kinds.get(index - 1, 's')}"

    escaped = text.replace("%%", "\u0000")
    out = IOS_PLACE.sub(sub, escaped)
    return out.replace("\u0000", "%%")


def placeholder_kinds(template: str) -> dict[int, str]:
    return {int(m.group(1)) - 1: m.group(2) for m in ANDROID_PLACE.finditer(template)}


def ios_index() -> tuple[dict[str, dict[str, str]], dict[str, dict[str, dict[str, str]]]]:
    """Les traductions de l'iPhone, par phrase française rendue canonique : simples, et pluriels (catégorie → texte)."""
    catalog = json.loads(IOS_CATALOG.read_text())["strings"]
    simple: dict[str, dict[str, str]] = {}
    plurals: dict[str, dict[str, dict[str, str]]] = {}
    # Deux phrases au même français (« Réglages » : l'outil photo ; « notifications.reglages » : ceux du téléphone) :
    # celle dont la clé est le français lui-même passe en dernier, c'est elle que `tr("…")` désigne.
    for key, entry in sorted(catalog.items(), key=lambda item: "fr" not in item[1].get("localizations", {})):
        locs = entry.get("localizations", {})
        french = locs.get("fr", {}).get("stringUnit", {}).get("value", key)
        canon = canonical_ios(french)
        for lang, loc in locs.items():
            if "stringUnit" in loc:
                simple.setdefault(canon, {})[lang] = loc["stringUnit"]["value"]
            elif "variations" in loc:
                forms = {f: v["stringUnit"]["value"] for f, v in loc["variations"]["plural"].items()}
                plurals.setdefault(canonical_ios(key), {})[lang] = forms
    return simple, plurals


def server_index() -> dict[str, dict[str, str]]:
    """Les messages du serveur, par phrase française canonique ({handle} → {0}) : langue → traduction canonique."""
    out: dict[str, dict[str, str]] = {}
    for path in SERVER_LOCALES.glob("*.json"):
        for french, translated in json.loads(path.read_text()).items():
            names = list(dict.fromkeys(SERVER_PLACE.findall(french)))
            out.setdefault(tidy(numbered(french, names)), {})[path.stem] = numbered(translated, names)
    return out


def numbered(text: str, names: list[str]) -> str:
    """« {handle} a … {n} » → « {0} a … {1} » (dans l'ordre du français)."""

    def sub(m: re.Match[str]) -> str:
        return "{" + str(names.index(m.group(1))) + "}" if m.group(1) in names else m.group(0)

    return SERVER_PLACE.sub(sub, text)


def from_canonical(text: str, kinds: dict[int, str]) -> str:
    return re.sub(r"\{(\d+)\}", lambda m: f"%{int(m.group(1)) + 1}${kinds.get(int(m.group(1)), 's')}", text)


# ─── Écrire les ressources ───


def escape(value: str) -> str:
    """Une valeur de ressource Android : échappements d'aapt, espaces de bord gardés entre guillemets."""
    v = value.replace("\\", "\\\\").replace('"', '\\"').replace("'", "\\'").replace("\n", "\\n").replace("\t", "\\t")
    v = html.escape(v, quote=False)
    if v.startswith(("@", "?")):
        v = "\\" + v
    if value != value.strip() or "  " in value:
        v = f'"{v}"'
    return v


def write_xml(path: Path, strings: dict[str, str], plurals: dict[str, dict[str, str]]) -> None:
    lines = [
        '<?xml version="1.0" encoding="utf-8"?>',
        "<!-- Écrit par tools/i18n/android_i18n.py resources : ne pas modifier à la main. -->",
        "<resources>",
    ]
    for template, value in sorted(strings.items(), key=lambda kv: name_of(kv[0])):
        formatted = "" if ANDROID_PLACE.search(value) or "%" not in value else ' formatted="false"'
        lines.append(f'    <string name="{name_of(template)}"{formatted}>{escape(value)}</string>')
    for template, forms in sorted(plurals.items(), key=lambda kv: name_of(kv[0])):
        lines.append(f'    <plurals name="{name_of(template)}">')
        for quantity in ("zero", "one", "two", "few", "many", "other"):
            if quantity in forms:
                lines.append(f'        <item quantity="{quantity}">{escape(forms[quantity])}</item>')
        lines.append("    </plurals>")
    lines.append("</resources>")
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text("\n".join(lines) + "\n", encoding="utf-8")


def resources() -> dict[str, list[str]]:
    """Écrit les ressources de chaque langue ; rend, par langue, les gabarits encore sans traduction."""
    config = json.loads(LANGUAGES_FILE.read_text())
    simple, plurals = templates()
    ios_simple, ios_plurals = ios_index()
    server = server_index()
    only = json.loads(ANDROID_ONLY.read_text()) if ANDROID_ONLY.exists() else {}
    present = sorted({lang for forms in ios_simple.values() for lang in forms} - {"fr"})
    languages = [lang["code"] for lang in config["languages"] if lang["code"] in present]
    plural_rules = {lang["code"]: lang["plural"] for lang in config["languages"]}
    french_plurals = {t: {"one": one, "other": t} for t, one in plurals.items()}
    write_xml(RES / "values" / FILE, {t: t for t in simple}, french_plurals)
    missing: dict[str, list[str]] = {}
    for lang in languages:
        strings_out: dict[str, str] = {}
        plurals_out: dict[str, dict[str, str]] = {}
        for template in simple:
            kinds = placeholder_kinds(template)
            canon = canonical_android(template)
            value = (
                only.get(template, {}).get(lang)
                or (ios_to_android(ios_simple[canon][lang], kinds) if lang in ios_simple.get(canon, {}) else None)
                or (from_canonical(server[canon][lang], kinds) if lang in server.get(canon, {}) else None)
            )
            if template in KEEP:
                value = template
            if value is None:
                missing.setdefault(lang, []).append(template)
            else:
                strings_out[template] = value
        for template, one in plurals.items():
            kinds = placeholder_kinds(template)
            canon = canonical_android(template)
            forms = only.get(template, {}).get(lang)
            if forms is None and lang in ios_plurals.get(canon, {}):
                forms = {f: ios_to_android(v, kinds) for f, v in ios_plurals[canon][lang].items()}
            if forms is None:
                # Le nombre n'est pas en tête de la phrase (« %2$s et %1$d autres », le nombre en %1$d pour trPlural) :
                # l'iPhone l'écrit dans l'ordre (« %@ et %lld autres »).
                order = [int(m.group(1)) for m in ANDROID_PLACE.finditer(template)]
                in_order = canonical_in_order(template)
                if order != sorted(order) and lang in ios_plurals.get(in_order, {}):
                    forms = {f: ios_to_android_reordered(v, order, kinds) for f, v in ios_plurals[in_order][lang].items()}
            if forms is None and lang in ios_simple.get(canon, {}):
                # L'iPhone l'écrit en deux phrases (« %lld médias », « 1 média ») : la forme du pluriel pour toutes les
                # catégories, celle du singulier pour « one ».
                other = ios_to_android(ios_simple[canon][lang], kinds)
                singular = [canonical_android(one), canonical_android(one.replace("%1$d", "1"))]
                one_value = next((ios_simple[c][lang] for c in singular if lang in ios_simple.get(c, {})), None)
                forms = {"other": other, "one": ios_to_android(one_value, kinds) if one_value else other}
            if forms is None:
                missing.setdefault(lang, []).append(template)
            else:
                wanted = plural_rules.get(lang, ["one", "other"])
                plurals_out[template] = {f: forms.get(f, forms.get("other", "")) for f in wanted}
        write_xml(RES / FOLDERS.get(lang, f"values-{lang}") / FILE, strings_out, plurals_out)
    write_languages(["fr", *languages])
    return missing


def write_languages(codes: list[str]) -> None:
    items = "\n".join(f"        <item>{c}</item>" for c in codes)
    (RES / "values" / "diniz_languages.xml").write_text(
        '<?xml version="1.0" encoding="utf-8"?>\n'
        "<!-- Écrit par tools/i18n/android_i18n.py resources : les langues de l'app, dans l'ordre. -->\n"
        f'<resources>\n    <string-array name="diniz_languages" translatable="false">\n{items}\n'
        "    </string-array>\n</resources>\n",
        encoding="utf-8",
    )
    locales = "\n".join(f'    <locale android:name="{c}" />' for c in codes)
    (APP_RES / "xml").mkdir(parents=True, exist_ok=True)
    (APP_RES / "xml" / "locales_config.xml").write_text(
        '<?xml version="1.0" encoding="utf-8"?>\n'
        "<!-- Écrit par tools/i18n/android_i18n.py resources : les langues que DINIZ propose à Android. -->\n"
        f'<locale-config xmlns:android="http://schemas.android.com/apk/res/android">\n{locales}\n</locale-config>\n',
        encoding="utf-8",
    )


def main() -> None:
    command = sys.argv[1] if len(sys.argv) > 1 else "check"
    if command == "rewrite":
        rewrite(dry="--dry" in sys.argv)
    elif command == "resources":
        missing = resources()
        total = sum(len(v) for v in missing.values())
        print(f"Ressources écrites. Sans traduction : {total}")
        for lang, items in sorted(missing.items()):
            print(f"  {lang} : {len(items)}")
    elif command == "check":
        loose = [
            lit
            for path in scan_kotlin.sources()
            for lit in scan_kotlin.displayed(path)
            if scan_kotlin.plain(lit.text) not in KEEP
        ]
        missing = resources()
        total = sum(len(v) for v in missing.values())
        print(f"{len(loose)} textes écrits en dur · {total} traductions manquantes")
        for lit in loose[:40]:
            print(f"  EN DUR       {lit.file}:{lit.line}  {lit.text[:70]}")
        for lang, items in sorted(missing.items()):
            for t in items[:5]:
                print(f"  À TRADUIRE   {lang} : {t!r}")
        if loose or total:
            sys.exit(1)


if __name__ == "__main__":
    main()
