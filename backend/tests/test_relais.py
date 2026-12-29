"""Le relais : je fais passer l'œuvre d'un autre dans le « Pour toi » de mes abonnés, « relayé par » moi ; l'aura que
donnent les comptes que je suis s'y voit de même (« X a donné de l'aura »)."""

from typing import Any

from httpx import AsyncClient

from app.core.config import Settings
from app.modules.feed.ranking import weave
from tests.conftest import SignUp, upload_image


async def _publish(client: AsyncClient, creator: dict[str, str], title: str) -> str:
    media_id = await upload_image(client, creator)
    response = await client.post(
        "/v1/contents", json={"domain": "photo", "title": title, "media_id": media_id}, headers=creator
    )
    assert response.status_code == 201, response.text
    return str(response.json()["id"])


async def _for_you(client: AsyncClient, who: dict[str, str]) -> dict[str, dict[str, Any]]:
    response = await client.get("/v1/feed/for-you", headers=who)
    assert response.status_code == 200, response.text
    return {i["content"]["title"]: i for i in response.json()}


def test_weave_slips_the_shared_works_in_every_fifth_place() -> None:
    assert weave(list("abcdefgh"), ["X", "Y"]) == list("abXcdefYgh")
    assert weave(["a"], ["X", "Y"]) == ["a", "X", "Y"]


async def test_relay_brings_a_work_to_my_followers_with_my_name(
    client: AsyncClient, sign_up: SignUp, settings: Settings
) -> None:
    settings.feed_exploration_share = 0.0
    settings.feed_new_creators_share = 0.0
    lina, sam, nora = await sign_up("lina"), await sign_up("sam"), await sign_up("nora")
    old = await _publish(client, nora, "Vieille")
    for k in range(3):
        await _publish(client, nora, f"Récente {k}")
    mine = await _publish(client, sam, "À Sam")
    # Seules les plus récentes sont candidates : « Vieille » n'entre dans le fil que par le relais.
    settings.feed_candidates = 3
    await client.put("/v1/creators/sam/following", headers=lina)
    assert "Vieille" not in await _for_you(client, lina)

    # On ne relaie que l'œuvre d'un autre.
    assert (await client.put(f"/v1/feed/relays/{mine}", headers=sam)).status_code == 403
    assert (await client.put(f"/v1/feed/relays/{old}")).status_code == 401
    for _ in range(2):  # relayer deux fois ne double rien
        assert (await client.put(f"/v1/feed/relays/{old}", headers=sam)).status_code == 204
    relays = (await client.get("/v1/feed/relays", headers=sam)).json()
    assert [r.replace("-", "") for r in relays] == [old.replace("-", "")]

    feed = await _for_you(client, lina)
    assert feed["Vieille"]["relayed_by"]["handle"] == "sam" and feed["Vieille"].get("aura_by") is None
    assert "relayée" in feed["Vieille"]["why"]
    assert all(i.get("relayed_by") is None for t, i in feed.items() if t != "Vieille")
    # Qui ne suit pas Sam ne voit pas son relais.
    assert "Vieille" not in await _for_you(client, await sign_up("tom"))

    # Plus relayée : elle repart.
    assert (await client.delete(f"/v1/feed/relays/{old}", headers=sam)).status_code == 204
    assert (await client.get("/v1/feed/relays", headers=sam)).json() == []
    assert "Vieille" not in await _for_you(client, lina)


async def test_aura_given_by_someone_i_follow_shows_on_the_work(client: AsyncClient, sign_up: SignUp) -> None:
    lina, sam, nora = await sign_up("lina"), await sign_up("sam"), await sign_up("nora")
    work = await _publish(client, nora, "Lumière")
    await client.put("/v1/creators/sam/following", headers=lina)
    given = await client.post(f"/v1/contents/{work}/aura", json={"points": 2, "watched_ratio": 1}, headers=sam)
    assert given.status_code == 200, given.text

    feed = await _for_you(client, lina)
    assert feed["Lumière"]["aura_by"]["handle"] == "sam" and feed["Lumière"].get("relayed_by") is None

    # Le relais l'emporte sur l'aura.
    await client.put(f"/v1/feed/relays/{work}", headers=sam)
    feed = await _for_you(client, lina)
    assert feed["Lumière"]["relayed_by"]["handle"] == "sam" and feed["Lumière"].get("aura_by") is None
