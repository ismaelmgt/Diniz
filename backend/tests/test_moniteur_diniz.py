"""La section Diniz du Moniteur : l'audience, le trafic public, les revenus.

Pour l'équipe seulement, et jamais une personne."""

import json
import uuid
from datetime import UTC, datetime, timedelta
from pathlib import Path

from httpx import AsyncClient

from app.core.db import Database
from app.modules.identity.service import IdentityService
from app.modules.monitoring.audience import client, route, trafic
from app.modules.store.models import StoreTransaction
from tests.conftest import SignUp
from tests.test_moderation import _make_moderator, _publish


async def test_audience_is_for_the_team_only(client: AsyncClient, sign_up: SignUp, database: Database) -> None:
    nora = await sign_up("nora")
    for chemin in ("/v1/moderation/audience", "/v1/moderation/traffic", "/v1/moderation/revenue"):
        assert (await client.get(chemin, headers=nora)).status_code == 403
    await _make_moderator(database, "nora")
    assert (await client.get("/v1/moderation/audience", headers=nora)).status_code == 200


async def test_audience_counts_accounts_activity_and_the_new_user_path(
    client: AsyncClient, sign_up: SignUp, database: Database
) -> None:
    nora = await sign_up("nora")
    sami = await sign_up("sami")
    await _make_moderator(database, "nora")
    await _publish(client, sami, "un premier film")
    a = (await client.get("/v1/moderation/audience", params={"days": 7}, headers=nora)).json()
    assert a["accounts_total"] == 2
    assert a["dau"] >= 1 and a["wau"] >= a["dau"] and a["mau"] >= a["wau"]
    assert len(a["active"]) == 7 and a["active"][-1]["count"] >= 1
    assert a["publications"][-1]["count"] == 1
    assert {d["key"] for d in a["domains"]} == {"cinema"}
    parcours = {s["key"]: s["count"] for s in a["funnel"]}
    assert parcours["created"] == 2 and parcours["published"] == 1
    assert len(a["cohorts"]) == 8 and a["cohorts"][-1]["size"] == 2
    # rien qui identifie quelqu'un : ni identifiant, ni nom
    texte = json.dumps(a)
    assert "sami" not in texte and "nora" not in texte


async def test_revenue_counts_verified_production_purchases(
    client: AsyncClient, sign_up: SignUp, database: Database
) -> None:
    nora = await sign_up("nora")
    await _make_moderator(database, "nora")
    async for session in database.session():
        compte = await IdentityService.for_session(session).get_by_handle("nora")
        maintenant = datetime.now(UTC)
        for env, produit, etat in (
            ("Production", "app.diniz.licence.p499", "active"),
            ("Production", "app.diniz.collab.mensuel", "active"),
            ("Production", "app.diniz.licence.c1999", "refunded"),
            ("Sandbox", "app.diniz.licence.p999", "active"),
        ):
            session.add(
                StoreTransaction(
                    platform="apple",
                    transaction_id=uuid.uuid4().hex,
                    original_transaction_id=uuid.uuid4().hex,
                    account_id=compte.id,
                    product_id=produit,
                    kind="licence",
                    environment=env,
                    purchased_at=maintenant,
                    expires_at=maintenant + timedelta(days=30),
                    state=etat,
                )
            )
        await session.commit()
    r = (await client.get("/v1/moderation/revenue", params={"days": 7}, headers=nora)).json()
    assert r["production_transactions"] == 3 and r["sandbox_transactions"] == 1
    assert r["licences_cents"][-1]["count"] == 499  # la licence remboursée ne compte pas
    assert r["active_subscriptions"] == 1 and r["refunds"] == 1


def test_traffic_reads_the_caddy_log_without_keeping_anyone(tmp_path: Path) -> None:
    journal = tmp_path / "diniz-public.log"
    t = datetime.now(UTC).timestamp()
    lignes = [
        {
            "ts": t - 30,
            "status": 200,
            "duration": 0.120,
            "size": 2048,
            "request": {
                "remote_ip": "203.0.113.9",
                "uri": "/v1/feed?cursor=abc",
                "headers": {"User-Agent": ["Diniz/1.3 CFNetwork Darwin"]},
            },
        },
        {
            "ts": t - 20,
            "status": 502,
            "duration": 1.500,
            "size": 10,
            "request": {
                "remote_ip": "203.0.113.9",
                "uri": "/v1/contents/1b319978a5f74da9a8960929b8ab04a1/aura",
                "headers": {"User-Agent": ["okhttp/4.12"]},
            },
        },
        {
            "ts": t - 7200,
            "status": 200,
            "duration": 0.010,
            "size": 1,
            "request": {"remote_ip": "198.51.100.1", "uri": "/v1/feed", "headers": {}},
        },
    ]
    journal.write_text("\n".join(json.dumps(x) for x in lignes) + "\nnot json\n")
    r = trafic(str(journal), 60)
    assert r.readable and r.requests == 2  # la ligne d'il y a 2 h sort de la fenêtre
    assert r.error_rate == 0.5 and r.bytes_out == 2058
    assert {x.route for x in r.routes} == {"/v1/feed", "/v1/contents/{id}/aura"}
    assert {c.key for c in r.clients} == {"iOS", "Android"}
    assert "203.0.113.9" not in r.model_dump_json()  # jamais une adresse
    absent = trafic(str(tmp_path / "rien.log"), 60)
    assert not absent.readable and absent.error


def test_routes_and_clients_are_generalised() -> None:
    assert route("/v1/accounts/7c1e0a2b-1111-2222-3333-444455556666/aura?x=1") == "/v1/accounts/{id}/aura"
    assert route("/media/abc.display.webp") == "/media/{fichier}"
    assert client("Mozilla/5.0 (compatible; Googlebot/2.1)") == "robots et outils"
