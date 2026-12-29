from datetime import UTC, datetime, timedelta

import pytest
from httpx import AsyncClient

from app.core import attempts as attempts_module
from app.core.attempts import Attempts, Limit
from app.modules.identity import api as identity_api
from app.modules.identity import passwords
from app.modules.identity import service as identity_service
from tests.conftest import TEST_PASSWORD, SignUp

NEW_PASSWORD = "une autre phrase de test"


async def _login(client: AsyncClient, handle: str, password: str) -> tuple[int, dict[str, object]]:
    response = await client.post("/v1/sessions", json={"handle": handle, "password": password})
    return response.status_code, response.json() if response.content else {}


async def test_signup_requires_a_long_enough_password(client: AsyncClient) -> None:
    short = await client.post("/v1/accounts", json={"handle": "lina", "display_name": "Lina", "password": "court"})
    assert short.status_code == 422
    missing = await client.post("/v1/accounts", json={"handle": "lina", "display_name": "Lina"})
    assert missing.status_code == 422


async def test_login_gives_a_new_token_on_another_device(client: AsyncClient, sign_up: SignUp) -> None:
    first = await sign_up("lina")
    status, body = await _login(client, "Lina", TEST_PASSWORD)  # identifiant insensible à la casse
    assert status == 201 and body["account"]["handle"] == "lina"  # type: ignore[index]
    second = {"Authorization": f"Bearer {body['access_token']}"}
    assert second != first
    for headers in (first, second):  # les deux appareils restent connectés
        assert (await client.get("/v1/accounts/me", headers=headers)).status_code == 200
    me = (await client.get("/v1/accounts/me", headers=second)).json()
    assert me["has_password"] is True and "password_hash" not in me and "password" not in me


async def test_wrong_password_and_unknown_handle_give_the_same_answer(client: AsyncClient, sign_up: SignUp) -> None:
    await sign_up("lina")
    wrong = await _login(client, "lina", "pas le bon mot de passe")
    unknown = await _login(client, "personne", "pas le bon mot de passe")
    assert wrong == unknown
    assert wrong[0] == 401 and wrong[1]["message"] == "Identifiant ou mot de passe incorrect."


async def test_too_many_failures_slow_down_the_machine_not_the_account(
    client: AsyncClient, sign_up: SignUp, monkeypatch: pytest.MonkeyPatch
) -> None:
    await sign_up("lina")
    for _ in range(identity_api.LOGIN_PAIR.count):
        assert (await _login(client, "lina", "mauvais mot de passe"))[0] == 401
    # cette machine est freinée sur cet identifiant, même avec le bon mot de passe…
    slowed = await _login(client, "lina", TEST_PASSWORD)
    assert slowed[0] == 429 and "quart d'heure" in slowed[1]["message"]  # type: ignore[operator]
    # … mais le compte n'est pas bloqué : le frein ne tient qu'à la machine, et passe avec le temps
    later = datetime.now(UTC) + identity_api.LOGIN_PAIR.window + timedelta(seconds=1)
    monkeypatch.setattr(attempts_module, "now", lambda: later)
    assert (await _login(client, "lina", TEST_PASSWORD))[0] == 201
    # Le frein de la machine, tous identifiants confondus, dure une heure : il ne promet pas un quart d'heure.
    for n in range(identity_api.LOGIN_ADDRESS.count):
        await _login(client, f"personne{n}", "mauvais mot de passe")
    held = await _login(client, "lina", TEST_PASSWORD)
    assert held[0] == 429 and "plus tard" in held[1]["message"]  # type: ignore[operator]


def test_the_brake_counts_per_machine_and_per_handle(monkeypatch: pytest.MonkeyPatch) -> None:
    attempts = Attempts()
    limit = Limit(3, timedelta(minutes=15))
    for _ in range(3):
        attempts.record(["login:1.2.3.4:lina"])
    assert attempts.blocked([("login:1.2.3.4:lina", limit)])
    assert not attempts.blocked([("login:5.6.7.8:lina", limit)])  # depuis son téléphone, Lina se connecte toujours
    attempts.clear(["login:1.2.3.4:lina"])
    assert not attempts.blocked([("login:1.2.3.4:lina", limit)])


