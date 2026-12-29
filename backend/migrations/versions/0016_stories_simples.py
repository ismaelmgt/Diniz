"""Des stories simples : plus d'étincelles ni de témoins

Révision : 0016
Précédente : 0015
Écrite le : 2026-11-28 14:00:00
"""

from collections.abc import Sequence

import sqlalchemy as sa
from alembic import op

revision: str = "0016"
down_revision: str | Sequence[str] | None = "0015"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def upgrade() -> None:
    op.drop_index("ix_genesis_sparks_account_id", table_name="genesis_sparks")
    op.drop_index("ix_genesis_sparks_fragment_id", table_name="genesis_sparks")
    op.drop_table("genesis_sparks")


def downgrade() -> None:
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
