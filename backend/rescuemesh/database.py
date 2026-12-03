import os

from sqlalchemy import create_engine
from sqlalchemy.engine import URL, Engine, make_url


def database_url() -> URL:
    value = os.environ.get("RESCUEMESH_DATABASE_URL")
    if not value:
        raise RuntimeError("Set RESCUEMESH_DATABASE_URL before starting the backend.")
    url = make_url(value)
    if url.drivername != "postgresql+psycopg":
        raise RuntimeError("RESCUEMESH_DATABASE_URL must use postgresql+psycopg.")
    return url


def create_database_engine(url: URL) -> Engine:
    return create_engine(
        url,
        pool_size=2,
        max_overflow=2,
        pool_pre_ping=True,
        pool_timeout=5,
        connect_args={"connect_timeout": 10, "options": "-c statement_timeout=2000"},
    )
