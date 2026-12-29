"""Messagerie : conversations, demandes lues en silence, suppression sans trace, groupes, projets, temps réel."""

from datetime import UTC, datetime, timedelta
from pathlib import Path
from typing import Any

import pytest
from httpx import AsyncClient
from starlette.testclient import TestClient
from starlette.websockets import WebSocketDisconnect

from app.core.config import Settings
from app.core.db import Database
from app.main import create_app
from app.modules.messages import service as message_service
from tests.conftest import TEST_PASSWORD, SignUp, upload_image


def _later(monkeypatch: pytest.MonkeyPatch, hours: float) -> None:
    """Le temps passe pour la messagerie (les messages gardent leur date d'envoi)."""
    monkeypatch.setattr(message_service, "now", lambda: datetime.now(UTC) + timedelta(hours=hours))


async def _follow(client: AsyncClient, who: dict[str, str], handle: str) -> None:
    assert (await client.put(f"/v1/creators/{handle}/following", headers=who)).status_code == 200


async def _open(client: AsyncClient, who: dict[str, str], *handles: str, title: str = "") -> dict[str, Any]:
    response = await client.post(
        "/v1/messages/conversations", json={"handles": list(handles), "title": title}, headers=who
    )
    assert response.status_code == 200, response.text
    return dict(response.json())


async def _send(
    client: AsyncClient, who: dict[str, str], conversation_id: str, text: str = "", **extra: Any
) -> dict[str, Any]:
    response = await client.post(
        f"/v1/messages/conversations/{conversation_id}/messages", json={"text": text, **extra}, headers=who
    )
    assert response.status_code == 201, response.text
    return dict(response.json())


async def _inbox(client: AsyncClient, who: dict[str, str], folder: str = "all") -> list[dict[str, Any]]:
    response = await client.get("/v1/messages/conversations", params={"folder": folder}, headers=who)
    assert response.status_code == 200, response.text
    return list(response.json())


async def _thread(client: AsyncClient, who: dict[str, str], conversation_id: str) -> list[dict[str, Any]]:
    response = await client.get(f"/v1/messages/conversations/{conversation_id}/messages", headers=who)
    assert response.status_code == 200, response.text
    return list(response.json())


async def test_direct_conversation_inbox_and_seen(client: AsyncClient, sign_up: SignUp) -> None:
    lina, nora = await sign_up("lina"), await sign_up("nora")
    await _follow(client, nora, "lina")  # Nora suit Lina : ses messages arrivent directement dans sa boîte
    chat = await _open(client, lina, "nora")
    assert (chat["kind"], chat["title"], chat["subtitle"], chat["is_request"], chat["awaiting"]) == (
        "direct",
        "Nora",
        "@nora",
        False,
        False,
    )
    # Personne ne la voit dans sa boîte avant le premier message.
    assert await _inbox(client, lina) == [] and await _inbox(client, nora) == []
    assert (await _open(client, lina, "@Nora"))["id"] == chat["id"]  # la même conversation

    sent = await _send(client, lina, chat["id"], "T'as vu la fin de ma série ?")
    assert sent["is_mine"] is True and sent["deletable"] is True and sent["editable"] is True
    assert [(c["last_text"], c["unread"]) for c in await _inbox(client, lina)] == [
        ("Toi : T'as vu la fin de ma série ?", 0)
    ]
    assert [(c["last_text"], c["unread"]) for c in await _inbox(client, nora)] == [("T'as vu la fin de ma série ?", 1)]
    assert (await client.get("/v1/messages/summary", headers=nora)).json() == {"unread": 1, "requests": 0}

    thread = await _thread(client, nora, chat["id"])
    assert [(m["text"], m["is_mine"], m["author"][0]["handle"]) for m in thread] == [
        ("T'as vu la fin de ma série ?", False, "lina")
    ]
    assert (await _inbox(client, nora))[0]["unread"] == 0
    reads = (await client.get(f"/v1/messages/conversations/{chat['id']}", headers=lina)).json()["reads"]
    assert [r["handle"] for r in reads] == ["nora"] and reads[0]["read_at"] >= sent["created_at"]

    # Nora coupe les accusés de lecture : Lina ne voit plus son « Vu ».
    settings = {"who_can_write": "everyone", "read_receipts": False, "blur_unknown": True}
    assert (await client.put("/v1/me/messages/settings", json=settings, headers=nora)).json()["read_receipts"] is False
    assert (await client.get(f"/v1/messages/conversations/{chat['id']}", headers=lina)).json()["reads"] == []


