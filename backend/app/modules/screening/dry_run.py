"""L'examen à blanc : ce que l'examen automatique déciderait sur les œuvres déjà publiées, sans rien décider ni noter.

    python -m app.modules.screening.dry_run

Il ne sort que des comptes, des scores et des identifiants d'œuvres (jamais une image) : de quoi régler les seuils sur
de vraies œuvres avant d'allumer l'examen. Les images partent chez Sightengine (clés dans backend/.env) : à lancer
seulement avec l'accord de l'utilisateur. La base est celle de `DINIZ_DATABASE_URL` (voir app/core/config.py).
"""

import asyncio
from collections import Counter

from app.core.config import get_settings
from app.core.db import Database
from app.modules.screening.rules import LABELS, Verdict
from app.modules.screening.service import ScreeningService, Trial

COUNTS = {Verdict.CLEAR: "publiées", Verdict.SENSITIVE: "floutées", Verdict.REFUSED: "refusées", None: "sans réponse"}
ONE = {Verdict.CLEAR: "publiée", Verdict.SENSITIVE: "floutée", Verdict.REFUSED: "refusée", None: "sans réponse"}
NAMES = {"sexual": "sexuel", "nudity": "nudité", "gore": "gore", "graphic": "gore grave"}
BANDS = (0.3, 0.5, 0.7, 0.85)
SHOWN = 15  # les œuvres signalées, puis les plus proches d'un seuil


def _n(x: float) -> str:
    return f"{x:.2f}".replace(".", ",")


def report(trials: list[Trial]) -> str:
    counts = Counter(t.verdict for t in trials)
    lines = [f"{counts.get(v, 0):>5} {word}" for v, word in COUNTS.items()]
    lines += ["", "Œuvres au-dessus de " + " · ".join(_n(b) for b in BANDS) + " :"]
    for label in LABELS:
        above = (sum(1 for t in trials if t.scores.get(label, 0.0) >= b) for b in BANDS)
        lines.append(f"  {NAMES[label]:<11}" + " · ".join(f"{n:>3}" for n in above))
    judged = [t for t in trials if t.verdict is not None]
    flagged = [t for t in judged if t.verdict is not Verdict.CLEAR]
    closest = sorted(
        (t for t in judged if t.verdict is Verdict.CLEAR),
        key=lambda t: max(t.scores.get("sexual", 0.0), t.scores.get("nudity", 0.0)),
        reverse=True,
    )
    lines += ["", "Les plus hauts scores (" + " · ".join(NAMES[label] for label in LABELS) + ") :"]
    for t in flagged + closest[: max(0, SHOWN - len(flagged))]:
        scores = " · ".join(_n(t.scores.get(label, 0.0)) for label in LABELS)
        lines.append(f"  {ONE[t.verdict]:<8} {t.work_id}  {scores}")
    loudest = sorted(judged, key=lambda t: t.scores.get("gore", 0.0), reverse=True)
    lines += ["", "Les plus hauts en gore :"]
    lines += [f"  {t.work_id}  {_n(t.scores.get('gore', 0.0))}" for t in loudest[:5]]
    return "\n".join(lines)


async def run(database: Database) -> str:
    settings = get_settings()
    if not settings.screening_enabled:
        return "Renseigne DINIZ_SIGHTENGINE_USER et DINIZ_SIGHTENGINE_SECRET dans backend/.env."
    try:
        async for session in database.session():
            return report(await ScreeningService.for_session(session, settings).dry_run())
        return ""
    finally:
        await database.dispose()


def main() -> None:
    print(asyncio.run(run(Database(get_settings().database_url))))


if __name__ == "__main__":
    main()
