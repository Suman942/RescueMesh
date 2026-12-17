import base64
import binascii
from datetime import UTC, datetime
from hashlib import sha256
import hmac
import json
import math
from typing import Annotated, Literal
from uuid import UUID, uuid4

from fastapi import APIRouter, Header, Query, Request, Response
from fastapi.responses import JSONResponse
from pydantic import AwareDatetime, BaseModel, Field
from sqlalchemy import Connection, RowMapping, func, insert, select, tuple_, update

from rescuemesh.device_auth import Database, DeviceAuthError, Input
from rescuemesh.device_credentials import base64url
from rescuemesh.operator_auth import AdminOperator, SESSION_COOKIE
from rescuemesh.models import devices
from rescuemesh.sos import Gateway, Location, Receipt, verify_gateway
from rescuemesh.sos_models import audit_logs, incidents, relay_records, status_history


router = APIRouter(prefix="/v1")
Category = Literal["medical", "evacuation", "supplies", "other"]
Priority = Literal["normal", "urgent"]
IncidentStatus = Literal["received", "acknowledged", "in_progress", "resolved", "dismissed"]
CONDITIONAL_RESPONSES = {304: {"description": "Not modified"}}
STATUS_TRANSITIONS = {
    "received": {"acknowledged", "dismissed"},
    "acknowledged": {"in_progress", "resolved", "dismissed"},
    "in_progress": {"resolved", "dismissed"},
}


class IncidentFilters(BaseModel):
    category: Category | None = None
    priority: Priority | None = None
    status: IncidentStatus | None = None
    since: AwareDatetime | None = None
    bbox: Annotated[str, Field(max_length=200)] | None = None


class ListFilters(IncidentFilters):
    cursor: Annotated[str, Field(max_length=512)] | None = None
    limit: Annotated[int, Field(ge=1, le=100)] = 25


class Incident(BaseModel):
    id: UUID
    messageId: UUID
    kind: Literal["emergency", "drill"]
    category: Category
    priority: Priority
    status: IncidentStatus
    version: int
    createdAt: datetime
    receivedAt: datetime
    note: str | None = None
    location: Location | None = None
    reportedHops: int | None = None


class StatusEvent(BaseModel):
    from_status: IncidentStatus | None = Field(None, serialization_alias="from")
    to: IncidentStatus
    changedAt: datetime
    version: int


class IncidentDetail(BaseModel):
    incident: Incident
    history: list[StatusEvent]


class StatusWrite(Input):
    status: Literal["acknowledged", "in_progress", "resolved", "dismissed"]
    expectedVersion: Annotated[int, Field(strict=True, ge=1, le=2147483647)]


class OriginStatus(BaseModel):
    messageId: UUID
    status: IncidentStatus
    version: int
    receipt: Receipt


class IncidentPage(BaseModel):
    items: list[Incident]
    nextCursor: str | None = None


class Summary(BaseModel):
    received: int = 0
    acknowledged: int = 0
    inProgress: int = 0
    resolved: int = 0
    dismissed: int = 0


def viewport(value: str) -> tuple[float, float, float, float]:
    try:
        west, south, east, north = map(float, value.split(","))
        if (
            all(map(math.isfinite, (west, south, east, north)))
            and -180 <= west <= east <= 180 and -90 <= south <= north <= 90
        ):
            return west, south, east, north
    except ValueError:
        pass
    raise DeviceAuthError(400, "invalid_bbox", "Use valid west,south,east,north bounds.")


def filter_conditions(realm_id: UUID, filters: IncidentFilters):
    conditions = [incidents.c.realm_id == realm_id]
    scope = {"realm": str(realm_id)}
    for key in ("category", "priority", "status"):
        value = getattr(filters, key)
        if value is not None:
            conditions.append(incidents.c[key] == value)
            scope[key] = value
    if filters.since is not None:
        since = filters.since.astimezone(UTC)
        conditions.append(incidents.c.received_at >= since)
        scope["since"] = since.isoformat()
    if filters.bbox is not None:
        west, south, east, north = viewport(filters.bbox)
        conditions.extend([
            incidents.c.longitude.between(west, east), incidents.c.latitude.between(south, north),
        ])
        scope["bbox"] = [west, south, east, north]
    return conditions, scope


def json_bytes(value) -> bytes:
    return json.dumps(value, sort_keys=True, separators=(",", ":")).encode("utf-8")


def cursor_signature(payload: str, secret: str) -> str:
    return base64url(hmac.digest(secret.encode("utf-8"), b"rescuemesh-incident-cursor-v1:" + payload.encode("ascii"), "sha256"))


