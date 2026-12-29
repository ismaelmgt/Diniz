"""Projets ouverts : rôles, candidatures, invitations, conversation d'équipe, profil pro et collaborations."""

import pytest
from httpx import AsyncClient

from tests.conftest import SignUp, upload_image


@pytest.fixture
def sign_up(client: AsyncClient, sign_up: SignUp) -> SignUp:
    """Ici, chaque compte a son profil pro activé : les projets lui sont ouverts."""

    async def _pro(handle: str) -> dict[str, str]:
        headers = await sign_up(handle)
        assert (await client.put("/v1/pro/status", json={"enabled": True}, headers=headers)).status_code == 200
        return headers

    return _pro


async def _project(client: AsyncClient, owner: dict[str, str]) -> dict[str, object]:
    response = await client.post(
        "/v1/projects",
        json={
            "title": "Les nuits de Belleville",
            "pitch": "Trois inconnus dans un bar qui ferme.",
            "kind": "Court métrage",
            "city": "Paris",
            "my_role": "Réalisation",
            "where": "both",
            "shoot_start": "2027-01-12",
            "shoot_end": "2027-01-18",
            "means": "small",
            "roles": [
                {
                    "name": "Montage",
                    "compensation": "paid",
                    "amount": "600 €",
                    "level": "confirmed",
                    "ask_sample": True,
                },
                {"name": "Musique", "places": 2},
            ],
        },
        headers=owner,
    )
    assert response.status_code == 201, response.text
    return dict(response.json())


async def test_apply_accept_and_team_chat(client: AsyncClient, sign_up: SignUp) -> None:
    lina, nora, sami = await sign_up("lina"), await sign_up("nora"), await sign_up("sami")
    project = await _project(client, lina)
    roles = project["roles"]
    assert isinstance(roles, list)
    assert roles[0]["member_handle"] == "lina" and roles[1]["member_handle"] == ""
    assert [r["name"] for r in roles] == ["Réalisation", "Montage", "Musique", "Musique"]  # 2 places de musique
    assert roles[1]["compensation"] == "paid" and roles[1]["amount"] == "600 €" and project["where"] == "both"
    open_list = (await client.get("/v1/projects", headers=nora)).json()
    assert [p["title"] for p in open_list] == ["Les nuits de Belleville"]

    montage = roles[1]["id"]
    refused = await client.post(f"/v1/projects/{project['id']}/roles/{montage}/apply", json={}, headers=nora)
    assert refused.status_code == 403  # ce rôle demande un extrait
    applied = await client.post(
        f"/v1/projects/{project['id']}/roles/{montage}/apply",
        json={"message": "Dispo", "sample_media_id": await upload_image(client, nora)},
        headers=nora,
    )
    assert applied.json()["roles"][1]["i_applied"] is True
    await client.post(
        f"/v1/projects/{project['id']}/roles/{montage}/apply",
        json={"sample_media_id": await upload_image(client, sami)},
        headers=sami,
    )
    pending = (await client.get(f"/v1/projects/{project['id']}/applications", headers=lina)).json()
    assert [a["applicant"]["handle"] for a in pending] == ["nora", "sami"]
    assert pending[0]["sample_kind"] == "image" and pending[0]["sample_url"]
    assert (await client.get(f"/v1/projects/{project['id']}/applications", headers=nora)).json() == []

    # Seul le porteur répond à une candidature.
    assert (await client.post(f"/v1/projects/applications/{pending[0]['id']}/accept", headers=nora)).status_code == 404
    accepted = await client.post(f"/v1/projects/applications/{pending[0]['id']}/accept", headers=lina)
    assert accepted.json()["status"] == "accepted"
    detail = (await client.get(f"/v1/projects/{project['id']}", headers=nora)).json()
    assert detail["my_place"] == "member" and detail["roles"][1]["member_handle"] == "nora"
    assert (await client.get(f"/v1/projects/{project['id']}/applications", headers=lina)).json() == []

    # La conversation est réservée à l'équipe.
    said = await client.post(f"/v1/projects/{project['id']}/messages", json={"text": "Bienvenue"}, headers=lina)
    assert said.status_code == 201
    chat = (await client.get(f"/v1/projects/{project['id']}/messages", headers=nora)).json()
    assert [(m["is_system"], m["author"]["handle"], m["is_mine"]) for m in chat] == [
        (True, "nora", True),
        (False, "lina", False),
    ]
    assert chat[0]["text"] == "@nora a rejoint l'équipe · montage"
    assert (await client.get(f"/v1/projects/{project['id']}/messages", headers=sami)).status_code == 404
    mine = (await client.get("/v1/projects", params={"scope": "mine"}, headers=nora)).json()
    assert len(mine) == 1 and mine[0]["messages_count"] == 2
    inbox = (await client.get("/v1/projects/inbox", headers=lina)).json()
    assert inbox[0]["unread"] == 0 and inbox[0]["last_author"] == "lina"
    await client.post(f"/v1/projects/{project['id']}/messages", json={"text": "Vu"}, headers=nora)
    inbox = (await client.get("/v1/projects/inbox", headers=lina)).json()
    assert inbox[0]["unread"] == 1 and inbox[0]["last_text"] == "Vu"


