"""Un compte absent (suppression demandée, effacé ou suspendu) n'apparaît plus pour les autres ; au bout des 30 jours,
il quitte la base, et ce qu'il laisse aux autres passe au compte technique « Compte supprimé »."""

import json
import uuid
from datetime import UTC, datetime, timedelta
from typing import Any

import pytest
from httpx import AsyncClient
from sqlalchemy import event, func, select, text
from sqlalchemy.pool import StaticPool

from app.core.db import Database
from app.core.references import ACCOUNT_REFERENCES, MERGED_BEFORE, HandOverConflictError, Rule, hand_over, unique_groups
from app.modules.aura.models import AuraGift
from app.modules.battles import service as battle_service
from app.modules.battles.models import BattleParticipant
from app.modules.calls.models import Call, CallEntry
from app.modules.content.models import Content
from app.modules.identity import service as identity_service
from app.modules.identity.models import Account
from app.modules.identity.service import ERASED_ID, IdentityService
from tests.conftest import SignUp, upload_image

REAL = datetime.now(UTC)
States = ["deleting", "suspended", "erased"]


@pytest.fixture
def database() -> Database:
    """Une base qui vérifie les clés étrangères, comme PostgreSQL en production : supprimer la ligne d'un compte
    encore désigné y échouerait."""
    db = Database("sqlite+aiosqlite:///:memory:", connect_args={"check_same_thread": False}, poolclass=StaticPool)

    @event.listens_for(db.engine.sync_engine, "connect")
    def _foreign_keys(connection: Any, _: Any) -> None:
        cursor = connection.cursor()
        cursor.execute("PRAGMA foreign_keys=ON")
        cursor.close()

    return db


@pytest.fixture
def sign_up(client: AsyncClient, sign_up: SignUp) -> SignUp:
    """Chaque compte de test a son profil Collab activé (projets, talents)."""

    async def _pro(handle: str) -> dict[str, str]:
        headers = await sign_up(handle)
        assert (await client.put("/v1/pro/status", json={"enabled": True}, headers=headers)).status_code == 200
        return headers

    return _pro


async def _id(client: AsyncClient, who: dict[str, str]) -> uuid.UUID:
    return uuid.UUID((await client.get("/v1/accounts/me", headers=who)).json()["id"])


async def _publish(client: AsyncClient, who: dict[str, str], title: str, **extra: Any) -> str:
    media = await upload_image(client, who)
    body = {"domain": "cinema", "title": title, "media_id": media, **extra}
    response = await client.post("/v1/contents", json=body, headers=who)
    assert response.status_code == 201, response.text
    return str(response.json()["id"])


async def _give(client: AsyncClient, who: dict[str, str], content_id: str, points: int) -> None:
    response = await client.post(
        f"/v1/contents/{content_id}/aura", json={"points": points, "watched_ratio": 1}, headers=who
    )
    assert response.status_code == 200, response.text


async def _forfeit_duel(
    client: AsyncClient, monkeypatch: pytest.MonkeyPatch, winner: dict[str, str], loser: dict[str, str], handle: str
) -> str:
    """Un duel accepté il y a 30 h où seul `winner` a créé : clos, il le gagne par forfait."""
    monkeypatch.setattr(battle_service, "now", lambda: REAL - timedelta(hours=30))
    duel = (await client.post("/v1/battles/duel", json={"domain": "cinema", "opponent": handle}, headers=winner)).json()
    await client.post(f"/v1/battles/{duel['id']}/respond", json={"accept": True}, headers=loser)
    monkeypatch.setattr(battle_service, "now", lambda: REAL - timedelta(hours=29))
    media = await upload_image(client, winner)
    entry = await client.post(
        f"/v1/battles/{duel['id']}/entry", json={"title": "Aube", "media_id": media}, headers=winner
    )
    assert entry.status_code == 200, entry.text
    monkeypatch.setattr(battle_service, "now", lambda: REAL)
    closed = (await client.get(f"/v1/battles/{duel['id']}")).json()  # la lecture clôt le duel (calcul paresseux)
    assert closed["phase"] == "closed"
    return str(duel["id"])


