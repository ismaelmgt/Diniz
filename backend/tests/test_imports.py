"""Import d'une archive Instagram : lecture, liste d'attente, publication, doublons."""

import io
import json
import zipfile

from httpx import AsyncClient

from app.core.config import Settings
from app.modules.imports.instagram import suggested_title
from tests.conftest import SignUp, png_bytes


def _archive(nested: bool = True) -> bytes:
    """Archive au format de « Télécharger vos informations » (JSON), avec ses légendes mal encodées."""
    root = "instagram-lina-2026/" if nested else ""
    activity = root + ("your_instagram_activity/" if nested else "")
    posts = [
        {
            "media": [{"uri": "media/posts/202603/rivage.png", "creation_timestamp": 1772000000, "title": ""}],
            "title": "Rivage au crÃ©puscule\n#cinema #court",
            "creation_timestamp": 1772000000,
        },
        {
            "media": [
                {"uri": "media/posts/202604/a.png", "creation_timestamp": 1775000000, "title": "#mood"},
                {"uri": "media/posts/202604/b.heic", "creation_timestamp": 1775000000, "title": ""},
            ],
            "title": "",
            "creation_timestamp": 1775000000,
        },
    ]
    buffer = io.BytesIO()
    with zipfile.ZipFile(buffer, "w") as z:
        z.writestr(activity + "content/posts_1.json", json.dumps(posts))
        z.writestr(root + "media/posts/202603/rivage.png", png_bytes((200, 120, 40)))
        z.writestr(root + "media/posts/202604/a.png", png_bytes((10, 10, 90)))
        z.writestr(root + "media/posts/202604/b.heic", b"heic")
        z.writestr(root + "personal_information/personal_information.json", "{}")
    return buffer.getvalue()


async def _send(client: AsyncClient, headers: dict[str, str], data: bytes) -> dict[str, object]:
    response = await client.post(
        "/v1/me/imports/instagram", files={"file": ("instagram.zip", data, "application/zip")}, headers=headers
    )
    assert response.status_code == 200, response.text
    return dict(response.json())


async def test_import_lists_posts_then_publishes(client: AsyncClient, sign_up: SignUp) -> None:
    lina = await sign_up("lina")
    summary = await _send(client, lina, _archive())
    assert (summary["added"], summary["already_imported"], summary["unsupported"]) == (2, 0, 0)
    items = summary["items"]
    assert isinstance(items, list)
    titles = {i["suggested_title"] for i in items}
    assert "Rivage au crépuscule\n#cinema #court" in titles  # encodage d'Instagram réparé, texte entier
    assert "#mood" in titles  # carrousel : la légende du média sert de texte
    carousel = next(i for i in items if i["suggested_title"] == "#mood")
    assert len(carousel["gallery"]) == 1  # le HEIC du carrousel est ignoré, la photo reste

    rivage = next(i for i in items if i["suggested_title"].startswith("Rivage"))
    published = await client.post(
        "/v1/me/imports/instagram/publish",
        json={"choices": [{"item_id": rivage["id"], "domain": "cinema", "title": "Rivage"}]},
        headers=lina,
    )
    assert published.status_code == 200 and published.json() == {"published": 1}
    assert len((await client.get("/v1/me/imports/instagram/items", headers=lina)).json()) == 1
    works = (await client.get("/v1/creators/lina")).json()["works"]
    assert [w["content"]["title"] for w in works] == ["Rivage"]


async def test_reimport_skips_known_and_discard(client: AsyncClient, sign_up: SignUp) -> None:
    lina = await sign_up("lina")
    first = await _send(client, lina, _archive(nested=False))
    again = await _send(client, lina, _archive(nested=False))
    assert again["added"] == 0 and again["already_imported"] == 2
    items = first["items"]
    assert isinstance(items, list)
    for item in items:
        response = await client.delete(f"/v1/me/imports/instagram/items/{item['id']}", headers=lina)
        assert response.status_code == 204
    assert (await client.get("/v1/me/imports/instagram/items", headers=lina)).json() == []
    # Écartées : un nouvel envoi de l'archive les repropose (rien n'est publié sans accord).
    assert (await _send(client, lina, _archive(nested=False)))["added"] == 2


