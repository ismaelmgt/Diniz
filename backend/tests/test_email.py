"""L'e-mail des comptes : vérifié par un code à 6 chiffres, il freine les faux comptes et sert à retrouver son compte
(mot de passe oublié). Les messages partent par le serveur d'envoi du domaine ; ici, une boîte d'essai les garde."""

import re
from dataclasses import dataclass, field
from datetime import UTC, datetime, timedelta

import pytest
from httpx import AsyncClient

from app.core.attempts import Limit
from app.core.config import Settings
from app.core.db import Database
from app.core.mail import drain
from app.modules.identity import api as identity_api
from app.modules.identity.service import IdentityService
from app.modules.notifications.service import NotificationService
from tests.conftest import TEST_PASSWORD, SignUp


@dataclass
class Outbox:
    sent: list[tuple[str, str, str]] = field(default_factory=list)
    html: list[str] = field(default_factory=list)

    async def send(
        self, to: str, subject: str, body: str, html: str | None = None, images: dict[str, bytes] | None = None
    ) -> None:
        self.sent.append((to, subject, body))
        self.html.append(html or "")

    def subjects(self, to: str) -> list[str]:
        return [subject for address, subject, _ in self.sent if address == to]

    def last_code(self, to: str) -> str:
        body = next(body for address, _, body in reversed(self.sent) if address == to)
        found = re.search(r"\b(\d{6})\b", body)
        assert found is not None
        return found.group(1)


@pytest.fixture
def outbox(client: AsyncClient) -> Outbox:
    box = Outbox()
    client._transport.app.state.database.mail = box  # type: ignore[attr-defined]
    return box


async def test_signup_with_a_verified_email(client: AsyncClient, outbox: Outbox) -> None:
    sent = await client.post("/v1/accounts/email-codes", json={"email": " Maya@Example.FR "})
    assert sent.status_code == 204, sent.text
    code = outbox.last_code("maya@example.fr")
    account = {"handle": "maya", "display_name": "Maya", "password": TEST_PASSWORD, "email": "maya@example.fr"}

    wrong = await client.post(
        "/v1/accounts", json={**account, "email_code": "000000" if code != "000000" else "111111"}
    )
    assert wrong.status_code == 403
    # Son propre code d'erreur : l'app renvoie à l'étape du code, pas à celle du nom ou du mot de passe.
    assert wrong.json()["code"] == "code_email_incorrect"
    assert wrong.json()["message"] == "Ce code est incorrect ou a expiré. Demande-en un nouveau."
    created = await client.post("/v1/accounts", json={**account, "email_code": code})
    assert created.status_code == 201, created.text
    me = await client.get("/v1/accounts/me", headers={"Authorization": f"Bearer {created.json()['access_token']}"})
    assert me.json()["email"] == "maya@example.fr"

    # Une adresse ne sert qu'à un compte ; un code ne sert qu'une fois. La demande d'un code pour une adresse prise
    # répond comme les autres : c'est la boîte qui apprend qu'elle a déjà un compte, pas qui demande.
    taken = await client.post("/v1/accounts/email-codes", json={"email": "maya@example.fr"})
    assert taken.status_code == 204
    await drain()
    assert outbox.subjects("maya@example.fr")[-1] == "Tu as déjà un compte Diniz"
    assert "Ton identifiant : @maya" in outbox.sent[-1][2]  # qui a oublié son identifiant le retrouve ici
    again = await client.post("/v1/accounts", json={**account, "handle": "maya2", "email_code": code})
    assert again.status_code == 403


async def test_signup_can_require_an_email(client: AsyncClient, settings: Settings, outbox: Outbox) -> None:
    settings.signup_requires_email = True
    plain = await client.post("/v1/accounts", json={"handle": "tom", "display_name": "Tom", "password": TEST_PASSWORD})
    assert plain.status_code == 403
    assert (await client.post("/v1/accounts/email-codes", json={"email": "pas une adresse"})).status_code == 403


