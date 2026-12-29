"""Collab est payant : sans abonnement, on voit Collab et on lit une invitation ; l'invitation offerte fait entrer dans
un seul projet, sur invitation seulement ; la fin de l'abonnement laisse tout lisible, sans écriture ; Talents et la
face Collab ne montrent que les abonnés."""

import uuid
from datetime import UTC, datetime, timedelta
from pathlib import Path

import pytest
from httpx import ASGITransport, AsyncClient

from app.core.config import Settings
from app.core.db import Database
from app.main import create_app
from app.modules.identity.schemas import StaffRole
from app.modules.identity.service import IdentityService
from tests.conftest import TEST_PASSWORD
from tests.storekit import sign, transaction, xcode_chain

CHAIN = xcode_chain()


@pytest.fixture
def settings(tmp_path: Path) -> Settings:
    # Collab fermé sans abonnement (le code d'achat en sommeil) ; achats signés par Xcode acceptés.
    return Settings(
        _env_file=None,
        environment="test",
        accounts_verified_by_default=True,
        signup_requires_email=False,
        media_dir=str(tmp_path / "media"),
        store_accept_xcode=True,
        collab_free_for_all=False,  # le code d'achat, en sommeil : DINIZ est gratuit par défaut
    )


class Person:
    def __init__(self, handle: str, headers: dict[str, str], account_id: uuid.UUID) -> None:
        self.handle, self.headers, self.id = handle, headers, account_id


async def _person(client: AsyncClient, handle: str) -> Person:
    """Un compte, son profil Collab activé (permis sans abonnement : il reste invisible des autres)."""
    created = await client.post(
        "/v1/accounts", json={"handle": handle, "display_name": handle.title(), "password": TEST_PASSWORD}
    )
    assert created.status_code == 201, created.text
    headers = {"Authorization": f"Bearer {created.json()['access_token']}"}
    assert (await client.put("/v1/pro/status", json={"enabled": True}, headers=headers)).status_code == 200
    return Person(handle, headers, uuid.UUID(created.json()["account"]["id"]))


async def _subscribe(client: AsyncClient, who: Person, ends: datetime, tid: str) -> None:
    signed = sign(transaction(who.id, "app.diniz.collab.annuel", transaction_id=tid, expires=ends), CHAIN)
    answer = await client.post("/v1/store/apple/transactions", json={"jws": signed}, headers=who.headers)
    assert answer.status_code == 200, answer.text


async def _project(client: AsyncClient, owner: Person, title: str = "Nouveau son") -> dict[str, object]:
    created = await client.post(
        "/v1/projects",
        json={"title": title, "kind": "Rap", "city": "Paris", "my_role": "Paroles", "roles": [{"name": "Prod"}]},
        headers=owner.headers,
    )
    assert created.status_code == 201, created.text
    project: dict[str, object] = created.json()
    return project


async def _invite(client: AsyncClient, owner: Person, project: dict[str, object], who: Person) -> str:
    roles = project["roles"]
    assert isinstance(roles, list)
    role = next(r for r in roles if not r["member_handle"])
    sent = await client.post(
        f"/v1/projects/{project['id']}/roles/{role['id']}/invite", json={"handle": who.handle}, headers=owner.headers
    )
    assert sent.status_code == 200, sent.text
    invitations = (await client.get("/v1/projects/invitations", headers=who.headers)).json()
    return str(next(i["id"] for i in invitations if i["project_id"] == project["id"]))


def _locked(response: object) -> bool:
    status = getattr(response, "status_code", 0)
    body = response.json() if status == 403 else {}  # type: ignore[attr-defined]
    return status == 403 and body.get("code") == "collab_required" and bool(body.get("message"))


