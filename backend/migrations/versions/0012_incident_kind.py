'''Distinguish authenticated Android drills from emergency incidents.'''

from alembic import op
import sqlalchemy as sa

revision = "0012"
down_revision = "0011"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.add_column(
        "emergency_requests",
        sa.Column("kind", sa.String(9), nullable=False, server_default="emergency"),
    )
    op.create_check_constraint("ck_incident_kind", "emergency_requests", "kind IN ('emergency', 'drill')")


def downgrade() -> None:
    op.drop_constraint("ck_incident_kind", "emergency_requests", type_="check")
    op.drop_column("emergency_requests", "kind")