async def test_a_code_dies_after_five_wrong_tries(client: AsyncClient, outbox: Outbox) -> None:
    await client.post("/v1/accounts/email-codes", json={"email": "sami@example.fr"})
    code = outbox.last_code("sami@example.fr")
    wrong = "123456" if code != "123456" else "654321"
    account = {"handle": "sami", "display_name": "Sami", "password": TEST_PASSWORD, "email": "sami@example.fr"}
    for _ in range(5):
        assert (await client.post("/v1/accounts", json={**account, "email_code": wrong})).status_code == 403
    assert (await client.post("/v1/accounts", json={**account, "email_code": code})).status_code == 403


async def test_add_an_email_then_recover_the_account_with_it(
    client: AsyncClient, sign_up: SignUp, outbox: Outbox
) -> None:
    tom = await sign_up("tom")
    assert (
        await client.post("/v1/accounts/me/email", json={"email": "tom@example.fr"}, headers=tom)
    ).status_code == 204
    code = outbox.last_code("tom@example.fr")
    # Tapé sur un clavier arabe (« ١٢٣٤٥٦ ») : les mêmes chiffres.
    arabic = "".join("٠١٢٣٤٥٦٧٨٩"[int(c)] for c in code)
    confirmed = await client.post("/v1/accounts/me/email/confirm", json={"code": arabic}, headers=tom)
    assert confirmed.status_code == 204, confirmed.text
    assert (await client.get("/v1/accounts/me", headers=tom)).json()["email"] == "tom@example.fr"

    # Mot de passe oublié : la même réponse pour un compte sans adresse, aucun message ne part.
    before = len(outbox.sent)
    assert (await client.post("/v1/sessions/recover/email-code", json={"handle": "personne"})).status_code == 204
    assert len(outbox.sent) == before
    assert (await client.post("/v1/sessions/recover/email-code", json={"handle": "@Tom"})).status_code == 204
    reset = outbox.last_code("tom@example.fr")
    recovered = await client.post(
        "/v1/sessions/recover/email",
        json={"handle": "tom", "code": reset, "new_password": "une toute nouvelle phrase"},
    )
    assert recovered.status_code == 201, recovered.text
    # Les autres appareils sont déconnectés ; le nouveau mot de passe marche.
    assert (await client.get("/v1/accounts/me", headers=tom)).status_code == 401
    login = await client.post("/v1/sessions", json={"handle": "tom", "password": "une toute nouvelle phrase"})
    assert login.status_code == 201


async def test_mail_closed_without_a_sender(client: AsyncClient) -> None:
    # Hors développement, sans serveur d'envoi réglé : l'envoi est fermé, et l'app le dit.
    closed = await client.post("/v1/accounts/email-codes", json={"email": "lea@example.fr"})
    assert closed.status_code == 403


async def test_the_code_mail_has_a_designed_version(client: AsyncClient, outbox: Outbox) -> None:
    await client.post("/v1/accounts/email-codes", json={"email": "ines@example.fr"})
    code = outbox.last_code("ines@example.fr")
    page = outbox.html[-1]
    # La carte claire : le lion joint, le titre, le code en six cases.
    assert 'src="cid:lion"' in page and "Ton code pour vérifier ton adresse" in page
    assert all(f">{digit}</div>" in page for digit in code)


async def test_one_mailbox_one_account_whatever_the_variant(client: AsyncClient, outbox: Outbox) -> None:
    await client.post("/v1/accounts/email-codes", json={"email": "Pre.Nom@gmail.com"})
    code = outbox.last_code("pre.nom@gmail.com")
    created = await client.post(
        "/v1/accounts",
        json={
            "handle": "prenom",
            "display_name": "Prénom",
            "password": TEST_PASSWORD,
            "email": "pre.nom@gmail.com",
            "email_code": code,
        },
    )
    assert created.status_code == 201, created.text
    # La même boîte Gmail, autrement écrite : aucun code, seulement « tu as déjà un compte ». Une autre boîte : un code.
    for variant in ("prenom@gmail.com", "p.r.e.nom+essai@googlemail.com", "prenom+2@gmail.com"):
        sent = await client.post("/v1/accounts/email-codes", json={"email": variant})
        assert sent.status_code == 204, variant
        await drain()
        assert outbox.sent[-1][1] == "Tu as déjà un compte Diniz", variant
    assert (await client.post("/v1/accounts/email-codes", json={"email": "pre.nom@exemple.fr"})).status_code == 204
    assert outbox.sent[-1][1].startswith("Ton code Diniz")
    # Ailleurs que chez Gmail, les points comptent, mais pas la « +étiquette ».
    await client.post("/v1/accounts/email-codes", json={"email": "lea@exemple.fr"})
    lea = outbox.last_code("lea@exemple.fr")
    account = {"handle": "lea", "display_name": "Léa", "password": TEST_PASSWORD, "email": "lea@exemple.fr"}
    assert (await client.post("/v1/accounts", json={**account, "email_code": lea})).status_code == 201
    await client.post("/v1/accounts/email-codes", json={"email": "lea+bis@exemple.fr"})
    await drain()
    assert outbox.sent[-1][1] == "Tu as déjà un compte Diniz"
    assert (await client.post("/v1/accounts/email-codes", json={"email": "l.ea@exemple.fr"})).status_code == 204
    assert outbox.sent[-1][1].startswith("Ton code Diniz")