async def test_a_recovery_code_resets_a_forgotten_password(client: AsyncClient) -> None:
    created = await client.post(
        "/v1/accounts",
        json={"handle": "nadia", "display_name": "Nadia", "password": TEST_PASSWORD},
        headers={"X-Diniz-Device": "iPhone, iOS 27"},
    )
    body = created.json()
    codes = body["recovery_codes"]
    assert len(codes) == 10 and len(set(codes)) == 10 and all(len(c) == 9 and c[4] == "-" for c in codes)
    old = {"Authorization": f"Bearer {body['access_token']}"}
    me = (await client.get("/v1/accounts/me", headers=old)).json()
    assert me["recovery_codes_left"] == 10

    def recover(code: str, password: str = NEW_PASSWORD) -> dict[str, str]:
        return {"handle": "@Nadia", "code": code, "new_password": password}

    wrong = await client.post("/v1/sessions/recover", json=recover("aaaa-aaaa"))
    assert wrong.status_code == 401 and wrong.json()["message"] == "Identifiant ou code de secours incorrect."
    easy = await client.post("/v1/sessions/recover", json=recover(codes[0], "1234567890"))
    assert easy.status_code == 403  # trop facile : le code n'est pas consommé
    # recopié en majuscules, sans tiret : il passe
    ok = await client.post("/v1/sessions/recover", json=recover(codes[0].replace("-", " ").upper()))
    assert ok.status_code == 201
    new = {"Authorization": f"Bearer {ok.json()['access_token']}"}
    assert (await client.get("/v1/accounts/me", headers=old)).status_code == 401  # les autres appareils sont partis
    assert (await client.get("/v1/accounts/me", headers=new)).json()["recovery_codes_left"] == 9
    assert (await client.post("/v1/sessions/recover", json=recover(codes[0]))).status_code == 401  # une seule fois
    assert (await _login(client, "nadia", NEW_PASSWORD))[0] == 201
    activity = (await client.get("/v1/me/notifications", headers=new)).json()
    assert activity[0]["kind"] == "new_login"
    # de nouveaux codes : les anciens ne valent plus
    fresh = (await client.post("/v1/accounts/me/recovery-codes", headers=new)).json()["codes"]
    assert len(fresh) == 10 and not set(fresh) & set(codes)
    assert (await client.post("/v1/sessions/recover", json=recover(codes[1]))).status_code == 401
    # la liste collée entière (« Copier les codes ») : le premier code encore valable sert
    pasted = await client.post("/v1/sessions/recover", json=recover("\n".join(fresh), "encore une autre phrase"))
    assert pasted.status_code == 201
    left = await client.get("/v1/accounts/me", headers={"Authorization": f"Bearer {pasted.json()['access_token']}"})
    assert left.json()["recovery_codes_left"] == 9
    shape = await client.post("/v1/sessions/recover", json=recover("nadia"))
    assert shape.status_code == 403 and "k7m2-9qx4" in shape.json()["message"]


async def test_my_devices_and_their_expiry(
    client: AsyncClient, sign_up: SignUp, monkeypatch: pytest.MonkeyPatch
) -> None:
    phone = await sign_up("lina")
    tablet = await client.post(
        "/v1/sessions", json={"handle": "lina", "password": TEST_PASSWORD}, headers={"X-Diniz-Device": "Pixel 8"}
    )
    tablet_auth = {"Authorization": f"Bearer {tablet.json()['access_token']}"}
    devices = (await client.get("/v1/accounts/me/sessions", headers=phone)).json()
    assert len(devices) == 2 and [d["current"] for d in devices].count(True) == 1
    pixel = next(d for d in devices if d["device"] == "Pixel 8")
    assert not pixel["current"]
    # la tablette reçoit l'alerte de la nouvelle connexion
    alerts = (await client.get("/v1/me/notifications", headers=phone)).json()
    assert alerts[0]["kind"] == "new_login" and alerts[0]["title"] == "Pixel 8"
    # déconnecter le Pixel depuis le téléphone
    assert (await client.delete(f"/v1/accounts/me/sessions/{pixel['id']}", headers=phone)).status_code == 204
    assert (await client.get("/v1/accounts/me", headers=tablet_auth)).status_code == 401
    assert (await client.delete(f"/v1/accounts/me/sessions/{pixel['id']}", headers=phone)).status_code == 404
    # inactive 60 jours, une connexion expire
    later = datetime.now(UTC) + identity_service.SESSION_IDLE + timedelta(days=1)
    monkeypatch.setattr(identity_service, "now", lambda: later)
    expired = await client.get("/v1/accounts/me", headers=phone)
    assert expired.status_code == 401 and "expiré" in expired.json()["message"]


