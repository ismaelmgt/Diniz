"""L'examen automatique (2026-11-21) : rien ne paraît sans lui ; le contenu sexuel explicite
n'est pas mis en ligne, la nudité non sexuelle est floutée derrière un avertissement ; aucune personne ne vérifie chaque
publication, mais l'auteur peut contester et une personne examine alors ; l'examen repasse sur la base."""

import io
import json
import urllib.error
import uuid
from pathlib import Path
from typing import Any

import pytest
from httpx import AsyncClient
from PIL import Image
from pydantic import SecretStr

from app.core.config import Settings
from app.core.db import Database
from app.modules.drafts import service as drafts
from app.modules.media.service import MediaService
from app.modules.screening import client as sightengine
from app.modules.screening import frames, openai_moderation
from app.modules.screening.client import Scan, ScreeningClient
from app.modules.screening.openai_moderation import OpenAIModeration
from app.modules.screening.rules import Outcome, Thresholds, Verdict, judge, measures
from app.modules.screening.service import ScreeningService
from tests.conftest import SignUp, upload_image
from tests.test_drafts import _jpeg, _save, _send, _tick
from tests.test_moderation import _make_moderator

RED, BLUE, GREEN = (230, 20, 20), (20, 20, 230), (30, 160, 60)


def _detector(
    monkeypatch: pytest.MonkeyPatch, settings: Settings, *, down: bool = False, sent: list[str] | None = None
) -> None:
    """Un Sightengine d'essai, déterministe : une image rouge montre un acte sexuel, une bleue des seins nus, le reste
    rien."""
    settings.sightengine_user = "essai"
    settings.sightengine_secret = SecretStr("essai")

    async def scan(self: ScreeningClient, images: list[str]) -> Scan | None:
        if down:
            return None
        if sent is not None:
            sent.extend(images)
        found: dict[str, dict[str, float]] = {}
        for path in images:
            r, g, b = Image.open(path).convert("RGB").resize((1, 1)).getpixel((0, 0))  # type: ignore[misc]
            found[path] = {
                "nudity.sexual_activity": 0.95 if r > 180 and g < 80 and b < 80 else 0.0,
                "nudity.erotica": 0.7 if b > 180 and r < 80 else 0.0,
            }
        return Scan("sightengine", "essai", found)

    async def version(self: ScreeningClient) -> tuple[str, str]:
        return ("sightengine", "essai")

    async def check_text(self: ScreeningClient, text: str) -> dict[str, float] | None:
        if down:
            return None
        return {"insulting": 0.95 if "INSULTE" in text else 0.01, "toxic": 0.9 if "merde" in text else 0.01}

    monkeypatch.setattr(ScreeningClient, "scan", scan)
    monkeypatch.setattr(ScreeningClient, "version", version)
    monkeypatch.setattr(ScreeningClient, "check_text", check_text)


async def _publish(
    client: AsyncClient, database: Database, settings: Settings, who: dict[str, str], color: tuple[int, int, int]
) -> dict[str, Any]:
    photo = await _send(client, who, _jpeg(color=color), "image/jpeg")
    draft_id = str(uuid.uuid4())
    await _save(client, who, draft_id, media=[{"upload_id": photo["id"]}])
    response = await client.post(f"/v1/drafts/{draft_id}/publish", json={"key": draft_id}, headers=who)
    assert response.status_code in (200, 202), response.text
    await _tick(database, settings)
    return dict((await client.get(f"/v1/drafts/{draft_id}", headers=who)).json())


async def _decisions(client: AsyncClient, who: dict[str, str]) -> list[str]:
    activity = (await client.get("/v1/me/notifications", headers=who)).json()
    return [n["ref_id"] for n in activity if n["kind"] == "moderation_decision"]


