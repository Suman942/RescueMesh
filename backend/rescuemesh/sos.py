from datetime import UTC, datetime, timedelta
import hashlib
import os
import re
from typing import Annotated, Literal
from uuid import UUID, uuid4

from fastapi import APIRouter, Depends, Request
from fastapi.routing import APIRoute
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer
import jwt
from jwcrypto import jwk, jwe, jws
from jwcrypto.common import JWException
from pydantic import AwareDatetime, BaseModel, Field, FiniteFloat, ValidationError
import rfc8785
from sqlalchemy import Connection, insert, select
from sqlalchemy.dialects.postgresql import insert as pg_insert
from sqlalchemy.exc import OperationalError, TimeoutError as DatabaseTimeout

from rescuemesh.device_auth import API_AUDIENCE, Credentials, Database, DeviceAuthError, Input
from rescuemesh.device_credentials import DeviceCredentials, key_id, private_key, public_jwk
from rescuemesh.models import device_sync_activity, devices
from rescuemesh.sos_models import audit_logs, incidents, relay_records, status_history


bearer = HTTPBearer(auto_error=False)
MAX_BODY_BYTES = 512 * 1024
JWE_ALGORITHMS = ["ECDH-ES", "A256GCM"]
UuidText = Annotated[str, Field(pattern=r"^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$")]
UtcSeconds = Annotated[str, Field(pattern=r"^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:Z|\+00:00)$")]
CompactJwe = re.compile(r"[A-Za-z0-9_-]+\.\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+")
DetachedJws = re.compile(r"[A-Za-z0-9_-]+\.\.[A-Za-z0-9_-]+")


class BoundedSosRoute(APIRoute):
    def get_route_handler(self):
        handler = super().get_route_handler()

        async def read_bounded_body(request: Request):
            body = bytearray()
            async for chunk in request.stream():
                if len(body) + len(chunk) > MAX_BODY_BYTES:
                    raise DeviceAuthError(413, "request_too_large", "SOS request exceeds 512 KiB.")
                body.extend(chunk)

            async def receive():
                return {"type": "http.request", "body": bytes(body), "more_body": False}

            return await handler(Request(request.scope, receive))

        return read_bounded_body


router = APIRouter(prefix="/v1", route_class=BoundedSosRoute)


def load_ingestion_keys(config: DeviceCredentials | None) -> tuple[jwk.JWK, jwk.JWK, str] | None:
    path = os.environ.get("RESCUEMESH_RECEIPT_SIGNING_KEY_FILE")
    if not path:
        return None
    if config is None:
        raise ValueError("Configure device credentials before configuring SOS ingestion.")
    receipt_key = private_key(path)
    receipt_key_id = key_id(public_jwk(receipt_key.public_key()))
    if receipt_key_id in {config.signing_key_id, config.encryption_jwk["kid"]}:
        raise ValueError("Receipts require a separate signing key.")
    return (
        jwk.JWK.from_pyca(config.encryption_key), jwk.JWK.from_pyca(receipt_key), receipt_key_id,
    )


class Envelope(Input):
    protocolVersion: Annotated[int, Field(strict=True, ge=1, le=1)]
    realmId: UuidText
    messageId: UuidText
    originDeviceId: UuidText
    originKeyId: Annotated[str, Field(min_length=1, max_length=128)]
    createdAt: UtcSeconds
    expiresAt: UtcSeconds
    priority: Literal["normal", "urgent"]
    maxHops: Annotated[int, Field(strict=True, ge=1, le=8)]
    payloadType: Literal["rescuemesh.sos.v1"]
    ciphertextJwe: Annotated[str, Field(min_length=1, max_length=11000)]
    originSignatureJws: Annotated[str, Field(min_length=1, max_length=4096)]
    hopCount: Annotated[int, Field(strict=True, ge=0, le=8)]


class Location(Input):
    latitude: Annotated[FiniteFloat, Field(strict=True, ge=-90, le=90)]
    longitude: Annotated[FiniteFloat, Field(strict=True, ge=-180, le=180)]
    accuracyM: Annotated[FiniteFloat, Field(strict=True, ge=0)]
    capturedAt: AwareDatetime


