"""Supprimer un projet, retirer une version du fil

Révision : 0008
Précédente : 0007
Écrite le : 2026-11-24 14:20:00
"""

from collections.abc import Sequence

import sqlalchemy as sa
from alembic import op

revision: str = "0008"
down_revision: str | Sequence[str] | None = "0007"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def upgrade() -> None:
    op.add_column("projects", sa.Column("deleted_at", sa.DateTime(timezone=True), nullable=True))
    op.add_column("atelier_versions", sa.Column("withdrawn_at", sa.DateTime(timezone=True), nullable=True))


def downgrade() -> None:
    with op.batch_alter_table("atelier_versions") as batch:
        batch.drop_column("withdrawn_at")
    with op.batch_alter_table("projects") as batch:
        batch.drop_column("deleted_at")
