"""Groupes animés : le créateur décide qui écrit, les membres lisent, demandent la parole et donnent leur aura."""

import uuid
from datetime import timedelta
from typing import Any

import pytest
from httpx import AsyncClient

from app.core.attempts import Limit
from app.core.config import Settings
from app.core.db import Database
from app.core.errors import NotFoundError
from app.modules.identity.service import IdentityService
from app.modules.media.service import MediaService
from app.modules.messages import service as message_service
from app.modules.messages.service import MessageService
from tests.conftest import TEST_PASSWORD, SignUp, upload_image
from tests.test_screening import _detector

BASE = "/v1/messages/conversations"


async def _follow(client: AsyncClient, who: dict[str, str], handle: str) -> None:
    assert (await client.put(f"/v1/creators/{handle}/following", headers=who)).status_code == 200


async def _create(client: AsyncClient, who: dict[str, str], *handles: str, mode: str, title: str) -> dict[str, Any]:
    response = await client.post(BASE, json={"handles": list(handles), "title": title, "write_mode": mode}, headers=who)
    assert response.status_code == 200, response.text
    return dict(response.json())


async def _send(client: AsyncClient, who: dict[str, str], chat: str, text: str) -> Any:
    return await client.post(f"{BASE}/{chat}/messages", json={"text": text}, headers=who)


async def _get(client: AsyncClient, who: dict[str, str], chat: str) -> dict[str, Any]:
    response = await client.get(f"{BASE}/{chat}", headers=who)
    assert response.status_code == 200, response.text
    return dict(response.json())


async def _invite_and_join(client: AsyncClient, owner: dict[str, str], chat: str, *joiners: dict[str, str]) -> str:
    code = (await client.put(f"{BASE}/{chat}/invite", headers=owner)).json()["invite_link"]
    assert code
    for joiner in joiners:
        assert (await client.post(f"/v1/messages/invites/{code}/join", headers=joiner)).status_code == 200
    return str(code)


async def test_an_animated_group_starts_alone_and_members_join_by_its_link(
    client: AsyncClient, sign_up: SignUp
) -> None:
    sami, ines, rayan = await sign_up("sami"), await sign_up("ines"), await sign_up("rayan")
    # Un groupe animé demande un nom, et peut commencer sans personne.
    missing = await client.post(BASE, json={"handles": [], "write_mode": "creator"}, headers=sami)
    assert missing.status_code == 403
    group = await _create(client, sami, mode="creator", title="Les nuits de Sami")
    assert (group["kind"], group["is_owner"], group["write_mode"], group["member_count"]) == (
        "group",
        True,
        "creator",
        1,
    )
    # Il paraît tout de suite dans la boîte de son créateur.
    inbox = (await client.get(BASE, headers=sami)).json()
    assert [c["id"] for c in inbox] == [group["id"]]

    code = await _invite_and_join(client, sami, group["id"], ines)
    seen = (await client.get(f"/v1/messages/invites/{code}", headers=rayan)).json()
    assert (seen["title"], seen["member_count"], seen["owner"]["handle"], seen["conversation_id"]) == (
        "Les nuits de Sami",
        2,
        "sami",
        "",
    )
    chat = await _get(client, ines, group["id"])
    assert (chat["is_owner"], chat["can_write"], chat["invite_link"]) == (False, False, "")
    assert chat["cannot_write"] == "Tu lis ce groupe : seul son créateur y écrit."
    assert {m["person"]["handle"]: m["role"] for m in chat["members"]} == {"sami": "owner", "ines": "reader"}
    assert chat["subtitle"] == "Sami écrit · 2 membres"

    # Seul le créateur écrit ; les membres lisent.
    assert (await _send(client, sami, group["id"], "Le son sort ce soir, 22 h.")).status_code == 201
    assert (await _send(client, ines, group["id"], "Trop bien")).status_code == 403
    # Seul le créateur le règle.
    renamed = await client.put(f"{BASE}/{group['id']}/title", json={"title": "Autre"}, headers=ines)
    assert renamed.status_code != 200

    # Un nouveau lien : l'ancien ne marche plus.
    await client.put(f"{BASE}/{group['id']}/invite", headers=sami)
    assert (await client.post(f"/v1/messages/invites/{code}/join", headers=rayan)).status_code == 404


