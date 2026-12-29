"""Une boîte, un compte : la clé de l'adresse, sans « +étiquette » ni les points de Gmail

Révision : 0022
Précédente : 0021
Écrite le : 2026-11-28 22:00:00
"""

from collections.abc import Sequence

import sqlalchemy as sa
from alembic import op

revision: str = "0022"
down_revision: str | Sequence[str] | None = "0021"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def _key(email: str) -> str:
    local, _, domain = email.partition("@")
    local = local.split("+", 1)[0]
    if domain in ("gmail.com", "googlemail.com"):
        local, domain = local.replace(".", ""), "gmail.com"
    return f"{local}@{domain}"


def upgrade() -> None:
    with op.batch_alter_table("identity_accounts") as batch:
        batch.add_column(sa.Column("email_key", sa.String(254), nullable=False, server_default=""))
    op.create_index("ix_identity_accounts_email_key", "identity_accounts", ["email_key"])
    connection = op.get_bind()
    accounts = sa.table("identity_accounts", sa.column("id"), sa.column("email"), sa.column("email_key"))
    for account_id, email in connection.execute(
        sa.select(accounts.c.id, accounts.c.email).where(accounts.c.email != "")
    ):
        connection.execute(accounts.update().where(accounts.c.id == account_id).values(email_key=_key(email)))


def downgrade() -> None:
    op.drop_index("ix_identity_accounts_email_key", table_name="identity_accounts")
    with op.batch_alter_table("identity_accounts") as batch:
        batch.drop_column("email_key")