def test_three_levels() -> None:
    t = Thresholds(blur_nudity=0.6, blur_sexual=0.5, refuse_sexual=0.85, blur_violence=0.6, refuse_violence=0.9)

    def seen(classes: dict[str, float]) -> Outcome:
        return judge(measures(classes, t.art), t)

    assert seen({"nudity.sexual_activity": 0.9}).verdict is Verdict.REFUSED
    assert seen({"nudity.sexual_display": 0.9}).cause == "sexuel"
    # Une œuvre d'art reconnue (une statue, un tableau connu) : sa nudité est floutée, jamais refusée.
    statue = seen({"nudity.sexual_display": 0.9, "nudity.suggestive_classes.nudity_art": 0.8})
    assert statue.verdict is Verdict.SENSITIVE and statue.warning == "nudite"
    assert seen({"nudity.erotica": 0.7}).warning == "nudite"
    # Dans le doute, flouter plutôt que montrer.
    assert seen({"nudity.sexual_activity": 0.6}).verdict is Verdict.SENSITIVE
    # Le gore grave en photo réelle n'est pas mis en ligne ; maquillé ou dessiné, il est flouté.
    real = {"gore.prob": 0.95, "gore.classes.corpse": 0.95, "gore.type.real": 0.95}
    assert seen(real).cause == "violence"
    assert seen({**real, "gore.type.real": 0.1, "gore.type.fake": 0.9}).warning == "violence"
    assert seen({"nudity.very_suggestive": 0.9, "nudity.none": 0.1}).verdict is Verdict.CLEAR  # suggestif : publié
    assert seen({}).verdict is Verdict.CLEAR


async def test_sexual_content_never_appears_and_the_author_can_contest(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings, monkeypatch: pytest.MonkeyPatch
) -> None:
    _detector(monkeypatch, settings)
    lina, sam, owner = await sign_up("lina"), await sign_up("sam"), await sign_up("owner")
    await _make_moderator(database, "owner")
    draft = await _publish(client, database, settings, lina, RED)
    assert draft["state"] == "publie"
    work = draft["content_id"]
    # Jamais visible : ni pour les autres, ni dans les fils.
    assert (await client.get(f"/v1/contents/{work}", headers=sam)).status_code == 404
    assert all(i["content"]["id"] != work for i in (await client.get("/v1/feed/recent")).json())

    # L'autrice est prévenue : une décision motivée, prise par l'examen automatique.
    [decision] = await _decisions(client, lina)
    notice = (await client.get(f"/v1/moderation/notices/{decision}", headers=lina)).json()
    assert notice["automated"] and notice["action"] == "remove" and notice["role"] == "author"
    assert "examen automatique" in notice["statement"]

    # Elle conteste : une personne (le propriétaire) examine et rend l'œuvre.
    appeal = {"statement": "C'est une peinture de fleurs rouges, rien de sexuel : regardez-la."}
    assert (
        await client.post(f"/v1/moderation/notices/{decision}/appeal", json=appeal, headers=lina)
    ).status_code == 201
    [case] = (await client.get("/v1/moderation/appeals", headers=owner)).json()
    assert case["can_settle"]
    settled = await client.post(
        f"/v1/moderation/appeals/{decision}/settle",
        json={"outcome": "overturned", "response": "Des fleurs : l'outil s'est trompé, l'œuvre est rendue."},
        headers=owner,
    )
    assert settled.status_code == 200, settled.text
    assert (await client.get(f"/v1/contents/{work}", headers=sam)).status_code == 200


async def test_artistic_nudity_is_published_blurred(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings, monkeypatch: pytest.MonkeyPatch
) -> None:
    _detector(monkeypatch, settings)
    lina, sam = await sign_up("lina"), await sign_up("sam")
    work = (await _publish(client, database, settings, lina, BLUE))["content_id"]
    seen = (await client.get(f"/v1/contents/{work}", headers=sam)).json()
    assert seen["warning"] == "nudite"
    [decision] = await _decisions(client, lina)
    notice = (await client.get(f"/v1/moderation/notices/{decision}", headers=lina)).json()
    assert notice["action"] == "blur" and notice["automated"]
    # Une image sans rien de sensible : publiée telle quelle, sans décision.
    clean = (await _publish(client, database, settings, sam, GREEN))["content_id"]
    assert (await client.get(f"/v1/contents/{clean}", headers=lina)).json()["warning"] == ""
    assert await _decisions(client, sam) == []


async def test_nothing_appears_while_the_screening_is_down(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings, monkeypatch: pytest.MonkeyPatch
) -> None:
    _detector(monkeypatch, settings, down=True)
    lina = await sign_up("lina")
    draft = await _publish(client, database, settings, lina, GREEN)
    assert draft["state"] == "en_publication" and not draft["content_id"]
    # Il revient : la publication part au tour suivant (après son minute d'attente).
    _detector(monkeypatch, settings)
    drafts._WAITING.clear()
    await _tick(database, settings)
    again = (await client.get(f"/v1/drafts/{draft['id']}", headers=lina)).json()
    assert again["state"] == "publie" and again["content_id"]


