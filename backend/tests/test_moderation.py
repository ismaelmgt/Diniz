"""Modération : rôle d'équipe hors API, file triée par gravité, décisions motivées, œuvre masquée, compte suspendu."""

from datetime import UTC, datetime, timedelta

from httpx import AsyncClient

from app.core.config import Settings
from app.core.db import Database
from app.modules.identity.schemas import StaffRole
from app.modules.identity.service import IdentityService
from app.modules.moderation import rules
from tests.conftest import SignUp, upload_image


async def _publish(client: AsyncClient, who: dict[str, str], text: str) -> str:
    response = await client.post(
        "/v1/contents",
        json={"domain": "cinema", "title": text, "media_id": await upload_image(client, who)},
        headers=who,
    )
    assert response.status_code == 201, response.text
    return str(response.json()["id"])


async def _make_moderator(database: Database, handle: str) -> None:
    async for session in database.session():
        await IdentityService.for_session(session).set_staff_role(handle, StaffRole.MODERATOR)


async def _report(client: AsyncClient, who: dict[str, str], kind: str, target: str, reason: str) -> None:
    response = await client.post("/v1/reports", json={"kind": kind, "target": target, "reason": reason}, headers=who)
    assert response.status_code == 201, response.text


def _decision(kind: str, target: str, action: str, **extra: object) -> dict[str, object]:
    return {
        "target_kind": kind,
        "target": target,
        "action": action,
        "reason": extra.pop("reason", "harassment"),
        "rule": extra.pop("rule", "Règles, article 3 : harcèlement"),
        "statement": extra.pop(
            "statement", "Cette œuvre vise une personne nommément et l'insulte à plusieurs reprises."
        ),
        **extra,
    }


async def test_only_staff_reach_moderation(client: AsyncClient, sign_up: SignUp, database: Database) -> None:
    lina = await sign_up("lina")
    assert (await client.get("/v1/moderation/queue")).status_code == 401
    assert (await client.get("/v1/moderation/queue", headers=lina)).status_code == 403
    await _make_moderator(database, "@lina")
    assert (await client.get("/v1/moderation/queue", headers=lina)).status_code == 200


async def test_queue_puts_the_gravest_first(client: AsyncClient, sign_up: SignUp, database: Database) -> None:
    mod, lina, sami, nora = await sign_up("mod"), await sign_up("lina"), await sign_up("sami"), await sign_up("nora")
    await _make_moderator(database, "mod")
    spam = await _publish(client, lina, "Achetez ici")
    grave = await _publish(client, lina, "Autre œuvre")
    await _report(client, sami, "work", spam, "spam")
    await _report(client, nora, "work", spam, "spam")
    await _report(client, sami, "work", grave, "illegal")
    await _report(client, sami, "account", "lina", "impersonation")
    await client.post("/v1/reports", json={"kind": "problem", "reason": "bug", "details": "Ça plante"}, headers=sami)
    queue = (await client.get("/v1/moderation/queue", headers=mod)).json()
    assert [c["target"] for c in queue] == [grave, "lina", spam]  # les bugs de l'app n'y sont pas
    assert queue[0]["severity"] == 5 and queue[2]["reports"] == 2 and queue[2]["verified_reporters"] == 2

    claim = await client.post(f"/v1/moderation/cases/work/{spam}/claim", headers=mod)
    assert claim.status_code == 204
    case = (await client.get(f"/v1/moderation/cases/work/{spam}", headers=mod)).json()
    assert case["account"]["handle"] == "lina" and len(case["reports"]) == 2
    assert all(r["status"] == "in_review" for r in case["reports"])