async def test_without_a_subscription_collab_is_closed(client: AsyncClient) -> None:
    lina, nora = await _person(client, "lina"), await _person(client, "nora")
    collab = (await client.get("/v1/me/collab", headers=nora.headers)).json()
    assert collab["active"] is False and collab["guest_pass_available"] is True

    launch = {"title": "Rien", "kind": "Rap", "city": "Paris", "my_role": "Paroles", "roles": [{"name": "Prod"}]}
    assert _locked(await client.post("/v1/projects", json=launch, headers=nora.headers))
    assert _locked(await client.get("/v1/projects", headers=nora.headers))
    assert _locked(await client.get("/v1/pro/search", headers=nora.headers))
    assert _locked(await client.get("/v1/pro/suggestions", headers=nora.headers))
    assert _locked(await client.get("/v1/pro/lina", headers=nora.headers))
    assert _locked(await client.post("/v1/pro/lina/access", headers=nora.headers))
    # Ce qui est à moi reste lisible : mes projets (aucun), ma face Collab, mes invitations.
    assert (await client.get("/v1/projects", params={"scope": "mine"}, headers=nora.headers)).json() == []
    assert (await client.get("/v1/pro", headers=nora.headers)).status_code == 200
    assert (await client.get("/v1/projects/invitations", headers=nora.headers)).json() == []

    # Un projet d'un abonné : invisible sans abonnement ni invitation ; candidater est refusé.
    await _subscribe(client, lina, datetime.now(UTC) + timedelta(days=30), "2000")
    project = await _project(client, lina)
    assert _locked(await client.get(f"/v1/projects/{project['id']}", headers=nora.headers))
    role = next(r for r in project["roles"] if not r["member_handle"])  # type: ignore[attr-defined]
    applied = await client.post(f"/v1/projects/{project['id']}/roles/{role['id']}/apply", json={}, headers=nora.headers)
    assert _locked(applied)


async def test_the_offered_invitation_is_one_project_by_invitation(client: AsyncClient) -> None:
    lina, nora = await _person(client, "lina"), await _person(client, "nora")
    await _subscribe(client, lina, datetime.now(UTC) + timedelta(days=30), "3000")
    first = await _project(client, lina, "La nuit tombe")
    second = await _project(client, lina, "Marée haute")

    invitation = await _invite(client, lina, first, nora)
    # L'invitation se lit sans abonnement, le projet aussi.
    assert (await client.get(f"/v1/projects/{first['id']}", headers=nora.headers)).status_code == 200
    accepted = await client.post(f"/v1/projects/applications/{invitation}/accept", headers=nora.headers)
    assert accepted.status_code == 200, accepted.text
    collab = (await client.get("/v1/me/collab", headers=nora.headers)).json()
    assert collab["guest_project_id"] == first["id"] and collab["guest_pass_available"] is False

    # Dans ce projet, il a tout : la conversation, l'accord.
    posted = await client.post(f"/v1/projects/{first['id']}/messages", json={"text": "Salut"}, headers=nora.headers)
    assert posted.status_code == 201, posted.text
    shown = (await client.get(f"/v1/projects/{first['id']}", headers=nora.headers)).json()
    assert shown["read_only"] is False
    # Ailleurs, rien sans abonnement.
    assert _locked(await client.get("/v1/pro/search", headers=nora.headers))

    # Il quitte le projet : la place ne revient pas. Une seconde invitation ne s'accepte qu'avec l'abonnement.
    assert (await client.post(f"/v1/projects/{first['id']}/leave", headers=nora.headers)).status_code == 204
    assert (await client.get("/v1/me/collab", headers=nora.headers)).json()["guest_pass_available"] is False
    again = await _invite(client, lina, second, nora)
    refused = await client.post(f"/v1/projects/applications/{again}/accept", headers=nora.headers)
    assert _locked(refused) and "déjà servi" in refused.json()["message"]
    # Décliner reste possible.
    assert (await client.post(f"/v1/projects/applications/{again}/decline", headers=nora.headers)).status_code == 200

    # Abonnée, elle entre partout.
    await _subscribe(client, nora, datetime.now(UTC) + timedelta(days=30), "3001")
    third = await _project(client, lina, "Retour à Tanger")
    welcome = await _invite(client, lina, third, nora)
    assert (await client.post(f"/v1/projects/applications/{welcome}/accept", headers=nora.headers)).status_code == 200