async def test_invitation_and_pro_profile(client: AsyncClient, sign_up: SignUp) -> None:
    lina, nora = await sign_up("lina"), await sign_up("nora")
    project = await _project(client, lina)
    roles = project["roles"]
    assert isinstance(roles, list)
    invited = await client.post(
        f"/v1/projects/{project['id']}/roles/{roles[2]['id']}/invite", json={"handle": "@nora"}, headers=lina
    )
    assert invited.status_code == 200
    invitations = (await client.get("/v1/projects/invitations", headers=nora)).json()
    assert invitations[0]["invited"] is True and invitations[0]["project_title"] == "Les nuits de Belleville"
    assert (
        await client.post(f"/v1/projects/applications/{invitations[0]['id']}/accept", headers=lina)
    ).status_code == 404
    assert (
        await client.post(f"/v1/projects/applications/{invitations[0]['id']}/accept", headers=nora)
    ).status_code == 200

    # Profil pro : ce que la personne déclare, et ses collaborations tirées des crédits.
    await client.put("/v1/pro", json={"roles": ["Montage", "Étalonnage"], "city": "Paris"}, headers=nora)
    await client.post(
        "/v1/contents",
        json={
            "title": "Rivage\nsuite",
            "media_id": await upload_image(client, lina),
            "credits": [{"handle": "nora", "role": "au montage"}],
        },
        headers=lina,
    )
    # Un crédit ne compte qu'une fois confirmé par la personne créditée.
    assert (await client.get("/v1/pro/nora", headers=lina)).json()["collaborations"] == []
    pending = (await client.get("/v1/credits/pending", headers=nora)).json()
    assert [(c["title"], c["role"], c["by_handle"]) for c in pending] == [("Rivage", "au montage", "lina")]
    assert (await client.post(f"/v1/credits/{pending[0]['id']}/confirm", headers=nora)).status_code == 204
    assert (await client.get("/v1/credits/pending", headers=nora)).json() == []
    profile = (await client.get("/v1/pro/nora", headers=lina)).json()
    assert profile["roles"] == ["Montage", "Étalonnage"] and profile["city"] == "Paris"
    assert [(c["title"], c["role"], [p["handle"] for p in c["partners"]]) for c in profile["collaborations"]] == [
        ("Rivage", "au montage", ["lina"])
    ]
    assert (await client.get("/v1/pro/lina", headers=lina)).json()["is_me"] is True


