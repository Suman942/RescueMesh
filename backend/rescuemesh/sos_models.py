from sqlalchemy import (
    CheckConstraint, Column, DateTime, Float, ForeignKey, Index, Integer, String,
    Table, Text, UniqueConstraint, Uuid,
)
from sqlalchemy.dialects.postgresql import JSONB

from rescuemesh.models import metadata


incidents = Table(
    "emergency_requests",
    metadata,
    Column("id", Uuid, primary_key=True),
    Column("message_id", Uuid, nullable=False, unique=True),
    Column("digest", String(64), nullable=False),
    Column("realm_id", Uuid, nullable=False),
    Column("origin_device_id", Uuid, ForeignKey("devices.id"), nullable=False),
    Column("kind", String(9), nullable=False, server_default="emergency"),
    Column("category", String(16), nullable=False),
    Column("priority", String(8), nullable=False),
    Column("note", Text),
    Column("latitude", Float),
    Column("longitude", Float),
    Column("accuracy_m", Float),
    Column("captured_at", DateTime(timezone=True)),
    Column("origin_created_at", DateTime(timezone=True), nullable=False),
    Column("received_at", DateTime(timezone=True), nullable=False),
    Column("status", String(16), nullable=False),
    Column("version", Integer, nullable=False),
    Column("signed_receipt", JSONB, nullable=False),
    CheckConstraint("kind IN ('emergency', 'drill')", name="ck_incident_kind"),
    CheckConstraint("category IN ('medical', 'evacuation', 'supplies', 'other')", name="ck_incident_category"),
    CheckConstraint("priority IN ('normal', 'urgent')", name="ck_incident_priority"),
    CheckConstraint(
        "status IN ('received', 'acknowledged', 'in_progress', 'resolved', 'dismissed')",
        name="ck_incident_status",
    ),
    CheckConstraint("version >= 1", name="ck_incident_version"),
    CheckConstraint(
        "(latitude IS NULL AND longitude IS NULL AND accuracy_m IS NULL AND captured_at IS NULL) OR "
        "(latitude IS NOT NULL AND longitude IS NOT NULL AND accuracy_m IS NOT NULL AND captured_at IS NOT NULL "
        "AND latitude BETWEEN -90 AND 90 AND longitude BETWEEN -180 AND 180 AND accuracy_m >= 0)",
        name="ck_incident_location",
    ),
)

Index("ix_incident_realm_received", incidents.c.realm_id, incidents.c.received_at.desc(), incidents.c.id.desc())
Index("ix_incident_realm_status", incidents.c.realm_id, incidents.c.status, incidents.c.received_at.desc())
Index(
    "ix_incident_realm_category_priority",
    incidents.c.realm_id, incidents.c.category, incidents.c.priority, incidents.c.received_at.desc(),
)

status_history = Table(
    "emergency_status_history",
    metadata,
    Column("id", Uuid, primary_key=True),
    Column("incident_id", Uuid, ForeignKey("emergency_requests.id", ondelete="CASCADE"), nullable=False),
    Column("actor_user_id", Uuid, ForeignKey("users.id", name="fk_status_history_actor_user")),
    Column("from_status", String(16)),
    Column("to_status", String(16), nullable=False),
    Column("version", Integer, nullable=False),
    Column("changed_at", DateTime(timezone=True), nullable=False),
    UniqueConstraint("incident_id", "version", name="uq_incident_status_version"),
)

relay_records = Table(
    "message_relay_records",
    metadata,
    Column("incident_id", Uuid, ForeignKey("emergency_requests.id", ondelete="CASCADE"), primary_key=True),
    Column("gateway_device_id", Uuid, ForeignKey("devices.id"), primary_key=True),
    Column("reported_hops", Integer, nullable=False),
    Column("first_seen_at", DateTime(timezone=True), nullable=False),
    Column("last_seen_at", DateTime(timezone=True), nullable=False),
    CheckConstraint("reported_hops BETWEEN 0 AND 8", name="ck_relay_hops"),
)

audit_logs = Table(
    "audit_logs",
    metadata,
    Column("id", Uuid, primary_key=True),
    Column("realm_id", Uuid, nullable=False),
    Column("actor_kind", String(16), nullable=False),
    Column("actor_id", Uuid, nullable=False),
    Column("action", String(64), nullable=False),
    Column("target_id", Uuid, nullable=False),
    Column("outcome", String(16), nullable=False),
    Column("created_at", DateTime(timezone=True), nullable=False),
)

Index("ix_audit_realm_created", audit_logs.c.realm_id, audit_logs.c.created_at.desc())
