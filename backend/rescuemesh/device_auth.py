from datetime import UTC, datetime, timedelta
from hmac import compare_digest
import re
from secrets import token_urlsafe
from typing import Annotated, Literal
from uuid import UUID, uuid4

from fastapi import APIRouter, Depends, Request
import jwt
from pydantic import BaseModel, ConfigDict, StringConstraints
from sqlalchemy import Connection, Engine, insert, select, update
from sqlalchemy.dialects.postgresql import insert as pg_insert

from rescuemesh.device_credentials import DeviceCredentials, digest, key_id, public_jwk
from rescuemesh.models import device_auth_challenges as challenges, devices, enrollment_invites as invites


router = APIRouter(prefix="/v1")
PROOF_AUDIENCE = "rescuemesh-device-proof"
API_AUDIENCE = "rescuemesh-device-api"
CERT_AUDIENCE = "rescuemesh-mesh-peer"
Nonce = re.compile(r"[A-Za-z0-9_-]{43}")


class DeviceAuthError(Exception):
    def __init__(self, status: int, code: str, message: str):
        self.status = status
        self.code = code
        self.message = message


class Input(BaseModel):
    model_config = ConfigDict(extra="forbid")


class PublicJwk(Input):
    kty: Literal["EC"]
    crv: Literal["P-256"]
    x: Annotated[str, StringConstraints(pattern=r"^[A-Za-z0-9_-]{43}$")]
    y: Annotated[str, StringConstraints(pattern=r"^[A-Za-z0-9_-]{43}$")]


class EncryptionJwk(PublicJwk):
    kid: str


class PeerTrust(BaseModel):
    issuer: str
    signingPublicJwk: EncryptionJwk


class ChallengeRequest(Input):
    purpose: Literal["enroll", "token"]
    deviceId: UUID
    publicKeyJwk: PublicJwk
    invite: Annotated[str, StringConstraints(min_length=1, max_length=128)] | None = None


class Challenge(BaseModel):
    challengeId: UUID
    nonce: str
    realmId: UUID
    expiresAt: datetime


class Proof(Input):
    deviceId: UUID
    challengeId: UUID
    proofJws: Annotated[str, StringConstraints(min_length=1, max_length=4096)]


class Registered(BaseModel):
    deviceId: UUID
    realmId: UUID
    keyId: str
    deviceCertificate: str
    encryptionPublicJwk: EncryptionJwk
    encryptionKeyExpiresAt: datetime
    certExpiresAt: datetime


class DeviceToken(BaseModel):
    accessToken: str
    tokenType: Literal["Bearer"] = "Bearer"
    expiresIn: int


def credentials(request: Request) -> DeviceCredentials:
    config = request.app.state.device_credentials
    if config is None:
        raise DeviceAuthError(503, "credentials_unavailable", "Device authentication is unavailable.")
    return config


def database(request: Request) -> Engine:
    return request.app.state.database


Credentials = Annotated[DeviceCredentials, Depends(credentials)]
Database = Annotated[Engine, Depends(database)]


@router.get("/device-auth/peer-trust", operation_id="getPeerTrust")
def peer_trust(config: Credentials) -> PeerTrust:
    return PeerTrust(
        issuer=config.issuer,
        signingPublicJwk=EncryptionJwk(
            **public_jwk(config.signing_key.public_key()), kid=config.signing_key_id,
        ),
    )


def reject_proof() -> DeviceAuthError:
    return DeviceAuthError(401, "invalid_proof", "Device proof is invalid or expired.")


def invite_unavailable() -> DeviceAuthError:
    return DeviceAuthError(403, "invite_unavailable", "Enrollment invitation is unavailable.")


@router.post("/device-auth/challenges", status_code=201, operation_id="requestDeviceChallenge")
def request_challenge(body: ChallengeRequest, config: Credentials, db: Database) -> Challenge:
    jwk = body.publicKeyJwk.model_dump()
    try:
        key = jwt.PyJWK(jwk, algorithm="ES256").key
        if public_jwk(key) != jwk:
            raise ValueError("Noncanonical public key.")
    except (jwt.PyJWTError, ValueError) as error:
        raise DeviceAuthError(422, "invalid_public_key", "Expected a valid P-256 public key.") from error

    if (body.purpose == "enroll") != (body.invite is not None):
        raise DeviceAuthError(422, "invalid_invite", "Supply an invitation only for enrollment.")

    now = datetime.now(UTC)
    nonce = token_urlsafe(32)
    challenge_id = uuid4()
    expires_at = now + timedelta(seconds=60)
    thumbprint = key_id(jwk)

    with db.begin() as conn:
        if body.invite is not None:
            invite = conn.execute(
                select(invites).where(invites.c.token_hash == digest(body.invite))
            ).mappings().one_or_none()
            if invite is None or invite["used_at"] is not None or invite["expires_at"] <= now:
                raise invite_unavailable()
            realm_id, invite_id = invite["realm_id"], invite["id"]
        else:
            device = conn.execute(select(devices).where(devices.c.id == body.deviceId)).mappings().one_or_none()
            if (
                device is None or device["key_id"] != thumbprint
                or device["revoked_at"] is not None or device["cert_expires_at"] <= now
            ):
                raise reject_proof()
            realm_id, invite_id = device["realm_id"], None

        conn.execute(insert(challenges).values(
            id=challenge_id, nonce_hash=digest(nonce), purpose=body.purpose,
            realm_id=realm_id, requested_device_id=body.deviceId, key_thumbprint=thumbprint,
            public_key=body.publicKeyJwk.model_dump_json(), expires_at=expires_at, invite_id=invite_id,
        ))
    return Challenge(challengeId=challenge_id, nonce=nonce, realmId=realm_id, expiresAt=expires_at)


