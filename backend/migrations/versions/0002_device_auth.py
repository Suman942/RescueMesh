"""Add device invitations and single-use challenges."""

from alembic import op
import sqlalchemy as sa

revision = "0002"
down_revision = "0001"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.create_table(
        "enrollment_invites",
        sa.Column("id", sa.Uuid(), primary_key=True),
        sa.Column("token_hash", sa.String(64), nullable=False, unique=True),
        sa.Column("realm_id", sa.Uuid(), nullable=False),
        sa.Column("expires_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("used_at", sa.DateTime(timezone=True)),
        sa.Column("device_id", sa.Uuid(), sa.ForeignKey("devices.id")),
    )
    op.create_table(
        "device_auth_challenges",
        sa.Column("id", sa.Uuid(), primary_key=True),
        sa.Column("nonce_hash", sa.String(64), nullable=False, unique=True),
        sa.Column("purpose", sa.String(8), nullable=False),
        sa.Column("realm_id", sa.Uuid(), nullable=False),
        sa.Column("requested_device_id", sa.Uuid(), nullable=False),
        sa.Column("key_thumbprint", sa.String(43), nullable=False),
        sa.Column("public_key", sa.Text(), nullable=False),
        sa.Column("expires_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("consumed_at", sa.DateTime(timezone=True)),
        sa.Column("invite_id", sa.Uuid(), sa.ForeignKey("enrollment_invites.id")),
        sa.CheckConstraint("purpose IN ('enroll', 'token')", name="ck_device_challenge_purpose"),
    )
    op.create_index("ix_device_auth_challenges_expires_at", "device_auth_challenges", ["expires_at"])


def downgrade() -> None:
    op.drop_table("device_auth_challenges")
    op.drop_table("enrollment_invites")
