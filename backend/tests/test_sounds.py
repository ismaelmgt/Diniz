"""Le cachet de son : un son à soi naît avec son œuvre, se reprend tant qu'il est ouvert, garde le nom de son auteur ;
les Mentions (moi seul) ; retirer mon nom ; un son signalé pour ses droits est coupé le temps de l'examen."""

import uuid
from pathlib import Path
from typing import Any

from httpx import AsyncClient

from app.core.config import Settings
from app.core.db import Database
from tests.conftest import SignUp
from tests.test_drafts import _jpeg, _save, _send, _tick
from tests.test_moderation import _decision, _make_moderator
from tests.test_music import _tune


async def _publish(
    client: AsyncClient,
    database: Database,
    settings: Settings,
    who: dict[str, str],
    sounds: list[dict[str, object]],
    key: str,
    **fields: object,
) -> dict[str, Any]:
    """Une photo et ses pistes Son, publiées : l'œuvre telle que le serveur la rend."""
    photo = await _send(client, who, _jpeg(), "image/jpeg")
    draft_id = str(uuid.uuid4())
    await _save(
        client, who, draft_id, media=[{"upload_id": photo["id"]}], montage={"sounds": sounds}, sound_length=6, **fields
    )
    response = await client.post(f"/v1/drafts/{draft_id}/publish", json={"key": key}, headers=who)
    assert response.status_code in (200, 202), response.text
    await _tick(database, settings)
    final = (await client.get(f"/v1/drafts/{draft_id}", headers=who)).json()
    assert final["state"] == "publie", final["failure"]
    return dict((await client.get(f"/v1/contents/{final['content_id']}", headers=who)).json())


async def test_a_sound_of_mine_is_born_with_its_work_and_reused_with_my_name(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings, tmp_path: Path
) -> None:
    ana, bob = await sign_up("ana"), await sign_up("bob")
    voice = await _send(client, ana, _tune(tmp_path / "voix.m4a", 330, seconds=8), "audio/mp4")
    origin = await _publish(
        client,
        database,
        settings,
        ana,
        [{"upload_id": voice["id"], "start": 0, "length": 6}],
        "cle-son-1",
        sound_name="Ma voix du matin",
    )
    stamp = origin["sound"]
    assert stamp["name"] == "Ma voix du matin" and stamp["author_handle"] == "ana" and stamp["is_original"]

    # Bob le reprend sur sa photo : le cachet garde le nom d'Ana.
    reuse = await _publish(
        client, database, settings, bob, [{"sound_id": stamp["id"], "start": 0, "length": 6}], "cle-son-2"
    )
    assert reuse["sound"] == {**stamp, "is_original": False}
    assert reuse["sound_url"]

    page = (await client.get(f"/v1/sounds/{stamp['id']}", headers=bob)).json()
    assert page["author_handle"] == "ana" and not page["is_mine"] and page["is_open"]
    assert [w["creator_handle"] for w in page["works"]] == ["ana", "bob"]
    assert [w["content"]["id"] for w in page["works"]] == [origin["id"], reuse["id"]]  # l'originale d'abord
    assert 5 < page["duration"] < 7

    # Mes Mentions, à moi seule : la reprise de Bob, nouvelle ; une fois vue, le point s'efface.
    mentions = (await client.get("/v1/mentions", headers=ana)).json()
    assert mentions["unseen"] == 1
    assert [(m["kind"], m["by_handle"], m["detail"]) for m in mentions["items"]] == [("son", "bob", "Ma voix du matin")]
    assert (await client.post("/v1/mentions/seen", headers=ana)).status_code == 204
    assert (await client.get("/v1/mentions", headers=ana)).json()["unseen"] == 0
    assert (await client.get("/v1/mentions", headers=bob)).json()["items"] == []