class SosPayload(Input):
    kind: Literal["emergency", "drill"] = "emergency"
    category: Literal["medical", "evacuation", "supplies", "other"]
    note: Annotated[str, Field(max_length=500)] | None = None
    location: Location | None = None


class Receipt(BaseModel):
    realmId: UUID
    messageId: UUID
    envelopeDigest: str
    incidentId: UUID
    acceptedAt: str
    receiptExpiresAt: str
    signingKeyId: str
    receiptJws: str


class Batch(Input):
    items: Annotated[list[Envelope], Field(min_length=1, max_length=25)]


class SyncAccepted(BaseModel):
    messageId: UUID
    outcome: Literal["accepted", "duplicate"]
    receipt: Receipt


class SyncFailure(BaseModel):
    messageId: UUID
    outcome: Literal["rejected", "retry"]
    code: str


class SyncResponse(BaseModel):
    results: list[SyncAccepted | SyncFailure]


def utc_string(value: datetime) -> str:
    return value.isoformat(timespec="seconds").replace("+00:00", "Z")


def invalid_gateway() -> DeviceAuthError:
    return DeviceAuthError(401, "invalid_gateway", "A valid device access token is required.")


def gateway_claims(
    authorization: Annotated[HTTPAuthorizationCredentials | None, Depends(bearer)],
    config: Credentials,
) -> tuple[UUID, UUID, str]:
    if authorization is None or len(authorization.credentials) > 4096:
        raise invalid_gateway()
    try:
        decoded = jwt.decode_complete(
            authorization.credentials, config.signing_key.public_key(), algorithms=["ES256"],
            audience=API_AUDIENCE, issuer=config.issuer,
            options={"require": ["sub", "aud", "iss", "iat", "exp", "jti", "realmId", "keyId"],
                     "strict_aud": True},
        )
        claims, header = decoded["payload"], decoded["header"]
        if header.get("typ") != "at+jwt" or header.get("kid") != config.signing_key_id:
            raise ValueError("Wrong credential type.")
        return UUID(claims["sub"]), UUID(claims["realmId"]), claims["keyId"]
    except (jwt.PyJWTError, ValueError, TypeError, AttributeError) as error:
        raise invalid_gateway() from error


Gateway = Annotated[tuple[UUID, UUID, str], Depends(gateway_claims)]


def verify_gateway(record, gateway: tuple[UUID, UUID, str], now: datetime) -> None:
    if (
        record is None or record["revoked_at"] is not None or record["cert_expires_at"] <= now
        or record["realm_id"] != gateway[1] or record["key_id"] != gateway[2]
    ):
        raise invalid_gateway()


def verify_origin(envelope: Envelope, origin) -> str:
    if not DetachedJws.fullmatch(envelope.originSignatureJws):
        raise DeviceAuthError(403, "invalid_origin_signature", "Origin signature is invalid.")
    try:
        canonical = rfc8785.dumps(envelope.model_dump(exclude={"hopCount", "originSignatureJws"}))
        signature = jws.JWS()
        signature.allowed_algs = ["ES256"]
        signature.deserialize(envelope.originSignatureJws)
        signature.verify(jwk.JWK.from_json(origin["public_key"]), alg="ES256", detached_payload=canonical)
    except (JWException, ValueError) as error:
        raise DeviceAuthError(403, "invalid_origin_signature", "Origin signature is invalid.") from error
    return hashlib.sha256(canonical).hexdigest()


