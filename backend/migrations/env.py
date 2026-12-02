from alembic import context
from sqlalchemy import create_engine, pool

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

    engine = create_engine(url, poolclass=pool.NullPool, connect_args={"connect_timeout": 5})
    try:
        with engine.connect() as connection:
            context.configure(connection=connection, target_metadata=metadata)
            with context.begin_transaction():
                context.run_migrations()
    finally:
        engine.dispose()


run_migrations()
