FROM python:3.12-slim
WORKDIR /app

COPY pyproject.toml ./
COPY rescuemesh ./rescuemesh
RUN pip install --no-cache-dir .
COPY alembic.ini ./
COPY migrations ./migrations
COPY start.sh ./start.sh

USER 10001:1000
CMD ["/bin/sh", "/app/start.sh"]
