import os
from hmac import compare_digest

from sqlalchemy import and_, insert, or_, select, text
from sqlalchemy.engine import Engine

from rescuemesh.database import create_database_engine, database_url
from rescuemesh.local_admin import password_fields, password_hash
from rescuemesh.operator_models import (
    LOCAL_DEMO_EMAIL, LOCAL_DEMO_ISSUER, LOCAL_DEMO_REALM_ID, LOCAL_DEMO_USER_ID,
    demo_credential_query, local_demo_credentials, operators, users,
)


def demo_enabled_from_environment() -> bool:
    return os.environ.get("RESCUEMESH_DEMO_ENABLED") == "true"


def required_demo_password() -> str:
    password = os.environ.get("RESCUEMESH_DEMO_PASSWORD", "")
    if not 24 <= len(password.strip()) or len(password) > 256:
        raise ValueError("RESCUEMESH_DEMO_PASSWORD requires 24 to 256 characters.")
    return password


def provision_demo(engine: Engine, password: str) -> None:
    with engine.begin() as conn:
        conn.execute(text("SELECT pg_advisory_xact_lock(:key)"), {"key": 1715200106940091909})
        existing = conn.execute(
            select(users.c.id).where(or_(
                users.c.id == LOCAL_DEMO_USER_ID,
                and_(users.c.issuer == LOCAL_DEMO_ISSUER, users.c.subject == LOCAL_DEMO_EMAIL),
            )),
        ).all()
        if existing:
            credential = conn.execute(demo_credential_query()).mappings().one_or_none()
            if len(existing) != 1 or credential is None:
                raise ValueError("The reserved demo identity conflicts with existing data.")
            if not compare_digest(password_hash(password, credential["salt"]), credential["password_hash"]):
                raise ValueError("The configured demo password does not match the provisioned credential.")
            return
        conn.execute(insert(users).values(
            id=LOCAL_DEMO_USER_ID, issuer=LOCAL_DEMO_ISSUER, subject=LOCAL_DEMO_EMAIL,
        ))
        conn.execute(insert(operators).values(
            user_id=LOCAL_DEMO_USER_ID, realm_id=LOCAL_DEMO_REALM_ID, role="viewer",
        ))
        conn.execute(insert(local_demo_credentials).values(
            user_id=LOCAL_DEMO_USER_ID, **password_fields(password),
        ))


def main() -> None:
    if not demo_enabled_from_environment():
        raise SystemExit("Set RESCUEMESH_DEMO_ENABLED=true to provision the demo identity.")
    try:
        password = required_demo_password()
        engine = create_database_engine(database_url())
        try:
            provision_demo(engine, password)
        finally:
            engine.dispose()
    except ValueError as error:
        raise SystemExit(str(error)) from None
    except Exception:
        raise SystemExit("Demo provisioning failed. Check the database configuration and migration revision.") from None
    print("RescueMesh demo identity is provisioned.")


if __name__ == "__main__":
    main()
