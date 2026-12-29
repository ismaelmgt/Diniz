"""Freins contre les abus : actions répétées par compte, espace de stockage, et ce qui reste public d'un compte privé
(ses participations aux battles)."""

from pathlib import Path

import pytest
from httpx import AsyncClient

from app.core.config import Settings
from app.modules.music.providers import MusicProviders
from tests.conftest import SignUp, png_bytes, upload_image
from tests.test_battles import _challenge, _enter, _respond


async def test_following_too_fast_slows_down(client: AsyncClient, sign_up: SignUp) -> None:
    fan = await sign_up("fan")
    await sign_up("artiste")
    # 100 abonnements par heure : le 101e attend (ici, le même compte suivi encore et encore).
    codes = [(await client.put("/v1/creators/artiste/following", headers=fan)).status_code for _ in range(101)]
    assert codes[:100] == [200] * 100
    assert codes[100] == 429
    refused = await client.put("/v1/creators/artiste/following", headers=fan)
    assert refused.json()["message"] == "Doucement : réessaie dans quelques minutes."


async def test_reports_are_limited_per_account(client: AsyncClient, sign_up: SignUp) -> None:
    lina, sami = await sign_up("lina"), await sign_up("sami")
    work = (
        await client.post(
            "/v1/contents", json={"title": "Œuvre", "media_id": await upload_image(client, sami)}, headers=sami
        )
    ).json()
    codes = [
        (
            await client.post(
                "/v1/reports", json={"kind": "work", "target": work["id"], "reason": "spam"}, headers=lina
            )
        ).status_code
        for _ in range(21)
    ]
    assert 429 not in codes[:20] and codes[20] == 429


async def test_storage_quota_per_account(client: AsyncClient, sign_up: SignUp, settings: Settings) -> None:
    lina = await sign_up("lina")
    first = await client.post("/v1/media", files={"file": ("a.png", png_bytes((1, 2, 3)), "image/png")}, headers=lina)
    assert first.status_code == 201
    # Un espace réduit à presque rien : le fichier suivant ne passe plus, avec un message clair.
    settings.quota_total_gb = 1 / 1024**3  # 1 octet
    refused = await client.post("/v1/media", files={"file": ("b.png", png_bytes((4, 5, 6)), "image/png")}, headers=lina)
    assert refused.status_code == 413 and "Ton espace est plein" in refused.json()["message"]
    declared = await client.post(
        "/v1/uploads", json={"mime": "video/mp4", "size": 1_000_000, "sha256": "0" * 64}, headers=lina
    )
    assert declared.status_code == 413
    # Puis la limite par 24 h.
    settings.quota_total_gb = 5
    settings.quota_daily_gb = 1 / 1024**3
    daily = await client.post("/v1/media", files={"file": ("c.png", png_bytes((7, 8, 9)), "image/png")}, headers=lina)
    assert daily.status_code == 413 and "en 24 heures" in daily.json()["message"]


async def test_a_private_account_battle_entry_stays_public(client: AsyncClient, sign_up: SignUp) -> None:
    nadia, karim, noa = await sign_up("nadia"), await sign_up("karim"), await sign_up("noa")
    battle = await _challenge(client, nadia, ["karim"])
    await _respond(client, karim, battle["id"])
    await client.put("/v1/me/privacy", json={"is_private": True}, headers=nadia)
    await _enter(client, nadia, battle["id"], "Aube")
    feed = (await client.get("/v1/feed/recent", headers=noa)).json()
    assert any(item["content"]["title"] == "Aube" for item in feed)


@pytest.mark.parametrize("url", ["file:///etc/passwd", "ftp://exemple.org/son.mp3", "gopher://x"])
def test_music_download_refuses_anything_but_the_web(url: str, tmp_path: Path) -> None:
    providers = MusicProviders("https://api.openverse.org", "https://archive.org", 1.0)
    with pytest.raises(ValueError):
        providers._save(url, tmp_path / "son.mp3")
