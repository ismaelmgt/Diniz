"""L'atelier d'un projet : le fil des versions déposées, les notes à un instant précis, la version validée."""

import hashlib
from datetime import UTC, datetime

import pytest
from httpx import AsyncClient

from tests.conftest import SignUp

# Un « export de studio » de test : l'en-tête d'un WAV suivi de silence (jamais un vrai son).
WAV = b"RIFF\x24\x08\x00\x00WAVEfmt " + bytes(2100)


@pytest.fixture
def sign_up(client: AsyncClient, sign_up: SignUp) -> SignUp:
    """Chaque compte a son profil pro activé : les projets lui sont ouverts."""

    async def _pro(handle: str) -> dict[str, str]:
        headers = await sign_up(handle)
        assert (await client.put("/v1/pro/status", json={"enabled": True}, headers=headers)).status_code == 200
        return headers

    return _pro


async def _team(client: AsyncClient, owner: dict[str, str], member: dict[str, str], handle: str) -> str:
    """Un projet du porteur, où `member` est entré sur invitation ; renvoie son identifiant."""
    created = await client.post(
        "/v1/projects",
        json={
            "title": "Nouveau son",
            "kind": "Rap",
            "city": "Paris",
            "my_role": "Paroles",
            "roles": [{"name": "Prod"}],
        },
        headers=owner,
    )
    assert created.status_code == 201, created.text
    project = created.json()
    role = next(r for r in project["roles"] if not r["member_handle"])
    invited = await client.post(
        f"/v1/projects/{project['id']}/roles/{role['id']}/invite", json={"handle": handle}, headers=owner
    )
    assert invited.status_code == 200, invited.text
    invitation = (await client.get("/v1/projects/invitations", headers=member)).json()[0]
    accepted = await client.post(f"/v1/projects/applications/{invitation['id']}/accept", headers=member)
    assert accepted.status_code == 200, accepted.text
    return str(project["id"])


async def _upload(client: AsyncClient, who: dict[str, str], data: bytes, *, finish: bool = True) -> str:
    started = await client.post(
        "/v1/uploads",
        json={"mime": "audio/wav", "size": len(data), "sha256": hashlib.sha256(data).hexdigest()},
        headers=who,
    )
    assert started.status_code == 201, started.text
    upload = started.json()
    await client.put(
        f"/v1/uploads/{upload['id']}/chunk",
        params={"offset": 0},
        content=data,
        headers={**who, "Content-Type": "application/octet-stream"},
    )
    if finish:
        done = await client.post(f"/v1/uploads/{upload['id']}/complete", headers=who)
        assert done.json()["state"] == "pret", done.text
    return str(upload["id"])


