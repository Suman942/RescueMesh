from datetime import UTC, datetime
from typing import Literal
from uuid import UUID

from fastapi import APIRouter, Response
from pydantic import BaseModel
from sqlalchemy import and_, func, select, true

from rescuemesh.device_auth import Database
from rescuemesh.models import device_sync_activity, devices
from rescuemesh.operator_auth import AdminOperator
from rescuemesh.sos_models import incidents, relay_records


router = APIRouter(prefix="/v1/devices")
RECENT_DEVICE_LIMIT = 100


class DeviceOverviewItem(BaseModel):
    id: UUID
    enrolledAt: datetime
    certificateExpiresAt: datetime
    revokedAt: datetime | None
    enrollmentStatus: Literal["active", "inactive"]
    lastSeenAt: datetime | None
    lastSyncAt: datetime | None
    reportedHops: int | None


class DeviceOverview(BaseModel):
    total: int
    active: int
    inactive: int
    items: list[DeviceOverviewItem]


@router.get("/overview", operation_id="getDeviceOverview")
def get_device_overview(operator: AdminOperator, db: Database, response: Response) -> DeviceOverview:
    response.headers["Cache-Control"] = "private, no-store"
    realm = devices.c.realm_id == operator.realm_id
    active = and_(devices.c.revoked_at.is_(None), devices.c.cert_expires_at > datetime.now(UTC))
    counts = select(
        func.count().label("total"), func.count().filter(active).label("active_total"),
    ).where(realm).subquery()
    recent = select(
        devices.c.id, devices.c.enrolled_at, devices.c.cert_expires_at, devices.c.revoked_at,
        active.label("active_enrollment"),
    ).where(realm).order_by(
        devices.c.enrolled_at.desc(), devices.c.id.desc(),
    ).limit(RECENT_DEVICE_LIMIT).cte("recent_devices")
    latest_relay = select(
        relay_records.c.gateway_device_id, relay_records.c.last_seen_at, relay_records.c.reported_hops,
    ).select_from(
        relay_records.join(recent, relay_records.c.gateway_device_id == recent.c.id)
        .join(incidents, relay_records.c.incident_id == incidents.c.id),
    ).where(incidents.c.realm_id == operator.realm_id).distinct(
        relay_records.c.gateway_device_id,
    ).order_by(
        relay_records.c.gateway_device_id, relay_records.c.last_seen_at.desc(),
        relay_records.c.incident_id.desc(),
    ).subquery()
    query = select(
        counts.c.total, counts.c.active_total, recent, latest_relay.c.last_seen_at,
        latest_relay.c.reported_hops, device_sync_activity.c.last_sync_at,
    ).select_from(
        counts.outerjoin(recent, true())
        .outerjoin(latest_relay, latest_relay.c.gateway_device_id == recent.c.id)
        .outerjoin(device_sync_activity, device_sync_activity.c.device_id == recent.c.id),
    ).order_by(recent.c.enrolled_at.desc(), recent.c.id.desc())
    with db.connect() as conn:
        rows = conn.execute(query).mappings().all()
    totals = rows[0]
    return DeviceOverview(
        total=totals["total"], active=totals["active_total"],
        inactive=totals["total"] - totals["active_total"],
        items=[
            DeviceOverviewItem(
                id=row["id"], enrolledAt=row["enrolled_at"], certificateExpiresAt=row["cert_expires_at"],
                revokedAt=row["revoked_at"], enrollmentStatus="active" if row["active_enrollment"] else "inactive",
                lastSeenAt=row["last_seen_at"], lastSyncAt=row["last_sync_at"], reportedHops=row["reported_hops"],
            )
            for row in rows if row["id"] is not None
        ],
    )