async def test_closed_applications(client: AsyncClient, sign_up: SignUp, monkeypatch: pytest.MonkeyPatch) -> None:
    lina, nora = await sign_up("lina"), await sign_up("nora")
    body = {"title": "Passé", "my_role": "Réalisation", "apply_until": "2020-01-01", "roles": [{"name": "Son"}]}
    # Une date limite déjà passée ne se choisit pas.
    assert (await client.post("/v1/projects", json=body, headers=lina)).status_code == 403
    project = (await client.post("/v1/projects", json={**body, "apply_until": "2099-06-30"}, headers=lina)).json()
    # Le jour passe : les candidatures se ferment, et le projet quitte Découvrir.
    monkeypatch.setattr("app.modules.projects.service._today", lambda: "2099-07-01")
    late = await client.post(
        f"/v1/projects/{project['id']}/roles/{project['roles'][1]['id']}/apply", json={}, headers=nora
    )
    assert late.status_code == 409
    assert project["id"] not in [p["id"] for p in (await client.get("/v1/projects", headers=nora)).json()]


async def test_a_project_needs_a_title_named_roles_and_dates_in_order(client: AsyncClient, sign_up: SignUp) -> None:
    lina = await sign_up("lina")
    body = {"title": "Clip", "my_role": "Réalisation", "roles": [{"name": "Son"}]}
    for bad in ({"title": "   "}, {"my_role": " "}, {"roles": [{"name": "  "}]}):
        assert (await client.post("/v1/projects", json={**body, **bad}, headers=lina)).status_code == 403
    reversed_dates = {"shoot_start": "2027-05-10", "shoot_end": "2027-05-01"}
    assert (await client.post("/v1/projects", json={**body, **reversed_dates}, headers=lina)).status_code == 403


async def test_a_declined_application_waits_before_coming_back(client: AsyncClient, sign_up: SignUp) -> None:
    lina, nora = await sign_up("lina"), await sign_up("nora")
    project = await _project(client, lina)
    montage = next(r for r in project["roles"] if r["name"] == "Montage")  # type: ignore[union-attr]
    path = f"/v1/projects/{project['id']}"
    sample = await upload_image(client, nora)
    await client.post(f"{path}/roles/{montage['id']}/apply", json={"sample_media_id": sample}, headers=nora)
    application = (await client.get(f"{path}/applications", headers=lina)).json()[0]
    await client.post(f"/v1/projects/applications/{application['id']}/decline", headers=lina)
    again = await client.post(f"{path}/roles/{montage['id']}/apply", json={"sample_media_id": sample}, headers=nora)
    assert again.status_code == 409 and "30 jours" in again.json()["message"]


async def test_pro_visibility_access_and_talents(client: AsyncClient, sign_up: SignUp) -> None:
    lina, nora, sami = await sign_up("lina"), await sign_up("nora"), await sign_up("sami")
    await client.put(
        "/v1/pro",
        json={"roles": ["Montage"], "city": "Paris", "available": True, "rhythms": ["weekend"], "terms": ["paid"]},
        headers=nora,
    )
    await client.put("/v1/pro", json={"roles": ["Voix"], "visibility": "accepted"}, headers=sami)
    talents = (await client.get("/v1/pro/search", params={"q": "mont"}, headers=lina)).json()
    assert [t["handle"] for t in talents] == ["nora"] and talents[0]["locked"] is False
    locked = (await client.get("/v1/pro/sami", headers=lina)).json()
    assert locked["locked"] is True and locked["roles"] == []
    asked = (await client.post("/v1/pro/sami/access", headers=lina)).json()
    assert asked["access_requested"] is True
    requests = (await client.get("/v1/pro/access/requests", headers=sami)).json()
    assert [r["requester"]["handle"] for r in requests] == ["lina"]
    assert (await client.get("/v1/pro/sami", headers=sami)).json()["pending_access"] == 1
    await client.post(f"/v1/pro/access/{requests[0]['id']}/accept", headers=sami)
    opened = (await client.get("/v1/pro/sami", headers=lina)).json()
    assert opened["locked"] is False and opened["roles"] == ["Voix"]
    await client.put("/v1/pro", json={"visibility": "nobody"}, headers=nora)
    assert (await client.get("/v1/pro/nora", headers=lina)).status_code == 404
    assert (await client.get("/v1/pro/search", headers=lina)).json()[0]["handle"] == "sami"


