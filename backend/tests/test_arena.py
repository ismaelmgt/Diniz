"""L'arène : Diniz met en duel deux œuvres déjà publiées, personne ne choisit son adversaire ; l'artiste est prévenu et
peut retirer la sienne avant le vote ; le public juge avec son aura, et retrouve ses jugements."""

from datetime import UTC, datetime, timedelta
from typing import Any

import pytest
from httpx import AsyncClient

from app.modules.battles import rules as duel_rules
from app.modules.battles import service as battle_service
from tests.conftest import SignUp, upload_image

REAL = datetime.now(UTC)


def _at(monkeypatch: pytest.MonkeyPatch, moment: datetime) -> None:
    """L'horloge des battles ; les dons d'aura gardent l'heure réelle (le vote doit donc l'encadrer)."""
    monkeypatch.setattr(battle_service, "now", lambda: moment)


async def _publish(client: AsyncClient, who: dict[str, str], title: str, **extra: Any) -> str:
    media_id = await upload_image(client, who)
    response = await client.post(
        "/v1/contents", json={"domain": "photo", "title": title, "media_id": media_id, **extra}, headers=who
    )
    assert response.status_code == 201, response.text
    return str(response.json()["id"])


async def _arena(client: AsyncClient, who: dict[str, str] | None = None) -> list[Any]:
    response = await client.get("/v1/battles/arena", params={"domain": "photo"}, headers=who or {})
    assert response.status_code == 200, response.text
    return list(response.json())


async def _detail(client: AsyncClient, battle_id: str, who: dict[str, str]) -> Any:
    response = await client.get(f"/v1/battles/{battle_id}", headers=who)
    assert response.status_code == 200, response.text
    return response.json()


def test_pairing_keeps_close_levels_and_never_repeats_a_face_off() -> None:
    import uuid

    a, b, c, d = (uuid.uuid4() for _ in range(4))
    works = [uuid.uuid4() for _ in range(5)]
    candidates = [
        duel_rules.Candidate(works[0], a, 1000),
        duel_rules.Candidate(works[1], a, 1000),  # une seule œuvre par artiste : la plus récente
        duel_rules.Candidate(works[2], b, 1400),
        duel_rules.Candidate(works[3], c, 1020),
        duel_rules.Candidate(works[4], d, 1380),
    ]
    pairs = duel_rules.arena_pairs(candidates, rested=set(), recent_pairs=[], want=5)
    assert {(x.creator_id, y.creator_id) for x, y in pairs} == {(a, c), (b, d)}
    again = duel_rules.arena_pairs(candidates, rested=set(), recent_pairs=[frozenset((a, c))], want=5)
    assert (a, c) not in {(x.creator_id, y.creator_id) for x, y in again}
    assert (
        duel_rules.arena_pairs(candidates, rested={works[0], works[1]}, recent_pairs=[], want=5)[0][0].creator_id != a
    )


