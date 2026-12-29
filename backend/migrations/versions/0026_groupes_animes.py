"""Groupes animés : qui écrit dans un groupe, sa description et sa photo, la parole donnée par son créateur, les
demandes pour écrire, l'aura des messages et le lien d'invitation

Révision : 0026
Précédente : 0025
Écrite le : 2026-12-13 18:00:00
"""

from collections.abc import Sequence

import sqlalchemy as sa
from alembic import op

revision: str = "0026"
down_revision: str | Sequence[str] | None = "0025"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def upgrade() -> None:
    # Les groupes qui existent déjà restent ce qu'ils sont : tout le monde y écrit.
    with op.batch_alter_table("msg_conversations") as batch:
        batch.add_column(sa.Column("write_mode", sa.String(10), nullable=False, server_default="everyone"))
        batch.add_column(sa.Column("description", sa.String(300), nullable=False, server_default=""))
        batch.add_column(sa.Column("photo_id", sa.Uuid(), nullable=True))
        batch.add_column(sa.Column("invite_code", sa.String(24), nullable=True))
        batch.create_unique_constraint("uq_msg_conversations_invite_code", ["invite_code"])
    with op.batch_alter_table("msg_members") as batch:
        batch.add_column(sa.Column("can_write", sa.Boolean(), nullable=False, server_default=sa.false()))
    op.create_table(
        "msg_write_requests",
        sa.Column("id", sa.Uuid(), primary_key=True),
        sa.Column("conversation_id", sa.Uuid(), sa.ForeignKey("msg_conversations.id"), nullable=False),
        sa.Column("account_id", sa.Uuid(), sa.ForeignKey("identity_accounts.id"), nullable=False),
        sa.Column("sentence", sa.String(140), nullable=False, server_default=""),
        sa.Column("status", sa.String(10), nullable=False, server_default="pending"),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("decided_at", sa.DateTime(timezone=True), nullable=True),
        sa.UniqueConstraint("conversation_id", "account_id"),
    )
    op.create_index("ix_msg_write_requests_conversation_id", "msg_write_requests", ["conversation_id"])
    op.create_index("ix_msg_write_requests_account_id", "msg_write_requests", ["account_id"])
    op.create_table(
        "msg_message_auras",
        sa.Column("id", sa.Uuid(), primary_key=True),
        sa.Column("message_id", sa.Uuid(), sa.ForeignKey("msg_messages.id"), nullable=False),
        sa.Column("account_id", sa.Uuid(), sa.ForeignKey("identity_accounts.id"), nullable=False),
        sa.Column("points", sa.Integer(), nullable=False),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.UniqueConstraint("message_id", "account_id"),
    )
    op.create_index("ix_msg_message_auras_message_id", "msg_message_auras", ["message_id"])
    op.create_index("ix_msg_message_auras_account_id", "msg_message_auras", ["account_id"])


def downgrade() -> None:
    op.drop_index("ix_msg_message_auras_account_id", table_name="msg_message_auras")
    op.drop_index("ix_msg_message_auras_message_id", table_name="msg_message_auras")
    op.drop_table("msg_message_auras")
    op.drop_index("ix_msg_write_requests_account_id", table_name="msg_write_requests")
    op.drop_index("ix_msg_write_requests_conversation_id", table_name="msg_write_requests")
    op.drop_table("msg_write_requests")
    with op.batch_alter_table("msg_members") as batch:
        batch.drop_column("can_write")
    with op.batch_alter_table("msg_conversations") as batch:
        batch.drop_constraint("uq_msg_conversations_invite_code", type_="unique")
        batch.drop_column("invite_code")
        batch.drop_column("photo_id")
        batch.drop_column("description")
        batch.drop_column("write_mode")
