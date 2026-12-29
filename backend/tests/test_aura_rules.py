import pytest

from app.modules.aura import rules


def test_unverified_account_weighs_nothing() -> None:
    assert rules.gift_weight(5, giver_verified=False, giver_aura=1, watched_ratio=1) == 0


def test_negative_without_domain_anchoring_weighs_nothing() -> None:
    w = rules.gift_weight(-3, giver_verified=True, giver_aura=0, watched_ratio=1, positive_gifts_in_domain=0)
    assert w == 0


def test_coordinated_negative_is_almost_cancelled() -> None:
    normal = rules.gift_weight(-3, giver_verified=True, giver_aura=0, watched_ratio=1, positive_gifts_in_domain=5)
    coordinated = rules.gift_weight(
        -3,
        giver_verified=True,
        giver_aura=0,
        watched_ratio=1,
        positive_gifts_in_domain=5,
        coordination_flag=True,
    )
    assert coordinated == pytest.approx(normal * 0.05)


def test_mutual_gifts_are_discounted() -> None:
    honest = rules.gift_weight(5, giver_verified=True, giver_aura=0.5, watched_ratio=1)
    half = rules.gift_weight(5, giver_verified=True, giver_aura=0.5, watched_ratio=1, reciprocity_overlap=0.5)
    assert half == pytest.approx(honest * 0.5)


def test_close_supporter_vote_weighs_a_tenth_in_battle() -> None:
    assert rules.battle_vote_weight(2.0, is_close_supporter=True) == pytest.approx(0.2)


def test_battle_stake_is_proportional() -> None:
    assert rules.battle_stake(share=0.5, participants=2) == pytest.approx(0)
    assert rules.battle_stake(share=0.31, participants=5) == pytest.approx(0.05 * (5 * 0.31 - 1))
    assert rules.battle_stake(share=0.1, participants=5) < 0


def test_community_engaged_battle_never_loses_aura() -> None:
    assert rules.battle_stake(share=0.1, participants=5, consented=False) == 0


def test_gift_loses_half_its_weight_after_thirteen_weeks() -> None:
    assert rules.decay(91) == pytest.approx(0.5)


def test_paliers_go_from_one_to_twelve() -> None:
    assert rules.palier(-0.2) == 1
    assert rules.palier(0.2) == 6
    assert rules.palier(0.3) == 8
    assert rules.palier(1.0) == 12


def test_trend_needs_history() -> None:
    assert rules.trend_percent(10, 0) is None
    assert rules.trend_percent(13.2, 12.8) == pytest.approx(3.1)


def test_domain_auras_are_normalised_and_negative_counts_half() -> None:
    gifts = [
        rules.ReceivedGift(giver_id="a", creator_id="x", weight=2.0, age_days=0),
        rules.ReceivedGift(giver_id="b", creator_id="y", weight=1.0, age_days=0),
        rules.ReceivedGift(giver_id="c", creator_id="y", weight=-1.0, age_days=0),
    ]
    auras = rules.domain_auras(gifts)
    assert auras["x"] == 1.0
    assert 0 < auras["y"] < 1


def test_work_cap_is_five_points_in_one_direction() -> None:
    assert rules.work_gift_problem(0, 5) is None
    assert rules.work_gift_problem(3, 2) is None
    assert rules.work_gift_problem(-2, -3) is None
    assert rules.work_gift_problem(3, 3) == "Il te reste 2 points à donner à cette œuvre."
    assert rules.work_gift_problem(4, 2) == "Il te reste 1 point à donner à cette œuvre."
    assert rules.work_gift_problem(5, 1) == "Tu as déjà donné 5 points à cette œuvre, le maximum."
    assert rules.work_gift_problem(2, -1) is not None and "autre sens" in rules.work_gift_problem(2, -1)
    assert rules.work_gift_problem(0, 0) is not None


def test_decreasing_counts_fully_then_halves_at_twice_the_knee() -> None:
    assert rules.decreasing(20, 5, 25) == 1
    assert rules.decreasing(45, 5, 25) == 0.5
    assert rules.decreasing(95, 5, 25) == 0.25


def test_artist_factor_only_slows_a_burst_in_either_direction() -> None:
    # Seuls les 7 derniers jours comptent, dans le même sens : un fan qui revient plus tard donne en plein.
    assert rules.artist_factor(5, same_sign_last_days=0) == 1
    assert rules.artist_factor(5, same_sign_last_days=45) == 0.5
    assert rules.artist_factor(-5, same_sign_last_days=45) == 0.5
    assert rules.artist_factor(-5, same_sign_last_days=10) == 1