async def test_diniz_opens_duels_the_artists_are_told_and_the_public_judges(
    client: AsyncClient, sign_up: SignUp, monkeypatch: pytest.MonkeyPatch
) -> None:
    nadia, karim, lina = await sign_up("nadia"), await sign_up("karim"), await sign_up("lina")
    public = await sign_up("public")
    await _publish(client, nadia, "Corniche")
    await _publish(client, karim, "Mur de la gare")
    await _publish(client, lina, "Fermée aux battles", battle_open=False)
    sami = await sign_up("sami")
    await client.put("/v1/me/privacy", json={"is_private": True}, headers=sami)
    await _publish(client, sami, "Compte privé")

    # Deux heures avant maintenant : DINIZ monte le duel ; le vote ouvre une heure plus tard.
    _at(monkeypatch, REAL - timedelta(hours=2))
    assert await _arena(client, public) == []  # annoncé, pas encore au vote
    told = (await client.get("/v1/me/notifications", headers=nadia)).json()
    notice = next(n for n in told if n["kind"] == "duel_started")
    assert notice["actor_handle"] == "" and notice["title"] == "Corniche"
    home = (await client.get("/v1/battles/home", params={"domain": "photo"}, headers=nadia)).json()
    battle_id = home["mine"][0]["id"]
    seen_by_nadia = await _detail(client, battle_id, nadia)
    assert seen_by_nadia["kind"] == "arena" and seen_by_nadia["phase"] == "announced"
    assert seen_by_nadia["opponent"] == [] and len(seen_by_nadia["entries"]) == 2  # l'œuvre d'en face, sans nom

    # Le vote est ouvert : le public le voit, les artistes non ; les comptes privés et les œuvres fermées n'y sont pas.
    _at(monkeypatch, REAL)
    duels = await _arena(client, public)
    assert [d["id"] for d in duels] == [battle_id]
    titles = {e["content"]["title"] for e in duels[0]["entries"]}
    assert titles == {"Corniche", "Mur de la gare"}
    assert all(e["author"]["handle"] == "" for e in duels[0]["entries"]) and duels[0]["challenger"]["handle"] == ""
    assert await _arena(client, nadia) == []

    corniche = next(e["content"]["id"] for e in duels[0]["entries"] if e["content"]["title"] == "Corniche")
    given = await client.post(f"/v1/contents/{corniche}/aura", json={"points": 3, "watched_ratio": 1}, headers=public)
    assert given.status_code == 200, given.text
    judged = (await client.get("/v1/battles/judged", headers=public)).json()
    assert [d["id"] for d in judged["ongoing"]] == [battle_id] and judged["total"] == 0
    # La tendance : à qui a jugé, la part de chaque œuvre jusqu'ici ; aux autres, rien.
    tendency = {e["content"]["title"]: e["live_percent"] for e in judged["ongoing"][0]["entries"]}
    assert tendency == {"Corniche": 100.0, "Mur de la gare": 0.0}
    hidden = (await _detail(client, battle_id, lina))["entries"]
    assert all(e["live_percent"] == 0 for e in hidden)

    # Le résultat : la gagnante est révélée, j'avais vu juste ; une défaite dans l'arène ne coûte rien et ne se montre
    # nulle part.
    _at(monkeypatch, REAL + timedelta(hours=24))
    judged = (await client.get("/v1/battles/judged", headers=public)).json()
    assert (judged["right"], judged["streak"], judged["total"]) == (1, 1, 1)
    result = judged["results"][0]
    assert result["entries"][0]["author"]["handle"] == "nadia" and result["my_flair"] is True
    assert all(e["stake"] == 0 for e in result["entries"])


async def test_an_artist_withdraws_the_work_before_the_vote(
    client: AsyncClient, sign_up: SignUp, monkeypatch: pytest.MonkeyPatch
) -> None:
    nadia, karim, public = await sign_up("nadia"), await sign_up("karim"), await sign_up("public")
    corniche = await _publish(client, nadia, "Corniche")
    await _publish(client, karim, "Mur de la gare")
    _at(monkeypatch, REAL - timedelta(minutes=30))
    await _arena(client, public)
    home = (await client.get("/v1/battles/home", params={"domain": "photo"}, headers=nadia)).json()
    battle_id = home["mine"][0]["id"]
    gone = await client.post(f"/v1/battles/{battle_id}/withdraw", headers=nadia)
    assert gone.status_code == 200 and gone.json()["phase"] == "cancelled"
    # Retirée une fois : DINIZ ne la remet plus en battle, et l'artiste peut la rouvrir quand il veut.
    work = (await client.get(f"/v1/contents/{corniche}", headers=nadia)).json()
    assert work["battle_open"] is False
    _at(monkeypatch, REAL)
    assert await _arena(client, public) == []
    reopened = await client.put(f"/v1/contents/{corniche}/battle-open", json={"open": True}, headers=nadia)
    assert reopened.status_code == 200 and reopened.json()["battle_open"] is True
    # Un autre ne peut pas toucher à mon œuvre.
    other = await client.put(f"/v1/contents/{corniche}/battle-open", json={"open": False}, headers=karim)
    assert other.status_code in (403, 404)


