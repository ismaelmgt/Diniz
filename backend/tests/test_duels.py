"""Battles, version D : un thème, deux œuvres, le public choisit avec son aura (24 h pour créer, 24 h pour voter)."""

import uuid
from datetime import UTC, datetime, timedelta
from typing import Any

import pytest
from httpx import AsyncClient

from app.core.config import Settings
from app.core.db import Database
from app.modules.battles import rules as duel_rules
from app.modules.battles import service as battle_service
from app.modules.drafts.service import DraftService
from tests.conftest import SignUp, upload_image

REAL = datetime.now(UTC)


def _at(monkeypatch: pytest.MonkeyPatch, moment: datetime) -> None:
    """L'horloge des battles ; les dons d'aura, eux, gardent l'heure réelle (le vote doit donc l'encadrer)."""
    monkeypatch.setattr(battle_service, "now", lambda: moment)


async def _play(client: AsyncClient, who: dict[str, str], domain: str = "cinema") -> Any:
    response = await client.post("/v1/battles/play", json={"domain": domain}, headers=who)
    assert response.status_code == 200, response.text
    return response.json()


async def _duel(client: AsyncClient, who: dict[str, str], opponent: str, domain: str = "cinema") -> Any:
    response = await client.post("/v1/battles/duel", json={"domain": domain, "opponent": opponent}, headers=who)
    assert response.status_code == 201, response.text
    return response.json()


async def _respond(client: AsyncClient, who: dict[str, str], battle_id: str, accept: bool = True) -> Any:
    response = await client.post(f"/v1/battles/{battle_id}/respond", json={"accept": accept}, headers=who)
    assert response.status_code == 200, response.text
    return response.json()


async def _enter(client: AsyncClient, who: dict[str, str], battle_id: str, title: str) -> Any:
    media_id = await upload_image(client, who)
    response = await client.post(
        f"/v1/battles/{battle_id}/entry", json={"title": title, "media_id": media_id}, headers=who
    )
    assert response.status_code == 200, response.text
    return response.json()


async def _detail(client: AsyncClient, battle_id: str, who: dict[str, str] | None = None) -> Any:
    response = await client.get(f"/v1/battles/{battle_id}", headers=who or {})
    assert response.status_code == 200, response.text
    return response.json()


async def _mine(client: AsyncClient, who: dict[str, str], battle_id: str) -> str:
    """L'œuvre de ce participant (lui seul la reconnaît)."""
    return str(next(e for e in (await _detail(client, battle_id, who))["entries"] if e["mine"])["content"]["id"])


async def _give(client: AsyncClient, who: dict[str, str], content_id: str, points: int = 3) -> None:
    response = await client.post(
        f"/v1/contents/{content_id}/aura", json={"points": points, "watched_ratio": 1}, headers=who
    )
    assert response.status_code == 200, response.text


async def _started_duel(
    client: AsyncClient, monkeypatch: pytest.MonkeyPatch, a: dict[str, str], b: dict[str, str], b_handle: str
) -> Any:
    """Un duel accepté 30 h avant maintenant : sa création finit dans le passé (−6 h), son vote dans 18 h."""
    _at(monkeypatch, REAL - timedelta(hours=30))
    duel = await _duel(client, a, b_handle)
    return await _respond(client, b, duel["id"])


def test_the_rules_seasons_levels_and_themes() -> None:
    autumn = duel_rules.season_of(datetime(2026, 11, 22, tzinfo=UTC))
    assert autumn.key == "2026-automne" and autumn.ends_at == datetime(2026, 12, 21, tzinfo=UTC)
    winter = duel_rules.season_of(datetime(2027, 1, 5, tzinfo=UTC))
    assert winter.key == "2026-hiver" and duel_rules.previous_season(winter).key == "2026-automne"
    up, down = duel_rules.elo(1000, 1000)
    assert up == pytest.approx(1016) and down == pytest.approx(984)
    assert duel_rules.can_pair(1000, 1100, timedelta(0)) and not duel_rules.can_pair(1000, 1400, timedelta(0))
    assert duel_rules.can_pair(1000, 1400, timedelta(hours=3))  # l'écart toléré s'élargit avec l'attente
    assert duel_rules.clean_theme("  « La   nuit »  ") == "La nuit"
    assert duel_rules.same_theme("La nuit", "la  NUIT") and not duel_rules.same_theme("La nuit", "Le jour")
    proposed = ["Le port", "Rouge", "Racines"]
    assert duel_rules.ranked({"Racines": 2, "Rouge": 2}, proposed) == ["Rouge", "Racines", "Le port"]
    assert duel_rules.chosen({"Racines": 3, "Le port": 1}, proposed) == "Racines"
    assert duel_rules.chosen({}, proposed) == "Le port"  # sans voix : le premier proposé
    assert duel_rules.chosen({}, []) == ""  # personne n'a rien proposé : thème libre