async def test_request_is_read_silently_until_accepted(client: AsyncClient, sign_up: SignUp) -> None:
    lina, sami = await sign_up("lina"), await sign_up("sami")
    chat = await _open(client, lina, "sami")
    await _send(client, lina, chat["id"], "Partant pour une collab sur un son ?")

    assert await _inbox(client, sami) == []
    requests = await _inbox(client, sami, "requests")
    assert [(r["title"], r["is_request"], r["unread"], r["can_write"]) for r in requests] == [("Lina", True, 1, False)]
    assert (await client.get("/v1/messages/summary", headers=sami)).json() == {"unread": 0, "requests": 1}

    # Sami lit tout : Lina n'en sait rien.
    assert [m["text"] for m in await _thread(client, sami, chat["id"])] == ["Partant pour une collab sur un son ?"]
    seen_by_lina = (await client.get(f"/v1/messages/conversations/{chat['id']}", headers=lina)).json()
    assert seen_by_lina["awaiting"] is True and seen_by_lina["reads"] == []
    reply = await client.post(f"/v1/messages/conversations/{chat['id']}/messages", json={"text": "Oui"}, headers=sami)
    assert reply.status_code == 403  # répondre, c'est accepter d'abord

    accepted = await client.post(f"/v1/messages/conversations/{chat['id']}/accept", headers=sami)
    assert accepted.json()["is_request"] is False and accepted.json()["can_write"] is True
    seen_by_lina = (await client.get(f"/v1/messages/conversations/{chat['id']}", headers=lina)).json()
    assert seen_by_lina["awaiting"] is False and [r["handle"] for r in seen_by_lina["reads"]] == ["sami"]
    assert [c["title"] for c in await _inbox(client, sami)] == ["Lina"]


async def test_delete_for_everyone_without_trace(
    client: AsyncClient, sign_up: SignUp, monkeypatch: pytest.MonkeyPatch
) -> None:
    lina, nora, sami = await sign_up("lina"), await sign_up("nora"), await sign_up("sami")
    await _follow(client, nora, "lina")
    chat = await _open(client, lina, "nora")
    first = await _send(client, lina, chat["id"], "La lumière sur l'eau")
    second = await _send(client, lina, chat["id"], "Je regarde ce soir")
    reply = await _send(client, nora, chat["id"], "Merci !", reply_to=second["id"])
    assert reply["reply_to"][0]["preview"] == "Je regarde ce soir" and reply["reply_to"][0]["author_name"] == "Lina"

    assert (await client.delete(f"/v1/messages/{first['id']}", headers=nora)).status_code == 403  # pas le sien
    assert (await client.delete(f"/v1/messages/{second['id']}", headers=lina)).status_code == 204
    thread = await _thread(client, nora, chat["id"])
    # Aucun « message supprimé » : il n'existe plus, la citation non plus.
    assert [(m["text"], m["reply_to"]) for m in thread] == [("La lumière sur l'eau", []), ("Merci !", [])]

    _later(monkeypatch, 73)
    assert (await client.delete(f"/v1/messages/{first['id']}", headers=lina)).status_code == 403  # plus de 72 h
    monkeypatch.undo()

    # Dans une demande que l'autre n'a pas acceptée, on retire ses messages quand on veut.
    request = await _open(client, lina, "sami")
    old = await _send(client, lina, request["id"], "Tu es là ?")
    _later(monkeypatch, 100)
    assert (await client.delete(f"/v1/messages/{old['id']}", headers=lina)).status_code == 204
    assert await _thread(client, sami, request["id"]) == []


