"""Store credentials and login limits for the pre-provisioned local admin."""

from alembic import op
import sqlalchemy as sa

revision = "0007"
down_revision = "0006"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.create_table(
        "local_admin_credentials",
        sa.Column("user_id", sa.Uuid(), sa.ForeignKey("rescue_operators.user_id"), primary_key=True),
        sa.Column("salt", sa.String(32), nullable=False),
        sa.Column("password_hash", sa.String(64), nullable=False),
        sa.Column("temporary_until", sa.DateTime(timezone=True)),
        sa.Column("failed_attempts", sa.Integer(), nullable=False),
        sa.Column("locked_until", sa.DateTime(timezone=True)),
    )


def downgrade() -> None:
    op.execute("""
        DELETE FROM operator_sessions WHERE user_id IN
        (SELECT id FROM users WHERE issuer = 'urn:rescuemesh:local-admin')
    """)
    op.drop_table("local_admin_credentials")
