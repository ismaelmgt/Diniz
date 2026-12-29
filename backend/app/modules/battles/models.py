import uuid
from datetime import UTC, datetime

from sqlalchemy import Float, ForeignKey, Integer, String, UniqueConstraint, Uuid
from sqlalchemy.orm import Mapped, mapped_column

from app.core.db import Base, UTCDateTime


def _now() -> datetime:
    return datetime.now(UTC)


class Battle(Base):
    """Battle éphémère de 2 à 10 créateurs (ARCHITECTURE section 6)."""

    __tablename__ = "battles"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    domain: Mapped[str] = mapped_column(String(20))
    theme: Mapped[str] = mapped_column(String(80))
    created_by: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    duration_hours: Mapped[int] = mapped_column(Integer)
    # pending (en attente des réponses) → active → closed ; cancelled si moins de 2 acceptations.
    status: Mapped[str] = mapped_column(String(10), default="pending", index=True)
    starts_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)
    ends_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)


class BattleParticipant(Base):
    __tablename__ = "battle_participants"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    battle_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("battles.id"), index=True)
    account_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    # pending | accepted | declined — un refus n'est jamais montré aux autres.
    response: Mapped[str] = mapped_column(String(10), default="pending")
    content_id: Mapped[uuid.UUID | None] = mapped_column(Uuid, nullable=True)
    share: Mapped[float] = mapped_column(Float, default=0.0)
    rank: Mapped[int] = mapped_column(Integer, default=0)
    stake: Mapped[float] = mapped_column(Float, default=0.0)


# ─── Version D : un thème, deux œuvres, le public choisit avec son aura ───
# Tables à part (la base de développement n'a pas de migrations : on n'ajoute pas de colonne aux tables existantes).


class BattleDuel(Base):
    """Une battle de la version D : un duel, toujours 24 h pour créer puis 24 h pour voter (`battles.ends_at` est la
    fin du vote)."""

    __tablename__ = "battle_duels"

    battle_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("battles.id"), primary_key=True)
    # play (adversaire trouvé), challenge (défi), revenge (revanche), belle, final (finale de saison).
    kind: Mapped[str] = mapped_column(String(10))
    series_id: Mapped[uuid.UUID] = mapped_column(Uuid, index=True)  # le premier duel de la série
    round: Mapped[int] = mapped_column(Integer, default=1)  # 1, puis 2 (revanche), puis 3 (la belle)
    vote_starts_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)
    season: Mapped[str] = mapped_column(String(16), default="", index=True)  # saison du salon, ex. 2026-automne
    stage: Mapped[int] = mapped_column(Integer, default=0)  # finale : 1 premier tour… dernier : la finale


class BattleTheme(Base):
    """Le thème du jour d'un salon."""

    __tablename__ = "battle_themes"
    __table_args__ = (UniqueConstraint("domain", "day"),)

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    domain: Mapped[str] = mapped_column(String(20))
    day: Mapped[str] = mapped_column(String(10))  # 2026-11-22 (UTC)
    theme: Mapped[str] = mapped_column(String(80))


class BattleThemeVote(Base):
    """Le vote d'un membre pour le thème du lendemain, parmi les propositions du salon."""

    __tablename__ = "battle_theme_votes"
    __table_args__ = (UniqueConstraint("domain", "day", "account_id"),)

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    domain: Mapped[str] = mapped_column(String(20), index=True)
    day: Mapped[str] = mapped_column(String(10), index=True)  # le jour du thème choisi (le lendemain du vote)
    theme: Mapped[str] = mapped_column(String(80))
    account_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"))


class BattleThemeProposal(Base):
    """Un thème proposé par un membre du salon pour le lendemain (un par personne et par jour)."""

    __tablename__ = "battle_theme_proposals"
    __table_args__ = (UniqueConstraint("domain", "day", "account_id"),)

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    domain: Mapped[str] = mapped_column(String(20), index=True)
    day: Mapped[str] = mapped_column(String(10), index=True)  # le jour où il serait le thème (le lendemain)
    theme: Mapped[str] = mapped_column(String(80))
    account_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"))
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)


class BattleRating(Base):
    """Le niveau caché d'un créateur dans un salon pour une saison (classement Elo) et ses victoires."""

    __tablename__ = "battle_ratings"
    __table_args__ = (UniqueConstraint("account_id", "domain", "season"),)

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    account_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    domain: Mapped[str] = mapped_column(String(20), index=True)
    season: Mapped[str] = mapped_column(String(16), index=True)
    rating: Mapped[float] = mapped_column(Float, default=1000.0)
    wins: Mapped[int] = mapped_column(Integer, default=0)
    losses: Mapped[int] = mapped_column(Integer, default=0)


class BattleFlair(Base):
    """Un point de flair : ce spectateur avait donné plus d'aura à l'œuvre gagnante d'un duel."""

    __tablename__ = "battle_flair"
    __table_args__ = (UniqueConstraint("account_id", "battle_id"),)

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    account_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    battle_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("battles.id"), index=True)
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=_now)
