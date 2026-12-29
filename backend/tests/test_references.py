"""Rien ne pointe vers ce qui est supprimé : chaque colonne vers un compte ou une œuvre a sa règle, et la suit."""

from datetime import UTC, datetime, timedelta

import pytest
from httpx import AsyncClient

from app.core.db import Base
from app.core.references import ACCOUNT_REFERENCES, ACCOUNT_TABLE, CONTENT_REFERENCES, CONTENT_TABLE, Rule
from app.modules.identity import service as identity_service
from tests.conftest import SignUp, upload_image


def _designating(table_name: str, also_named: str | None = None) -> set[str]:
    """Les colonnes qui désignent cette table : par clé étrangère, ou par leur nom (identifiant rangé sans clé)."""
    found = set()
    for table in Base.metadata.sorted_tables:
        if table.name == table_name:
            continue
        for column in table.columns:
            by_key = any(fk.column.table.name == table_name for fk in column.foreign_keys)
            if by_key or (also_named is not None and column.name == also_named):
                found.add(f"{table.name}.{column.name}")
    return found


def test_every_column_designating_an_account_has_a_rule() -> None:
    missing = sorted(_designating(ACCOUNT_TABLE) - set(ACCOUNT_REFERENCES))
    assert not missing, f"Règle à écrire dans app/core/references.py (ACCOUNT_REFERENCES) : {missing}"


def test_every_column_designating_a_work_has_a_rule() -> None:
    missing = sorted(_designating(CONTENT_TABLE, also_named="content_id") - set(CONTENT_REFERENCES))
    assert not missing, f"Règle à écrire dans app/core/references.py (CONTENT_REFERENCES) : {missing}"


@pytest.mark.parametrize("rules", [ACCOUNT_REFERENCES, CONTENT_REFERENCES])
def test_rules_are_sound(rules: dict[str, tuple[Rule, str]]) -> None:
    for name, (rule, reason) in rules.items():
        table_name, column_name = name.split(".")
        assert table_name in Base.metadata.tables, f"{name} : table inconnue"
        column = Base.metadata.tables[table_name].c.get(column_name)
        assert column is not None, f"{name} : colonne inconnue"
        assert rule is not Rule.NULL or column.nullable, f"{name} : NULL sur une colonne obligatoire"
        assert rule is not Rule.KEEP or reason, f"{name} : KEEP sans raison"


async def _publish(client: AsyncClient, creator: dict[str, str], title: str) -> str:
    media = await upload_image(client, creator)
    response = await client.post("/v1/contents", json={"title": title, "media_id": media}, headers=creator)
    assert response.status_code == 201
    return str(response.json()["id"])


async def test_a_deleted_work_disappears_from_everyone(client: AsyncClient, sign_up: SignUp) -> None:
    lina, nora = await sign_up("lina"), await sign_up("nora")
    rivage = await _publish(client, lina, "Rivage")
    await client.put(f"/v1/me/saves/{rivage}", headers=nora)
    night = (await client.post("/v1/me/collections", json={"name": "Nuit"}, headers=nora)).json()
    await client.put(f"/v1/me/collections/{night['id']}/works/{rivage}", headers=nora)
    await client.post(f"/v1/contents/{rivage}/aura", json={"points": 2, "watched_ratio": 1}, headers=nora)
    assert any(n["kind"] == "aura_received" for n in (await client.get("/v1/me/notifications", headers=lina)).json())

    assert (await client.delete(f"/v1/contents/{rivage}", headers=lina)).status_code == 204

    assert (await client.get("/v1/me/saves/ids", headers=nora)).json() == []
    assert (await client.get(f"/v1/me/collections/{night['id']}/works", headers=nora)).json() == []
    assert (await client.get("/v1/me/saves/overview", headers=nora)).json()["total"] == 0
    assert not [
        n for n in (await client.get("/v1/me/notifications", headers=lina)).json() if n["kind"] == "aura_received"
    ]


async def test_an_erased_account_leaves_no_link(
    client: AsyncClient, sign_up: SignUp, monkeypatch: pytest.MonkeyPatch
) -> None:
    lina, nora, sami = await sign_up("lina"), await sign_up("nora"), await sign_up("sami")
    await client.put("/v1/creators/nora/following", headers=lina)
    await client.put("/v1/creators/lina/following", headers=nora)
    assert [f["account"]["handle"] for f in (await client.get("/v1/me/following", headers=nora)).json()] == ["lina"]

    await client.post("/v1/me/deletion", json={"handle": "lina"}, headers=lina)
    later = datetime.now(UTC) + timedelta(days=31)
    monkeypatch.setattr(identity_service, "now", lambda: later)
    await client.post("/v1/me/deletion", json={"handle": "nope"}, headers=sami)  # déclenche l'effacement

    assert (await client.get("/v1/me/following", headers=nora)).json() == []
    assert (await client.get("/v1/creators/lina")).status_code == 404
