"""L'infini : le fil d'un artiste. Seul l'auteur continue son œuvre, avec autant de variantes qu'il veut."""

import uuid

from httpx import AsyncClient

from app.core.config import Settings
from app.core.db import Database
from app.modules.content.repository import ContentRepository
from app.modules.content.service import ContentService
from app.modules.echo.service import EchoService
from app.modules.saves.service import SaveService
from tests.conftest import SignUp, upload_image


async def _publish(client: AsyncClient, creator: dict[str, str], title: str, domain: str = "") -> str:
    response = await client.post(
        "/v1/contents",
        json={"title": title, "domain": domain, "media_id": await upload_image(client, creator)},
        headers=creator,
    )
    assert response.status_code == 201
    return str(response.json()["id"])


async def _continue(client: AsyncClient, who: dict[str, str], work: str, domain: str = "musique") -> str:
    response = await client.post(
        f"/v1/echo/{work}/replies",
        json={"media_id": await upload_image(client, who, (90, 20, 40)), "domain": domain},
        headers=who,
    )
    assert response.status_code == 201, response.text
    return str(response.json()["work"]["content"]["id"])


async def test_only_the_author_continues_and_may_open_several_paths(client: AsyncClient, sign_up: SignUp) -> None:
    ana, nora = await sign_up("ana"), await sign_up("nora")
    seuil = await _publish(client, ana, "Le seuil")

    # Personne d'autre ne continue l'œuvre d'un artiste : pas de cacophonie.
    refused = await client.post(
        f"/v1/echo/{seuil}/replies",
        json={"media_id": await upload_image(client, nora), "domain": "photo"},
        headers=nora,
    )
    assert refused.status_code == 403

    # Deux suites depuis la même œuvre : deux chemins, au choix de qui regarde.
    nuit = await _continue(client, ana, seuil, "musique")
    jour = await _continue(client, ana, seuil, "photo")
    view = (await client.get(f"/v1/echo/{seuil}", headers=nora)).json()
    assert view["mother"] == []
    assert [(r["id"], r["domain"]) for r in view["replies"]] == [(jour, "photo"), (nuit, "musique")]
    assert "stance" not in view and "stance" not in view["replies"][0]

    # Le signe ∞ ne paraît que sur une œuvre d'un fil (continuée, ou suite) ; les suites restent dans l'infini.
    assert (await client.get(f"/v1/contents/{seuil}", headers=nora)).json()["continued"] is True
    assert (await client.get(f"/v1/contents/{nuit}", headers=nora)).json()["continued"] is True
    seule = await _publish(client, nora, "Sans suite")
    assert (await client.get(f"/v1/contents/{seule}", headers=nora)).json()["continued"] is False
    feed = (await client.get("/v1/feed/recent", headers=nora)).json()
    assert [item["content"]["id"] for item in feed] == [seule, seuil]
    assert [w["content"]["id"] for w in (await client.get("/v1/creators/ana", headers=nora)).json()["works"]] == [seuil]


async def test_a_thread_goes_on_from_any_of_its_works(client: AsyncClient, sign_up: SignUp) -> None:
    ana = await sign_up("ana")
    seuil = await _publish(client, ana, "Le seuil")
    lettre = await _continue(client, ana, seuil, "ecriture")
    danse = await _continue(client, ana, lettre, "danse")

    view = (await client.get(f"/v1/echo/{lettre}", headers=ana)).json()
    assert [m["id"] for m in view["mother"]] == [seuil]
    assert [r["id"] for r in view["replies"]] == [danse]
    # L'infini ne montre que les œuvres de départ.
    assert [m["work"]["content"]["id"] for m in (await client.get("/v1/echo", headers=ana)).json()] == [seuil]


async def test_gallery_piles_up_each_thread(client: AsyncClient, sign_up: SignUp) -> None:
    ana, nora = await sign_up("ana"), await sign_up("nora")
    seuil = await _publish(client, ana, "Le seuil\nune danse", "danse")
    lettre = await _continue(client, ana, seuil, "ecriture")
    await _continue(client, ana, lettre, "cinema")
    await _continue(client, ana, seuil, "photo")
    await _publish(client, nora, "Sans suite")

    gallery = (await client.get("/v1/echo/gallery", headers=nora)).json()
    assert len(gallery) == 1
    pile = gallery[0]
    assert pile["card"]["id"] == seuil and pile["title"] == "Le seuil"
    assert pile["echoes"] == 3  # toutes les suites, variantes comprises
    assert pile["arts"] == ["danse", "photo"]  # la suite la plus récente de chaque niveau
    assert len(pile["under"]) == 2 and pile["aura"]["plus"] >= 0


