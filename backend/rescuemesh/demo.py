from collections import OrderedDict
from datetime import UTC, datetime
from hmac import compare_digest
from os import environ
import re
from threading import BoundedSemaphore, Lock
from time import monotonic
from typing import Annotated, Literal
from uuid import uuid4

from fastapi import APIRouter, Depends, Header, Request, Response
from pydantic import BaseModel, ConfigDict, Field, SecretStr, field_validator
from sqlalchemy import insert
from sqlalchemy.dialects.postgresql import insert as postgres_insert

from rescuemesh.device_auth import Database, DeviceAuthError
from rescuemesh.local_admin import password_fields, password_hash
from rescuemesh.operator_auth import (
    AuthenticatedOperator, OperatorSession, demo_enabled, demo_registration_enabled,
    issue_session, operator_forbidden,
)
from rescuemesh.operator_models import (
    LOCAL_ADMIN_EMAIL, LOCAL_DEMO_ALIAS, LOCAL_DEMO_EMAIL, LOCAL_DEMO_REALM_ID,
    LOCAL_DEMO_REVIEWER_ISSUER, demo_credential_query, local_demo_credentials,
    operators, reviewer_credential_query, users,
)


router = APIRouter()
_HASH_SLOTS = BoundedSemaphore(2)
_ATTEMPTS_LOCK = Lock()
_ATTEMPTS: OrderedDict[str, tuple[float, int]] = OrderedDict()
_REGISTRATION_ATTEMPTS: OrderedDict[str, tuple[float, int]] = OrderedDict()
_ATTEMPTS_PER_MINUTE = 8
_MAX_CLIENTS = 4096
_SHARED_IDENTIFIERS = {LOCAL_DEMO_EMAIL, LOCAL_DEMO_ALIAS}
_RESERVED_IDENTIFIERS = {LOCAL_ADMIN_EMAIL, *_SHARED_IDENTIFIERS}
_EMAIL = re.compile(r"[a-z0-9!#$%&'*+/=?^_`{|}~.-]+@[a-z0-9-]+(?:\.[a-z0-9-]+)+")


class DemoLogin(BaseModel):
    model_config = ConfigDict(extra="forbid")

    email: Annotated[str, Field(min_length=1, max_length=254)]
    password: Annotated[SecretStr, Field(min_length=1, max_length=256)]

    @field_validator("password")
    @classmethod
    def password_is_utf8(cls, password: SecretStr) -> SecretStr:
        password.get_secret_value().encode("utf-8")
        return password


class DemoRegistration(DemoLogin):
    password: Annotated[SecretStr, Field(min_length=12, max_length=128)]


def throttle(peer: str, *, registration: bool = False) -> None:
    now = monotonic()
    attempts = _REGISTRATION_ATTEMPTS if registration else _ATTEMPTS
    with _ATTEMPTS_LOCK:
        start, count = attempts.get(peer, (now, 0))
        if now - start >= 60:
            start, count = now, 0
        if count >= _ATTEMPTS_PER_MINUTE:
            raise too_many_attempts(registration=registration)
        attempts[peer] = (start, count + 1)
        attempts.move_to_end(peer)
        if len(attempts) > _MAX_CLIENTS:
            attempts.popitem(last=False)


def too_many_attempts(*, registration: bool = False) -> DeviceAuthError:
    code = "demo_registration_throttled" if registration else "demo_login_throttled"
    return DeviceAuthError(429, code, "Too many attempts. Try again shortly.")


def same_origin_login(request: Request) -> bool:
    if request.headers.get("sec-fetch-site") not in (None, "same-origin", "none"):
        return False
    origins = request.headers.getlist("origin")
    if not origins:
        return True

    hosts = request.headers.getlist("host")
    if len(origins) != 1 or len(hosts) != 1:
        return False

    # Render terminates public HTTPS at the edge.
    scheme = "https" if environ.get("RENDER") == "true" else request.scope["scheme"]
    default_port = ":443" if scheme == "https" else ":80"
    authority = hosts[0].lower().removesuffix(default_port)
    return bool(authority) and origins[0].lower() == f"{scheme}://{authority}"


