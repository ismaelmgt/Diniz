import uuid
from datetime import UTC, datetime

from sqlalchemy import Boolean, ForeignKey, Integer, String, Text, Uuid, false, true
from sqlalchemy.orm import Mapped, mapped_column

from app.core.db import Base, UTCDateTime

CAPTION_MAX = 2200  # comme Instagram


class Content(Base):
    """Une œuvre publiée : un texte (affiché à la place d'un titre) et 1 à 10 médias."""

    __tablename__ = "content_items"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    creator_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"), index=True)
    domain: Mapped[str] = mapped_column(String(20), index=True)
    # Le texte de la publication (2 200 caractères au plus) : il tient lieu de titre partout.
    title: Mapped[str] = mapped_column(Text)
    # Description de l'image pour les lecteurs d'écran (personnes aveugles ou malvoyantes) ; vide si non renseignée.
    alt_text: Mapped[str] = mapped_column(Text, default="")
    media_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("media_assets.id"))  # premier média
    # Son posé sur la publication (facultatif), déjà coupé au passage choisi : joué en boucle.
    sound_media_id: Mapped[uuid.UUID | None] = mapped_column(Uuid, ForeignKey("media_assets.id"), nullable=True)
    # Participation à une battle : anonyme jusqu'à la clôture (le module battles décide de la révélation).
    battle_id: Mapped[uuid.UUID | None] = mapped_column(Uuid, nullable=True, index=True)
    # Origine d'une œuvre importée (« instagram ») et sa date de publication là-bas.
    imported_from: Mapped[str] = mapped_column(String(20), default="")
    original_date: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)
    # Les autres peuvent la reprendre dans une œuvre à eux (le remix), toujours avec son nom dessus.
    remix_open: Mapped[bool] = mapped_column(Boolean, default=False, server_default=false())
    # Un remix : l'œuvre d'un autre qu'elle reprend (son crédit ne se retire pas) ; vide sinon.
    remix_of_id: Mapped[uuid.UUID | None] = mapped_column(Uuid, nullable=True, index=True)
    # Ouverte aux battles : DINIZ peut la mettre en duel dans son salon (l'artiste est prévenu et peut la retirer).
    battle_open: Mapped[bool] = mapped_column(Boolean, default=True, server_default=true())
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=lambda: datetime.now(UTC), index=True)


class ContentMedia(Base):
    """Médias suivants d'un carrousel (le premier est `Content.media_id`)."""

    __tablename__ = "content_media"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    content_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("content_items.id"), index=True)
    media_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("media_assets.id"))
    position: Mapped[int] = mapped_column(Integer)


class ContentCredit(Base):
    """Une personne qui a participé à l'œuvre, et son rôle (« au son », « à l'image »…)."""

    __tablename__ = "content_credits"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    content_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("content_items.id"), index=True)
    account_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("identity_accounts.id"))
    role: Mapped[str] = mapped_column(String(40))
    position: Mapped[int] = mapped_column(Integer)
    # pending : la personne n'a pas encore confirmé ; confirmed ; declined (le crédit n'apparaît plus).
    status: Mapped[str] = mapped_column(String(10), default="pending")


class ContentReply(Base):
    """Une œuvre qui en répond à une autre, dans l'écho (d'un art à l'autre, et ainsi de suite).

    `parent_id` devient vide si l'œuvre à laquelle elle répondait est supprimée : la réponse garde ses propres réponses.
    """

    __tablename__ = "content_replies"

    content_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("content_items.id"), primary_key=True)
    parent_id: Mapped[uuid.UUID | None] = mapped_column(Uuid, ForeignKey("content_items.id"), nullable=True, index=True)
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=lambda: datetime.now(UTC), index=True)


HABILLAGES = ("platine", "magneto", "pochette", "onde")


class ContentDress(Base):
    """L'habillage d'un morceau publié seul : la photo (ou l'étiquette au titre) et le son sont ceux de l'œuvre ;
    l'app de qui écoute dessine l'habillage (tourne-disque, magnéto, pochette, onde)."""

    __tablename__ = "content_dresses"

    content_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("content_items.id"), primary_key=True)
    style: Mapped[str] = mapped_column(String(20))


class ContentPage(Base):
    """La forme « Un texte » : la page telle que l'auteur l'a mise en forme. L'app la dessine en vrai texte ; le
    premier média de l'œuvre n'en est que la couverture (vignettes, partages)."""

    __tablename__ = "content_pages"

    content_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("content_items.id"), primary_key=True)
    layout: Mapped[str] = mapped_column(String(12))
    paper: Mapped[str] = mapped_column(String(7))
    heading: Mapped[str] = mapped_column(Text, default="")
    body: Mapped[str] = mapped_column(Text, default="")
    # Les pages suivantes d'un texte en plusieurs pages (JSON : liste de pages) ; la première est ci-dessus.
    more_json: Mapped[str] = mapped_column(Text, default="[]", server_default="[]", nullable=False)


class ContentModeration(Base):
    """Une œuvre masquée ou retirée par une décision de modération. Table à part : rien n'est effacé, donc un
    recours accepté la rend telle quelle (on supprime la ligne). Tant que la ligne existe, l'œuvre n'apparaît nulle
    part et ne reçoit plus d'aura."""

    __tablename__ = "content_moderation"

    content_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("content_items.id"), primary_key=True)
    state: Mapped[str] = mapped_column(String(10))  # masked (en attente) ou removed (retirée)
    decided_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=lambda: datetime.now(UTC))


class ContentWarning(Base):
    """Une œuvre montrée floutée, derrière un avertissement (« nudite », « violence », « sensible ») : permise sur
    Diniz mais sensible. Posé par l'examen automatique ou par la modération ; levé si un recours aboutit. Table à part :
    rien n'est effacé de l'œuvre."""

    __tablename__ = "content_warnings"

    content_id: Mapped[uuid.UUID] = mapped_column(Uuid, ForeignKey("content_items.id"), primary_key=True)
    kind: Mapped[str] = mapped_column(String(12))
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=lambda: datetime.now(UTC))