async def test_refused_request_leaves_the_sender_alone(client: AsyncClient, sign_up: SignUp) -> None:
    lina, sami = await sign_up("lina"), await sign_up("sami")
    chat = await _open(client, lina, "sami")
    await _send(client, lina, chat["id"], "Salut")
    assert (await client.post(f"/v1/messages/conversations/{chat['id']}/refuse", headers=sami)).status_code == 204
    assert await _inbox(client, sami, "requests") == [] and await _inbox(client, sami) == []
    # Lina ne sait rien : elle peut écrire encore, Sami ne reçoit plus rien.
    assert (await client.get(f"/v1/messages/conversations/{chat['id']}", headers=lina)).json()["awaiting"] is True
    await _send(client, lina, chat["id"], "Tu as vu mon message ?")
    assert await _inbox(client, sami, "requests") == []
    assert [c["title"] for c in await _inbox(client, lina)] == ["Sami"]  # pas « Compte supprimé »
    # Si Sami écrit un jour à Lina, la conversation se rouvre de son côté.
    reopened = await _open(client, sami, "lina")
    assert reopened["id"] == chat["id"] and reopened["is_request"] is False


async def test_a_restricted_person_is_accepted_or_put_aside(client: AsyncClient, sign_up: SignUp) -> None:
    lina, sami = await sign_up("lina"), await sign_up("sami")
    await _follow(client, sami, "lina")
    chat = await _open(client, lina, "sami")
    await _send(client, lina, chat["id"], "Salut")
    restricted = await client.put("/v1/me/messages/restricted/lina", headers=sami)
    assert restricted.status_code < 300, restricted.text
    assert [c["id"] for c in await _inbox(client, sami, "requests")] == [chat["id"]]
    # La mettre de côté : elle quitte les demandes sans erreur ; l'accepter lève la restriction.
    assert (await client.post(f"/v1/messages/conversations/{chat['id']}/refuse", headers=sami)).status_code == 204
    assert await _inbox(client, sami, "requests") == []
    await _send(client, lina, chat["id"], "Encore moi")
    assert len(await _inbox(client, sami, "requests")) == 1
    accepted = await client.post(f"/v1/messages/conversations/{chat['id']}/accept", headers=sami)
    assert accepted.status_code < 300
    assert await _inbox(client, sami, "requests") == []
    assert [c["id"] for c in await _inbox(client, sami)] == [chat["id"]]


async def test_remove_for_me_then_remove_and_block(client: AsyncClient, sign_up: SignUp) -> None:
    lina, nora = await sign_up("lina"), await sign_up("nora")
    await _follow(client, nora, "lina")
    chat = await _open(client, lina, "nora")
    await _send(client, lina, chat["id"], "Premier message")
    assert (await client.delete(f"/v1/messages/conversations/{chat['id']}", headers=nora)).status_code == 204
    assert await _inbox(client, nora) == [] and len(await _inbox(client, lina)) == 1  # Lina garde la sienne
    await _send(client, lina, chat["id"], "Encore là ?")
    assert [c["last_text"] for c in await _inbox(client, nora)] == ["Encore là ?"]
    assert [m["text"] for m in await _thread(client, nora, chat["id"])] == ["Encore là ?"]

    gone = await client.post(f"/v1/messages/conversations/{chat['id']}/remove-and-block", headers=nora)
    assert gone.status_code == 204
    assert await _inbox(client, lina) == [] and await _inbox(client, nora) == []
    assert (await client.get(f"/v1/messages/conversations/{chat['id']}", headers=lina)).status_code == 404
    assert [b["account"]["handle"] for b in (await client.get("/v1/me/blocked", headers=nora)).json()] == ["lina"]
    again = await client.post("/v1/messages/conversations", json={"handles": ["nora"]}, headers=lina)
    assert again.status_code == 404  # bloquée : Nora n'existe plus pour Lina