async def test_declined_credit_and_structure(client: AsyncClient, sign_up: SignUp) -> None:
    lina, sami = await sign_up("lina"), await sign_up("sami")
    work = await client.post(
        "/v1/contents",
        json={
            "title": "Ombres",
            "media_id": await upload_image(client, lina),
            "credits": [{"handle": "sami", "role": "au son"}],
        },
        headers=lina,
    )
    assert work.json()["credits"][0]["confirmed"] is False
    pending = (await client.get("/v1/credits/pending", headers=sami)).json()
    assert (await client.post(f"/v1/credits/{pending[0]['id']}/decline", headers=sami)).status_code == 204
    # Refusé : le crédit disparaît de l'œuvre et ne compte nulle part.
    assert (await client.get(f"/v1/contents/{work.json()['id']}", headers=lina)).json()["credits"] == []
    await client.put("/v1/pro/status", json={"enabled": True}, headers=sami)
    assert (await client.get("/v1/pro/sami", headers=lina)).json()["collaborations"] == []
    assert (await client.post(f"/v1/credits/{pending[0]['id']}/confirm", headers=sami)).status_code == 404

    # Structure : SIRET contrôlé, nom montré aux autres seulement une fois vérifié.
    bad = await client.put(
        "/v1/pro", json={"structure_name": "Studio Rivage", "siret": "123 456 789 00012"}, headers=lina
    )
    assert bad.status_code == 403
    saved = await client.put(
        "/v1/pro", json={"structure_name": "Studio Rivage", "siret": "732 829 320 00074"}, headers=lina
    )
    mine = saved.json()
    assert (mine["structure"], mine["structure_status"], mine["siret"]) == (
        "Studio Rivage",
        "pending",
        "73282932000074",
    )
    seen = (await client.get("/v1/pro/lina", headers=sami)).json()
    assert (seen["structure"], seen["structure_status"], seen["siret"]) == ("", "none", "")


async def test_invitations_cannot_be_spammed_and_can_be_withdrawn(client: AsyncClient, sign_up: SignUp) -> None:
    lina, nora = await sign_up("lina"), await sign_up("nora")
    project = await _project(client, lina)
    roles = project["roles"]
    assert isinstance(roles, list)
    montage, musique = roles[1]["id"], roles[2]["id"]
    invite = f"/v1/projects/{project['id']}/roles/{montage}/invite"
    assert (await client.post(invite, json={"handle": "nora"}, headers=lina)).status_code == 200
    # Une seule invitation en attente par personne et par projet, même sur un autre rôle.
    again = await client.post(invite, json={"handle": "nora"}, headers=lina)
    assert again.status_code == 409 and "déjà une invitation" in again.json()["message"]
    other = await client.post(
        f"/v1/projects/{project['id']}/roles/{musique}/invite", json={"handle": "nora"}, headers=lina
    )
    assert other.status_code == 409

    # Le porteur voit l'invitation envoyée et peut la retirer ; elle disparaît chez Nora.
    sent = [
        a for a in (await client.get(f"/v1/projects/{project['id']}/applications", headers=lina)).json() if a["invited"]
    ]
    assert [a["applicant"]["handle"] for a in sent] == ["nora"]
    assert (await client.post(f"/v1/projects/applications/{sent[0]['id']}/withdraw", headers=nora)).status_code == 404
    assert (await client.post(f"/v1/projects/applications/{sent[0]['id']}/withdraw", headers=lina)).status_code == 204
    assert (await client.get("/v1/projects/invitations", headers=nora)).json() == []

    # Après un refus, il faut attendre avant de réinviter.
    assert (await client.post(invite, json={"handle": "nora"}, headers=lina)).status_code == 200
    pending = (await client.get("/v1/projects/invitations", headers=nora)).json()
    await client.post(f"/v1/projects/applications/{pending[0]['id']}/decline", headers=nora)
    later = await client.post(invite, json={"handle": "nora"}, headers=lina)
    assert later.status_code == 409 and "décliné" in later.json()["message"]


