"""Le moniteur de l'équipe : messages et problèmes signalés, comptes suspendus, journal, motivations types, revue des
décisions automatiques."""

import uuid

from httpx import AsyncClient

from app.core.config import Settings
from app.core.db import Database
from app.modules.identity.service import IdentityService
from app.modules.moderation import rules
from app.modules.moderation.schemas import ModerationAction
from app.modules.moderation.service import ModerationService
from app.modules.moderation.templates import TEMPLATES
from app.modules.reports.models import Report
from app.modules.reports.schemas import ReportReason
from tests.conftest import SignUp
from tests.test_moderation import _decision, _make_moderator, _publish


async def _reported_message(database: Database, reporter: str, author: str, text: str) -> str:
    """Un message signalé, tel que la messagerie l'enregistre (« @auteur : « début du texte » »). Le message lui-même
    n'est pas créé : c'est le cas d'un message disparu au bout de son délai, où l'auteur est lu dans le signalement."""
    message_id = uuid.uuid4().hex
    async for session in database.session():
        account = await IdentityService.for_session(session).get_by_handle(reporter)
        session.add(
            Report(
                reporter_id=account.id,
                kind="message",
                target=message_id,
                target_label=f"@{author} : « {text[:50]} »",
                reason="harassment",
                details="",
            )
        )
        await session.commit()
    return message_id


def test_every_template_is_a_receivable_decision() -> None:
    """Une motivation type gardée telle quelle passe toujours le contrôle d'une décision."""
    for t in TEMPLATES:
        for kind in t.kinds:
            for action in t.actions:
                days = 7 if action is ModerationAction.SUSPEND else None
                refusal = rules.check_decision(kind.value, action.value, days=days, rule=t.rule, statement=t.statement)
                assert refusal is None, (t.key, kind, action, refusal)


async def test_templates_are_for_the_team_only(client: AsyncClient, sign_up: SignUp, database: Database) -> None:
    nora = await sign_up("nora")
    assert (await client.get("/v1/moderation/templates", headers=nora)).status_code == 403
    await _make_moderator(database, "nora")
    found = (await client.get("/v1/moderation/templates", headers=nora)).json()
    assert {t["key"] for t in found["decisions"]} >= {"sexual", "nudity", "dismiss", "restore_account"}
    assert len(found["appeal_upheld"]) >= rules.STATEMENT_MIN and len(found["appeal_overturned"]) >= rules.STATEMENT_MIN


async def test_a_reported_message_reaches_the_queue_and_its_author_can_be_suspended(
    client: AsyncClient, sign_up: SignUp, database: Database
) -> None:
    mod, lina, _ = await sign_up("mod"), await sign_up("lina"), await sign_up("sami")
    await _make_moderator(database, "mod")
    message = await _reported_message(database, "sami", "lina", "Je sais où tu habites, fais attention à toi.")

    queue = (await client.get("/v1/moderation/queue", headers=mod)).json()
    assert [(c["target_kind"], c["target"]) for c in queue] == [("message", message)]
    case = (await client.get(f"/v1/moderation/cases/message/{message}", headers=mod)).json()
    assert case["account"]["handle"] == "lina" and "habites" in case["message_text"]

    # Ce message a déjà disparu de sa conversation : rien à retirer, la décision vise son auteur.
    gone = await client.post("/v1/moderation/decisions", json=_decision("message", message, "remove"), headers=mod)
    assert gone.status_code == 404
    suspended = await client.post(
        "/v1/moderation/decisions", json=_decision("message", message, "suspend", days=7), headers=mod
    )
    assert suspended.status_code == 201, suspended.text
    assert (await client.get("/v1/moderation/queue", headers=mod)).json() == []
    notices = (await client.get("/v1/me/notifications", headers=lina)).json()
    assert any(n["kind"] == "moderation_decision" for n in notices)

    listed = (await client.get("/v1/moderation/suspended", headers=mod)).json()
    assert [(s["handle"], s["decision"]["target_kind"]) for s in listed] == [("lina", "message")]


async def test_suspended_accounts_are_listed_and_can_be_lifted(
    client: AsyncClient, sign_up: SignUp, database: Database
) -> None:
    mod, _ = await sign_up("mod"), await sign_up("lina")
    await _make_moderator(database, "mod")
    decided = await client.post(
        "/v1/moderation/decisions", json=_decision("account", "lina", "suspend", days=7), headers=mod
    )
    assert decided.status_code == 201
    listed = (await client.get("/v1/moderation/suspended", headers=mod)).json()
    assert [s["handle"] for s in listed] == ["lina"]
    assert listed[0]["decision"]["days"] == 7 and listed[0]["appeal_open"] is False

    lifted = await client.post("/v1/moderation/decisions", json=_decision("account", "lina", "restore"), headers=mod)
    assert lifted.status_code == 201
    assert (await client.get("/v1/moderation/suspended", headers=mod)).json() == []

    journal = (await client.get("/v1/moderation/journal", headers=mod)).json()
    assert [(j["decision"]["action"], j["moderator_handle"]) for j in journal] == [
        ("restore", "mod"),
        ("suspend", "mod"),
    ]


async def test_problems_are_seen_then_closed(client: AsyncClient, sign_up: SignUp, database: Database) -> None:
    mod, sami = await sign_up("mod"), await sign_up("sami")
    await _make_moderator(database, "mod")
    sent = await client.post(
        "/v1/reports", json={"kind": "problem", "reason": "bug", "details": "L'écran reste noir"}, headers=sami
    )
    assert sent.status_code == 201
    problems = (await client.get("/v1/moderation/problems", headers=mod)).json()
    assert [(p["details"], p["reporter_handle"]) for p in problems] == [("L'écran reste noir", "sami")]
    done = await client.post(f"/v1/moderation/problems/{problems[0]['id']}/done", headers=mod)
    assert done.status_code == 204
    assert (await client.get("/v1/moderation/problems", headers=mod)).json() == []
    missing = await client.post(f"/v1/moderation/problems/{uuid.uuid4()}/done", headers=mod)
    assert missing.status_code == 404


async def test_an_automated_decision_stays_to_review_until_someone_checks_it(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings
) -> None:
    mod, lina = await sign_up("mod"), await sign_up("lina")
    await _make_moderator(database, "mod")
    work = await _publish(client, lina, "Étude")
    async for session in database.session():
        await ModerationService.for_session(session, settings).automatic(
            content_id=uuid.UUID(work),
            action=ModerationAction.BLUR,
            reason=ReportReason.INAPPROPRIATE,
            rule="Règles de Diniz : nudité non sexuelle permise, derrière un avertissement",
            statement="Ta publication est floutée derrière un avertissement par notre examen automatique.",
            warning="nudite",
        )
    found = (await client.get("/v1/moderation/automated", headers=mod)).json()
    assert len(found) == 1 and found[0]["checked"] is False
    checked = await client.post(f"/v1/moderation/automated/{found[0]['decision_id']}/check", headers=mod)
    assert checked.status_code == 204
    assert (await client.get("/v1/moderation/automated", headers=mod)).json()[0]["checked"] is True

    human = (await client.get("/v1/moderation/journal", headers=mod)).json()
    assert human[0]["moderator_handle"] == "" and human[0]["decision"]["automated"] is True
    not_automated = await client.post("/v1/moderation/decisions", json=_decision("work", work, "restore"), headers=mod)
    restore_id = not_automated.json()["id"]
    refused = await client.post(f"/v1/moderation/automated/{restore_id}/check", headers=mod)
    assert refused.status_code == 404
