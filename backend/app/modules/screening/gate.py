"""Le contrôle à l'entrée : un texte public (texte d'une publication, nom, bio, thème de battle…) ou une photo de
profil est examiné avant d'être accepté. Refusé, il ne passe pas, et son auteur sait tout de suite pourquoi : il peut le
corriger. Ce n'est pas une décision de modération sur une œuvre publiée : rien n'a paru.

Examen éteint (pas de clés Sightengine) : tout passe. Sightengine ne répond pas : rien ne passe, on réessaie.
Ce module ne dépend que du client et des règles : n'importe quel module peut s'en servir sans boucle d'imports.
"""

import asyncio

from app.core.config import Settings
from app.core.i18n import N_, tr
from app.core.usage import usage_book
from app.modules.screening.client import ScreeningClient
from app.modules.screening.openai_moderation import OpenAIModeration
from app.modules.screening.rules import TEXT_CAUSES, Thresholds, Verdict, judge, measures, seen, text_cause

UNAVAILABLE = N_("L'examen automatique ne répond pas : réessaie dans un instant.")


def thresholds(settings: Settings) -> Thresholds:
    return Thresholds(
        blur_nudity=settings.screening_blur_nudity,
        blur_sexual=settings.screening_blur_sexual,
        refuse_sexual=settings.screening_refuse_sexual,
        blur_violence=settings.screening_blur_violence,
        refuse_violence=settings.screening_refuse_violence,
        art=settings.screening_art,
    )


class Gate:
    def __init__(self, settings: Settings) -> None:
        self._settings = settings
        self._client = ScreeningClient(
            settings.sightengine_user,
            settings.sightengine_secret.get_secret_value(),
            settings.screening_timeout_s,
            settings.screening_rate,
            on_spend=lambda n: usage_book(settings).add("sightengine", n),
        )
        self._openai = OpenAIModeration(
            settings.openai_api_key.get_secret_value(), settings.openai_moderation_model, settings.screening_timeout_s
        )

    async def text_verdict(self, *texts: str) -> str | None:
        """Le message à montrer si ces textes sont refusés ; "" : ils passent ; `None` : l'examen ne répond pas.
        Examinés en un seul envoi, par Sightengine et, s'il est branché, par OpenAI, qui lit d'autres langues : le texte
        est refusé si l'un des deux y voit ce qui le fait refuser."""
        text = "\n".join(t.strip() for t in texts if t.strip())
        if not text or not self._client.enabled:
            return ""
        readers = [self._client.check_text(text)]
        if self._openai.enabled:
            readers.append(self._openai.check_text(text))
        found = await asyncio.gather(*readers)
        answers = [f for f in found if f is not None]
        if len(answers) < len(found):
            return None
        classes = {k: max(a.get(k, 0.0) for a in answers) for k in TEXT_CAUSES}
        cause = text_cause(classes, self._settings.screening_refuse_text)
        if not cause:
            return ""
        return tr(
            "Ce texte ne peut pas être publié : notre examen automatique y a vu {cause}. Corrige-le.",
            cause=tr(TEXT_CAUSES[cause]),
        )

    async def text_refusal(self, *texts: str) -> str:
        """Comme `text_verdict`, quand la réponse est attendue tout de suite : sans examen, rien ne passe."""
        verdict = await self.text_verdict(*texts)
        return tr(UNAVAILABLE) if verdict is None else verdict

    async def avatar_refusal(self, path: str) -> str:
        """Le message à montrer si cette photo ne peut pas être une photo de profil ; "" : elle passe. Une photo de
        profil se voit partout, sans avertissement possible : ce qui serait flouté sur une œuvre est refusé ici."""
        if not self._client.enabled:
            return ""
        scan = await self._client.scan([path])
        if scan is None:
            return tr(UNAVAILABLE)
        t = thresholds(self._settings)
        outcome = judge(measures(scan.scores.get(path, {}), t.art), t)
        if outcome.verdict is Verdict.CLEAR:
            return ""
        return tr(
            "Cette photo ne peut pas être ta photo de profil : notre examen automatique y a vu {what}.",
            what=tr(seen(outcome)),
        )