async def test_versions_notes_and_validation(client: AsyncClient, sign_up: SignUp) -> None:
    lina, nora, sami = await sign_up("lina"), await sign_up("nora"), await sign_up("sami")
    project = await _team(client, lina, nora, "nora")
    versions = f"/v1/projects/{project}/versions"

    # Un départ, déposé par un membre : son numéro, son auteur, son empreinte, le nom du fichier sans son dossier.
    first = await client.post(
        versions,
        json={"upload_id": await _upload(client, nora, WAV), "label": " Démo voix ", "filename": "/Users/x/demo.wav"},
        headers=nora,
    )
    assert first.status_code == 201, first.text
    v1 = first.json()
    assert (v1["number"], v1["label"], v1["filename"]) == (1, "Démo voix", "demo.wav")
    assert v1["author"]["handle"] == "nora" and v1["sha256"] == hashlib.sha256(WAV).hexdigest()
    assert v1["media"]["kind"] == "audio" and v1["parent_id"] == "" and v1["parent_number"] == 0

    # La suite, faite sur la v1, par le porteur.
    second = await client.post(
        versions,
        json={"upload_id": await _upload(client, lina, WAV + b"prod"), "label": "Prod", "parent_id": v1["id"]},
        headers=lina,
    )
    v2 = second.json()
    assert (v2["number"], v2["parent_number"]) == (2, 1)

    # Un envoi pas fini, ou celui de quelqu'un d'autre, ne devient pas une version.
    unfinished = await _upload(client, nora, WAV + b"pas fini", finish=False)
    assert (
        await client.post(versions, json={"upload_id": unfinished, "label": "Mix"}, headers=nora)
    ).status_code == 409
    lina_upload = await _upload(client, lina, WAV + b"a lina")
    assert (
        await client.post(versions, json={"upload_id": lina_upload, "label": "Mix"}, headers=nora)
    ).status_code == 404

    # Hors de l'équipe, l'atelier n'existe pas.
    assert (await client.get(versions, headers=sami)).status_code == 404
    sami_upload = await _upload(client, sami, WAV + b"sami")
    assert (
        await client.post(versions, json={"upload_id": sami_upload, "label": "Moi"}, headers=sami)
    ).status_code == 404

    # Le fil : la plus récente d'abord ; seul le porteur peut valider.
    listed = (await client.get(versions, headers=nora)).json()
    assert [v["number"] for v in listed["versions"]] == [2, 1] and listed["can_validate"] is False
    assert (await client.get(versions, headers=lina)).json()["can_validate"] is True

    # Les notes, dans l'ordre du morceau ; seul leur auteur les retire.
    notes = f"{versions}/{v2['id']}/notes"
    assert (
        await client.post(notes, json={"at_ms": 92_000, "text": "La caisse claire"}, headers=nora)
    ).status_code == 201
    early = (await client.post(notes, json={"at_ms": 58_000, "text": "Le kick"}, headers=lina)).json()
    assert (await client.post(notes, json={"at_ms": 1_000, "text": "   "}, headers=lina)).status_code == 409
    read = (await client.get(notes, headers=nora)).json()
    assert [n["at_ms"] for n in read] == [58_000, 92_000] and [n["mine"] for n in read] == [False, True]
    assert (await client.delete(f"{notes}/{early['id']}", headers=nora)).status_code == 403
    assert (await client.delete(f"{notes}/{early['id']}", headers=lina)).status_code == 204
    assert (await client.get(notes, headers=sami)).status_code == 404
    assert (await client.get(versions, headers=lina)).json()["versions"][0]["notes_count"] == 1

    # Valider : le porteur seulement ; une autre version validée prend la place de la précédente.
    assert (await client.post(f"{versions}/{v2['id']}/validate", headers=nora)).status_code == 403
    validated = (await client.post(f"{versions}/{v2['id']}/validate", headers=lina)).json()
    assert [v["validated"] for v in validated["versions"]] == [True, False]
    again = (await client.post(f"{versions}/{v1['id']}/validate", headers=lina)).json()
    assert [v["validated"] for v in again["versions"]] == [False, True]

    # Une version d'un autre projet n'est ni complétée ni validée ici.
    other = await _team(client, sami, nora, "nora")
    elsewhere = await client.post(
        f"/v1/projects/{other}/versions",
        json={"upload_id": await _upload(client, sami, WAV + b"ailleurs"), "label": "X"},
        headers=sami,
    )
    foreign = elsewhere.json()["id"]
    assert (await client.post(f"{versions}/{foreign}/validate", headers=lina)).status_code == 404
    mixed = await client.post(
        versions,
        json={"upload_id": await _upload(client, nora, WAV + b"mix"), "label": "Mix", "parent_id": foreign},
        headers=nora,
    )
    assert mixed.status_code == 404