async def _purge_later(client: AsyncClient, monkeypatch: pytest.MonkeyPatch, trigger: dict[str, str]) -> None:
    """31 jours plus tard, une demande de suppression (refusée : mauvais identifiant) lance la purge."""
    later = datetime.now(UTC) + timedelta(days=31)
    monkeypatch.setattr(identity_service, "now", lambda: later)
    await client.post("/v1/me/deletion", json={"handle": "pas-moi"}, headers=trigger)


async def _make_absent(
    client: AsyncClient,
    database: Database,
    monkeypatch: pytest.MonkeyPatch,
    state: str,
    who: dict[str, str],
    handle: str,
    trigger: dict[str, str],
) -> None:
    account_id = await _id(client, who)
    if state == "suspended":
        async with database.sessions() as session:
            await IdentityService.for_session(session).suspend(account_id, datetime.now(UTC) + timedelta(days=7))
        return
    assert (await client.post("/v1/me/deletion", json={"handle": handle}, headers=who)).status_code == 200
    if state == "erased":
        await _purge_later(client, monkeypatch, trigger)


async def _rows(database: Database, query: Any) -> list[Any]:
    async with database.sessions() as session:
        return list((await session.execute(query)).all())


@pytest.mark.parametrize("state", States)
async def test_an_absent_account_appears_nowhere(
    client: AsyncClient, sign_up: SignUp, database: Database, monkeypatch: pytest.MonkeyPatch, state: str
) -> None:
    lina, nora, sami, omar = await sign_up("lina"), await sign_up("nora"), await sign_up("sami"), await sign_up("omar")
    lina_id = await _id(client, lina)

    # Lina laisse des traces partout chez les autres.
    await client.put("/v1/me/privacy", json={"is_private": True}, headers=sami)
    await client.put("/v1/creators/sami/following", headers=lina)  # une demande d'abonnement, notifiée à Sami
    await client.put("/v1/creators/nora/following", headers=lina)
    await client.put("/v1/creators/lina/following", headers=nora)
    await client.put("/v1/creators/lina/mute", headers=sami)
    await client.put("/v1/creators/lina/block", headers=omar)
    work = await _publish(client, nora, "Rivage", credits=[{"handle": "lina", "role": "au son"}])
    mine = await _publish(client, lina, "Falaise")
    await _give(client, lina, work, 3)
    await _give(client, sami, work, 2)
    await _give(client, nora, mine, 1)
    chat = (await client.post("/v1/messages/conversations", json={"handles": ["nora"]}, headers=lina)).json()
    await client.post(f"/v1/messages/conversations/{chat['id']}/messages", json={"text": "Bonjour"}, headers=lina)
    duel = await _forfeit_duel(client, monkeypatch, nora, lina, "lina")
    nora_aura_before = (await client.get(f"/v1/accounts/{await _id(client, nora)}/aura")).json()
    work_aura_before = (await client.get(f"/v1/contents/{work}/aura")).json()

    await _make_absent(client, database, monkeypatch, state, lina, "lina", omar)

    responses: dict[str, Any] = {}

    async def read(label: str, path: str, who: dict[str, str] | None = None, **params: Any) -> Any:
        response = await client.get(path, headers=who or {}, params=params)
        responses[label] = response.json() if response.status_code == 200 else response.status_code
        return responses[label]

    assert (await client.get(f"/v1/accounts/{lina_id}", headers=nora)).status_code == 404
    assert (await client.get("/v1/creators/lina", headers=nora)).status_code == 404
    assert await read("recherche", "/v1/creators/search", nora, q="lin") == []
    await read("demandes", "/v1/me/follow-requests", sami)
    await read("masqués", "/v1/me/muted", sami)
    await read("bloqués", "/v1/me/blocked", omar)
    await read("abonnés", "/v1/me/followers", nora)
    await read("abonnements", "/v1/me/following", nora)
    await read("activité de Sami", "/v1/me/notifications", sami)
    await read("activité de Nora", "/v1/me/notifications", nora)
    await read("œuvre", f"/v1/contents/{work}", nora)
    donors = await read("donateurs", f"/v1/contents/{work}/donors", nora)
    stats = await read("statistiques", "/v1/me/stats/donors", nora)
    export = (await client.get("/v1/me/stats/export.csv", headers=nora)).text
    inbox = await read("messagerie", "/v1/messages/conversations", nora)
    await read("duel", f"/v1/battles/{duel}", nora)
    season = await read("saison", "/v1/battles/season", nora, domain="cinema")
    await read("talents", "/v1/pro/search", nora)
    await read("mentions", "/v1/mentions", nora)

    for label, body in responses.items():
        assert "lina" not in json.dumps(body, ensure_ascii=False).lower(), label
    assert "lina" not in export.lower()

    # Là où la trace reste pour les autres : « Compte supprimé », sans identifiant ni photo.
    erased = [d for d in donors["gave"] if d["display_name"] == "Compte supprimé"]
    assert [(d["handle"], d["avatar_url"], d["points"]) for d in erased] == [("", "", 3)]
    assert any(d["giver"]["display_name"] == "Compte supprimé" and d["giver"]["handle"] == "" for d in stats)
    # La conversation garde sa trace tant que ses messages sont là (effacé, ses messages partent avec lui).
    direct = [c for c in inbox if c["id"] == chat["id"]]
    assert [(c["title"], c["subtitle"]) for c in direct] == ([] if state == "erased" else [("Compte supprimé", "")])
    # Le classement de la battle et l'aura des autres restent justes.
    assert season["ranking"][0]["person"]["handle"] == "nora" and season["ranking"][0]["wins"] == 1
    assert (await client.get(f"/v1/contents/{work}/aura")).json() == work_aura_before
    nora_aura_after = (await client.get(f"/v1/accounts/{await _id(client, nora)}/aura")).json()
    assert nora_aura_after == nora_aura_before


