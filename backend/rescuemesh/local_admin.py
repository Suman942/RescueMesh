from datetime import UTC, datetime, timedelta
from hashlib import scrypt
from hmac import compare_digest
from secrets import token_hex
from typing import Annotated, Literal

from fastapi import APIRouter, Header, Request, Response
from pydantic import BaseModel, Field, SecretStr
from sqlalchemy import and_, or_, select, update

from rescuemesh.device_auth import Database, DeviceAuthError
from rescuemesh.operator_auth import issue_session
from rescuemesh.operator_models import (
    INVITED_ADMIN_ISSUER, LOCAL_ADMIN_EMAIL, LOCAL_ADMIN_ISSUER, local_admin_credentials, operators, users,
)


router = APIRouter()


def password_hash(password: str, salt: str) -> str:
    return scrypt(
        password.encode("utf-8"), salt=bytes.fromhex(salt), n=2**15, r=8, p=3,
        dklen=32, maxmem=64 * 1024 * 1024,
    ).hex()


def password_fields(password: str) -> dict[str, str]:
    salt = token_hex(16)
    return {"salt": salt, "password_hash": password_hash(password, salt)}


class LocalAdminLogin(BaseModel):
    email: Annotated[str, Field(max_length=254)]
    password: Annotated[SecretStr, Field(min_length=1, max_length=256)]
    newPassword: Annotated[SecretStr, Field(min_length=15, max_length=256)] | None = None


@router.post("/auth/local/login", status_code=204, operation_id="signInLocalAdmin")
def sign_in_local_admin(
    body: LocalAdminLogin, request: Request, db: Database,
    login_header: Annotated[Literal["1"], Header(alias="X-RescueMesh-Login")],
) -> Response:
    response = Response(status_code=204, headers={"Cache-Control": "no-store"})
    failure = DeviceAuthError(401, "invalid_local_login", "The username or password is incorrect.")
    email = body.email.strip().lower()

    with db.begin() as conn:
        row = conn.execute(
            select(local_admin_credentials)
            .select_from(local_admin_credentials.join(operators).join(users))
            .where(
                or_(users.c.issuer == INVITED_ADMIN_ISSUER, and_(
                    users.c.issuer == LOCAL_ADMIN_ISSUER, users.c.subject == LOCAL_ADMIN_EMAIL,
                )),
                users.c.subject == email, users.c.disabled_at.is_(None), operators.c.role == "admin",
            )
            .with_for_update(of=local_admin_credentials)
        ).mappings().one_or_none()
        if row is None:
            raise failure
        now = datetime.now(UTC)
        if row["locked_until"] is not None and row["locked_until"] > now:
            raise DeviceAuthError(429, "local_login_locked", "Too many attempts. Try again in a few minutes.")
        update_credential = update(local_admin_credentials).where(
            local_admin_credentials.c.user_id == row["user_id"],
        )
        supplied = body.password.get_secret_value()
        if not compare_digest(password_hash(supplied, row["salt"]), row["password_hash"]):
            attempts = (0 if row["locked_until"] is not None else row["failed_attempts"]) + 1
            locked_until = now + timedelta(minutes=5) if attempts >= 5 else None
            conn.execute(update_credential.values(failed_attempts=attempts, locked_until=locked_until))
        else:
            values = {"failed_attempts": 0, "locked_until": None}
            if row["temporary_until"] is not None:
                if row["temporary_until"] <= now:
                    raise DeviceAuthError(403, "temporary_password_expired", "Ask for a fresh temporary password.")
                if body.newPassword is None:
                    raise DeviceAuthError(428, "password_change_required", "Choose a new password to continue.")
                replacement = body.newPassword.get_secret_value()
                if compare_digest(replacement.encode("utf-8"), supplied.encode("utf-8")) or not replacement.strip():
                    raise DeviceAuthError(422, "invalid_new_password", "Choose a different password.")
                values.update(password_fields(replacement), temporary_until=None)
            elif body.newPassword is not None:
                raise DeviceAuthError(422, "unexpected_password_change", "Sign in with your current password.")
            conn.execute(update_credential.values(**values))
            issue_session(conn, request, response, row["user_id"], now)
            return response
    raise failure