async def test_mask_then_remove_then_restore_a_work(client: AsyncClient, sign_up: SignUp, database: Database) -> None:
    mod, lina, sami = await sign_up("mod"), await sign_up("lina"), await sign_up("sami")
    await _make_moderator(database, "mod")
    work = await _publish(client, lina, "Rivage")
    await _report(client, sami, "work", work, "harassment")

    masked = await client.post("/v1/moderation/decisions", json=_decision("work", work, "mask"), headers=mod)
    assert masked.status_code == 201 and masked.json()["automated"] is False and masked.json()["report_count"] == 1
    assert (await client.get(f"/v1/contents/{work}", headers=sami)).status_code == 404
    assert work not in [c["content"]["id"] for c in (await client.get("/v1/feed/recent", headers=sami)).json()]
    gift = await client.post(f"/v1/contents/{work}/aura", json={"points": 1, "watched_ratio": 1}, headers=sami)
    assert gift.status_code == 404  # plus d'aura sur une œuvre masquée
    queue = (await client.get("/v1/moderation/queue", headers=mod)).json()
    assert queue[0]["in_review"] is True  # masquer, c'est examiner : le dossier reste ouvert

    removed = await client.post("/v1/moderation/decisions", json=_decision("work", work, "remove"), headers=mod)
    assert removed.status_code == 201
    assert (await client.get("/v1/moderation/queue", headers=mod)).json() == []
    case = (await client.get(f"/v1/moderation/cases/work/{work}", headers=mod)).json()
    assert case["work_state"] == "removed" and [d["action"] for d in case["decisions"]] == ["remove", "mask"]
    assert [r["status"] for r in (await client.get("/v1/reports/mine", headers=sami)).json()] == ["reviewed"]

    back = await client.post("/v1/moderation/decisions", json=_decision("work", work, "restore"), headers=mod)
    assert back.status_code == 201
    assert (await client.get(f"/v1/contents/{work}", headers=sami)).status_code == 200


async def test_a_decision_must_be_motivated(client: AsyncClient, sign_up: SignUp, database: Database) -> None:
    mod, lina = await sign_up("mod"), await sign_up("lina")
    await _make_moderator(database, "mod")
    work = await _publish(client, lina, "Rivage")
    own = await _publish(client, mod, "La mienne")
    short = await client.post(
        "/v1/moderation/decisions", json=_decision("work", work, "remove", statement="Non."), headers=mod
    )
    assert short.status_code == 403
    norule = await client.post("/v1/moderation/decisions", json=_decision("work", work, "remove", rule=""), headers=mod)
    assert norule.status_code == 403
    wrong = await client.post("/v1/moderation/decisions", json=_decision("work", work, "suspend", days=3), headers=mod)
    assert wrong.status_code == 403  # on suspend un compte, pas une œuvre
    mine = await client.post("/v1/moderation/decisions", json=_decision("work", own, "remove"), headers=mod)
    assert mine.status_code == 403


async def test_suspended_account_reads_but_cannot_act(client: AsyncClient, sign_up: SignUp, database: Database) -> None:
    mod, lina, sami = await sign_up("mod"), await sign_up("lina"), await sign_up("sami")
    await _make_moderator(database, "mod")
    work = await _publish(client, lina, "Rivage")
    other = await _publish(client, sami, "Ailleurs")
    no_days = await client.post("/v1/moderation/decisions", json=_decision("account", "lina", "suspend"), headers=mod)
    assert no_days.status_code == 403
    done = await client.post(
        "/v1/moderation/decisions", json=_decision("account", "@lina", "suspend", days=7), headers=mod
    )
    assert done.status_code == 201 and done.json()["days"] == 7

    assert (await client.get(f"/v1/contents/{other}", headers=lina)).status_code == 200  # elle lit encore
    gift = await client.post(f"/v1/contents/{other}/aura", json={"points": 1, "watched_ratio": 1}, headers=lina)
    assert gift.status_code == 403 and "suspendu" in gift.json()["message"]
    assert work not in [c["content"]["id"] for c in (await client.get("/v1/feed/recent", headers=sami)).json()]
    case = (await client.get("/v1/moderation/cases/account/lina", headers=mod)).json()
    assert datetime.fromisoformat(case["suspended_until"]) > datetime.now(UTC)
    assert (await client.delete("/v1/sessions/current", headers=lina)).status_code in (204, 404)

    lifted = await client.post("/v1/moderation/decisions", json=_decision("account", "lina", "restore"), headers=mod)
    assert lifted.status_code == 201
    assert work in [c["content"]["id"] for c in (await client.get("/v1/feed/recent", headers=sami)).json()]


