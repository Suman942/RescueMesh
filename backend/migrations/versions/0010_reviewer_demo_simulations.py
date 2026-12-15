"""Store per-session reviewer simulation overlays."""

from alembic import op
import sqlalchemy as sa
from sqlalchemy.dialects.postgresql import JSONB

revision = "0010"
down_revision = "0009"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.create_table(
        "reviewer_demo_simulations",
        sa.Column(
            "session_token_hash", sa.String(64),
            sa.ForeignKey("operator_sessions.token_hash", ondelete="CASCADE"), primary_key=True,
        ),
        sa.Column("base_version", sa.BigInteger(), nullable=False),
        sa.Column("overlays", JSONB(), nullable=False),
        sa.CheckConstraint("base_version >= 1", name="ck_reviewer_demo_base_version"),
    )


def downgrade() -> None:
    op.drop_table("reviewer_demo_simulations")