def verify_challenge(conn: Connection, body: Proof, purpose: str):
    row = conn.execute(
        select(challenges).where(challenges.c.id == body.challengeId).with_for_update()
    ).mappings().one_or_none()
    if (
        row is None or row["purpose"] != purpose or row["requested_device_id"] != body.deviceId
    ):
        raise reject_proof()
    if row["consumed_at"] is not None:
        raise DeviceAuthError(409, "challenge_consumed", "Device challenge was already used.")
    if row["expires_at"] <= datetime.now(UTC):
        raise reject_proof()

    try:
        key = jwt.PyJWK.from_json(row["public_key"], algorithm="ES256").key
        claims = jwt.decode(
            body.proofJws, key, algorithms=["ES256"], audience=PROOF_AUDIENCE,
            options={"strict_aud": True},
        )
    except (jwt.PyJWTError, ValueError) as error:
        raise reject_proof() from error

    nonce = claims.get("nonce")
    expected = {
        "challengeId": str(body.challengeId),
        "sub": str(body.deviceId),
        "purpose": purpose,
        "realmId": str(row["realm_id"]),
        "keyId": row["key_thumbprint"],
    }
    if (
        not isinstance(nonce, str) or not Nonce.fullmatch(nonce)
        or not compare_digest(digest(nonce), row["nonce_hash"])
        or any(claims.get(name) != value for name, value in expected.items())
    ):
        raise reject_proof()
    return row


def signed_credential(config: DeviceCredentials, row, audience: str, kind: str, now: datetime,
                      expires: datetime, **extra) -> str:
    return jwt.encode(
        {
            "iss": config.issuer, "aud": audience, "sub": str(row["requested_device_id"]),
            "realmId": str(row["realm_id"]), "keyId": row["key_thumbprint"],
            "iat": now, "exp": expires, "jti": str(uuid4()), **extra,
        },
        config.signing_key, algorithm="ES256", headers={"kid": config.signing_key_id, "typ": kind},
    )


@router.post("/devices", status_code=201, operation_id="enrollDevice")
def enroll_device(body: Proof, config: Credentials, db: Database) -> Registered:
    with db.begin() as conn:
        challenge = verify_challenge(conn, body, "enroll")
        invite = conn.execute(
            select(invites).where(invites.c.id == challenge["invite_id"]).with_for_update()
        ).mappings().one()
        current = datetime.now(UTC)
        now = current.replace(microsecond=0)
        if challenge["expires_at"] <= current:
            raise reject_proof()
        if invite["used_at"] is not None:
            raise DeviceAuthError(409, "invite_consumed", "Enrollment invitation was already used.")
        if invite["expires_at"] <= current:
            raise invite_unavailable()
        if config.encryption_expires_at <= now + timedelta(hours=24):
            raise DeviceAuthError(503, "credentials_unavailable", "Enrollment is temporarily unavailable.")

        cert_expires = min(now + timedelta(days=7), config.encryption_expires_at).replace(microsecond=0)
        inserted = conn.execute(pg_insert(devices).values(
            id=body.deviceId, realm_id=challenge["realm_id"], key_id=challenge["key_thumbprint"],
            public_key=challenge["public_key"], cert_expires_at=cert_expires,
        ).on_conflict_do_nothing().returning(devices.c.id)).scalar_one_or_none()
        if inserted is None:
            raise DeviceAuthError(409, "device_conflict", "Device identity or key is already enrolled.")

        conn.execute(update(invites).where(invites.c.id == invite["id"]).values(
            used_at=now, device_id=body.deviceId,
        ))
        conn.execute(update(challenges).where(challenges.c.id == body.challengeId).values(consumed_at=now))
        certificate = signed_credential(
            config, challenge, CERT_AUDIENCE, "rescuemesh-device-cert+jwt", now, cert_expires,
            publicKeyJwk=PublicJwk.model_validate_json(challenge["public_key"]).model_dump(),
        )
        return Registered(
            deviceId=body.deviceId, realmId=challenge["realm_id"], keyId=challenge["key_thumbprint"],
            deviceCertificate=certificate, encryptionPublicJwk=EncryptionJwk(**config.encryption_jwk),
            encryptionKeyExpiresAt=config.encryption_expires_at, certExpiresAt=cert_expires,
        )


@router.post("/device-auth/tokens", operation_id="issueDeviceToken")
def issue_token(body: Proof, config: Credentials, db: Database) -> DeviceToken:
    with db.begin() as conn:
        challenge = verify_challenge(conn, body, "token")
        device = conn.execute(
            select(devices).where(devices.c.id == body.deviceId).with_for_update()
        ).mappings().one_or_none()
        current = datetime.now(UTC)
        now = current.replace(microsecond=0)
        if (
            device is None or device["revoked_at"] is not None or device["cert_expires_at"] <= current
            or challenge["expires_at"] <= current or device["key_id"] != challenge["key_thumbprint"]
            or device["realm_id"] != challenge["realm_id"]
        ):
            raise reject_proof()

        expires = min(now + timedelta(minutes=15), device["cert_expires_at"]).replace(microsecond=0)
        if expires <= current:
            raise reject_proof()
        token = signed_credential(config, challenge, API_AUDIENCE, "at+jwt", now, expires)
        conn.execute(update(challenges).where(challenges.c.id == body.challengeId).values(consumed_at=now))
        return DeviceToken(accessToken=token, expiresIn=int((expires - now).total_seconds()))
