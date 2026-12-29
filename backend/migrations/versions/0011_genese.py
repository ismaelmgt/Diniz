"""La Genèse : les fragments d'une œuvre en train de naître (les stories de DINIZ)

Révision : 0011
Précédente : 0010
Écrite le : 2026-11-28 00:30:00
"""

from collections.abc import Sequence

import sqlalchemy as sa
from alembic import op

revision: str = "0011"
down_revision: str | Sequence[str] | None = "0010"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def upgrade() -> None:
    op.create_table(
        "geneses",
        sa.Column("id", sa.Uuid(), primary_key=True),
        sa.Column("owner_id", sa.Uuid(), sa.ForeignKey("identity_accounts.id"), nullable=False),
        sa.Column("title", sa.String(length=80), nullable=False),
        sa.Column("content_id", sa.Uuid(), nullable=True),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("attached_at", sa.DateTime(timezone=True), nullable=True),
    )
    op.create_index("ix_geneses_owner_id", "geneses", ["owner_id"])
    op.create_index("ix_geneses_content_id", "geneses", ["content_id"])
    op.create_table(
        "genesis_fragments",
        sa.Column("id", sa.Uuid(), primary_key=True),
        sa.Column("genesis_id", sa.Uuid(), sa.ForeignKey("geneses.id"), nullable=False),
        sa.Column("owner_id", sa.Uuid(), sa.ForeignKey("identity_accounts.id"), nullable=False),
        sa.Column("media_id", sa.Uuid(), nullable=False),
        sa.Column("note", sa.String(length=140), nullable=False),
        sa.Column("sha256", sa.String(length=64), nullable=False),
        sa.Column("rights_work_id", sa.String(length=80), nullable=False),
        sa.Column("sealed_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
    )
    op.create_index("ix_genesis_fragments_genesis_id", "genesis_fragments", ["genesis_id"])
    op.create_index("ix_genesis_fragments_owner_id", "genesis_fragments", ["owner_id"])
    op.create_index("ix_genesis_fragments_created_at", "genesis_fragments", ["created_at"])
    op.create_table(
        "genesis_views",
        sa.Column("id", sa.Uuid(), primary_key=True),
        sa.Column("fragment_id", sa.Uuid(), sa.ForeignKey("genesis_fragments.id"), nullable=False),
        sa.Column("viewer_id", sa.Uuid(), sa.ForeignKey("identity_accounts.id"), nullable=False),
        sa.Column("seen_at", sa.DateTime(timezone=True), nullable=False),
        sa.UniqueConstraint("fragment_id", "viewer_id"),
    )
    op.create_index("ix_genesis_views_fragment_id", "genesis_views", ["fragment_id"])
    op.create_index("ix_genesis_views_viewer_id", "genesis_views", ["viewer_id"])
    op.create_table(
        "genesis_aura",
        sa.Column("id", sa.Uuid(), primary_key=True),
        sa.Column("fragment_id", sa.Uuid(), sa.ForeignKey("genesis_fragments.id"), nullable=False),
        sa.Column("account_id", sa.Uuid(), sa.ForeignKey("identity_accounts.id"), nullable=False),
        sa.Column("given_at", sa.DateTime(timezone=True), nullable=False),
        sa.UniqueConstraint("fragment_id", "account_id"),
    )
    op.create_index("ix_genesis_aura_fragment_id", "genesis_aura", ["fragment_id"])
    op.create_index("ix_genesis_aura_account_id", "genesis_aura", ["account_id"])
    op.create_table(
        "genesis_follows",
        sa.Column("id", sa.Uuid(), primary_key=True),
        sa.Column("genesis_id", sa.Uuid(), sa.ForeignKey("geneses.id"), nullable=False),
        sa.Column("account_id", sa.Uuid(), sa.ForeignKey("identity_accounts.id"), nullable=False),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.UniqueConstraint("genesis_id", "account_id"),
    )
    op.create_index("ix_genesis_follows_genesis_id", "genesis_follows", ["genesis_id"])
    op.create_index("ix_genesis_follows_account_id", "genesis_follows", ["account_id"])


def downgrade() -> None:
    for table in ("genesis_follows", "genesis_aura", "genesis_views", "genesis_fragments", "geneses"):
        op.drop_table(table)