def encode_cursor(row: RowMapping, scope_id: str, secret: str) -> str:
    payload = base64url(json_bytes([scope_id, row["received_at"].isoformat(), str(row["id"])]))
    return f"{payload}.{cursor_signature(payload, secret)}"


def decode_cursor(value: str, scope_id: str, secret: str) -> tuple[datetime, UUID]:
    try:
        payload, signature = value.split(".")
        if not signature.isascii() or not hmac.compare_digest(signature, cursor_signature(payload, secret)):
            raise ValueError("Invalid cursor signature.")
        contents = base64.b64decode(payload + "=" * (-len(payload) % 4), altchars=b"-_", validate=True)
        cursor_scope, timestamp, incident_id = json.loads(contents)
        received_at = datetime.fromisoformat(timestamp)
        if cursor_scope == scope_id and received_at.utcoffset() is not None:
            return received_at, UUID(incident_id)
    except (binascii.Error, ValueError, TypeError, AttributeError, OverflowError):
        pass
    raise DeviceAuthError(400, "invalid_cursor", "Cursor is invalid for this incident query.")


def incident_query(*, include_note: bool = False):
    hops = (
        select(func.min(relay_records.c.reported_hops))
        .where(relay_records.c.incident_id == incidents.c.id).scalar_subquery().label("reported_hops")
    )
    fields = [
        incidents.c.id, incidents.c.message_id, incidents.c.kind, incidents.c.category, incidents.c.priority,
        incidents.c.status, incidents.c.version, incidents.c.origin_created_at, incidents.c.received_at,
        incidents.c.latitude, incidents.c.longitude, incidents.c.accuracy_m, incidents.c.captured_at, hops,
    ]
    if include_note:
        fields.append(incidents.c.note)
    return select(*fields)


def incident_response(row: RowMapping) -> Incident:
    location = None
    if row["latitude"] is not None:
        location = Location(
            latitude=row["latitude"], longitude=row["longitude"],
            accuracyM=row["accuracy_m"], capturedAt=row["captured_at"],
        )
    return Incident(
        id=row["id"], messageId=row["message_id"], kind=row["kind"], category=row["category"],
        priority=row["priority"], status=row["status"], version=row["version"],
        createdAt=row["origin_created_at"], receivedAt=row["received_at"], note=row.get("note"),
        location=location, reportedHops=row["reported_hops"],
    )


def conditional_response(model: BaseModel, scope: dict, if_none_match: str | None) -> Response:
    data = model.model_dump(mode="json", by_alias=True, exclude_none=True)
    tag = '"' + sha256(json_bytes([scope, data])).hexdigest() + '"'
    headers = {"ETag": tag, "Cache-Control": "private, no-store", "Vary": "Cookie"}
    if if_none_match is not None and (
        if_none_match.strip() == "*"
        or any(part.strip().removeprefix("W/") == tag for part in if_none_match.split(","))
    ):
        return Response(status_code=304, headers=headers)
    return JSONResponse(data, headers=headers)


IfNoneMatch = Annotated[str | None, Header(alias="If-None-Match", max_length=256)]


@router.get("/incidents", operation_id="listIncidents", response_model=IncidentPage, responses=CONDITIONAL_RESPONSES)
def list_incidents(
    filters: Annotated[ListFilters, Query()], operator: AdminOperator, db: Database, request: Request,
    if_none_match: IfNoneMatch = None,
) -> Response:
    conditions, scope = filter_conditions(operator.realm_id, filters)
    scope_id = sha256(json_bytes(scope)).hexdigest()
    oidc = request.app.state.operator_oidc
    cursor_secret = oidc.client_secret if oidc is not None else request.cookies[SESSION_COOKIE]
    if filters.cursor is not None:
        boundary = decode_cursor(filters.cursor, scope_id, cursor_secret)
        conditions.append(tuple_(incidents.c.received_at, incidents.c.id) < boundary)

    query = incident_query().where(*conditions).order_by(
        incidents.c.received_at.desc(), incidents.c.id.desc(),
    ).limit(filters.limit + 1)
    with db.connect() as conn:
        rows = conn.execute(query).mappings().all()
    next_cursor = None
    if len(rows) > filters.limit:
        rows = rows[:filters.limit]
        next_cursor = encode_cursor(rows[-1], scope_id, cursor_secret)
    return conditional_response(
        IncidentPage(items=[incident_response(row) for row in rows], nextCursor=next_cursor),
        {"resource": "list", **scope, "limit": filters.limit, "cursor": filters.cursor},
        if_none_match,
    )