async def test_empty_conversation_leaves_the_inbox(client: AsyncClient, sign_up: SignUp) -> None:
    lina, nora = await sign_up("lina"), await sign_up("nora")
    await _follow(client, nora, "lina")
    chat = await _open(client, lina, "nora")  # ouverte, rien écrit
    assert await _inbox(client, lina) == [] and await _inbox(client, nora) == []
    assert (await client.get(f"/v1/messages/conversations/{chat['id']}", headers=lina)).status_code == 200
    await _send(client, lina, chat["id"], "Bonjour")
    assert len(await _inbox(client, lina)) == 1 and len(await _inbox(client, nora)) == 1


async def _pin(client: AsyncClient, who: dict[str, str], chat: dict[str, Any], pinned: bool = True) -> Any:
    return await client.put(f"/v1/messages/conversations/{chat['id']}/pin", json={"pinned": pinned}, headers=who)


async def test_pinned_conversations_come_first(client: AsyncClient, sign_up: SignUp) -> None:
    lina, nora, yanis, sami, ines = [await sign_up(h) for h in ("lina", "nora", "yanis", "sami", "ines")]
    chats = {}
    for handle in ("nora", "yanis", "sami", "ines"):
        await _follow(client, lina, handle)  # chacun écrit à Lina, qui le suit : rien en demande
    for who, handle in ((nora, "nora"), (yanis, "yanis"), (sami, "sami"), (ines, "ines")):
        chats[handle] = await _open(client, who, "lina")
        await _send(client, who, chats[handle]["id"], f"Salut, c'est {handle}")
    assert [c["subtitle"] for c in await _inbox(client, lina)] == ["@ines", "@sami", "@yanis", "@nora"]

    pin = await _pin(client, lina, chats["nora"])
    assert pin.status_code == 200 and pin.json()["pinned"] is True
    inbox = await _inbox(client, lina)
    assert [c["subtitle"] for c in inbox] == ["@nora", "@ines", "@sami", "@yanis"]
    assert [c["pinned"] for c in inbox] == [True, False, False, False]
    assert (await _inbox(client, nora))[0]["pinned"] is False  # l'épingle de Lina ne regarde qu'elle

    for handle in ("yanis", "sami"):
        await _pin(client, lina, chats[handle])
    full = await _pin(client, lina, chats["ines"])
    assert full.status_code == 403  # trois au plus

    # Supprimée de son côté, une conversation perd son épingle : la place se libère.
    assert (await client.delete(f"/v1/messages/conversations/{chats['yanis']['id']}", headers=lina)).status_code == 204
    again = await _pin(client, lina, chats["ines"])
    assert again.status_code == 200
    unpin = await _pin(client, lina, chats["nora"], pinned=False)
    assert unpin.json()["pinned"] is False
    assert [c["subtitle"] for c in await _inbox(client, lina)] == ["@ines", "@sami", "@nora"]


async def test_who_can_write(client: AsyncClient, sign_up: SignUp) -> None:
    lina, sami = await sign_up("lina"), await sign_up("sami")
    for who_can_write in ("nobody", "following"):
        prefs = {"who_can_write": who_can_write, "read_receipts": True, "blur_unknown": True}
        assert (await client.put("/v1/me/messages/settings", json=prefs, headers=sami)).status_code == 200
        refused = await client.post("/v1/messages/conversations", json={"handles": ["sami"]}, headers=lina)
        assert refused.status_code == 403
    await _follow(client, sami, "lina")  # Sami suit Lina : elle peut lui écrire, sans passer par les demandes
    chat = await _open(client, lina, "sami")
    await _send(client, lina, chat["id"], "Bonjour")
    assert [c["is_request"] for c in await _inbox(client, sami)] == [False]
    assert (await client.put("/v1/me/messages/restricted/lina", headers=sami)).status_code == 204
    restricted = (await client.get(f"/v1/messages/conversations/{chat['id']}", headers=sami)).json()
    assert restricted["restricted"] is True and restricted["is_request"] is True  # restreinte : dans ses demandes
    mine = (await client.get("/v1/me/messages/settings", headers=sami)).json()
    assert mine == {"who_can_write": "following", "read_receipts": True, "blur_unknown": True, "blocked_count": 0}


