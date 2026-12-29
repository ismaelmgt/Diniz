import random
import uuid

from app.modules.feed.ranking import (
    Affinity,
    Candidate,
    Reason,
    compose,
    formula_score,
    freshness,
    personal_score,
    reason,
    recent_key,
    spread,
)


def _cands(n: int, new_every: int = 0) -> list[Candidate]:
    return [
        Candidate(
            uuid.uuid4(), uuid.uuid4(), plus=float(n - i), minus=0.0, new_creator=bool(new_every and i % new_every == 0)
        )
        for i in range(n)
    ]


def test_formula_counts_negative_aura_too() -> None:
    c = Candidate(uuid.uuid4(), uuid.uuid4(), plus=0.0, minus=9.0, new_creator=False)
    assert formula_score(c) > 0


def test_compose_keeps_shares_out_of_the_model() -> None:
    cands = _cands(200, new_every=50)  # 4 œuvres de nouveaux créateurs, toutes mal notées sauf la première
    scores = {c.content_id: float(-i) for i, c in enumerate(cands)}
    order = compose(cands, scores, 20, exploration_share=0.3, new_creators_share=0.1, rng=random.Random(0))
    assert len(order) == len(set(order)) == 20
    by_id = {c.content_id: c for c in cands}
    assert sum(by_id[i].new_creator for i in order) >= 2  # la part garantie, quelle que soit la note
    top = {c.content_id for c in cands[:14]}
    assert len(top & set(order)) >= 12  # le reste suit la note


def test_compose_without_exploration_is_the_ranking() -> None:
    cands = _cands(10)
    scores = {c.content_id: float(i) for i, c in enumerate(cands)}
    order = compose(cands, scores, 10, exploration_share=0.0, new_creators_share=0.0, rng=random.Random(0))
    assert order == [c.content_id for c in reversed(cands)]




def test_reacting_counts_the_same_whether_for_or_against() -> None:
    sam, nora = uuid.uuid4(), uuid.uuid4()
    work = Candidate(uuid.uuid4(), sam, plus=0.0, minus=0.0, new_creator=False, domain="musique")
    other = Candidate(uuid.uuid4(), nora, plus=0.0, minus=0.0, new_creator=False, domain="photo")
    likes = Affinity(creators={sam: 3.0})
    assert personal_score(work, likes, 96) > personal_score(other, likes, 96)
    assert reason(work, likes) == Reason.CREATOR
    # « Pas pour moi » sur l'artiste le fait reculer ; l'abonnement le fait avancer.
    assert personal_score(work, Affinity(hidden_creators={sam: 1}), 96) < personal_score(other, Affinity(), 96)
    assert reason(work, Affinity(following=frozenset({sam}))) == Reason.FOLLOWED
    assert reason(other, Affinity()) == Reason.FRESH


def test_freshness_halves_but_never_vanishes() -> None:
    assert freshness(0, 96) == 1.0
    assert abs(freshness(96, 96) - 0.5) < 1e-9
    assert freshness(10_000, 96) == 0.05


def test_recent_key_is_the_date_moved_by_public_aura_both_ways() -> None:
    assert recent_key(1000.0, 0, 0, 6) == 1000.0
    assert recent_key(1000.0, 3, 0, 6) == recent_key(1000.0, 0, 3, 6) > 1000.0


def test_spread_avoids_the_same_artist_twice_in_a_row() -> None:
    order = [("a", "photo"), ("a", "photo"), ("b", "photo"), ("c", "photo"), ("c", "musique")]
    out = spread(order, lambda x: x[0], lambda x: x[1])
    assert all(out[i][0] != out[i + 1][0] for i in range(len(out) - 1))
    assert sorted(out) == sorted(order)
    assert spread([("a", "x"), ("a", "x")], lambda x: x[0]) == [("a", "x"), ("a", "x")]  # rien d'autre : on garde


def test_a_work_close_to_what_i_gave_aura_to_rises_and_says_why() -> None:
    from app.modules.feed.ranking import Affinity, Reason, closeness_share

    near = Candidate(uuid.uuid4(), uuid.uuid4(), 0, 0, False, domain="photo")
    far = Candidate(uuid.uuid4(), uuid.uuid4(), 0, 0, False, domain="photo")
    taste = {near.content_id: closeness_share(0.9, 0.65)}
    mine = Affinity(taste=taste)
    assert personal_score(near, mine, 48) > personal_score(far, mine, 48)
    assert reason(near, mine) == Reason.TASTE and reason(far, mine) != Reason.TASTE
    assert closeness_share(0.6, 0.65) == 0 and closeness_share(1.0, 0.65) == 1


def test_a_work_close_to_a_not_for_me_goes_down() -> None:
    from app.modules.feed.ranking import Affinity

    near = Candidate(uuid.uuid4(), uuid.uuid4(), 0, 0, False)
    far = Candidate(uuid.uuid4(), uuid.uuid4(), 0, 0, False)
    mine = Affinity(unwanted={near.content_id: 0.8})
    assert personal_score(near, mine, 48) < personal_score(far, mine, 48)


def test_never_three_near_identical_works_in_a_row() -> None:
    from app.modules.feed.ranking import no_triplets

    order = ["a1", "a2", "a3", "b1", "a4"]
    twins = lambda x, y: x[0] == y[0]  # noqa: E731
    assert no_triplets(order, twins) == ["a1", "a2", "b1", "a3", "a4"]
    assert no_triplets(["a1", "a2", "a3"], twins) == ["a1", "a2", "a3"]  # rien d'autre : l'ordre reste
