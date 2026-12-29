"""Sens des œuvres : un vecteur par œuvre ouverte aux battles, pour n'opposer que des œuvres de même thème

Révision : 0024
Précédente : 0023
Écrite le : 2026-11-29 10:00:00
"""

from collections.abc import Sequence

import sqlalchemy as sa
from alembic import op

revision: str = "0024"
down_revision: str | Sequence[str] | None = "0023"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def upgrade() -> None:
    op.create_table(
        "content_meanings",
        sa.Column("content_id", sa.Uuid(), primary_key=True),
        sa.Column("model", sa.String(60), nullable=False),
        sa.Column("state", sa.String(10), nullable=False),
        sa.Column("vector", sa.LargeBinary(), nullable=False),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
    )


def downgrade() -> None:
    op.drop_table("content_meanings")