async def test_members_ask_to_write_and_the_creator_gives_the_word(client: AsyncClient, sign_up: SignUp) -> None:
    sami, ines, nora = await sign_up("sami"), await sign_up("ines"), await sign_up("nora")
    group = await _create(client, sami, mode="chosen", title="Atelier")
    await _invite_and_join(client, sami, group["id"], ines, nora)

    # En « créateur seul », personne ne demande ; en « ceux que je choisis », on demande en une phrase.
    asked = await client.post(
        f"{BASE}/{group['id']}/write-requests", json={"sentence": "Je fais tes instrus depuis 2019."}, headers=ines
    )
    assert asked.status_code == 200, asked.text
    assert asked.json()["my_write_request"] == "pending"
    again = await client.post(f"{BASE}/{group['id']}/write-requests", json={"sentence": "Encore"}, headers=ines)
    assert again.status_code != 200
    await client.post(f"{BASE}/{group['id']}/write-requests", json={"sentence": "Moi aussi"}, headers=nora)

    owner_view = await _get(client, sami, group["id"])
    assert owner_view["write_requests"] == 2
    requests = (await client.get(f"{BASE}/{group['id']}/write-requests", headers=sami)).json()
    assert [(r["person"]["handle"], r["sentence"]) for r in requests] == [
        ("ines", "Je fais tes instrus depuis 2019."),
        ("nora", "Moi aussi"),
    ]
    # Un membre ne voit pas les demandes.
    assert (await client.get(f"{BASE}/{group['id']}/write-requests", headers=ines)).status_code != 200

    left = (await client.post(f"{BASE}/{group['id']}/write-requests/ines/accept", headers=sami)).json()
    assert [r["person"]["handle"] for r in left] == ["nora"]
    await client.post(f"{BASE}/{group['id']}/write-requests/nora/refuse", headers=sami)

    ines_view = await _get(client, ines, group["id"])
    assert (ines_view["can_write"], ines_view["my_write_request"]) == (True, "")
    assert (await _send(client, ines, group["id"], "J'ai fait la pochette.")).status_code == 201
    nora_view = await _get(client, nora, group["id"])
    assert (nora_view["can_write"], nora_view["my_write_request"]) == (False, "refused")
    # Refusée, elle ne revient pas avant une semaine.
    assert (
        await client.post(f"{BASE}/{group['id']}/write-requests", json={"sentence": "S'il te plaît"}, headers=nora)
    ).status_code != 200

    thread = (await client.get(f"{BASE}/{group['id']}/messages", headers=nora)).json()
    assert "@sami a donné la parole à @ines" in [m["text"] for m in thread]
    # Pas de « Vu » dans un groupe animé.
    assert (await _get(client, sami, group["id"]))["reads"] == []

    # Le créateur retire la parole, sans bruit.
    await client.put(f"{BASE}/{group['id']}/writers/ines", json={"can_write": False}, headers=sami)
    assert (await _get(client, ines, group["id"]))["can_write"] is False