def test_with_meanings_only_works_of_the_same_theme_meet() -> None:
    import uuid

    cat, car = (1.0, 0.0), (0.0, 1.0)
    a, b, c, d = (uuid.uuid4() for _ in range(4))
    candidates = [
        duel_rules.Candidate(uuid.uuid4(), a, 1000, cat),
        duel_rules.Candidate(uuid.uuid4(), b, 1010, car),  # le plus proche par le niveau, mais pas le même thème
        duel_rules.Candidate(uuid.uuid4(), c, 1300, cat),
        duel_rules.Candidate(uuid.uuid4(), d, 1005),  # sens pas encore lu : elle attend
    ]
    pairs = duel_rules.arena_pairs(candidates, rested=set(), recent_pairs=[], want=5, meaning_min=0.6)
    assert {(x.creator_id, y.creator_id) for x, y in pairs} == {(a, c)}
    # Sans service de sens, le niveau seul, comme avant.
    blind = duel_rules.arena_pairs(candidates, rested=set(), recent_pairs=[], want=5)
    assert (a, d) in {(x.creator_id, y.creator_id) for x, y in blind}


async def test_the_arena_reads_the_meaning_of_works_and_pairs_by_theme(
    client: AsyncClient, sign_up: SignUp, monkeypatch: pytest.MonkeyPatch, database: Any, settings: Any
) -> None:
    from app.modules.meanings import client as sens_client
    from app.modules.meanings.service import MeaningService

    sent: list[tuple[int, str]] = []

    async def read(self: Any, images: list[bytes], text: str) -> sens_client.Read:
        sent.append((len(images), text))
        return sens_client.Read(model="essai", vector=[1.0, 0.0] if "chat" in text else [0.0, 1.0])

    monkeypatch.setattr(sens_client.SensClient, "read", read)
    settings.sens_url = "http://sens.essai"
    titles = ("Un chat au soleil", "Voiture rouge", "Le chat du voisin", "Voiture de course")
    people = [await sign_up(name) for name in ("nadia", "karim", "lina", "omar")]
    for who, title in zip(people, titles, strict=True):
        await _publish(client, who, title)

    async for session in database.session():
        assert await MeaningService.for_session(session, settings).make(10) == 4
        assert await MeaningService.for_session(session, settings).make(10) == 0  # une seule lecture par œuvre
    assert sorted(sent) == sorted(
        (1, t) for t in ("Un chat au soleil", "Voiture rouge", "Le chat du voisin", "Voiture de course")
    )

    _at(monkeypatch, REAL - timedelta(hours=2))
    await _arena(client, people[0])
    _at(monkeypatch, REAL)
    duels = await _arena(client, await sign_up("public"))
    assert len(duels) == 2
    for duel in duels:
        rivals = {e["content"]["title"] for e in duel["entries"]}
        assert all("chat" in t for t in rivals) or all("Voiture" in t for t in rivals), rivals


def test_with_meanings_an_older_work_of_the_artist_can_find_a_rival() -> None:
    import uuid

    cat, car = (1.0, 0.0), (0.0, 1.0)
    a, b = uuid.uuid4(), uuid.uuid4()
    older = uuid.uuid4()
    candidates = [
        duel_rules.Candidate(uuid.uuid4(), a, 1000, car),  # sa dernière œuvre : pas de rivale de même thème
        duel_rules.Candidate(uuid.uuid4(), b, 1000, cat),
        duel_rules.Candidate(older, a, 1000, cat),  # une plus ancienne, du même thème que celle de b
    ]
    pairs = duel_rules.arena_pairs(candidates, rested=set(), recent_pairs=[], want=5, meaning_min=0.6)
    assert len(pairs) == 1 and older in {pairs[0][0].content_id, pairs[0][1].content_id}