async def test_items_are_private_and_archive_checked(client: AsyncClient, sign_up: SignUp) -> None:
    lina, other = await sign_up("lina"), await sign_up("other")
    items = (await _send(client, lina, _archive()))["items"]
    assert isinstance(items, list)
    stolen = await client.post(
        "/v1/me/imports/instagram/publish",
        json={"choices": [{"item_id": items[0]["id"], "domain": "cinema", "title": "Volé"}]},
        headers=other,
    )
    assert stolen.status_code == 404
    bad = await client.post(
        "/v1/me/imports/instagram", files={"file": ("x.zip", b"pas un zip", "application/zip")}, headers=lina
    )
    assert bad.status_code == 422 and bad.json()["code"] == "archive_invalide"


def test_suggested_title() -> None:
    from datetime import UTC, datetime

    at = datetime(2023, 3, 12, tzinfo=UTC)
    assert suggested_title("Lumière d'hiver.\nsuite", at) == "Lumière d'hiver.\nsuite"
    assert suggested_title("", at) == "Publication du 12 mars 2023"
    assert suggested_title("", at, dated=False) == "Publication importée d'Instagram"
    assert len(suggested_title("x" * 3000, at)) == 2200


async def test_html_archive_uses_media_folders(client: AsyncClient, sign_up: SignUp) -> None:
    """Format HTML (choix par défaut d'Instagram) : pas de JSON, on prend les médias des publications."""
    lina = await sign_up("lina")
    buffer = io.BytesIO()
    with zipfile.ZipFile(buffer, "w") as z:
        z.writestr("your_instagram_activity/content/posts_1.html", "<html></html>")
        z.writestr("media/posts/202603/a.jpg", png_bytes((200, 120, 40)))
        z.writestr("media/reels/202604/b.mp4", b"\x00\x00\x00\x18ftypmp42")
        z.writestr("media/profile/202601/moi.jpg", png_bytes((1, 1, 1)))  # photo de profil : ignorée
    summary = await _send(client, lina, buffer.getvalue())
    assert summary["added"] == 2
    items = summary["items"]
    assert isinstance(items, list)
    assert all(i["suggested_title"] == "Publication importée d'Instagram" for i in items)


async def test_reimport_after_deleting_published_work(client: AsyncClient, sign_up: SignUp) -> None:
    lina = await sign_up("lina")
    items = (await _send(client, lina, _archive()))["items"]
    assert isinstance(items, list)
    choices = [{"item_id": i["id"], "domain": "cinema", "title": "Œuvre"} for i in items]
    await client.post("/v1/me/imports/instagram/publish", json={"choices": choices}, headers=lina)
    assert (await _send(client, lina, _archive()))["already_imported"] == 2  # publiées et toujours là
    works = (await client.get("/v1/creators/lina")).json()["works"]
    await client.delete(f"/v1/contents/{works[0]['content']['id']}", headers=lina)
    again = await _send(client, lina, _archive())
    assert again["added"] == 1 and again["already_imported"] == 1


INSTAGRAM_HTML = (
    '<html><head><style>.x{}</style></head><body><div class="_a705"><main class="_a706" role="m'
    'ain">\n<div class="pam _3-95 _2ph- _a6-g uiBoxWhite noborder"><h2 class="_3-95 _2pim _a6-h '
    '_a6-i">Coucher de soleil à Essaouira &#x1f305;\n#maroc</h2><div class="_3-95 _a6-p"><div><d'
    'iv><a target="_blank" href="media/posts/202306/a.jpg"><img src="media/posts/202306/a.jpg" '
    'class="_a6_o _3-96"/></a></div>\n<div><a href="media/posts/202306/b.jpg"><img src="media/po'
    'sts/202306/b.jpg"/></a></div></div></div>\n<div class="_3-94 _a6-o">juin 04, 2023 7:12 pm</'
    'div></div>\n<div class="pam _3-95 _2ph- _a6-g uiBoxWhite noborder"><div class="_3-95 _a6-p"'
    '><div><div><img src="media/posts/202401/c.jpg"/></div></div></div>\n<div class="_3-94 _a6-o'
    '">Jan 12, 2024, 9:00 AM</div></div>\n</main></div></body></html>'
)


