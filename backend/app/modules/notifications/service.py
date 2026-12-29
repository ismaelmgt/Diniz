import uuid
from collections.abc import Sequence
from dataclasses import dataclass, field
from datetime import UTC, datetime, timedelta

from sqlalchemy.ext.asyncio import AsyncSession

from app.core.i18n import current_language, use_language
from app.core.push import BellEvent, BellPush, push_of
from app.modules.identity.emails import (
    appeal_outcome_email,
    moderation_email,
    new_login_email,
    report_outcome_email,
    weekly_email,
)
from app.modules.identity.schemas import AccountOut
from app.modules.identity.service import IdentityService
from app.modules.notifications.models import Notification
from app.modules.notifications.repository import NotificationRepository
from app.modules.notifications.schemas import (
    NotificationKind,
    NotificationOut,
    NotificationSettingsIO,
    NotificationStatusOut,
)

GROUP_WINDOW = timedelta(hours=1)  # l'aura reçue sur une œuvre est regroupée : une ligne par heure
LIST_LIMIT = 60
K = NotificationKind
# Réglage qui gouverne chaque type ; par défaut, ce qui pourrait devenir envahissant est coupé.
# Les demandes d'accès à la face Pro (et leur réponse) n'ont pas encore de réglage : toujours envoyées.
SETTING = {
    K.AURA_RECEIVED: "aura_received",
    K.AURA_NEGATIVE: "aura_negative",
    K.CHALLENGE: "challenge",
    K.DUEL_STARTED: "challenge",
    K.DUEL_WITHDRAWN: "challenge",
    K.BATTLE_RESULT: "results",
    K.CALL_PODIUM: "results",
    K.NEW_CALL: "new_call",
    K.FOLLOW_REQUEST: "follow_request",
    # La réponse à ma demande suit le même réglage que les demandes : « Demandes d'abonnement ».
    K.FOLLOW_ACCEPTED: "follow_request",
    K.NEW_WORK: "new_work",
}
DEFAULTS = {
    "aura_received": True,
    "aura_negative": False,
    "challenge": True,
    "results": True,
    "new_call": False,
    "follow_request": True,
    "new_work": False,
    # Le résumé de la semaine par mail : seulement si la personne l'a demandé.
    "weekly_mail": False,
}


# Ce qui part aussi sur le téléphone, tout de suite : ce qui attend une réponse, ou change le cours d'un duel, d'un
# projet, d'un compte. L'aura reçue et les nouvelles œuvres n'y partent qu'en résumé (DIGESTED, voir voice/push.py) ;
# l'aura négative et les nouveaux appels à œuvres restent dans l'activité. Le réglage d'un type vaut pour les deux.
PUSHED = frozenset(
    {
        K.CHALLENGE,
        K.DUEL_STARTED,
        K.DUEL_WITHDRAWN,
        K.BATTLE_RESULT,
        K.CALL_PODIUM,
        K.FOLLOW_REQUEST,
        K.FOLLOW_ACCEPTED,
        K.PRO_ACCESS_REQUEST,
        K.PRO_ACCESS_OPENED,
        K.PROJECT_APPLICATION,
        K.PROJECT_INVITATION,
        K.PROJECT_JOINED,
        K.PROJECT_WELCOME,
        K.ATELIER_VERSION,
        K.ACCORD_TO_SIGN,
        K.MODERATION_DECISION,
        K.REPORT_OUTCOME,
        K.APPEAL_OUTCOME,
        K.NEW_LOGIN,
    }
)
DIGESTED = (K.AURA_RECEIVED, K.NEW_WORK)

# Ce que chaque app sait lire de l'activité : elle annonce sa version dans l'en-tête `X-Diniz-Activity` ; sans lui
# (iPhone 1.1, Android), c'est 1. Un type plus récent que l'app ne lui est pas montré : l'iPhone 1.1 lit les types comme
# une liste fermée, et un seul type inconnu lui ferait perdre toute son activité (« Impossible de charger ton
# activité »).
ACTIVITY_VERSION = 2
SINCE = {K.FOLLOW_ACCEPTED: 2}


def readable_kinds(version: int) -> list[str]:
    """Les types qu'une app de cette version d'activité sait afficher."""
    return [k.value for k in NotificationKind if SINCE.get(k, 1) <= version]