async def test_profile_echoes_are_the_artist_threads(client: AsyncClient, sign_up: SignUp) -> None:
    ana, nora = await sign_up("ana"), await sign_up("nora")
    seuil = await _publish(client, ana, "Le seuil")
    await _publish(client, ana, "Sans suite")
    await _continue(client, ana, seuil)

    threads = (await client.get("/v1/creators/ana/echoes", headers=nora)).json()
    assert [(t["card"]["id"], t["echoes"]) for t in threads] == [(seuil, 1)]
    assert (await client.get("/v1/creators/nora/echoes", headers=ana)).json() == []


async def test_echo_saves_are_apart_and_private(client: AsyncClient, sign_up: SignUp) -> None:
    ana, nora = await sign_up("ana"), await sign_up("nora")
    seuil = await _publish(client, ana, "Le seuil")
    lettre = await _continue(client, ana, seuil)

    assert (await client.put(f"/v1/echo/{lettre}/save", headers=nora)).status_code == 204
    assert (await client.get(f"/v1/echo/{lettre}", headers=nora)).json()["saved"] is True
    assert [c["id"] for c in (await client.get("/v1/me/echo-saves", headers=nora)).json()] == [lettre]
    assert (await client.get("/v1/me/echo-saves", headers=ana)).json() == []
    # À part des œuvres enregistrées.
    assert (await client.get("/v1/me/saves/ids", headers=nora)).json() == []
    assert (await client.delete(f"/v1/echo/{lettre}/save", headers=nora)).status_code == 204
    assert (await client.get("/v1/me/echo-saves", headers=nora)).json() == []


async def test_deleting_a_work_keeps_its_continuations(client: AsyncClient, sign_up: SignUp) -> None:
    ana = await sign_up("ana")
    seuil = await _publish(client, ana, "Le seuil")
    lettre = await _continue(client, ana, seuil)
    await _continue(client, ana, lettre)

    assert (await client.delete(f"/v1/contents/{seuil}", headers=ana)).status_code == 204
    view = (await client.get(f"/v1/echo/{lettre}", headers=ana)).json()
    assert view["mother"] == [] and len(view["replies"]) == 1
    # Sans œuvre de départ, la suite qui en a une devient le départ du fil.
    assert [m["work"]["content"]["id"] for m in (await client.get("/v1/echo", headers=ana)).json()] == [lettre]


async def test_old_replies_by_others_become_ordinary_works(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings
) -> None:
    ana, nora = await sign_up("ana"), await sign_up("nora")
    seuil = await _publish(client, ana, "Le seuil")
    suite = await _continue(client, ana, seuil)
    ancienne = await _publish(client, nora, "Une ancienne réponse")
    async for session in database.session():
        await ContentRepository(session).add_reply(uuid.UUID(ancienne), uuid.UUID(seuil))
    assert [r["id"] for r in (await client.get(f"/v1/echo/{seuil}", headers=ana)).json()["replies"]] == [
        ancienne,
        suite,
    ]

    async for session in database.session():
        assert await ContentService.for_session(session, settings).detach_foreign_replies() == 1
    # Rien n'est effacé : elle revient dans l'atelier de son autrice ; le fil d'Ana garde sa suite.
    assert [r["id"] for r in (await client.get(f"/v1/echo/{seuil}", headers=ana)).json()["replies"]] == [suite]
    assert [w["content"]["id"] for w in (await client.get("/v1/creators/nora", headers=ana)).json()["works"]] == [
        ancienne
    ]


async def test_continuations_are_ranked_in_their_salon(client: AsyncClient, sign_up: SignUp) -> None:
    ana, nora = await sign_up("ana"), await sign_up("nora")
    seuil = await _publish(client, ana, "Le seuil", "photo")
    suite = await _continue(client, ana, seuil, "musique")

    # La suite proposée au salon Musique y est classée ; le fil Général, lui, ne montre que le départ.
    musique = (await client.get("/v1/salons/musique/library", headers=nora)).json()
    assert [item["content"]["id"] for item in musique] == [suite]
    assert [item["content"]["id"] for item in (await client.get("/v1/feed/recent", headers=nora)).json()] == [seuil]


