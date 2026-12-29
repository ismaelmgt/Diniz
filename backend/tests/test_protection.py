"""Protection des œuvres : chaque publication inscrite dans KHIS Rights dès qu'elle paraît (réglage du compte)."""

import hashlib
import uuid
from pathlib import Path

import pytest
from httpx import AsyncClient

from app.core.config import Settings
from app.core.db import Database
from app.modules.protection.service import ProtectionService
from tests.conftest import SignUp
from tests.test_atelier import FakeRegistry
from tests.test_drafts import _jpeg, _save, _send, _tick


async def _publish(
    client: AsyncClient, who: dict[str, str], database: Database, settings: Settings, *images: bytes, text: str = ""
) -> str:
    draft_id = str(uuid.uuid4())
    media = [{"upload_id": (await _send(client, who, data, "image/jpeg"))["id"]} for data in images]
    await _save(client, who, draft_id, media=media, **({"text": text} if text else {}))
    await client.post(f"/v1/drafts/{draft_id}/publish", json={"key": f"cle-{draft_id[:8]}"}, headers=who)
    await _tick(database, settings)
    final = (await client.get(f"/v1/drafts/{draft_id}", headers=who)).json()
    assert final["state"] == "publie", final
    return str(final["content_id"])


def _file_digest(settings: Settings, url: str) -> str:
    return hashlib.sha256((Path(settings.media_dir) / url.rsplit("/", 1)[1]).read_bytes()).hexdigest()


async def test_each_publication_is_protected_by_default(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings, monkeypatch: pytest.MonkeyPatch
) -> None:
    registry = FakeRegistry()
    monkeypatch.setattr("app.modules.protection.service.rights_client", lambda settings: registry)
    ana, sami = await sign_up("ana"), await sign_up("sami")

    state = (await client.get("/v1/protection", headers=ana)).json()
    assert state == {"available": True, "enabled": True, "registered": 0, "pending": 0, "unprotected": 0}

    # Un carrousel de deux photos : chaque fichier publié est inscrit, avec son empreinte.
    content_id = await _publish(
        client, ana, database, settings, _jpeg(), _jpeg(color=(10, 80, 160)), text="Trois soirs\nsur la côte"
    )
    work = (await client.get(f"/v1/contents/{content_id}", headers=ana)).json()
    digests = [_file_digest(settings, m["url"]) for m in work["gallery"]]
    assert sorted(registry.works.values()) == sorted(
        (d, f"diniz:content:{content_id}:{i}") for i, d in enumerate(digests)
    )
    protected = (await client.get(f"/v1/protection/works/{content_id}", headers=ana)).json()
    assert protected["state"] == "registered" and protected["title"] == "Trois soirs"
    assert protected["registered_at"] and protected["tree_size"] == 2
    assert [f["sha256"] for f in protected["files"]] == digests
    assert (await client.get(f"/v1/protection/works/{content_id}", headers=sami)).status_code == 404

    # Vérifier un fichier : à qui il appartient. Un fichier inconnu ne l'est de personne.
    check = (await client.get(f"/v1/protection/check/{digests[1]}", headers=sami)).json()
    assert check["registered"] is True and check["mine"] is False
    assert (check["content_id"], check["creator_handle"], check["title"]) == (content_id, "ana", "Trois soirs")
    unknown = (await client.get(f"/v1/protection/check/{'0' * 64}", headers=sami)).json()
    assert (unknown["registered"], unknown["creator_handle"]) == (False, "")
    assert (await client.get("/v1/protection/check/pas-une-empreinte", headers=sami)).status_code == 422

    listing = (await client.get("/v1/protection/works", headers=ana)).json()["works"]
    assert [w["content_id"] for w in listing] == [content_id]
    assert (await client.get("/v1/protection", headers=ana)).json()["registered"] == 1


async def test_turned_off_then_backfill_and_retry(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings, monkeypatch: pytest.MonkeyPatch
) -> None:
    registry = FakeRegistry()
    monkeypatch.setattr("app.modules.protection.service.rights_client", lambda settings: registry)
    ana = await sign_up("ana")

    # Désactivée : rien ne part au registre ; l'œuvre compte parmi celles à protéger.
    off = (await client.put("/v1/protection", json={"enabled": False}, headers=ana)).json()
    assert off["enabled"] is False
    content_id = await _publish(client, ana, database, settings, _jpeg())
    assert registry.works == {}
    assert (await client.get(f"/v1/protection/works/{content_id}", headers=ana)).json()["state"] == "off"
    assert (await client.get("/v1/protection", headers=ana)).json()["unprotected"] == 1

    # « Protéger aussi mes œuvres déjà en ligne », registre muet : elle attend, puis le travailleur l'inscrit.
    registry.up = False
    waiting = (await client.post("/v1/protection/backfill", headers=ana)).json()
    assert (waiting["pending"], waiting["unprotected"], waiting["registered"]) == (1, 0, 0)
    registry.up = True
    async for session in database.session():
        assert await ProtectionService.for_session(session, settings).retry() == 1
    done = (await client.get("/v1/protection", headers=ana)).json()
    assert (done["pending"], done["registered"]) == (0, 1)
    assert len(registry.works) == 1


async def test_without_registry_nothing_fails(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings
) -> None:
    ana = await sign_up("ana")
    content_id = await _publish(client, ana, database, settings, _jpeg())
    state = (await client.get("/v1/protection", headers=ana)).json()
    assert state["available"] is False and state["pending"] == 1
    assert (await client.get(f"/v1/protection/works/{content_id}", headers=ana)).json()["state"] == "pending"
