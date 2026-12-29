from datetime import UTC, datetime

from httpx import AsyncClient

from tests.conftest import SignUp


def _view(content_id: str, dwell_ms: int, ratio: float = 0.5) -> dict[str, object]:
    return {
        "content_id": content_id,
        "surface": "feed_recent",
        "position": 0,
        "dwell_ms": dwell_ms,
        "watched_ratio": ratio,
        "seen_at": datetime.now(UTC).isoformat(),
    }


async def test_views_are_recorded_with_or_without_an_account(client: AsyncClient, sign_up: SignUp) -> None:
    viewer = await sign_up("spectatrice")
    cid = "00000000-0000-0000-0000-000000000001"
    body = {"views": [_view(cid, 4200, 1.0), _view(cid, 120)]}
    signed = await client.post("/v1/signals/views", json=body, headers=viewer)
    assert signed.status_code == 202 and signed.json()["accepted"] == 1  # le simple défilement est ignoré
    anonymous = await client.post("/v1/signals/views", json={"views": [_view(cid, 900)]})
    assert anonymous.status_code == 202 and anonymous.json()["accepted"] == 1


async def test_views_are_validated(client: AsyncClient) -> None:
    cid = "00000000-0000-0000-0000-000000000001"
    bad_ratio = await client.post("/v1/signals/views", json={"views": [_view(cid, 900, 1.5)]})
    assert bad_ratio.status_code == 422
    too_many = await client.post("/v1/signals/views", json={"views": [_view(cid, 900)] * 101})
    assert too_many.status_code == 422
