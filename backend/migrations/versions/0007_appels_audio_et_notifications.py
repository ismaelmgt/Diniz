"""Appels audio (module voice) et jetons push des téléphones

Révision : 0007
Précédente : 0006
Écrite le : 2026-11-24 13:36:15
"""

from collections.abc import Sequence

import sqlalchemy as sa
from alembic import op

revision: str = "0007"
down_revision: str | Sequence[str] | None = "0006"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def upgrade() -> None:
    op.create_table(
        "voice_calls",
        sa.Column("id", sa.Uuid(), nullable=False),
        sa.Column("caller_id", sa.Uuid(), nullable=False),
        sa.Column("callee_id", sa.Uuid(), nullable=False),
        sa.Column("state", sa.String(length=10), nullable=False),
        sa.Column("caller_x25519", sa.Text(), nullable=False),
        sa.Column("caller_mlkem", sa.Text(), nullable=False),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("answered_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("ended_at", sa.DateTime(timezone=True), nullable=True),
        sa.ForeignKeyConstraint(
            ["callee_id"],
            ["identity_accounts.id"],
        ),
        sa.ForeignKeyConstraint(
            ["caller_id"],
            ["identity_accounts.id"],
        ),
        sa.PrimaryKeyConstraint("id"),
    )
    with op.batch_alter_table("voice_calls", schema=None) as batch_op:
        batch_op.create_index(batch_op.f("ix_voice_calls_callee_id"), ["callee_id"], unique=False)
        batch_op.create_index(batch_op.f("ix_voice_calls_caller_id"), ["caller_id"], unique=False)
        batch_op.create_index(batch_op.f("ix_voice_calls_created_at"), ["created_at"], unique=False)
        batch_op.create_index(batch_op.f("ix_voice_calls_state"), ["state"], unique=False)

    op.create_table(
        "voice_devices",
        sa.Column("token", sa.String(length=200), nullable=False),
        sa.Column("account_id", sa.Uuid(), nullable=False),
        sa.Column("session_key", sa.String(length=64), nullable=False),
        sa.Column("platform", sa.String(length=10), nullable=False),
        sa.Column("kind", sa.String(length=10), nullable=False),
        sa.Column("sandbox", sa.Boolean(), nullable=False),
        sa.Column("language", sa.String(length=10), nullable=False),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False),
        sa.ForeignKeyConstraint(
            ["account_id"],
            ["identity_accounts.id"],
        ),
        sa.PrimaryKeyConstraint("token"),
    )
    with op.batch_alter_table("voice_devices", schema=None) as batch_op:
        batch_op.create_index(batch_op.f("ix_voice_devices_account_id"), ["account_id"], unique=False)
        batch_op.create_index(batch_op.f("ix_voice_devices_session_key"), ["session_key"], unique=False)


def downgrade() -> None:
    with op.batch_alter_table("voice_devices", schema=None) as batch_op:
        batch_op.drop_index(batch_op.f("ix_voice_devices_session_key"))
        batch_op.drop_index(batch_op.f("ix_voice_devices_account_id"))

    op.drop_table("voice_devices")
    with op.batch_alter_table("voice_calls", schema=None) as batch_op:
        batch_op.drop_index(batch_op.f("ix_voice_calls_state"))
        batch_op.drop_index(batch_op.f("ix_voice_calls_created_at"))
        batch_op.drop_index(batch_op.f("ix_voice_calls_caller_id"))
        batch_op.drop_index(batch_op.f("ix_voice_calls_callee_id"))

    op.drop_table("voice_calls")
