"""Les notifications poussées vers les iPhone : l'appel entrant (VoIP, PushKit), l'appel manqué, le message reçu, les
lignes de l'activité qui comptent (un défi, un duel qui commence, un résultat, une demande, Collab, la modération), et
un résumé de l'aura reçue et des œuvres des comptes suivis, jamais une alerte par don ni par œuvre.

Chaque envoi part en arrière-plan, avec sa propre session de base : la requête qui l'a causé n'attend pas Apple et
n'échoue jamais à cause de lui (les erreurs sont journalisées). Un jeton refusé par Apple est effacé ; celui d'une
connexion terminée (déconnexion, appareil retiré) aussi, sans rien recevoir. Chaque alerte porte la pastille de
l'icône : ce qui reste à lire (l'activité et les conversations), remise à jour après chaque lecture.
"""

import asyncio
import logging
import uuid
from collections.abc import Callable, Collection, Coroutine
from datetime import datetime, timedelta
from typing import Any
from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import Settings
from app.core.db import Database
from app.core.i18n import N_, SOURCE, catalog
from app.core.push import BellEvent
from app.modules.identity.service import IdentityService
from app.modules.messages.service import MessageService
from app.modules.notifications.schemas import NotificationKind
from app.modules.notifications.service import Digest, NotificationService
from app.modules.voice.apns import ApnsClient, Delivery
from app.modules.voice.models import Device
from app.modules.voice.repository import VoiceRepository
from app.modules.voice.schemas import DeviceKind, DevicePlatform

NEW_MESSAGE = N_("Nouveau message")
MISSED_CALL = N_("Appel manqué de {name}")
K = NotificationKind
# Le texte de chaque ligne de l'activité sur le téléphone : celui de la cloche, sans contenu privé (le motif d'une
# décision de modération reste dans l'app). Un type absent d'ici ne part pas.
BELL_TEXTS = {
    K.CHALLENGE: N_("{name} te défie : « {title} »"),
    K.DUEL_STARTED: N_("{name} commence un duel avec toi : « {title} »"),
    K.BATTLE_RESULT: N_("Battle « {title} » terminée. Ta place : {rank}"),
    K.CALL_PODIUM: N_("Appel « {title} » : tu es sur le podium. Ta place : {rank}"),
    K.FOLLOW_REQUEST: N_("{name} demande à s'abonner"),
    K.FOLLOW_ACCEPTED: N_("{name} a accepté ta demande d'abonnement"),
    K.PRO_ACCESS_REQUEST: N_("{name} demande à voir ta face Collab"),
    K.PRO_ACCESS_OPENED: N_("{name} t'a ouvert sa face Collab"),
    K.PROJECT_APPLICATION: N_("{name} propose sa candidature pour « {title} »"),
    K.PROJECT_INVITATION: N_("{name} t'invite dans son projet « {title} »"),
    K.PROJECT_JOINED: N_("{name} a rejoint ton projet « {title} »"),
    K.PROJECT_WELCOME: N_("{name} t'accueille dans l'équipe de « {title} »"),
    K.ATELIER_VERSION: N_("{name} a déposé une version dans « {title} »"),
    K.ACCORD_TO_SIGN: N_("{name} te demande de signer l'accord de « {title} »"),
    K.MODERATION_DECISION: N_("Une décision de modération te concerne"),
    K.REPORT_OUTCOME: N_("Ton signalement a été examiné"),
    K.APPEAL_OUTCOME: N_("Ton recours a été examiné"),
    K.NEW_LOGIN: N_("Nouvelle connexion à ton compte, sur {title}"),
}
DUEL_WITHDRAWN = N_("{name} se retire du duel « {title} »")
DUEL_FORFEIT = N_("{name} se retire : tu gagnes « {title} » par forfait")
# L'arène : DINIZ met une œuvre en duel (un duel qui commence, sans acteur : le nom d'en face tombe au résultat).
ARENA_STARTED = N_("Ton œuvre « {title} » entre en battle")
RECOVERY_LOGIN = N_("Mot de passe changé avec un code de secours, sur {title}")
# Un direct commence : ses abonnés sont prévenus (avec l'œuvre dont il parle, s'il y en a une).
STREAM_STARTED = N_("{name} est en direct")
STREAM_STARTED_ON = N_("{name} est en direct · {title}")
SOME_DEVICE = N_("un appareil")
# Un nom vide entre guillemets : une œuvre publiée sans texte, un duel de l'arène (il n'a pas de thème).
UNTITLED = N_("Sans titre")
ARENA = N_("Arène")
# L'écran que l'app ouvre quand on touche la notification (`open.screen`, et `open.id` ce qu'il désigne).
_BATTLE = {K.CHALLENGE, K.DUEL_STARTED, K.DUEL_WITHDRAWN, K.BATTLE_RESULT}
_PROJECT = {
    K.PROJECT_APPLICATION,
    K.PROJECT_INVITATION,
    K.PROJECT_JOINED,
    K.PROJECT_WELCOME,
    K.ATELIER_VERSION,
    K.ACCORD_TO_SIGN,
}

