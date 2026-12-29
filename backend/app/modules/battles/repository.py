import uuid
from datetime import datetime

from sqlalchemy import func, select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.ext.asyncio import AsyncSession

from app.modules.battles.models import (
    Battle,
    BattleDuel,
    BattleFlair,
    BattleParticipant,
    BattleRating,
    BattleTheme,
    BattleThemeProposal,
    BattleThemeVote,
)


class BattleRepository:
    def __init__(self, session: AsyncSession) -> None:
        self._session = session

    async def create(self, battle: Battle, participants: list[BattleParticipant]) -> Battle:
        self._session.add(battle)
        await self._session.flush()
        for p in participants:
            p.battle_id = battle.id
            self._session.add(p)
        await self._session.commit()
        await self._session.refresh(battle)
        return battle

    async def get(self, battle_id: uuid.UUID) -> Battle | None:
        return await self._session.get(Battle, battle_id)

    async def participants(self, battle_id: uuid.UUID) -> list[BattleParticipant]:
        rows = await self._session.scalars(
            select(BattleParticipant).where(BattleParticipant.battle_id == battle_id).order_by(BattleParticipant.id)
        )
        return list(rows)

    async def by_status(self, status: str, limit: int = 30, domain: str | None = None) -> list[Battle]:
        """Les battles d'un statut, les plus récentes d'abord ; `domain` : celles d'un salon (choisies avant la limite,
        pour qu'un salon calme ne perde pas les siennes derrière celles des autres)."""
        query = select(Battle).where(Battle.status == status)
        if domain is not None:
            query = query.where(Battle.domain == domain)
        rows = await self._session.scalars(query.order_by(Battle.created_at.desc()).limit(limit))
        return list(rows)

    async def count_by_status(self, status: str, domain: str | None = None) -> int:
        query = select(func.count()).select_from(Battle).where(Battle.status == status)
        if domain is not None:
            query = query.where(Battle.domain == domain)
        return int(await self._session.scalar(query) or 0)

    async def involving(self, account_id: uuid.UUID, responses: tuple[str, ...]) -> list[Battle]:
        rows = await self._session.scalars(
            select(Battle)
            .join(BattleParticipant, BattleParticipant.battle_id == Battle.id)
            .where(BattleParticipant.account_id == account_id, BattleParticipant.response.in_(responses))
            .order_by(Battle.created_at.desc())
        )
        return list(rows)

    async def recent_challenges(self, creator_id: uuid.UUID, invitee_id: uuid.UUID, since: datetime) -> int:
        rows = await self._session.scalars(
            select(Battle.id)
            .join(BattleParticipant, BattleParticipant.battle_id == Battle.id)
            .where(
                Battle.created_by == creator_id, BattleParticipant.account_id == invitee_id, Battle.created_at >= since
            )
        )
        return len(list(rows))

    async def results_of(self, account_id: uuid.UUID) -> list[tuple[Battle, BattleParticipant]]:
        rows = await self._session.execute(
            select(Battle, BattleParticipant)
            .join(BattleParticipant, BattleParticipant.battle_id == Battle.id)
            .where(BattleParticipant.account_id == account_id, Battle.status == "closed", BattleParticipant.rank >= 1)
            .order_by(Battle.ends_at.desc())
        )
        return [(row[0], row[1]) for row in rows]

    async def save(self) -> None:
        await self._session.commit()

    # ─── Version D ───

    async def add_participant(self, participant: BattleParticipant) -> None:
        self._session.add(participant)
        await self._session.commit()

    async def add_duel(self, duel: BattleDuel) -> None:
        self._session.add(duel)
        await self._session.commit()

    async def duel(self, battle_id: uuid.UUID) -> BattleDuel | None:
        return await self._session.get(BattleDuel, battle_id)

    async def duels_of(self, battle_ids: list[uuid.UUID]) -> dict[uuid.UUID, BattleDuel]:
        if not battle_ids:
            return {}
        rows = await self._session.scalars(select(BattleDuel).where(BattleDuel.battle_id.in_(battle_ids)))
        return {d.battle_id: d for d in rows}

    async def waiting_players(self, domain: str) -> list[tuple[Battle, uuid.UUID]]:
        """Les duels « Jouer » en recherche d'adversaire dans un salon : (battle, le créateur qui attend)."""
        rows = await self._session.execute(
            select(Battle, BattleParticipant.account_id)
            .join(BattleDuel, BattleDuel.battle_id == Battle.id)
            .join(BattleParticipant, BattleParticipant.battle_id == Battle.id)
            .where(Battle.status == "pending", Battle.domain == domain, BattleDuel.kind == "play")
            .order_by(Battle.created_at)
        )
        return [(row[0], row[1]) for row in rows]

    async def duels_in(self, statuses: tuple[str, ...], limit: int = 200) -> list[Battle]:
        rows = await self._session.scalars(
            select(Battle)
            .join(BattleDuel, BattleDuel.battle_id == Battle.id)
            .where(Battle.status.in_(statuses))
            .order_by(Battle.created_at.desc())
            .limit(limit)
        )
        return list(rows)

    async def arena_since(self, domain: str | None, since: datetime) -> list[Battle]:
        """Les duels de l'arène d'un salon (tous les salons : None) ouverts depuis `since`, et tous ceux encore en
        cours, les plus récents d'abord."""
        query = (
            select(Battle)
            .join(BattleDuel, BattleDuel.battle_id == Battle.id)
            .where(BattleDuel.kind == "arena", (Battle.created_at >= since) | (Battle.status == "active"))
            .order_by(Battle.created_at.desc())
        )
        if domain is not None:
            query = query.where(Battle.domain == domain)
        return list(await self._session.scalars(query))

    async def duels_since(self, since: datetime) -> list[Battle]:
        """Tous les duels (pas les battles d'avant la D) ouverts depuis `since`, les plus récents d'abord."""
        rows = await self._session.scalars(
            select(Battle)
            .join(BattleDuel, BattleDuel.battle_id == Battle.id)
            .where(Battle.created_at >= since)
            .order_by(Battle.created_at.desc())
        )
        return list(rows)

    async def duels_involving(self, account_id: uuid.UUID, since: datetime) -> list[Battle]:
        """Mes duels : tous ceux en cours, et ceux finis ou annulés depuis `since`."""
        rows = await self._session.scalars(
            select(Battle)
            .join(BattleDuel, BattleDuel.battle_id == Battle.id)
            .join(BattleParticipant, BattleParticipant.battle_id == Battle.id)
            .where(
                BattleParticipant.account_id == account_id,
                BattleParticipant.response != "declined",
                (Battle.status.in_(("pending", "active"))) | (Battle.created_at >= since),
            )
            .order_by(Battle.created_at.desc())
        )
        return list(rows)

    async def series(self, series_id: uuid.UUID) -> list[tuple[Battle, BattleDuel]]:
        rows = await self._session.execute(
            select(Battle, BattleDuel)
            .join(BattleDuel, BattleDuel.battle_id == Battle.id)
            .where(BattleDuel.series_id == series_id)
            .order_by(BattleDuel.round)
        )
        return [(row[0], row[1]) for row in rows]

    async def finals(self, domain: str, season: str) -> list[tuple[Battle, BattleDuel]]:
        rows = await self._session.execute(
            select(Battle, BattleDuel)
            .join(BattleDuel, BattleDuel.battle_id == Battle.id)
            .where(Battle.domain == domain, BattleDuel.kind == "final", BattleDuel.season == season)
            .order_by(BattleDuel.stage, Battle.created_at)
        )
        return [(row[0], row[1]) for row in rows]

    async def theme(self, domain: str, day: str) -> BattleTheme | None:
        return await self._session.scalar(
            select(BattleTheme).where(BattleTheme.domain == domain, BattleTheme.day == day)
        )

    async def add_theme(self, theme: BattleTheme) -> BattleTheme:
        """Le thème du jour, une seule fois par salon et par jour (deux lectures simultanées : la première gagne)."""
        self._session.add(theme)
        try:
            await self._session.commit()
        except IntegrityError:
            await self._session.rollback()
            existing = await self.theme(theme.domain, theme.day)
            assert existing is not None
            return existing
        return theme

    async def theme_votes(self, domain: str, day: str) -> dict[str, int]:
        rows = await self._session.execute(
            select(BattleThemeVote.theme, func.count())
            .where(BattleThemeVote.domain == domain, BattleThemeVote.day == day)
            .group_by(BattleThemeVote.theme)
        )
        return {theme: int(n) for theme, n in rows.all()}

    async def my_theme_vote(self, domain: str, day: str, account_id: uuid.UUID) -> BattleThemeVote | None:
        return await self._session.scalar(
            select(BattleThemeVote).where(
                BattleThemeVote.domain == domain, BattleThemeVote.day == day, BattleThemeVote.account_id == account_id
            )
        )

    async def add_theme_vote(self, vote: BattleThemeVote) -> None:
        self._session.add(vote)
        await self._session.commit()

    async def theme_proposals(self, domain: str, day: str) -> list[BattleThemeProposal]:
        """Les thèmes proposés pour ce jour, dans l'ordre où ils sont arrivés."""
        rows = await self._session.scalars(
            select(BattleThemeProposal)
            .where(BattleThemeProposal.domain == domain, BattleThemeProposal.day == day)
            .order_by(BattleThemeProposal.created_at)
        )
        return list(rows.all())

    async def add_theme_proposal(self, proposal: BattleThemeProposal) -> None:
        self._session.add(proposal)
        await self._session.commit()

    async def rating(self, account_id: uuid.UUID, domain: str, season: str) -> BattleRating | None:
        return await self._session.scalar(
            select(BattleRating).where(
                BattleRating.account_id == account_id, BattleRating.domain == domain, BattleRating.season == season
            )
        )

    async def rating_or_new(self, account_id: uuid.UUID, domain: str, season: str) -> BattleRating:
        found = await self.rating(account_id, domain, season)
        if found is None:
            found = BattleRating(account_id=account_id, domain=domain, season=season, rating=1000.0, wins=0, losses=0)
            self._session.add(found)
            await self._session.flush()
        return found

    async def ranking(self, domain: str, season: str) -> list[BattleRating]:
        """Le classement de la saison : les victoires d'abord, puis le niveau."""
        rows = await self._session.scalars(
            select(BattleRating)
            .where(
                BattleRating.domain == domain,
                BattleRating.season == season,
                BattleRating.wins + BattleRating.losses > 0,
            )
            .order_by(BattleRating.wins.desc(), BattleRating.rating.desc(), BattleRating.losses)
        )
        return list(rows)

    async def add_flair(self, account_ids: list[uuid.UUID], battle_id: uuid.UUID) -> None:
        for account_id in account_ids:
            self._session.add(BattleFlair(account_id=account_id, battle_id=battle_id))
        await self._session.commit()

    async def has_flair(self, account_id: uuid.UUID, battle_id: uuid.UUID) -> bool:
        found = await self._session.scalar(
            select(BattleFlair.id).where(BattleFlair.account_id == account_id, BattleFlair.battle_id == battle_id)
        )
        return found is not None

    async def flair_of(self, account_id: uuid.UUID) -> int:
        count = await self._session.scalar(
            select(func.count()).select_from(BattleFlair).where(BattleFlair.account_id == account_id)
        )
        return int(count or 0)
