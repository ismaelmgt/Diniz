"""Les licences d'œuvres : l'offre (éteinte par défaut, grille fixe), qui peut vendre (18 ans, ni son de la
bibliothèque, ni œuvre floutée), l'accord des co-auteurs, la répartition au centime, l'achat vérifié (transaction
neuve), le certificat et le fichier gardés après le retrait de l'œuvre, et les revenus du mois."""

import uuid
from datetime import UTC, datetime
from fractions import Fraction
from pathlib import Path
from zoneinfo import ZoneInfo

import pytest
from httpx import ASGITransport, AsyncClient, Response

from app.core.config import Settings
from app.core.db import Database
from app.main import create_app
from app.modules.content.service import ContentService
from app.modules.licences.rules import accord_weights, equal_weights, split
from app.modules.music.models import MusicTrack
from app.modules.music.service import MusicService
from tests.conftest import TEST_PASSWORD, png_bytes
from tests.storekit import notification, sign, transaction, xcode_chain

CHAIN = xcode_chain()


@pytest.fixture
def settings(tmp_path: Path) -> Settings:
    return Settings(
        _env_file=None,
        environment="test",
        accounts_verified_by_default=True,
        signup_requires_email=False,
        media_dir=str(tmp_path / "media"),
        store_accept_xcode=True,
        collab_free_for_all=True,
        licences_open=True,
    )


class Person:
    def __init__(self, handle: str, headers: dict[str, str], account_id: uuid.UUID) -> None:
        self.handle, self.headers, self.id = handle, headers, account_id


async def _person(client: AsyncClient, handle: str, *, adult: bool = True) -> Person:
    created = await client.post(
        "/v1/accounts", json={"handle": handle, "display_name": handle.title(), "password": TEST_PASSWORD}
    )
    assert created.status_code == 201, created.text
    who = Person(
        handle,
        {"Authorization": f"Bearer {created.json()['access_token']}"},
        uuid.UUID(created.json()["account"]["id"]),
    )
    if adult:
        declared = await client.post("/v1/me/licence-seller", json={"adult": True}, headers=who.headers)
        assert declared.status_code == 200 and declared.json()["adult"] and declared.json()["declared_at"]
    return who


async def _photo(client: AsyncClient, creator: Person, title: str, credits: list[dict[str, str]] | None = None) -> str:
    sent = await client.post(
        "/v1/media", files={"file": ("oeuvre.png", png_bytes(), "image/png")}, headers=creator.headers
    )
    assert sent.status_code == 201, sent.text
    body = {"title": title, "media_id": sent.json()["id"], "credits": credits or []}
    published = await client.post("/v1/contents", json=body, headers=creator.headers)
    assert published.status_code == 201, published.text
    return str(published.json()["id"])


def _apple(buyer: Person, product: str) -> str:
    return sign(transaction(buyer.id, product), CHAIN)


async def _buy(client: AsyncClient, buyer: Person, work: str, product: str, jws: str | None = None) -> Response:
    kind = "personal" if ".p" in product else "commercial"
    body = {"content_id": work, "kind": kind, "product_id": product, "apple_jws": jws or _apple(buyer, product)}
    return await client.post("/v1/licences", json=body, headers=buyer.headers)


def test_a_sale_is_split_to_the_cent() -> None:
    # L'exemple du contrat : 4,99 € → 0,75 € pour Apple ou Google, 3,39 € pour les créateurs, 0,85 € pour DINIZ.
    assert split(499, {"karim": Fraction(1)}) == (75, {"karim": 339}, 85)
    # À deux, à parts égales : chacun arrondi au centime inférieur, le reste d'arrondi à DINIZ.
    store, creators, diniz = split(499, equal_weights(["karim", "lina"]))
    assert (store, creators, diniz) == (75, {"karim": 169, "lina": 169}, 86)
    for price in (299, 999, 1999, 4999, 9999):
        store, creators, diniz = split(price, equal_weights(["a", "b", "c"]))
        assert store + sum(creators.values()) + diniz == price and diniz >= 0
    # L'accord de l'atelier : chaque rubrique compte autant.
    weights = accord_weights({"lyrics": {"a": 100}, "music": {"a": 50, "b": 50}, "master": {"b": 100}})
    assert weights == {"a": Fraction(1, 2), "b": Fraction(1, 2)}


