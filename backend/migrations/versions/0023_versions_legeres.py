"""Versions légères des médias : photo et vidéo plus petites, flux adaptatif (qualité selon le réseau)

Révision : 0023
Précédente : 0022
Écrite le : 2026-11-28 23:00:00
"""

from collections.abc import Sequence

import sqlalchemy as sa
from alembic import op

revision: str = "0023"
down_revision: str | Sequence[str] | None = "0022"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def upgrade() -> None:
    op.create_table(
        "media_renditions",
        sa.Column("media_id", sa.Uuid(), sa.ForeignKey("media_assets.id"), primary_key=True),
        sa.Column("state", sa.String(10), nullable=False, server_default="pret"),
        sa.Column("eco_key", sa.String(80), nullable=False, server_default=""),
        sa.Column("standard_key", sa.String(80), nullable=False, server_default=""),
        sa.Column("stream_key", sa.String(80), nullable=False, server_default=""),
        sa.Column("files", sa.Text(), nullable=False, server_default=""),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
    )


def downgrade() -> None:
    op.drop_table("media_renditions")