async def test_edit_react_forward_and_report(
    client: AsyncClient, sign_up: SignUp, monkeypatch: pytest.MonkeyPatch
) -> None:
    lina, nora, sami = await sign_up("lina"), await sign_up("nora"), await sign_up("sami")
    await _follow(client, nora, "lina")
    chat = await _open(client, lina, "nora")
    sent = await _send(client, lina, chat["id"], "Tu viens au tournage samedi ?")
    edited = await client.patch(
        f"/v1/messages/{sent['id']}", json={"text": "Tu viens au tournage dimanche ?"}, headers=lina
    )
    assert edited.json()["text"] == "Tu viens au tournage dimanche ?" and edited.json()["edited"] is True
    assert (await client.patch(f"/v1/messages/{sent['id']}", json={"text": "Non"}, headers=nora)).status_code == 403

    reacted = await client.put(f"/v1/messages/{sent['id']}/reaction", json={"emoji": "❤️"}, headers=nora)
    assert reacted.json()["reactions"] == [{"emoji": "❤️", "count": 1, "mine": True}]
    assert (await _thread(client, lina, chat["id"]))[0]["reactions"] == [{"emoji": "❤️", "count": 1, "mine": False}]
    # Tout le spectre : teintes de peau, couples, touches chiffrées.
    for emoji in ("👩🏽‍❤️‍💋‍👨🏻", "1️⃣", "🇲🇦"):
        other = await client.put(f"/v1/messages/{sent['id']}/reaction", json={"emoji": emoji}, headers=nora)
        assert other.json()["reactions"] == [{"emoji": emoji, "count": 1, "mine": True}]
    # Jamais du texte, dans aucune écriture.
    for text in ("éé", "你好", "مرحبا"):
        refused = await client.put(f"/v1/messages/{sent['id']}/reaction", json={"emoji": text}, headers=nora)
        assert refused.status_code == 403
    await client.put(f"/v1/messages/{sent['id']}/reaction", json={"emoji": "❤️"}, headers=nora)
    assert (
        await client.put(f"/v1/messages/{sent['id']}/reaction", json={"emoji": "ok"}, headers=nora)
    ).status_code == 403
    assert (await client.delete(f"/v1/messages/{sent['id']}/reaction", headers=nora)).json()["reactions"] == []

    with_sami = await _open(client, lina, "sami")
    forwarded = await client.post(
        f"/v1/messages/{sent['id']}/forward", json={"conversation_ids": [with_sami["id"]]}, headers=lina
    )
    assert [(m["text"], m["forwarded"]) for m in forwarded.json()] == [("Tu viens au tournage dimanche ?", True)]
    assert [m["forwarded"] for m in await _thread(client, sami, with_sami["id"])] == [True]

    reported = await client.post(f"/v1/messages/{sent['id']}/report", json={"reason": "harassment"}, headers=nora)
    assert reported.status_code == 201 and reported.json()["kind"] == "message"
    assert reported.json()["target_label"].startswith("@lina : « Tu viens au tournage")
    assert (
        await client.post(f"/v1/messages/{sent['id']}/report", json={"reason": "spam"}, headers=lina)
    ).status_code == 403
    direct = await client.post(
        "/v1/reports", json={"kind": "message", "target": sent["id"], "reason": "spam"}, headers=nora
    )
    assert direct.status_code == 403  # un message se signale depuis sa conversation

    _later(monkeypatch, 0.5)
    assert (
        await client.patch(f"/v1/messages/{sent['id']}", json={"text": "Trop tard"}, headers=lina)
    ).status_code == 403


