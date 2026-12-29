import uuid
from collections.abc import Sequence
from datetime import UTC, datetime
from typing import Any

from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import Settings
from app.core.errors import ConflictError, NotFoundError, RuleViolationError
from app.core.i18n import current_language, tr
from app.core.live import LiveHub
from app.modules.follows.service import FollowService
from app.modules.identity.schemas import AccountOut
from app.modules.identity.service import IdentityService
from app.modules.messages.service import MessageService
from app.modules.notifications.service import NotificationService
from app.modules.projects.schemas import PersonOut
from app.modules.voice import rules
from app.modules.voice.models import Call, Device
from app.modules.voice.push import Pusher
from app.modules.voice.repository import VoiceRepository
from app.modules.voice.schemas import (
    BadgeOut,
    DeviceIn,
    IceOut,
    IceServerOut,
    VoiceAcceptIn,
    VoiceCallIn,
    VoiceCallOut,
    VoiceCallState,
)

RINGING, ACTIVE = VoiceCallState.RINGING.value, VoiceCallState.ACTIVE.value


def now() -> datetime:
    return datetime.now(UTC)


class VoiceService:
    """Les appels audio à deux : le serveur met en relation et relaie la signalisation, chiffrée de bout en bout ;
    la voix passe de téléphone à téléphone (WebRTC), ou par le relais TURN en secours.

    Un appel sonne 45 s au plus : passé ce délai il est manqué, au tour du travailleur ou à la première lecture.
    """

    def __init__(
        self,
        voice: VoiceRepository,
        identity: IdentityService,
        follows: FollowService,
        messages: MessageService,
        notifications: NotificationService,
        settings: Settings,
        live: LiveHub | None,
        push: Pusher | None,
    ) -> None:
        self._voice = voice
        self._identity = identity
        self._follows = follows
        self._messages = messages
        self._notifications = notifications
        self._settings = settings
        self._live = live
        self._push = push

    @classmethod
    def for_session(
        cls, session: AsyncSession, settings: Settings, live: LiveHub | None = None, push: Pusher | None = None
    ) -> "VoiceService":
        return cls(
            VoiceRepository(session),
            IdentityService.for_session(session),
            FollowService.for_session(session),
            MessageService.for_session(session, settings),
            NotificationService.for_session(session),
            settings,
            live,
            push,
        )

    # ------------------------------------------------------------------ appareils

    async def register_device(self, me: AccountOut, token: str, data: DeviceIn) -> None:
        """Rattache le jeton push au compte et à la connexion en cours ; donné par un autre compte, il change de
        compte (un téléphone passé d'un compte à l'autre)."""
        at = now()
        key = self._identity.session_key(token)
        device = await self._voice.device(data.token)
        if device is None:
            await self._voice.add_device(
                Device(
                    token=data.token,
                    account_id=me.id,
                    session_key=key,
                    platform=data.platform.value,
                    kind=data.kind.value,
                    sandbox=data.sandbox,
                    language=current_language(),
                    time_zone=data.time_zone,
                    updated_at=at,
                )
            )
        else:
            device.account_id = me.id
            device.session_key = key
            device.platform = data.platform.value
            device.kind = data.kind.value
            device.sandbox = data.sandbox
            device.language = current_language()
            device.time_zone = data.time_zone
            device.updated_at = at
        await self._voice.save()

    async def badge(self, me: AccountOut) -> BadgeOut:
        """La pastille de l'icône, comme la portent les notifications (voir `badge_count`)."""
        unread = await self._notifications.unread_count(me.id)
        return BadgeOut(count=unread + (await self._messages.summary(me)).unread)

    async def remove_device(self, me: AccountOut, token: str) -> None:
        await self._voice.delete_device(me.id, token)
        await self._voice.save()

    async def forget_closed_sessions(self) -> None:
        """Les jetons des connexions terminées (déconnexion, appareil retiré, expiration) partent."""
        keys = await self._voice.session_keys()
        alive = await self._identity.live_session_keys(keys)
        await self._voice.forget_sessions([k for k in keys if k not in alive])
        await self._voice.save()

    # ------------------------------------------------------------------ serveurs ICE

    def ice(self, me: AccountOut) -> IceOut:
        """Le relais de la machine du serveur (coturn), avec des identifiants valables une heure ; sans réglages, aucun
        serveur : jamais de STUN public d'un tiers, qui verrait les adresses."""
        ttl = int(rules.TURN_TTL.total_seconds())
        secret = self._settings.turn_secret.get_secret_value()
        host = self._settings.turn_host.strip()
        if not host or not secret:
            return IceOut(ice_servers=[], ttl=ttl)
        username, credential = rules.turn_credentials(secret, me.id, now())
        return IceOut(
            ice_servers=[
                IceServerOut(
                    urls=rules.turn_urls(host, self._settings.turn_port), username=username, credential=credential
                )
            ],
            ttl=ttl,
        )

    # ------------------------------------------------------------------ appels

    async def start(self, me: AccountOut, data: VoiceCallIn) -> VoiceCallOut:
        handle = data.callee.strip().lower().removeprefix("@")
        callee = await self._identity.get_visible_by_handle(handle)
        if callee.id == me.id:
            raise RuleViolationError("On ne s'appelle pas soi-même.")
        if not await self._messages.may_write(me, callee):
            if await self._follows.separated(me.id, callee.id):
                raise NotFoundError(tr("Aucun compte « {handle} ».", handle=handle))
            raise RuleViolationError(tr("{name} ne peut pas recevoir ton appel.", name=callee.display_name))
        # Mes appels restés ouverts (l'app coupée en plein appel) se ferment : on n'est que dans un appel à la fois.
        for previous in await self._voice.live_calls_of(me.id):
            await self._finish(previous, self._hang_up_outcome(previous, me.id))
        at = now()
        busy = await self._busy(callee.id)
        call = await self._voice.add_call(
            Call(
                caller_id=me.id,
                callee_id=callee.id,
                state=VoiceCallState.BUSY.value if busy else RINGING,
                caller_x25519="" if busy else data.x25519,
                caller_mlkem="" if busy else data.mlkem,
                created_at=at,
                ended_at=at if busy else None,
            )
        )
        await self._voice.save()
        if busy:
            # L'appelé, déjà en ligne, n'est pas dérangé ; l'appelant l'apprend par la réponse et par l'évènement.
            await self._tell(
                [me.id], {"type": "call_ended", "call_id": str(call.id), "reason": VoiceCallState.BUSY.value}
            )
            return await self._out(call)
        caller = await self._person(me.id)
        await self._tell([callee.id], self._incoming_event(call, caller))
        if self._push is not None:
            self._push.incoming_call(
                callee.id,
                {
                    "call_id": str(call.id),
                    "caller": caller.model_dump(),
                    "x25519": call.caller_x25519,
                    "mlkem": call.caller_mlkem,
                },
            )
        return await self._out(call)

    async def get(self, me: AccountOut, call_id: str) -> VoiceCallOut:
        call = await self._mine(me, call_id)
        return await self._out(call)

    async def accept(self, me: AccountOut, call_id: str, data: VoiceAcceptIn) -> VoiceCallOut:
        call = await self._mine(me, call_id)
        if call.callee_id != me.id:
            raise RuleViolationError("Seule la personne appelée répond.")
        if not await self._voice.move(call, [RINGING], ACTIVE, answered_at=now()):
            raise ConflictError("Cet appel ne sonne plus.")
        await self._tell(
            [call.caller_id],
            {"type": "call_accepted", "call_id": str(call.id), "x25519": data.x25519, "kem_ct": data.kem_ct},
        )
        return await self._out(call)

    async def decline(self, me: AccountOut, call_id: str) -> VoiceCallOut:
        call = await self._mine(me, call_id)
        if call.callee_id != me.id:
            raise RuleViolationError("Seule la personne appelée refuse un appel.")
        if call.state == ACTIVE:
            raise ConflictError("Cet appel a déjà commencé : raccroche.")
        await self._finish(call, VoiceCallState.DECLINED)
        return await self._out(call)

    async def end(self, me: AccountOut, call_id: str) -> VoiceCallOut:
        """Raccrocher : avant la réponse, l'appelant annule et l'appelé refuse ; après, l'appel est fini. Un appel
        déjà terminé reste tel quel (les deux ont raccroché en même temps)."""
        call = await self._mine(me, call_id)
        if call.state in rules.LIVE_STATES:
            await self._finish(call, self._hang_up_outcome(call, me.id))
        return await self._out(call)

    async def signal(self, me: AccountOut, call_id: str, payload: str) -> None:
        """Relaie la charge chiffrée (offre, réponse, candidats) à l'autre partie, et à elle seule."""
        call = await self._mine(me, call_id)
        if call.state not in rules.LIVE_STATES:
            raise ConflictError("Cet appel est terminé.")
        other = call.callee_id if call.caller_id == me.id else call.caller_id
        await self._tell([other], {"type": "call_signal", "call_id": str(call.id), "payload": payload})

    async def expire(self) -> None:
        """Le tour du travailleur : les appels qui sonnent depuis 45 s sont manqués."""
        for call in await self._voice.ringing_before(now() - rules.RING_TIMEOUT):
            await self._finish(call, VoiceCallState.MISSED)

    async def ringing_events(self, account_id: uuid.UUID) -> list[dict[str, Any]]:
        """À la connexion temps réel : les appels qui sonnent encore pour ce compte (l'app arrive en cours de
        sonnerie, sans push sur Android). L'app ignore le doublon par `call_id`."""
        events = []
        for call in await self._voice.ringing_for(account_id):
            if await self._expired(call):
                continue
            events.append(self._incoming_event(call, await self._person(call.caller_id)))
        return events

    # ------------------------------------------------------------------ outils

    async def _mine(self, me: AccountOut, call_id: str) -> Call:
        try:
            call = await self._voice.call(uuid.UUID(call_id))
        except ValueError:
            call = None
        if call is None or me.id not in (call.caller_id, call.callee_id):
            raise NotFoundError("Cet appel n'existe pas.")
        await self._expired(call)
        return call

    async def _expired(self, call: Call) -> bool:
        """Lu après ses 45 s de sonnerie, l'appel devient manqué."""
        if call.state == RINGING and rules.rang_out(call.created_at, now()):
            await self._finish(call, VoiceCallState.MISSED)
            return True
        return False

    async def _busy(self, account_id: uuid.UUID) -> bool:
        """Déjà en appel : un appel qui sonne encore, ou en cours avec l'app connectée. Un appel resté « en cours »
        alors que l'app n'est plus là (coupée en plein appel) se ferme, et ne rend pas occupé."""
        busy = False
        for call in await self._voice.live_calls_of(account_id):
            if await self._expired(call):
                continue
            if call.state == RINGING or (self._live is not None and self._live.is_connected(account_id)):
                busy = True
            else:
                await self._finish(call, VoiceCallState.ENDED)
        return busy

    async def _finish(self, call: Call, outcome: VoiceCallState) -> None:
        """Termine l'appel (une seule fois, même si deux demandes se croisent) et prévient les deux parties ; avant la
        réponse, l'appelé manque l'appel (ou l'appelant l'annule) : « Appel manqué » sur son téléphone."""
        before = call.state
        if not await self._voice.move(call, rules.LIVE_STATES, outcome.value, ended_at=now()):
            return
        await self._tell(
            [call.caller_id, call.callee_id], {"type": "call_ended", "call_id": str(call.id), "reason": outcome.value}
        )
        if before == RINGING and outcome in (VoiceCallState.MISSED, VoiceCallState.CANCELED) and self._push is not None:
            caller = await self._person(call.caller_id)
            self._push.missed_call(call.callee_id, caller.display_name, str(call.id))

    @staticmethod
    def _hang_up_outcome(call: Call, account_id: uuid.UUID) -> VoiceCallState:
        if call.state == ACTIVE:
            return VoiceCallState.ENDED
        return VoiceCallState.CANCELED if call.caller_id == account_id else VoiceCallState.DECLINED

    @staticmethod
    def _incoming_event(call: Call, caller: PersonOut) -> dict[str, Any]:
        return {
            "type": "call_incoming",
            "call_id": str(call.id),
            "caller": caller.model_dump(),
            "x25519": call.caller_x25519,
            "mlkem": call.caller_mlkem,
        }

    async def _tell(self, account_ids: Sequence[uuid.UUID], event: dict[str, Any]) -> None:
        if self._live is not None:
            await self._live.send(account_ids, event)

    async def _person(self, account_id: uuid.UUID) -> PersonOut:
        account = await self._identity.visible(account_id)
        return PersonOut(handle=account.handle, display_name=account.display_name, avatar_url=account.avatar_url)

    async def _out(self, call: Call) -> VoiceCallOut:
        return VoiceCallOut(
            id=call.id,
            state=VoiceCallState(call.state),
            caller=await self._person(call.caller_id),
            callee=await self._person(call.callee_id),
            created_at=call.created_at,
        )