# Le résumé : chaque soir à 19 h, à l'heure du téléphone (son fuseau, donné avec son jeton ; Paris sans lui). Un
# résumé que le serveur n'a pas pu faire partir à l'heure (arrêté) part encore dans les 3 heures, jamais plus tard.
DIGEST_HOURS = (19,)
DIGEST_LATE = timedelta(hours=3)
DIGEST_SPAN = timedelta(hours=24)  # au premier résumé d'un téléphone : ce qui n'est pas lu depuis la veille
DEFAULT_ZONE = "Europe/Paris"
DIGEST_AURA = N_("Aura reçue : +{points}")
DIGEST_AURA_ON = N_("Aura reçue sur « {title} » : +{points}")
DIGEST_WORK = N_("Nouvelle œuvre de {name} : « {title} »")
DIGEST_WORKS = N_("Nouvelles œuvres de {names}")
# Les langues qui écrivent les décimales avec une virgule (« +2,5 »).
_DECIMAL_COMMA = {
    "fr", "es", "de", "it", "pt-BR", "pt-PT", "nl", "pl", "cs", "ro", "ru", "uk", "el", "tr", "id", "vi",
}  # fmt: skip
_log = logging.getLogger("diniz.push")

# Ce qui part vers un téléphone : la charge et les en-têtes propres à ce type de notification.
Build = Callable[[Device], dict[str, Any]]


def _say(language: str, message: str, **values: Any) -> str:
    """Le texte dans la langue de l'app du téléphone (celle qu'elle avait en donnant son jeton)."""
    template = message if language == SOURCE else catalog(language).get(message, message)
    return template.format(**values) if values else template


def _points(language: str, value: float) -> str:
    text = f"{value:.1f}".removesuffix(".0")
    return text.replace(".", ",") if language in _DECIMAL_COMMA else text


def bell_text(language: str, event: BellEvent) -> str | None:
    """La ligne de l'activité telle qu'elle s'affiche sur le téléphone ; None : ce type ne part pas."""
    kind = NotificationKind(event.kind)
    if kind is K.DUEL_WITHDRAWN:
        message = DUEL_FORFEIT if event.rank == 1 else DUEL_WITHDRAWN
    elif kind is K.DUEL_STARTED and not event.actor_name:
        message = ARENA_STARTED
    elif kind is K.NEW_LOGIN and event.ref_id == "recovery":
        message = RECOVERY_LOGIN
    elif kind in BELL_TEXTS:
        message = BELL_TEXTS[kind]
    else:
        return None
    unnamed = SOME_DEVICE if kind is K.NEW_LOGIN else ARENA if kind is K.BATTLE_RESULT else UNTITLED
    title = event.title or _say(language, unnamed)
    return _say(language, message, name=event.actor_name, title=title, rank=event.rank)


def bell_screen(event: BellEvent) -> dict[str, str]:
    """L'écran qu'ouvre la notification touchée : le duel, le projet, les demandes d'abonnement, le profil de qui a
    accepté ma demande, sinon l'activité. Une app qui ne connaît pas l'écran s'ouvre simplement."""
    kind = NotificationKind(event.kind)
    if kind in _BATTLE and event.ref_id:
        return {"screen": "battle", "id": event.ref_id}
    if kind in _PROJECT and event.ref_id:
        return {"screen": "project", "id": event.ref_id}
    if kind is K.FOLLOW_REQUEST:
        return {"screen": "follow_requests", "id": ""}
    if kind is K.FOLLOW_ACCEPTED and event.actor_handle:
        return {"screen": "profile", "id": event.actor_handle}
    return {"screen": "activity", "id": ""}


def digest_text(language: str, digest: Digest) -> str:
    """Le résumé en une ou deux lignes : l'aura reçue, puis les nouvelles œuvres (trois noms au plus)."""
    lines = []
    if digest.aura > 0:
        points = _points(language, digest.aura)
        if digest.aura_title:
            lines.append(_say(language, DIGEST_AURA_ON, title=digest.aura_title, points=points))
        else:
            lines.append(_say(language, DIGEST_AURA, points=points))
    if len(digest.works) == 1:
        name, title = digest.works[0]
        lines.append(_say(language, DIGEST_WORK, name=name, title=title or _say(language, UNTITLED)))
    elif digest.works:
        names = list(dict.fromkeys(name for name, _ in digest.works))
        listed = ", ".join(names[:3]) + ("…" if len(names) > 3 else "")
        lines.append(_say(language, DIGEST_WORKS, names=listed))
    return "\n".join(lines)