async def test_group_conversation(client: AsyncClient, sign_up: SignUp) -> None:
    lina, nora, sami = await sign_up("lina"), await sign_up("nora"), await sign_up("sami")
    await sign_up("tom")
    await _follow(client, nora, "lina")
    group = await _open(client, lina, "nora", "sami")
    assert (group["kind"], group["title"], group["subtitle"]) == ("group", "Nora, Sami", "3 membres")
    await _send(client, lina, group["id"], "Bienvenue dans Atlas")
    assert [c["last_text"] for c in await _inbox(client, nora)] == ["Lina : Bienvenue dans Atlas"]
    # Sami ne suit pas Lina : le groupe arrive dans ses demandes, nommé d'après les autres membres.
    assert [c["title"] for c in await _inbox(client, sami, "requests")] == ["Lina, Nora"]

    renamed = await client.put(f"/v1/messages/conversations/{group['id']}/title", json={"title": "Atlas"}, headers=lina)
    assert renamed.json()["title"] == "Atlas"
    added = await client.post(
        f"/v1/messages/conversations/{group['id']}/members", json={"handles": ["tom"]}, headers=lina
    )
    assert added.json()["subtitle"] == "4 membres"
    assert (
        await client.delete(f"/v1/messages/conversations/{group['id']}/members/me", headers=nora)
    ).status_code == 204
    assert await _inbox(client, nora) == []
    texts = [m["text"] for m in await _thread(client, lina, group["id"]) if m["kind"] == "system"]
    assert texts == ["@lina a renommé le groupe « Atlas »", "@lina a ajouté @tom", "@nora a quitté le groupe"]


async def test_project_team_conversation(client: AsyncClient, sign_up: SignUp) -> None:
    lina, nora, sami = await sign_up("lina"), await sign_up("nora"), await sign_up("sami")
    for who in (lina, nora):
        assert (await client.put("/v1/pro/status", json={"enabled": True}, headers=who)).status_code == 200
    created = await client.post(
        "/v1/projects",
        json={
            "title": "Les Ombres du Port",
            "kind": "Court métrage",
            "city": "Tanger",
            "my_role": "Réalisation",
            "shoot_start": "2027-01-12",
            "shoot_end": "2027-01-18",
            "roles": [{"name": "Montage"}],
        },
        headers=lina,
    )
    assert created.status_code == 201, created.text
    project = created.json()
    applied = await client.post(
        f"/v1/projects/{project['id']}/roles/{project['roles'][1]['id']}/apply", json={}, headers=nora
    )
    assert applied.status_code == 200, applied.text
    pending = (await client.get(f"/v1/projects/{project['id']}/applications", headers=lina)).json()
    await client.post(f"/v1/projects/applications/{pending[0]['id']}/accept", headers=lina)
    # Un message écrit par l'ancienne discussion d'équipe est repris dans la messagerie.
    await client.post(f"/v1/projects/{project['id']}/messages", json={"text": "Repérage validé"}, headers=lina)

    teams = await _inbox(client, nora, "projects")
    assert [(c["kind"], c["title"], c["subtitle"]) for c in teams] == [
        ("project", "Les Ombres du Port", "Court métrage · 2 membres")
    ]
    assert teams[0]["project"][0]["city"] == "Tanger"
    thread = await _thread(client, nora, teams[0]["id"])
    assert [(m["kind"], m["text"]) for m in thread] == [
        ("system", "@nora a rejoint l'équipe · montage"),
        ("text", "Repérage validé"),
    ]
    await _send(client, nora, teams[0]["id"], "Merci, à samedi")
    assert [c["last_text"] for c in await _inbox(client, lina, "projects")] == ["Nora : Merci, à samedi"]
    assert (await client.get(f"/v1/messages/conversations/{teams[0]['id']}", headers=sami)).status_code == 404


