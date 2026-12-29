"""Les directs chiffrés de bout en bout : la clé publique ML-DSA-65 de l'artiste, qui signe la clé du direct

Révision : 0020
Précédente : 0019
Écrite le : 2026-11-28 20:00:00
"""

from collections.abc import Sequence

import sqlalchemy as sa
from alembic import op

revision: str = "0020"
down_revision: str | Sequence[str] | None = "0019"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def upgrade() -> None:
    with op.batch_alter_table("streams") as batch:
        batch.add_column(sa.Column("signing_key", sa.Text(), nullable=False, server_default=""))


def downgrade() -> None:
    with op.batch_alter_table("streams") as batch:
        batch.drop_column("signing_key")
