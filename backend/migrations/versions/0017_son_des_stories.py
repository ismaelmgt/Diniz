"""Un morceau de la bibliothèque libre sur une story

Révision : 0017
Précédente : 0016
Écrite le : 2026-11-28 16:00:00
"""

from collections.abc import Sequence

import sqlalchemy as sa
from alembic import op

revision: str = "0017"
down_revision: str | Sequence[str] | None = "0016"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def upgrade() -> None:
    with op.batch_alter_table("genesis_fragments", schema=None) as batch_op:
        batch_op.add_column(sa.Column("sound_track_id", sa.Uuid(), nullable=True))
        batch_op.add_column(sa.Column("sound_start", sa.Float(), nullable=False, server_default="0"))


def downgrade() -> None:
    with op.batch_alter_table("genesis_fragments", schema=None) as batch_op:
        batch_op.drop_column("sound_start")
        batch_op.drop_column("sound_track_id")
