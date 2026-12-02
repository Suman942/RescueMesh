# RescueMesh backend

The development stack runs FastAPI and PostgreSQL 17. From this directory, run:

```powershell
docker compose up --build
```

Compose waits for PostgreSQL, applies the Alembic migration, then starts the API on `127.0.0.1:8000`. The default database credentials are for this local Compose stack. If you override `RESCUEMESH_DEV_DB_PASSWORD`, use a URL-safe value.

- `GET /health/live` returns 200 when the API responds.
- `GET /health/ready` returns 200 when the API can query PostgreSQL and 503 when it cannot.

For development with an existing PostgreSQL instance, set `RESCUEMESH_DATABASE_URL` to a SQLAlchemy URL using the `postgresql+psycopg` driver. In an active Python 3.12+ virtual environment, run:

```powershell
python -m pip install -e '.[test]'
python -m alembic upgrade head
python -m uvicorn rescuemesh.main:app
```

Run `python -m pytest` from this directory to verify that a database outage affects readiness while liveness remains available.