async def test_the_meaning_of_every_recent_work_is_read_and_compared(
    client: AsyncClient, sign_up: SignUp, monkeypatch: pytest.MonkeyPatch, database: Any, settings: Any
) -> None:
    import uuid

    from app.modules.meanings import client as sens_client
    from app.modules.meanings.service import MeaningService

    async def read(self: Any, images: list[bytes], text: str) -> sens_client.Read:
        return sens_client.Read(model="essai", vector=[1.0, 0.0] if "chat" in text else [0.0, 1.0])

    monkeypatch.setattr(sens_client.SensClient, "read", read)
    settings.sens_url = "http://sens.essai"
    nadia = await sign_up("nadia")
    cat = await _publish(client, nadia, "Un chat", battle_open=False)  # fermée aux battles : lue pour les fils
    other_cat = await _publish(client, nadia, "Le chat du voisin")
    car = await _publish(client, nadia, "Voiture")
    async for session in database.session():
        meanings = MeaningService.for_session(session, settings)
        assert await meanings.make(10) == 3
        near = await meanings.nearest([uuid.UUID(other_cat), uuid.UUID(car)], [uuid.UUID(cat)])
    assert near[uuid.UUID(other_cat)] == pytest.approx(1.0) and near[uuid.UUID(car)] == pytest.approx(0.0)


def test_the_arena_stock_follows_the_pace_of_the_judges() -> None:
    # Personne ne juge : le plancher seul.
    assert duel_rules.arena_want(live=0, announced=0, pace=0, hungry=False) == duel_rules.ARENA_LIVE
    assert duel_rules.arena_want(live=6, announced=0, pace=0, hungry=False) == 0
    # Un juge a tout jugé : une fournée de plus en préparation, au rythme de la dernière heure.
    assert duel_rules.arena_want(live=6, announced=0, pace=6, hungry=True) == 6 + duel_rules.ARENA_BATCH
    # Déjà en préparation : on n'en rajoute pas tant que la demande ne grandit pas.
    assert duel_rules.arena_want(live=18, announced=12, pace=6, hungry=True) == 0


async def test_a_judge_who_judged_everything_gets_more_duels(
    client: AsyncClient, sign_up: SignUp, monkeypatch: pytest.MonkeyPatch
) -> None:
    artists = [await sign_up(f"artiste{i}") for i in range(16)]
    for i, artist in enumerate(artists):
        await _publish(client, artist, f"Œuvre {i}")
    public = await sign_up("public")

    async def told() -> int:
        total = 0
        for artist in artists:
            notes = (await client.get("/v1/me/notifications", headers=artist)).json()
            total += sum(1 for n in notes if n["kind"] == "duel_started")
        return total

    _at(monkeypatch, REAL - timedelta(hours=2))
    await _arena(client, public)
    assert await told() == 2 * duel_rules.ARENA_LIVE  # le plancher, personne ne juge encore

    _at(monkeypatch, REAL)
    duels = await _arena(client, public)
    assert len(duels) == duel_rules.ARENA_LIVE
    for duel in duels:
        work = duel["entries"][0]["content"]["id"]
        given = await client.post(f"/v1/contents/{work}/aura", json={"points": 1, "watched_ratio": 1}, headers=public)
        assert given.status_code == 200, given.text
    # Tout est jugé : DINIZ en prépare d'autres (annoncés une heure aux artistes), autant que les œuvres le permettent.
    _at(monkeypatch, datetime.now(UTC) + timedelta(seconds=1))
    await _arena(client, public)
    assert await told() == 2 * (duel_rules.ARENA_LIVE + 2)  # 4 artistes libres : 2 duels de plus


async def test_the_least_judged_duels_come_first_and_pages_are_short(
    client: AsyncClient, sign_up: SignUp, monkeypatch: pytest.MonkeyPatch
) -> None:
    artists = [await sign_up(f"artiste{i}") for i in range(4)]
    for i, artist in enumerate(artists):
        await _publish(client, artist, f"Œuvre {i}")
    early, late = await sign_up("early"), await sign_up("late")
    _at(monkeypatch, REAL - timedelta(hours=2))
    await _arena(client, early)
    _at(monkeypatch, REAL)
    first, second = await _arena(client, early)
    work = second["entries"][0]["content"]["id"]
    await client.post(f"/v1/contents/{work}/aura", json={"points": 1, "watched_ratio": 1}, headers=early)
    # Pour un autre juge : le duel sans vote d'abord.
    assert [d["id"] for d in await _arena(client, late)] == [first["id"], second["id"]]
    # Pour celui qui a jugé : ce qu'il n'a pas jugé d'abord, puis le reste ; une page courte s'arrête là.
    response = await client.get("/v1/battles/arena", params={"domain": "photo", "limit": 1}, headers=early)
    assert [d["id"] for d in response.json()] == [first["id"]]