async def test_pro_profile_is_opt_in(client: AsyncClient, sign_up: SignUp) -> None:
    lina, nora = await sign_up("lina"), await sign_up("nora")
    await client.put("/v1/pro/status", json={"enabled": False}, headers=nora)
    # Sans profil pro : rien à voir pour les autres, absente de Talents, et les projets lui sont fermés.
    project = await _project(client, lina)
    roles = project["roles"]
    assert isinstance(roles, list)
    closed = await client.post(
        f"/v1/projects/{project['id']}/roles/{roles[1]['id']}/invite", json={"handle": "nora"}, headers=lina
    )
    assert closed.status_code == 409 and "pas de profil Collab" in closed.json()["message"]
    refused = await client.post(
        "/v1/projects", json={"title": "x", "my_role": "y", "roles": [{"name": "z"}]}, headers=nora
    )
    assert refused.status_code == 403
    missing = await client.get("/v1/pro/nora", headers=lina)
    assert missing.status_code == 404 and "pas de profil Collab" in missing.json()["message"]
    assert (await client.get("/v1/pro", headers=nora)).json()["enabled"] is False
    assert [t["handle"] for t in (await client.get("/v1/pro/search", headers=lina)).json()] == []

    enabled = (await client.put("/v1/pro/status", json={"enabled": True}, headers=nora)).json()
    assert enabled["enabled"] is True
    assert (await client.get("/v1/pro/nora", headers=lina)).status_code == 200
    assert [t["handle"] for t in (await client.get("/v1/pro/search", headers=lina)).json()] == ["nora"]

    # Le désactiver cache la face Pro sans rien effacer.
    await client.put("/v1/pro", json={"roles": ["Montage"], "city": "Paris"}, headers=nora)
    await client.put("/v1/pro/status", json={"enabled": False}, headers=nora)
    assert (await client.get("/v1/pro/nora", headers=lina)).status_code == 404
    again = (await client.put("/v1/pro/status", json={"enabled": True}, headers=nora)).json()
    assert again["roles"] == ["Montage"] and again["city"] == "Paris"


async def test_availability_is_chosen_then_said_in_one_sentence(client: AsyncClient, sign_up: SignUp) -> None:
    lina, nora, omar = await sign_up("lina"), await sign_up("nora"), await sign_up("omar")
    await client.put(
        "/v1/pro",
        json={"roles": ["Image"], "available": True, "rhythms": ["evenings", "weekend"], "terms": ["paid", "exchange"]},
        headers=nora,
    )
    await client.put("/v1/pro", json={"roles": ["Image"], "available": True, "available_from": "2099-03"}, headers=omar)

    mine = (await client.get("/v1/pro/nora", headers=nora)).json()
    assert (
        mine["available"] is True
        and mine["rhythms"] == ["weekend", "evenings"]
        and mine["terms"] == ["paid", "exchange"]
    )
    assert mine["availability"] == "Disponible maintenant · le week-end, le soir · rémunéré ou échange"
    later = (await client.get("/v1/pro/omar", headers=omar)).json()
    assert later["availability"] == "Disponible dès mars 2099"

    available = (await client.get("/v1/pro/search", params={"available": True}, headers=lina)).json()
    assert [t["handle"] for t in available] == ["nora"]
    wrong = await client.put("/v1/pro", json={"available": True, "available_from": "mars"}, headers=nora)
    assert wrong.status_code == 422


PRO_ACCEPTED = {"roles": ["Voix"], "visibility": "accepted"}