async def test_project_pill_opens_the_team_conversation(client: AsyncClient, sign_up: SignUp) -> None:
    """La pastille « discussion » d'un projet ouvre sa conversation d'équipe dans la messagerie."""
    lina, nora, sami = await sign_up("lina"), await sign_up("nora"), await sign_up("sami")
    for who in (lina, nora):
        assert (await client.put("/v1/pro/status", json={"enabled": True}, headers=who)).status_code == 200
    created = await client.post(
        "/v1/projects",
        json={
            "title": "Marée basse",
            "kind": "Clip",
            "city": "Rabat",
            "my_role": "Réalisation",
            "roles": [{"name": "Son"}],
        },
        headers=lina,
    )
    assert created.status_code == 201, created.text
    project = created.json()
    applied = await client.post(
        f"/v1/projects/{project['id']}/roles/{project['roles'][1]['id']}/apply", json={}, headers=nora
    )
    assert applied.status_code == 200, applied.text
    pending = (await client.get(f"/v1/projects/{project['id']}/applications", headers=lina)).json()
    await client.post(f"/v1/projects/applications/{pending[0]['id']}/accept", headers=lina)

    # Nora n'a jamais ouvert sa boîte : la conversation d'équipe existe quand même, et elle en est.
    opened = await client.get(f"/v1/messages/projects/{project['id']}", headers=nora)
    assert opened.status_code == 200, opened.text
    team = opened.json()
    assert (team["kind"], team["title"]) == ("project", "Marée basse")
    assert {m["person"]["handle"] for m in team["members"]} == {"lina", "nora"}
    # Le porteur y arrive par le même chemin (l'identifiant du projet, avec ou sans tirets).
    mine = await client.get(f"/v1/messages/projects/{project['id'].replace('-', '')}", headers=lina)
    assert mine.status_code == 200 and mine.json()["id"] == team["id"]
    # Hors de l'équipe : rien.
    assert (await client.get(f"/v1/messages/projects/{project['id']}", headers=sami)).status_code == 404

    # Ce que Lina écrit dans la messagerie compte dans les non-lus que la pastille montre à Nora.
    await _send(client, lina, team["id"], "On tourne samedi")
    after = (await client.get(f"/v1/messages/projects/{project['id']}", headers=nora)).json()["unread"]
    assert after == team["unread"] + 1
    # Lue dans la messagerie, l'équipe l'est aussi pour le Créatif (les non-lus du projet tombent).
    await client.post(f"/v1/projects/{project['id']}/messages", json={"text": "Repérage validé"}, headers=lina)
    inbox = (await client.get("/v1/projects/inbox", headers=nora)).json()
    assert [item["unread"] for item in inbox] == [1]
    assert [m["text"] for m in await _thread(client, nora, team["id"]) if m["kind"] == "text"] == [
        "On tourne samedi",
        "Repérage validé",
    ]
    assert (await client.get(f"/v1/messages/projects/{project['id']}", headers=nora)).json()["unread"] == 0
    assert [item["unread"] for item in (await client.get("/v1/projects/inbox", headers=nora)).json()] == [0]


async def test_ephemeral_messages_vanish(client: AsyncClient, sign_up: SignUp, monkeypatch: pytest.MonkeyPatch) -> None:
    lina, nora = await sign_up("lina"), await sign_up("nora")
    await _follow(client, nora, "lina")
    chat = await _open(client, lina, "nora")
    turned_on = await client.put(
        f"/v1/messages/conversations/{chat['id']}/ephemeral", json={"seconds": 86400}, headers=lina
    )
    assert turned_on.json()["ephemeral_seconds"] == 86400
    assert (
        await client.put(f"/v1/messages/conversations/{chat['id']}/ephemeral", json={"seconds": 60}, headers=lina)
    ).status_code == 403
    await _send(client, lina, chat["id"], "Ce message s'efface demain")
    assert [(m["kind"], m["ephemeral"]) for m in await _thread(client, nora, chat["id"])] == [
        ("system", False),
        ("text", True),
    ]
    _later(monkeypatch, 25)
    assert [m["text"] for m in await _thread(client, nora, chat["id"])] == [
        "@lina a activé les messages éphémères : 24 heures"
    ]