async def test_after_purge_the_row_leaves_the_base_and_the_traces_go_to_the_technical_account(
    client: AsyncClient, sign_up: SignUp, database: Database, monkeypatch: pytest.MonkeyPatch
) -> None:
    lina, sami, nora = await sign_up("lina"), await sign_up("sami"), await sign_up("nora")
    lina_id, sami_id = await _id(client, lina), await _id(client, sami)
    work = await _publish(client, nora, "Rivage")
    await _give(client, lina, work, 3)
    await _give(client, sami, work, -2)
    # Deux comptes effacés dans la même battle : ils se retrouvent tous deux sur le compte technique, sans heurt.
    duel = await _forfeit_duel(client, monkeypatch, lina, sami, "sami")
    before = (await client.get(f"/v1/contents/{work}/aura")).json()

    for who, handle in ((lina, "lina"), (sami, "sami")):
        assert (await client.post("/v1/me/deletion", json={"handle": handle}, headers=who)).status_code == 200
    await _purge_later(client, monkeypatch, nora)

    ids = {row[0] for row in await _rows(database, select(Account.id))}
    assert lina_id not in ids and sami_id not in ids and ERASED_ID in ids
    handles = {row[0] for row in await _rows(database, select(Account.handle))}
    assert not [h for h in handles if h.startswith("supprime-")]
    givers = sorted(
        row[0] for row in await _rows(database, select(AuraGift.points).where(AuraGift.giver_id == ERASED_ID))
    )
    assert givers == [-2.0, 3.0]
    players = await _rows(
        database, select(BattleParticipant.account_id).where(BattleParticipant.battle_id == uuid.UUID(duel))
    )
    assert [row[0] for row in players] == [ERASED_ID, ERASED_ID]

    # L'aura de l'œuvre de Nora ne bouge pas ; les donateurs effacés, eux, ne sont plus nommés.
    assert (await client.get(f"/v1/contents/{work}/aura")).json() == before
    donors = (await client.get(f"/v1/contents/{work}/donors", headers=nora)).json()
    assert [(d["handle"], d["display_name"], d["points"]) for d in donors["gave"]] == [("", "Compte supprimé", 3)]
    assert [(d["handle"], d["points"]) for d in donors["took"]] == [("", -2)]
    # Le duel reste lisible, ses deux places « Compte supprimé ».
    closed = (await client.get(f"/v1/battles/{duel}", headers=nora)).json()
    assert closed["challenger"]["handle"] == "" and closed["challenger"]["display_name"] == "Compte supprimé"
    # Le compte technique ne se connecte pas, n'a pas de profil, ne se cherche pas.
    assert (await client.get(f"/v1/accounts/{ERASED_ID}")).status_code == 404
    assert (await client.get("/v1/creators/compte-supprime")).status_code == 404
    # L'identifiant redevient libre.
    assert (await client.get("/v1/accounts/handles/lina")).json()["available"] is True


