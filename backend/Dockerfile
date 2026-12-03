FROM python:3.12-slim
WORKDIR /app

RUN apt-get update \
    && apt-get install -y --no-install-recommends ca-certificates \
    && rm -rf /var/lib/apt/lists/*

# psycopg[binary] uses its own OpenSSL. Point its system trust lookup at Debian's CA store.
ENV SSL_CERT_FILE=/etc/ssl/certs/ca-certificates.crt \
    SSL_CERT_DIR=/etc/ssl/certs

COPY pyproject.toml ./
COPY rescuemesh ./rescuemesh
RUN pip install --no-cache-dir .
COPY alembic.ini ./
COPY migrations ./migrations
COPY start.sh ./start.sh

USER 10001:1000
CMD ["/bin/sh", "/app/start.sh"]