@router.post("/auth/local/demo/login", status_code=204, operation_id="signInLocalDemo")
def sign_in_local_demo(
    body: DemoLogin, request: Request, db: Database,
    login_header: Annotated[Literal["1"], Header(alias="X-RescueMesh-Login")],
) -> Response:
    failure = DeviceAuthError(401, "invalid_demo_login", "The demo username or password is incorrect.")
    shared_enabled = demo_enabled(request)
    registration_enabled = demo_registration_enabled(request)
    if not (shared_enabled or registration_enabled) or not same_origin_login(request):
        raise failure
    throttle(request.client.host if request.client else "unknown")
    email = body.email.strip().lower()
    if shared_enabled and email in _SHARED_IDENTIFIERS:
        query = demo_credential_query()
    elif registration_enabled and _EMAIL.fullmatch(email):
        query = reviewer_credential_query(email)
    else:
        raise failure
    if not _HASH_SLOTS.acquire(blocking=False):
        raise too_many_attempts()
    try:
        with db.begin() as conn:
            row = conn.execute(query).mappings().one_or_none()
            if row is None or not compare_digest(
                password_hash(body.password.get_secret_value(), row["salt"]), row["password_hash"],
            ):
                raise failure
            response = Response(status_code=204, headers={"Cache-Control": "no-store"})
            issue_session(conn, request, response, row["user_id"], datetime.now(UTC))
            return response
    finally:
        _HASH_SLOTS.release()


@router.post("/auth/local/demo/register", status_code=204, operation_id="registerLocalDemo")
def register_local_demo(
    body: DemoRegistration, request: Request, db: Database,
    login_header: Annotated[Literal["1"], Header(alias="X-RescueMesh-Login")],
) -> Response:
    if not demo_registration_enabled(request):
        raise DeviceAuthError(404, "demo_registration_disabled", "Reviewer registration is unavailable.")
    if not same_origin_login(request):
        raise operator_forbidden()
    throttle(request.client.host if request.client else "unknown", registration=True)
    email = body.email.strip().lower()
    user_id = uuid4()
    conflict = DeviceAuthError(409, "demo_account_exists", "This email is unavailable for registration.")
    if email in _RESERVED_IDENTIFIERS:
        raise conflict
    if not _EMAIL.fullmatch(email):
        raise DeviceAuthError(422, "invalid_request", "Enter a valid email address.")
    if not _HASH_SLOTS.acquire(blocking=False):
        raise too_many_attempts(registration=True)
    try:
        response = Response(status_code=204, headers={"Cache-Control": "no-store"})
        with db.begin() as conn:
            created_id = conn.execute(
                postgres_insert(users).values(id=user_id, issuer=LOCAL_DEMO_REVIEWER_ISSUER, subject=email)
                .on_conflict_do_nothing(constraint="uq_users_oidc_identity")
                .returning(users.c.id),
            ).scalar_one_or_none()
            if created_id is None:
                raise conflict
            conn.execute(insert(operators).values(
                user_id=user_id, realm_id=LOCAL_DEMO_REALM_ID, role="viewer",
            ))
            conn.execute(insert(local_demo_credentials).values(
                user_id=user_id, **password_fields(body.password.get_secret_value()),
            ))
            issue_session(conn, request, response, user_id, datetime.now(UTC))
        return response
    finally:
        _HASH_SLOTS.release()


def demo_session(session: AuthenticatedOperator) -> OperatorSession:
    if not session.is_demo:
        raise operator_forbidden()
    return session


DemoSession = Annotated[OperatorSession, Depends(demo_session)]


class DemoIncident(BaseModel):
    id: str
    category: str
    priority: str
    status: str
    note: str
    receivedAt: datetime
    originDeviceId: str


class DemoDevice(BaseModel):
    id: str
    label: str
    status: str


class DemoIncidents(BaseModel):
    items: tuple[DemoIncident, ...]


class DemoDevices(BaseModel):
    items: tuple[DemoDevice, ...]


_DEVICES = (
    DemoDevice(id="demo-device-1", label="Exercise field handset", status="online"),
    DemoDevice(id="demo-device-2", label="Exercise relay handset", status="offline"),
)
_INCIDENTS = (
    DemoIncident(
        id="demo-sos-1", category="medical", priority="urgent", status="received",
        note="Exercise participant reports a simulated ankle injury at the trail marker.",
        receivedAt=datetime(2025, 1, 15, 10, 5, tzinfo=UTC), originDeviceId=_DEVICES[0].id,
    ),
    DemoIncident(
        id="demo-sos-2", category="other", priority="normal", status="acknowledged",
        note="Exercise team requested a check-in after a simulated communications outage.",
        receivedAt=datetime(2025, 1, 15, 9, 50, tzinfo=UTC), originDeviceId=_DEVICES[1].id,
    ),
)


@router.get("/v1/demo/incidents", operation_id="listDemoIncidents")
def demo_incidents(response: Response, session: DemoSession) -> DemoIncidents:
    response.headers["Cache-Control"] = "no-store"
    return DemoIncidents(items=_INCIDENTS)


@router.get("/v1/demo/devices", operation_id="listDemoDevices")
def demo_devices(response: Response, session: DemoSession) -> DemoDevices:
    response.headers["Cache-Control"] = "no-store"
    return DemoDevices(items=_DEVICES)
