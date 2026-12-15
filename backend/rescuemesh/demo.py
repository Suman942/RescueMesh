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
from sqlalchemy import Connection, insert, select
from sqlalchemy.dialects.postgresql import insert as postgres_insert

from rescuemesh.device_auth import Database, DeviceAuthError
from rescuemesh.device_credentials import digest
from rescuemesh.local_admin import password_fields, password_hash
from rescuemesh.operator_auth import (
    AuthenticatedOperator, OperatorSession, SESSION_COOKIE, demo_enabled, demo_registration_enabled,
    issue_session, operator_forbidden,
)
from rescuemesh.operator_models import (
    LOCAL_ADMIN_EMAIL, LOCAL_DEMO_ALIAS, LOCAL_DEMO_EMAIL, LOCAL_DEMO_REALM_ID,
    LOCAL_DEMO_REVIEWER_ISSUER, demo_credential_query, local_demo_credentials,
    operator_sessions, operators, reviewer_credential_query, reviewer_demo_simulations, users,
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


def reviewer_session(session: DemoSession) -> OperatorSession:
    if session.demo_verified:
        raise operator_forbidden()
    return session


ReviewerSession = Annotated[OperatorSession, Depends(reviewer_session)]
DemoStatus = Literal["received", "acknowledged", "resolved"]
NEXT_DEMO_STATUS = {"received": "acknowledged", "acknowledged": "resolved"}
# Each reset reserves a fresh version window for the two possible transitions.
DEMO_VERSION_WINDOW = len(NEXT_DEMO_STATUS) + 1


class DemoStatusEvent(BaseModel):
    status: DemoStatus
    changedAt: datetime
    version: int


class DemoIncident(BaseModel):
    id: str
    category: str
    priority: str
    status: DemoStatus
    note: str
    receivedAt: datetime
    originDeviceId: str
    version: int = 1
    acknowledgedAt: datetime | None = None
    resolvedAt: datetime | None = None
    history: tuple[DemoStatusEvent, ...] = ()


class DemoStatusWrite(BaseModel):
    model_config = ConfigDict(extra="forbid")

    status: Literal["acknowledged", "resolved"]
    expectedVersion: Annotated[int, Field(strict=True, ge=1, le=9_007_199_254_740_991)]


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


def read_simulation(
    conn: Connection, token_hash: str, session: OperatorSession, *, read_only: bool = False,
) -> tuple[int, dict]:
    current_session = conn.execute(select(
        operator_sessions.c.user_id, operator_sessions.c.revoked_at, operator_sessions.c.expires_at,
    ).where(
        operator_sessions.c.token_hash == token_hash,
    ).with_for_update(read=read_only)).mappings().one_or_none()
    if (
        current_session is None or current_session["user_id"] != session.user_id
        or current_session["revoked_at"] is not None or current_session["expires_at"] <= datetime.now(UTC)
    ):
        raise DeviceAuthError(401, "invalid_operator_session", "A valid operator session is required.")
    row = conn.execute(select(
        reviewer_demo_simulations.c.base_version, reviewer_demo_simulations.c.overlays,
    ).where(
        reviewer_demo_simulations.c.session_token_hash == token_hash,
    )).mappings().one_or_none()
    return (1, {}) if row is None else (row["base_version"], row["overlays"])


def write_simulation(conn: Connection, token_hash: str, base_version: int, overlays: dict) -> None:
    statement = postgres_insert(reviewer_demo_simulations).values(
        session_token_hash=token_hash, base_version=base_version, overlays=overlays,
    )
    conn.execute(statement.on_conflict_do_update(
        index_elements=[reviewer_demo_simulations.c.session_token_hash],
        set_={"base_version": statement.excluded.base_version, "overlays": statement.excluded.overlays},
    ))


def project_incident(fixture: DemoIncident, base_version: int, overlays: dict) -> DemoIncident:
    baseline = DemoStatusEvent(status=fixture.status, changedAt=fixture.receivedAt, version=base_version)
    events = tuple(DemoStatusEvent.model_validate(event) for event in overlays.get(fixture.id, ()))
    latest = events[-1] if events else baseline
    timestamps = {event.status: event.changedAt for event in events}
    return fixture.model_copy(update={
        "status": latest.status, "version": latest.version, "history": (baseline, *events),
        "acknowledgedAt": timestamps.get("acknowledged"), "resolvedAt": timestamps.get("resolved"),
    })


def project_incidents(base_version: int, overlays: dict) -> DemoIncidents:
    return DemoIncidents(items=tuple(project_incident(item, base_version, overlays) for item in _INCIDENTS))


@router.get("/v1/demo/incidents", operation_id="listDemoIncidents")
def demo_incidents(request: Request, response: Response, session: DemoSession, db: Database) -> DemoIncidents:
    response.headers["Cache-Control"] = "no-store"
    if session.demo_verified:
        return project_incidents(1, {})
    token_hash = digest(request.cookies[SESSION_COOKIE])
    with db.begin() as conn:
        base_version, overlays = read_simulation(conn, token_hash, session, read_only=True)
    return project_incidents(base_version, overlays)


CsrfHeader = Annotated[str | None, Header(alias="X-CSRF-Token")]


@router.patch("/v1/demo/incidents/{incidentId}/status", operation_id="updateDemoIncidentStatus")
def update_demo_incident_status(
    incidentId: str, body: DemoStatusWrite, request: Request, response: Response,
    session: ReviewerSession, db: Database, csrf: CsrfHeader = None,
) -> DemoIncident:
    session.require_csrf(csrf)
    response.headers["Cache-Control"] = "no-store"
    fixture = next((item for item in _INCIDENTS if item.id == incidentId), None)
    if fixture is None:
        raise DeviceAuthError(404, "demo_incident_not_found", "Simulated SOS request not found.")
    token_hash = digest(request.cookies[SESSION_COOKIE])
    with db.begin() as conn:
        base_version, overlays = read_simulation(conn, token_hash, session)
        current = project_incident(fixture, base_version, overlays)
        if current.version != body.expectedVersion:
            raise DeviceAuthError(409, "stale_demo_incident_version", "Refresh the simulated SOS before updating it.")
        if NEXT_DEMO_STATUS.get(current.status) != body.status:
            raise DeviceAuthError(422, "invalid_demo_status_transition", "This simulated status change is not allowed.")
        event = DemoStatusEvent(status=body.status, changedAt=datetime.now(UTC), version=current.version + 1)
        overlays.setdefault(incidentId, []).append(event.model_dump(mode="json"))
        write_simulation(conn, token_hash, base_version, overlays)
    return project_incident(fixture, base_version, overlays)


@router.post("/v1/demo/reset", operation_id="resetDemoSimulation")
def reset_demo_simulation(
    request: Request, response: Response, session: ReviewerSession, db: Database, csrf: CsrfHeader = None,
) -> DemoIncidents:
    session.require_csrf(csrf)
    response.headers["Cache-Control"] = "no-store"
    token_hash = digest(request.cookies[SESSION_COOKIE])
    with db.begin() as conn:
        base_version, _ = read_simulation(conn, token_hash, session)
        base_version += DEMO_VERSION_WINDOW
        write_simulation(conn, token_hash, base_version, {})
    return project_incidents(base_version, {})


@router.get("/v1/demo/devices", operation_id="listDemoDevices")
def demo_devices(response: Response, session: DemoSession) -> DemoDevices:
    response.headers["Cache-Control"] = "no-store"
    return DemoDevices(items=_DEVICES)