async def test_the_salon_asks_only_for_the_first_battles_and_their_count(client: AsyncClient) -> None:
    every = (await client.get("/v1/battles", params={"scope": "active"})).json()
    first = (await client.get("/v1/battles", params={"scope": "active", "limit": 3})).json()
    count = (await client.get("/v1/battles/count", params={"scope": "active"})).json()
    assert len(first) == min(3, len(every))
    assert count["count"] >= len(every)
    ends = [b["ends_at"] for b in first if b.get("ends_at")]
    assert ends == sorted(ends)


async def test_the_arena_screen_shows_the_share_i_gave(
    client: AsyncClient, sign_up: SignUp, monkeypatch: pytest.MonkeyPatch
) -> None:
    """4 à l'une, 1 à l'autre : l'écran se partage 80 / 20, même si l'une des deux n'a pas été regardée en entier, et
    même si je suis abonné à son artiste."""
    nadia, karim, public = await sign_up("nadia"), await sign_up("karim"), await sign_up("public")
    corniche = await _publish(client, nadia, "Corniche")
    mur = await _publish(client, karim, "Mur de la gare")
    assert (await client.put("/v1/creators/nadia/following", headers=public)).status_code < 300
    _at(monkeypatch, REAL - timedelta(hours=2))
    await _arena(client, public)
    _at(monkeypatch, datetime.now(UTC) + timedelta(seconds=30))

    async def put(work: str, points: int, ratio: float) -> None:
        response = await client.put(
            f"/v1/contents/{work}/aura/mine", json={"points": points, "watched_ratio": ratio}, headers=public
        )
        assert response.status_code == 200, response.text

    async def shares() -> dict[str, float]:
        duel = (await _arena(client, public))[0]
        return {e["content"]["title"]: e["live_percent"] for e in duel["entries"]}

    await put(corniche, 4, 0.2)
    await put(mur, 1, 1)
    assert await shares() == {"Corniche": 80.0, "Mur de la gare": 20.0}
    # Je change d'avis : 2 et 3.
    await put(corniche, 2, 1)
    await put(mur, 3, 1)
    assert await shares() == {"Corniche": 40.0, "Mur de la gare": 60.0}


async def test_a_duel_is_not_offered_when_i_already_judged_a_work_elsewhere(
    client: AsyncClient, sign_up: SignUp, monkeypatch: pytest.MonkeyPatch
) -> None:
    """Un don fait dans le fil avant le vote prendrait une part de mes 5 points : ce duel va aux autres."""
    nadia, karim = await sign_up("nadia"), await sign_up("karim")
    before, fresh = await sign_up("avant"), await sign_up("neuf")
    corniche = await _publish(client, nadia, "Corniche")
    await _publish(client, karim, "Mur de la gare")
    given = await client.put(
        f"/v1/contents/{corniche}/aura/mine", json={"points": 4, "watched_ratio": 1}, headers=before
    )
    assert given.status_code == 200
    _at(monkeypatch, datetime.now(UTC) + timedelta(seconds=1))
    await _arena(client, fresh)
    _at(monkeypatch, datetime.now(UTC) + timedelta(hours=1, seconds=2))
    assert len(await _arena(client, fresh)) == 1
    assert await _arena(client, before) == []


def test_what_counts_as_judged_elsewhere() -> None:
    vote = REAL
    earlier, during = vote - timedelta(days=3), vote + timedelta(minutes=5)
    assert not duel_rules.judged_elsewhere([], vote, 5)
    assert not duel_rules.judged_elsewhere([(4, during), (1, during)], vote, 5)
    assert duel_rules.judged_elsewhere([(4, earlier)], vote, 5)
    assert duel_rules.judged_elsewhere([(-3, during)], vote, 5)
    assert duel_rules.judged_elsewhere([(5, during), (5, during)], vote, 5)
