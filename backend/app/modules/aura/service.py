import uuid
from collections.abc import Callable, Hashable
from datetime import UTC, datetime, timedelta

from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import Settings
from app.core.errors import RuleViolationError
from app.modules.aura import rules
from app.modules.aura.models import AuraGift
from app.modules.aura.repository import AuraRepository
from app.modules.aura.schemas import (
    AuraSummary,
    CreatorAuraOut,
    DomainAuraOut,
    DonorLine,
    GiftIn,
    GiftOut,
    GiftRecord,
    MyGiftOut,
    SetAuraIn,
    TalentAura,
    WithdrawOut,
    WorkDonorsOut,
)
from app.modules.content.schemas import ContentOut
from app.modules.content.service import ContentService
from app.modules.follows.service import FollowService
from app.modules.identity.schemas import AccountOut
from app.modules.identity.service import ERASED_ID, IdentityService
from app.modules.notifications.service import NotificationService
from app.shared.domains import ArtDomain


def iso_week(now: datetime) -> str:
    year, week, _ = now.isocalendar()
    return f"{year}-W{week:02d}"


class AuraService:
    def __init__(
        self,
        gifts: AuraRepository,
        contents: ContentService,
        follows: FollowService,
        notifications: NotificationService,
        identity: IdentityService,
    ) -> None:
        self._notifications = notifications
        self._identity = identity
        self._gifts = gifts
        self._contents = contents
        self._follows = follows

    @classmethod
    def for_session(cls, session: AsyncSession, settings: Settings) -> "AuraService":
        return cls(
            AuraRepository(session),
            ContentService.for_session(session, settings),
            FollowService.for_session(session),
            NotificationService.for_session(session),
            IdentityService.for_session(session),
        )

    async def set_mine(self, giver: AccountOut, content_id: uuid.UUID, wanted: SetAuraIn) -> GiftOut:
        """Régler mon don sur une œuvre à une valeur. Monter dans le même sens : on ajoute ce qui manque.
        Baisser, changer de sens ou revenir à 0 : l'ancien don est repris, puis le nouveau redonné (poids recalculé)."""
        content = await self._contents.get_for(giver, content_id)  # privée : ses abonnés seulement
        await self._check_not_a_player(giver.id, content)
        await self._check_can_give(giver, content.creator_id)
        original = round(await self._mine_on(giver.id, content.id))
        target = wanted.points
        same_sign = original != 0 and (target > 0) == (original > 0)
        # Vérifié avant de reprendre l'ancien don : un réglage refusé ne doit rien défaire.
        cap = await self._room(giver.id, content)
        if abs(target) > cap:
            kept = original if same_sign else 0
            raise RuleViolationError(rules.work_gift_problem(kept, target - kept, cap) or "")
        base = original
        if original != 0 and target != original and (target == 0 or not same_sign or abs(target) < abs(original)):
            await self._gifts.withdraw(giver.id, content.id)
            base = 0
        if target == base:
            return GiftOut(
                content=(await self.summaries([content.id]))[content.id], mine=await self.my_gift(giver, content.id)
            )
        # Baisser son don ne déclenche pas « a donné » chez le créateur ; monter ou changer de sens, oui.
        lowered = same_sign and abs(target) < abs(original)
        gift = GiftIn(points=target - base, watched_ratio=wanted.watched_ratio)
        return await self.give(giver, content.id, gift, notify=not lowered)

    async def _check_can_give(self, giver: AccountOut, creator_id: uuid.UUID) -> None:
        if creator_id == giver.id:
            raise RuleViolationError("On ne peut pas se donner de l'aura à soi-même.")
        if await self._follows.separated(giver.id, creator_id):
            raise RuleViolationError("Don impossible : l'un de vous a bloqué l'autre.")

    async def give(self, giver: AccountOut, content_id: uuid.UUID, gift: GiftIn, *, notify: bool = True) -> GiftOut:
        """Donner sans budget : au plus 5 points par œuvre, dans un seul sens (en battle, 5 points à partager entre ses
        œuvres). Rien d'autre n'est refusé ;
        au-delà des seuils (rafale chez un artiste, dons très nombreux), chaque point pèse simplement moins."""
        content = await self._contents.get_for(giver, content_id)  # privée : ses abonnés seulement
        await self._check_not_a_player(giver.id, content)
        await self._check_can_give(giver, content.creator_id)
        already = await self._mine_on(giver.id, content.id)
        cap = await self._room(giver.id, content)
        problem = rules.work_gift_problem(already, gift.points, cap)
        if problem is not None:
            raise RuleViolationError(problem)
        now = datetime.now(UTC)
        recent = await self._gifts.gifts_given(
            giver.id, now - timedelta(days=max(rules.BURST_DAYS, rules.DILUTION_DAYS))
        )
        burst_since = now - timedelta(days=rules.BURST_DAYS)
        same_sign = sum(
            abs(g.points)
            for g in recent
            if g.creator_id == content.creator_id
            and (g.points > 0) == (gift.points > 0)
            and g.created_at >= burst_since
        )
        dilution_since = now - timedelta(days=rules.DILUTION_DAYS)
        lately = sum(abs(g.points) for g in recent if g.created_at >= dilution_since)
        negative = gift.points < 0
        weight = rules.gift_weight(
            gift.points,
            giver_verified=giver.verified,
            giver_aura=max((await self._domain_auras(content.domain, now)).get(giver.id, 0.0), 0.0),
            watched_ratio=gift.watched_ratio,
            reciprocity_overlap=await self._reciprocity(giver.id, now),
            positive_gifts_in_domain=await self._gifts.positive_gifts_in_domain(giver.id, content.domain),
            harassment_flag=negative and await self._relentless(giver.id, content.creator_id, now),
            coordination_flag=negative and await self._coordinated(giver.id, content.creator_id, now),
            artist=rules.artist_factor(gift.points, same_sign),
            dilution=rules.dilution_factor(lately, gift.points),
        )
        if content.battle_id:
            # En battle, le vote d'un proche pour son créateur pèse ×0,1 (simulation, expérience 4).
            count, to_creator, total = await self._gifts.support_profile(
                giver.id, content.creator_id, now - timedelta(days=rules.CLOSE_WINDOW_DAYS)
            )
            follower = await self._follows.is_following(giver.id, content.creator_id)
            weight = rules.battle_vote_weight(
                weight, is_close_supporter=rules.is_close_supporter(count, to_creator, total, is_follower=follower)
            )
        await self._gifts.add(
            AuraGift(
                giver_id=giver.id,
                content_id=content.id,
                creator_id=content.creator_id,
                domain=content.domain,
                points=float(gift.points),
                cost=float(abs(gift.points)),
                weight=weight,
                watched_ratio=gift.watched_ratio,
                week=iso_week(now),
            )
        )
        if notify:
            await self._notifications.aura_received(content.creator_id, giver.id, content.id, content.title, weight)
        return GiftOut(
            content=(await self.summaries([content.id]))[content.id],
            mine=MyGiftOut(points=round(already + gift.points), cap=cap),
        )

    async def my_gift(self, viewer: AccountOut, content_id: uuid.UUID) -> MyGiftOut:
        """Mon don sur une œuvre ; sur la mienne (même anonyme en battle), le bouton est éteint."""
        content = await self._contents.get(content_id)
        player = await self._is_player(viewer.id, content)
        return MyGiftOut(
            points=round(await self._mine_on(viewer.id, content.id)),
            cap=0 if player else await self._room(viewer.id, content),
            own=content.creator_id == viewer.id,
        )

    async def points_given(self, giver_id: uuid.UUID, content_id: uuid.UUID) -> int:
        """Le don de quelqu'un sur une œuvre (signé). Dans l'écho, il donne le sens d'une réponse, pas son chiffre."""
        return round(await self._mine_on(giver_id, content_id))

    async def _is_player(self, account_id: uuid.UUID, content: ContentOut) -> bool:
        """L'auteur d'une des œuvres de la battle de cette œuvre (la sienne comme celle d'en face)."""
        if not content.battle_id:
            return False
        entries = await self._contents.briefs(await self._contents.battle_entry_ids(uuid.UUID(content.battle_id)))
        return any(entry.creator_id == account_id for entry in entries.values())

    async def _check_not_a_player(self, giver_id: uuid.UUID, content: ContentOut) -> None:
        """Les joueurs d'un duel ne votent pas, ni pour eux ni pour l'autre : c'est le public qui choisit."""
        if await self._is_player(giver_id, content):
            raise RuleViolationError("Les joueurs d'un duel ne votent pas : c'est le public qui choisit.")

    async def _room(self, giver_id: uuid.UUID, content: ContentOut) -> int:
        """Ce que je peux mettre au plus sur cette œuvre : 5 points ; en battle, 5 à partager entre ses œuvres."""
        if not content.battle_id:
            return rules.WORK_CAP
        battle_id = uuid.UUID(content.battle_id)
        others = [i for i in await self._contents.battle_entry_ids(battle_id) if i != content.id]
        return rules.battle_room(sum([abs(await self._mine_on(giver_id, i)) for i in others]))

    async def _mine_on(self, giver_id: uuid.UUID, content_id: uuid.UUID) -> float:
        return sum(g.points for g in await self._gifts.gifts_on(content_id) if g.giver_id == giver_id)

    async def _reciprocity(self, giver_id: uuid.UUID, now: datetime) -> float:
        """Part de mes dons positifs que ceux à qui je donne me rendent (91 derniers jours)."""
        since = now - timedelta(days=rules.RECIPROCITY_DAYS)
        given: dict[uuid.UUID, float] = {}
        for g in await self._gifts.gifts_given(giver_id, since):
            if g.points > 0:
                given[g.creator_id] = given.get(g.creator_id, 0.0) + g.points
        share_back: dict[uuid.UUID, float] = {}
        for creator_id in given:
            theirs = [g for g in await self._gifts.gifts_given(creator_id, since) if g.points > 0]
            total = sum(g.points for g in theirs)
            back = sum(g.points for g in theirs if g.creator_id == giver_id)
            share_back[creator_id] = back / total if total else 0.0
        return rules.reciprocity_overlap(given, share_back)

    async def _relentless(self, giver_id: uuid.UUID, target_id: uuid.UUID, now: datetime) -> bool:
        """Acharnement : ce don négatif, plus ceux des 3 dernières semaines (la semaine 0 est celle qui s'achève)."""
        week = timedelta(days=7)
        negatives = [
            g for g in await self._gifts.gifts_given(giver_id, now - week * rules.RELENTLESS_WEEKS) if g.points < 0
        ]
        on_target = [g for g in negatives if g.creator_id == target_id]
        weeks = {0} | {int((now - g.created_at) / week) for g in on_target}
        return rules.is_relentless(weeks, len(on_target) + 1, len(negatives) + 1)

    async def _coordinated(self, giver_id: uuid.UUID, target_id: uuid.UUID, now: datetime) -> bool:
        """Pris dans deux campagnes synchrones contre cette personne en 7 semaines (ce don compris)."""
        week_hours = 7 * 24.0
        weeks: list[list[tuple[Hashable, float]]] = [[] for _ in range(rules.CAMPAIGN_WEEKS)]
        weeks[0].append((giver_id, week_hours))
        since = now - timedelta(days=7 * rules.CAMPAIGN_WEEKS)
        for g in await self._gifts.gifts_received(target_id, since):
            if g.points >= 0:
                continue
            age = (now - g.created_at).total_seconds() / 3600
            index = int(age // week_hours)
            if index < rules.CAMPAIGN_WEEKS:
                weeks[index].append((g.giver_id, week_hours - (age - index * week_hours)))
        return rules.is_coordinated(giver_id, weeks)

    async def call_vote_weight(self, voter: AccountOut, creator_id: uuid.UUID, domain: ArtDomain) -> float:
        """Poids d'un vote d'appel à œuvres : celui d'un don positif, ×0,1 pour un proche du créateur."""
        now = datetime.now(UTC)
        weight = rules.gift_weight(
            1,
            giver_verified=voter.verified,
            giver_aura=max((await self._domain_auras(domain.value, now)).get(voter.id, 0.0), 0.0),
            watched_ratio=1.0,
            positive_gifts_in_domain=await self._gifts.positive_gifts_in_domain(voter.id, domain.value),
        )
        count, to_creator, total = await self._gifts.support_profile(
            voter.id, creator_id, now - timedelta(days=rules.CLOSE_WINDOW_DAYS)
        )
        follower = await self._follows.is_following(voter.id, creator_id)
        return rules.battle_vote_weight(
            weight, is_close_supporter=rules.is_close_supporter(count, to_creator, total, is_follower=follower)
        )

    async def palier_in(self, account_id: uuid.UUID, domain: ArtDomain) -> int:
        """Palier d'un créateur dans un domaine (1 sans aura)."""
        aura = (await self._domain_auras(domain.value, datetime.now(UTC))).get(account_id, 0.0)
        return rules.palier(aura)

    async def paliers(self, wanted: list[tuple[uuid.UUID, ArtDomain]]) -> dict[tuple[uuid.UUID, ArtDomain], int]:
        """`palier_in` pour plusieurs (compte, domaine) : l'aura de chaque domaine n'est calculée qu'une fois."""
        at = datetime.now(UTC)
        auras = {domain: await self._domain_auras(domain.value, at) for domain in dict.fromkeys(d for _, d in wanted)}
        return {(a, d): rules.palier(auras[d].get(a, 0.0)) for a, d in wanted}

    async def summaries(self, content_ids: list[uuid.UUID]) -> dict[uuid.UUID, AuraSummary]:
        totals = await self._gifts.totals(content_ids)
        yesterday = await self._gifts.totals(content_ids, before=datetime.now(UTC) - timedelta(days=1))
        result = {}
        for cid in content_ids:
            plus, minus = totals.get(cid, (0.0, 0.0))
            trend = rules.trend_percent(plus, yesterday.get(cid, (0.0, 0.0))[0])
            result[cid] = AuraSummary(
                content_id=cid,
                plus=rules.display_aura(plus),
                minus=rules.display_aura(minus),
                contested=rules.is_contested(plus, minus),
                has_today=trend is not None,
                today_percent=trend or 0.0,
            )
        return result

    async def positive_weights(
        self, content_ids: list[uuid.UUID], since: datetime, until: datetime
    ) -> dict[uuid.UUID, float]:
        return await self._gifts.positive_weights(content_ids, since, until)

    async def weights_by_giver(
        self, content_ids: list[uuid.UUID], since: datetime, until: datetime
    ) -> dict[uuid.UUID, dict[uuid.UUID, float]]:
        """Qui a donné combien à chacune de ces œuvres pendant une période : le flair et le duel à la une."""
        return await self._gifts.weights_by_giver(content_ids, since, until)

    async def votes_by_giver(
        self, content_ids: list[uuid.UUID], since: datetime, until: datetime
    ) -> dict[uuid.UUID, dict[uuid.UUID, tuple[float, float]]]:
        """Les votes d'un duel : pour chaque juge, (points, poids) par œuvre ; voir `rules.duel_votes`."""
        return await self._gifts.votes_by_giver(content_ids, since, until)

    async def given_by(
        self, giver_id: uuid.UUID, content_ids: list[uuid.UUID]
    ) -> dict[uuid.UUID, tuple[float, datetime]]:
        """Mon don sur chacune de ces œuvres : (points signés, date du premier)."""
        return await self._gifts.given_by(giver_id, content_ids)

    async def record_battle_stake(
        self, creator_id: uuid.UUID, content_id: uuid.UUID, domain: str, stake: float
    ) -> None:
        """Inscrit l'enjeu d'une battle dans le registre : il compte dans l'aura du créateur, pas dans l'œuvre."""
        now = datetime.now(UTC)
        await self._gifts.add(
            AuraGift(
                giver_id=creator_id,
                content_id=content_id,
                creator_id=creator_id,
                domain=domain,
                points=0.0,
                cost=0.0,
                weight=rules.battle_stake_weight(stake),
                watched_ratio=0.0,
                week=iso_week(now),
                source="battle_stake",
            )
        )

    # ------------------------------------------------------------------
    # Aura des créateurs
    # ------------------------------------------------------------------

    async def _received(self, domain: str, at: datetime) -> list[rules.ReceivedGift]:
        # Les œuvres retirées par la modération ne comptent plus : leur aura est gelée, pas effacée (un recours
        # peut les rendre, et elle revient alors telle quelle).
        rows = await self._gifts.received_in_domain(domain, at, await self._contents.removed_ids())
        return [
            rules.ReceivedGift(giver_id=g, creator_id=c, weight=w, age_days=(at - created).total_seconds() / 86400)
            for g, c, w, created in rows
        ]

    async def _domain_auras(self, domain: str, at: datetime) -> dict[object, float]:
        return dict(rules.domain_auras(await self._received(domain, at)))

    async def gifts_received(self, creator_id: uuid.UUID, since: datetime | None = None) -> list[GiftRecord]:
        return [_record(g) for g in await self._gifts.gifts_received(creator_id, since)]

    async def gifts_given(self, giver_id: uuid.UUID, since: datetime | None = None) -> list[GiftRecord]:
        return [_record(g) for g in await self._gifts.gifts_given(giver_id, since)]

    async def positive_by(
        self, giver_ids: set[uuid.UUID], since: datetime
    ) -> list[tuple[uuid.UUID, uuid.UUID, datetime]]:
        """(œuvre, donateur, dernier don) : l'aura positive que ces comptes ont donnée depuis `since`."""
        return await self._gifts.positive_by(giver_ids, since)

    async def donors(self, content_id: uuid.UUID, viewer: AccountOut | None) -> WorkDonorsOut:
        """Qui a donné à cette œuvre. L'aura des comptes absents reste sur l'œuvre, sur une seule ligne « Compte
        supprimé » (avant comme après l'effacement, où leurs dons passent au compte technique)."""
        # Le total de chaque donateur ; le compte technique réunit plusieurs comptes effacés : ses dons se comptent
        # un par un, ceux qui donnent à part de ceux qui retirent.
        await self._contents.get_for(viewer, content_id)  # privée ou bloquée : qui a donné ne se voit pas non plus
        totals: dict[tuple[uuid.UUID, bool], float] = {}
        for g in await self._gifts.gifts_on(content_id):
            key = (g.giver_id, g.points > 0 if g.giver_id == ERASED_ID else True)
            totals[key] = totals.get(key, 0.0) + g.points
        mine = totals.get((viewer.id, True), 0.0) if viewer else 0.0
        # Les lignes « Compte supprimé » se regroupent, celles qui donnent à part de celles qui retirent.
        cards: dict[uuid.UUID, AccountOut] = {}
        merged: dict[tuple[uuid.UUID, bool], float] = {}
        for (giver_id, _), points in totals.items():
            person = await self._identity.visible(giver_id)
            cards[person.id] = person
            merged[(person.id, points > 0)] = merged.get((person.id, points > 0), 0.0) + points
        lines = []
        for (person_id, _), points in merged.items():
            person = cards[person_id]
            lines.append(
                DonorLine(
                    handle=person.handle, display_name=person.display_name, avatar_url=person.avatar_url, points=points
                )
            )
        return WorkDonorsOut(
            gave=sorted([d for d in lines if d.points > 0], key=lambda d: -d.points),
            took=sorted([d for d in lines if d.points < 0], key=lambda d: d.points),
            my_points=mine,
        )

    async def withdraw(self, giver: AccountOut, content_id: uuid.UUID) -> WithdrawOut:
        """Reprendre son don, à tout moment : la place se libère sur l'œuvre, et l'on peut redonner."""
        gifts = await self._gifts.withdraw(giver.id, content_id)
        if not gifts:
            raise RuleViolationError("Tu n'as pas donné d'aura à cette œuvre.")
        return WithdrawOut(withdrawn=sum(g.points for g in gifts))

    async def forget_content(self, content_id: uuid.UUID) -> None:
        """Œuvre supprimée : son aura disparaît du créateur, et les dons qu'elle avait reçus avec elle."""
        await self._gifts.forget_content(content_id)

    async def creator_aura(self, account_id: uuid.UUID, now: datetime | None = None) -> CreatorAuraOut:
        now = now or datetime.now(UTC)
        result = []
        for domain in await self._gifts.domains_received(account_id):
            if not domain:
                continue  # publications libres : leur aura ne compte pour aucun salon
            gifts = await self._received(domain, now)
            overall = rules.domain_auras(gifts)
            peers = {g for g, a in overall.items() if a >= rules.PEER_THRESHOLD}
            from_peers = rules.domain_auras(gifts, keep=peers.__contains__).get(account_id, 0.0)
            from_public = rules.domain_auras(gifts, keep=_outside(peers)).get(account_id, 0.0)
            received_now = _positive(gifts, account_id)
            received_week_ago = _positive(await self._received(domain, now - timedelta(days=7)), account_id)
            trend = rules.trend_percent(received_now, received_week_ago)
            result.append(
                DomainAuraOut(
                    domain=ArtDomain(domain),
                    score=rules.display_aura(received_now),
                    palier=rules.palier(overall.get(account_id, 0.0)),
                    peers=rules.level_label(from_peers),
                    public=rules.level_label(from_public),
                    has_trend=trend is not None,
                    trend_percent=trend or 0.0,
                )
            )
        return CreatorAuraOut(account_id=account_id, domains=result)

    async def talents(self, domain: ArtDomain, limit: int, now: datetime | None = None) -> list[TalentAura]:
        """Nouveaux talents d'un salon, du plus net écart pairs / public au plus faible."""
        now = now or datetime.now(UTC)
        gifts = await self._received(domain.value, now)
        overall = rules.domain_auras(gifts)
        peers = {g for g, a in overall.items() if a >= rules.PEER_THRESHOLD}
        from_peers = rules.domain_auras(gifts, keep=peers.__contains__)
        from_public = rules.domain_auras(gifts, keep=_outside(peers))
        found = []
        for creator, aura in overall.items():
            level = rules.palier(aura)
            p, q = from_peers.get(creator, 0.0), from_public.get(creator, 0.0)
            if isinstance(creator, uuid.UUID) and rules.is_new_talent(p, q):
                found.append(
                    (
                        p - max(q, 0.0),
                        TalentAura(
                            account_id=creator, palier=level, peers=rules.level_label(p), public=rules.level_label(q)
                        ),
                    )
                )
        found.sort(key=lambda pair: pair[0], reverse=True)
        return [t for _, t in found[:limit]]


def _outside(group: set[object]) -> Callable[[Hashable], bool]:
    """Prédicat : le donneur n'appartient pas au groupe (aura du public)."""
    return lambda giver: giver not in group


def _positive(gifts: list[rules.ReceivedGift], creator_id: uuid.UUID) -> float:
    """Aura positive reçue par un créateur, érodée dans le temps."""
    return sum(g.weight * rules.decay(g.age_days) for g in gifts if g.creator_id == creator_id and g.weight > 0)


def _record(gift: AuraGift) -> GiftRecord:
    return GiftRecord(
        giver_id=gift.giver_id,
        creator_id=gift.creator_id,
        content_id=gift.content_id,
        points=gift.points,
        aura=gift.weight,
        given_at=gift.created_at,
    )