@router.get("/incidents/summary", operation_id="getIncidentSummary", response_model=Summary, responses=CONDITIONAL_RESPONSES)
def incident_summary(
    filters: Annotated[IncidentFilters, Query()], operator: AdminOperator, db: Database,
    if_none_match: IfNoneMatch = None,
) -> Response:
    conditions, scope = filter_conditions(operator.realm_id, filters)
    query = select(incidents.c.status, func.count()).where(*conditions).group_by(incidents.c.status)
    with db.connect() as conn:
        counts = {("inProgress" if status == "in_progress" else status): total
                  for status, total in conn.execute(query)}
    return conditional_response(Summary(**counts), {"resource": "summary", **scope}, if_none_match)


def not_found() -> DeviceAuthError:
    return DeviceAuthError(404, "incident_not_found", "Incident not found.")


def read_incident_detail(conn: Connection, incident_id: UUID, realm_id: UUID) -> IncidentDetail:
    row = conn.execute(incident_query(include_note=True).where(
        incidents.c.id == incident_id, incidents.c.realm_id == realm_id,
    )).mappings().one_or_none()
    if row is None:
        raise not_found()
    history = conn.execute(select(status_history).where(
        status_history.c.incident_id == incident_id, status_history.c.version <= row["version"],
    ).order_by(status_history.c.version)).mappings().all()
    return IncidentDetail(
        incident=incident_response(row),
        history=[StatusEvent(
            from_status=event["from_status"], to=event["to_status"],
            changedAt=event["changed_at"], version=event["version"],
        ) for event in history],
    )


@router.get("/incidents/{incidentId}", operation_id="getIncident", response_model_exclude_none=True)
def incident_detail(incidentId: UUID, operator: AdminOperator, db: Database, response: Response) -> IncidentDetail:
    response.headers["Cache-Control"] = "private, no-store"
    with db.connect() as conn:
        return read_incident_detail(conn, incidentId, operator.realm_id)


@router.patch(
    "/incidents/{incidentId}/status", operation_id="updateIncidentStatus", response_model_exclude_none=True,
)
def update_incident_status(
    incidentId: UUID, body: StatusWrite, operator: AdminOperator, db: Database, response: Response,
    csrf: Annotated[str | None, Header(alias="X-CSRF-Token")] = None,
) -> IncidentDetail:
    operator.require_write(csrf)
    response.headers["Cache-Control"] = "private, no-store"
    scope = (incidents.c.id == incidentId, incidents.c.realm_id == operator.realm_id)
    with db.begin() as conn:
        incident = conn.execute(
            select(incidents.c.status, incidents.c.version).where(*scope).with_for_update()
        ).mappings().one_or_none()
        if incident is None:
            raise not_found()
        if incident["version"] != body.expectedVersion:
            raise DeviceAuthError(409, "stale_incident_version", "Refresh the incident before updating it.")
        previous = incident["status"]
        if body.status not in STATUS_TRANSITIONS.get(previous, ()):
            raise DeviceAuthError(422, "invalid_status_transition", "This incident status change is not allowed.")

        changed_at = datetime.now(UTC)
        version = incident["version"] + 1
        conn.execute(update(incidents).where(*scope).values(status=body.status, version=version))
        conn.execute(insert(status_history).values(
            id=uuid4(), incident_id=incidentId, actor_user_id=operator.user_id,
            from_status=previous, to_status=body.status, version=version, changed_at=changed_at,
        ))
        conn.execute(insert(audit_logs).values(
            id=uuid4(), realm_id=operator.realm_id, actor_kind="operator", actor_id=operator.user_id,
            action="incident_status_update", target_id=incidentId, outcome="accepted", created_at=changed_at,
        ))
        return read_incident_detail(conn, incidentId, operator.realm_id)


@router.get("/devices/me/sos/{messageId}", operation_id="getOriginStatus")
def origin_status(messageId: UUID, gateway: Gateway, db: Database, response: Response) -> OriginStatus:
    device_id, realm_id, _ = gateway
    with db.begin() as conn:
        device = conn.execute(
            select(devices).where(devices.c.id == device_id).with_for_update(read=True)
        ).mappings().one_or_none()
        verify_gateway(device, gateway, datetime.now(UTC))
        incident = conn.execute(select(
            incidents.c.status, incidents.c.version, incidents.c.signed_receipt,
        ).where(
            incidents.c.message_id == messageId, incidents.c.realm_id == realm_id,
            incidents.c.origin_device_id == device_id,
        )).mappings().one_or_none()
    if incident is None:
        raise not_found()
    response.headers["Cache-Control"] = "no-store"
    return OriginStatus(
        messageId=messageId, status=incident["status"], version=incident["version"],
        receipt=Receipt(**incident["signed_receipt"]),
    )