async def test_a_password_too_easy_to_guess_is_refused(client: AsyncClient) -> None:
    for password in ("azertyuiop", "1111111111", "motdepasse", "abcdefghijkl", "karim12345"):
        refused = await client.post(
            "/v1/accounts", json={"handle": "karim", "display_name": "Karim", "password": password}
        )
        assert refused.status_code == 403, password
        assert "trop facile" in refused.json()["message"]


def test_old_password_hashes_are_redone_with_the_new_settings() -> None:
    old = "scrypt$16384$8$1$" + "A" * 24 + "$" + "B" * 88
    assert passwords.needs_rehash(old) and not passwords.needs_rehash(passwords.hash_password(TEST_PASSWORD))


async def test_logout_revokes_only_this_device(client: AsyncClient, sign_up: SignUp) -> None:
    phone = await sign_up("lina")
    _, body = await _login(client, "lina", TEST_PASSWORD)
    tablet = {"Authorization": f"Bearer {body['access_token']}"}
    assert (await client.delete("/v1/sessions/current", headers=phone)).status_code == 204
    assert (await client.get("/v1/accounts/me", headers=phone)).status_code == 401
    assert (await client.get("/v1/accounts/me", headers=tablet)).status_code == 200
    assert (await client.delete("/v1/sessions/current")).status_code == 401


async def test_changing_the_password_signs_out_the_other_devices(client: AsyncClient, sign_up: SignUp) -> None:
    phone = await sign_up("lina")
    _, body = await _login(client, "lina", TEST_PASSWORD)
    tablet = {"Authorization": f"Bearer {body['access_token']}"}

    wrong = await client.put(
        "/v1/accounts/me/password",
        json={"current_password": "faux faux faux", "new_password": NEW_PASSWORD},
        headers=phone,
    )
    assert wrong.status_code == 403

    changed = await client.put(
        "/v1/accounts/me/password",
        json={"current_password": TEST_PASSWORD, "new_password": NEW_PASSWORD},
        headers=phone,
    )
    assert changed.status_code == 204
    assert (await client.get("/v1/accounts/me", headers=phone)).status_code == 200  # cet appareil reste connecté
    assert (await client.get("/v1/accounts/me", headers=tablet)).status_code == 401  # les autres sont déconnectés
    assert (await _login(client, "lina", TEST_PASSWORD))[0] == 401
    assert (await _login(client, "lina", NEW_PASSWORD))[0] == 201


def test_passwords_are_hashed_with_a_salt() -> None:
    from app.modules.identity.passwords import hash_password, verify_password

    first, second = hash_password(TEST_PASSWORD), hash_password(TEST_PASSWORD)
    assert first != second and TEST_PASSWORD not in first  # sel aléatoire, jamais en clair
    assert verify_password(TEST_PASSWORD, first) and not verify_password("autre chose", first)
    assert not verify_password(TEST_PASSWORD, None)


async def test_handle_check_for_signup_and_login(client: AsyncClient, sign_up: SignUp) -> None:
    await sign_up("lina.photo")
    taken = (await client.get("/v1/accounts/handles/@Lina.Photo")).json()
    assert taken == {
        "handle": "lina.photo",
        "valid": True,
        "available": False,
        "display_name": "Lina.Photo",
        "refusal": "",
    }
    free = (await client.get("/v1/accounts/handles/nouveau_nom")).json()
    assert free["valid"] and free["available"] and free["display_name"] == ""
    invalid = (await client.get("/v1/accounts/handles/ab")).json()
    assert not invalid["valid"] and not invalid["available"]