async def test_html_pages_give_text_dates_and_carousels(client: AsyncClient, sign_up: SignUp) -> None:
    lina = await sign_up("lina")
    buffer = io.BytesIO()
    with zipfile.ZipFile(buffer, "w") as z:
        z.writestr("your_instagram_activity/content/posts_1.html", INSTAGRAM_HTML)
        for name, color in (
            ("202306/a.jpg", (200, 120, 40)),
            ("202306/b.jpg", (20, 30, 90)),
            ("202401/c.jpg", (9, 9, 9)),
        ):
            z.writestr(f"media/posts/{name}", png_bytes(color))
    summary = await _send(client, lina, buffer.getvalue())
    assert summary["added"] == 2
    items = summary["items"]
    assert isinstance(items, list)
    sunset = next(i for i in items if len(i["gallery"]) == 2)
    assert (
        sunset["suggested_title"].startswith("Coucher de soleil à Essaouira") and "#maroc" in sunset["suggested_title"]
    )
    assert sunset["taken_at"].startswith("2023-06-04")
    alone = next(i for i in items if len(i["gallery"]) == 1)
    assert alone["taken_at"].startswith("2024-01-12") and alone["suggested_title"] == "Publication du 12 janvier 2024"


async def test_recent_archive_layout_media_folder(client: AsyncClient, sign_up: SignUp) -> None:
    """Archives récentes : pages dans « media/ », photos dans « media/other/ », métadonnées à ignorer."""
    lina = await sign_up("lina")
    page = (
        '<main><div class="uiBoxWhite"><h2>Un texte</h2><div><img src="media/other/a.jpg"/>'
        "<table><tr><td>Latitude</td><td>30.4</td></tr></table></div><div>juin 21, 2026 2:12 pm</div></div>"
        '<div class="uiBoxWhite"><h2>Deux</h2><div><img src="media/posts/b.jpg"/></div>'
        "<div>sep 03, 2026 1:43 pm</div></div>"
        "</main>"
    )
    buffer = io.BytesIO()
    with zipfile.ZipFile(buffer, "w") as z:
        z.writestr("your_instagram_activity/media/posts_1.html", page)
        z.writestr("logged_information/past_instagram_insights/reels.html", "<main><img src='media/x/z.jpg'/></main>")
        z.writestr("media/other/a.jpg", png_bytes((1, 2, 3)))
        z.writestr("media/posts/b.jpg", png_bytes((4, 5, 6)))
    items = (await _send(client, lina, buffer.getvalue()))["items"]
    assert isinstance(items, list)
    assert sorted(i["suggested_title"] for i in items) == ["Deux", "Un texte"]


async def test_identical_copies_in_a_carousel_are_kept_once(client: AsyncClient, sign_up: SignUp) -> None:
    lina = await sign_up("lina")
    page = (
        '<main><div class="uiBoxWhite"><h2>Série</h2><div><img src="media/posts/a.jpg"/>'
        '<img src="media/posts/b.jpg"/><img src="media/posts/a-copie.jpg"/></div><div>juin 21, 2026 2:12 pm</div></div>'
        '<div class="uiBoxWhite"><h2>Autre</h2><div><img src="media/posts/c.jpg"/></div></div></main>'
    )
    buffer = io.BytesIO()
    with zipfile.ZipFile(buffer, "w") as z:
        z.writestr("your_instagram_activity/media/posts_1.html", page)
        z.writestr("media/posts/a.jpg", png_bytes((1, 2, 3)))
        z.writestr("media/posts/a-copie.jpg", png_bytes((1, 2, 3)))
        z.writestr("media/posts/b.jpg", png_bytes((4, 5, 6)))
        z.writestr("media/posts/c.jpg", png_bytes((7, 8, 9)))
    items = (await _send(client, lina, buffer.getvalue()))["items"]
    assert isinstance(items, list)
    serie = next(i for i in items if i["suggested_title"] == "Série")
    assert len(serie["gallery"]) == 2


async def test_import_postpones_what_exceeds_the_space(
    client: AsyncClient, sign_up: SignUp, settings: Settings
) -> None:
    lina = await sign_up("lina")
    # Rien ne passe aujourd'hui : les publications sont remises à plus tard, pas « ignorées ».
    settings.quota_daily_gb = 1 / 1024**3  # 1 octet
    summary = await _send(client, lina, _archive())
    assert (summary["added"], summary["unsupported"], summary["postponed"]) == (0, 0, 2)
    assert "en 24 heures" in str(summary["postponed_reason"])
    # Plus tard, le même envoi reprend tout.
    settings.quota_daily_gb = 2
    again = await _send(client, lina, _archive())
    assert (again["added"], again["postponed"], again["postponed_reason"]) == (2, 0, "")
