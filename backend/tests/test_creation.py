"""La nouvelle création : la forme « Un texte », redresser une œuvre photographiée, « La remixer »."""

import io
import uuid
from pathlib import Path
from typing import Any

from httpx import AsyncClient
from PIL import Image, ImageDraw, ImageStat

from app.core.config import Settings
from app.core.db import Database
from tests.conftest import SignUp, pixel
from tests.test_drafts import _jpeg, _save, _send, _tick
from tests.test_sound_mixer import _tone

PAGE = {
    "layout": "page",
    "paper": "#1e2a44",
    "heading": "Ce que la mer rend",
    "body": "Elle rend les noms\nqu'on lui a confiés l'été,\nun à un, lavés.",
}


async def _publish(
    client: AsyncClient, who: dict[str, str], database: Database, settings: Settings, **fields: object
) -> dict[str, Any]:
    draft_id = str(uuid.uuid4())
    draft = await _save(client, who, draft_id, **fields)
    published = await client.post(f"/v1/drafts/{draft_id}/publish", json={"key": f"cle-{draft_id[:8]}"}, headers=who)
    assert published.status_code == 200, published.text
    await _tick(database, settings)
    final = (await client.get(f"/v1/drafts/{draft_id}", headers=who)).json()
    assert final["state"] == "publie", final.get("failure")
    return {"draft": draft, "work": (await client.get(f"/v1/contents/{final['content_id']}", headers=who)).json()}


def _stored(settings: Settings, url: str) -> Image.Image:
    with Image.open(Path(settings.media_dir) / url.rsplit("/", 1)[1]) as image:
        return image.convert("RGB")


async def test_a_text_page_stays_real_text_with_a_cover(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings
) -> None:
    ana = await sign_up("ana")
    done = await _publish(client, ana, database, settings, text="Pour Lina", page=PAGE, remix_open=True)
    assert done["draft"]["page"]["paper"] == "#1E2A44" and done["draft"]["remix_open"] is True

    work = done["work"]
    # La page part telle quelle : l'app la dessine en vrai texte. Le média n'en est que la couverture, au papier choisi.
    assert work["page"] == {**PAGE, "paper": "#1E2A44"} and work["remix_open"] is True
    assert (work["media"]["width"], work["media"]["height"]) == (1080, 1350) and len(work["gallery"]) == 1
    cover = _stored(settings, work["media"]["url"])
    assert max(abs(a - b) for a, b in zip(pixel(cover, (8, 8)), (30, 42, 68), strict=True)) < 6

    # Une œuvre ordinaire n'a ni page ni remix ouvert.
    photo = await _send(client, ana, _jpeg(), "image/jpeg")
    plain = (await _publish(client, ana, database, settings, media=[{"upload_id": photo["id"]}]))["work"]
    # Ouverte au remix par défaut (décision : ouvert, l'artiste peut fermer).
    assert plain["page"] is None and plain["remix_open"] is True


async def test_a_text_can_carry_a_sound(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings, tmp_path: Path
) -> None:
    """Un son peut accompagner un texte : il est joué pendant qu'on le lit ; le texte reste en vraies pages."""
    ana = await sign_up("ana")
    tone = _tone(tmp_path / "la.m4a", 440, 3)
    sound = await _send(client, ana, tone.read_bytes(), "audio/mp4")
    done = await _publish(client, ana, database, settings, text="Marée", page=PAGE, sound_upload_id=sound["id"])
    work = done["work"]
    assert work["page"]["heading"] == PAGE["heading"] and len(work["gallery"]) == 1
    assert work["sound_url"]

    # Mais toujours ni photo ni vidéo, même posée par un montage.
    photo = await _send(client, ana, _jpeg(), "image/jpeg")
    draft_id = str(uuid.uuid4())
    montage = {"clips": [{"upload_id": photo["id"]}]}
    await _save(client, ana, draft_id, page=PAGE, montage=montage)
    refused = await client.post(f"/v1/drafts/{draft_id}/publish", json={"key": "cle-page-montage"}, headers=ana)
    assert refused.status_code == 422 and "pages seules" in refused.json()["message"]


async def test_a_text_page_is_alone_and_written(client: AsyncClient, sign_up: SignUp) -> None:
    ana = await sign_up("ana")
    photo = await _send(client, ana, _jpeg(), "image/jpeg")
    draft_id = str(uuid.uuid4())
    await _save(client, ana, draft_id, page=PAGE, media=[{"upload_id": photo["id"]}])
    refused = await client.post(f"/v1/drafts/{draft_id}/publish", json={"key": "cle-page-photo"}, headers=ana)
    assert refused.status_code == 422 and "pages seules" in refused.json()["message"]

    body = {"version": 0, "text": "", "salon": "", "media": [], "page": {**PAGE, "heading": " ", "body": ""}}
    assert (await client.put(f"/v1/drafts/{uuid.uuid4()}", json=body, headers=ana)).status_code == 422
    unknown = {**body, "page": {**PAGE, "paper": "#123456"}}
    assert (await client.put(f"/v1/drafts/{uuid.uuid4()}", json=unknown, headers=ana)).status_code == 422