def test_relentless_needs_three_weeks_in_a_row_and_most_negatives_on_one_person() -> None:
    assert rules.is_relentless({0, 1, 2}, to_target=6, negatives=8)
    assert not rules.is_relentless({0, 2}, to_target=6, negatives=8)  # une semaine sans
    assert not rules.is_relentless({0, 1, 2}, to_target=3, negatives=8)  # du négatif un peu partout
    assert not rules.is_relentless({0, 1, 2}, to_target=0, negatives=0)


def test_campaign_is_a_dense_burst_of_negatives() -> None:
    burst = [(f"b{i}", 120.5 + i * 0.2) for i in range(10)]  # 10 dons en 2 heures
    spread = [(f"s{i}", i * 16.0) for i in range(10)]  # 10 dons étalés sur la semaine
    assert rules.campaign_givers(burst + spread) == {f"b{i}" for i in range(10)}
    assert rules.campaign_givers(spread) == set()
    assert rules.campaign_givers(burst[:5]) == set()  # trop peu pour une campagne


def test_coordinated_takes_two_campaigns_in_seven_weeks() -> None:
    burst = [(f"b{i}", 30.0 + i * 0.2) for i in range(10)]
    assert not rules.is_coordinated("b1", [burst, [], []])
    assert rules.is_coordinated("b1", [burst, [], burst])
    assert not rules.is_coordinated("x", [burst, burst])
    assert not rules.is_coordinated("b1", [burst] + [[]] * 7 + [burst])  # la seconde, trop ancienne


def test_dilution_never_refuses_it_lightens() -> None:
    assert rules.dilution_factor(10, 5) == 1
    assert rules.dilution_factor(25, 5) == 0.5


def test_artist_and_dilution_factors_scale_the_weight() -> None:
    full = rules.gift_weight(4, giver_verified=True, giver_aura=0.4, watched_ratio=1)
    half = rules.gift_weight(4, giver_verified=True, giver_aura=0.4, watched_ratio=1, artist=0.5)
    assert half == pytest.approx(full / 2)
    quarter = rules.gift_weight(4, giver_verified=True, giver_aura=0.4, watched_ratio=1, artist=0.5, dilution=0.5)
    assert quarter == pytest.approx(full / 4)


def test_reciprocity_overlap_is_the_returned_share() -> None:
    # Je donne moitié à A, moitié à B ; A me rend 80 % de ses dons, B rien.
    assert rules.reciprocity_overlap({"a": 10, "b": 10}, {"a": 0.8, "b": 0}) == pytest.approx(0.5)
    assert rules.reciprocity_overlap({}, {"a": 1}) == 0
    # Un cercle fermé : tout est rendu, et avec β = 1 ses dons ne pèsent plus rien.
    assert rules.reciprocity_overlap({"a": 5}, {"a": 1}) == 1
    assert rules.gift_weight(5, giver_verified=True, giver_aura=0.5, watched_ratio=1, reciprocity_overlap=1) == 0


def test_a_duel_vote_keeps_the_share_the_judge_chose() -> None:
    """4 à l'une et 1 à l'autre : 80 % et 20 %, quel que soit le poids du juge ; personne ne pèse plus de 5 points."""

    def percent(*judges: dict[str, tuple[float, float]]) -> tuple[int, int]:
        got = rules.duel_votes(judges)
        total = sum(got.values())
        return round(got.get("a", 0) * 100 / total), round(got.get("b", 0) * 100 / total)

    assert percent({"a": (4, 0.4), "b": (1, 0.1)}) == (80, 20)
    # Un film à peine regardé ou un proche : ce juge pèse moins, son choix ne se retourne pas.
    assert percent({"a": (4, 0.12), "b": (1, 0.1)}) == (80, 20)
    assert percent({"a": (4, 0.04), "b": (1, 0.1)}) == (80, 20)
    # Un proche de A (dix fois moins) face à un juge ordinaire qui préfère B.
    assert percent({"a": (5, 0.05)}, {"b": (5, 0.5)}) == (9, 91)
    # 5 et 5 donnés en dehors du duel : le vote de ce juge vaut 5 points, comme celui des autres.
    assert percent({"a": (5, 0.5), "b": (5, 0.5)}, {"a": (5, 0.5)}) == (75, 25)
    # Le négatif n'est pas un vote ; un juge sans poids (compte non vérifié) ne compte pas.
    assert rules.duel_votes([{"a": (3, 0.3), "b": (-2, -0.2)}]) == {"a": pytest.approx(0.3)}
    assert rules.duel_votes([{"a": (5, 0.0)}]) == {"a": 0.0}
    assert rules.duel_votes([]) == {}