async def test_pro_access_request_reaches_activity_and_answer(client: AsyncClient, sign_up: SignUp) -> None:
    owner, asker = await sign_up("loupro"), await sign_up("nina.pro")
    await client.put("/v1/pro", json=PRO_ACCEPTED, headers=owner)
    await client.post("/v1/pro/loupro/access", headers=asker)
    await client.post("/v1/pro/loupro/access", headers=asker)  # une seule ligne, même en insistant
    lines = (await client.get("/v1/me/notifications", headers=owner)).json()
    assert [(n["kind"], n["actor_handle"]) for n in lines] == [("pro_access_request", "nina.pro")]
    request_id = (await client.get("/v1/pro/access/requests", headers=owner)).json()[0]["id"]
    assert (await client.post(f"/v1/pro/access/{request_id}/accept", headers=owner)).status_code == 204
    assert (await client.get("/v1/me/notifications", headers=owner)).json() == []
    asker_lines = (await client.get("/v1/me/notifications", headers=asker)).json()
    assert [(n["kind"], n["actor_handle"]) for n in asker_lines] == [("pro_access_opened", "loupro")]


async def test_pro_access_refusal_stays_silent(client: AsyncClient, sign_up: SignUp) -> None:
    owner, asker = await sign_up("lou.refus"), await sign_up("nina.refus")
    await client.put("/v1/pro", json=PRO_ACCEPTED, headers=owner)
    await client.post("/v1/pro/lou.refus/access", headers=asker)
    request_id = (await client.get("/v1/pro/access/requests", headers=owner)).json()[0]["id"]
    await client.post(f"/v1/pro/access/{request_id}/decline", headers=owner)
    assert (await client.get("/v1/me/notifications", headers=owner)).json() == []
    assert (await client.get("/v1/me/notifications", headers=asker)).json() == []
    assert (await client.get("/v1/pro/lou.refus", headers=asker)).json()["access_requested"] is True


async def test_release_is_a_month_not_free_text(client: AsyncClient, sign_up: SignUp) -> None:
    lina = await sign_up("lina.sortie")
    base = {"title": "Court", "my_role": "Réalisation", "roles": [{"name": "Montage"}]}
    ok = await client.post("/v1/projects", json=base | {"release": "2027-03"}, headers=lina)
    assert ok.status_code == 201 and ok.json()["release"] == "2027-03"
    for wrong in ("mars 2027", "2027-13", "h"):
        assert (await client.post("/v1/projects", json=base | {"release": wrong}, headers=lina)).status_code == 422


async def test_discover_says_where_my_role_is_missing_and_what_is_near(client: AsyncClient, sign_up: SignUp) -> None:
    lina, nora, sami = await sign_up("lina"), await sign_up("nora"), await sign_up("sami")
    await _project(client, lina)
    await client.put("/v1/pro", json={"roles": ["Montage", "Étalonnage"], "city": "Paris, France"}, headers=nora)
    await client.put("/v1/pro", json={"roles": ["Voix"], "city": "Lyon"}, headers=sami)

    seen_by_nora = (await client.get("/v1/projects", headers=nora)).json()[0]
    assert (seen_by_nora["missing_role"], seen_by_nora["near"]) == ("Montage", True)
    seen_by_sami = (await client.get("/v1/projects", headers=sami)).json()[0]
    assert (seen_by_sami["missing_role"], seen_by_sami["near"]) == ("", False)
    # Le porteur ne se voit pas proposer un rôle de son propre projet.
    assert (await client.get("/v1/projects", params={"scope": "mine"}, headers=lina)).json()[0]["missing_role"] == ""


