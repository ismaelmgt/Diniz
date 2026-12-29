"""Les trois fils : Pour toi (classé par ce que je dis moi-même), Abonnements (ce que je n'ai pas vu d'abord), Récent
(le même pour tous) ; chaque œuvre dit pourquoi elle est là, et chaque œuvre servie est notée au journal."""

from datetime import UTC, datetime
from typing import Any

from httpx import AsyncClient
from sqlalchemy import select

from app.core.config import Settings
from app.core.db import Database
from app.modules.feed.models import FeedServing
from app.modules.feed.service import RECENT_WHY, FeedService
from tests.conftest import SignUp, upload_image


async def _publish(client: AsyncClient, creator: dict[str, str], title: str, domain: str = "photo") -> str:
    media_id = await upload_image(client, creator)
    response = await client.post(
        "/v1/contents", json={"domain": domain, "title": title, "media_id": media_id}, headers=creator
    )
    assert response.status_code == 201, response.text
    return str(response.json()["id"])


async def _feed(client: AsyncClient, path: str, who: dict[str, str] | None = None) -> list[dict[str, Any]]:
    response = await client.get(f"/v1/feed/{path}", headers=who or {})
    assert response.status_code == 200, response.text
    return list(response.json())


def _titles(feed: list[dict[str, Any]]) -> list[str]:
    return [i["content"]["title"] for i in feed]


def _ranked_only(settings: Settings) -> None:
    """Sans les parts tirées au hasard ou garanties : on regarde le classement seul."""
    settings.feed_exploration_share = 0.0
    settings.feed_new_creators_share = 0.0


async def test_for_you_puts_what_i_react_to_first_and_says_why(
    client: AsyncClient, sign_up: SignUp, settings: Settings
) -> None:
    _ranked_only(settings)
    lina, sam, nora = await sign_up("lina"), await sign_up("sam"), await sign_up("nora")
    bruit = await _publish(client, sam, "Bruit", "musique")
    await _publish(client, nora, "Cascade", "photo")
    await _publish(client, sam, "Écho du port", "musique")
    assert (await client.get("/v1/feed/for-you")).status_code == 401

    # Lina réagit à une œuvre de Sam, même en contestant : réagir en + ou en − compte pareil.
    gift = await client.post(f"/v1/contents/{bruit}/aura", json={"points": -3, "watched_ratio": 1}, headers=lina)
    assert gift.status_code in (200, 201), gift.text
    feed = await _feed(client, "for-you", lina)
    assert _titles(feed) == ["Écho du port", "Cascade"]  # l'œuvre à laquelle elle a déjà donné ne revient pas
    assert feed[0]["why"].startswith("Classée pour toi : tu as déjà donné de l'aura aux œuvres de @sam.")
    # Ses propres œuvres n'y sont jamais.
    assert all(i["creator"]["handle"] != "sam" for i in await _feed(client, "for-you", sam))


async def test_not_for_me_pushes_the_artist_down(client: AsyncClient, sign_up: SignUp, settings: Settings) -> None:
    _ranked_only(settings)
    lina, sam, nora = await sign_up("lina"), await sign_up("sam"), await sign_up("nora")
    fracas = await _publish(client, sam, "Fracas", "musique")
    await _publish(client, nora, "Brume", "photo")
    await _publish(client, sam, "Tonnerre", "danse")
    assert (await client.put(f"/v1/feed/hidden/{fracas}", headers=lina)).status_code == 204
    assert _titles(await _feed(client, "for-you", lina)) == ["Brume", "Tonnerre"]


async def test_a_work_seen_comes_back_only_after_the_new_ones(
    client: AsyncClient, sign_up: SignUp, settings: Settings
) -> None:
    _ranked_only(settings)
    lina, sam, nora = await sign_up("lina"), await sign_up("sam"), await sign_up("nora")
    vue = await _publish(client, sam, "Déjà vue", "photo")
    await _publish(client, nora, "Nouvelle", "musique")
    await client.post("/v1/signals/views", json={"views": [_view(vue)]}, headers=lina)
    feed = await _feed(client, "for-you", lina)
    assert _titles(feed) == ["Nouvelle", "Déjà vue"]
    assert feed[1]["why"].startswith("Tu l'as déjà vue : elle revient")


async def test_beginners_get_their_guaranteed_place(client: AsyncClient, sign_up: SignUp, settings: Settings) -> None:
    settings.feed_exploration_share = 0.0
    settings.feed_new_creators_share = 1.0
    lina, sam = await sign_up("lina"), await sign_up("sam")
    await _publish(client, sam, "Premier pas", "danse")
    feed = await _feed(client, "for-you", lina)
    # Sans aura, Sam est au premier palier : la place garantie aux débutants lui revient.
    assert feed[0]["why"].startswith("Nouveau créateur")


