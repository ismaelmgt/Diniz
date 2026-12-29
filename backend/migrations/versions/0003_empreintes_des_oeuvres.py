"""Empreintes des œuvres : reconnaître un fichier transformé (son, image) dans le fil des versions d'un projet

Révision : 0003
Précédente : 0002
Écrite le : 2026-11-24
"""

from collections.abc import Sequence

import sqlalchemy as sa
from alembic import op

revision: str = "0003"
down_revision: str | Sequence[str] | None = "0002"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def upgrade() -> None:
    op.create_table(
        "fingerprints",
        sa.Column("media_id", sa.Uuid(), nullable=False),
        sa.Column("engine", sa.String(length=10), nullable=False),
        sa.Column("sound", sa.LargeBinary(), nullable=False),
        sa.Column("images", sa.LargeBinary(), nullable=False),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.PrimaryKeyConstraint("media_id"),
    )


def downgrade() -> None:
    op.drop_table("fingerprints")
