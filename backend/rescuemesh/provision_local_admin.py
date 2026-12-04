import argparse
from datetime import UTC, datetime, timedelta
import os
from secrets import token_urlsafe
from uuid import UUID, uuid4

from sqlalchemy import insert, select, update
from sqlalchemy.dialects.postgresql import insert as postgres_insert
from sqlalchemy.exc import IntegrityError

from rescuemesh.database import create_database_engine, database_url
from rescuemesh.local_admin import password_fields
from rescuemesh.operator_models import (
    LOCAL_ADMIN_EMAIL, LOCAL_ADMIN_ISSUER, local_admin_credentials, operator_sessions, operators, users,
)


def temporary_credentials(password: str, now: datetime) -> dict:
    return {
        **password_fields(password), "temporary_until": now + timedelta(hours=24),
        "failed_attempts": 0, "locked_until": None,
    }


def bootstrap_from_environment() -> None:
    password = os.environ.get("RESCUEMESH_LOCAL_ADMIN_SETUP_PASSWORD")
    if password is None:
        return
    if len(password) < 24 or len(password) > 256 or not password.strip():
        raise SystemExit("Set RESCUEMESH_LOCAL_ADMIN_SETUP_PASSWORD to a generated password of 24–256 characters.")
    try:
        realm_id = UUID(os.environ.get("RESCUEMESH_SELF_ENROLL_REALM_ID", ""))
    except ValueError:
        raise SystemExit("Set RESCUEMESH_SELF_ENROLL_REALM_ID to the phones' Realm UUID.") from None

    engine = create_database_engine(database_url())
    try:
        with engine.begin() as conn:
            user_id = conn.execute(
                postgres_insert(users).values(id=uuid4(), issuer=LOCAL_ADMIN_ISSUER, subject=LOCAL_ADMIN_EMAIL)
                .on_conflict_do_nothing(index_elements=[users.c.issuer, users.c.subject])
                .returning(users.c.id)
            ).scalar_one_or_none()
            if user_id is None:
                return
            conn.execute(insert(operators).values(user_id=user_id, realm_id=realm_id, role="admin"))
            conn.execute(insert(local_admin_credentials).values(
                user_id=user_id, **temporary_credentials(password, datetime.now(UTC)),
            ))
        print("Created the local RescueMesh administrator. The setup password expires in 24 hours.", flush=True)
    finally:
        engine.dispose()


def main() -> None:
    parser = argparse.ArgumentParser(description="Provision the local RescueMesh administrator.")
    parser.add_argument("realm_id", nargs="?", type=UUID, help="Realm UUID shared by the enrolled devices")
    modes = parser.add_mutually_exclusive_group()
    modes.add_argument("--reset", action="store_true", help="Revoke sessions and issue a fresh temporary password")
    modes.add_argument("--bootstrap", action="store_true", help="Create the admin once using Render environment settings")
    args = parser.parse_args()
    if args.bootstrap:
        if args.realm_id is not None:
            parser.error("--bootstrap uses the Realm UUID from the environment.")
        bootstrap_from_environment()
        return
    if args.realm_id is None:
        parser.error("Supply the Realm UUID or use --bootstrap.")
    password = token_urlsafe(24)
    now = datetime.now(UTC)
    fields = temporary_credentials(password, now)
    engine = create_database_engine(database_url())
    try:
        with engine.begin() as conn:
            if args.reset:
                user_id = conn.execute(
                    select(local_admin_credentials.c.user_id)
                    .select_from(local_admin_credentials.join(operators).join(users))
                    .where(users.c.issuer == LOCAL_ADMIN_ISSUER, users.c.subject == LOCAL_ADMIN_EMAIL,
                           users.c.disabled_at.is_(None), operators.c.realm_id == args.realm_id,
                           operators.c.role == "admin")
                    .with_for_update(of=local_admin_credentials)
                ).scalar_one_or_none()
                if user_id is None:
                    parser.exit(1, "No active local administrator exists in that Realm.\n")
                conn.execute(update(local_admin_credentials).where(
                    local_admin_credentials.c.user_id == user_id,
                ).values(**fields))
                conn.execute(update(operator_sessions).where(
                    operator_sessions.c.user_id == user_id, operator_sessions.c.revoked_at.is_(None),
                ).values(revoked_at=now))
            else:
                user_id = uuid4()
                conn.execute(insert(users).values(id=user_id, issuer=LOCAL_ADMIN_ISSUER, subject=LOCAL_ADMIN_EMAIL))
                conn.execute(insert(operators).values(user_id=user_id, realm_id=args.realm_id, role="admin"))
                conn.execute(insert(local_admin_credentials).values(user_id=user_id, **fields))
    except IntegrityError:
        parser.exit(1, "The local administrator already exists. Use --reset to issue a fresh password.\n")
    finally:
        engine.dispose()
    print(f"Username: {LOCAL_ADMIN_EMAIL}")
    print(f"Temporary password (expires in 24 hours): {password}")


if __name__ == "__main__":
    main()
