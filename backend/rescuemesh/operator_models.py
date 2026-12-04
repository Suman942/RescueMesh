from sqlalchemy import (
    CheckConstraint, Column, DateTime, ForeignKey, Integer, String, Table, UniqueConstraint, Uuid,
)

from rescuemesh.models import metadata

LOCAL_ADMIN_ISSUER = "urn:rescuemesh:local-admin"
LOCAL_ADMIN_EMAIL = "admin@gmail.com"


users = Table(
    "users", metadata,
    Column("id", Uuid, primary_key=True),
    Column("issuer", String(512), nullable=False),
    Column("subject", String(255), nullable=False),
    Column("disabled_at", DateTime(timezone=True)),
    UniqueConstraint("issuer", "subject", name="uq_users_oidc_identity"),
)

operators = Table(
    "rescue_operators", metadata,
    Column("user_id", Uuid, ForeignKey("users.id"), primary_key=True),
    Column("realm_id", Uuid, nullable=False),
    Column("role", String(16), nullable=False),
    CheckConstraint("role IN ('viewer', 'operator', 'admin')", name="ck_operator_role"),
)

operator_sessions = Table(
    "operator_sessions", metadata,
    Column("token_hash", String(64), primary_key=True),
    Column("user_id", Uuid, ForeignKey("rescue_operators.user_id"), nullable=False),
    Column("csrf_token_hash", String(64), nullable=False),
    Column("expires_at", DateTime(timezone=True), nullable=False, index=True),
    Column("revoked_at", DateTime(timezone=True)),
)

login_states = Table(
    "operator_login_states", metadata,
    Column("state_hash", String(64), primary_key=True),
    Column("browser_hash", String(64), nullable=False),
    Column("nonce_hash", String(64), nullable=False),
    Column("code_verifier", String(43), nullable=False),
    Column("expires_at", DateTime(timezone=True), nullable=False, index=True),
)

local_admin_credentials = Table(
    "local_admin_credentials", metadata,
    Column("user_id", Uuid, ForeignKey("rescue_operators.user_id"), primary_key=True),
    Column("salt", String(32), nullable=False),
    Column("password_hash", String(64), nullable=False),
    Column("temporary_until", DateTime(timezone=True)),
    Column("failed_attempts", Integer, nullable=False),
    Column("locked_until", DateTime(timezone=True)),
)