def test_priority_counts_only_distinct_verified_reporters() -> None:
    at = datetime(2026, 11, 1, tzinfo=UTC)
    fake = [rules.Signal("spam", f"faux{i}", False, at) for i in range(50)]
    real = [
        rules.Signal("spam", "a", True, at),
        rules.Signal("spam", "a", True, at),
        rules.Signal("spam", "b", True, at),
    ]
    assert rules.verified_reporters(fake) == 0 and rules.verified_reporters(real) == 2
    assert rules.priority_key(real) < rules.priority_key(fake)
    assert rules.priority_key([rules.Signal("illegal", "x", False, at)]) < rules.priority_key(real)


async def _kinds(client: AsyncClient, who: dict[str, str]) -> list[dict[str, object]]:
    items = (await client.get("/v1/me/notifications", headers=who)).json()
    return [n for n in items if n["kind"] in ("moderation_decision", "report_outcome")]


async def test_author_and_reporters_are_told(client: AsyncClient, sign_up: SignUp, database: Database) -> None:
    mod, lina, sami, nora = await sign_up("mod"), await sign_up("lina"), await sign_up("sami"), await sign_up("nora")
    await _make_moderator(database, "mod")
    work = await _publish(client, lina, "Rivage")
    await _report(client, sami, "work", work, "harassment")
    await _report(client, nora, "work", work, "harassment")

    await client.post("/v1/moderation/decisions", json=_decision("work", work, "mask"), headers=mod)
    told = await _kinds(client, lina)
    assert [n["kind"] for n in told] == ["moderation_decision"] and told[0]["title"] == "Rivage"
    assert await _kinds(client, sami) == []  # masquer n'est pas trancher : les signaleurs attendent

    removed = (
        await client.post("/v1/moderation/decisions", json=_decision("work", work, "remove"), headers=mod)
    ).json()
    author_line = (await _kinds(client, lina))[0]
    assert author_line["ref_id"] == removed["id"].replace("-", "")
    notice = (await client.get(f"/v1/moderation/notices/{removed['id']}", headers=lina)).json()
    assert notice["role"] == "author" and notice["action"] == "remove" and notice["automated"] is False
    assert notice["statement"].startswith("Cette œuvre vise") and notice["rule"] and notice["contestable"] is True
    assert "moderator_id" not in notice

    for reporter in (sami, nora):
        line = await _kinds(client, reporter)
        assert [n["kind"] for n in line] == ["report_outcome"]
        seen = (await client.get(f"/v1/moderation/notices/{removed['id']}", headers=reporter)).json()
        assert seen["role"] == "reporter" and seen["action"] == "remove"
        assert seen["statement"] == "" and seen["rule"] == "" and seen["contestable"] is False
    stranger = await sign_up("zoe")
    assert (await client.get(f"/v1/moderation/notices/{removed['id']}", headers=stranger)).status_code == 404


async def test_dismissal_tells_only_the_reporter(client: AsyncClient, sign_up: SignUp, database: Database) -> None:
    mod, lina, sami = await sign_up("mod"), await sign_up("lina"), await sign_up("sami")
    await _make_moderator(database, "mod")
    await _report(client, sami, "account", "lina", "spam")
    dismissed = await client.post(
        "/v1/moderation/decisions",
        json=_decision("account", "lina", "dismiss", rule="", statement="Rien de contraire aux règles dans ce compte."),
        headers=mod,
    )
    assert dismissed.status_code == 201
    assert await _kinds(client, lina) == []
    assert [n["kind"] for n in await _kinds(client, sami)] == ["report_outcome"]


_APPEAL = {"statement": "Ce poème ne vise personne : c'est un personnage inventé, je peux le montrer."}


async def _score(client: AsyncClient, who: dict[str, str]) -> float:
    me = str((await client.get("/v1/accounts/me", headers=who)).json()["id"])
    domains = (await client.get(f"/v1/accounts/{me}/aura")).json()["domains"]
    return sum(float(d["score"]) for d in domains)