async def test_play_waits_then_pairs_two_creators(client: AsyncClient, sign_up: SignUp) -> None:
    nadia, karim = await sign_up("nadia"), await sign_up("karim")
    waiting = await _play(client, nadia)
    assert waiting["phase"] == "waiting" and waiting["kind"] == "play" and waiting["opponent"] == []
    assert waiting["theme"] == "Thème libre"  # personne n'avait proposé de thème la veille
    assert (await _play(client, nadia))["id"] == waiting["id"]  # déjà en recherche : la même attente
    paired = await _play(client, karim)
    assert paired["id"] == waiting["id"] and paired["phase"] == "creating"
    assert paired["opponent"][0]["handle"] == "nadia"
    activity = (await client.get("/v1/me/notifications", headers=nadia)).json()
    assert activity[0]["kind"] == "duel_started" and activity[0]["actor_handle"] == "karim"


async def test_a_challenge_starts_the_24_hours_when_accepted(client: AsyncClient, sign_up: SignUp) -> None:
    nadia, karim = await sign_up("nadia"), await sign_up("karim")
    duel = await _duel(client, nadia, "karim")
    assert duel["phase"] == "invited" and duel["opponent"][0]["handle"] == "karim"
    started = await _respond(client, karim, duel["id"])
    assert started["phase"] == "creating"
    vote = datetime.fromisoformat(started["vote_starts_at"])
    ends = datetime.fromisoformat(started["ends_at"])
    assert ends - vote == timedelta(hours=24)
    refused = await client.post("/v1/battles/duel", json={"domain": "cinema", "opponent": "nadia"}, headers=nadia)
    assert refused.status_code == 403  # pas soi-même


async def test_entries_stay_sealed_until_the_vote(
    client: AsyncClient, sign_up: SignUp, monkeypatch: pytest.MonkeyPatch
) -> None:
    nadia, karim = await sign_up("nadia"), await sign_up("karim")
    duel = await _started_duel(client, monkeypatch, nadia, karim, "karim")
    _at(monkeypatch, REAL - timedelta(hours=29))
    await _enter(client, nadia, duel["id"], "Aube")
    assert (await _detail(client, duel["id"], karim))["entries"] == []  # l'autre ne voit rien
    assert len((await _detail(client, duel["id"], nadia))["entries"]) == 1  # moi, la mienne
    assert all(item["content"]["title"] != "Aube" for item in (await client.get("/v1/feed/recent")).json())
    # La deuxième œuvre arrive 1 h avant la fin de la création : le vote commence aussitôt, pour 24 h.
    _at(monkeypatch, REAL - timedelta(hours=7))
    both = await _enter(client, karim, duel["id"], "Crépuscule")
    assert datetime.fromisoformat(both["vote_starts_at"]) == REAL - timedelta(hours=7)
    assert datetime.fromisoformat(both["ends_at"]) == REAL + timedelta(hours=17)
    _at(monkeypatch, REAL)
    voting = await _detail(client, duel["id"])
    assert voting["phase"] == "voting" and len(voting["entries"]) == 2
    assert {e["author"]["display_name"] for e in voting["entries"]} == {"Participation anonyme"}
    late = await client.post(
        f"/v1/battles/{duel['id']}/entry", json={"title": "Trop tard", "media_id": "x"}, headers=nadia
    )
    assert late.status_code in (403, 409, 422)