async def test_talents_for_my_free_roles_and_richer_cards(client: AsyncClient, sign_up: SignUp) -> None:
    lina, nora, sami, iris = await sign_up("lina"), await sign_up("nora"), await sign_up("sami"), await sign_up("iris")
    await _project(client, lina)
    await client.put("/v1/pro", json={"roles": ["Montage"], "city": "Lyon"}, headers=nora)
    await client.put("/v1/pro", json={"roles": ["Montage son"], "city": "Paris"}, headers=sami)
    await client.put("/v1/pro", json={"roles": ["Voix"], "city": "Paris"}, headers=iris)
    work = await client.post(
        "/v1/contents",
        json={"title": "Plan-séquence", "domain": "cinema", "media_id": await upload_image(client, nora)},
        headers=nora,
    )
    assert work.status_code == 201, work.text

    suggestions = (await client.get("/v1/pro/suggestions", headers=lina)).json()
    # Le montage du projet : ceux qui en font, d'abord dans la ville du projet (Paris) ; personne pour la musique.
    assert [(s["role_name"], [t["handle"] for t in s["talents"]]) for s in suggestions] == [
        ("Montage", ["sami", "nora"])
    ]
    nora_card = suggestions[0]["talents"][1]
    assert nora_card["cover_url"] and nora_card["cover_kind"] == "image" and nora_card["art"] == "cinema"
    assert nora_card["palier"] >= 1
    # Seul le porteur a des suggestions pour ses rôles.
    assert (await client.get("/v1/pro/suggestions", headers=nora)).json() == []


async def test_closing_withdraws_what_is_pending_and_nobody_joins_after(client: AsyncClient, sign_up: SignUp) -> None:
    lina, nora, sami = await sign_up("lina"), await sign_up("nora"), await sign_up("sami")
    project = await _project(client, lina)
    roles = [r for r in project["roles"] if not r["member_handle"]]  # type: ignore[index, union-attr]
    path = f"/v1/projects/{project['id']}"
    await client.post(f"{path}/roles/{roles[1]['id']}/invite", json={"handle": "nora"}, headers=lina)
    await client.post(f"{path}/roles/{roles[2]['id']}/apply", json={}, headers=sami)
    invitation = (await client.get("/v1/projects/invitations", headers=nora)).json()[0]

    await client.post(f"{path}/close", headers=lina)
    # L'invitation quitte la liste de l'invitée, la candidature celle du porteur ; et l'accepter est refusé.
    assert (await client.get("/v1/projects/invitations", headers=nora)).json() == []
    assert (await client.get(f"{path}/applications", headers=lina)).json() == []
    late = await client.post(f"/v1/projects/applications/{invitation['id']}/accept", headers=nora)
    assert late.status_code == 409
    assert all(r["member_handle"] in ("", "lina") for r in (await client.get(path, headers=lina)).json()["roles"])


async def test_one_place_per_person_in_a_project(client: AsyncClient, sign_up: SignUp) -> None:
    lina, nora = await sign_up("lina"), await sign_up("nora")
    project = await _project(client, lina)
    path = f"/v1/projects/{project['id']}"
    musique = [r for r in project["roles"] if r["name"] == "Musique"]  # type: ignore[index, union-attr]
    # Nora candidate à deux rôles ; acceptée sur l'un, l'autre lui est fermé.
    await client.post(f"{path}/roles/{musique[0]['id']}/apply", json={}, headers=nora)
    await client.post(f"{path}/roles/{musique[1]['id']}/apply", json={}, headers=nora)
    first, second = (await client.get(f"{path}/applications", headers=lina)).json()
    assert (await client.post(f"/v1/projects/applications/{first['id']}/accept", headers=lina)).status_code == 200
    assert (await client.post(f"/v1/projects/applications/{second['id']}/accept", headers=lina)).status_code == 409
    # Membre, elle ne candidate plus à un autre rôle du projet.
    montage = next(r for r in project["roles"] if r["name"] == "Montage")  # type: ignore[union-attr]
    again = await client.post(f"{path}/roles/{montage['id']}/apply", json={}, headers=nora)
    assert again.status_code == 409
    held = [r["name"] for r in (await client.get(path, headers=lina)).json()["roles"] if r["member_handle"] == "nora"]
    assert held == ["Musique"]


