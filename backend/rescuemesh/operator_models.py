from sqlalchemy import (
    BigInteger, CheckConstraint, Column, DateTime, ForeignKey, Integer, String, Table, UniqueConstraint, Uuid,
)
from sqlalchemy.dialects.postgresql import JSONB

from uuid import UUID

from rescuemesh.models import metadata

LOCAL_ADMIN_ISSUER = "urn:rescuemesh:local-admin"
INVITED_ADMIN_ISSUER = "urn:rescuemesh:invited-admin"
LOCAL_ADMIN_ISSUERS = (LOCAL_ADMIN_ISSUER, INVITED_ADMIN_ISSUER)
LOCAL_ADMIN_EMAIL = "admin@gmail.com"
LOCAL_DEMO_ISSUER = "urn:rescuemesh:local-demo"
LOCAL_DEMO_REVIEWER_ISSUER = "urn:rescuemesh:demo-reviewer"
LOCAL_DEMO_ISSUERS = (LOCAL_DEMO_ISSUER, LOCAL_DEMO_REVIEWER_ISSUER)
LOCAL_DEMO_EMAIL = "demo@rescuemesh.example"
LOCAL_DEMO_ALIAS = "rescuemesh_demo"
LOCAL_DEMO_NAME = "RescueMesh Demo"
LOCAL_DEMO_USER_ID = UUID("17bc3dc6-4317-4e05-a2a4-76c350df1886")
LOCAL_DEMO_REALM_ID = UUID("d319f65d-f794-48f5-94a6-cb3aa1cde790")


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

reviewer_demo_simulations = Table(
    "reviewer_demo_simulations", metadata,
    Column("session_token_hash", String(64), ForeignKey("operator_sessions.token_hash", ondelete="CASCADE"),
           primary_key=True),
    Column("base_version", BigInteger, nullable=False),
    Column("overlays", JSONB, nullable=False),
    CheckConstraint("base_version >= 1", name="ck_reviewer_demo_base_version"),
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

local_demo_credentials = Table(
    "local_demo_credentials", metadata,
    Column("user_id", Uuid, ForeignKey("rescue_operators.user_id"), primary_key=True),
    Column("salt", String(32), nullable=False),
    Column("password_hash", String(64), nullable=False),
)

local_admin_invites = Table(
    "local_admin_invites", metadata,
    Column("code_digest", String(64), primary_key=True),
    Column("email", String(254), nullable=False),
    Column("realm_id", Uuid, nullable=False),
    Column("expires_at", DateTime(timezone=True), nullable=False),
    Column("consumed_at", DateTime(timezone=True)),
)


def canonical_demo_conditions():
    return (
        users.c.id == LOCAL_DEMO_USER_ID,
        users.c.issuer == LOCAL_DEMO_ISSUER,
        users.c.subject == LOCAL_DEMO_EMAIL,
        users.c.disabled_at.is_(None),
        operators.c.role == "viewer",
        operators.c.realm_id == LOCAL_DEMO_REALM_ID,
    )


def reviewer_demo_conditions():
    return (
        users.c.issuer == LOCAL_DEMO_REVIEWER_ISSUER,
        users.c.id != LOCAL_DEMO_USER_ID,
        users.c.disabled_at.is_(None),
        operators.c.role == "viewer",
        operators.c.realm_id == LOCAL_DEMO_REALM_ID,
    )


def demo_credential_query():
    from sqlalchemy import select

    return (
        select(local_demo_credentials)
        .select_from(local_demo_credentials.join(operators).join(users))
        .where(*canonical_demo_conditions())
    )


def reviewer_credential_query(email: str):
    from sqlalchemy import select

    return (
        select(local_demo_credentials)
        .select_from(local_demo_credentials.join(operators).join(users))
        .where(*reviewer_demo_conditions(), users.c.subject == email)
    )