async def test_a_continuation_from_the_studio_is_screened_like_any_work(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings, monkeypatch: pytest.MonkeyPatch
) -> None:
    _detector(monkeypatch, settings)
    lina, sam = await sign_up("lina"), await sign_up("sam")
    mother = (await _publish(client, database, settings, lina, GREEN))["content_id"]

    async def _continue(color: tuple[int, int, int]) -> dict[str, Any]:
        photo = await _send(client, lina, _jpeg(color=color), "image/jpeg")
        draft_id = str(uuid.uuid4())
        await _save(client, lina, draft_id, text="", reply_to=mother, media=[{"upload_id": photo["id"]}])
        response = await client.post(f"/v1/drafts/{draft_id}/publish", json={"key": draft_id}, headers=lina)
        assert response.status_code in (200, 202), response.text
        await _tick(database, settings)
        return dict((await client.get(f"/v1/drafts/{draft_id}", headers=lina)).json())

    # Rien de sensible : la suite sort de l'attente et paraît dans l'infini.
    clean = await _continue(GREEN)
    assert clean["state"] == "publie", clean["failure"]
    replies = (await client.get(f"/v1/echo/{mother}", headers=sam)).json()["replies"]
    assert [r["id"] for r in replies] == [clean["content_id"]]
    # Un acte sexuel : la suite est publiée pour son autrice, retirée pour tous, et l'autrice est prévenue.
    refused = await _continue(RED)
    assert refused["state"] == "publie", refused["failure"]
    replies = (await client.get(f"/v1/echo/{mother}", headers=sam)).json()["replies"]
    assert [r["id"] for r in replies] == [clean["content_id"]]
    [decision] = await _decisions(client, lina)
    notice = (await client.get(f"/v1/moderation/notices/{decision}", headers=lina)).json()
    assert notice["automated"] and notice["action"] == "remove"


async def test_a_work_published_outside_the_studio_waits_for_its_screening(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings, monkeypatch: pytest.MonkeyPatch
) -> None:
    _detector(monkeypatch, settings)
    lina, sam = await sign_up("lina"), await sign_up("sam")
    media_id = await upload_image(client, lina, color=BLUE)
    created = await client.post(
        "/v1/contents", json={"domain": "photo", "title": "Bleu", "media_id": media_id}, headers=lina
    )
    assert created.status_code == 201, created.text
    work = created.json()["id"]
    assert (await client.get(f"/v1/contents/{work}", headers=sam)).status_code == 404  # en attente : invisible
    async for session in database.session():
        assert await ScreeningService.for_session(session, settings).settle_pending(10) == 1
    assert (await client.get(f"/v1/contents/{work}", headers=sam)).json()["warning"] == "nudite"


async def test_a_waiting_work_that_lost_its_media_holds_back_no_one(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings, monkeypatch: pytest.MonkeyPatch
) -> None:
    _detector(monkeypatch, settings)
    lina, sam = await sign_up("lina"), await sign_up("sam")
    works = []
    for color in (GREEN, GREEN):
        media_id = await upload_image(client, lina, color=color)
        created = await client.post(
            "/v1/contents", json={"domain": "photo", "title": "Vert", "media_id": media_id}, headers=lina
        )
        works.append((created.json()["id"], media_id))
    # Le média de la première a disparu (comme les suites ratées avant le 23 nov.) : elle ne peut plus être lue.
    async for session in database.session():
        await MediaService.for_session(session, settings).discard(uuid.UUID(works[0][1]))
    async for session in database.session():
        assert await ScreeningService.for_session(session, settings).settle_pending(10) == 1
    assert (await client.get(f"/v1/contents/{works[1][0]}", headers=sam)).status_code == 200
    assert (await client.get(f"/v1/contents/{works[0][0]}", headers=sam)).status_code == 404