async def test_aura_on_a_group_message_stays_in_the_group(client: AsyncClient, sign_up: SignUp) -> None:
    sami, ines, nora = await sign_up("sami"), await sign_up("ines"), await sign_up("nora")
    group = await _create(client, sami, mode="creator", title="Les nuits")
    await _invite_and_join(client, sami, group["id"], ines, nora)
    message = (await _send(client, sami, group["id"], "Nouveau son")).json()

    given = await client.put(f"/v1/messages/{message['id']}/aura", json={"points": 4}, headers=ines)
    assert given.status_code == 200, given.text
    assert given.json()["aura"] == {"total": 4, "mine": 4}
    nora_sees = (await client.put(f"/v1/messages/{message['id']}/aura", json={"points": -1}, headers=nora)).json()
    assert nora_sees["aura"] == {"total": 3, "mine": -1}
    # Ni à son propre message, ni plus de 5, ni 0.
    assert (await client.put(f"/v1/messages/{message['id']}/aura", json={"points": 2}, headers=sami)).status_code != 200
    assert (await client.put(f"/v1/messages/{message['id']}/aura", json={"points": 6}, headers=ines)).status_code == 422
    assert (await client.put(f"/v1/messages/{message['id']}/aura", json={"points": 0}, headers=ines)).status_code != 200
    removed = (await client.delete(f"/v1/messages/{message['id']}/aura", headers=ines)).json()
    assert removed["aura"] == {"total": -1, "mine": 0}
    # Elle reste dans le groupe : le profil de Sami n'a pas changé d'aura.
    profile = (await client.get("/v1/creators/sami", headers=ines)).json()
    assert all(not value for key, value in profile.items() if key.startswith("aura") and isinstance(value, int | float))


async def test_the_group_passes_on_when_its_creator_leaves(client: AsyncClient, sign_up: SignUp) -> None:
    sami, ines, nora = await sign_up("sami"), await sign_up("ines"), await sign_up("nora")
    group = await _create(client, sami, mode="chosen", title="Atelier")
    await _invite_and_join(client, sami, group["id"], nora, ines)
    await client.put(f"{BASE}/{group['id']}/writers/ines", json={"can_write": True}, headers=sami)
    assert (await client.delete(f"{BASE}/{group['id']}/members/me", headers=sami)).status_code == 204
    # Ines écrivait : c'est elle qui l'anime, même si Nora est arrivée avant elle.
    view = await _get(client, ines, group["id"])
    assert (view["is_owner"], view["subtitle"]) == (True, "Tu l'animes · 2 membres")


async def test_everyone_writes_only_in_a_small_group(client: AsyncClient, sign_up: SignUp) -> None:
    sami, ines, nora = await sign_up("sami"), await sign_up("ines"), await sign_up("nora")
    await _follow(client, ines, "sami")
    await _follow(client, nora, "sami")
    # Un groupe qui a un nom peut commencer seul, même si tout le monde y écrit ; sans nom ni personne, non.
    assert (await client.post(BASE, json={"handles": []}, headers=sami)).status_code == 403
    alone = await _create(client, sami, mode="everyone", title="Entre nous")
    assert (alone["kind"], alone["is_owner"], alone["member_count"]) == ("group", True, 1)
    assert alone["id"] in [c["id"] for c in (await client.get(BASE, headers=sami)).json()]
    # Un groupe ordinaire (build 8) : tout le monde y écrit, comme avant.
    friends = await _create(client, sami, "ines", "nora", mode="everyone", title="Potes")
    assert friends["write_mode"] == "everyone" and friends["can_write"] is True
    assert {m["role"] for m in friends["members"]} == {"owner", "writer"}
    # Seul son créateur change qui écrit.
    refused = await client.put(f"{BASE}/{friends['id']}/write-mode", json={"write_mode": "creator"}, headers=ines)
    assert refused.status_code != 200
    switched = await client.put(f"{BASE}/{friends['id']}/write-mode", json={"write_mode": "creator"}, headers=sami)
    assert switched.json()["write_mode"] == "creator"
    assert (await _get(client, ines, friends["id"]))["can_write"] is False
    await _send(client, sami, friends["id"], "Salut")
    folder = (await client.get(BASE, params={"folder": "groups"}, headers=sami)).json()
    assert {c["id"] for c in folder} == {friends["id"], alone["id"]}


