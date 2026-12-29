"""Les relais : un compte fait passer l'œuvre d'un autre dans le « Pour toi » de ses abonnés, « relayé par » lui

Révision : 0015
Précédente : 0014
Écrite le : 2026-11-28 04:00:00
"""

from collections.abc import Sequence

import sqlalchemy as sa
from alembic import op

revision: str = "0015"
down_revision: str | Sequence[str] | None = "0014"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def upgrade() -> None:
    op.create_table(
        "feed_relays",
        sa.Column("id", sa.Uuid(), nullable=False),
        sa.Column("account_id", sa.Uuid(), nullable=False),
        sa.Column("content_id", sa.Uuid(), nullable=False),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.ForeignKeyConstraint(["account_id"], ["identity_accounts.id"]),
        sa.PrimaryKeyConstraint("id"),
        sa.UniqueConstraint("account_id", "content_id"),
    )
    op.create_index("ix_feed_relays_account_id", "feed_relays", ["account_id"])
    op.create_index("ix_feed_relays_content_id", "feed_relays", ["content_id"])
    op.create_index("ix_feed_relays_created_at", "feed_relays", ["created_at"])


def downgrade() -> None:
    op.drop_index("ix_feed_relays_created_at", table_name="feed_relays")
    op.drop_index("ix_feed_relays_content_id", table_name="feed_relays")
    op.drop_index("ix_feed_relays_account_id", table_name="feed_relays")
    op.drop_table("feed_relays")