async def test_an_offer_needs_adults_and_every_co_author(client: AsyncClient) -> None:
    lina, nora = await _person(client, "lina"), await _person(client, "nora", adult=False)
    sami = await _person(client, "sami")
    work = await _photo(client, lina, "Retour à Tanger", [{"handle": "nora", "role": "à l'image"}])
    credit = (await client.get("/v1/credits/pending", headers=nora.headers)).json()[0]
    assert (await client.post(f"/v1/credits/{credit['id']}/confirm", headers=nora.headers)).status_code == 204

    # Éteint par défaut.
    off = (await client.get(f"/v1/contents/{work}/licence", headers=lina.headers)).json()
    assert off["work_kind"] == "photo" and off["personal_tier"] == "" and off["on_sale"] is False
    assert off["is_author"] and off["refusal_code"] == ""

    # Une grille fixe ; réservé aux auteurs.
    wrong = await client.put(f"/v1/contents/{work}/licence", json={"personal_tier": "p500"}, headers=lina.headers)
    assert wrong.status_code == 400
    stranger = await client.put(f"/v1/contents/{work}/licence", json={"personal_tier": "p499"}, headers=sami.headers)
    assert stranger.status_code == 404

    offer = await client.put(
        f"/v1/contents/{work}/licence",
        json={"personal_tier": "p499", "commercial_tier": "c4999"},
        headers=lina.headers,
    )
    assert offer.status_code == 200, offer.text
    # Nora n'a pas déclaré ses 18 ans : rien ne se vend.
    assert offer.json()["refusal_code"] == "adult" and offer.json()["on_sale"] is False
    # Les autres ne voient rien tant que rien ne s'achète.
    seen = (await client.get(f"/v1/contents/{work}/licence", headers=sami.headers)).json()
    assert seen["personal_tier"] == "" and seen["shares"] == [] and seen["refusal_code"] == ""
    assert (await _buy(client, sami, work, "app.diniz.licence.p499")).status_code == 409

    refused = await client.post(f"/v1/contents/{work}/licence/consent", headers=nora.headers)
    assert refused.status_code == 403 and refused.json()["message"] == "Déclare d'abord avoir 18 ans ou plus."
    await client.post("/v1/me/licence-seller", json={"adult": True}, headers=nora.headers)
    waiting = (await client.get(f"/v1/contents/{work}/licence", headers=nora.headers)).json()
    assert waiting["refusal_code"] == "consent" and waiting["i_must_consent"] is True
    assert {s["handle"]: s["percent"] for s in waiting["shares"]} == {"lina": 50.0, "nora": 50.0}
    assert waiting["from_accord"] is False

    agreed = await client.post(f"/v1/contents/{work}/licence/consent", headers=nora.headers)
    assert agreed.status_code == 200 and agreed.json()["on_sale"] is True
    assert agreed.json()["credit_line"] == "Photo : Lina, Nora"
    seen = (await client.get(f"/v1/contents/{work}/licence", headers=sami.headers)).json()
    assert seen["on_sale"] and seen["personal_product_id"] == "app.diniz.licence.p499"
    assert seen["commercial_price_cents"] == 4999

    # Changer l'offre efface l'accord des co-auteurs : chacun relit la nouvelle.
    changed = await client.put(f"/v1/contents/{work}/licence", json={"personal_tier": "p999"}, headers=lina.headers)
    assert changed.json()["refusal_code"] == "consent"


async def test_what_cannot_be_sold(client: AsyncClient, database: Database, settings: Settings) -> None:
    lina = await _person(client, "lina")
    teen = await _person(client, "teen", adult=False)
    library = await _photo(client, lina, "Avec un morceau libre")
    blurred = await _photo(client, lina, "Floutée")
    async for session in database.session():
        track = MusicTrack(
            id=uuid.uuid4(),
            provider="openverse",
            provider_id="essai-aube",
            title="Aube",
            artist="Lea Martin",
            license="by",
            source_url="https://exemple.org/aube",
            audio_url="https://exemple.org/aube.mp3",
        )
        session.add(track)
        await session.commit()
        await MusicService.for_session(session, settings).record_credits(uuid.UUID(library), [track.id])
        await ContentService.for_session(session, settings).set_warning(uuid.UUID(blurred), "nudite")

    for work, code in ((library, "library"), (blurred, "moderation")):
        state = (await client.get(f"/v1/contents/{work}/licence", headers=lina.headers)).json()
        assert state["refusal_code"] == code and state["refusal"]
        put = await client.put(f"/v1/contents/{work}/licence", json={"personal_tier": "p299"}, headers=lina.headers)
        assert put.status_code == 409 and put.json()["message"] == state["refusal"]

    # Pas de vente avant 18 ans.
    young = await _photo(client, teen, "Premier essai")
    put = await client.put(f"/v1/contents/{young}/licence", json={"personal_tier": "p299"}, headers=teen.headers)
    assert put.status_code == 403


