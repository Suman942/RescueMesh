#!/bin/sh
set -eu

if [ "${RESCUEMESH_MIGRATE_ON_START:-false}" = "true" ]; then
    alembic upgrade head
fi

if [ -n "${RESCUEMESH_LOCAL_ADMIN_SETUP_PASSWORD:-}" ]; then
    python -m rescuemesh.provision_local_admin --bootstrap
fi

if [ "${RESCUEMESH_DEMO_ENABLED:-false}" = "true" ]; then
    python -m rescuemesh.provision_demo
fi

if [ "${RESCUEMESH_ADMIN_REGISTRATION_ENABLED:-false}" = "true" ]; then
    python -m rescuemesh.admin_invite
fi

exec uvicorn rescuemesh.main:app --host 0.0.0.0 --port "${PORT:-8000}" --workers 1 --no-access-log