async def test_an_address_is_one_mailbox_only(client: AsyncClient, outbox: Outbox) -> None:
    # Un nom, des chevrons, une virgule, des guillemets, un domaine sans point : refusés, aucun code ne part.
    for shaped in ("x1<moi@gmail.com>", "evil,moi@gmail.com", '"moi"@gmail.com', "moi@gmail"):
        refused = await client.post("/v1/accounts/email-codes", json={"email": shaped})
        assert refused.status_code == 403, shaped
    assert outbox.sent == []
    # Refusées avant de compter : des adresses fausses en série n'usent ni le frein de la machine ni l'envoi du jour.
    for n in range(identity_api.EMAIL_CODES_ADDRESS.count):
        await client.post("/v1/accounts/email-codes", json={"email": f"faux{n}@nulle-part"})
    assert (await client.post("/v1/accounts/email-codes", json={"email": "vraie@exemple.fr"})).status_code == 204


async def test_the_day_counts_only_mails_that_left(
    client: AsyncClient, outbox: Outbox, monkeypatch: pytest.MonkeyPatch
) -> None:
    # Un envoi par jour pour tout le monde, ici : les récupérations sur des identifiants inconnus ne partent pas et ne
    # l'usent pas ; le premier vrai mail le prend, le suivant attend.
    monkeypatch.setattr(identity_api, "EMAIL_CODES_DAY", Limit(1, timedelta(days=1)))
    for handle in ("personne", "inconnu", "fantome"):
        assert (await client.post("/v1/sessions/recover/email-code", json={"handle": handle})).status_code == 204
    assert outbox.sent == []
    assert (await client.post("/v1/accounts/email-codes", json={"email": "vraie@exemple.fr"})).status_code == 204
    assert (await client.post("/v1/accounts/email-codes", json={"email": "autre@exemple.fr"})).status_code == 429


async def test_codes_are_counted_per_mailbox(client: AsyncClient, outbox: Outbox) -> None:
    # Les « +étiquettes » et les points de Gmail ne remettent pas le compteur à zéro.
    answers = [
        (await client.post("/v1/accounts/email-codes", json={"email": f"vic.time+{n}@gmail.com"})).status_code
        for n in range(6)
    ]
    assert answers[:5] == [204] * 5 and answers[5] == 429


async def _account_with_email(client: AsyncClient, outbox: Outbox, handle: str, email: str) -> dict[str, str]:
    await client.post("/v1/accounts/email-codes", json={"email": email})
    code = outbox.last_code(email)
    created = await client.post(
        "/v1/accounts",
        json={
            "handle": handle,
            "display_name": handle.title(),
            "password": TEST_PASSWORD,
            "email": email,
            "email_code": code,
        },
    )
    assert created.status_code == 201, created.text
    await drain()
    return {"Authorization": f"Bearer {created.json()['access_token']}"}


