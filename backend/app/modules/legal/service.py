import html
import re
from pathlib import Path

from app.core.i18n import current_language, tr
from app.modules.legal.schemas import LegalPage, LegalTextOut

TEXTS = Path(__file__).parent / "texts"
# Le texte de référence : les traductions suivent, relues comme lui.
REFERENCE = "fr"


class LegalService:
    """Les textes légaux de Diniz : mentions légales, conditions d'utilisation, politique de confidentialité,
    conditions de vente de Collab. Gardés sur le serveur pour être corrigés sans mettre l'app à jour, dans la langue
    du téléphone quand ils sont traduits."""

    def text(self, page: LegalPage) -> LegalTextOut:
        language = current_language()
        path = TEXTS / language / f"{page.value}.md"
        if not path.exists():
            language, path = REFERENCE, TEXTS / REFERENCE / f"{page.value}.md"
        return LegalTextOut(page=page, title=_title(page), language=language, markdown=path.read_text(encoding="utf-8"))


def _title(page: LegalPage) -> str:
    match page:
        case LegalPage.MENTIONS:
            return tr("Mentions légales")
        case LegalPage.CONDITIONS:
            return tr("Conditions d'utilisation")
        case LegalPage.CONFIDENTIALITE:
            return tr("Politique de confidentialité")
        case LegalPage.VENTE:
            return tr("Conditions de vente")


def web_page(text: LegalTextOut) -> str:
    """Le texte en page web, lisible par tous à son adresse publique (l'App Store demande celle de la politique de
    confidentialité) : titres, listes, gras ; sobre, clair ou sombre selon le navigateur."""
    blocks = []
    for block in text.markdown.strip().split("\n\n"):
        lines = [line for line in block.splitlines() if line.strip()]
        if not lines:
            continue
        if lines[0].startswith("## "):
            blocks.append(f"<h2>{_inline(lines[0][3:])}</h2>")
            lines = lines[1:]
        if lines and all(line.startswith("- ") for line in lines):
            items = "".join(f"<li>{_inline(line[2:])}</li>" for line in lines)
            blocks.append(f"<ul>{items}</ul>")
        elif lines:
            blocks.append(f"<p>{'<br>'.join(_inline(line) for line in lines)}</p>")
    title = html.escape(text.title)
    return f"""<!doctype html>
<html lang="{html.escape(text.language)}">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>{title} · Diniz</title>
<style>
:root {{ color-scheme: light dark; --text: #1a1a1a; --muted: #6b6b6b; --bg: #fafaf8; }}
@media (prefers-color-scheme: dark) {{ :root {{ --text: #f2f2f0; --muted: #a0a0a0; --bg: #111; }} }}
body {{ margin: 0; background: var(--bg); color: var(--text);
  font: 17px/1.6 -apple-system, BlinkMacSystemFont, "Segoe UI", Helvetica, Arial, sans-serif; }}
main {{ max-width: 680px; margin: 0 auto; padding: 48px 20px 64px; }}
header {{ font-weight: 700; letter-spacing: 0.08em; color: var(--muted); font-size: 13px; }}
h1 {{ font-size: 32px; line-height: 1.2; margin: 8px 0 28px; }}
h2 {{ font-size: 20px; margin: 32px 0 8px; }}
ul {{ padding-left: 20px; }} li {{ margin: 6px 0; }}
</style>
</head>
<body><main>
<header>Diniz</header>
<h1>{title}</h1>
{"".join(blocks)}
</main></body>
</html>
"""


def _inline(text: str) -> str:
    """Échappe le texte, puis rend le gras (**…**)."""
    return re.sub(r"\*\*(.+?)\*\*", r"<strong>\1</strong>", html.escape(text))
