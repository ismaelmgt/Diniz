"""Activité : aura regroupée, défis, demandes, réglages, lu / non lu, et ce qui n'existe pas."""

from httpx import AsyncClient

from tests.conftest import SignUp, upload_image


async def _publish(client: AsyncClient, creator: dict[str, str], title: str) -> str:
    media_id = await upload_image(client, creator)
    response = await client.post(
        "/v1/contents", json={"domain": "cinema", "title": title, "media_id": media_id}, headers=creator
    )
    assert response.status_code == 201, response.text
    return str(response.json()["id"])


# L'app qui sait lire les types d'activité les plus récents (voir `SINCE` dans le service).
V2 = {"X-Diniz-Activity": "2"}


async def _activity(client: AsyncClient, who: dict[str, str]) -> list[dict[str, object]]:
    return list((await client.get("/v1/me/notifications", headers=who)).json())


async def test_aura_is_grouped_per_work(client: AsyncClient, sign_up: SignUp) -> None:
    lina, sami, lou = await sign_up("lina"), await sign_up("sami"), await sign_up("lou")
    rivage = await _publish(client, lina, "Rivage")
    for fan in (sami, lou, sami):
        await client.post(f"/v1/contents/{rivage}/aura", json={"points": 1, "watched_ratio": 1}, headers=fan)
    aura = [n for n in await _activity(client, lina) if n["kind"] == "aura_received"]
    assert len(aura) == 1
    assert aura[0]["actor_handle"] == "sami" and aura[0]["others_count"] == 1 and aura[0]["title"] == "Rivage"
    assert (await client.get("/v1/me/notifications/status", headers=lina)).json() == {"has_unread": True}
    assert (await client.post("/v1/me/notifications/read", headers=lina)).status_code == 204
    assert (await client.get("/v1/me/notifications/status", headers=lina)).json() == {"has_unread": False}


async def test_negative_aura_off_by_default(client: AsyncClient, sign_up: SignUp) -> None:
    lina, critic = await sign_up("lina"), await sign_up("critic")
    rivage = await _publish(client, lina, "Rivage")
    await client.post(f"/v1/contents/{rivage}/aura", json={"points": -1, "watched_ratio": 1}, headers=critic)
    assert not [n for n in await _activity(client, lina) if n["kind"] == "aura_negative"]


async def test_challenge_and_follow_request(client: AsyncClient, sign_up: SignUp) -> None:
    lina, lou = await sign_up("lina"), await sign_up("lou")
    await client.post(
        "/v1/battles",
        json={"domain": "cinema", "theme": "Nuit urbaine", "duration_hours": 24, "invitees": ["lina"]},
        headers=lou,
    )
    await client.put("/v1/me/privacy", json={"is_private": True}, headers=lina)
    await client.put("/v1/creators/lina/following", headers=lou)
    await client.put("/v1/creators/lina/following", headers=lou)  # une seule ligne même si on insiste
    kinds = [n["kind"] for n in await _activity(client, lina)]
    assert kinds.count("challenge") == 1 and kinds.count("follow_request") == 1
    # Acceptée, refusée ou retirée : la demande quitte l'activité.
    assert (await client.put("/v1/me/follow-requests/lou", headers=lina)).status_code == 204
    assert not [n for n in await _activity(client, lina) if n["kind"] == "follow_request"]
    nora = await sign_up("nora")
    await client.put("/v1/creators/lina/following", headers=nora)
    assert (await client.delete("/v1/me/follow-requests/nora", headers=lina)).status_code == 204
    await client.put("/v1/creators/lina/following", headers=nora)
    await client.delete("/v1/creators/lina/following", headers=nora)
    assert not [n for n in await _activity(client, lina) if n["kind"] == "follow_request"]
    # Un abonnement à un profil public ne notifie rien : le nombre d'abonnés reste privé.
    await client.put("/v1/creators/lou/following", headers=lina)
    assert not await _activity(client, lou)