async def test_a_handle_keeps_its_at_sign_in_arabic(client: AsyncClient, sign_up: SignUp) -> None:
    sami, ines = await sign_up("sami"), await sign_up("ines")
    await _follow(client, ines, "sami")
    group = await _create(client, sami, "ines", mode="creator", title="Atelier")

    async def lines(language: str) -> list[str]:
        headers = {**sami, "Accept-Language": language}
        messages = (await client.get(f"{BASE}/{group['id']}/messages", headers=headers)).json()
        return [m["text"] for m in messages if m["kind"] == "system"]

    # En arabe, la phrase commence par son verbe et une marque de sens de lecture garde le « @ » devant l'identifiant.
    assert "أنشأ ‎@sami المجموعة" in await lines("ar")
    assert "@sami a créé le groupe" in await lines("fr")


async def test_an_invited_person_who_leaves_says_nothing_to_the_group(client: AsyncClient, sign_up: SignUp) -> None:
    sami, ines = await sign_up("sami"), await sign_up("ines")
    # Ines ne suit pas Sami : le groupe arrive dans ses demandes, c'est une invitation.
    group = await _create(client, sami, "ines", mode="creator", title="Atelier")
    assert (await _get(client, ines, group["id"]))["is_request"] is True
    assert (await client.delete(f"{BASE}/{group['id']}/members/me", headers=ines)).status_code == 204
    # Elle n'est jamais entrée : aucune ligne « a quitté le groupe », et elle n'en est plus.
    messages = (await client.get(f"{BASE}/{group['id']}/messages", headers=sami)).json()
    assert [m["text"] for m in messages if m["kind"] == "system"] == ["@sami a créé le groupe"]
    assert [m["person"]["handle"] for m in (await _get(client, sami, group["id"]))["members"]] == ["sami"]
    assert (await client.get(f"{BASE}/{group['id']}", headers=ines)).status_code == 404


async def _texts(client: AsyncClient, who: dict[str, str], chat: str) -> list[str]:
    response = await client.get(f"{BASE}/{chat}/messages", headers=who)
    assert response.status_code == 200, response.text
    return [m["text"] for m in response.json() if m["kind"] != "system"]


async def test_blocking_someone_takes_them_out_of_my_groups(client: AsyncClient, sign_up: SignUp) -> None:
    sami, ines, nora = await sign_up("sami"), await sign_up("ines"), await sign_up("nora")
    group = await _create(client, sami, mode="chosen", title="Atelier")
    code = await _invite_and_join(client, sami, group["id"], ines, nora)
    await client.post(f"{BASE}/{group['id']}/write-requests", json={"sentence": "Moi"}, headers=ines)

    assert (await client.put("/v1/creators/ines/block", headers=sami)).status_code == 204
    assert (await client.get(f"{BASE}/{group['id']}", headers=ines)).status_code == 404
    assert (await client.get(BASE, headers=ines)).json() == []
    assert (await client.post(f"/v1/messages/invites/{code}/join", headers=ines)).status_code == 404
    view = await _get(client, sami, group["id"])
    assert [m["person"]["handle"] for m in view["members"]] == ["sami", "nora"]
    # Sa demande pour écrire part avec elle, et le groupe n'en dit rien.
    assert view["write_requests"] == 0
    messages = (await client.get(f"{BASE}/{group['id']}/messages", headers=nora)).json()
    assert not any("ines" in m["text"] for m in messages)


async def test_a_member_no_longer_reads_who_they_block(client: AsyncClient, sign_up: SignUp) -> None:
    sami, ines, nora = await sign_up("sami"), await sign_up("ines"), await sign_up("nora")
    await _follow(client, ines, "sami")
    await _follow(client, nora, "sami")
    group = await _create(client, sami, "ines", "nora", mode="everyone", title="Potes")
    await _send(client, sami, group["id"], "Salut")
    await _send(client, ines, group["id"], "Coucou")
    assert (await client.put("/v1/creators/ines/block", headers=nora)).status_code == 204

    assert await _texts(client, nora, group["id"]) == ["Salut"]
    assert (await _get(client, nora, group["id"]))["last_text"].endswith("Salut")
    found = await client.get(f"{BASE}/{group['id']}/search", params={"q": "Coucou"}, headers=nora)
    assert found.status_code == 200 and found.json() == []
    # Les autres la lisent toujours : seul le créateur décide de qui est là.
    assert await _texts(client, sami, group["id"]) == ["Salut", "Coucou"]


