"""Statistiques du créateur : aura reçue et donnée, donateurs, métriques d'œuvre, export CSV."""

from datetime import UTC, datetime

from httpx import AsyncClient

from tests.conftest import SignUp, upload_image


async def _publish(client: AsyncClient, creator: dict[str, str], title: str) -> str:
    media_id = await upload_image(client, creator)
    response = await client.post(
        "/v1/contents", json={"domain": "cinema", "title": title, "media_id": media_id}, headers=creator
    )
    assert response.status_code == 201, response.text
    return str(response.json()["id"])


def _view(content_id: str, surface: str, ratio: float) -> dict[str, object]:
    return {
        "content_id": content_id,
        "surface": surface,
        "position": 0,
        "dwell_ms": 4000,
        "watched_ratio": ratio,
        "seen_at": datetime.now(UTC).isoformat(),
    }


async def test_overview_donors_and_work_metrics(client: AsyncClient, sign_up: SignUp) -> None:
    lina, fan, critic = await sign_up("lina"), await sign_up("fan"), await sign_up("critic")
    rivage = await _publish(client, lina, "Rivage")
    await client.put("/v1/creators/lina/following", headers=fan)
    await client.post(f"/v1/contents/{rivage}/aura", json={"points": 3, "watched_ratio": 1}, headers=fan)
    await client.post(f"/v1/contents/{rivage}/aura", json={"points": -1, "watched_ratio": 1}, headers=critic)
    views = [
        _view(rivage, "feed_recent", 1),
        _view(rivage, "feed_recent", 0.3),
        _view(rivage, "profile", 1),
        _view(rivage, "salon_library", 0.5),
    ]
    assert (await client.post("/v1/signals/views", json={"views": views}, headers=fan)).status_code == 202
    # Lina qui regarde sa propre œuvre ne compte pas dans ses vues.
    own = [_view(rivage, "profile", 1), _view(rivage, "feed_recent", 1)]
    assert (await client.post("/v1/signals/views", json={"views": own}, headers=lina)).status_code == 202

    stats = (await client.get("/v1/me/stats", headers=lina)).json()
    assert stats["followers_count"] == 1 and stats["donors_count"] == 2 and stats["views"] == 4
    assert stats["aura_received"] > 0 and stats["aura_negative"] <= 0 and stats["completion_rate"] == 0.5
    assert (await client.get("/v1/me/stats?period=all", headers=lina)).json()["has_trend"] is False

    fan_stats = (await client.get("/v1/me/stats?period=7d", headers=fan)).json()
    assert fan_stats["aura_given"] == 3 and fan_stats["creators_supported"] == 1

    donors = (await client.get("/v1/me/stats/donors", headers=lina)).json()
    assert [d["giver"]["handle"] for d in donors] == ["fan", "critic"]
    assert donors[0]["is_close"] is True and donors[1]["is_close"] is False and donors[1]["aura"] <= 0

    work = (await client.get(f"/v1/me/stats/works/{rivage}", headers=lina)).json()
    assert work["donors_count"] == 2 and work["views"] == 4
    assert work["sources"] == {"feed": 0.5, "salon": 0.25, "profile": 0.25}
    assert len((await client.get("/v1/me/stats/works", headers=lina)).json()) == 1


async def test_work_metrics_are_owner_only(client: AsyncClient, sign_up: SignUp) -> None:
    lina, other = await sign_up("lina"), await sign_up("other")
    rivage = await _publish(client, lina, "Rivage")
    assert (await client.get(f"/v1/me/stats/works/{rivage}", headers=other)).status_code == 404
    assert (await client.get("/v1/me/stats")).status_code == 401


async def test_export_csv(client: AsyncClient, sign_up: SignUp) -> None:
    lina, fan = await sign_up("lina"), await sign_up("fan")
    rivage = await _publish(client, lina, "Rivage")
    await client.post(f"/v1/contents/{rivage}/aura", json={"points": 2, "watched_ratio": 1}, headers=fan)
    response = await client.get("/v1/me/stats/export.csv", headers=lina)
    assert response.status_code == 200 and response.headers["content-type"].startswith("text/csv")
    text = response.content.decode("utf-8-sig")
    assert "Dons reçus" in text and "fan;Rivage;2.0" in text and "Œuvres" in text
