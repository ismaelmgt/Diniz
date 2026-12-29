"""Les directs : un artiste filme son atelier pour ses abonnés (diffusé par LiveKit)

Révision : 0018
Précédente : 0017
Écrite le : 2026-11-28 18:00:00
"""

from collections.abc import Sequence

import sqlalchemy as sa
from alembic import op

revision: str = "0018"
down_revision: str | Sequence[str] | None = "0017"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def upgrade() -> None:
    op.create_table(
        "streams",
        sa.Column("id", sa.Uuid(), primary_key=True),
        sa.Column("owner_id", sa.Uuid(), sa.ForeignKey("identity_accounts.id"), nullable=False),
        sa.Column("genesis_id", sa.Uuid(), nullable=True),
        sa.Column("title", sa.String(80), nullable=False, server_default=""),
        sa.Column("started_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("ended_at", sa.DateTime(timezone=True), nullable=True),
    )
    op.create_index("ix_streams_owner_id", "streams", ["owner_id"])
    op.create_index("ix_streams_started_at", "streams", ["started_at"])


def downgrade() -> None:
    op.drop_index("ix_streams_started_at", table_name="streams")
    op.drop_index("ix_streams_owner_id", table_name="streams")
    op.drop_table("streams")