async def test_accord_revisions_and_signatures(client: AsyncClient, sign_up: SignUp) -> None:
    lina, nora, sami = await sign_up("lina"), await sign_up("nora"), await sign_up("sami")
    project = await _team(client, lina, nora, "nora")
    accord = f"/v1/projects/{project}/accord"

    # Pas encore d'accord ; seul le porteur peut en poser un.
    empty = (await client.get(accord, headers=nora)).json()
    assert (empty["revision"], empty["can_edit"], empty["rubrics"]) == (0, False, [])
    shares = {
        "shares": [
            {"rubric": "lyrics", "handle": "@lina", "percent": 100},
            {"rubric": "music", "handle": "lina", "percent": 50},
            {"rubric": "music", "handle": "nora", "percent": 50},
        ]
    }
    assert (await client.put(accord, json=shares, headers=nora)).status_code == 403
    assert (await client.get(accord, headers=sami)).status_code == 404

    # Les parts d'une rubrique font 100 ; seules les personnes de l'équipe en ont ; une part par rubrique.
    bad_total = {"shares": [{"rubric": "music", "handle": "lina", "percent": 60}]}
    assert (await client.put(accord, json=bad_total, headers=lina)).status_code == 409
    outsider = {"shares": [{"rubric": "music", "handle": "sami", "percent": 100}]}
    assert (await client.put(accord, json=outsider, headers=lina)).status_code == 409
    twice = {
        "shares": [
            {"rubric": "music", "handle": "lina", "percent": 50},
            {"rubric": "music", "handle": "lina", "percent": 50},
        ]
    }
    assert (await client.put(accord, json=twice, headers=lina)).status_code == 409

    first = (await client.put(accord, json=shares, headers=lina)).json()
    assert first["revision"] == 1 and [r["rubric"] for r in first["rubrics"]] == ["lyrics", "music"]
    assert [s["person"]["handle"] for s in first["signers"]] == ["lina", "nora"] and first["complete"] is False
    assert first["i_must_sign"] is True and len(first["digest"]) == 64

    # Signer exactement ce qu'on a lu ; une signature sur une autre révision est refusée.
    sign = f"{accord}/sign"
    stale = {"revision": 1, "digest": "0" * 64}
    assert (await client.post(sign, json=stale, headers=nora)).status_code == 409
    signed = (await client.post(sign, json={"revision": 1, "digest": first["digest"]}, headers=nora)).json()
    assert signed["i_must_sign"] is False and signed["complete"] is False
    done = (await client.post(sign, json={"revision": 1, "digest": first["digest"]}, headers=lina)).json()
    assert done["complete"] is True

    # Reposer les mêmes parts ne change rien ; les changer efface les signatures.
    assert (await client.put(accord, json=shares, headers=lina)).json()["revision"] == 1
    changed = {
        "shares": [
            {"rubric": "lyrics", "handle": "lina", "percent": 100},
            {"rubric": "music", "handle": "lina", "percent": 40},
            {"rubric": "music", "handle": "nora", "percent": 60},
        ]
    }
    second = (await client.put(accord, json=changed, headers=lina)).json()
    assert second["revision"] == 2 and second["complete"] is False and second["digest"] != first["digest"]
    assert all(s["signed_at"] == "" for s in second["signers"])
    old = {"revision": 1, "digest": first["digest"]}
    assert (await client.post(sign, json=old, headers=nora)).status_code == 409

    # Seuls ceux qui ont une part signent : sans part de nora, sa signature n'est pas demandée.
    alone = {"shares": [{"rubric": "master", "handle": "lina", "percent": 100}]}
    third = (await client.put(accord, json=alone, headers=lina)).json()
    assert [s["person"]["handle"] for s in third["signers"]] == ["lina"]
    refused = await client.post(sign, json={"revision": 3, "digest": third["digest"]}, headers=nora)
    assert refused.status_code == 403


async def test_accord_sheet(client: AsyncClient, sign_up: SignUp) -> None:
    lina, nora, sami = await sign_up("lina"), await sign_up("nora"), await sign_up("sami")
    project = await _team(client, lina, nora, "nora")
    sheet = f"/v1/projects/{project}/accord/sheet"
    assert (await client.get(sheet, headers=lina)).status_code == 404  # pas encore d'accord
    shares = {
        "shares": [
            {"rubric": "music", "handle": "lina", "percent": 70},
            {"rubric": "music", "handle": "nora", "percent": 30},
        ]
    }
    await client.put(f"/v1/projects/{project}/accord", json=shares, headers=lina)
    pdf = await client.get(sheet, headers=nora)
    assert pdf.status_code == 200 and pdf.headers["content-type"] == "application/pdf"
    assert pdf.content.startswith(b"%PDF") and "repartition-nouveau-son-r1.pdf" in pdf.headers["content-disposition"]
    assert (await client.get(sheet, headers=sami)).status_code == 404


class FakeRegistry:
    """Un registre KHIS Rights de test : il garde ce qu'on y inscrit, et peut ne pas répondre."""

    enabled = True

    def __init__(self) -> None:
        self.up = True
        self.works: dict[str, tuple[str, str]] = {}  # identifiant → (empreinte, identifiant externe)
        self.claims: list[tuple[str, str]] = []

    async def register(self, title: str, work_type: str, sha256: str, filename: str, external_id: str) -> object:
        from app.modules.atelier.rights import Registered

        if not self.up:
            return None
        work_id = f"w{len(self.works) + 1}"
        self.works[work_id] = (sha256, external_id)
        return Registered(work_id=work_id, registered_at=datetime(2026, 11, 23, 21, 14, tzinfo=UTC))

    async def declare(self, work_id: str, policy: str) -> bool:
        if not self.up:
            return False
        self.claims.append((work_id, policy))
        return True

    async def checkpoint(self) -> object:
        from app.modules.atelier.rights import Checkpoint

        return Checkpoint(tree_size=len(self.works), root_hash="ab" * 32) if self.up else None

    async def find(self, sha256: str) -> list[str] | None:
        return [external for digest, external in self.works.values() if digest == sha256] if self.up else None


