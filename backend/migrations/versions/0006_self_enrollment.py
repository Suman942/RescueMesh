"""Bind staging self-enrollment invitations to a device and window."""

from alembic import op
import sqlalchemy as sa

revision = "0006"
down_revision = "0005"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.add_column("enrollment_invites", sa.Column("self_enroll_device_id", sa.Uuid()))
    op.add_column("enrollment_invites", sa.Column("self_enroll_until", sa.DateTime(timezone=True)))


def downgrade() -> None:
    op.drop_column("enrollment_invites", "self_enroll_until")
    op.drop_column("enrollment_invites", "self_enroll_device_id")
