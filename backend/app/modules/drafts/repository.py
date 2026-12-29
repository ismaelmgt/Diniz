import uuid
from datetime import datetime

from sqlalchemy import delete, select
from sqlalchemy.ext.asyncio import AsyncSession

from app.modules.drafts.models import (
    Draft,
    DraftBattle,
    DraftContinuation,
    DraftMedia,
    DraftMontage,
    DraftPage,
    DraftProject,
    DraftSound,
    DraftSoundLength,
    DraftSoundName,
)


class DraftRepository:
    def __init__(self, session: AsyncSession) -> None:
        self._session = session

    async def get(self, draft_id: uuid.UUID) -> Draft | None:
        return await self._session.get(Draft, draft_id)

    async def add(self, draft: Draft) -> Draft:
        self._session.add(draft)
        await self._session.commit()
        await self._session.refresh(draft)
        return draft

    async def media(self, draft_id: uuid.UUID) -> list[DraftMedia]:
        query = select(DraftMedia).where(DraftMedia.draft_id == draft_id).order_by(DraftMedia.position)
        return list(await self._session.scalars(query))

    async def replace_media(self, draft_id: uuid.UUID, items: list[tuple[uuid.UUID, str]]) -> None:
        await self._session.execute(delete(DraftMedia).where(DraftMedia.draft_id == draft_id))
        for position, (upload_id, edit_json) in enumerate(items):
            self._session.add(
                DraftMedia(draft_id=draft_id, position=position, upload_id=upload_id, edit_json=edit_json)
            )

    async def by_author(self, author_id: uuid.UUID, states: tuple[str, ...]) -> list[Draft]:
        query = (
            select(Draft)
            .where(Draft.author_id == author_id, Draft.state.in_(states))
            .order_by(Draft.updated_at.desc())
            .limit(100)
        )
        return list(await self._session.scalars(query))

    async def in_state(self, state: str, limit: int = 20) -> list[Draft]:
        query = select(Draft).where(Draft.state == state).order_by(Draft.updated_at).limit(limit)
        return list(await self._session.scalars(query))

    async def due(self, now: datetime) -> list[Draft]:
        query = select(Draft).where(Draft.state == "programme", Draft.scheduled_at <= now).limit(50)
        return list(await self._session.scalars(query))

    async def stale(self, before: datetime) -> list[Draft]:
        query = select(Draft).where(Draft.state.in_(("brouillon", "echec")), Draft.updated_at < before).limit(200)
        return list(await self._session.scalars(query))

    async def continuation(self, draft_id: uuid.UUID) -> DraftContinuation | None:
        return await self._session.get(DraftContinuation, draft_id)

    async def set_continuation(self, draft_id: uuid.UUID, parent_id: uuid.UUID | None) -> None:
        await self._session.execute(delete(DraftContinuation).where(DraftContinuation.draft_id == draft_id))
        if parent_id is not None:
            self._session.add(DraftContinuation(draft_id=draft_id, parent_id=parent_id))

    async def battle(self, draft_id: uuid.UUID) -> DraftBattle | None:
        return await self._session.get(DraftBattle, draft_id)

    async def set_battle(self, draft_id: uuid.UUID, battle_id: uuid.UUID | None) -> None:
        await self._session.execute(delete(DraftBattle).where(DraftBattle.draft_id == draft_id))
        if battle_id is not None:
            self._session.add(DraftBattle(draft_id=draft_id, battle_id=battle_id))

    async def project(self, draft_id: uuid.UUID) -> DraftProject | None:
        return await self._session.get(DraftProject, draft_id)

    async def set_project(self, draft_id: uuid.UUID, project_id: uuid.UUID | None) -> None:
        await self._session.execute(delete(DraftProject).where(DraftProject.draft_id == draft_id))
        if project_id is not None:
            self._session.add(DraftProject(draft_id=draft_id, project_id=project_id))

    async def sound(self, draft_id: uuid.UUID) -> DraftSound | None:
        return await self._session.get(DraftSound, draft_id)

    async def set_sound(self, draft_id: uuid.UUID, track_id: uuid.UUID | None, start: float = 0) -> None:
        await self._session.execute(delete(DraftSound).where(DraftSound.draft_id == draft_id))
        if track_id is not None or start > 0:
            self._session.add(DraftSound(draft_id=draft_id, track_id=track_id, start=start))

    async def sound_length(self, draft_id: uuid.UUID) -> float | None:
        row = await self._session.get(DraftSoundLength, draft_id)
        return row.length if row else None

    async def set_sound_length(self, draft_id: uuid.UUID, length: float) -> None:
        await self._session.execute(delete(DraftSoundLength).where(DraftSoundLength.draft_id == draft_id))
        if length != 60:
            self._session.add(DraftSoundLength(draft_id=draft_id, length=length))

    async def sound_name(self, draft_id: uuid.UUID) -> DraftSoundName | None:
        return await self._session.get(DraftSoundName, draft_id)

    async def set_sound_name(self, draft_id: uuid.UUID, name: str, is_open: bool) -> None:
        await self._session.execute(delete(DraftSoundName).where(DraftSoundName.draft_id == draft_id))
        if name.strip() or not is_open:
            self._session.add(DraftSoundName(draft_id=draft_id, name=name.strip(), is_open=is_open))

    async def page(self, draft_id: uuid.UUID) -> DraftPage | None:
        return await self._session.get(DraftPage, draft_id)

    async def set_page(self, draft_id: uuid.UUID, page_json: str | None) -> None:
        await self._session.execute(delete(DraftPage).where(DraftPage.draft_id == draft_id))
        if page_json is not None:
            self._session.add(DraftPage(draft_id=draft_id, page_json=page_json))

    async def montage(self, draft_id: uuid.UUID) -> DraftMontage | None:
        return await self._session.get(DraftMontage, draft_id)

    async def set_montage(self, draft_id: uuid.UUID, montage_json: str | None) -> None:
        await self._session.execute(delete(DraftMontage).where(DraftMontage.draft_id == draft_id))
        if montage_json is not None:
            self._session.add(DraftMontage(draft_id=draft_id, montage_json=montage_json))

    async def remove(self, draft: Draft) -> None:
        await self._session.execute(delete(DraftMontage).where(DraftMontage.draft_id == draft.id))
        await self._session.execute(delete(DraftPage).where(DraftPage.draft_id == draft.id))
        await self._session.execute(delete(DraftSound).where(DraftSound.draft_id == draft.id))
        await self._session.execute(delete(DraftSoundLength).where(DraftSoundLength.draft_id == draft.id))
        await self._session.execute(delete(DraftSoundName).where(DraftSoundName.draft_id == draft.id))
        await self._session.execute(delete(DraftContinuation).where(DraftContinuation.draft_id == draft.id))
        await self._session.execute(delete(DraftProject).where(DraftProject.draft_id == draft.id))
        await self._session.execute(delete(DraftBattle).where(DraftBattle.draft_id == draft.id))
        await self._session.execute(delete(DraftMedia).where(DraftMedia.draft_id == draft.id))
        await self._session.delete(draft)
        await self._session.commit()

    async def save(self) -> None:
        await self._session.commit()
