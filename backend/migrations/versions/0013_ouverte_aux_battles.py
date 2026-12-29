"""L'arène : une œuvre est ouverte aux battles par défaut (DINIZ peut la mettre en duel dans son salon)

Révision : 0013
Précédente : 0012
Écrite le : 2026-11-28 02:30:00
"""

from collections.abc import Sequence

import sqlalchemy as sa
from alembic import op

revision: str = "0013"
down_revision: str | Sequence[str] | None = "0012"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def upgrade() -> None:
    with op.batch_alter_table("content_items", schema=None) as batch_op:
        batch_op.add_column(sa.Column("battle_open", sa.Boolean(), server_default=sa.true(), nullable=False))
    with op.batch_alter_table("drafts", schema=None) as batch_op:
        batch_op.add_column(sa.Column("battle_open", sa.Boolean(), server_default=sa.true(), nullable=False))


def downgrade() -> None:
    with op.batch_alter_table("drafts", schema=None) as batch_op:
        batch_op.drop_column("battle_open")
    with op.batch_alter_table("content_items", schema=None) as batch_op:
        batch_op.drop_column("battle_open")