def _zone(name: str) -> ZoneInfo:
    for candidate in (name, DEFAULT_ZONE):
        try:
            return ZoneInfo(candidate) if candidate else ZoneInfo(DEFAULT_ZONE)
        except (ZoneInfoNotFoundError, ValueError):
            continue
    return ZoneInfo("UTC")


def digest_slot(device: Device, at: datetime) -> datetime | None:
    """L'heure du résumé que ce téléphone attend maintenant, ou None : pas encore l'heure, déjà fait, ou trop tard."""
    local = at.astimezone(_zone(device.time_zone))
    slots = []
    for hour in DIGEST_HOURS:
        slot = local.replace(hour=hour, minute=0, second=0, microsecond=0)
        slots.append(slot if slot <= local else slot - timedelta(days=1))
    slot = max(slots)
    if at - slot > DIGEST_LATE or (device.digest_at is not None and device.digest_at >= slot):
        return None
    return slot


async def badge_count(session: AsyncSession, settings: Settings, account_id: uuid.UUID) -> int:
    """La pastille de l'icône : les lignes d'activité pas lues, et les conversations qui ont du nouveau (celles que
    montre l'avion en papier de Général : ni les demandes, ni les conversations en sourdine)."""
    count = await NotificationService.for_session(session).unread_count(account_id)
    me = await IdentityService.for_session(session).present(account_id)
    if me is not None:
        count += (await MessageService.for_session(session, settings).summary(me)).unread
    return count


