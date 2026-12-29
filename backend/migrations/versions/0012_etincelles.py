"""Les étincelles : l'aura des stories remplace leurs points d'aura ; « suivre la naissance » disparaît (ce sont les
témoins, ceux qui ont donné une étincelle, qui sont prévenus quand l'œuvre est publiée)

Révision : 0012
Précédente : 0011
Écrite le : 2026-11-28 01:30:00
"""

from collections.abc import Sequence

import sqlalchemy as sa
from alembic import op

revision: str = "0012"
down_revision: str | Sequence[str] | None = "0011"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def upgrade() -> None:
    op.create_table(
        "genesis_sparks",
        sa.Column("id", sa.Uuid(), primary_key=True),
        sa.Column("fragment_id", sa.Uuid(), sa.ForeignKey("genesis_fragments.id"), nullable=False),
        sa.Column("account_id", sa.Uuid(), sa.ForeignKey("identity_accounts.id"), nullable=False),
        sa.Column("given_at", sa.DateTime(timezone=True), nullable=False),
        sa.UniqueConstraint("fragment_id", "account_id"),
    )
    op.create_index("ix_genesis_sparks_fragment_id", "genesis_sparks", ["fragment_id"])
    op.create_index("ix_genesis_sparks_account_id", "genesis_sparks", ["account_id"])
    # Les points d'aura déjà donnés à des stories deviennent des étincelles : leurs auteurs restent témoins.
    op.execute(
        "INSERT INTO genesis_sparks (id, fragment_id, account_id, given_at) "
        "SELECT id, fragment_id, account_id, given_at FROM genesis_aura"
    )
    op.drop_table("genesis_aura")
    op.drop_table("genesis_follows")


def downgrade() -> None:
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
    op.execute(
        "INSERT INTO genesis_aura (id, fragment_id, account_id, given_at) "
        "SELECT id, fragment_id, account_id, given_at FROM genesis_sparks"
    )
    op.drop_table("genesis_sparks")
