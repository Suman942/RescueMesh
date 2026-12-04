FROM node:24-slim AS dashboard
WORKDIR /web
COPY dashboard_web/package*.json ./
RUN npm ci
COPY dashboard_web/index.html dashboard_web/tsconfig.json dashboard_web/vite.config.ts ./
COPY dashboard_web/src ./src
RUN npm run build

FROM python:3.12-slim
WORKDIR /app

RUN apt-get update \
    && apt-get install -y --no-install-recommends ca-certificates \
    && rm -rf /var/lib/apt/lists/*

# psycopg[binary] uses its own OpenSSL. Point its system trust lookup at Debian's CA store.
ENV SSL_CERT_FILE=/etc/ssl/certs/ca-certificates.crt \
    SSL_CERT_DIR=/etc/ssl/certs

COPY backend/pyproject.toml ./
COPY backend/rescuemesh ./rescuemesh
RUN pip install --no-cache-dir .
COPY backend/alembic.ini ./
COPY backend/migrations ./migrations
COPY backend/start.sh ./start.sh
COPY --from=dashboard /web/dist ./dashboard

USER 10001:1000
CMD ["/bin/sh", "/app/start.sh"]
