from sqlalchemy import (
    CheckConstraint, Column, DateTime, ForeignKey, MetaData, String, Table, Text,
    UniqueConstraint, Uuid, func,
)


metadata = MetaData()

devices = Table(
    "devices",
    metadata,
    Column("id", Uuid, primary_key=True),
    Column("realm_id", Uuid, nullable=False),
    Column("key_id", String(128), nullable=False),
    Column("public_key", Text, nullable=False),
    Column("enrolled_at", DateTime(timezone=True), nullable=False, server_default=func.now()),
    Column("cert_expires_at", DateTime(timezone=True), nullable=False),
    Column("revoked_at", DateTime(timezone=True)),
    UniqueConstraint("realm_id", "key_id", name="uq_devices_realm_key"),
)

device_sync_activity = Table(
    "device_sync_activity",
    metadata,
    Column("device_id", Uuid, ForeignKey("devices.id", ondelete="CASCADE"), primary_key=True),
    Column("last_sync_at", DateTime(timezone=True), nullable=False),
)

enrollment_invites = Table(
    "enrollment_invites",
    metadata,
    Column("id", Uuid, primary_key=True),
    Column("token_hash", String(64), nullable=False, unique=True),
    Column("realm_id", Uuid, nullable=False),
    Column("expires_at", DateTime(timezone=True), nullable=False),
    Column("used_at", DateTime(timezone=True)),
    Column("device_id", Uuid, ForeignKey("devices.id")),
    Column("self_enroll_device_id", Uuid),
    Column("self_enroll_until", DateTime(timezone=True)),
)

device_auth_challenges = Table(
    "device_auth_challenges",
    metadata,
    Column("id", Uuid, primary_key=True),
    Column("nonce_hash", String(64), nullable=False, unique=True),
    Column("purpose", String(8), nullable=False),
    Column("realm_id", Uuid, nullable=False),
    Column("requested_device_id", Uuid, nullable=False),
    Column("key_thumbprint", String(43), nullable=False),
    Column("public_key", Text, nullable=False),
    Column("expires_at", DateTime(timezone=True), nullable=False, index=True),
    Column("consumed_at", DateTime(timezone=True)),
    Column("invite_id", Uuid, ForeignKey("enrollment_invites.id")),
    CheckConstraint("purpose IN ('enroll', 'token')", name="ck_device_challenge_purpose"),
)
