"""Link operator status history to the actor account."""

from alembic import op
import sqlalchemy as sa

revision = "0005"
down_revision = "0004"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.add_column("emergency_status_history", sa.Column("actor_user_id", sa.Uuid()))
    op.create_foreign_key(
        "fk_status_history_actor_user", "emergency_status_history", "users",
        ["actor_user_id"], ["id"],
    )


def downgrade() -> None:
    op.drop_constraint("fk_status_history_actor_user", "emergency_status_history", type_="foreignkey")
    op.drop_column("emergency_status_history", "actor_user_id")