async def test_buying_a_licence_and_keeping_it(client: AsyncClient) -> None:
    hugo, sami = await _person(client, "hugo"), await _person(client, "sami")
    work = await _photo(client, hugo, "Marée haute\nUne photo du port")
    await client.put(f"/v1/contents/{work}/licence", json={"personal_tier": "p499"}, headers=hugo.headers)

    # L'auteur n'achète pas sa propre œuvre ; un autre palier que l'offre est refusé.
    assert (await _buy(client, hugo, work, "app.diniz.licence.p499")).status_code == 409
    assert (await _buy(client, sami, work, "app.diniz.licence.p999")).status_code == 409
    assert (await _buy(client, sami, work, "app.diniz.licence.c1999")).status_code == 409
    # Un achat rattaché à un autre compte.
    foreign = sign(transaction(uuid.uuid4(), "app.diniz.licence.p499"), CHAIN)
    assert (await _buy(client, sami, work, "app.diniz.licence.p499", foreign)).status_code == 403

    jws = _apple(sami, "app.diniz.licence.p499")
    bought = await _buy(client, sami, work, "app.diniz.licence.p499", jws)
    assert bought.status_code == 201, bought.text
    licence = bought.json()
    year = datetime.now(ZoneInfo("Europe/Paris")).year
    assert licence["number"] == f"DZ-{year}-000001"
    assert licence["title"] == "Marée haute" and licence["authors"] == "Hugo" and licence["holder_handle"] == "sami"
    assert licence["kind"] == "personal" and licence["price_cents"] == 499 and licence["platform"] == "apple"
    assert licence["rights_state"] == "off" and len(licence["sha256"]) == 64 and licence["file_extension"] == ".png"
    assert licence["refunded"] is False and licence["credit_required"] is False

    # La même transaction ne sert pas deux fois.
    again = await _buy(client, sami, work, "app.diniz.licence.p499", jws)
    assert again.status_code == 403 and again.json()["message"] == "Cet achat a déjà servi."

    # Les revenus de Hugo : 3,39 € sur 4,99 €.
    revenue = (await client.get("/v1/me/revenue", headers=hugo.headers)).json()
    assert revenue["total_cents"] == 339 and revenue["count"] == 1
    assert revenue["payout"] == {"state": "bientot", "threshold_cents": 2000}
    [sale] = revenue["sales"]
    assert sale["buyer_handle"] == "sami" and sale["amount_cents"] == 339 and sale["title"] == "Marée haute"
    assert (await client.get("/v1/me/revenue", params={"month": "2020-01"}, headers=hugo.headers)).json()["count"] == 0
    assert (await client.get("/v1/me/revenue", params={"month": "janvier"}, headers=hugo.headers)).status_code == 422
    assert (await client.get("/v1/me/revenue", headers=sami.headers)).json()["total_cents"] == 0

    # Hugo retire son œuvre : Sami garde sa licence, son certificat et le fichier original.
    assert (await client.delete(f"/v1/contents/{work}", headers=hugo.headers)).status_code == 204
    assert (await client.get(f"/v1/contents/{work}")).status_code == 404
    [kept] = (await client.get("/v1/me/licences", headers=sami.headers)).json()
    assert kept["id"] == licence["id"] and kept["number"] == licence["number"]
    assert (await client.get(f"/v1/licences/{licence['id']}", headers=sami.headers)).json()["title"] == "Marée haute"
    original = await client.get(f"/v1/licences/{licence['id']}/file", headers=sami.headers)
    assert original.status_code == 200 and original.content == png_bytes()
    assert f"{licence['number']}.png" in original.headers["content-disposition"]
    pdf = await client.get(f"/v1/licences/{licence['id']}/certificate.pdf", headers=sami.headers)
    assert pdf.status_code == 200 and pdf.content.startswith(b"%PDF")
    # Personne d'autre n'y accède.
    assert (await client.get(f"/v1/licences/{licence['id']}", headers=hugo.headers)).status_code == 404
    assert (await client.get(f"/v1/licences/{licence['id']}/file", headers=hugo.headers)).status_code == 404
    # Les revenus restent.
    assert (await client.get("/v1/me/revenue", headers=hugo.headers)).json()["total_cents"] == 339


