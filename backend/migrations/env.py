from alembic import context
from sqlalchemy import create_engine, pool, text

from rescuemesh.database import database_url
from rescuemesh import operator_models, sos_models  # Register tables for Alembic.
from rescuemesh.models import metadata


def run_migrations() -> None:
    url = database_url()
    if context.is_offline_mode():
        context.configure(
            url=url, target_metadata=metadata, literal_binds=True,
            dialect_opts={"paramstyle": "named"},
        )
        with context.begin_transaction():
            context.run_migrations()
        return

    engine = create_engine(url, poolclass=pool.NullPool, connect_args={"connect_timeout": 10})
    try:
        with engine.begin() as connection:
            # Render can overlap container starts during a redeploy.
            connection.execute(text("SELECT pg_advisory_xact_lock(1935761517, 1)"))
            context.configure(connection=connection, target_metadata=metadata)
            context.run_migrations()
    finally:
        engine.dispose()


run_migrations()