async def test_removed_work_freezes_aura_and_an_appeal_returns_it(
    client: AsyncClient, sign_up: SignUp, database: Database
) -> None:
    mod, other_mod, lina, sami = (
        await sign_up("mod"),
        await sign_up("ines"),
        await sign_up("lina"),
        await sign_up("sami"),
    )
    await _make_moderator(database, "mod")
    await _make_moderator(database, "ines")
    work = await _publish(client, lina, "Rivage")
    gift = await client.post(f"/v1/contents/{work}/aura", json={"points": 3, "watched_ratio": 1}, headers=sami)
    assert gift.status_code == 200, gift.text
    before = await _score(client, lina)
    assert before > 0

    await _report(client, sami, "work", work, "harassment")
    removed = (
        await client.post("/v1/moderation/decisions", json=_decision("work", work, "remove"), headers=mod)
    ).json()
    assert await _score(client, lina) == 0  # gelée : ne compte plus

    # L'auteur conteste ; un autre que lui ne le peut pas, ni deux fois.
    assert (
        await client.post(f"/v1/moderation/notices/{removed['id']}/appeal", json=_APPEAL, headers=sami)
    ).status_code == 404
    filed = await client.post(f"/v1/moderation/notices/{removed['id']}/appeal", json=_APPEAL, headers=lina)
    assert filed.status_code == 201 and filed.json()["outcome"] is None
    again = await client.post(f"/v1/moderation/notices/{removed['id']}/appeal", json=_APPEAL, headers=lina)
    assert again.status_code == 403

    queue = (await client.get("/v1/moderation/appeals", headers=mod)).json()
    assert [a["decision"]["id"] for a in queue] == [removed["id"]] and queue[0]["can_settle"] is False
    verdict = {"outcome": "overturned", "response": "Le personnage est fictif : l'œuvre ne vise personne de réel."}
    by_decider = await client.post(f"/v1/moderation/appeals/{removed['id']}/settle", json=verdict, headers=mod)
    assert by_decider.status_code == 403 and "autre modérateur" in by_decider.json()["message"]

    settled = await client.post(f"/v1/moderation/appeals/{removed['id']}/settle", json=verdict, headers=other_mod)
    assert settled.status_code == 200 and settled.json()["outcome"] == "overturned"
    assert (await client.get(f"/v1/contents/{work}", headers=sami)).status_code == 200  # rendue
    assert await _score(client, lina) == before  # dégelée, telle quelle
    assert (await client.get("/v1/moderation/appeals", headers=mod)).json() == []

    told = [n for n in (await client.get("/v1/me/notifications", headers=lina)).json() if n["kind"] == "appeal_outcome"]
    assert len(told) == 1 and told[0]["ref_id"] == removed["id"].replace("-", "")
    notice = (await client.get(f"/v1/moderation/notices/{removed['id']}", headers=lina)).json()
    appeal = notice["appeals"][0]
    assert appeal["outcome"] == appeal["status"] == "overturned" and appeal["response"].startswith("Le personnage")
    assert notice["contestable"] is False  # déjà contestée
    history = (await client.get(f"/v1/moderation/cases/work/{work}", headers=mod)).json()["decisions"]
    assert [d["action"] for d in history] == ["restore", "remove"]


async def test_suspended_account_can_still_appeal(client: AsyncClient, sign_up: SignUp, database: Database) -> None:
    mod, other_mod, lina = await sign_up("mod"), await sign_up("ines"), await sign_up("lina")
    await _make_moderator(database, "mod")
    await _make_moderator(database, "ines")
    suspended = (
        await client.post(
            "/v1/moderation/decisions", json=_decision("account", "lina", "suspend", days=30), headers=mod
        )
    ).json()
    filed = await client.post(f"/v1/moderation/notices/{suspended['id']}/appeal", json=_APPEAL, headers=lina)
    assert filed.status_code == 201, filed.text
    upheld = {"outcome": "upheld", "response": "Les messages relevés visent bien une personne réelle, nommée."}
    done = await client.post(f"/v1/moderation/appeals/{suspended['id']}/settle", json=upheld, headers=other_mod)
    assert done.status_code == 200 and done.json()["outcome"] == "upheld"
    case = (await client.get("/v1/moderation/cases/account/lina", headers=mod)).json()
    assert case["suspended_until"] is not None  # maintenue
    twice = await client.post(f"/v1/moderation/appeals/{suspended['id']}/settle", json=upheld, headers=other_mod)
    assert twice.status_code == 403