async def test_protection_registry_policy_and_verify(
    client: AsyncClient, sign_up: SignUp, monkeypatch: pytest.MonkeyPatch
) -> None:
    registry = FakeRegistry()
    monkeypatch.setattr("app.modules.atelier.service.rights_client", lambda settings: registry)
    lina, nora, sami = await sign_up("lina"), await sign_up("nora"), await sign_up("sami")
    project = await _team(client, lina, nora, "nora")
    versions = f"/v1/projects/{project}/versions"
    protection = f"/v1/projects/{project}/protection"

    # Déposer une version l'inscrit au registre, avec la politique par défaut : interdit aux IA.
    v1 = (
        await client.post(versions, json={"upload_id": await _upload(client, nora, WAV), "label": "Démo"}, headers=nora)
    ).json()
    state = (await client.get(protection, headers=nora)).json()
    assert state["available"] is True and state["policy"] == "forbidden" and state["can_edit"] is False
    deposit = state["deposits"][0]
    assert (deposit["number"], deposit["state"], deposit["tree_size"]) == (1, "registered", 1)
    assert registry.works["w1"] == (hashlib.sha256(WAV).hexdigest(), f"diniz:version:{v1['id']}")
    assert registry.claims == [("w1", "forbidden")]

    # Le registre ne répond pas : la version est déposée quand même, en attente ; elle part à la lecture suivante.
    registry.up = False
    data = WAV + b"v2"
    v2 = await client.post(
        versions, json={"upload_id": await _upload(client, lina, data), "label": "Prod"}, headers=lina
    )
    assert v2.status_code == 201
    assert (await client.get(protection, headers=lina)).json()["deposits"][0]["state"] == "pending"
    registry.up = True
    assert (await client.get(protection, headers=lina)).json()["deposits"][0]["state"] == "registered"

    # La politique IA : le porteur seulement ; elle est déclarée pour chaque version déjà déposée.
    assert (await client.put(f"{protection}/policy", json={"policy": "allowed"}, headers=nora)).status_code == 403
    changed = (await client.put(f"{protection}/policy", json={"policy": "conditional"}, headers=lina)).json()
    assert changed["policy"] == "conditional"
    assert sorted(c for c in registry.claims if c[1] == "conditional") == [("w1", "conditional"), ("w2", "conditional")]

    # Vérifier un fichier par son empreinte : la version qu'il est, et s'il est inscrit au registre.
    known = (await client.get(f"{protection}/verify/{hashlib.sha256(data).hexdigest()}", headers=nora)).json()
    assert (known["version_number"], known["label"], known["registered"]) == (2, "Prod", True)
    unknown = (await client.get(f"{protection}/verify/{'0' * 64}", headers=nora)).json()
    assert (unknown["version_number"], unknown["registered"]) == (0, False)
    assert (await client.get(f"{protection}/verify/pas-une-empreinte", headers=nora)).status_code == 422
    assert (await client.get(protection, headers=sami)).status_code == 404


async def test_protection_without_registry(client: AsyncClient, sign_up: SignUp) -> None:
    lina, nora = await sign_up("lina"), await sign_up("nora")
    project = await _team(client, lina, nora, "nora")
    await client.post(
        f"/v1/projects/{project}/versions",
        json={"upload_id": await _upload(client, nora, WAV), "label": "Démo"},
        headers=nora,
    )
    state = (await client.get(f"/v1/projects/{project}/protection", headers=nora)).json()
    assert state["available"] is False and state["deposits"][0]["state"] == "pending"


async def test_a_version_and_an_accord_to_sign_reach_the_team(client: AsyncClient, sign_up: SignUp) -> None:
    lina, nora = await sign_up("lina"), await sign_up("nora")
    project = await _team(client, lina, nora, "nora")

    async def kinds(who: dict[str, str]) -> list[tuple[str, str]]:
        return [(n["kind"], n["actor_handle"]) for n in (await client.get("/v1/me/notifications", headers=who)).json()]

    deposited = await client.post(
        f"/v1/projects/{project}/versions",
        json={"upload_id": await _upload(client, nora, WAV), "label": "Mix"},
        headers=nora,
    )
    assert deposited.status_code == 201, deposited.text
    assert ("atelier_version", "nora") in await kinds(lina)
    assert ("atelier_version", "nora") not in await kinds(nora)

    shares = [
        {"rubric": "master", "handle": "lina", "percent": 50},
        {"rubric": "master", "handle": "nora", "percent": 50},
    ]
    assert (
        await client.put(f"/v1/projects/{project}/accord", json={"shares": shares}, headers=lina)
    ).status_code == 200
    assert ("accord_to_sign", "lina") in await kinds(nora)