class Pusher:
    def __init__(self, database: Database, settings: Settings, apns: ApnsClient | None = None) -> None:
        self._database = database
        self._settings = settings
        self._apns = apns if apns is not None else ApnsClient(settings)
        self._tasks: set[asyncio.Task[None]] = set()

    @property
    def enabled(self) -> bool:
        return self._apns.enabled

    # ------------------------------------------------------------------ ce qui part

    def incoming_call(self, callee_id: uuid.UUID, payload: dict[str, Any]) -> None:
        """L'appel entrant, aux jetons VoIP de l'appelé : il sonne même app fermée (CallKit). Envoyé même s'il est
        connecté en direct : l'iPhone ignore le doublon par `call_id`."""
        topic = f"{self._apns.bundle_id}.voip"
        self._spawn(
            [callee_id],
            DeviceKind.VOIP,
            lambda _: payload,
            push_type="voip",
            topic=topic,
            expiration=0,
        )

    def missed_call(self, callee_id: uuid.UUID, caller_name: str, call_id: str) -> None:
        """« Appel manqué de … », une alerte ordinaire (jamais un push VoIP après coup : iOS le punirait)."""
        self._spawn(
            [callee_id],
            DeviceKind.ALERT,
            lambda device: {
                "aps": {"alert": {"body": _say(device.language, MISSED_CALL, name=caller_name)}, "sound": "default"},
                "call_id": call_id,
            },
            push_type="alert",
            topic=self._apns.bundle_id,
            with_badge=True,
        )

    def new_message(self, recipients: Collection[uuid.UUID], sender_name: str, conversation_id: str) -> None:
        """« Nouveau message », jamais le texte du message ; regroupé par conversation sur l'écran verrouillé."""
        self._spawn(
            recipients,
            DeviceKind.ALERT,
            lambda device: {
                "aps": {
                    "alert": {"title": sender_name, "body": _say(device.language, NEW_MESSAGE)},
                    "sound": "default",
                    "thread-id": conversation_id,
                },
                "conversation_id": conversation_id,
            },
            push_type="alert",
            topic=self._apns.bundle_id,
            with_badge=True,
        )

    def bell(self, event: BellEvent) -> None:
        """Une ligne de l'activité, dans la langue du téléphone ; regroupée par duel ou par projet sur l'écran
        verrouillé. Toucher la notification ouvre ce qu'elle désigne."""
        if bell_text(SOURCE, event) is None:
            return
        screen = bell_screen(event)
        thread = f"{screen['screen']}-{screen['id']}" if screen["id"] else screen["screen"]

        def build(device: Device) -> dict[str, Any]:
            return {
                "aps": {
                    "alert": {"body": bell_text(device.language, event)},
                    "sound": "default",
                    "thread-id": thread,
                },
                "open": screen,
            }

        self._spawn(
            [event.recipient_id],
            DeviceKind.ALERT,
            build,
            push_type="alert",
            topic=self._apns.bundle_id,
            with_badge=True,
        )

    def stream_started(self, recipients: Collection[uuid.UUID], name: str, stream_id: str, title: str) -> None:
        """« … est en direct » chez ses abonnés ; la toucher ouvre le direct."""

        def build(device: Device) -> dict[str, Any]:
            body = (
                _say(device.language, STREAM_STARTED_ON, name=name, title=title)
                if title
                else _say(device.language, STREAM_STARTED, name=name)
            )
            return {
                "aps": {"alert": {"body": body}, "sound": "default", "thread-id": f"live-{stream_id}"},
                "open": {"screen": "live", "id": stream_id},
            }

        self._spawn(recipients, DeviceKind.ALERT, build, push_type="alert", topic=self._apns.bundle_id)

    def badge(self, account_ids: Collection[uuid.UUID]) -> None:
        """La pastille seule, sans alerte ni son (une lecture) : les autres téléphones du compte la mettent à jour."""
        self._spawn(
            account_ids,
            DeviceKind.ALERT,
            lambda _: {"aps": {}},
            push_type="alert",
            topic=self._apns.bundle_id,
            priority=5,
            with_badge=True,
        )

    async def digests(self, at: datetime) -> None:
        """Les résumés dont c'est l'heure (le travailleur passe chaque minute) : un par téléphone, sans son, seulement
        s'il y a quelque chose à dire ; ce qui a déjà été lu dans l'activité n'y est pas."""
        if not self.enabled:
            return
        try:
            async for session in self._database.session():
                repository = VoiceRepository(session)
                due = [
                    (device, slot)
                    for device in await repository.all_devices(DeviceKind.ALERT.value, DevicePlatform.IOS.value)
                    if (slot := digest_slot(device, at)) is not None
                ]
                if not due:
                    return
                alive = await IdentityService.for_session(session).live_session_keys(
                    list({d.session_key for d, _ in due})
                )
                notifications = NotificationService.for_session(session)
                gone: set[str] = set()
                for device, _ in due:
                    since = device.digest_at or at - DIGEST_SPAN
                    device.digest_at = at
                    if device.session_key not in alive:
                        continue
                    digest = await notifications.digest(device.account_id, since)
                    if digest is None:
                        continue
                    payload = {
                        "aps": {
                            "alert": {"body": digest_text(device.language, digest)},
                            "thread-id": "digest",
                            "badge": await badge_count(session, self._settings, device.account_id),
                        },
                        "open": {"screen": "activity", "id": ""},
                    }
                    outcome = await self._apns.send(
                        device.token,
                        payload,
                        sandbox=device.sandbox,
                        push_type="alert",
                        topic=self._apns.bundle_id,
                        priority=5,
                    )
                    if outcome is Delivery.GONE:
                        gone.add(device.token)
                await repository.save()
                if gone:
                    await repository.forget_tokens(gone)
                    await repository.save()
        except Exception:
            _log.exception("Résumés interrompus")

    # ------------------------------------------------------------------ en arrière-plan

    def _spawn(self, account_ids: Collection[uuid.UUID], kind: DeviceKind, build: Build, **options: Any) -> None:
        if not self.enabled or not account_ids:
            return
        self._keep(self._deliver(list(account_ids), kind, build, **options))

    def _keep(self, work: Coroutine[Any, Any, None]) -> None:
        task = asyncio.get_running_loop().create_task(work)
        self._tasks.add(task)
        task.add_done_callback(self._tasks.discard)

    async def _deliver(
        self, account_ids: list[uuid.UUID], kind: DeviceKind, build: Build, with_badge: bool = False, **options: Any
    ) -> None:
        try:
            async for session in self._database.session():
                repository = VoiceRepository(session)
                devices = await repository.devices(account_ids, kind.value, DevicePlatform.IOS.value)
                if not devices:
                    return
                alive = await IdentityService.for_session(session).live_session_keys(
                    list({d.session_key for d in devices})
                )
                gone = {d.token for d in devices if d.session_key not in alive}
                badges: dict[uuid.UUID, int] = {}
                for device in devices:
                    if device.token in gone:
                        continue
                    payload = build(device)
                    if with_badge:
                        if device.account_id not in badges:
                            badges[device.account_id] = await badge_count(session, self._settings, device.account_id)
                        payload["aps"]["badge"] = badges[device.account_id]
                    outcome = await self._apns.send(device.token, payload, sandbox=device.sandbox, **options)
                    if outcome is Delivery.GONE:
                        gone.add(device.token)
                if gone:
                    await repository.forget_tokens(gone)
                    await repository.save()
        except Exception:
            _log.exception("Envoi de notifications interrompu")

    async def drain(self) -> None:
        """Attend les envois en cours (arrêt du serveur, essais)."""
        while self._tasks:
            await asyncio.gather(*list(self._tasks), return_exceptions=True)

    async def close(self) -> None:
        await self.drain()
        await self._apns.close()