async def test_one_entry_only_wins_by_forfeit(
    client: AsyncClient, sign_up: SignUp, monkeypatch: pytest.MonkeyPatch
) -> None:
    nadia, karim = await sign_up("nadia"), await sign_up("karim")
    duel = await _started_duel(client, monkeypatch, nadia, karim, "karim")
    _at(monkeypatch, REAL - timedelta(hours=29))
    await _enter(client, nadia, duel["id"], "Seule")
    _at(monkeypatch, REAL)
    closed = await _detail(client, duel["id"], nadia)
    assert closed["phase"] == "closed" and closed["entries"][0]["rank"] == 1
    season = (await client.get("/v1/battles/season", params={"domain": "cinema"}, headers=nadia)).json()
    assert season["me"][0]["wins"] == 1 and season["ranking"][0]["person"]["handle"] == "nadia"


async def test_aura_decides_then_revenge_then_the_belle(
    client: AsyncClient, sign_up: SignUp, monkeypatch: pytest.MonkeyPatch
) -> None:
    nadia, karim, public = await sign_up("nadia"), await sign_up("karim"), await sign_up("public")
    duel = await _started_duel(client, monkeypatch, nadia, karim, "karim")
    _at(monkeypatch, REAL - timedelta(hours=7))
    await _enter(client, nadia, duel["id"], "Aube")
    await _enter(client, karim, duel["id"], "Crépuscule")
    _at(monkeypatch, REAL)
    await _give(client, public, await _mine(client, nadia, duel["id"]))
    _at(monkeypatch, REAL + timedelta(hours=19))
    closed = await _detail(client, duel["id"], public)
    assert closed["phase"] == "closed" and closed["my_flair"] is True
    winner = closed["entries"][0]
    assert winner["author"]["handle"] == "nadia" and winner["rank"] == 1 and winner["points"] > 0
    lost = await _detail(client, duel["id"], karim)
    assert lost["score"] == [0, 1] and lost["rematch"] == "revenge"
    assert (await _detail(client, duel["id"], nadia))["rematch"] == ""  # le gagnant ne demande pas de revanche

    # La revanche : même thème, l'autre accepte, et le public donne cette fois à Karim.
    _at(monkeypatch, REAL - timedelta(hours=30))
    revenge = (await client.post(f"/v1/battles/{duel['id']}/rematch", headers=karim)).json()
    assert revenge["kind"] == "revenge" and revenge["round"] == 2 and revenge["theme"] == duel["theme"]
    await _respond(client, nadia, revenge["id"])
    _at(monkeypatch, REAL - timedelta(hours=7))
    await _enter(client, nadia, revenge["id"], "Midi")
    await _enter(client, karim, revenge["id"], "Minuit")
    _at(monkeypatch, REAL)
    await _give(client, public, await _mine(client, karim, revenge["id"]))
    _at(monkeypatch, REAL + timedelta(hours=19))
    even = await _detail(client, revenge["id"], nadia)
    assert even["score"] == [1, 1] and even["rematch"] == "belle"
    belle = (await client.post(f"/v1/battles/{revenge['id']}/rematch", headers=nadia)).json()
    assert belle["kind"] == "belle" and belle["round"] == 3
    season = (await client.get("/v1/battles/season", params={"domain": "cinema"}, headers=public)).json()
    assert season["flair"] == 2


async def test_theme_of_the_day_and_the_vote_for_tomorrow(
    client: AsyncClient, sign_up: SignUp, monkeypatch: pytest.MonkeyPatch
) -> None:
    nadia, karim, lina = await sign_up("nadia"), await sign_up("karim"), await sign_up("lina")
    _at(monkeypatch, datetime(2026, 11, 22, 10, tzinfo=UTC))
    themes = (await client.get("/v1/battles/themes", params={"domain": "musique"}, headers=nadia)).json()
    # aucune liste écrite à l'avance : sans proposition la veille, le jour est à thème libre
    assert themes["today"] == {**themes["today"], "theme": "Thème libre", "free": True} and themes["keys"] == []

    async def propose(who: dict[str, str], theme: str) -> Any:
        return await client.post("/v1/battles/themes/propose", json={"domain": "musique", "theme": theme}, headers=who)

    mine = (await propose(nadia, "  Lumière d'hiver ")).json()
    assert mine["keys"] == ["Lumière d'hiver"] and mine["my_proposal"] == mine["my_vote"] == "Lumière d'hiver"
    assert (await propose(karim, "la nuit")).status_code == 200
    # le même thème, écrit autrement : pas de doublon, lina le soutient
    same = (await propose(lina, "« La  Nuit »")).json()
    assert same["keys"] == ["la nuit", "Lumière d'hiver"] and same["my_vote"] == "la nuit" and same["my_proposal"] == ""
    assert (await propose(nadia, "Rouge")).status_code == 403  # un thème par personne et par jour
    assert (await propose(lina, "x")).status_code == 403  # trop court
    stranger = await client.post(
        "/v1/battles/themes/vote", json={"domain": "musique", "theme": "Pas proposé"}, headers=nadia
    )
    assert stranger.status_code == 403
    _at(monkeypatch, datetime(2026, 11, 23, 9, tzinfo=UTC))
    tomorrow = (await client.get("/v1/battles/themes", params={"domain": "musique"})).json()
    assert tomorrow["today"]["theme"] == "la nuit" and tomorrow["today"]["free"] is False  # 2 soutiens contre 1
    assert tomorrow["keys"] == []  # les propositions pour le surlendemain repartent de zéro