def test_appeal_rules() -> None:
    now = datetime.now(UTC)
    ok = "Je conteste : la décision repose sur une erreur de personne."
    assert rules.check_appeal("remove", decided_at=now, now=now, superseded=False, statement=ok) is None
    assert rules.check_appeal("dismiss", decided_at=now, now=now, superseded=False, statement=ok)
    assert rules.check_appeal("remove", decided_at=now, now=now, superseded=True, statement=ok)
    late = now + rules.APPEAL_WINDOW + timedelta(days=1)
    assert "délai" in (rules.check_appeal("remove", decided_at=now, now=late, superseded=False, statement=ok) or "")
    assert rules.check_settlement(handler=1, decider=1, author=2, response=ok)
    assert rules.check_settlement(handler=2, decider=1, author=2, response=ok)
    assert rules.check_settlement(handler=3, decider=1, author=2, response=ok) is None


async def test_contact_points_are_public(client: AsyncClient) -> None:
    contact = await client.get("/v1/moderation/contact")
    assert contact.status_code == 200
    body = contact.json()
    assert body["languages"] == ["fr", "en"] and body["report_in_app"] is True
    assert set(body) == {"users_email", "authorities_email", "languages", "report_in_app"}


async def test_transparency_report_counts_without_names(
    client: AsyncClient, sign_up: SignUp, database: Database
) -> None:
    mod, other_mod, lina, sami, nora = (
        await sign_up("mod"),
        await sign_up("ines"),
        await sign_up("lina"),
        await sign_up("sami"),
        await sign_up("nora"),
    )
    await _make_moderator(database, "mod")
    await _make_moderator(database, "ines")
    work = await _publish(client, lina, "Rivage")
    await _report(client, sami, "work", work, "harassment")
    await _report(client, nora, "work", work, "spam")
    await _report(client, sami, "account", "lina", "spam")
    removed = (
        await client.post("/v1/moderation/decisions", json=_decision("work", work, "remove"), headers=mod)
    ).json()
    await client.post(
        "/v1/moderation/decisions",
        json=_decision("account", "lina", "dismiss", rule="", statement="Rien de contraire aux règles dans ce compte."),
        headers=mod,
    )
    await client.post(f"/v1/moderation/notices/{removed['id']}/appeal", json=_APPEAL, headers=lina)
    verdict = {"outcome": "upheld", "response": "Les insultes visent bien une personne réelle et nommée."}
    await client.post(f"/v1/moderation/appeals/{removed['id']}/settle", json=verdict, headers=other_mod)

    now = datetime.now(UTC)
    period = {"since": (now - timedelta(days=1)).isoformat(), "until": (now + timedelta(days=1)).isoformat()}
    assert (await client.get("/v1/moderation/transparency", params=period, headers=lina)).status_code == 403
    response = await client.get("/v1/moderation/transparency", params=period, headers=mod)
    assert response.status_code == 200, response.text
    report = response.json()
    assert report["notices"] == {
        "total": 3,
        "by_reason": {"harassment": 1, "spam": 2},
        "by_kind": {"account": 1, "work": 2},
        "reporters": 2,
        "from_trusted_flaggers": 0,
    }
    decisions = report["decisions"]
    assert decisions["by_action"] == {"dismiss": 1, "remove": 1} and decisions["automated"] == 0
    assert decisions["by_action_and_reason"]["remove"] == {"harassment": 1}
    assert decisions["median_hours_to_decision"] is not None
    assert report["appeals"] | {"median_days_to_settle": None} == {
        "filed": 1,
        "settled": 1,
        "upheld": 1,
        "overturned": 0,
        "pending": 0,
        "median_days_to_settle": None,
    }
    text = response.text
    assert "lina" not in text and work not in text and "Rivage" not in text  # aucun nom, aucune cible
    assert report["to_complete"]


def test_transparency_rules() -> None:
    assert rules.median([]) is None and rules.median([3, 1, 2]) == 2 and rules.median([1, 2, 3, 4]) == 2.5
    t = [datetime(2026, 1, d, tzinfo=UTC) for d in (1, 5, 9)]
    assert rules.first_report_before(t, t[2], None) == t[0]
    assert rules.first_report_before(t, t[2], previous=t[0]) == t[1]  # le dossier rouvert après une décision
    assert rules.counts(["b", "a", "b"]) == {"a": 1, "b": 2}


