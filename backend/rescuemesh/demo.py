from collections import OrderedDict
from datetime import UTC, datetime
from hmac import compare_digest
from os import environ
from threading import BoundedSemaphore, Lock
from time import monotonic
from typing import Annotated, Literal

from fastapi import APIRouter, Depends, Header, Request, Response
from pydantic import BaseModel, ConfigDict, Field, SecretStr

from rescuemesh.device_auth import Database, DeviceAuthError
from rescuemesh.local_admin import password_hash
from rescuemesh.operator_auth import (
    AuthenticatedOperator, OperatorSession, demo_enabled, issue_session, operator_forbidden,
)
from rescuemesh.operator_models import LOCAL_DEMO_ALIAS, LOCAL_DEMO_EMAIL, demo_credential_query


router = APIRouter()
_HASH_SLOTS = BoundedSemaphore(2)
_ATTEMPTS_LOCK = Lock()
_ATTEMPTS: OrderedDict[str, tuple[float, int]] = OrderedDict()
_ATTEMPTS_PER_MINUTE = 8
_MAX_CLIENTS = 4096


class DemoLogin(BaseModel):
    model_config = ConfigDict(extra="forbid")

    email: Annotated[str, Field(min_length=1, max_length=254)]
    password: Annotated[SecretStr, Field(min_length=1, max_length=256)]


def throttle(peer: str) -> None:
    now = monotonic()
    with _ATTEMPTS_LOCK:
        start, count = _ATTEMPTS.get(peer, (now, 0))
        if now - start >= 60:
            start, count = now, 0
        if count >= _ATTEMPTS_PER_MINUTE:
            raise too_many_attempts()
        _ATTEMPTS[peer] = (start, count + 1)
        _ATTEMPTS.move_to_end(peer)
        if len(_ATTEMPTS) > _MAX_CLIENTS:
            _ATTEMPTS.popitem(last=False)


def too_many_attempts() -> DeviceAuthError:
    return DeviceAuthError(429, "demo_login_throttled", "Too many attempts. Try again shortly.")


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
    if not demo_enabled(request) or not same_origin_login(request):
        raise failure
    throttle(request.client.host if request.client else "unknown")
    if body.email.strip().lower() not in {LOCAL_DEMO_EMAIL, LOCAL_DEMO_ALIAS}:
        raise failure
    if not _HASH_SLOTS.acquire(blocking=False):
        raise too_many_attempts()
    try:
        with db.begin() as conn:
            row = conn.execute(demo_credential_query()).mappings().one_or_none()
            if row is None or not compare_digest(
                password_hash(body.password.get_secret_value(), row["salt"]), row["password_hash"],
            ):
                raise failure
            response = Response(status_code=204, headers={"Cache-Control": "no-store"})
            issue_session(conn, request, response, row["user_id"], datetime.now(UTC))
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