async def test_salon_rankings(client: AsyncClient, sign_up: SignUp) -> None:
    ana, nora, iris, malik = await sign_up("ana"), await sign_up("nora"), await sign_up("iris"), await sign_up("malik")
    aimee = await _publish(client, ana, "Aimée", "photo")
    disputee = await _publish(client, ana, "Disputée", "photo")
    rejetee = await _publish(client, ana, "Rejetée", "photo")
    calme = await _publish(client, ana, "Calme", "photo")
    suite = await _continue(client, ana, calme, "photo")

    async def give(who: dict[str, str], work: str, points: int) -> None:
        response = await client.put(
            f"/v1/contents/{work}/aura/mine", json={"points": points, "watched_ratio": 1}, headers=who
        )
        assert response.status_code == 200, response.text

    await give(nora, aimee, 5)
    await give(iris, aimee, 4)
    await give(nora, disputee, 3)
    await give(iris, disputee, -3)
    # Un don négatif pèse selon l'ancrage de son donneur dans le salon : Malik y a déjà donné du positif.
    await give(malik, aimee, 3)
    await give(malik, rejetee, -5)

    async def ranking(sort: str) -> list[str]:
        items = (await client.get("/v1/salons/photo/library", params={"sort": sort}, headers=malik)).json()
        return [item["content"]["id"] for item in items]

    assert (await ranking("positive"))[0] == aimee
    assert set(await ranking("negative")) == {rejetee, disputee}
    assert (await ranking("votes"))[:2] == [aimee, disputee]
    assert await ranking("disputed") == [disputee]
    assert await ranking("threads") == [suite, calme]
    assert (await ranking("recent"))[0] == suite


async def test_thread_map_breadcrumb_and_richer_piles(client: AsyncClient, sign_up: SignUp) -> None:
    ana = await sign_up("ana")
    seuil = await _publish(client, ana, "Le seuil")
    nuit = await _continue(client, ana, seuil, "musique")
    jour = await _continue(client, ana, seuil, "photo")
    aube = await _continue(client, ana, nuit, "danse")

    tree = (await client.get(f"/v1/echo/{aube}/tree", headers=ana)).json()
    assert tree["root_id"] == seuil
    # L'ordre de lecture : chaque chemin jusqu'au bout, la variante la plus ancienne d'abord.
    assert [(n["card"]["id"], n["depth"], n["label"]) for n in tree["nodes"]] == [
        (seuil, 0, "Départ"),
        (nuit, 1, "Suite 1 · A"),
        (aube, 2, "Suite 2"),
        (jour, 1, "Suite 1 · B"),
    ]
    path = (await client.get(f"/v1/echo/{aube}", headers=ana)).json()["path"]
    assert [step["label"] for step in path] == ["Départ", "Suite 1 · A", "Suite 2"]

    pile = (await client.get("/v1/echo/gallery", headers=ana)).json()[0]
    assert (pile["echoes"], pile["branches"], pile["depth"]) == (3, 1, 2) and pile["last_at"]


async def test_a_continuation_is_a_work_like_any_other(client: AsyncClient, sign_up: SignUp) -> None:
    ana = await sign_up("ana")
    await sign_up("nora")
    seuil = await _publish(client, ana, "Le seuil")
    response = await client.post(
        f"/v1/echo/{seuil}/replies",
        json={
            "media_id": await upload_image(client, ana, (90, 20, 40)),
            "domain": "photo",
            "title": "  La nuit d'après\nsur la falaise  ",
            "credits": [{"handle": "nora", "role": "à la lumière"}],
        },
        headers=ana,
    )
    assert response.status_code == 201, response.text
    work = response.json()["work"]["content"]
    # Son texte et ses crédits, comme une publication : seul le texte reste facultatif.
    assert work["title"] == "La nuit d'après\nsur la falaise"
    assert [(c["handle"], c["role"]) for c in work["credits"]] == [("nora", "à la lumière")]


async def test_old_echo_saves_join_my_saved_works(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings
) -> None:
    ana, nora = await sign_up("ana"), await sign_up("nora")
    seuil = await _publish(client, ana, "Le seuil")
    suite = await _continue(client, ana, seuil)
    assert (await client.put(f"/v1/echo/{suite}/save", headers=nora)).status_code == 204

    async for session in database.session():
        assert (
            await EchoService.for_session(session, settings).hand_over_saves(SaveService.for_session(session, settings))
            == 1
        )
    # Une œuvre de l'infini s'enregistre comme toute œuvre : elle est dans « Tous mes enregistrements ».
    assert (await client.get("/v1/me/saves/ids", headers=nora)).json() == [suite]
    assert (await client.get("/v1/me/echo-saves", headers=nora)).json() == []