async def test_the_requester_learns_that_the_request_was_accepted(client: AsyncClient, sign_up: SignUp) -> None:
    lina, lou, nora, sami = await sign_up("lina"), await sign_up("lou"), await sign_up("nora"), await sign_up("sami")
    await client.put("/v1/me/privacy", json={"is_private": True}, headers=lina)
    for fan in (lou, nora, sami):
        await client.put("/v1/creators/lina/following", headers=fan)
    # Refusée : le demandeur n'en sait rien.
    assert (await client.delete("/v1/me/follow-requests/nora", headers=lina)).status_code == 204
    assert not await _activity(client, {**nora, **V2})
    # Acceptée : une ligne au demandeur, au nom de qui a accepté.
    assert (await client.put("/v1/me/follow-requests/lou", headers=lina)).status_code == 204
    [line] = await _activity(client, {**lou, **V2})
    assert (line["kind"], line["actor_handle"], line["unread"]) == ("follow_accepted", "lina", True)
    assert (await client.get("/v1/me/notifications/status", headers={**lou, **V2})).json() == {"has_unread": True}
    # L'iPhone 1.1 (sans en-tête) lit les types comme une liste fermée : il ne la voit pas, ni son point sur la cloche ;
    # ouvrir son activité la compte comme vue (la pastille de l'icône ne la garde pas pour toujours).
    assert (await client.get("/v1/me/notifications/status", headers=lou)).json() == {"has_unread": False}
    assert not await _activity(client, lou)
    [line] = await _activity(client, {**lou, **V2})
    assert (line["kind"], line["unread"]) == ("follow_accepted", False)
    # Repasser en public accepte le reste : chacun l'apprend une fois.
    await client.put("/v1/me/privacy", json={"is_private": False}, headers=lina)
    assert [n["kind"] for n in await _activity(client, {**sami, **V2})] == ["follow_accepted"]
    assert len(await _activity(client, {**lou, **V2})) == 1


async def test_an_accepted_request_follows_the_follow_request_setting(client: AsyncClient, sign_up: SignUp) -> None:
    lina, lou = await sign_up("lina"), await sign_up("lou")
    settings = (await client.get("/v1/me/notification-settings", headers=lou)).json()
    settings["follow_request"] = False
    await client.put("/v1/me/notification-settings", json=settings, headers=lou)
    await client.put("/v1/me/privacy", json={"is_private": True}, headers=lina)
    await client.put("/v1/creators/lina/following", headers=lou)
    await client.put("/v1/me/follow-requests/lou", headers=lina)
    assert not await _activity(client, {**lou, **V2})


async def test_settings_defaults_and_new_work_opt_in(client: AsyncClient, sign_up: SignUp) -> None:
    lina, fan = await sign_up("lina"), await sign_up("fan")
    settings = (await client.get("/v1/me/notification-settings", headers=fan)).json()
    assert settings["aura_received"] is True and settings["new_work"] is False and settings["aura_negative"] is False
    await client.put("/v1/creators/lina/following", headers=fan)
    await _publish(client, lina, "Avant")
    assert not await _activity(client, fan)
    settings["new_work"] = True
    assert (await client.put("/v1/me/notification-settings", json=settings, headers=fan)).json()["new_work"] is True
    await _publish(client, lina, "Après")
    lines = await _activity(client, fan)
    assert [(n["kind"], n["title"]) for n in lines] == [("new_work", "Après")]


async def test_a_line_can_be_wiped_from_my_activity(client: AsyncClient, sign_up: SignUp) -> None:
    lina, lou = await sign_up("lina"), await sign_up("lou")
    await client.put("/v1/me/privacy", json={"is_private": True}, headers=lina)
    await client.put("/v1/creators/lina/following", headers=lou)
    [line] = [n for n in await _activity(client, lina) if n["kind"] == "follow_request"]
    # Celle d'un autre compte ne bouge pas ; un identifiant inconnu ou mal formé ne fait rien non plus.
    for who, target in ((lou, line["id"]), (lina, "0" * 32), (lina, "pas-un-id")):
        assert (await client.delete(f"/v1/me/notifications/{target}", headers=who)).status_code == 204
    assert [n["id"] for n in await _activity(client, lina) if n["kind"] == "follow_request"] == [line["id"]]
    assert (await client.delete(f"/v1/me/notifications/{line['id']}", headers=lina)).status_code == 204
    assert not [n for n in await _activity(client, lina) if n["kind"] == "follow_request"]
    # Effacée deux fois : toujours sans erreur.
    assert (await client.delete(f"/v1/me/notifications/{line['id']}", headers=lina)).status_code == 204
