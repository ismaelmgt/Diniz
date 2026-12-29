"""Repère les textes français écrits en dur dans l'app Android (Kotlin), pour les sortir dans les ressources.

    python3 tools/i18n/scan_kotlin.py            # le compte, par module
    python3 tools/i18n/scan_kotlin.py --list     # chaque texte, avec son fichier et sa ligne

Un texte « affiché » : des mots (une espace, un accent, ou un mot seul en capitale) ; pas un identifiant, une route,
une clé, un format. Le contenu des gens ne passe jamais par les ressources.
"""

import json
import re
import sys
from dataclasses import asdict, dataclass
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
ANDROID = ROOT / "android"
ACCENTS = re.compile("[àâäçéèêëîïôöùûüÿœæÀÂÄÇÉÈÊËÎÏÔÖÙÛÜŸŒÆ«»\u2019]")
WORD = re.compile(r"[A-Za-zÀ-ÿœŒ]{2,}")
IDENTIFIER = re.compile(r"^[A-Za-z_][A-Za-z0-9_.:/\-]*$")
TECHNICAL = {
    "GET",
    "POST",
    "PUT",
    "PATCH",
    "DELETE",
    "JPEG",
    "PNG",
    "HEIC",
    "MP4",
    "MOV",
    "AAC",
    "PDF",
    "CSV",
    "JSON",
    "HTTP",
    "HTTPS",
    "URL",
    "UTF",
    "API",
    "UTC",
    "GMT",
    "ISO",
    "DINIZ",
    "Diniz",
    "SIRET",
    "OK",
}
# Des noms affichés tels quels dans toutes les langues (marques, polices).
KEEP = {"Inter Tight", "Instrument Serif", "Diniz", "Collab", "Infinite", "Aa", "SIRET"}
# Les appels dont l'argument texte ne s'affiche pas.
QUIET = re.compile(
    r"(Log\.[a-z]|println|print|error|require|check|requireNotNull|checkNotNull|TODO|tag|key|route|"
    r"navigate|composable|getString|putString|getBoolean|putBoolean|getInt|putInt|getLong|putLong|edit|"
    r"stringPreferencesKey|booleanPreferencesKey|intPreferencesKey|SerialName|Json|header|addHeader|Query|Path|"
    r"Field|Part|Multipart|Headers|Body|GET|POST|PUT|PATCH|DELETE|Named|parse|ofPattern|DateTimeFormatter|"
    r"SimpleDateFormat|Regex|toRegex|split|startsWith|endsWith|contains|replace|substringAfter|substringBefore|"
    r"MediaType|toMediaType|toMediaTypeOrNull|createFormData|Uri\.parse|setType|setDataAndType|putExtra|"
    r"Intent|IntentFilter|createChooser|File|resolve|getExternal|openFile|sharedPreferences|"
    r"getSharedPreferences|channel|NotificationChannel|MIMETYPE|mimeType|contentType|equals|"
    r"testTag|semantics\s*\{\s*testTag)\s*\(\s*$"
)


@dataclass
class Literal:
    file: str
    line: int
    start: int
    end: int
    text: str
    raw: bool


def literals(source: str) -> list[Literal]:
    """Les textes entre guillemets d'un fichier Kotlin (commentaires sautés ; ${…} parcouru sans en sortir)."""
    out: list[Literal] = []
    i, n, line = 0, len(source), 1
    while i < n:
        c = source[i]
        if c == "\n":
            line += 1
            i += 1
        elif source.startswith("//", i):
            j = source.find("\n", i)
            i = n if j < 0 else j
        elif source.startswith("/*", i):
            j = source.find("*/", i + 2)
            j = n if j < 0 else j + 2
            line += source.count("\n", i, j)
            i = j
        elif c == "'":
            j = i + 1
            while j < n and source[j] != "'":
                j += 2 if source[j] == "\\" else 1
            i = j + 1
        elif c == '"':
            raw = source.startswith('"""', i)
            j = scan_string(source, i, raw)
            text = source[i + (3 if raw else 1) : j - (3 if raw else 1)]
            out.append(Literal("", line, i, j, text, raw))
            line += source.count("\n", i, j)
            i = j
        else:
            i += 1
    return out