async def test_after_the_subscription_projects_are_read_only(client: AsyncClient) -> None:
    lina, sami = await _person(client, "lina"), await _person(client, "sami")
    await client.put("/v1/pro", json={"roles": ["Paroles"], "city": "Paris"}, headers=lina.headers)
    await _subscribe(client, lina, datetime.now(UTC) + timedelta(days=30), "4000")
    await _subscribe(client, sami, datetime.now(UTC) + timedelta(days=30), "4001")
    project = await _project(client, lina)
    invitation = await _invite(client, lina, project, sami)
    assert (
        await client.post(f"/v1/projects/applications/{invitation}/accept", headers=sami.headers)
    ).status_code == 200
    pid = project["id"]
    assert (
        await client.post(f"/v1/projects/{pid}/messages", json={"text": "On y va"}, headers=lina.headers)
    ).is_success
    accord = {
        "shares": [
            {"rubric": "music", "handle": "lina", "percent": 60},
            {"rubric": "music", "handle": "sami", "percent": 40},
        ]
    }
    assert (await client.put(f"/v1/projects/{pid}/accord", json=accord, headers=lina.headers)).status_code == 200
    # Abonnée, elle est dans Talents et sa face Collab se voit.
    assert [t["handle"] for t in (await client.get("/v1/pro/search", headers=sami.headers)).json()] == ["lina"]
    assert (await client.get("/v1/pro/lina", headers=sami.headers)).status_code == 200

    # Son abonnement se termine (Apple renvoie la transaction, échue).
    await _subscribe(client, lina, datetime.now(UTC) - timedelta(minutes=1), "4000")
    assert (await client.get("/v1/me/collab", headers=lina.headers)).json()["active"] is False

    # Rien n'est effacé : le projet, la conversation, l'atelier et l'accord se lisent.
    shown = await client.get(f"/v1/projects/{pid}", headers=lina.headers)
    assert shown.status_code == 200 and shown.json()["read_only"] is True
    assert [
        p["id"] for p in (await client.get("/v1/projects", params={"scope": "mine"}, headers=lina.headers)).json()
    ] == [pid]
    assert len((await client.get(f"/v1/projects/{pid}/messages", headers=lina.headers)).json()) >= 1
    assert (await client.get(f"/v1/projects/{pid}/versions", headers=lina.headers)).status_code == 200
    read = await client.get(f"/v1/projects/{pid}/accord", headers=lina.headers)
    assert read.status_code == 200 and read.json()["revision"] == 1
    sheet = await client.get(f"/v1/projects/{pid}/accord/sheet", headers=lina.headers)
    assert sheet.status_code == 200 and sheet.content.startswith(b"%PDF")
    # Aucune écriture : message, accord, signature, modification du projet.
    assert _locked(await client.post(f"/v1/projects/{pid}/messages", json={"text": "?"}, headers=lina.headers))
    assert _locked(await client.put(f"/v1/projects/{pid}/accord", json=accord, headers=lina.headers))
    signed = {"revision": read.json()["revision"], "digest": read.json()["digest"]}
    assert _locked(await client.post(f"/v1/projects/{pid}/accord/sign", json=signed, headers=lina.headers))
    edit = {"title": "Autre", "kind": "Rap", "city": "Paris"}
    assert _locked(await client.put(f"/v1/projects/{pid}", json=edit, headers=lina.headers))
    # Sami, abonné, écrit toujours.
    assert (await client.post(f"/v1/projects/{pid}/accord/sign", json=signed, headers=sami.headers)).status_code == 200

    # Elle sort de Talents, et sa face Collab ne se voit plus.
    assert (await client.get("/v1/pro/search", headers=sami.headers)).json() == []
    assert (await client.get("/v1/pro/lina", headers=sami.headers)).status_code == 404

    # Réabonnée : tout revient, intact.
    await _subscribe(client, lina, datetime.now(UTC) + timedelta(days=365), "4002")
    assert (await client.get(f"/v1/projects/{pid}", headers=lina.headers)).json()["read_only"] is False
    assert [t["handle"] for t in (await client.get("/v1/pro/search", headers=sami.headers)).json()] == ["lina"]


async def test_the_moderation_team_has_collab_without_paying(client: AsyncClient, database: Database) -> None:
    """L'équipe de modération a Collab sans abonnement (elle doit tout voir) ; les autres restent à la porte."""
    moderator = await _person(client, "sara_equipe")
    other = await _person(client, "visiteur")
    async for session in database.session():
        await IdentityService.for_session(session).set_staff_role("sara_equipe", StaffRole.MODERATOR)
    mine = (await client.get("/v1/me/collab", headers=moderator.headers)).json()
    assert mine["active"] is True and mine["until"] == ""
    assert (await client.get("/v1/me/collab", headers=other.headers)).json()["active"] is False
    project = await _project(client, moderator, "Atelier de l'équipe")
    assert project["title"] == "Atelier de l'équipe"


async def test_the_apps_know_what_is_on_sale(client: AsyncClient, database: Database, settings: Settings) -> None:
    """Collab payant : l'abonnement se vend ; Collab ouvert à tous : rien à vendre, l'app cache les achats."""
    nora = await _person(client, "nora")
    status = (await client.get("/v1/me/collab", headers=nora.headers)).json()
    assert status["store_open"] is True and status["licences_open"] is False
    free = create_app(settings.model_copy(update={"collab_free_for_all": True, "licences_open": True}), database)
    async with AsyncClient(transport=ASGITransport(app=free), base_url="http://test") as other:
        opened = (await other.get("/v1/me/collab", headers=nora.headers)).json()
    assert opened["active"] is True and opened["store_open"] is False and opened["licences_open"] is True