async def test_moderator_monitoring_routes(client: AsyncClient, sign_up: SignUp, database: Database) -> None:
    """L'app de modération : l'état des services et l'examen automatique récent, réservés à l'équipe."""
    nora = await sign_up("nora")
    assert (await client.get("/v1/moderation/health", headers=nora)).status_code == 403
    assert (await client.get("/v1/moderation/automated", headers=nora)).status_code == 403
    staff = await sign_up("lina")
    await _make_moderator(database, "lina")
    health = (await client.get("/v1/moderation/health", headers=staff)).json()
    states = {s["key"]: s["state"] for s in health["services"]}
    # Sans clés ni registre (les essais) : l'examen et le registre sont éteints ; le disque et l'attente répondent.
    assert states["sightengine"] == "off" and states["registry"] == "off" and states["disk"] in ("ok", "warn")
    assert states["pending"] == "ok"
    assert (await client.get("/v1/moderation/automated", headers=staff)).json() == []


async def test_daily_limits_on_suspensions_and_removals(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings
) -> None:
    """Garde-fou : un membre de l'équipe ne suspend ni ne retire en masse ; au-delà, refus jusqu'au lendemain."""
    settings.moderation_suspensions_per_day = 2
    settings.moderation_removals_per_day = 1
    mod = await sign_up("mod")
    await _make_moderator(database, "mod")
    for name in ("ana", "ben", "cyd"):
        await sign_up(name)
    ok = [
        (await client.post("/v1/moderation/decisions", json=_decision("account", n, "suspend", days=3), headers=mod))
        for n in ("ana", "ben", "cyd")
    ]
    assert [r.status_code for r in ok] == [201, 201, 403]
    assert "Garde-fou" in ok[2].json()["message"]

    lina = await sign_up("lina")
    first, second = await _publish(client, lina, "Un"), await _publish(client, lina, "Deux")
    done = await client.post("/v1/moderation/decisions", json=_decision("work", first, "remove"), headers=mod)
    refused = await client.post("/v1/moderation/decisions", json=_decision("work", second, "remove"), headers=mod)
    assert done.status_code == 201 and refused.status_code == 403


async def test_a_reported_message_is_withdrawn_then_given_back(
    client: AsyncClient, sign_up: SignUp, database: Database
) -> None:
    mod, lina, sami = await sign_up("mod"), await sign_up("lina"), await sign_up("sami")
    await _make_moderator(database, "mod")
    base = "/v1/messages/conversations"
    chat = (await client.post(base, json={"handles": ["sami"]}, headers=lina)).json()
    sent = (await client.post(f"{base}/{chat['id']}/messages", json={"text": "Message blessant"}, headers=lina)).json()
    reported = await client.post(f"/v1/messages/{sent['id']}/report", json={"reason": "harassment"}, headers=sami)
    assert reported.status_code == 201

    async def thread(who: dict[str, str]) -> list[str]:
        return [m["text"] for m in (await client.get(f"{base}/{chat['id']}/messages", headers=who)).json()]

    decided = await client.post(
        "/v1/moderation/decisions", json=_decision("message", sent["id"], "remove"), headers=mod
    )
    assert decided.status_code in (200, 201), decided.text
    assert await thread(sami) == [] and await thread(lina) == []
    assert (await client.patch(f"/v1/messages/{sent['id']}", json={"text": "Bis"}, headers=lina)).status_code == 404

    # Son auteur est prévenu et conteste ; recours accepté, le message reparaît.
    decision = decided.json()["id"]
    notice = await client.get(f"/v1/moderation/notices/{decision}", headers=lina)
    assert notice.status_code == 200 and notice.json()["action"] == "remove"
    appealed = await client.post(
        f"/v1/moderation/notices/{decision}/appeal",
        json={"statement": "Ce message citait une chanson, il ne visait personne."},
        headers=lina,
    )
    assert appealed.status_code in (200, 201), appealed.text
    other = await sign_up("nora")
    await _make_moderator(database, "nora")
    settled = await client.post(
        f"/v1/moderation/appeals/{decision}/settle",
        json={"outcome": "overturned", "response": "La citation est établie : le message est rendu."},
        headers=other,
    )
    assert settled.status_code in (200, 201), settled.text
    assert await thread(sami) == ["Message blessant"]
