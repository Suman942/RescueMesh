FROM python:3.12-slim
WORKDIR /app

COPY pyproject.toml ./
COPY rescuemesh ./rescuemesh
RUN pip install --no-cache-dir .
COPY alembic.ini ./
COPY migrations ./migrations

USER 10001
CMD ["uvicorn", "rescuemesh.main:app", "--host", "0.0.0.0", "--port", "8000", "--no-access-log"]