@dataclass(frozen=True)
class Digest:
    """Le résumé d'une période pour le téléphone : l'aura reçue, et les œuvres publiées par les comptes suivis."""

    aura: float = 0.0
    # Le titre de l'œuvre quand toute cette aura est allée à une seule ; vide sinon.
    aura_title: str = ""
    # (nom du compte, titre de l'œuvre), la plus récente d'abord.
    works: list[tuple[str, str]] = field(default_factory=list)


def now() -> datetime:
    return datetime.now(UTC)


class NotificationService:
    """Activité du compte : ce qui le concerne vraiment, jamais de relance ni de compteur d'abonnés."""

    def __init__(
        self, notifications: NotificationRepository, identity: IdentityService, push: BellPush | None = None
    ) -> None:
        self._notifications = notifications
        self._identity = identity
        self._push = push

    @classmethod
    def for_session(cls, session: AsyncSession) -> "NotificationService":
        return cls(NotificationRepository(session), IdentityService.for_session(session), push_of(session.info))

    # ------------------------------------------------------------ émission
    async def aura_received(
        self, recipient_id: uuid.UUID, giver_id: uuid.UUID, content_id: uuid.UUID, title: str, aura: float
    ) -> None:
        kind = K.AURA_RECEIVED if aura >= 0 else K.AURA_NEGATIVE
        if not await self._enabled(recipient_id, kind):
            return
        recent = await self._notifications.recent_for_content(
            recipient_id, kind.value, content_id, now() - GROUP_WINDOW
        )
        if recent is not None:
            actors = [giver_id.hex] + [a for a in recent.actor_ids.split(",") if a and a != giver_id.hex]
            recent.actor_ids = ",".join(actors)
            recent.points += aura
            recent.created_at = now()
            recent.read = False
            await self._notifications.touch(recent)
            return
        await self._add(recipient_id, kind, actors=[giver_id], content_id=content_id, title=title, points=aura)

    async def challenged(
        self, recipient_ids: Sequence[uuid.UUID], challenger_id: uuid.UUID, battle_id: uuid.UUID, theme: str
    ) -> None:
        for rid in recipient_ids:
            if await self._enabled(rid, K.CHALLENGE):
                await self._add(rid, K.CHALLENGE, actors=[challenger_id], title=theme, ref_id=battle_id.hex)

    async def duel_started(
        self, recipient_id: uuid.UUID, opponent_id: uuid.UUID, battle_id: uuid.UUID, theme: str
    ) -> None:
        if await self._enabled(recipient_id, K.DUEL_STARTED):
            await self._add(recipient_id, K.DUEL_STARTED, actors=[opponent_id], title=theme, ref_id=battle_id.hex)

    async def arena_started(self, recipient_id: uuid.UUID, battle_id: uuid.UUID, title: str) -> None:
        """Diniz met une œuvre de cette personne en duel dans l'arène : même type qu'un duel qui commence, sans
        acteur (le nom d'en face tombe au résultat) ; `title` est le texte de son œuvre."""
        if await self._enabled(recipient_id, K.DUEL_STARTED):
            await self._add(recipient_id, K.DUEL_STARTED, title=title[:80], ref_id=battle_id.hex)

    async def duel_withdrawn(
        self, recipient_id: uuid.UUID, by_id: uuid.UUID, battle_id: uuid.UUID, theme: str, *, won: bool
    ) -> None:
        """L'adversaire s'est désisté : le duel est annulé, ou je gagne par forfait (j'avais déjà envoyé mon œuvre)."""
        if await self._enabled(recipient_id, K.DUEL_WITHDRAWN):
            await self._add(
                recipient_id, K.DUEL_WITHDRAWN, actors=[by_id], title=theme, ref_id=battle_id.hex, rank=1 if won else 0
            )

    async def battle_result(self, recipient_id: uuid.UUID, battle_id: uuid.UUID, theme: str, rank: int) -> None:
        if await self._enabled(recipient_id, K.BATTLE_RESULT):
            await self._add(recipient_id, K.BATTLE_RESULT, title=theme, ref_id=battle_id.hex, rank=rank)

    async def call_podium(self, recipient_id: uuid.UUID, call_id: uuid.UUID, theme: str, rank: int) -> None:
        if await self._enabled(recipient_id, K.CALL_PODIUM):
            await self._add(recipient_id, K.CALL_PODIUM, title=theme, ref_id=call_id.hex, rank=rank)

    async def new_call(
        self, candidates: Sequence[uuid.UUID], organizer_id: uuid.UUID, call_id: uuid.UUID, theme: str
    ) -> None:
        """Seulement pour qui l'a demandé (désactivé par défaut)."""
        for rid in await self._notifications.opted_in(
            SETTING[K.NEW_CALL], [c for c in candidates if c != organizer_id]
        ):
            await self._add(rid, K.NEW_CALL, actors=[organizer_id], title=theme, ref_id=call_id.hex)

    async def follow_request(self, recipient_id: uuid.UUID, requester_id: uuid.UUID) -> None:
        if await self._enabled(recipient_id, K.FOLLOW_REQUEST):
            await self._add(recipient_id, K.FOLLOW_REQUEST, actors=[requester_id])

    async def follow_accepted(self, requester_id: uuid.UUID, accepter_id: uuid.UUID) -> None:
        """« X a accepté ta demande d'abonnement », au demandeur, une seule fois ; toucher la ligne ouvre son profil.
        Un refus, lui, reste muet."""
        if await self._enabled(requester_id, K.FOLLOW_ACCEPTED):
            await self._add(requester_id, K.FOLLOW_ACCEPTED, actors=[accepter_id])

    async def follow_request_closed(self, recipient_id: uuid.UUID, requester_id: uuid.UUID) -> None:
        """La demande est acceptée, refusée ou retirée : sa ligne quitte l'activité du destinataire. Personne n'est
        prévenu (un refus reste muet)."""
        await self._notifications.remove(recipient_id, K.FOLLOW_REQUEST.value, requester_id.hex)

    async def pro_access_requested(self, owner_id: uuid.UUID, requester_id: uuid.UUID) -> None:
        """« X demande à voir ta face Pro » : la ligne reste jusqu'à la réponse."""
        await self._add(owner_id, K.PRO_ACCESS_REQUEST, actors=[requester_id])

    async def pro_access_answered(self, owner_id: uuid.UUID, requester_id: uuid.UUID, *, accepted: bool) -> None:
        """La demande quitte l'activité du propriétaire ; seul un accord prévient la personne (un refus reste muet)."""
        await self._notifications.remove(owner_id, K.PRO_ACCESS_REQUEST.value, requester_id.hex)
        if accepted:
            await self._add(requester_id, K.PRO_ACCESS_OPENED, actors=[owner_id])

    async def project_event(
        self,
        recipients: Sequence[uuid.UUID],
        kind: NotificationKind,
        actor_id: uuid.UUID,
        project_id: uuid.UUID,
        title: str,
    ) -> None:
        """Une étape d'un projet (candidature, invitation, arrivée, version, accord à signer) : le titre du projet, et
        le projet à ouvrir. L'acteur ne se prévient jamais lui-même. `ref_id` : l'identifiant du projet avec ses
        tirets, comme l'app le reçoit partout ailleurs (sans eux, la page ouverte depuis l'activité ne le trouve
        pas)."""
        for rid in dict.fromkeys(recipients):
            await self._add(rid, kind, actors=[actor_id], title=title, ref_id=str(project_id))

    async def work_published(
        self, creator_id: uuid.UUID, followers: Sequence[uuid.UUID], content_id: uuid.UUID, title: str
    ) -> None:
        """Seulement pour les abonnés qui l'ont demandé (désactivé par défaut)."""
        for rid in await self._notifications.opted_in(SETTING[K.NEW_WORK], followers):
            await self._add(rid, K.NEW_WORK, actors=[creator_id], content_id=content_id, title=title)

    async def moderation_decision(
        self, recipient_id: uuid.UUID, decision_id: uuid.UUID, label: str, content_id: uuid.UUID | None
    ) -> None:
        """À l'auteur : une décision le concerne. Sans réglage : on ne peut pas s'en désabonner (DSA, art. 17)."""
        await self._add(recipient_id, K.MODERATION_DECISION, content_id=content_id, title=label, ref_id=decision_id.hex)
        await self._identity.mail(recipient_id, moderation_email(label))

    async def report_outcome(self, recipient_ids: Sequence[uuid.UUID], decision_id: uuid.UUID, label: str) -> None:
        """Aux signaleurs : la suite donnée (DSA, art. 16). Jamais le nom du modérateur ni de l'auteur."""
        for rid in dict.fromkeys(recipient_ids):
            await self._add(rid, K.REPORT_OUTCOME, title=label, ref_id=decision_id.hex)
            await self._identity.mail(rid, report_outcome_email(label))

    async def appeal_outcome(
        self, recipient_id: uuid.UUID, decision_id: uuid.UUID, label: str, content_id: uuid.UUID | None
    ) -> None:
        """À l'auteur : son recours est tranché. `ref_id` est la décision contestée, qui porte désormais l'issue."""
        await self._add(recipient_id, K.APPEAL_OUTCOME, content_id=content_id, title=label, ref_id=decision_id.hex)
        await self._identity.mail(recipient_id, appeal_outcome_email(label))

    # ------------------------------------------------------------ lecture
    async def activity(self, me: AccountOut, version: int = ACTIVITY_VERSION) -> list[NotificationOut]:
        """Mon activité. Un compte absent n'y est jamais nommé : il sort des acteurs d'une ligne, et la ligne disparaît
        s'il en était le seul (un abonnement, un défi, une demande). `version` : ce que l'app sait lire (`SINCE`)."""
        await self._skip_unreadable(me, version)
        out = []
        known = set(readable_kinds(version))
        for n in await self._notifications.latest(me.id, LIST_LIMIT):
            # Un type disparu (l'ancien « budget renouvelé ») ne s'affiche plus ; un type trop récent pour l'app non
            # plus.
            if n.kind not in known:
                continue
            named = [uuid.UUID(a) for a in n.actor_ids.split(",") if a]
            actors = [a for a in [await self._identity.present(i) for i in named] if a is not None]
            if named and not actors:
                continue
            actor = actors[0] if actors else None
            out.append(
                NotificationOut(
                    id=n.id.hex,
                    kind=NotificationKind(n.kind),
                    actor_handle=actor.handle if actor else "",
                    actor_name=actor.display_name if actor else "",
                    actor_avatar_url=actor.avatar_url if actor else "",
                    others_count=max(len(actors) - 1, 0),
                    content_id=n.content_id.hex if n.content_id else "",
                    title=n.title,
                    ref_id=n.ref_id,
                    points=round(n.points, 1),
                    rank=n.rank,
                    created_at=n.created_at,
                    unread=not n.read,
                )
            )
        return out

    async def _skip_unreadable(self, me: AccountOut, version: int) -> None:
        """Une app trop ancienne pour certains types ouvre son activité : ces lignes comptent comme vues. Sans cela,
        la pastille de l'icône les garderait pour toujours (l'iPhone 1.1 ne marque lu que ce qu'il affiche)."""
        unseen = [k.value for k in NotificationKind if SINCE.get(k, 1) > version]
        if not unseen or not await self._notifications.count_unread(me.id, unseen):
            return
        await self._notifications.mark_read(me.id, unseen)
        if self._push is not None:
            self._push.badge([me.id])

    async def status(self, me: AccountOut, version: int = ACTIVITY_VERSION) -> NotificationStatusOut:
        """Le point de la cloche : seulement pour ce que l'activité de cette app montrera."""
        return NotificationStatusOut(
            has_unread=await self._notifications.count_unread(me.id, readable_kinds(version)) > 0
        )

    async def mark_read(self, me: AccountOut) -> None:
        had_unread = await self._notifications.has_unread(me.id)
        await self._notifications.mark_read(me.id)
        if had_unread and self._push is not None:
            self._push.badge([me.id])

    async def remove(self, me: AccountOut, notification_id: str) -> None:
        """Effacer une ligne de mon activité (glissée dans l'app). Déjà partie, ou pas à moi : rien ne se passe."""
        try:
            wanted = uuid.UUID(notification_id)
        except ValueError:
            return
        removed = await self._notifications.remove_one(me.id, wanted)
        if removed is not None and not removed.read and self._push is not None:
            self._push.badge([me.id])

    async def unread_count(self, account_id: uuid.UUID) -> int:
        """Les lignes d'activité pas encore lues : la part de la cloche dans la pastille de l'icône."""
        return await self._notifications.count_unread(account_id, [k.value for k in NotificationKind])

    async def digest(self, account_id: uuid.UUID, since: datetime) -> Digest | None:
        """Ce que le résumé du téléphone dit depuis `since` : seulement ce qui n'a pas déjà été lu dans l'activité, et
        seulement les types que le compte garde allumés. None : rien à dire."""
        chosen = DEFAULTS | await self._notifications.settings(account_id)
        kinds = [k.value for k in DIGESTED if chosen[SETTING[k]]]
        if not kinds:
            return None
        rows = await self._notifications.unread_since(account_id, kinds, since)
        named = [uuid.UUID(a) for n in rows for a in n.actor_ids.split(",") if a]
        present = await self._identity.present_many(named)
        aura = 0.0
        aura_works: set[str] = set()
        works: list[tuple[str, str]] = []
        for n in rows:
            actors = [present[uuid.UUID(a)] for a in n.actor_ids.split(",") if a and uuid.UUID(a) in present]
            if not actors:  # un compte absent n'y est jamais nommé ni compté
                continue
            if n.kind == K.AURA_RECEIVED.value:
                aura += n.points
                aura_works.add(n.title)
            else:
                works.append((actors[0].display_name, n.title))
        aura = round(aura, 1)
        if aura <= 0 and not works:
            return None
        title = next(iter(aura_works)) if len(aura_works) == 1 else ""
        return Digest(aura=max(aura, 0.0), aura_title=title, works=works)

    async def weekly_mails(self, at: datetime) -> int:
        """Le dimanche : le résumé de la semaine, par mail, à qui l'a demandé et a une adresse vérifiée ; seulement
        s'il y a quelque chose à dire, et une seule fois par semaine. Rend le nombre de mails partis."""
        year, number, _ = at.isocalendar()
        if not await self._notifications.start_weekly_run(f"{year}-W{number:02d}", at):
            return 0
        addresses = dict(await self._identity.mail_addresses())
        chosen = await self._notifications.opted_in("weekly_mail", list(addresses))
        sent = 0
        previous = current_language()
        try:
            for account_id in chosen:
                digest = await self.digest(account_id, at - timedelta(days=7))
                if digest is None:
                    continue
                # Dans la langue de son app, pas dans celle du serveur.
                use_language(await self._identity.mail_language(account_id))
                await self._identity.mail(account_id, weekly_email(digest.aura, digest.aura_title, digest.works))
                sent += 1
        finally:
            use_language(previous)
        return sent

    async def settings(self, me: AccountOut) -> NotificationSettingsIO:
        return NotificationSettingsIO(**(DEFAULTS | await self._notifications.settings(me.id)))

    async def update_settings(self, me: AccountOut, data: NotificationSettingsIO) -> NotificationSettingsIO:
        await self._notifications.set(me.id, data.model_dump())
        return await self.settings(me)

    # ------------------------------------------------------------ outils
    async def _enabled(self, account_id: uuid.UUID, kind: NotificationKind) -> bool:
        key = SETTING.get(kind)
        if key is None:
            return True
        return (await self._notifications.settings(account_id)).get(key, DEFAULTS[key])

    async def new_login(self, account_id: uuid.UUID, device: str, *, recovered: bool = False) -> None:
        """Une nouvelle connexion au compte : l'appareil, pour que la personne reconnaisse (ou non) que c'est elle."""
        await self._add(account_id, K.NEW_LOGIN, title=device, ref_id="recovery" if recovered else "")
        await self._identity.mail(account_id, new_login_email(device, now(), recovered=recovered))

    async def _add(
        self,
        recipient_id: uuid.UUID,
        kind: NotificationKind,
        *,
        actors: Sequence[uuid.UUID] = (),
        content_id: uuid.UUID | None = None,
        title: str = "",
        ref_id: str = "",
        points: float = 0.0,
        rank: int = 0,
    ) -> None:
        if recipient_id in actors:
            return
        await self._notifications.add(
            Notification(
                recipient_id=recipient_id,
                kind=kind.value,
                actor_ids=",".join(a.hex for a in actors),
                content_id=content_id,
                title=title[:160],
                ref_id=ref_id,
                points=points,
                rank=rank,
            )
        )
        if self._push is not None and kind in PUSHED:
            await self._send(recipient_id, kind, actors, title, ref_id, rank)

    async def _send(
        self,
        recipient_id: uuid.UUID,
        kind: NotificationKind,
        actors: Sequence[uuid.UUID],
        title: str,
        ref_id: str,
        rank: int,
    ) -> None:
        """La même ligne sur le téléphone. Un compte absent n'y est jamais nommé : sa ligne ne part pas."""
        name = handle = ""
        if actors:
            actor = await self._identity.present(actors[0])
            if actor is None:
                return
            name, handle = actor.display_name, actor.handle
        assert self._push is not None
        self._push.bell(
            BellEvent(
                recipient_id=recipient_id,
                kind=kind.value,
                actor_name=name,
                actor_handle=handle,
                title=title,
                ref_id=ref_id,
                rank=rank,
            )
        )
