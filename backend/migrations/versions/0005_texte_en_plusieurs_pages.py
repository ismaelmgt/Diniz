"""Un texte en plusieurs pages (carrousel de pages)

Révision : 0005
Précédente : 0004
Écrite le : 2026-11-24 02:20:00
"""

from collections.abc import Sequence

import sqlalchemy as sa
from alembic import op

revision: str = '0005'
down_revision: str | Sequence[str] | None = '0004'
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def upgrade() -> None:
    with op.batch_alter_table('content_pages', schema=None) as batch_op:
        batch_op.add_column(sa.Column('more_json', sa.Text(), server_default='[]', nullable=False))


def downgrade() -> None:
    with op.batch_alter_table('content_pages', schema=None) as batch_op:
        batch_op.drop_column('more_json')
