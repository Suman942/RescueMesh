"""Store credentials for the reserved local demo viewer."""

from alembic import op
import sqlalchemy as sa

revision = "0008"
down_revision = "0007"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.create_table(
        "local_demo_credentials",
        sa.Column("user_id", sa.Uuid(), sa.ForeignKey("rescue_operators.user_id"), primary_key=True),
        sa.Column("salt", sa.String(32), nullable=False),
        sa.Column("password_hash", sa.String(64), nullable=False),
    )


def downgrade() -> None:
    op.execute("""
        DELETE FROM operator_sessions WHERE user_id IN (
            SELECT id FROM users WHERE id = '17bc3dc6-4317-4e05-a2a4-76c350df1886'
            AND issuer = 'urn:rescuemesh:local-demo' AND subject = 'demo@rescuemesh.example'
        )
    """)
    op.drop_table("local_demo_credentials")
    op.execute("""
        DELETE FROM rescue_operators WHERE user_id IN (
            SELECT id FROM users WHERE id = '17bc3dc6-4317-4e05-a2a4-76c350df1886'
            AND issuer = 'urn:rescuemesh:local-demo' AND subject = 'demo@rescuemesh.example'
        )
    """)
    op.execute("""
        DELETE FROM users WHERE id = '17bc3dc6-4317-4e05-a2a4-76c350df1886'
        AND issuer = 'urn:rescuemesh:local-demo' AND subject = 'demo@rescuemesh.example'
    """)