async def test_photos_shared_work_search(client: AsyncClient, sign_up: SignUp) -> None:
    lina, nora = await sign_up("lina"), await sign_up("nora")
    await _follow(client, nora, "lina")
    chat = await _open(client, lina, "nora")
    photos = [await upload_image(client, lina), await upload_image(client, lina, (200, 40, 40))]
    sent = await _send(client, lina, chat["id"], "Repérage du port", media_ids=photos)
    assert sent["kind"] == "media" and len(sent["media"]) == 2 and sent["media"][0]["url"]
    assert [m["blurred"] for m in (await _thread(client, nora, chat["id"]))[0]["media"]] == [False, False]
    assert [c["last_text"] for c in await _inbox(client, nora)] == ["Lina a envoyé 2 photos"]
    foreign = await upload_image(client, nora)
    stolen = await client.post(
        f"/v1/messages/conversations/{chat['id']}/messages", json={"media_ids": [foreign]}, headers=lina
    )
    assert stolen.status_code == 404  # on n'envoie que ses propres médias

    work = await client.post(
        "/v1/contents", json={"title": "Marée basse", "media_id": await upload_image(client, lina)}, headers=lina
    )
    shared = await _send(client, lina, chat["id"], content_id=work.json()["id"])
    assert (
        shared["kind"] == "work"
        and shared["work"][0]["available"] is True
        and shared["work"][0]["title"] == "Marée basse"
    )
    assert [c["last_text"] for c in await _inbox(client, nora)] == ["A partagé une œuvre : Marée basse"]
    base = f"/v1/messages/conversations/{chat['id']}"
    assert len((await client.get(f"{base}/shared", params={"what": "media"}, headers=nora)).json()) == 1
    assert len((await client.get(f"{base}/shared", params={"what": "works"}, headers=nora)).json()) == 1
    assert [m["text"] for m in (await client.get(f"{base}/search", params={"q": "port"}, headers=nora)).json()] == [
        "Repérage du port"
    ]


def test_live_events_reach_the_other_members(tmp_path: Path) -> None:
    """La connexion temps réel : un message arrivé, quelqu'un qui écrit, sans contenu (l'app le demande à l'API)."""
    settings = Settings(
        _env_file=None,
        environment="test",
        accounts_verified_by_default=True,
        signup_requires_email=False,
        media_dir=str(tmp_path / "media"),
        database_url=f"sqlite+aiosqlite:///{tmp_path / 'live.db'}",
    )
    with TestClient(create_app(settings, Database(settings.database_url))) as http:

        def account(handle: str) -> dict[str, str]:
            created = http.post(
                "/v1/accounts", json={"handle": handle, "display_name": handle.title(), "password": TEST_PASSWORD}
            )
            return {"Authorization": f"Bearer {created.json()['access_token']}"}

        lina, nora = account("lina"), account("nora")
        assert http.put("/v1/creators/lina/following", headers=nora).status_code == 200
        chat = http.post("/v1/messages/conversations", json={"handles": ["nora"]}, headers=lina).json()
        with http.websocket_connect("/v1/live", headers=nora) as socket:
            sent = http.post(
                f"/v1/messages/conversations/{chat['id']}/messages", json={"text": "Salut"}, headers=lina
            ).json()
            assert socket.receive_json() == {"type": "message", "conversation_id": chat["id"], "message_id": sent["id"]}
            with http.websocket_connect("/v1/live", headers=lina) as other:
                socket.send_json({"type": "typing", "conversation_id": chat["id"]})
                assert other.receive_json() == {"type": "typing", "conversation_id": chat["id"], "handle": "nora"}
                socket.send_json({"type": "ping"})
                assert socket.receive_json() == {"type": "pong"}
        with pytest.raises(WebSocketDisconnect), http.websocket_connect("/v1/live"):
            pass  # sans compte, la connexion est refusée
