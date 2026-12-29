"""Nouvelle création : protection des œuvres (KHIS Rights), forme « Un texte », « La remixer »

Révision : 0002
Précédente : 0001
Écrite le : 2026-11-24 00:18:42.026537
"""

from collections.abc import Sequence

import sqlalchemy as sa
from alembic import op

revision: str = "0002"
down_revision: str | Sequence[str] | None = "0001"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def upgrade() -> None:
    op.create_table(
        "protection_settings",
        sa.Column("account_id", sa.Uuid(), nullable=False),
        sa.Column("enabled", sa.Boolean(), nullable=False),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False),
        sa.ForeignKeyConstraint(
            ["account_id"],
            ["identity_accounts.id"],
        ),
        sa.PrimaryKeyConstraint("account_id"),
    )
    op.create_table(
        "draft_pages",
        sa.Column("draft_id", sa.Uuid(), nullable=False),
        sa.Column("page_json", sa.Text(), nullable=False),
        sa.ForeignKeyConstraint(
            ["draft_id"],
            ["drafts.id"],
        ),
        sa.PrimaryKeyConstraint("draft_id"),
    )
    op.create_table(
        "content_pages",
        sa.Column("content_id", sa.Uuid(), nullable=False),
        sa.Column("layout", sa.String(length=12), nullable=False),
        sa.Column("paper", sa.String(length=7), nullable=False),
        sa.Column("heading", sa.Text(), nullable=False),
        sa.Column("body", sa.Text(), nullable=False),
        sa.ForeignKeyConstraint(
            ["content_id"],
            ["content_items.id"],
        ),
        sa.PrimaryKeyConstraint("content_id"),
    )
    op.create_table(
        "protected_media",
        sa.Column("id", sa.Uuid(), nullable=False),
        sa.Column("content_id", sa.Uuid(), nullable=False),
        sa.Column("account_id", sa.Uuid(), nullable=False),
        sa.Column("media_id", sa.Uuid(), nullable=False),
        sa.Column("position", sa.Integer(), nullable=False),
        sa.Column("sha256", sa.String(length=64), nullable=False),
        sa.Column("title", sa.Text(), nullable=False),
        sa.Column("kind", sa.String(length=10), nullable=False),
        sa.Column("state", sa.String(length=12), nullable=False),
        sa.Column("attempts", sa.Integer(), nullable=False),
        sa.Column("rights_work_id", sa.String(length=64), nullable=False),
        sa.Column("registered_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("tree_size", sa.Integer(), nullable=False),
        sa.Column("root_hash", sa.String(length=64), nullable=False),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.ForeignKeyConstraint(
            ["account_id"],
            ["identity_accounts.id"],
        ),
        sa.ForeignKeyConstraint(
            ["content_id"],
            ["content_items.id"],
        ),
        sa.ForeignKeyConstraint(
            ["media_id"],
            ["media_assets.id"],
        ),
        sa.PrimaryKeyConstraint("id"),
    )
    with op.batch_alter_table("protected_media", schema=None) as batch_op:
        batch_op.create_index(batch_op.f("ix_protected_media_account_id"), ["account_id"], unique=False)
        batch_op.create_index(batch_op.f("ix_protected_media_content_id"), ["content_id"], unique=False)
        batch_op.create_index(batch_op.f("ix_protected_media_sha256"), ["sha256"], unique=False)
        batch_op.create_index(batch_op.f("ix_protected_media_state"), ["state"], unique=False)

    with op.batch_alter_table("content_items", schema=None) as batch_op:
        batch_op.add_column(sa.Column("remix_open", sa.Boolean(), server_default=sa.false(), nullable=False))

    with op.batch_alter_table("drafts", schema=None) as batch_op:
        batch_op.add_column(sa.Column("remix_open", sa.Boolean(), server_default=sa.false(), nullable=False))


def downgrade() -> None:
    with op.batch_alter_table("drafts", schema=None) as batch_op:
        batch_op.drop_column("remix_open")

    with op.batch_alter_table("content_items", schema=None) as batch_op:
        batch_op.drop_column("remix_open")

    with op.batch_alter_table("protected_media", schema=None) as batch_op:
        batch_op.drop_index(batch_op.f("ix_protected_media_state"))
        batch_op.drop_index(batch_op.f("ix_protected_media_sha256"))
        batch_op.drop_index(batch_op.f("ix_protected_media_content_id"))
        batch_op.drop_index(batch_op.f("ix_protected_media_account_id"))

    op.drop_table("protected_media")
    op.drop_table("content_pages")
    op.drop_table("draft_pages")
    op.drop_table("protection_settings")