async def test_an_invitation_needs_a_collab_profile_to_be_accepted(client: AsyncClient, sign_up: SignUp) -> None:
    lina, nora = await sign_up("lina"), await sign_up("nora")
    project = await _project(client, lina)
    role = next(r for r in project["roles"] if r["name"] == "Montage")  # type: ignore[union-attr]
    await client.post(f"/v1/projects/{project['id']}/roles/{role['id']}/invite", json={"handle": "nora"}, headers=lina)
    invitation = (await client.get("/v1/projects/invitations", headers=nora)).json()[0]
    await client.put("/v1/pro/status", json={"enabled": False}, headers=nora)
    refused = await client.post(f"/v1/projects/applications/{invitation['id']}/accept", headers=nora)
    assert refused.status_code == 403


async def test_project_steps_reach_the_activity(client: AsyncClient, sign_up: SignUp) -> None:
    lina, nora, sami = await sign_up("lina"), await sign_up("nora"), await sign_up("sami")
    project = await _project(client, lina)
    path = f"/v1/projects/{project['id']}"
    musique = [r for r in project["roles"] if r["name"] == "Musique"]  # type: ignore[index, union-attr]

    async def kinds(who: dict[str, str]) -> list[tuple[str, str, str]]:
        rows = (await client.get("/v1/me/notifications", headers=who)).json()
        return [(n["kind"], n["actor_handle"], n["title"]) for n in rows]

    await client.post(f"{path}/roles/{musique[0]['id']}/apply", json={}, headers=nora)
    await client.post(f"{path}/roles/{musique[1]['id']}/invite", json={"handle": "sami"}, headers=lina)
    title = "Les nuits de Belleville"
    assert ("project_application", "nora", title) in await kinds(lina)
    assert ("project_invitation", "lina", title) in await kinds(sami)

    application = (await client.get(f"{path}/applications", headers=lina)).json()[0]
    await client.post(f"/v1/projects/applications/{application['id']}/accept", headers=lina)
    assert ("project_welcome", "lina", title) in await kinds(nora)
    invitation = (await client.get("/v1/projects/invitations", headers=sami)).json()[0]
    await client.post(f"/v1/projects/applications/{invitation['id']}/accept", headers=sami)
    assert ("project_joined", "sami", title) in await kinds(lina)
    # Un refus reste muet.
    assert not any(k[0] == "project_application" for k in await kinds(nora))


async def test_the_owner_edits_reopens_and_pushes_back_the_deadline(
    client: AsyncClient, sign_up: SignUp, monkeypatch: pytest.MonkeyPatch
) -> None:
    lina, nora = await sign_up("lina"), await sign_up("nora")
    project = await _project(client, lina)
    path = f"/v1/projects/{project['id']}"
    edit = {"title": "Les nuits de Ménilmontant", "city": "Casablanca", "shoot_start": "2027-02-01",
            "shoot_end": "2027-02-05", "apply_until": "2027-01-20"}  # fmt: skip
    edited = await client.put(path, json=edit, headers=lina)
    assert edited.status_code == 200, edited.text
    assert (edited.json()["title"], edited.json()["city"], edited.json()["apply_until"]) == (
        "Les nuits de Ménilmontant",
        "Casablanca",
        "2027-01-20",
    )
    # Seul le porteur corrige, et pas avec des dates à l'envers.
    assert (await client.put(path, json=edit, headers=nora)).status_code == 404
    backwards = {**edit, "shoot_end": "2027-01-01"}
    assert (await client.put(path, json=backwards, headers=lina)).status_code == 403

    # Fermé trop tôt, il se rouvre ; une date limite passée entre-temps s'efface.
    await client.post(f"{path}/close", headers=lina)
    monkeypatch.setattr("app.modules.projects.service._today", lambda: "2027-03-01")
    reopened = (await client.post(f"{path}/reopen", headers=lina)).json()
    assert reopened["is_open"] is True and reopened["apply_until"] == ""
    assert project["id"] in [p["id"] for p in (await client.get("/v1/projects", headers=nora)).json()]
