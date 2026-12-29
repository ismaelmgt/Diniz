"""La recherche de talents se lit par lots : le nombre de requêtes ne grandit plus avec les profils, et le résultat
reste exactement celui du calcul profil par profil (ordre compris)."""

from typing import Any

import pytest
from httpx import AsyncClient
from sqlalchemy import event

from app.core.config import Settings
from app.core.db import Database
from app.modules.identity.schemas import AccountCreate, AccountOut
from app.modules.identity.service import IdentityService
from app.modules.projects import availability
from app.modules.projects.models import ProProfile
from app.modules.projects.schemas import TalentOut
from app.modules.projects.service import ProjectService, _availability, verified_structure
from app.shared.domains import ArtDomain
from tests.conftest import TEST_PASSWORD, SignUp, upload_image


@pytest.fixture
def sign_up(client: AsyncClient, database: Database) -> SignUp:
    """Des comptes de test créés directement (sans le frein des inscriptions par machine), profil Collab activé."""

    async def _pro(handle: str) -> dict[str, str]:
        async with database.sessions() as session:
            created = await IdentityService.for_session(session).create_account(
                AccountCreate(handle=handle, display_name=handle.title(), password=TEST_PASSWORD), verified=True
            )
        headers = {"Authorization": f"Bearer {created.access_token}"}
        assert (await client.put("/v1/pro/status", json={"enabled": True}, headers=headers)).status_code == 200
        return headers

    return _pro


async def _publish_with(client: AsyncClient, who: dict[str, str], credited: dict[str, str], handle: str) -> str:
    """Une œuvre qui crédite `handle`, crédit confirmé : une collaboration."""
    media = await upload_image(client, who)
    body = {"domain": "cinema", "title": "Plan", "media_id": media, "credits": [{"handle": handle, "role": "son"}]}
    work = await client.post("/v1/contents", json=body, headers=who)
    assert work.status_code == 201, work.text
    for credit in (await client.get("/v1/credits/pending", headers=credited)).json():
        await client.post(f"/v1/credits/{credit['id']}/confirm", headers=credited)
    return str(work.json()["id"])


async def _talents(
    client: AsyncClient, sign_up: SignUp, start: int, count: int, nora: dict[str, str], sami: dict[str, str]
) -> None:
    """Des talents : rôles, ville, une collaboration avec Sami, de l'aura de Nora ; un sur quatre sur acceptation."""
    for i in range(start, start + count):
        who = await sign_up(f"talent{i:02d}")
        profile = {
            "roles": ["Montage", "Son"] if i % 2 else ["Montage"],
            "city": "Paris" if i % 3 else "Lyon",
            "available": i % 2 == 0,
            "visibility": "accepted" if i % 4 == 3 else "everyone",
        }
        assert (await client.put("/v1/pro", json=profile, headers=who)).status_code == 200
        work = await _publish_with(client, who, sami, "sami")
        points = i % 4 + 1
        given = await client.post(
            f"/v1/contents/{work}/aura", json={"points": points, "watched_ratio": 1}, headers=nora
        )
        assert given.status_code == 200, given.text


async def _reference(service: ProjectService, me: AccountOut, query: str = "", **filters: Any) -> list[TalentOut]:
    """Le calcul d'avant, profil par profil : la référence que les lots doivent rendre à l'identique."""
    hidden = await service._follows.hidden_for(me.id) | await service._identity.absent_ids()
    mine = {p.handle for c in await service._collaborations(me.id) for p in c.partners}
    found = []
    for saved in await service._projects.profiles():
        if saved.account_id == me.id or saved.account_id in hidden:
            continue
        person = await service._identity.get_account(saved.account_id)
        haystack = " ".join([person.handle, person.display_name, verified_structure(saved), saved.roles]).lower()
        if query and query not in haystack:
            continue
        if filters.get("city") and filters["city"] not in saved.city.lower():
            continue
        if filters.get("available") and not availability.is_available_now(saved.available, saved.available_from):
            continue
        talent = await _one(service, me, saved, mine)
        if filters.get("common") and talent.common_count == 0:
            continue
        found.append(talent)
    found.sort(key=lambda t: (t.locked, -t.common_count, -t.palier, -t.collaborations_count))
    return found[:50]