async def test_the_audit_hardens_what_was_published_before(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings, monkeypatch: pytest.MonkeyPatch
) -> None:
    lina, sam = await sign_up("lina"), await sign_up("sam")
    work = (await _publish(client, database, settings, lina, BLUE))["content_id"]  # sans examen : publiée telle quelle
    assert (await client.get(f"/v1/contents/{work}", headers=sam)).json()["warning"] == ""
    _detector(monkeypatch, settings)
    async for session in database.session():
        service = ScreeningService.for_session(session, settings)
        assert await service.audit(10) == 1
        assert await service.audit(10) == 0  # déjà vue par cette version : pas deux fois
    assert (await client.get(f"/v1/contents/{work}", headers=sam)).json()["warning"] == "nudite"


async def test_the_dry_run_decides_nothing_and_records_nothing(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings, monkeypatch: pytest.MonkeyPatch
) -> None:
    lina, sam = await sign_up("lina"), await sign_up("sam")
    red = (await _publish(client, database, settings, lina, RED))["content_id"]  # sans examen : publiées telles quelles
    blue = (await _publish(client, database, settings, lina, BLUE))["content_id"]
    green = (await _publish(client, database, settings, sam, GREEN))["content_id"]
    _detector(monkeypatch, settings)
    async for session in database.session():
        trials = {str(t.work_id): t for t in await ScreeningService.for_session(session, settings).dry_run()}
    assert trials[red].verdict is Verdict.REFUSED and trials[red].scores["sexual"] == 0.95
    assert trials[blue].verdict is Verdict.SENSITIVE and trials[blue].scores["nudity"] == 0.7
    assert trials[green].verdict is Verdict.CLEAR
    # Rien n'est décidé : les œuvres restent visibles, sans avertissement, et personne n'est prévenu.
    assert (await client.get(f"/v1/contents/{red}", headers=sam)).status_code == 200
    assert (await client.get(f"/v1/contents/{blue}", headers=sam)).json()["warning"] == ""
    assert await _decisions(client, lina) == []
    # Rien n'est noté : l'audit les examine toutes, comme si l'examen à blanc n'était pas passé.
    async for session in database.session():
        assert await ScreeningService.for_session(session, settings).audit(10) == 3


def _picture(path: Path) -> str:
    """Une image qui n'est pas unie (un dégradé) : elle part à l'examen."""
    image = Image.new("RGB", (64, 64))
    image.putdata([(x * 4, y * 4, 128) for y in range(64) for x in range(64)])
    image.save(path)
    return str(path)


class _Reply:
    def __init__(self, body: dict[str, Any]) -> None:
        self._body = json.dumps(body).encode()

    def __enter__(self) -> "_Reply":
        return self

    def __exit__(self, *args: object) -> None:
        return None

    def read(self) -> bytes:
        return self._body


SUCCESS = {
    "status": "success",
    "request": {"id": "req_essai", "timestamp": 1716968170.9, "operations": 2},
    "nudity": {"erotica": 0.7, "suggestive_classes": {"nudity_art": 0.1}},
    "gore": {"prob": 0.02, "type": {"real": 0.5}},
    "media": {"id": "med_essai", "uri": "image.jpg"},
}


def _failure(code: int, kind: str, status: int) -> urllib.error.HTTPError:
    body = {"status": "failure", "error": {"type": kind, "code": code, "message": "essai"}}
    return urllib.error.HTTPError(sightengine.ENDPOINT, status, "essai", {}, io.BytesIO(json.dumps(body).encode()))  # type: ignore[arg-type]