async def test_former_erased_accounts_are_taken_over(
    client: AsyncClient, sign_up: SignUp, database: Database, monkeypatch: pytest.MonkeyPatch
) -> None:
    """Un compte effacé d'avant cette règle (ligne « supprime-… » gardée) quitte la base à la purge suivante."""
    lina, nora = await sign_up("lina"), await sign_up("nora")
    lina_id = await _id(client, lina)
    work = await _publish(client, nora, "Rivage")
    await _give(client, lina, work, 2)
    async with database.sessions() as session:
        await IdentityService.for_session(session).erase(lina_id)  # l'ancien effacement : la ligne reste
    assert lina_id in {row[0] for row in await _rows(database, select(Account.id))}

    await client.post("/v1/me/deletion", json={"handle": "pas-moi"}, headers=nora)

    assert lina_id not in {row[0] for row in await _rows(database, select(Account.id))}
    gifts = await _rows(database, select(AuraGift.giver_id).where(AuraGift.content_id == uuid.UUID(work)))
    assert [row[0] for row in gifts] == [ERASED_ID]


async def test_a_duel_in_progress_holds_the_row_until_it_ends(
    client: AsyncClient, sign_up: SignUp, database: Database, monkeypatch: pytest.MonkeyPatch
) -> None:
    """Le compte technique ne prend jamais place dans un duel encore ouvert (niveaux, enjeux) : la ligne attend."""
    lina, nora = await sign_up("lina"), await sign_up("nora")
    lina_id = await _id(client, lina)
    monkeypatch.setattr(battle_service, "now", lambda: REAL)
    duel = (await client.post("/v1/battles/duel", json={"domain": "cinema", "opponent": "lina"}, headers=nora)).json()
    await client.post(f"/v1/battles/{duel['id']}/respond", json={"accept": True}, headers=lina)
    assert (await client.post("/v1/me/deletion", json={"handle": "lina"}, headers=lina)).status_code == 200
    await _purge_later(client, monkeypatch, nora)

    erased = await _rows(database, select(Account.handle).where(Account.id == lina_id))
    assert erased and erased[0][0].startswith("supprime-")  # effacée, anonyme, mais encore là

    monkeypatch.setattr(battle_service, "now", lambda: REAL + timedelta(days=3))  # le duel s'est fini
    await client.post("/v1/me/deletion", json={"handle": "pas-moi"}, headers=nora)
    assert not await _rows(database, select(Account.id).where(Account.id == lina_id))
    season = (await client.get("/v1/battles/season", params={"domain": "cinema"}, headers=nora)).json()
    assert "lina" not in json.dumps(season).lower()


async def test_an_open_report_holds_the_row_until_the_team_reviews_it(
    client: AsyncClient, sign_up: SignUp, database: Database, monkeypatch: pytest.MonkeyPatch
) -> None:
    lina, nora = await sign_up("lina"), await sign_up("nora")
    lina_id = await _id(client, lina)
    work = await _publish(client, nora, "Rivage")
    report = await client.post("/v1/reports", json={"kind": "work", "target": work, "reason": "rights"}, headers=lina)
    assert report.status_code == 201
    assert (await client.post("/v1/me/deletion", json={"handle": "lina"}, headers=lina)).status_code == 200
    await _purge_later(client, monkeypatch, nora)
    assert await _rows(database, select(Account.id).where(Account.id == lina_id))  # retenue par la file

    async with database.sessions() as session:
        await session.execute(text("UPDATE reports SET status = 'reviewed'"))
        await session.commit()
    await client.post("/v1/me/deletion", json={"handle": "pas-moi"}, headers=nora)
    assert not await _rows(database, select(Account.id).where(Account.id == lina_id))