async def test_gallery_marks_the_threads_of_artists_i_follow(client: AsyncClient, sign_up: SignUp) -> None:
    ana, nora, iris = await sign_up("ana"), await sign_up("nora"), await sign_up("iris")
    await _continue(client, ana, await _publish(client, ana, "Le seuil"))
    await _continue(client, iris, await _publish(client, iris, "La rive"))
    assert (await client.put("/v1/creators/ana/following", headers=nora)).status_code == 200

    gallery = (await client.get("/v1/echo/gallery", headers=nora)).json()
    assert {(p["card"]["creator"]["handle"], p["following"]) for p in gallery} == {("ana", True), ("iris", False)}


async def test_a_thread_has_a_ceiling(client: AsyncClient, sign_up: SignUp, monkeypatch) -> None:  # type: ignore[no-untyped-def]
    """Le plafond d'un fil (10 suites par œuvre, 50 de profondeur, 200 œuvres), ici réduit pour l'essai."""
    monkeypatch.setattr("app.modules.content.service.INFINITE_MAX_SUITES", 2)
    monkeypatch.setattr("app.modules.content.service.INFINITE_MAX_DEPTH", 3)
    monkeypatch.setattr("app.modules.content.service.INFINITE_MAX_WORKS", 5)
    ana, nora = await sign_up("ana"), await sign_up("nora")
    seuil = await _publish(client, ana, "Le seuil")

    # Deux suites depuis la même œuvre, pas trois : l'auteur l'apprend avant d'essayer.
    first = await _continue(client, ana, seuil)
    other = await _continue(client, ana, seuil)
    view = (await client.get(f"/v1/echo/{seuil}", headers=ana)).json()
    assert "2 suites" in view["continue_block"]
    assert (await client.get(f"/v1/echo/{seuil}", headers=nora)).json()["continue_block"] == ""
    refused = await client.post(
        f"/v1/echo/{seuil}/replies", json={"media_id": await upload_image(client, ana), "domain": "photo"}, headers=ana
    )
    assert refused.status_code == 403 and "2 suites" in refused.json()["message"]

    # Trois œuvres d'affilée au plus : le départ, une suite, la suite de la suite.
    second = await _continue(client, ana, first)
    assert "profondeur" in (await client.get(f"/v1/echo/{second}", headers=ana)).json()["continue_block"]

    # Cinq œuvres par fil au plus : le départ et ses quatre suites, où qu'elles soient.
    await _continue(client, ana, first)
    full = (await client.get(f"/v1/echo/{other}", headers=ana)).json()["continue_block"]
    assert "5 œuvres" in full and "profondeur" not in full


async def test_pin_a_thread_at_the_top_of_the_infinite_tab(client: AsyncClient, sign_up: SignUp) -> None:
    ana = await sign_up("ana")
    seuil = await _publish(client, ana, "Le seuil")
    seul = await _publish(client, ana, "Sans suite")
    suite = await _continue(client, ana, seuil)

    # Un fil s'épingle par son œuvre de départ, une fois continuée ; ni une suite, ni une œuvre sans suite.
    assert (await client.put("/v1/me/pins/infinite", json={"work_ids": [suite]}, headers=ana)).status_code == 403
    assert (await client.put("/v1/me/pins/infinite", json={"work_ids": [seul]}, headers=ana)).status_code == 403
    pinned = await client.put("/v1/me/pins/infinite", json={"work_ids": [seuil]}, headers=ana)
    assert pinned.status_code == 200 and pinned.json()["pinned_threads"] == [seuil]
    profile = (await client.get("/v1/creators/ana", headers=ana)).json()
    assert profile["pinned_threads"] == [seuil] and profile["pinned_collabs"] == []

    # Une collaboration épinglée est une œuvre où l'on est crédité.
    assert (await client.put("/v1/me/pins/collab", json={"work_ids": [seul]}, headers=ana)).status_code == 403
    assert (await client.put("/v1/me/pins/other", json={"work_ids": []}, headers=ana)).status_code == 422
