"""Revues des décisions automatiques (moniteur : « elle tient »)

Révision : 0006
Précédente : 0005
Écrite le : 2026-11-24 13:31:38
"""

from collections.abc import Sequence

import sqlalchemy as sa
from alembic import op

revision: str = "0006"
down_revision: str | Sequence[str] | None = "0005"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def upgrade() -> None:
    op.create_table(
        "moderation_checks",
        sa.Column("decision_id", sa.Uuid(), nullable=False),
        sa.Column("moderator_id", sa.Uuid(), nullable=False),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.ForeignKeyConstraint(
            ["decision_id"],
            ["moderation_decisions.id"],
        ),
        sa.ForeignKeyConstraint(
            ["moderator_id"],
            ["identity_accounts.id"],
        ),
        sa.PrimaryKeyConstraint("decision_id"),
    )


def downgrade() -> None:
    op.drop_table("moderation_checks")
