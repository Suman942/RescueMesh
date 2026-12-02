from sqlalchemy import Column, DateTime, MetaData, String, Table, Text, UniqueConstraint, Uuid, func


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