async def test_the_owner_tidies_the_notes_of_the_atelier(client: AsyncClient, sign_up: SignUp) -> None:
    lina, nora = await sign_up("lina"), await sign_up("nora")
    project = await _team(client, lina, nora, "nora")
    version = (
        await client.post(
            f"/v1/projects/{project}/versions",
            json={"upload_id": await _upload(client, lina, WAV), "label": "Mix"},
            headers=lina,
        )
    ).json()
    notes = f"/v1/projects/{project}/versions/{version['id']}/notes"
    mine = (await client.post(notes, json={"at_ms": 0, "text": "Le refrain"}, headers=lina)).json()
    theirs = (await client.post(notes, json={"at_ms": 10, "text": "Plus fort"}, headers=nora)).json()
    assert theirs["can_remove"] is True and theirs["mine"] is True
    seen = {n["text"]: n["can_remove"] for n in (await client.get(notes, headers=nora)).json()}
    assert seen == {"Le refrain": False, "Plus fort": True}
    # Le membre ne retire pas la note du porteur ; le porteur retire celle du membre.
    assert (await client.delete(f"{notes}/{mine['id']}", headers=nora)).status_code == 403
    assert (await client.delete(f"{notes}/{theirs['id']}", headers=lina)).status_code == 204


async def test_a_member_leaves_and_the_accord_waits_for_the_owner(client: AsyncClient, sign_up: SignUp) -> None:
    lina, nora = await sign_up("lina"), await sign_up("nora")
    project = await _team(client, lina, nora, "nora")
    accord = f"/v1/projects/{project}/accord"
    shares = [
        {"rubric": "master", "handle": "lina", "percent": 60},
        {"rubric": "master", "handle": "nora", "percent": 40},
    ]
    await client.put(accord, json={"shares": shares}, headers=lina)

    assert (await client.post(f"/v1/projects/{project}/leave", headers=lina)).status_code == 403  # le porteur reste
    assert (await client.post(f"/v1/projects/{project}/leave", headers=nora)).status_code == 204
    # Hors de l'équipe : plus d'atelier, son rôle est libre, ses parts sortent de l'accord, à compléter.
    assert (await client.get(accord, headers=nora)).status_code == 404
    roles = (await client.get(f"/v1/projects/{project}", headers=lina)).json()["roles"]
    assert [r["member_handle"] for r in roles] == ["lina", ""]
    state = (await client.get(accord, headers=lina)).json()
    assert state["revision"] == 2 and state["balanced"] is False and state["complete"] is False
    assert state["i_must_sign"] is False
    signing = await client.post(accord + "/sign", json={"revision": 2, "digest": state["digest"]}, headers=lina)
    assert signing.status_code == 409


async def test_the_owner_removes_a_member(client: AsyncClient, sign_up: SignUp) -> None:
    lina, nora = await sign_up("lina"), await sign_up("nora")
    await sign_up("sami")  # un compte qui n'est pas de l'équipe
    project = await _team(client, lina, nora, "nora")
    assert (await client.post(f"/v1/projects/{project}/members/lina/remove", headers=nora)).status_code == 403
    assert (await client.post(f"/v1/projects/{project}/members/sami/remove", headers=lina)).status_code == 404
    assert (await client.post(f"/v1/projects/{project}/members/nora/remove", headers=lina)).status_code == 204
    assert (await client.get(f"/v1/projects/{project}/versions", headers=nora)).status_code == 404


async def test_a_wrong_file_leaves_the_thread_and_an_empty_project_can_be_deleted(
    client: AsyncClient, sign_up: SignUp
) -> None:
    lina, nora = await sign_up("lina"), await sign_up("nora")
    project = await _team(client, lina, nora, "nora")
    versions = f"/v1/projects/{project}/versions"
    wrong = (
        await client.post(versions, json={"upload_id": await _upload(client, nora, WAV), "label": "Oups"}, headers=nora)
    ).json()
    assert wrong["can_withdraw"] is True
    # Un projet qui a une version ne se supprime pas.
    assert (await client.delete(f"/v1/projects/{project}", headers=lina)).status_code == 409
    left = (await client.delete(f"{versions}/{wrong['id']}", headers=nora)).json()
    assert left["versions"] == []
    # Sans version ni signature : supprimé, il n'existe plus pour personne.
    assert (await client.delete(f"/v1/projects/{project}", headers=nora)).status_code == 403
    assert (await client.delete(f"/v1/projects/{project}", headers=lina)).status_code == 204
    assert (await client.get(f"/v1/projects/{project}", headers=lina)).status_code == 404
    assert project not in [p["id"] for p in (await client.get("/v1/projects?scope=mine", headers=nora)).json()]