async def _one(service: ProjectService, me: AccountOut, saved: ProProfile, mine: set[str]) -> TalentOut:
    person = await service._identity.get_account(saved.account_id)
    access = await service._projects.access(me.id, saved.account_id)
    locked = saved.visibility == "accepted" and (access is None or access.status != "accepted")
    collaborations = [] if locked else await service._collaborations(saved.account_id)
    partners = [p.handle for c in collaborations for p in c.partners if p.handle in mine]
    cover_url, cover_kind, art, palier = "", "", "", 0
    if not locked:
        works = await service._contents.by_creator(saved.account_id, 30)
        if works:
            auras = await service._aura.summaries([w.id for w in works])
            best = max(works, key=lambda w: auras[w.id].plus)
            cover_url, cover_kind = best.media.url, best.media.kind.value
            if best.domain:
                art = best.domain
                palier = await service._aura.palier_in(saved.account_id, ArtDomain(best.domain))
    return TalentOut(
        handle=person.handle,
        display_name=person.display_name,
        avatar_url=person.avatar_url,
        roles=[] if locked else [r for r in saved.roles.split("|") if r],
        city="" if locked else saved.city,
        availability="" if locked else _availability(saved),
        locked=locked,
        collaborations_count=len(collaborations),
        common_count=len(set(partners)),
        thumbnails=[c.thumbnail_url for c in collaborations[:3]],
        structure=verified_structure(saved),
        cover_url=cover_url,
        cover_kind=cover_kind,
        art=art,
        palier=palier,
        common_with=partners[0] if partners else "",
    )


async def test_talents_cost_the_same_number_of_queries_for_5_or_20_profiles_and_give_the_same_result(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings
) -> None:
    nora, sami = await sign_up("nora"), await sign_up("sami")
    await _publish_with(client, nora, sami, "sami")  # Sami est une partenaire de Nora : « en commun »
    queries: list[str] = []

    @event.listens_for(database.engine.sync_engine, "before_cursor_execute")
    def _count(_conn: Any, _cursor: Any, statement: str, *_: Any) -> None:
        queries.append(statement)

    async def measure(**params: Any) -> tuple[int, list[dict[str, Any]]]:
        queries.clear()
        response = await client.get("/v1/pro/search", params=params, headers=nora)
        assert response.status_code == 200, response.text
        return len(queries), list(response.json())

    await _talents(client, sign_up, 0, 5, nora, sami)
    few, five = await measure()
    await _talents(client, sign_up, 5, 15, nora, sami)
    many, twenty = await measure()
    assert len(five) == 6 and len(twenty) == 21  # Sami et les talents
    assert many == few, f"{few} requêtes pour 5 profils, {many} pour 20"
    _, paris = await measure(city="paris", available=True, common=True)

    # Le même résultat que le calcul profil par profil, ordre compris.
    async with database.sessions() as session:
        service = ProjectService.for_session(session, settings)
        me = await IdentityService.for_session(session).get_by_handle("nora")
        expected = [t.model_dump(mode="json") for t in await _reference(service, me)]
        expected_paris = [
            t.model_dump(mode="json") for t in await _reference(service, me, city="paris", available=True, common=True)
        ]
    assert twenty == expected
    assert paris == expected_paris and paris
    assert any(t["locked"] for t in twenty) and any(t["common_with"] == "sami" for t in twenty)
    assert len({t["palier"] for t in twenty if not t["locked"]}) > 1


async def test_suggestions_are_read_in_batches_too(client: AsyncClient, sign_up: SignUp, database: Database) -> None:
    nora, sami = await sign_up("nora"), await sign_up("sami")
    await _publish_with(client, nora, sami, "sami")
    created = await client.post(
        "/v1/projects",
        json={
            "title": "Nuit",
            "kind": "Court",
            "city": "Paris",
            "my_role": "Réalisation",
            "roles": [{"name": "Montage"}],
        },
        headers=nora,
    )
    assert created.status_code == 201
    queries: list[str] = []

    @event.listens_for(database.engine.sync_engine, "before_cursor_execute")
    def _count(_conn: Any, _cursor: Any, statement: str, *_: Any) -> None:
        queries.append(statement)

    async def measure() -> tuple[int, list[dict[str, Any]]]:
        queries.clear()
        response = await client.get("/v1/pro/suggestions", headers=nora)
        assert response.status_code == 200, response.text
        return len(queries), list(response.json())

    await _talents(client, sign_up, 0, 3, nora, sami)
    few, first = await measure()
    await _talents(client, sign_up, 3, 9, nora, sami)
    many, second = await measure()
    assert len(first[0]["talents"]) < len(second[0]["talents"])  # dix au plus, sans les profils verrouillés
    assert many == few
