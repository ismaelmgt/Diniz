"""Collab payant (droit d'accès, achats vérifiés) et licences d'œuvres avec reversement

Révision : 0009
Précédente : 0008
Écrite le : 2026-11-24 15:37:44
"""

from collections.abc import Sequence

import sqlalchemy as sa
from alembic import op

revision: str = "0009"
down_revision: str | Sequence[str] | None = "0008"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def upgrade() -> None:
    op.create_table(
        "collab_access",
        sa.Column("account_id", sa.Uuid(), nullable=False),
        sa.Column("until", sa.DateTime(timezone=True), nullable=True),
        sa.Column("plan", sa.String(length=10), nullable=False),
        sa.Column("platform", sa.String(length=10), nullable=False),
        sa.Column("guest_project_id", sa.Uuid(), nullable=True),
        sa.Column("guest_taken_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False),
        sa.ForeignKeyConstraint(
            ["account_id"],
            ["identity_accounts.id"],
        ),
        sa.PrimaryKeyConstraint("account_id"),
    )
    op.create_table(
        "licence_sellers",
        sa.Column("account_id", sa.Uuid(), nullable=False),
        sa.Column("adult", sa.Boolean(), nullable=False),
        sa.Column("declared_at", sa.DateTime(timezone=True), nullable=False),
        sa.ForeignKeyConstraint(
            ["account_id"],
            ["identity_accounts.id"],
        ),
        sa.PrimaryKeyConstraint("account_id"),
    )
    op.create_table(
        "store_transactions",
        sa.Column("id", sa.Uuid(), nullable=False),
        sa.Column("platform", sa.String(length=10), nullable=False),
        sa.Column("transaction_id", sa.String(length=128), nullable=False),
        sa.Column("original_transaction_id", sa.String(length=128), nullable=False),
        sa.Column("account_id", sa.Uuid(), nullable=False),
        sa.Column("product_id", sa.String(length=64), nullable=False),
        sa.Column("kind", sa.String(length=12), nullable=False),
        sa.Column("environment", sa.String(length=12), nullable=False),
        sa.Column("order_id", sa.String(length=64), nullable=False),
        sa.Column("purchased_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("expires_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("revoked_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("state", sa.String(length=10), nullable=False),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False),
        sa.ForeignKeyConstraint(
            ["account_id"],
            ["identity_accounts.id"],
        ),
        sa.PrimaryKeyConstraint("id"),
        sa.UniqueConstraint("platform", "transaction_id"),
    )
    with op.batch_alter_table("store_transactions", schema=None) as batch_op:
        batch_op.create_index(batch_op.f("ix_store_transactions_account_id"), ["account_id"], unique=False)
        batch_op.create_index(
            batch_op.f("ix_store_transactions_original_transaction_id"), ["original_transaction_id"], unique=False
        )

    op.create_table(
        "licences",
        sa.Column("id", sa.Uuid(), nullable=False),
        sa.Column("number", sa.String(length=20), nullable=False),
        sa.Column("content_id", sa.Uuid(), nullable=False),
        sa.Column("buyer_id", sa.Uuid(), nullable=False),
        sa.Column("kind", sa.String(length=12), nullable=False),
        sa.Column("tier", sa.String(length=8), nullable=False),
        sa.Column("product_id", sa.String(length=64), nullable=False),
        sa.Column("price_cents", sa.Integer(), nullable=False),
        sa.Column("platform", sa.String(length=10), nullable=False),
        sa.Column("store_transaction_id", sa.Uuid(), nullable=False),
        sa.Column("title", sa.Text(), nullable=False),
        sa.Column("work_kind", sa.String(length=8), nullable=False),
        sa.Column("authors", sa.Text(), nullable=False),
        sa.Column("credit_line", sa.Text(), nullable=False),
        sa.Column("file_media_id", sa.Uuid(), nullable=False),
        sa.Column("cover_media_id", sa.Uuid(), nullable=True),
        sa.Column("sha256", sa.String(length=64), nullable=False),
        sa.Column("rights_state", sa.String(length=12), nullable=False),
        sa.Column("rights_attempts", sa.Integer(), nullable=False),
        sa.Column("rights_work_id", sa.String(length=64), nullable=False),
        sa.Column("registered_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("tree_size", sa.Integer(), nullable=False),
        sa.Column("root_hash", sa.String(length=64), nullable=False),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.ForeignKeyConstraint(
            ["buyer_id"],
            ["identity_accounts.id"],
        ),
        sa.ForeignKeyConstraint(
            ["cover_media_id"],
            ["media_assets.id"],
        ),
        sa.ForeignKeyConstraint(
            ["file_media_id"],
            ["media_assets.id"],
        ),
        sa.PrimaryKeyConstraint("id"),
        sa.UniqueConstraint("number"),
    )
    with op.batch_alter_table("licences", schema=None) as batch_op:
        batch_op.create_index(batch_op.f("ix_licences_buyer_id"), ["buyer_id"], unique=False)
        batch_op.create_index(batch_op.f("ix_licences_content_id"), ["content_id"], unique=False)
        batch_op.create_index(batch_op.f("ix_licences_created_at"), ["created_at"], unique=False)
        batch_op.create_index(batch_op.f("ix_licences_store_transaction_id"), ["store_transaction_id"], unique=False)

    op.create_table(
        "licence_consents",
        sa.Column("content_id", sa.Uuid(), nullable=False),
        sa.Column("account_id", sa.Uuid(), nullable=False),
        sa.Column("consented_at", sa.DateTime(timezone=True), nullable=False),
        sa.ForeignKeyConstraint(
            ["account_id"],
            ["identity_accounts.id"],
        ),
        sa.ForeignKeyConstraint(
            ["content_id"],
            ["content_items.id"],
        ),
        sa.PrimaryKeyConstraint("content_id", "account_id"),
    )
    op.create_table(
        "licence_offers",
        sa.Column("content_id", sa.Uuid(), nullable=False),
        sa.Column("personal_tier", sa.String(length=8), nullable=False),
        sa.Column("commercial_tier", sa.String(length=8), nullable=False),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False),
        sa.ForeignKeyConstraint(
            ["content_id"],
            ["content_items.id"],
        ),
        sa.PrimaryKeyConstraint("content_id"),
    )
    op.create_table(
        "licence_revenue",
        sa.Column("id", sa.Uuid(), nullable=False),
        sa.Column("licence_id", sa.Uuid(), nullable=False),
        sa.Column("account_id", sa.Uuid(), nullable=True),
        sa.Column("role", sa.String(length=10), nullable=False),
        sa.Column("amount_cents", sa.Integer(), nullable=False),
        sa.Column("month", sa.String(length=7), nullable=False),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.ForeignKeyConstraint(
            ["account_id"],
            ["identity_accounts.id"],
        ),
        sa.ForeignKeyConstraint(
            ["licence_id"],
            ["licences.id"],
        ),
        sa.PrimaryKeyConstraint("id"),
    )
    with op.batch_alter_table("licence_revenue", schema=None) as batch_op:
        batch_op.create_index(batch_op.f("ix_licence_revenue_account_id"), ["account_id"], unique=False)
        batch_op.create_index(batch_op.f("ix_licence_revenue_licence_id"), ["licence_id"], unique=False)
        batch_op.create_index(batch_op.f("ix_licence_revenue_month"), ["month"], unique=False)



def downgrade() -> None:
    with op.batch_alter_table("licence_revenue", schema=None) as batch_op:
        batch_op.drop_index(batch_op.f("ix_licence_revenue_month"))
        batch_op.drop_index(batch_op.f("ix_licence_revenue_licence_id"))
        batch_op.drop_index(batch_op.f("ix_licence_revenue_account_id"))

    op.drop_table("licence_revenue")
    op.drop_table("licence_offers")
    op.drop_table("licence_consents")
    with op.batch_alter_table("licences", schema=None) as batch_op:
        batch_op.drop_index(batch_op.f("ix_licences_store_transaction_id"))
        batch_op.drop_index(batch_op.f("ix_licences_created_at"))
        batch_op.drop_index(batch_op.f("ix_licences_content_id"))
        batch_op.drop_index(batch_op.f("ix_licences_buyer_id"))

    op.drop_table("licences")
    with op.batch_alter_table("store_transactions", schema=None) as batch_op:
        batch_op.drop_index(batch_op.f("ix_store_transactions_original_transaction_id"))
        batch_op.drop_index(batch_op.f("ix_store_transactions_account_id"))

    op.drop_table("store_transactions")
    op.drop_table("licence_sellers")
    op.drop_table("collab_access")
