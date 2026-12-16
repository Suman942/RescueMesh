from datetime import UTC, datetime, timedelta
from hashlib import sha256
import os
import re
from threading import BoundedSemaphore
from typing import Annotated, Literal
from uuid import UUID, uuid4

from fastapi import APIRouter, Header, Request, Response
from pydantic import BaseModel, ConfigDict, Field, SecretStr
from sqlalchemy import Connection, func, insert, update
from sqlalchemy.dialects.postgresql import insert as pg_insert

from rescuemesh.database import create_database_engine, database_url
from rescuemesh.demo import same_origin_login, throttle
from rescuemesh.device_auth import Database, DeviceAuthError
from rescuemesh.local_admin import password_fields
from rescuemesh.operator_auth import issue_session
from rescuemesh.operator_models import (
    INVITED_ADMIN_ISSUER, LOCAL_ADMIN_EMAIL, LOCAL_DEMO_ALIAS, LOCAL_DEMO_EMAIL, LOCAL_DEMO_REALM_ID,
    local_admin_credentials, local_admin_invites, operators, users,
)


router = APIRouter()
HASH_SLOTS = BoundedSemaphore(2)
EMAIL = re.compile(r"[a-z0-9.!#$%&'*+/=?^_{|}~\x60-]+@[a-z0-9-]+(?:\.[a-z0-9-]+)+")
RESERVED_EMAILS = {LOCAL_ADMIN_EMAIL, LOCAL_DEMO_EMAIL, LOCAL_DEMO_ALIAS}


class AdminRegistration(BaseModel):
    model_config = ConfigDict(extra="forbid")

    email: Annotated[str, Field(min_length=1, max_length=254)]
    password: Annotated[SecretStr, Field(min_length=15, max_length=256)]
    inviteCode: Annotated[SecretStr, Field(min_length=1, max_length=256)]


def invalid_invite() -> DeviceAuthError:
    return DeviceAuthError(403, "invalid_admin_invite", "This administrator invitation cannot be used.")


def registration_throttled() -> DeviceAuthError:
    return DeviceAuthError(429, "admin_registration_throttled", "Too many attempts. Try again shortly.")


@router.post("/auth/local/register", status_code=204, operation_id="registerLocalAdmin")
def register_local_admin(
    body: AdminRegistration, request: Request, db: Database,
    login_header: Annotated[Literal["1"], Header(alias="X-RescueMesh-Login")],
) -> Response:
    if not getattr(request.app.state, "local_admin_registration_enabled", False):
        raise DeviceAuthError(404, "local_admin_registration_disabled", "Administrator registration is unavailable.")
    if not same_origin_login(request):
        raise invalid_invite()
    peer = request.client.host if request.client else "unknown"
    try:
        throttle(f"admin:{peer}", registration=True)
    except DeviceAuthError:
        raise registration_throttled() from None
    email = body.email.strip().lower()
    password = body.password.get_secret_value()
    try:
        password.encode("utf-8")
        code_digest = sha256(body.inviteCode.get_secret_value().encode("utf-8")).hexdigest()
    except UnicodeError:
        raise DeviceAuthError(422, "invalid_request", "Request did not match the expected schema.") from None
    if email in RESERVED_EMAILS:
        raise invalid_invite()
    if not EMAIL.fullmatch(email) or not password.strip():
        raise DeviceAuthError(422, "invalid_request", "Request did not match the expected schema.")
    if not HASH_SLOTS.acquire(blocking=False):
        raise registration_throttled()
    try:
        with db.begin() as conn:
            realm_id = conn.scalar(update(local_admin_invites).where(
                local_admin_invites.c.code_digest == code_digest,
                local_admin_invites.c.email == email,
                local_admin_invites.c.consumed_at.is_(None),
                local_admin_invites.c.expires_at > func.clock_timestamp(),
                local_admin_invites.c.realm_id != LOCAL_DEMO_REALM_ID,
            ).values(consumed_at=func.clock_timestamp()).returning(local_admin_invites.c.realm_id))
            if realm_id is None:
                raise invalid_invite()
            user_id = conn.scalar(pg_insert(users).values(
                id=uuid4(), issuer=INVITED_ADMIN_ISSUER, subject=email,
            ).on_conflict_do_nothing(
                constraint="uq_users_oidc_identity",
            ).returning(users.c.id))
            if user_id is None:
                raise invalid_invite()
            conn.execute(insert(operators).values(user_id=user_id, realm_id=realm_id, role="admin"))
            conn.execute(insert(local_admin_credentials).values(
                user_id=user_id, failed_attempts=0, **password_fields(password),
            ))
            response = Response(status_code=204, headers={"Cache-Control": "no-store"})
            issue_session(conn, request, response, user_id, datetime.now(UTC))
        return response
    finally:
        HASH_SLOTS.release()


def provision_admin_invite(
    conn: Connection, code_digest: str, email: str, realm_id: UUID, expires_at: datetime,
) -> None:
    conn.execute(pg_insert(local_admin_invites).values(
        code_digest=code_digest, email=email, realm_id=realm_id, expires_at=expires_at,
    ).on_conflict_do_nothing(index_elements=[local_admin_invites.c.code_digest]))


def main() -> None:
    code_digest = os.environ.get("RESCUEMESH_ADMIN_INVITE_DIGEST", "")
    email = os.environ.get("RESCUEMESH_ADMIN_INVITED_EMAIL", "").strip().lower()
    if not code_digest and not email:
        return
    try:
        ttl_hours = int(os.environ.get("RESCUEMESH_ADMIN_INVITE_TTL_HOURS", "24"))
        realm_id = UUID(os.environ.get("RESCUEMESH_SELF_ENROLL_REALM_ID", ""))
        if (
            not re.fullmatch(r"[0-9a-f]{64}", code_digest) or len(email) > 254
            or not EMAIL.fullmatch(email) or email in RESERVED_EMAILS
            or not 1 <= ttl_hours <= 168 or realm_id == LOCAL_DEMO_REALM_ID
        ):
            raise ValueError
    except ValueError:
        raise SystemExit("Invalid administrator invite provisioning configuration.") from None
    try:
        engine = create_database_engine(database_url())
        try:
            with engine.begin() as conn:
                provision_admin_invite(conn, code_digest, email, realm_id, datetime.now(UTC) + timedelta(hours=ttl_hours))
        finally:
            engine.dispose()
    except Exception:
        raise SystemExit("Administrator invite provisioning failed. Check database configuration and migration.") from None


if __name__ == "__main__":
    main()
