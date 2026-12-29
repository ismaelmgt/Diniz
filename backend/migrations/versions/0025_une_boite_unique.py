"""Une boîte mail unique par compte (index unique), la langue de chaque compte, la semaine du résumé par mail notée

Révision : 0025
Précédente : 0024
Écrite le : 2026-11-29 01:00:00
"""

from collections.abc import Sequence

import sqlalchemy as sa
from alembic import op

revision: str = "0025"
down_revision: str | Sequence[str] | None = "0024"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None

_UNIQUE = "uq_identity_accounts_email_key"


def upgrade() -> None:
    connection = op.get_bind()
    # Deux comptes sur la même boîte (avant la règle) : le plus ancien la garde, les autres la perdent (ils gardent
    # leur mot de passe et leurs codes de secours, et peuvent ajouter une autre adresse).
    accounts = sa.table(
        "identity_accounts",
        sa.column("id"),
        sa.column("email"),
        sa.column("email_key"),
        sa.column("email_verified_at"),
        sa.column("created_at"),
    )
    rows = connection.execute(
        sa.select(accounts.c.id, accounts.c.email_key)
        .where(accounts.c.email_key != "")
        .order_by(accounts.c.created_at, accounts.c.id)
    ).all()
    seen: set[str] = set()
    for account_id, key in rows:
        if key in seen:
            connection.execute(
                accounts.update()
                .where(accounts.c.id == account_id)
                .values(email="", email_key="", email_verified_at=None)
            )
        seen.add(key)
    op.drop_index("ix_identity_accounts_email_key", table_name="identity_accounts")
    op.create_index(
        _UNIQUE,
        "identity_accounts",
        ["email_key"],
        unique=True,
        postgresql_where=sa.text("email_key <> ''"),
        sqlite_where=sa.text("email_key <> ''"),
    )
    with op.batch_alter_table("identity_accounts") as batch:
        batch.add_column(sa.Column("language", sa.String(16), nullable=False, server_default=""))
    op.create_table(
        "notification_weekly_runs",
        sa.Column("week", sa.String(8), primary_key=True),
        sa.Column("sent_at", sa.DateTime(timezone=True), nullable=False),
    )


def downgrade() -> None:
    op.drop_table("notification_weekly_runs")
    with op.batch_alter_table("identity_accounts") as batch:
        batch.drop_column("language")
    op.drop_index(_UNIQUE, table_name="identity_accounts")
    op.create_index("ix_identity_accounts_email_key", "identity_accounts", ["email_key"])
