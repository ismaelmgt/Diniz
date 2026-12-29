import uuid
from collections.abc import Collection, Sequence
from datetime import datetime
from typing import Any

from sqlalchemy import CursorResult, delete, or_, select, update
from sqlalchemy.ext.asyncio import AsyncSession

from app.modules.voice.models import Call, Device


class VoiceRepository:
    def __init__(self, session: AsyncSession) -> None:
        self._session = session

    # ------------------------------------------------------------------ appareils

    async def device(self, token: str) -> Device | None:
        return await self._session.get(Device, token)

    async def add_device(self, device: Device) -> None:
        self._session.add(device)

    async def delete_device(self, account_id: uuid.UUID, token: str) -> None:
        await self._session.execute(delete(Device).where(Device.account_id == account_id, Device.token == token))

    async def devices(self, account_ids: Collection[uuid.UUID], kind: str, platform: str) -> Sequence[Device]:
        if not account_ids:
            return []
        query = select(Device).where(
            Device.account_id.in_(list(account_ids)), Device.kind == kind, Device.platform == platform
        )
        return (await self._session.scalars(query)).all()

    async def all_devices(self, kind: str, platform: str) -> Sequence[Device]:
        query = select(Device).where(Device.kind == kind, Device.platform == platform)
        return (await self._session.scalars(query)).all()

    async def session_keys(self) -> list[str]:
        return list(await self._session.scalars(select(Device.session_key).distinct()))

    async def forget_tokens(self, tokens: Collection[str]) -> None:
        if tokens:
            await self._session.execute(delete(Device).where(Device.token.in_(list(tokens))))

    async def forget_sessions(self, keys: Collection[str]) -> None:
        if keys:
            await self._session.execute(delete(Device).where(Device.session_key.in_(list(keys))))

    # ------------------------------------------------------------------ appels

    async def add_call(self, call: Call) -> Call:
        self._session.add(call)
        await self._session.flush()
        return call

    async def call(self, call_id: uuid.UUID) -> Call | None:
        return await self._session.get(Call, call_id)

    async def live_calls_of(self, account_id: uuid.UUID) -> Sequence[Call]:
        """Les appels qui occupent encore ce compte (il sonne, ou il parle), appelant ou appelé."""
        query = select(Call).where(
            or_(Call.caller_id == account_id, Call.callee_id == account_id), Call.state.in_(("ringing", "active"))
        )
        return (await self._session.scalars(query)).all()

    async def ringing_for(self, callee_id: uuid.UUID) -> Sequence[Call]:
        query = select(Call).where(Call.callee_id == callee_id, Call.state == "ringing").order_by(Call.created_at)
        return (await self._session.scalars(query)).all()

    async def ringing_before(self, at: datetime) -> Sequence[Call]:
        query = select(Call).where(Call.state == "ringing", Call.created_at <= at)
        return (await self._session.scalars(query)).all()

    async def move(self, call: Call, states: Collection[str], to: str, **values: Any) -> bool:
        """Fait passer l'appel à l'état `to` s'il est encore dans l'un de `states`, en une seule écriture : de deux
        demandes qui se croisent (raccrocher pendant que l'appel expire), une seule l'emporte. Valide la session."""
        result = await self._session.execute(
            update(Call).where(Call.id == call.id, Call.state.in_(list(states))).values(state=to, **values)
        )
        await self._session.commit()
        await self._session.refresh(call)
        return isinstance(result, CursorResult) and result.rowcount == 1

    async def save(self) -> None:
        await self._session.commit()