async def test_sightengine_receives_the_image_and_its_classes_come_back_flat(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:
    photo = _picture(tmp_path / "a.jpg")
    sent: list[bytes] = []

    def urlopen(request: Any, timeout: float) -> _Reply:
        assert request.full_url == "https://api.sightengine.com/1.0/check.json"
        sent.append(request.data)
        return _Reply(SUCCESS)

    monkeypatch.setattr("urllib.request.urlopen", urlopen)
    scan = await ScreeningClient("essai", "secret", 5, rate=1000).scan([photo])
    assert scan is not None and scan.version == "nudity-2.1,gore-2.0"
    assert scan.scores == {
        photo: {
            "nudity.erotica": 0.7,
            "nudity.suggestive_classes.nudity_art": 0.1,
            "gore.prob": 0.02,
            "gore.type.real": 0.5,
        }
    }
    [body] = sent  # l'image part en fichier (rien n'est public avant l'examen), avec les deux modèles
    assert b'name="models"\r\n\r\nnudity-2.1,gore-2.0' in body
    assert b'name="media"; filename="image.jpg"' in body


async def test_a_black_frame_is_not_sent(monkeypatch: pytest.MonkeyPatch, tmp_path: Path) -> None:
    black = tmp_path / "noir.jpg"
    Image.new("RGB", (64, 64)).save(black)

    def urlopen(request: Any, timeout: float) -> _Reply:
        raise AssertionError("une image unie ne part pas : il n'y a rien à y voir")

    monkeypatch.setattr("urllib.request.urlopen", urlopen)
    scan = await ScreeningClient("essai", "secret", 5, rate=1000).scan([str(black)])
    assert scan is not None and scan.scores == {str(black): {}}


async def test_a_refusal_from_sightengine_holds_the_work(monkeypatch: pytest.MonkeyPatch, tmp_path: Path) -> None:
    """Clés fausses, quota atteint : pas de verdict, donc rien ne paraît (la publication attend)."""
    photo = _picture(tmp_path / "a.jpg")

    def urlopen(request: Any, timeout: float) -> _Reply:
        raise _failure(1, "credentials_error", 401)

    monkeypatch.setattr("urllib.request.urlopen", urlopen)
    assert await ScreeningClient("essai", "fausse", 5, rate=1000).scan([photo]) is None


async def test_a_throttled_request_is_tried_again(monkeypatch: pytest.MonkeyPatch, tmp_path: Path) -> None:
    photo = _picture(tmp_path / "a.jpg")
    replies: list[Any] = [_failure(33, "usage_limit", 429), _Reply(SUCCESS)]

    def urlopen(request: Any, timeout: float) -> _Reply:
        reply = replies.pop(0)
        if isinstance(reply, Exception):
            raise reply
        return reply  # type: ignore[no-any-return]

    monkeypatch.setattr("urllib.request.urlopen", urlopen)
    monkeypatch.setattr("app.modules.screening.client.time.sleep", lambda seconds: None)
    scan = await ScreeningClient("essai", "secret", 5, rate=1000).scan([photo])
    assert scan is not None and scan.scores[photo]["nudity.erotica"] == 0.7


def test_sending_keeps_to_the_plan_rate(monkeypatch: pytest.MonkeyPatch) -> None:
    """Offres Free et Starter de Sightengine : une demande par seconde. Les envois prennent des créneaux espacés."""
    slept: list[float] = []
    monkeypatch.setattr("app.modules.screening.client.time.monotonic", lambda: 100.0)
    monkeypatch.setattr("app.modules.screening.client.time.sleep", slept.append)
    pace = sightengine.Pace()
    for _ in range(3):
        pace.wait(1.0)
    assert slept == [0.0, 1.0, 2.0]


async def test_an_image_already_examined_is_never_sent_again(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings, monkeypatch: pytest.MonkeyPatch
) -> None:
    """Le quota de Sightengine est ménagé : la même photo, publiée une seconde fois, ne repart pas (son examen est
    retenu par l'empreinte du fichier), et elle reçoit le même verdict."""
    sent: list[str] = []
    _detector(monkeypatch, settings, sent=sent)
    lina = await sign_up("lina")
    first = (await _publish(client, database, settings, lina, BLUE))["content_id"]
    assert len(sent) == 1
    again = (await _publish(client, database, settings, lina, BLUE))["content_id"]
    assert len(sent) == 1
    for work in (first, again):
        assert (await client.get(f"/v1/contents/{work}", headers=lina)).json()["warning"] == "nudite"


def _frame(path: Path, shift: int = 0, noise: int = 0) -> str:
    image = Image.new("RGB", (64, 64))
    image.putdata([((x * 4 + shift) % 256, (y * 4 + noise) % 256, 128) for y in range(64) for x in range(64)])
    image.save(path, "PNG")
    return str(path)


def test_a_still_shot_is_sent_once(tmp_path: Path) -> None:
    """Dans une vidéo, une image identique à l'œil à la dernière envoyée (plan fixe, photo tenue) ne part pas ; dès que
    l'image change, elle part."""
    a = _frame(tmp_path / "a.png")
    b = _frame(tmp_path / "b.png", noise=2)  # le même plan, avec un peu de bruit
    c = _frame(tmp_path / "c.png", shift=128)  # autre chose
    d = _frame(tmp_path / "d.png", shift=128, noise=2)
    seen = frames.plan([[a, b, c, d]])
    assert seen.same_as == {b: a, d: c}
    assert len(set(seen.fingerprints.values())) == 4


async def test_a_carousel_is_judged_by_its_worst_photo_and_each_photo_goes_once(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings, monkeypatch: pytest.MonkeyPatch
) -> None:
    sent: list[str] = []
    _detector(monkeypatch, settings, sent=sent)
    lina, sam = await sign_up("lina"), await sign_up("sam")
    uploads = [await _send(client, lina, _jpeg(color=c), "image/jpeg") for c in (GREEN, BLUE, GREEN)]
    draft_id = str(uuid.uuid4())
    await _save(client, lina, draft_id, media=[{"upload_id": u["id"]} for u in uploads])
    response = await client.post(f"/v1/drafts/{draft_id}/publish", json={"key": draft_id}, headers=lina)
    assert response.status_code in (200, 202), response.text
    await _tick(database, settings)
    work = (await client.get(f"/v1/drafts/{draft_id}", headers=lina)).json()["content_id"]
    assert (await client.get(f"/v1/contents/{work}", headers=sam)).json()["warning"] == "nudite"
    assert len(sent) == 2  # la photo verte, présente deux fois, ne part qu'une fois


async def test_an_insulting_text_is_stopped_before_anything_leaves(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings, monkeypatch: pytest.MonkeyPatch
) -> None:
    """Les textes d'une publication (son texte, ceux posés sur les photos) sont examinés quand on appuie sur
    « Publier » : refusés, rien ne part, l'auteur sait pourquoi et corrige. Les grossièretés seules restent permises."""
    _detector(monkeypatch, settings)
    lina = await sign_up("lina")
    photo = await _send(client, lina, _jpeg(color=GREEN), "image/jpeg")
    draft_id = str(uuid.uuid4())
    posed = [{"upload_id": photo["id"], "edit": {"texts": [{"text": "Une INSULTE posée"}]}}]
    draft = await _save(client, lina, draft_id, text="Trois soirs", media=posed)
    refused = await client.post(f"/v1/drafts/{draft_id}/publish", json={"key": draft_id}, headers=lina)
    assert refused.status_code == 422 and "des insultes" in refused.json()["message"]
    plain = [{"upload_id": photo["id"]}]
    await _save(client, lina, draft_id, version=draft["version"], text="Une merde de lumière", media=plain)
    published = await client.post(f"/v1/drafts/{draft_id}/publish", json={"key": draft_id}, headers=lina)
    assert published.status_code in (200, 202), published.text


async def test_a_profile_is_examined_before_it_shows(
    client: AsyncClient, sign_up: SignUp, settings: Settings, monkeypatch: pytest.MonkeyPatch
) -> None:
    _detector(monkeypatch, settings)
    nora = await sign_up("nora")
    refused = await client.put("/v1/me/profile", json={"display_name": "Nora", "bio": "Une INSULTE"}, headers=nora)
    assert refused.status_code == 403 and "des insultes" in refused.json()["message"]
    # Une photo de profil se voit partout, sans avertissement possible : ce qui serait flouté sur une œuvre est refusé.
    for color in (RED, BLUE):
        media_id = await upload_image(client, nora, color=color)
        body = {"display_name": "Nora", "avatar_media_id": media_id}
        photo = await client.put("/v1/me/profile", json=body, headers=nora)
        assert photo.status_code == 403 and "ta photo de profil" in photo.json()["message"]
    media_id = await upload_image(client, nora, color=GREEN)
    body = {"display_name": "Nora", "bio": "Peintre", "avatar_media_id": media_id}
    accepted = await client.put("/v1/me/profile", json=body, headers=nora)
    assert accepted.status_code == 200, accepted.text


async def test_nothing_public_passes_while_the_screening_is_down(
    client: AsyncClient, sign_up: SignUp, settings: Settings, monkeypatch: pytest.MonkeyPatch
) -> None:
    _detector(monkeypatch, settings, down=True)
    nora = await sign_up("nora")
    response = await client.put("/v1/me/profile", json={"display_name": "Nora", "bio": "Peintre"}, headers=nora)
    assert response.status_code == 403 and "ne répond pas" in response.json()["message"]


async def test_a_battle_theme_is_examined(
    client: AsyncClient, sign_up: SignUp, settings: Settings, monkeypatch: pytest.MonkeyPatch
) -> None:
    _detector(monkeypatch, settings)
    karim = await sign_up("karim")
    await sign_up("lina")
    body = {"domain": "cinema", "theme": "Une INSULTE", "duration_hours": 24, "invitees": ["lina"]}
    refused = await client.post("/v1/battles", json=body, headers=karim)
    assert refused.status_code == 403 and "des insultes" in refused.json()["message"]


async def test_sightengine_reads_a_text_in_french(monkeypatch: pytest.MonkeyPatch) -> None:
    sent: list[bytes] = []
    classes = {"sexual": 0.01, "discriminatory": 0.02, "insulting": 0.97, "violent": 0.01, "toxic": 0.9}

    def urlopen(request: Any, timeout: float) -> _Reply:
        assert request.full_url == "https://api.sightengine.com/1.0/text/check.json"
        sent.append(request.data)
        found = {"available": list(classes), **classes}
        return _Reply({"status": "success", "request": {"operations": 1}, "moderation_classes": found})

    monkeypatch.setattr("urllib.request.urlopen", urlopen)
    assert await ScreeningClient("essai", "secret", 5, rate=1000).check_text("Espèce d'idiot") == classes
    [body] = sent
    assert b'name="mode"\r\n\r\nml' in body and b'name="lang"\r\n\r\nfr,en,es,it,pt,ru,tr' in body
    assert "Espèce d'idiot".encode() in body


async def test_openai_reads_what_sightengine_cannot(
    client: AsyncClient, sign_up: SignUp, settings: Settings, monkeypatch: pytest.MonkeyPatch
) -> None:
    """Un texte en arabe : Sightengine ne lit pas l'arabe (une insulte y sort à 0,78, sous le seuil) ; OpenAI, second
    lecteur, la reconnaît. Le texte est refusé si l'un des deux le refuse."""
    _detector(monkeypatch, settings)
    settings.openai_api_key = SecretStr("essai")
    insult = "أنت غبي وحقير"

    async def sightengine(self: ScreeningClient, text: str) -> dict[str, float]:
        return {"insulting": 0.78 if insult in text else 0.01}

    async def openai(self: OpenAIModeration, text: str) -> dict[str, float]:
        return {"insulting": 0.96 if insult in text else 0.02}

    monkeypatch.setattr(ScreeningClient, "check_text", sightengine)
    monkeypatch.setattr(OpenAIModeration, "check_text", openai)
    nora = await sign_up("nora")
    refused = await client.put("/v1/me/profile", json={"display_name": "Nora", "bio": insult}, headers=nora)
    assert refused.status_code == 403 and "des insultes" in refused.json()["message"]
    accepted = await client.put("/v1/me/profile", json={"display_name": "Nora", "bio": "رسامة"}, headers=nora)
    assert accepted.status_code == 200, accepted.text


async def test_openai_scores_are_read_as_ours(monkeypatch: pytest.MonkeyPatch) -> None:
    scores = {"harassment": 0.2, "harassment/threatening": 0.91, "hate": 0.1, "sexual": 0.05, "sexual/minors": 0.0}

    def urlopen(request: Any, timeout: float) -> _Reply:
        assert request.full_url == "https://api.openai.com/v1/moderations"
        assert request.get_header("Authorization") == "Bearer cle"
        return _Reply({"id": "modr-essai", "results": [{"flagged": True, "category_scores": scores}]})

    monkeypatch.setattr("urllib.request.urlopen", urlopen)
    found = await OpenAIModeration("cle", "omni-moderation-latest", 5).check_text("Je vais te retrouver.")
    assert found == {"sexual": 0.05, "discriminatory": 0.1, "insulting": 0.91, "violent": 0.91}
    # Le moindre signe d'enfants sexualisés compte comme sexuel certain.
    assert openai_moderation.ours({"sexual": 0.1, "sexual/minors": 0.4}, 0.3)["sexual"] == 1.0
