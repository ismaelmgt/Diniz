"""Les langues du serveur : il répond dans la langue de l'app, annoncée par l'en-tête Accept-Language (français par
défaut). Les langues sont celles des apps : français (celle du code), anglais, espagnol, arabe.

Les messages s'écrivent en français dans le code. `tr(message)` les rend dans la langue de la requête en cours, d'après
les catalogues app/locales/<langue>.json (« message français » → traduction). Une partie variable porte un nom :
tr("Aucun compte « {handle} ».", handle=h) ; la traduction garde les mêmes noms. Sans traduction : le français.

Un message d'erreur métier (DomainError) écrit en dur est traduit à la sortie, par le gestionnaire d'erreurs.
`N_(texte)` ne traduit rien : il marque un texte gardé en base en français (le motif d'une décision automatique, par
exemple), traduit à la lecture par `tr(texte)`. Le contrôle tools/i18n/server_check.py, et son essai, vérifient que
chaque message a sa traduction dans chaque langue.
"""

import json
from collections.abc import Awaitable, Callable, MutableMapping
from contextvars import ContextVar
from functools import cache
from pathlib import Path
from typing import Any

SOURCE = "fr"
LOCALES = Path(__file__).resolve().parents[1] / "locales"
# Nos langues : le français, plus chaque langue qui a son catalogue (une langue n'arrive que traduite en entier).
LANGUAGES = (SOURCE, *sorted(p.stem for p in LOCALES.glob("*.json")))

# Codes anciens ou régionaux → nos codes (ceux des apps : pt-BR, zh-Hant…).
_ALIASES = {
    "zh": "zh-hans",
    "zh-cn": "zh-hans",
    "zh-sg": "zh-hans",
    "zh-tw": "zh-hant",
    "zh-hk": "zh-hant",
    "zh-mo": "zh-hant",
    "pt": "pt-br",
    "no": "nb",
    "nn": "nb",
    "iw": "he",
    "in": "id",
    "tl": "fil",
}

_language: ContextVar[str] = ContextVar("language", default=SOURCE)

Scope = MutableMapping[str, Any]
Receive = Callable[[], Awaitable[MutableMapping[str, Any]]]
Send = Callable[[MutableMapping[str, Any]], Awaitable[None]]
ASGIApp = Callable[[Scope, Receive, Send], Awaitable[None]]


def _ours(tag: str, available: tuple[str, ...]) -> str | None:
    """Notre langue pour une étiquette (« zh-Hant-TW », « pt-BR », « ar-MA ») : la plus précise qui existe."""
    known = {code.lower(): code for code in available}
    parts = tag.lower().replace("_", "-").split("-")
    for size in range(len(parts), 0, -1):
        candidate = "-".join(parts[:size])
        candidate = _ALIASES.get(candidate, candidate)
        if candidate in known:
            return known[candidate]
    return None


def language_of(header: str | None, available: tuple[str, ...] = LANGUAGES) -> str:
    """La langue à utiliser d'après un en-tête Accept-Language (« ar-MA,ar;q=0.9,fr;q=0.8 ») : la première de nos
    langues, dans l'ordre de préférence ; sinon le français."""
    choices: list[tuple[float, int, str]] = []
    for rank, part in enumerate((header or "").split(",")):
        tag, _, params = part.strip().partition(";")
        weight = 1.0
        for param in params.split(";"):
            name, _, value = param.strip().partition("=")
            if name == "q":
                try:
                    weight = float(value)
                except ValueError:
                    weight = 0.0
        if tag.strip():
            choices.append((-weight, rank, tag.strip()))
    for _, _, tag in sorted(choices):
        if (lang := _ours(tag, available)) is not None:
            return lang
    return SOURCE


def current_language() -> str:
    return _language.get()


def use_language(lang: str) -> None:
    """Pour un travail hors requête (essais, outils) : la langue des messages qui suivent."""
    _language.set(lang if lang in LANGUAGES else SOURCE)


@cache
def catalog(lang: str) -> dict[str, str]:
    path = LOCALES / f"{lang}.json"
    data: dict[str, str] = json.loads(path.read_text(encoding="utf-8")) if path.exists() else {}
    return data


def tr(message: str, /, **values: Any) -> str:
    """Le message dans la langue de la requête en cours, ses parties variables remplies."""
    lang = _language.get()
    template = message if lang == SOURCE else catalog(lang).get(message, message)
    return template.format(**values) if values else template


def N_(message: str) -> str:  # noqa: N802 (la convention de gettext)
    """Marque un texte gardé en français, traduit plus tard à la lecture par `tr`."""
    return message


class LanguageMiddleware:
    """Pose la langue de chaque requête, le temps de la traiter."""

    def __init__(self, app: ASGIApp) -> None:
        self._app = app

    async def __call__(self, scope: Scope, receive: Receive, send: Send) -> None:
        if scope["type"] != "http":
            await self._app(scope, receive, send)
            return
        header = next((v.decode("latin-1") for k, v in scope["headers"] if k == b"accept-language"), "")
        token = _language.set(language_of(header))
        try:
            await self._app(scope, receive, send)
        finally:
            _language.reset(token)
