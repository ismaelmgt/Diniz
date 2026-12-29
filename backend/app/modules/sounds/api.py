import uuid
from typing import Annotated

from fastapi import APIRouter, Depends, Query

from app.core.deps import SessionDep, SettingsDep
from app.core.errors import error_responses
from app.modules.identity.api import CurrentAccount
from app.modules.sounds.schemas import SoundCardOut, SoundOut, SoundSort, SoundUpdate
from app.modules.sounds.service import SoundService

router = APIRouter(prefix="/v1/sounds", tags=["sons"])


def _service(session: SessionDep, settings: SettingsDep) -> SoundService:
    return SoundService.for_session(session, settings)


Service = Annotated[SoundService, Depends(_service)]


@router.get(
    "",
    operation_id="listSounds",
    summary="Les sons ouverts à la reprise (« Sons Diniz ») : populaires, récents, ou ceux des comptes que je suis",
    responses=error_responses(401),
)
async def sounds(
    me: CurrentAccount,
    service: Service,
    q: Annotated[
        str, Query(max_length=80, description="Cherche dans le nom du son et l'identifiant de son auteur")
    ] = "",
    sort: SoundSort = SoundSort.POPULAR,
    limit: Annotated[int, Query(ge=1, le=60)] = 40,
) -> list[SoundCardOut]:
    return await service.catalog(me, q, sort, limit)


@router.get(
    "/{sound_id}",
    operation_id="getSound",
    summary="La page d'un son : l'écouter, les œuvres qui le portent (l'originale d'abord)",
    responses=error_responses(401, 404),
)
async def sound(sound_id: uuid.UUID, me: CurrentAccount, service: Service) -> SoundOut:
    return await service.page(me, sound_id)


@router.patch(
    "/{sound_id}",
    operation_id="updateSound",
    summary="Ouvrir ou fermer mon son à la reprise (pour la suite seulement), le renommer",
    responses=error_responses(401, 404),
)
async def update(sound_id: uuid.UUID, data: SoundUpdate, me: CurrentAccount, service: Service) -> SoundOut:
    return await service.update(me, sound_id, data)
