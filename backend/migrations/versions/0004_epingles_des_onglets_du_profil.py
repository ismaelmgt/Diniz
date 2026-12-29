"""Épingles des onglets Infinite et Collab du profil

Révision : 0004
Précédente : 0003
Écrite le : 2026-11-24 01:37:09.006237
"""

from collections.abc import Sequence

import sqlalchemy as sa
from alembic import op

revision: str = '0004'
down_revision: str | Sequence[str] | None = '0003'
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def upgrade() -> None:
    with op.batch_alter_table('identity_accounts', schema=None) as batch_op:
        batch_op.add_column(sa.Column('pinned_threads', sa.JSON(), server_default=sa.text("'[]'"), nullable=False))
        batch_op.add_column(sa.Column('pinned_collabs', sa.JSON(), server_default=sa.text("'[]'"), nullable=False))



def downgrade() -> None:
    with op.batch_alter_table('identity_accounts', schema=None) as batch_op:
        batch_op.drop_column('pinned_collabs')
        batch_op.drop_column('pinned_threads')

