"""Les noms qu'un profil ne peut pas porter, et la description d'une image modifiable après publication."""

import pytest
from httpx import AsyncClient

from app.core.config import Settings
from app.core.db import Database
from app.modules.identity.names import refusal
from tests.conftest import TEST_PASSWORD, SignUp
from tests.test_creation import _publish
from tests.test_drafts import _jpeg, _send


@pytest.mark.parametrize(
    "name",
    [
        "pedo",
        "p3d0_lover",
        "pédophile",
        "xs.pedo",
        "H1tl3r",
        "neo_nazi",
        "nazis",
        "isis",
        "daesh_fr",
        "benladen",
        "whitepower",
        "kkk",
        "user1488",
        "terrrroriste",
        "peeedo",
        "Sieg Heil",
        "jihadiste",
        "p.e.d.o",
        "zoophile",
    ],
)
def test_names_against_the_charter_are_refused(name: str) -> None:
    assert refusal(name)


@pytest.mark.parametrize("name", ["diniz", "DINIZ", "admin", "le.moderateur", "Modération"])
def test_names_of_the_team_are_reserved(name: str) -> None:
    assert refusal(name) == "Ce nom est réservé à l'équipe de Diniz."


@pytest.mark.parametrize(
    "name",
    [
        "thiago.diniz",
        "torpedo",
        "speedo_fan",
        "pedologue",
        "therapist",
        "violon",
        "Nazir",
        "Nazim",
        "Nazih",
        "crisis_art",
        "kkkk",
        "antinazi",
        "anti_terrorisme",
        "Steve Reich",
        "jihad.music",
        "Le Niger",
        "nazionale",
        "badminton",
        "support_de_cours",
        "Pedro",
    ],
)
def test_honest_names_pass(name: str) -> None:
    assert refusal(name) is None


async def test_signup_and_profile_refuse_those_names(client: AsyncClient, sign_up: SignUp) -> None:
    refused = await client.post(
        "/v1/accounts", json={"handle": "h1tler_88", "display_name": "Ana", "password": TEST_PASSWORD}
    )
    assert refused.status_code == 403 and "charte" in refused.text
    refused = await client.post(
        "/v1/accounts", json={"handle": "ana_b", "display_name": "Daesh", "password": TEST_PASSWORD}
    )
    assert refused.status_code == 403

    checked = (await client.get("/v1/accounts/handles/diniz")).json()
    assert checked["valid"] is False and checked["refusal"] == "Ce nom est réservé à l'équipe de Diniz."
    assert (await client.get("/v1/accounts/handles/ana_libre")).json()["refusal"] == ""

    ana = await sign_up("ana")
    renamed = await client.put("/v1/me/profile", json={"display_name": "Pedo Bear"}, headers=ana)
    assert renamed.status_code == 403


async def test_the_image_description_can_change_after_publishing(
    client: AsyncClient, sign_up: SignUp, database: Database, settings: Settings
) -> None:
    ana = await sign_up("ana")
    photo = await _send(client, ana, _jpeg(), "image/jpeg")
    work = (await _publish(client, ana, database, settings, media=[{"upload_id": photo["id"]}], alt_text="Une vague"))[
        "work"
    ]
    assert work["alt_text"] == "Une vague"

    # Sans description dans la demande, elle reste ; avec, elle change.
    kept = await client.patch(f"/v1/contents/{work['id']}", json={"title": "Marée", "credits": []}, headers=ana)
    assert kept.status_code == 200 and kept.json()["alt_text"] == "Une vague"
    changed = await client.patch(
        f"/v1/contents/{work['id']}",
        json={"title": "Marée", "credits": [], "alt_text": "  Une vague grise sur des rochers noirs  "},
        headers=ana,
    )
    assert changed.json()["alt_text"] == "Une vague grise sur des rochers noirs"