async def test_a_closed_sound_cannot_be_reused_and_my_name_can_be_withdrawn(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings, tmp_path: Path
) -> None:
    ana, bob, cleo = await sign_up("ana"), await sign_up("bob"), await sign_up("cleo")
    voice = await _send(client, ana, _tune(tmp_path / "voix.m4a", 330, seconds=8), "audio/mp4")
    origin = await _publish(
        client, database, settings, ana, [{"upload_id": voice["id"], "start": 0, "length": 6}], "cle-son-3"
    )
    sound_id = origin["sound"]["id"]
    assert origin["sound"]["name"] == "Son original"
    reuse = await _publish(
        client, database, settings, bob, [{"sound_id": sound_id, "start": 0, "length": 6}], "cle-son-4"
    )

    # Seule Ana ferme son son ; pour la suite seulement : l'œuvre de Bob reste.
    assert (await client.patch(f"/v1/sounds/{sound_id}", json={"is_open": False}, headers=bob)).status_code == 404
    closed = await client.patch(f"/v1/sounds/{sound_id}", json={"is_open": False, "name": "Souffle"}, headers=ana)
    assert closed.status_code == 200 and closed.json()["name"] == "Souffle" and not closed.json()["is_open"]
    photo = await _send(client, cleo, _jpeg(), "image/jpeg")
    draft_id = str(uuid.uuid4())
    await _save(
        client,
        cleo,
        draft_id,
        media=[{"upload_id": photo["id"]}],
        montage={"sounds": [{"sound_id": sound_id, "start": 0, "length": 6}]},
    )
    refused = await client.post(f"/v1/drafts/{draft_id}/publish", json={"key": "cle-son-5"}, headers=cleo)
    assert refused.status_code == 422, refused.text
    assert (await client.get(f"/v1/contents/{reuse['id']}", headers=cleo)).json()["sound"]["author_handle"] == "ana"

    # Ana retire son nom de l'œuvre de Bob : elle reste en ligne, sans lien vers Ana, et quitte la page du son.
    detached = await client.post("/v1/mentions/detach", json={"kind": "son", "content_id": reuse["id"]}, headers=ana)
    assert detached.status_code == 204
    after = (await client.get(f"/v1/contents/{reuse['id']}", headers=cleo)).json()
    assert after["sound"]["author_handle"] == "" and after["sound_url"]
    page = (await client.get(f"/v1/sounds/{sound_id}", headers=ana)).json()
    assert [w["content"]["id"] for w in page["works"]] == [origin["id"]]
    assert (await client.get("/v1/mentions", headers=ana)).json()["items"] == []


async def test_a_credit_is_a_mention_and_my_name_can_be_withdrawn(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings
) -> None:
    ana, bob = await sign_up("ana"), await sign_up("bob")
    photo = await _send(client, ana, _jpeg(), "image/jpeg")
    draft_id = str(uuid.uuid4())
    await _save(
        client, ana, draft_id, media=[{"upload_id": photo["id"]}], credits=[{"handle": "bob", "role": "à l'image"}]
    )
    await client.post(f"/v1/drafts/{draft_id}/publish", json={"key": "cle-son-6"}, headers=ana)
    await _tick(database, settings)
    content_id = (await client.get(f"/v1/drafts/{draft_id}", headers=ana)).json()["content_id"]

    mentions = (await client.get("/v1/mentions", headers=bob)).json()
    assert [(m["kind"], m["by_handle"], m["detail"], m["pending"]) for m in mentions["items"]] == [
        ("credit", "ana", "à l'image", True)
    ]
    out = await client.post("/v1/mentions/detach", json={"kind": "credit", "content_id": content_id}, headers=bob)
    assert out.status_code == 204
    assert (await client.get(f"/v1/contents/{content_id}", headers=bob)).json()["credits"] == []
    assert (await client.get("/v1/mentions", headers=bob)).json()["items"] == []


async def test_a_sound_reported_for_its_rights_is_cut_until_reviewed(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings, tmp_path: Path
) -> None:
    ana, bob, mod = await sign_up("ana"), await sign_up("bob"), await sign_up("mod")
    await _make_moderator(database, "mod")
    voice = await _send(client, ana, _tune(tmp_path / "voix.m4a", 330, seconds=8), "audio/mp4")
    origin = await _publish(
        client, database, settings, ana, [{"upload_id": voice["id"], "start": 0, "length": 6}], "cle-son-7"
    )
    sound_id = origin["sound"]["id"]

    assert (
        await client.post("/v1/reports", json={"kind": "sound", "target": sound_id, "reason": "rights"}, headers=ana)
    ).status_code == 403  # pas son propre son
    reported = await client.post(
        "/v1/reports",
        json={"kind": "sound", "target": sound_id, "reason": "rights", "details": "Un titre connu"},
        headers=bob,
    )
    assert reported.status_code == 201, reported.text
    # Coupé partout le temps de l'examen : plus de son ni de cachet, plus de page, plus de reprise.
    cut = (await client.get(f"/v1/contents/{origin['id']}", headers=bob)).json()
    assert cut["sound_url"] == "" and cut["sound"]["id"] == ""
    assert (await client.get(f"/v1/sounds/{sound_id}", headers=bob)).status_code == 404

    queue = (await client.get("/v1/moderation/queue", headers=mod)).json()
    assert [(c["target_kind"], c["target"], c["target_label"]) for c in queue] == [
        ("sound", sound_id, "♪ Son original")
    ]
    case = (await client.get(f"/v1/moderation/cases/sound/{sound_id}", headers=mod)).json()
    assert case["account"]["handle"] == "ana" and case["work"]["id"] == origin["id"]
    # Classé sans suite : le son revient sur ses œuvres.
    dismissed = await client.post(
        "/v1/moderation/decisions",
        json=_decision(
            "sound",
            sound_id,
            "dismiss",
            reason="rights",
            rule="",
            statement="Le morceau est bien de son autrice, rien à retirer.",
        ),
        headers=mod,
    )
    assert dismissed.status_code == 201, dismissed.text
    back = (await client.get(f"/v1/contents/{origin['id']}", headers=bob)).json()
    assert back["sound_url"] and back["sound"]["id"] == sound_id