def scan_string(source: str, i: int, raw: bool) -> int:
    """La fin (exclue) du texte qui commence en `i`, gabarits ${…} compris."""
    n = len(source)
    j = i + (3 if raw else 1)
    while j < n:
        if raw and source.startswith('"""', j):
            while source.startswith('""""', j):
                j += 1
            return j + 3
        c = source[j]
        if not raw and c == "\\":
            j += 2
        elif not raw and c == '"':
            return j + 1
        elif source.startswith("${", j):
            depth, j = 1, j + 2
            while j < n and depth:
                if source[j] == '"':
                    j = scan_string(source, j, source.startswith('"""', j))
                    continue
                depth += {"{": 1, "}": -1}.get(source[j], 0)
                j += 1
        else:
            j += 1
    return n


def plain(text: str) -> str:
    """Le texte sans ses gabarits ($nom, ${…}) ni ses échappements."""
    text = re.sub(r"\$\{(?:[^{}]|\{[^{}]*\})*\}", " ", text)
    text = re.sub(r"\$[A-Za-z_][A-Za-z0-9_.]*", " ", text)
    return re.sub(r"\\[ntr\"'$\\]|\\u[0-9a-fA-F]{4}", " ", text).strip()


def looks_displayed(text: str) -> bool:
    p = plain(text)
    if len(p) < 2 or not WORD.search(p):
        return False
    if p in TECHNICAL or p.startswith(("http", "diniz.", "app.diniz", "/v1", "#", "content://", "file://")):
        return False
    if re.fullmatch(r"[A-ZÀ-Ý][a-zà-ÿ]+", p):
        return True  # un mot seul en capitale : une étiquette (« Clair », « Jamais »)
    if re.fullmatch(r"[A-ZÀ-Ý][A-ZÀ-Ý '\u2019·&-]{2,}", p):
        return True  # un titre en capitales (« COMPTE »)
    if re.search(r"\$\{?[A-Za-z_][^\n]*?[\s\u00a0]+[a-zà-ÿ]{3,}|[a-zà-ÿ]{3,}[\s\u00a0]+\$", text):
        return True  # une valeur et un mot (« $n photos »)
    if IDENTIFIER.match(p) and not ACCENTS.search(p):
        return False
    if re.fullmatch(r"[a-z]+([A-Z][a-z]+)+", p) or re.fullmatch(r"[a-z0-9_]+", p):
        return False  # camelCase, snake_case
    return bool(" " in p or ACCENTS.search(p) or (p[0].isupper() and p[1:2].islower()))


def displayed(path: Path) -> list[Literal]:
    source = path.read_text()
    found = []
    for lit in literals(source):
        if not looks_displayed(lit.text):
            continue
        before = source[max(0, lit.start - 120) : lit.start]
        if QUIET.search(before):
            continue
        line_end = source.find("\n", lit.end)
        if "i18n:" in source[lit.end : line_end if line_end >= 0 else None]:
            continue  # « // i18n: … » en fin de ligne : un texte qui ne s'affiche pas (identifiant, nom de fichier)
        if re.search(r"(stringResource|pluralStringResource|tr|trPlural)\(\s*$", before):
            continue
        if re.search(r'trPlural\("(?:[^"\\]|\\.)*",\s*$', before):
            continue  # la forme au singulier d'un trPlural
        if plain(lit.text) in KEEP:
            continue
        lit.file = str(path.relative_to(ROOT))
        found.append(lit)
    return found


def sources() -> list[Path]:
    return [
        p
        for p in sorted(ANDROID.rglob("*.kt"))
        if "/build/" not in str(p) and "/src/main/" in str(p) and "/generated/" not in str(p)
    ]


def main() -> None:
    every = [lit for path in sources() for lit in displayed(path)]
    if "--json" in sys.argv:
        print(json.dumps([asdict(x) for x in every], ensure_ascii=False, indent=1))
        return
    if "--list" in sys.argv:
        for lit in every:
            print(f"{lit.file}:{lit.line}  {lit.text[:90]}")
        return
    by_module: dict[str, int] = {}
    for lit in every:
        module = "/".join(Path(lit.file).parts[1:3])
        by_module[module] = by_module.get(module, 0) + 1
    print(f"{len(every)} textes affichés écrits en dur")
    for module, count in sorted(by_module.items(), key=lambda x: -x[1]):
        print(f"  {module:28} {count}")


if __name__ == "__main__":
    main()