def _photographed_canvas() -> bytes:
    """Une toile blanche photographiée de biais sur un mur sombre, sous une lumière jaune."""
    image = Image.new("RGB", (600, 450), (40, 36, 20))
    ImageDraw.Draw(image).polygon([(120, 60), (500, 100), (470, 400), (90, 360)], fill=(250, 230, 150))
    buffer = io.BytesIO()
    image.save(buffer, format="JPEG", quality=95)
    return buffer.getvalue()


async def test_straighten_a_photographed_work_and_neutralise_the_yellow(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings
) -> None:
    ana = await sign_up("ana")
    photo = await _send(client, ana, _photographed_canvas(), "image/jpeg")
    # Les 4 coins un peu à l'intérieur de la toile : ce qui reste est la toile seule, à plat.
    corners = [130 / 600, 72 / 450, 488 / 600, 110 / 450, 462 / 600, 388 / 450, 100 / 600, 350 / 450]
    edit = {"corners": corners, "neutral": True}
    work = (await _publish(client, ana, database, settings, media=[{"upload_id": photo["id"], "edit": edit}]))["work"]
    flat = _stored(settings, work["media"]["url"])
    red, green, blue = ImageStat.Stat(flat).mean
    # Plus de mur sombre : la toile occupe toute l'image ; et le reflet jaune est neutralisé (le bleu remonte).
    assert min(red, green, blue) > 180 and abs(red - blue) < 20
    assert 300 <= flat.width <= 380 and 260 <= flat.height <= 300

    # Des coins mal formés sont refusés.
    wrong = {
        "version": 0,
        "text": "",
        "salon": "",
        "media": [{"upload_id": photo["id"], "edit": {"corners": [0.1, 0.2]}}],
    }
    assert (await client.put(f"/v1/drafts/{uuid.uuid4()}", json=wrong, headers=ana)).status_code == 422


async def test_a_validated_project_version_waits_in_create(client: AsyncClient, sign_up: SignUp) -> None:
    from tests.test_atelier import WAV, _team, _upload

    lina, nora = await sign_up("lina"), await sign_up("nora")
    for who in (lina, nora):
        # Les projets sont ouverts aux profils Collab.
        assert (await client.put("/v1/pro/status", json={"enabled": True}, headers=who)).status_code == 200
    project = await _team(client, lina, nora, "nora")
    assert (await client.get("/v1/atelier/ready", headers=lina)).json() == {"works": []}
    version = (
        await client.post(
            f"/v1/projects/{project}/versions",
            json={"upload_id": await _upload(client, nora, WAV), "label": "Finale"},
            headers=nora,
        )
    ).json()
    await client.post(f"/v1/projects/{project}/versions/{version['id']}/validate", headers=lina)

    # Le porteur la retrouve dans « Ça t'attend » ; un membre de l'équipe, non (seul le porteur publie).
    ready = (await client.get("/v1/atelier/ready", headers=lina)).json()["works"]
    assert [(w["project_id"], w["version"]["label"], w["version"]["validated"]) for w in ready] == [
        (project, "Finale", True)
    ]
    assert (await client.get("/v1/atelier/ready", headers=nora)).json() == {"works": []}


async def test_legal_texts_are_served_in_french_until_translated(client: AsyncClient) -> None:
    for page in ("mentions", "conditions", "confidentialite"):
        text = (await client.get(f"/v1/legal/{page}", headers={"Accept-Language": "en"})).json()
        assert text["page"] == page and text["language"] == "fr" and text["markdown"].strip()
    assert (await client.get("/v1/legal/inconnue")).status_code == 422


async def test_a_text_can_have_several_pages(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings
) -> None:
    ana = await sign_up("ana")
    second = {"layout": "citation", "paper": "#F2EEE6", "heading": "", "body": "Et la mer se tait."}
    done = await _publish(client, ana, database, settings, text="Trois temps", pages=[PAGE, second, PAGE])
    assert [p["body"] for p in done["draft"]["pages"]] == [PAGE["body"], second["body"], PAGE["body"]]
    assert done["draft"]["page"]["heading"] == PAGE["heading"]

    work = done["work"]
    # Toutes les pages, dans l'ordre ; `page` reste la première pour les apps plus anciennes ; une seule couverture.
    assert len(work["pages"]) == 3 and work["pages"][1]["layout"] == "citation"
    assert work["page"]["heading"] == PAGE["heading"] and len(work["gallery"]) == 1

    # Une app plus ancienne n'envoie qu'une `page` : elle reste un texte d'une page.
    alone = (await _publish(client, ana, database, settings, text="Seule", page=PAGE))["work"]
    assert len(alone["pages"]) == 1

    # Pas plus de pages qu'un carrousel n'a de médias.
    too_many = await client.put(f"/v1/drafts/{uuid.uuid4()}", json={"version": 0, "pages": [PAGE] * 11}, headers=ana)
    assert too_many.status_code == 422