async def test_open_sounds_are_listed_popular_first_and_searchable(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings, tmp_path: Path
) -> None:
    ana, bob, cleo = await sign_up("ana"), await sign_up("bob"), await sign_up("cleo")
    voice = await _send(client, ana, _tune(tmp_path / "voix.m4a", 330, seconds=8), "audio/mp4")
    rain = await _send(client, bob, _tune(tmp_path / "pluie.m4a", 500, seconds=8), "audio/mp4")
    first = await _publish(
        client,
        database,
        settings,
        ana,
        [{"upload_id": voice["id"], "start": 0, "length": 6}],
        "cle-son-9",
        sound_name="Matin",
    )
    await _publish(
        client,
        database,
        settings,
        bob,
        [{"upload_id": rain["id"], "start": 0, "length": 6}],
        "cle-son-10",
        sound_name="Pluie",
    )
    await _publish(
        client, database, settings, cleo, [{"sound_id": first["sound"]["id"], "start": 0, "length": 6}], "cle-son-11"
    )

    popular = (await client.get("/v1/sounds", headers=cleo)).json()
    assert [(s["name"], s["author_handle"], s["uses"]) for s in popular] == [("Matin", "ana", 1), ("Pluie", "bob", 0)]
    assert popular[0]["cover_url"] and 5 < popular[0]["duration"] < 7 and not popular[0]["is_track"]
    assert [s["name"] for s in (await client.get("/v1/sounds?sort=recents", headers=cleo)).json()] == ["Pluie", "Matin"]
    assert [s["name"] for s in (await client.get("/v1/sounds?q=%40bob", headers=cleo)).json()] == ["Pluie"]
    assert (await client.get("/v1/sounds?sort=abonnements", headers=cleo)).json() == []
    # Un son fermé n'est plus proposé.
    await client.patch(f"/v1/sounds/{first['sound']['id']}", json={"is_open": False}, headers=ana)
    assert [s["name"] for s in (await client.get("/v1/sounds", headers=cleo)).json()] == ["Pluie"]
    reused = (await client.get(f"/v1/contents/{first['id']}", headers=cleo)).json()
    assert reused["sound"]["cover_url"]


async def test_a_work_with_several_sounds_names_every_author_and_is_cut_if_one_is_reported(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings, tmp_path: Path
) -> None:
    ana, bob, cleo = await sign_up("ana"), await sign_up("bob"), await sign_up("cleo")
    voice = await _send(client, ana, _tune(tmp_path / "voix.m4a", 330, seconds=8), "audio/mp4")
    rain = await _send(client, bob, _tune(tmp_path / "pluie.m4a", 500, seconds=8), "audio/mp4")
    first = await _publish(
        client,
        database,
        settings,
        ana,
        [{"upload_id": voice["id"], "start": 0, "length": 6}],
        "cle-son-12",
        sound_name="Matin",
    )
    second = await _publish(
        client,
        database,
        settings,
        bob,
        [{"upload_id": rain["id"], "start": 0, "length": 6}],
        "cle-son-13",
        sound_name="Pluie",
    )
    both = await _publish(
        client,
        database,
        settings,
        cleo,
        [
            {"sound_id": first["sound"]["id"], "start": 0, "length": 3},
            {"sound_id": second["sound"]["id"], "start": 3, "length": 3},
        ],
        "cle-son-14",
    )
    # Chaque son garde le nom de son auteur sur l'œuvre, dans l'ordre où ils sont posés ; le premier fait le cachet.
    assert [(s["name"], s["author_handle"], s["is_original"]) for s in both["sounds"]] == [
        ("Matin", "ana", False),
        ("Pluie", "bob", False),
    ]
    assert both["sound"] == both["sounds"][0] and both["sound_url"]
    for who, name in ((ana, "Matin"), (bob, "Pluie")):
        items = (await client.get("/v1/mentions", headers=who)).json()["items"]
        assert [(m["kind"], m["by_handle"], m["detail"]) for m in items] == [("son", "cleo", name)]

    # Le second signalé pour ses droits : tout le mélange se tait le temps de l'examen.
    reported = await client.post(
        "/v1/reports", json={"kind": "sound", "target": second["sound"]["id"], "reason": "rights"}, headers=ana
    )
    assert reported.status_code == 201, reported.text
    cut = (await client.get(f"/v1/contents/{both['id']}", headers=ana)).json()
    assert cut["sound_url"] == "" and cut["sounds"] == [] and cut["sound"]["id"] == ""
    # L'œuvre d'Ana, qui ne porte que son son, n'est pas touchée.
    assert (await client.get(f"/v1/contents/{first['id']}", headers=bob)).json()["sound_url"]