async def test_leaving_withdraws_the_write_request(client: AsyncClient, sign_up: SignUp) -> None:
    sami, ines = await sign_up("sami"), await sign_up("ines")
    group = await _create(client, sami, mode="chosen", title="Atelier")
    await _invite_and_join(client, sami, group["id"], ines)
    await client.post(f"{BASE}/{group['id']}/write-requests", json={"sentence": "Moi"}, headers=ines)
    assert (await _get(client, sami, group["id"]))["write_requests"] == 1
    assert (await client.delete(f"{BASE}/{group['id']}/members/me", headers=ines)).status_code == 204
    assert (await _get(client, sami, group["id"]))["write_requests"] == 0
    assert (await client.get(f"{BASE}/{group['id']}/write-requests", headers=sami)).json() == []


async def test_an_abandoned_group_finds_a_creator(client: AsyncClient, sign_up: SignUp) -> None:
    sami, ines = await sign_up("sami"), await sign_up("ines")
    # Ines, invitée, n'est pas encore entrée quand Sami s'en va : personne à qui le transmettre.
    group = await _create(client, sami, "ines", mode="creator", title="Atelier")
    assert (await client.delete(f"{BASE}/{group['id']}/members/me", headers=sami)).status_code == 204
    accepted = await client.post(f"{BASE}/{group['id']}/accept", headers=ines)
    assert accepted.status_code in (200, 204)
    view = await _get(client, ines, group["id"])
    assert (view["is_owner"], view["can_write"]) == (True, True)


async def test_coming_back_by_the_link_shows_only_what_follows(client: AsyncClient, sign_up: SignUp) -> None:
    sami, ines = await sign_up("sami"), await sign_up("ines")
    group = await _create(client, sami, mode="creator", title="Les nuits")
    code = await _invite_and_join(client, sami, group["id"], ines)
    await _send(client, sami, group["id"], "Avant")
    assert (await client.delete(f"{BASE}/{group['id']}/members/me", headers=ines)).status_code == 204
    await _send(client, sami, group["id"], "Pendant")
    assert (await client.post(f"/v1/messages/invites/{code}/join", headers=ines)).status_code == 200
    await _send(client, sami, group["id"], "Après")
    assert await _texts(client, ines, group["id"]) == ["Après"]


async def test_an_invited_person_keeps_the_thread_by_the_link(client: AsyncClient, sign_up: SignUp) -> None:
    sami, ines = await sign_up("sami"), await sign_up("ines")
    group = await _create(client, sami, "ines", mode="creator", title="Les nuits")
    await _send(client, sami, group["id"], "Premier son")
    await _invite_and_join(client, sami, group["id"], ines)
    assert await _texts(client, ines, group["id"]) == ["Premier son"]


async def test_nobody_invites_again_who_said_no(client: AsyncClient, sign_up: SignUp) -> None:
    sami, ines = await sign_up("sami"), await sign_up("ines")
    group = await _create(client, sami, "ines", mode="creator", title="Atelier")
    assert (await client.post(f"{BASE}/{group['id']}/refuse", headers=ines)).status_code == 204
    again = await client.post(f"{BASE}/{group['id']}/members", json={"handles": ["ines"]}, headers=sami)
    assert again.status_code == 403
    assert (await client.get(BASE, params={"folder": "requests"}, headers=ines)).json() == []


