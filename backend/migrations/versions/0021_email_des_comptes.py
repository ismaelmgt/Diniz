"""L'e-mail des comptes : vérifié par un code, il freine les faux comptes et sert à retrouver son compte

Révision : 0021
Précédente : 0020
Écrite le : 2026-11-28 21:00:00
"""

from collections.abc import Sequence

import sqlalchemy as sa
from alembic import op

revision: str = "0021"
down_revision: str | Sequence[str] | None = "0020"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def upgrade() -> None:
    with op.batch_alter_table("identity_accounts") as batch:
        batch.add_column(sa.Column("email", sa.String(254), nullable=False, server_default=""))
        batch.add_column(sa.Column("email_verified_at", sa.DateTime(timezone=True), nullable=True))
    op.create_index("ix_identity_accounts_email", "identity_accounts", ["email"])
    op.create_table(
        "identity_email_codes",
        sa.Column("id", sa.Uuid(), primary_key=True),
        sa.Column("email", sa.String(254), nullable=False),
        sa.Column("purpose", sa.String(10), nullable=False),
        sa.Column("account_id", sa.Uuid(), sa.ForeignKey("identity_accounts.id"), nullable=True),
        sa.Column("code_hash", sa.String(64), nullable=False),
        sa.Column("attempts", sa.Integer(), nullable=False, server_default="0"),
        sa.Column("expires_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("used_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
    )
    op.create_index("ix_identity_email_codes_email", "identity_email_codes", ["email"])
    op.create_index("ix_identity_email_codes_account_id", "identity_email_codes", ["account_id"])


def downgrade() -> None:
    op.drop_index("ix_identity_email_codes_account_id", table_name="identity_email_codes")
    op.drop_index("ix_identity_email_codes_email", table_name="identity_email_codes")
    op.drop_table("identity_email_codes")
    op.drop_index("ix_identity_accounts_email", table_name="identity_accounts")
    with op.batch_alter_table("identity_accounts") as batch:
        batch.drop_column("email_verified_at")
        batch.drop_column("email")