def decrypt_payload(envelope: Envelope, config, decryption_key: jwk.JWK) -> SosPayload:
    try:
        if not CompactJwe.fullmatch(envelope.ciphertextJwe):
            raise ValueError("Expected compact JWE.")
        encrypted = jwe.JWE(algs=JWE_ALGORITHMS)
        encrypted.deserialize(envelope.ciphertextJwe)
        header = encrypted.jose_header
        if (
            header.get("alg") != "ECDH-ES" or header.get("enc") != "A256GCM"
            or header.get("kid") != config.encryption_jwk["kid"] or "zip" in header
        ):
            raise ValueError("Unexpected JWE header.")
        encrypted.decrypt(decryption_key, max_plaintext=8192)
        payload = SosPayload.model_validate_json(encrypted.payload)
        if payload.note is not None:
            payload.note.encode("utf-8")
            if "\0" in payload.note:
                raise ValueError("NUL is not supported in notes.")
        return payload
    except (JWException, ValidationError, ValueError, TypeError) as error:
        raise DeviceAuthError(422, "invalid_sos_payload", "SOS payload is invalid.") from error


def make_receipt(envelope, incident_id, digest, accepted, signing_key, signing_key_id):
    fields = {
        "realmId": envelope.realmId, "messageId": envelope.messageId,
        "envelopeDigest": digest, "incidentId": str(incident_id),
        "acceptedAt": utc_string(accepted),
        "receiptExpiresAt": utc_string(accepted + timedelta(hours=48)),
        "signingKeyId": signing_key_id,
    }
    signature = jws.JWS(rfc8785.dumps(fields))
    signature.add_signature(signing_key, protected={"alg": "ES256", "kid": signing_key_id})
    signature.detach_payload()
    return {**fields, "receiptJws": signature.serialize(compact=True)}


def recover_receipt(existing, digest: str, now: datetime) -> dict:
    if existing["digest"] != digest:
        raise DeviceAuthError(409, "message_conflict", "Message ID already has a different envelope.")
    receipt = existing["signed_receipt"]
    if datetime.fromisoformat(receipt["receiptExpiresAt"]) <= now:
        raise DeviceAuthError(422, "receipt_expired", "Server receipt recovery window has expired.")
    return receipt


def ingest(
    conn: Connection, envelope: Envelope, gateway: tuple[UUID, UUID, str],
    config, keys,
) -> SyncAccepted:
    gateway_id, realm, _ = gateway
    origin_id, message_id = UUID(envelope.originDeviceId), UUID(envelope.messageId)
    locked = conn.execute(
        select(devices).where(devices.c.id.in_({gateway_id, origin_id}))
        .order_by(devices.c.id).with_for_update(read=True)
    ).mappings()
    records = {row["id"]: row for row in locked}
    current = datetime.now(UTC)
    verify_gateway(records.get(gateway_id), gateway, current)
    origin = records.get(origin_id)
    if (
        UUID(envelope.realmId) != realm or origin is None or origin["realm_id"] != realm
        or origin["revoked_at"] is not None or origin["key_id"] != envelope.originKeyId
    ):
        raise DeviceAuthError(403, "invalid_origin", "Origin device is not authorized in this realm.")
    if message_id.version != 4 or envelope.hopCount > envelope.maxHops:
        raise DeviceAuthError(422, "invalid_envelope", "Message identity or forwarding hop count is invalid.")

    digest = verify_origin(envelope, origin)
    incident_query = select(incidents).where(incidents.c.message_id == message_id, incidents.c.realm_id == realm)
    existing = conn.execute(incident_query).mappings().one_or_none()
    outcome = "duplicate"

    if existing is not None:
        receipt = recover_receipt(existing, digest, current)
        incident_id = existing["id"]
    else:
        try:
            created = datetime.fromisoformat(envelope.createdAt)
            expiry = datetime.fromisoformat(envelope.expiresAt)
        except ValueError as error:
            raise DeviceAuthError(422, "invalid_envelope", "Message timestamps are invalid.") from error
        if (
            created > current + timedelta(minutes=5) or not created < expiry <= created + timedelta(hours=24)
            or expiry <= current or expiry > origin["cert_expires_at"]
        ):
            raise DeviceAuthError(422, "invalid_message_lifetime", "Message lifetime is invalid or expired.")
        decryption_key, receipt_key, receipt_key_id = keys
        payload = decrypt_payload(envelope, config, decryption_key)
        location = payload.location
        incident_id = uuid4()
        receipt = make_receipt(envelope, incident_id, digest, current, receipt_key, receipt_key_id)
        stored = conn.execute(pg_insert(incidents).values(
            id=incident_id, message_id=message_id, digest=digest, realm_id=realm,
            origin_device_id=origin_id, kind=payload.kind, category=payload.category, priority=envelope.priority,
            note=payload.note, latitude=location.latitude if location else None,
            longitude=location.longitude if location else None, accuracy_m=location.accuracyM if location else None,
            captured_at=location.capturedAt if location else None, origin_created_at=created,
            received_at=datetime.fromisoformat(receipt["acceptedAt"]), status="received", version=1,
            signed_receipt=receipt,
        ).on_conflict_do_nothing(index_elements=[incidents.c.message_id]).returning(incidents.c.id)).scalar_one_or_none()
        if stored is None:
            winner = conn.execute(incident_query).mappings().one_or_none()
            if winner is None:
                raise DeviceAuthError(409, "message_conflict", "Message could not be accepted under this ID.")
            receipt = recover_receipt(winner, digest, current)
            incident_id = winner["id"]
        else:
            outcome = "accepted"
            conn.execute(insert(status_history).values(
                id=uuid4(), incident_id=incident_id, to_status="received", version=1, changed_at=current,
            ))
            conn.execute(insert(audit_logs).values(
                id=uuid4(), realm_id=realm, actor_kind="device", actor_id=gateway_id,
                action="sos_ingest", target_id=incident_id, outcome="accepted", created_at=current,
            ))

    relay = pg_insert(relay_records).values(
        incident_id=incident_id, gateway_device_id=gateway_id, reported_hops=envelope.hopCount,
        first_seen_at=current, last_seen_at=current,
    )
    conn.execute(relay.on_conflict_do_update(
        index_elements=[relay_records.c.incident_id, relay_records.c.gateway_device_id],
        set_={"reported_hops": relay.excluded.reported_hops, "last_seen_at": relay.excluded.last_seen_at},
        where=relay_records.c.last_seen_at <= relay.excluded.last_seen_at,
    ))
    return SyncAccepted(messageId=message_id, outcome=outcome, receipt=Receipt(**receipt))