async def test_invitations_to_strangers_are_limited(
    client: AsyncClient, sign_up: SignUp, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setattr(message_service, "INVITATIONS", Limit(2, timedelta(days=1)))
    sami = await sign_up("sami")
    for handle in ("ines", "nora", "rayan", "fan"):
        await sign_up(handle)
    fan = {"Authorization": (await _token(client, "fan"))}
    await _follow(client, fan, "sami")
    group = await _create(client, sami, "ines", "nora", mode="creator", title="Atelier")
    refused = await client.post(f"{BASE}/{group['id']}/members", json={"handles": ["rayan"]}, headers=sami)
    assert refused.status_code == 429, refused.text
    # Qui me suit ne compte pas : il entre sans attendre, et la personne refusée n'est pas entrée.
    added = await client.post(f"{BASE}/{group['id']}/members", json={"handles": ["fan"]}, headers=sami)
    assert added.status_code == 200, added.text
    assert "rayan" not in {m["person"]["handle"] for m in added.json()["members"]}


async def _token(client: AsyncClient, handle: str) -> str:
    opened = await client.post("/v1/sessions", json={"handle": handle, "password": TEST_PASSWORD})
    return f"Bearer {opened.json()['access_token']}"


async def test_taking_back_the_word_freezes_the_last_messages(client: AsyncClient, sign_up: SignUp) -> None:
    sami, ines = await sign_up("sami"), await sign_up("ines")
    group = await _create(client, sami, mode="chosen", title="Atelier")
    await _invite_and_join(client, sami, group["id"], ines)
    await client.put(f"{BASE}/{group['id']}/writers/ines", json={"can_write": True}, headers=sami)
    sent = (await _send(client, ines, group["id"], "Bonjour")).json()
    await client.put(f"{BASE}/{group['id']}/writers/ines", json={"can_write": False}, headers=sami)
    edited = await client.patch(f"/v1/messages/{sent['id']}", json={"text": "Autre chose"}, headers=ines)
    assert edited.status_code == 403
    assert await _texts(client, sami, group["id"]) == ["Bonjour"]


async def test_a_group_name_is_examined_like_a_public_text(
    client: AsyncClient, sign_up: SignUp, settings: Settings, monkeypatch: pytest.MonkeyPatch
) -> None:
    _detector(monkeypatch, settings)
    sami = await sign_up("sami")
    refused = await client.post(BASE, json={"handles": [], "title": "INSULTE", "write_mode": "creator"}, headers=sami)
    assert refused.status_code == 403 and "examen automatique" in refused.json()["message"]
    group = await _create(client, sami, mode="creator", title="Atelier")
    for path, body in (
        ("title", {"title": "INSULTE"}),
        ("profile", {"description": "INSULTE", "photo_id": ""}),
    ):
        response = await client.put(f"{BASE}/{group['id']}/{path}", json=body, headers=sami)
        assert response.status_code == 403, (path, response.status_code, response.text)
    assert (await _get(client, sami, group["id"]))["title"] == "Atelier"


async def test_an_erased_account_takes_its_files_away(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings
) -> None:
    sami, ines = await sign_up("sami"), await sign_up("ines")
    group = await _create(client, sami, mode="creator", title="Les nuits")
    await _invite_and_join(client, sami, group["id"], ines)
    sent, cover = await upload_image(client, sami), await upload_image(client, sami, color=(10, 90, 200))
    response = await client.post(f"{BASE}/{group['id']}/messages", json={"media_ids": [sent]}, headers=sami)
    assert response.status_code == 201, response.text
    profile = await client.put(
        f"{BASE}/{group['id']}/profile", json={"description": "", "photo_id": cover}, headers=sami
    )
    assert profile.status_code == 200, profile.text
    assert (await _get(client, ines, group["id"]))["photo_url"]
    async for session in database.session():
        account = await IdentityService.for_session(session).get_by_handle("sami")
        await MessageService.for_session(session, settings).forget(account.id)
    async for session in database.session():
        media = MediaService.for_session(session, settings)
        for item in (sent, cover):
            with pytest.raises(NotFoundError):
                await media.get(uuid.UUID(item))
    # Le groupe, lui, continue : Ines l'anime.
    view = await _get(client, ines, group["id"])
    assert (view["is_owner"], view["photo_url"]) == (True, "")