async def test_a_challenge_can_bring_its_own_theme(client: AsyncClient, sign_up: SignUp) -> None:
    nadia, karim = await sign_up("nadia"), await sign_up("karim")
    response = await client.post(
        "/v1/battles/duel", json={"domain": "cinema", "opponent": "karim", "theme": "Le port de Tanger"}, headers=nadia
    )
    assert response.status_code == 201 and response.json()["theme"] == "Le port de Tanger"
    activity = (await client.get("/v1/me/notifications", headers=karim)).json()
    assert activity[0]["kind"] == "challenge" and activity[0]["title"] == "Le port de Tanger"
    short = await client.post(
        "/v1/battles/duel", json={"domain": "photo", "opponent": "karim", "theme": "x"}, headers=nadia
    )
    assert short.status_code == 403


async def test_home_puts_the_most_followed_duel_at_the_top(
    client: AsyncClient, sign_up: SignUp, monkeypatch: pytest.MonkeyPatch
) -> None:
    nadia, karim = await sign_up("nadia"), await sign_up("karim")
    lina, sofia, fan = await sign_up("lina"), await sign_up("sofia"), await sign_up("fan")
    first = await _started_duel(client, monkeypatch, nadia, karim, "karim")
    second = await _started_duel(client, monkeypatch, lina, sofia, "sofia")
    _at(monkeypatch, REAL - timedelta(hours=7))
    for who, battle, title in ((nadia, first, "Un"), (karim, first, "Deux"), (lina, second, "Trois")):
        await _enter(client, who, battle["id"], title)
    await _enter(client, sofia, second["id"], "Quatre")
    _at(monkeypatch, REAL)
    await _give(client, fan, await _mine(client, lina, second["id"]))
    home = (await client.get("/v1/battles/home", params={"domain": "cinema"}, headers=fan)).json()
    assert home["featured"][0]["id"] == second["id"] and home["featured"][0]["featured"] is True
    assert home["to_vote"] == 1  # il a déjà soutenu l'un des deux duels
    mine = (await client.get("/v1/battles/home", params={"domain": "cinema"}, headers=nadia)).json()
    assert [d["id"] for d in mine["mine"]] == [first["id"]]


async def test_a_studio_creation_becomes_the_entry(
    client: AsyncClient,
    sign_up: SignUp,
    monkeypatch: pytest.MonkeyPatch,
    database: Database,
    settings: Settings,
) -> None:
    nadia, karim = await sign_up("nadia"), await sign_up("karim")
    duel = await _started_duel(client, monkeypatch, nadia, karim, "karim")
    _at(monkeypatch, REAL - timedelta(hours=29))
    draft_id = str(uuid.uuid4())
    image = await _studio_upload(client, nadia)
    body = {
        "version": 0,
        "text": "Aube",
        "salon": "photo",
        "media": [{"upload_id": image, "edit": {}}],
        "battle_id": duel["id"],
    }
    saved = await client.put(f"/v1/drafts/{draft_id}", json=body, headers=nadia)
    assert saved.status_code == 200 and saved.json()["battle_id"] == duel["id"]
    await client.post(f"/v1/drafts/{draft_id}/publish", json={"key": "duel-aube"}, headers=nadia)
    async for session in database.session():
        await DraftService.for_session(session, settings).tick(datetime.now(UTC))
    mine = await _detail(client, duel["id"], nadia)
    assert mine["my_entry_sent"] and mine["entries"][0]["content"]["domain"] == "cinema"  # le salon du duel
    # Karim ne peut pas glisser une œuvre du studio dans un duel qui n'est pas le sien.
    lina = await sign_up("lina")
    other = str(uuid.uuid4())
    image2 = await _studio_upload(client, lina)
    body2 = {**body, "media": [{"upload_id": image2, "edit": {}}]}
    await client.put(f"/v1/drafts/{other}", json=body2, headers=lina)
    refused = await client.post(f"/v1/drafts/{other}/publish", json={"key": "intrus-du-duel"}, headers=lina)
    assert refused.status_code == 403, refused.text