async def test_following_shows_what_i_have_not_seen_first(client: AsyncClient, sign_up: SignUp) -> None:
    lina, sam, nora = await sign_up("lina"), await sign_up("sam"), await sign_up("nora")
    await _publish(client, sam, "Aube")
    crepuscule = await _publish(client, sam, "Crépuscule")
    await _publish(client, nora, "Pas suivie")
    assert await _feed(client, "following", lina) == []  # elle ne suit personne
    assert (await client.put("/v1/creators/sam/following", headers=lina)).status_code in (200, 201, 204)
    await client.post("/v1/signals/views", json={"views": [_view(crepuscule)]}, headers=lina)

    feed = await _feed(client, "following", lina)
    assert _titles(feed) == ["Aube", "Crépuscule"]  # rien d'un artiste qu'elle ne suit pas
    assert feed[0]["why"].startswith("Tu suis @sam.")
    assert feed[1]["why"].startswith("Tu l'as déjà vue : elle passe après")


async def test_recent_is_the_same_for_everyone(client: AsyncClient, sign_up: SignUp) -> None:
    lina, tom, sam, nora = await sign_up("lina"), await sign_up("tom"), await sign_up("sam"), await sign_up("nora")
    await _publish(client, nora, "Ancienne")
    await _publish(client, sam, "Deux")
    await _publish(client, sam, "Trois")
    # Jamais deux œuvres du même artiste d'affilée : « Ancienne » remonte d'un cran.
    for who in (lina, tom, None):
        feed = await _feed(client, "recent", who)
        assert _titles(feed) == ["Trois", "Ancienne", "Deux"]
        assert {i["why"] for i in feed} == {RECENT_WHY}


async def test_public_aura_moves_a_work_up_in_recent(client: AsyncClient, sign_up: SignUp) -> None:
    lina, sam, nora = await sign_up("lina"), await sign_up("sam"), await sign_up("nora")
    plus_tot = await _publish(client, nora, "Plus tôt")
    await _publish(client, sam, "Plus tard")
    assert _titles(await _feed(client, "recent")) == ["Plus tard", "Plus tôt"]
    await client.post(f"/v1/contents/{plus_tot}/aura", json={"points": 3, "watched_ratio": 1}, headers=lina)
    assert _titles(await _feed(client, "recent")) == ["Plus tôt", "Plus tard"]


async def test_each_served_work_is_written_down_then_forgotten(
    client: AsyncClient, sign_up: SignUp, settings: Settings, database: Database
) -> None:
    _ranked_only(settings)
    lina, sam, nora = await sign_up("lina"), await sign_up("sam"), await sign_up("nora")
    await _publish(client, sam, "Un")
    await _publish(client, nora, "Deux", "musique")
    await _feed(client, "for-you", lina)
    await _feed(client, "recent", lina)
    await _feed(client, "recent")  # sans compte : rien n'est noté

    async for session in database.session():
        rows = list((await session.scalars(select(FeedServing))).all())
        assert {(r.mode, r.slot, r.ranker) for r in rows} == {
            ("pour_toi", "classee", "formule"),
            ("recent", "recent", "recent"),
        }
        assert sorted(r.position for r in rows if r.mode == "pour_toi") == [0, 1]
        assert len({r.account_id for r in rows}) == 1

        await FeedService.for_session(session, settings).forget(rows[0].account_id)
        assert list((await session.scalars(select(FeedServing))).all()) == []


async def test_my_following_list_is_mine_alone(client: AsyncClient, sign_up: SignUp) -> None:
    lina, sam = await sign_up("lina"), await sign_up("sam")
    await sign_up("nora")
    assert (await client.get("/v1/me/following")).status_code == 401
    await client.put("/v1/creators/sam/following", headers=lina)
    await client.put("/v1/creators/nora/following", headers=lina)
    following = (await client.get("/v1/me/following", headers=lina)).json()
    assert [f["account"]["handle"] for f in following] == ["nora", "sam"]  # le plus récent d'abord
    assert (await client.get("/v1/me/following", headers=sam)).json() == []
    await client.delete("/v1/creators/nora/following", headers=lina)
    assert [f["account"]["handle"] for f in (await client.get("/v1/me/following", headers=lina)).json()] == ["sam"]


def _view(content_id: str) -> dict[str, object]:
    return {
        "content_id": content_id,
        "surface": "feed_for_you",
        "position": 0,
        "dwell_ms": 2000,
        "watched_ratio": 1.0,
        "seen_at": datetime.now(UTC).isoformat(),
    }
