"""Le remix : une œuvre garde l'œuvre d'un autre qu'elle reprend (son crédit ne se retire pas), et un brouillon de remix
la garde jusqu'à sa publication

Révision : 0014
Précédente : 0013
Écrite le : 2026-11-28 03:30:00
"""

from collections.abc import Sequence

import sqlalchemy as sa
from alembic import op

revision: str = "0014"
down_revision: str | Sequence[str] | None = "0013"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def upgrade() -> None:
    with op.batch_alter_table("content_items", schema=None) as batch_op:
        batch_op.add_column(sa.Column("remix_of_id", sa.Uuid(), nullable=True))
        batch_op.create_index("ix_content_items_remix_of_id", ["remix_of_id"])
    with op.batch_alter_table("drafts", schema=None) as batch_op:
        batch_op.add_column(sa.Column("remix_of_id", sa.Uuid(), nullable=True))


def downgrade() -> None:
    with op.batch_alter_table("drafts", schema=None) as batch_op:
        batch_op.drop_column("remix_of_id")
    with op.batch_alter_table("content_items", schema=None) as batch_op:
        batch_op.drop_index("ix_content_items_remix_of_id")
        batch_op.drop_column("remix_of_id")