async def test_two_erased_signers_of_one_accord_keep_it_exactly_as_complete_as_it_was(
    client: AsyncClient, sign_up: SignUp, database: Database, monkeypatch: pytest.MonkeyPatch
) -> None:
    """Une signature est unique par projet et par compte : le compte technique signe si chacun avait signé."""
    lina, nora, sami = await sign_up("lina"), await sign_up("nora"), await sign_up("sami")
    created = await client.post(
        "/v1/projects",
        json={
            "title": "Nouveau son",
            "kind": "Rap",
            "city": "Paris",
            "my_role": "Paroles",
            "roles": [{"name": "Prod"}, {"name": "Voix"}],
        },
        headers=lina,
    )
    project = created.json()
    for role, (who, handle) in zip(project["roles"][1:], ((nora, "nora"), (sami, "sami")), strict=True):
        await client.post(
            f"/v1/projects/{project['id']}/roles/{role['id']}/invite", json={"handle": handle}, headers=lina
        )
        invitation = (await client.get("/v1/projects/invitations", headers=who)).json()[0]
        await client.post(f"/v1/projects/applications/{invitation['id']}/accept", headers=who)
    accord = f"/v1/projects/{project['id']}/accord"
    shares = [{"rubric": "music", "handle": h, "percent": p} for h, p in (("lina", 34), ("nora", 33), ("sami", 33))]
    first = (await client.put(accord, json={"shares": shares}, headers=lina)).json()
    for who in (lina, nora):  # Sami ne signe pas
        await client.post(f"{accord}/sign", json={"revision": 1, "digest": first["digest"]}, headers=who)
    assert (await client.get(accord, headers=lina)).json()["complete"] is False

    for who, handle in ((nora, "nora"), (sami, "sami")):
        await client.post("/v1/me/deletion", json={"handle": handle}, headers=who)
    await _purge_later(client, monkeypatch, lina)

    after = (await client.get(accord, headers=lina)).json()
    assert after["complete"] is False  # Sami n'avait pas signé : le compte technique non plus
    signers = [(s["person"]["handle"], s["person"]["display_name"], bool(s["signed_at"])) for s in after["signers"]]
    assert signers == [("lina", "Lina", True), ("", "Compte supprimé", False)]
    assert sum(s["percent"] for r in after["rubrics"] for s in r["shares"]) == 100


async def test_a_collision_is_refused_rather_than_breaking_integrity(
    client: AsyncClient, sign_up: SignUp, database: Database
) -> None:
    """Si deux participations d'un même appel devaient se rencontrer sur le compte technique, rien ne change."""
    lina, nora = await sign_up("lina"), await sign_up("nora")
    lina_id, nora_id = await _id(client, lina), await _id(client, nora)
    work = uuid.UUID(await _publish(client, lina, "Rivage"))
    async with database.sessions() as session:
        heir = await IdentityService.for_session(session).erased_account_id()
        call = Call(domain="cinema", theme="La nuit", created_by=nora_id, ends_at=datetime.now(UTC) + timedelta(days=3))
        session.add(call)
        await session.flush()
        session.add_all(
            [
                CallEntry(call_id=call.id, creator_id=heir, content_id=work),
                CallEntry(call_id=call.id, creator_id=lina_id, content_id=work),
            ]
        )
        await session.commit()
        with pytest.raises(HandOverConflictError):
            await hand_over(session, lina_id, heir)
        count = await session.scalar(select(func.count()).select_from(Content).where(Content.creator_id == lina_id))
        assert count == 1  # rien n'a bougé


def test_every_unique_kept_column_has_its_merge() -> None:
    """Une colonne KEEP prise dans une contrainte d'unicité dit comment deux comptes effacés n'y entrent pas en
    collision sur le compte technique."""
    from app.core.db import Base

    for name, (rule, _) in ACCOUNT_REFERENCES.items():
        table_name, column_name = name.split(".")
        table = Base.metadata.tables[table_name]
        if rule is Rule.KEEP and unique_groups(table, table.c[column_name]):
            assert name in MERGED_BEFORE, f"{name} : règle de fusion à écrire dans MERGED_BEFORE"
