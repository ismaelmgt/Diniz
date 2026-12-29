import uuid
from typing import Annotated

from fastapi import APIRouter, Depends, Query

from app.core.deps import SessionDep, SettingsDep
from app.core.errors import error_responses
from app.modules.identity.api import CurrentAccount
from app.modules.music.schemas import ListenOut, MusicSourceOut, TrackOut
from app.modules.music.service import MusicService

router = APIRouter(prefix="/v1/music", tags=["musique"])


def _service(session: SessionDep, settings: SettingsDep) -> MusicService:
    return MusicService.for_session(session, settings)


@router.get(
    "/tracks",
    operation_id="listLibraryTracks",
    summary="La bibliothèque libre (Openverse, Internet Archive) : domaine public, CC0 et CC BY, avec leur crédit",
    responses=error_responses(401, 404),
)
async def tracks(
    account: CurrentAccount,
    service: Annotated[MusicService, Depends(_service)],
    q: Annotated[str, Query(max_length=80, description="Cherche dans le titre et l'auteur")] = "",
    mood: Annotated[str, Query(max_length=40, description="Une ambiance de GET /v1/music/moods ; vide : toutes")] = "",
    limit: Annotated[int, Query(ge=1, le=60)] = 30,
    source: Annotated[
        str,
        Query(max_length=20, description="Vide : la bibliothèque libre ; sinon un catalogue (GET /v1/music/sources)"),
    ] = "",
) -> list[TrackOut]:
    return await service.tracks(q, mood, limit, source, account.id)


@router.get(
    "/sources",
    operation_id="listMusicSources",
    summary="Les catalogues sous licence proposés en plus de la bibliothèque libre (vide : aucun)",
    responses=error_responses(401),
)
async def sources(_: CurrentAccount, service: Annotated[MusicService, Depends(_service)]) -> list[MusicSourceOut]:
    return service.sources()


@router.get(
    "/tracks/{track_id}/listen",
    operation_id="getMusicTrackListen",
    summary="Le lien pour écouter un morceau trouvé (le morceau entier, le temps de choisir ; il expire)",
    responses=error_responses(401, 404, 503),
)
async def listen(
    track_id: uuid.UUID, account: CurrentAccount, service: Annotated[MusicService, Depends(_service)]
) -> ListenOut:
    return ListenOut(url=await service.listen(track_id, account.id))


@router.get(
    "/moods",
    operation_id="listLibraryMoods",
    summary="Les ambiances proposées dans la bibliothèque libre",
    responses=error_responses(401),
)
async def moods(_: CurrentAccount) -> list[str]:
    return MusicService.moods()