async def test_security_mails_follow_the_account(client: AsyncClient, outbox: Outbox) -> None:
    nour = await _account_with_email(client, outbox, "nour", "nour@example.fr")
    assert "Bienvenue sur Diniz" in outbox.subjects("nour@example.fr")

    # Une nouvelle connexion, un mot de passe changé : un mail à chaque fois.
    await client.post(
        "/v1/sessions", json={"handle": "nour", "password": TEST_PASSWORD}, headers={"X-Diniz-Device": "iPhone, iOS 27"}
    )
    changed = await client.put(
        "/v1/accounts/me/password",
        json={"current_password": TEST_PASSWORD, "new_password": "une autre phrase bien longue"},
        headers=nour,
    )
    assert changed.status_code == 204, changed.text
    await drain()
    subjects = outbox.subjects("nour@example.fr")
    assert "Nouvelle connexion à ton compte Diniz" in subjects and "Ton mot de passe Diniz a changé" in subjects
    assert "iPhone, iOS 27" in next(body for to, s, body in outbox.sent if s.startswith("Nouvelle connexion"))

    # L'adresse change : l'ancienne est prévenue, masquée.
    await client.post("/v1/accounts/me/email", json={"email": "nour.sahli@example.org"}, headers=nour)
    await client.post(
        "/v1/accounts/me/email/confirm", json={"code": outbox.last_code("nour.sahli@example.org")}, headers=nour
    )
    await drain()
    warned = [body for to, s, body in outbox.sent if to == "nour@example.fr" and "adresse" in s]
    assert warned and "no•••@example.org" in warned[-1]

    # La suppression demandée : 30 jours pour changer d'avis.
    deleted = await client.post("/v1/me/deletion", json={"handle": "nour"}, headers=nour)
    assert deleted.status_code in (200, 202, 204), deleted.text
    await drain()
    assert "La suppression de ton compte Diniz est demandée" in outbox.subjects("nour.sahli@example.org")


async def test_no_mail_without_a_verified_address(client: AsyncClient, sign_up: SignUp, outbox: Outbox) -> None:
    await sign_up("sans")
    await client.post("/v1/sessions", json={"handle": "sans", "password": TEST_PASSWORD})
    await drain()
    assert outbox.sent == []


async def test_the_weekly_summary_goes_only_to_who_asked(
    client: AsyncClient, outbox: Outbox, database: Database
) -> None:
    maya = await _account_with_email(client, outbox, "maya", "maya@example.fr")
    await _account_with_email(client, outbox, "tom", "tom@example.fr")
    settings = (await client.get("/v1/me/notification-settings", headers=maya)).json()
    assert settings["weekly_mail"] is False
    saved = await client.put("/v1/me/notification-settings", json={**settings, "weekly_mail": True}, headers=maya)
    assert saved.status_code == 200, saved.text
    async for session in database.session():
        await NotificationService.for_session(session).weekly_mails(datetime.now(UTC))
    await drain()
    # Rien à dire cette semaine : aucun résumé, même demandé ; et jamais à qui ne l'a pas demandé.
    assert "Ta semaine sur Diniz" not in outbox.subjects("maya@example.fr")
    assert "Ta semaine sur Diniz" not in outbox.subjects("tom@example.fr")


async def test_the_weekly_summary_leaves_once_a_week(client: AsyncClient, database: Database) -> None:
    sunday = datetime(2026, 11, 29, 17, 5, tzinfo=UTC)
    async for session in database.session():
        await NotificationService.for_session(session).weekly_mails(sunday)
    async for session in database.session():
        repository = NotificationService.for_session(session)._notifications
        # La semaine est notée : relancé dans l'heure (un redémarrage), le résumé ne repart pas.
        assert await repository.start_weekly_run("2026-W48", sunday) is False


async def test_expired_codes_are_forgotten(client: AsyncClient, outbox: Outbox, database: Database) -> None:
    await client.post("/v1/accounts/email-codes", json={"email": "passant@example.fr"})
    async for session in database.session():
        identity = IdentityService.for_session(session)
        assert await identity.forget_email_codes(datetime.now(UTC)) == 0
        assert await identity.forget_email_codes(datetime.now(UTC) + timedelta(days=2)) == 1


async def test_the_app_language_is_kept_for_mails_sent_later(
    client: AsyncClient, sign_up: SignUp, database: Database
) -> None:
    nadia = await sign_up("nadia")
    assert (
        await client.get("/v1/accounts/me", headers={**nadia, "Accept-Language": "ar-MA,ar;q=0.9"})
    ).status_code == 200
    me = (await client.get("/v1/accounts/me", headers={**nadia, "Accept-Language": "ar"})).json()
    async for session in database.session():
        import uuid

        assert await IdentityService.for_session(session).mail_language(uuid.UUID(me["id"])) == "ar"