async def _studio_upload(client: AsyncClient, who: dict[str, str]) -> str:
    import hashlib
    import io

    from PIL import Image

    buffer = io.BytesIO()
    Image.new("RGB", (64, 48), (120, 40, 200)).save(buffer, format="JPEG")
    data = buffer.getvalue()
    started = await client.post(
        "/v1/uploads",
        json={"mime": "image/jpeg", "size": len(data), "sha256": hashlib.sha256(data).hexdigest()},
        headers=who,
    )
    upload = started.json()
    if upload["state"] != "pret":
        await client.put(
            f"/v1/uploads/{upload['id']}/chunk",
            params={"offset": 0},
            content=data,
            headers={**who, "Content-Type": "application/octet-stream"},
        )
        await client.post(f"/v1/uploads/{upload['id']}/complete", headers=who)
    return str(upload["id"])


async def test_withdrawing_before_the_vote(
    client: AsyncClient, sign_up: SignUp, monkeypatch: pytest.MonkeyPatch
) -> None:
    nadia, karim = await sign_up("nadia"), await sign_up("karim")
    lina, omar = await sign_up("lina"), await sign_up("omar")

    async def withdraw(who: dict[str, str], battle_id: str) -> Any:
        return await client.post(f"/v1/battles/{battle_id}/withdraw", headers=who)

    # en recherche : le duel s'annule, et « Jouer » relance une nouvelle recherche
    waiting = await _play(client, nadia)
    gone = await withdraw(nadia, waiting["id"])
    assert gone.status_code == 200 and gone.json()["phase"] == "cancelled" and gone.json()["withdrawn_by"] == "nadia"
    assert gone.json()["my_role"] == "participant"  # « Rejouer » reste proposé
    again = await _play(client, nadia)
    assert again["id"] != waiting["id"]
    await withdraw(nadia, again["id"])

    # un défi pas encore accepté : celui qui défie le retire, l'autre est prévenu
    invite = await _duel(client, nadia, "karim")
    assert (await withdraw(nadia, invite["id"])).json()["phase"] == "cancelled"
    alert = (await client.get("/v1/me/notifications", headers=karim)).json()[0]
    assert alert["kind"] == "duel_withdrawn" and alert["actor_handle"] == "nadia" and alert["rank"] == 0

    # pendant la création, l'adversaire n'a rien envoyé : annulé, sans résultat
    started = await _started_duel(client, monkeypatch, lina, karim, "karim")
    _at(monkeypatch, REAL - timedelta(hours=29))
    assert (await withdraw(karim, started["id"])).json()["phase"] == "cancelled"

    # pendant la création, l'adversaire avait déjà envoyé son œuvre : il gagne par forfait
    started = await _started_duel(client, monkeypatch, omar, karim, "karim")
    _at(monkeypatch, REAL - timedelta(hours=29))
    await _enter(client, omar, started["id"], "Quai")
    assert (await withdraw(karim, started["id"])).json()["phase"] == "closed"
    alert = (await client.get("/v1/me/notifications", headers=omar)).json()[0]
    assert alert["kind"] == "duel_withdrawn" and alert["rank"] == 1

    # le vote a commencé : plus de désistement ; un spectateur ne peut pas se désister
    started = await _started_duel(client, monkeypatch, lina, omar, "omar")
    _at(monkeypatch, REAL - timedelta(hours=29))
    await _enter(client, lina, started["id"], "Quai")
    await _enter(client, omar, started["id"], "Grues")
    _at(monkeypatch, REAL)
    assert (await withdraw(omar, started["id"])).status_code == 409
    assert (await withdraw(nadia, started["id"])).status_code == 404