async def test_co_authors_share_a_sale(client: AsyncClient) -> None:
    karim, lina, nora = await _person(client, "karim"), await _person(client, "lina"), await _person(client, "nora")
    work = await _photo(client, karim, "Lumière basse", [{"handle": "lina", "role": "à l'image"}])
    credit = (await client.get("/v1/credits/pending", headers=lina.headers)).json()[0]
    await client.post(f"/v1/credits/{credit['id']}/confirm", headers=lina.headers)
    await client.put(f"/v1/contents/{work}/licence", json={"commercial_tier": "c4999"}, headers=karim.headers)
    await client.post(f"/v1/contents/{work}/licence/consent", headers=lina.headers)

    bought = await _buy(client, nora, work, "app.diniz.licence.c4999")
    assert bought.status_code == 201, bought.text
    licence = bought.json()
    assert licence["credit_required"] is True and licence["credit_line"] == "Photo : Karim, Lina"
    # 49,99 € : 7,50 € pour la boutique, 42,49 € de net, 33,99 € pour les créateurs (16,99 € chacun).
    for who in (karim, lina):
        assert (await client.get("/v1/me/revenue", headers=who.headers)).json()["total_cents"] == 1699
    month = datetime.now(UTC).astimezone(ZoneInfo("Europe/Paris")).strftime("%Y-%m")
    assert (await client.get("/v1/me/revenue", headers=karim.headers)).json()["month"] == month


async def test_a_refunded_licence_no_longer_counts(client: AsyncClient) -> None:
    hugo, sami = await _person(client, "hugo"), await _person(client, "sami")
    work = await _photo(client, hugo, "Pluie sur Lille")
    await client.put(f"/v1/contents/{work}/licence", json={"personal_tier": "p299"}, headers=hugo.headers)
    paid = transaction(sami.id, "app.diniz.licence.p299", transaction_id="7000")
    bought = await _buy(client, sami, work, "app.diniz.licence.p299", sign(paid, CHAIN))
    assert bought.status_code == 201, bought.text
    assert (await client.get("/v1/me/revenue", headers=hugo.headers)).json()["total_cents"] == 203

    # Apple rembourse l'achat (notification serveur v2) : la licence ne vaut plus, la vente sort des revenus.
    refunded = sign({**paid, "revocationDate": paid["purchaseDate"]}, CHAIN)
    payload = sign(notification("REFUND", refunded), CHAIN)
    assert (await client.post("/v1/store/apple/notifications", json={"signedPayload": payload})).status_code == 200
    licence = (await client.get(f"/v1/licences/{bought.json()['id']}", headers=sami.headers)).json()
    assert licence["refunded"] is True
    assert (await client.get(f"/v1/licences/{licence['id']}/file", headers=sami.headers)).status_code == 403
    revenue = (await client.get("/v1/me/revenue", headers=hugo.headers)).json()
    assert revenue["total_cents"] == 0 and revenue["count"] == 0 and revenue["sales"] == []


async def test_licences_wait_until_the_sale_opens(database: Database, settings: Settings) -> None:
    """En attente (réglage éteint) : rien ne se met en vente ni ne s'achète, et l'auteur lit pourquoi."""
    closed = create_app(settings.model_copy(update={"licences_open": False}), database)
    await database.create_all()
    async with AsyncClient(transport=ASGITransport(app=closed), base_url="http://test") as client:
        lina = await _person(client, "lina")
        work = await _photo(client, lina, "Retour à Tanger")
        refused = await client.put(
            f"/v1/contents/{work}/licence", json={"personal_tier": "p499", "commercial_tier": ""}, headers=lina.headers
        )
        assert refused.status_code == 409 and "bientôt" in refused.json()["message"]
        offer = (await client.get(f"/v1/contents/{work}/licence", headers=lina.headers)).json()
        assert offer["on_sale"] is False and offer["refusal_code"] == "waiting"
        nora = await _person(client, "nora")
        assert (await _buy(client, nora, work, "app.diniz.licence.p499")).status_code == 409