def ingestion_keys(request: Request):
    keys = request.app.state.ingestion_keys
    if keys is None:
        raise DeviceAuthError(503, "credentials_unavailable", "SOS ingestion is unavailable.")
    return keys


Keys = Annotated[tuple[jwk.JWK, jwk.JWK, str], Depends(ingestion_keys)]


@router.post("/sos", operation_id="submitSos")
def submit_sos(envelope: Envelope, gateway: Gateway, config: Credentials, keys: Keys, db: Database) -> Receipt:
    with db.begin() as conn:
        return ingest(conn, envelope, gateway, config, keys).receipt


@router.post("/sync", operation_id="syncPending")
def sync_pending(batch: Batch, gateway: Gateway, config: Credentials, keys: Keys, db: Database) -> SyncResponse:
    with db.connect() as conn:
        row = conn.execute(select(devices).where(devices.c.id == gateway[0])).mappings().one_or_none()
        verify_gateway(row, gateway, datetime.now(UTC))

    results = []
    sync_recorded = False
    for envelope in batch.items:
        try:
            with db.begin() as conn:
                result = ingest(conn, envelope, gateway, config, keys)
                if not sync_recorded:
                    activity = pg_insert(device_sync_activity).values(
                        device_id=gateway[0], last_sync_at=datetime.now(UTC),
                    )
                    conn.execute(activity.on_conflict_do_update(
                        index_elements=[device_sync_activity.c.device_id],
                        set_={"last_sync_at": activity.excluded.last_sync_at},
                        where=device_sync_activity.c.last_sync_at < activity.excluded.last_sync_at,
                    ))
            sync_recorded = True
        except DeviceAuthError as error:
            if error.status == 401:
                raise
            result = SyncFailure(messageId=UUID(envelope.messageId), outcome="rejected", code=error.code)
        except (OperationalError, DatabaseTimeout):
            result = SyncFailure(messageId=UUID(envelope.messageId), outcome="retry", code="database_unavailable")
        results.append(result)
    return SyncResponse(results=results)
