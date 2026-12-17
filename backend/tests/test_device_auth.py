from concurrent.futures import ThreadPoolExecutor
from contextlib import closing
from datetime import UTC, datetime, timedelta
from http.cookies import SimpleCookie
import json
import os
from secrets import token_urlsafe
from uuid import UUID, uuid4

from alembic import command
from alembic.config import Config
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import ec
from fastapi import Request, Response
from fastapi.testclient import TestClient
import jwt
from jwcrypto import jwk, jwe, jws
import pytest
import rfc8785
from sqlalchemy import insert, select, update

from rescuemesh.database import create_database_engine, database_url
from rescuemesh import device_auth
from rescuemesh.device_auth import API_AUDIENCE, CERT_AUDIENCE, PROOF_AUDIENCE
from rescuemesh.device_credentials import digest, key_id, public_jwk
from rescuemesh.main import app
from rescuemesh.models import device_auth_challenges, devices, enrollment_invites
from rescuemesh.operator_auth import SESSION_COOKIE, issue_session
from rescuemesh.operator_models import LOCAL_ADMIN_ISSUER, operators, users
from rescuemesh import sos
from rescuemesh.sos_models import audit_logs, incidents, relay_records, status_history


@pytest.fixture
def device_api(monkeypatch, tmp_path):
    test_url = os.environ.get("RESCUEMESH_TEST_DATABASE_URL")
    if not test_url:
        pytest.skip("Set RESCUEMESH_TEST_DATABASE_URL to a disposable PostgreSQL database.")
    monkeypatch.setenv("RESCUEMESH_DATABASE_URL", test_url)
    issuer = "https://rescuemesh.test"
    monkeypatch.setenv("RESCUEMESH_DEVICE_ISSUER", issuer)
    monkeypatch.setenv(
        "RESCUEMESH_SOS_ENCRYPTION_EXPIRES_AT",
        (datetime.now(UTC) + timedelta(days=14)).isoformat(),
    )
    signing_key = ec.generate_private_key(ec.SECP256R1())
    for name, key in (
        ("DEVICE_SIGNING", signing_key),
        ("SOS_ENCRYPTION", ec.generate_private_key(ec.SECP256R1())),
        ("RECEIPT_SIGNING", ec.generate_private_key(ec.SECP256R1())),
    ):
        path = tmp_path / f"{name}.pem"
        path.write_bytes(key.private_bytes(
            serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8,
            serialization.NoEncryption(),
        ))
        monkeypatch.setenv(f"RESCUEMESH_{name}_KEY_FILE", str(path))
    config = Config("alembic.ini")
    command.upgrade(config, "head")
    command.check(config)
    engine = create_database_engine(database_url())
    try:
        with TestClient(app) as client:
            yield client, engine, issuer, signing_key.public_key()
    finally:
        engine.dispose()


def new_invite(engine):
    invite, realm = token_urlsafe(32), uuid4()
    with engine.begin() as conn:
        conn.execute(insert(enrollment_invites).values(
            id=uuid4(), token_hash=digest(invite), realm_id=realm,
            expires_at=datetime.now(UTC) + timedelta(hours=1),
        ))
    return invite, str(realm)


def request_challenge(client, purpose, device_id, jwk, invite=None):
    payload = {"purpose": purpose, "deviceId": device_id, "publicKeyJwk": jwk}
    if invite is not None:
        payload["invite"] = invite
    return client.post("/v1/device-auth/challenges", json=payload)


def proof(challenge, device_id, jwk, signing_key, purpose, **overrides):
    claims = {
        "aud": PROOF_AUDIENCE, "sub": device_id, "purpose": purpose,
        "challengeId": challenge["challengeId"], "realmId": challenge["realmId"],
        "nonce": challenge["nonce"], "keyId": key_id(jwk),
    }
    claims.update(overrides)
    return {
        "deviceId": device_id, "challengeId": challenge["challengeId"],
        "proofJws": jwt.encode(claims, signing_key, algorithm="ES256"),
    }


def test_one_tap_enrollment_is_closed_by_default_and_limited_to_the_exercise(device_api, monkeypatch):
    client, _, _, _ = device_api
    path = "/v1/device-auth/enrollment-invite"
    a, b, extra = (str(uuid4()) for _ in range(3))
    for name in ("REALM_ID", "UNTIL", "LIMIT", "ALWAYS_OPEN"):
        monkeypatch.delenv(f"RESCUEMESH_SELF_ENROLL_{name}", raising=False)
    assert client.post(path, json={"deviceId": a}).status_code == 403

    realm = str(uuid4())
    monkeypatch.setenv("RESCUEMESH_SELF_ENROLL_REALM_ID", realm)
    monkeypatch.setenv("RESCUEMESH_SELF_ENROLL_UNTIL", (datetime.now(UTC) + timedelta(minutes=10)).isoformat())
    monkeypatch.setenv("RESCUEMESH_SELF_ENROLL_LIMIT", "2")
    first = client.post(path, json={"deviceId": a})
    assert first.status_code == 201 and first.headers["Cache-Control"] == "no-store"
    retried = client.post(path, json={"deviceId": a})
    second = client.post(path, json={"deviceId": b})
    assert retried.status_code == second.status_code == 201
    assert client.post(path, json={"deviceId": extra}).status_code == 429

    a_key = ec.generate_private_key(ec.SECP256R1())
    a_jwk = public_jwk(a_key.public_key())
    a_code = retried.json()["invitation"]
    assert request_challenge(client, "enroll", b, a_jwk, a_code).status_code == 403
    assert request_challenge(client, "enroll", a, a_jwk, first.json()["invitation"]).status_code == 403
    challenge = request_challenge(client, "enroll", a, a_jwk, a_code)
    assert challenge.status_code == 201 and challenge.json()["realmId"] == realm
    enrolled = client.post("/v1/devices", json=proof(challenge.json(), a, a_jwk, a_key, "enroll"))
    assert enrolled.status_code == 201 and enrolled.json()["realmId"] == realm
    assert client.post(path, json={"deviceId": a}).status_code == 409
    assert request_challenge(client, "enroll", a, a_jwk, a_code).status_code == 403


def test_open_enrollment_shares_realm_and_resets_issuance_limit(device_api, monkeypatch):
    client, _, issuer, server_key = device_api
    realm = str(uuid4())
    monkeypatch.setenv("RESCUEMESH_SELF_ENROLL_REALM_ID", realm)
    monkeypatch.setenv("RESCUEMESH_SELF_ENROLL_ALWAYS_OPEN", "true")
    monkeypatch.setenv("RESCUEMESH_SELF_ENROLL_UNTIL", "2000-01-01T00:00:00+00:00")
    monkeypatch.setenv("RESCUEMESH_SELF_ENROLL_LIMIT", "1")
    monkeypatch.setattr(device_auth, "OPEN_ENROLLMENT_REQUESTS_PER_MINUTE", 2)

    class EnrollmentClock(datetime):
        instant = datetime.now(UTC)

        @classmethod
        def now(cls, tz):
            return cls.instant.astimezone(tz)

    monkeypatch.setattr(device_auth, "datetime", EnrollmentClock)
    path = "/v1/device-auth/enrollment-invite"
    certificates = []
    for _ in range(2):
        device_id = str(uuid4())
        key = ec.generate_private_key(ec.SECP256R1())
        jwk = public_jwk(key.public_key())
        invite = client.post(path, json={"deviceId": device_id})
        assert invite.status_code == 201
        challenge = request_challenge(client, "enroll", device_id, jwk, invite.json()["invitation"])
        assert challenge.status_code == 201 and challenge.json()["realmId"] == realm
        enrolled = client.post("/v1/devices", json=proof(challenge.json(), device_id, jwk, key, "enroll"))
        assert enrolled.status_code == 201
        certificate = jwt.decode(
            enrolled.json()["deviceCertificate"], server_key,
            algorithms=["ES256"], audience=CERT_AUDIENCE, issuer=issuer,
        )
        assert certificate["sub"] == device_id and certificate["realmId"] == realm
        assert certificate["publicKeyJwk"] == jwk
        certificates.append(certificate)

    assert certificates[0]["jti"] != certificates[1]["jti"]
    extra = {"deviceId": str(uuid4())}
    assert client.post(path, json=extra).status_code == 429
    EnrollmentClock.instant += timedelta(minutes=1)
    assert client.post(path, json=extra).status_code == 201


def test_enrollment_and_token_require_live_unused_proof(device_api):
    client, db, issuer, server_key = device_api
    invite, realm = new_invite(db)
    device_id = str(uuid4())
    device_key = ec.generate_private_key(ec.SECP256R1())
    jwk = public_jwk(device_key.public_key())
    challenge_result = request_challenge(client, "enroll", device_id, jwk, invite)
    assert challenge_result.status_code == 201
    challenge = challenge_result.json()
    assert challenge["realmId"] == realm

    wrong_key = ec.generate_private_key(ec.SECP256R1())
    wrong_proof = proof(challenge, device_id, jwk, wrong_key, "enroll")
    assert client.post("/v1/devices", json=wrong_proof).status_code == 401
    wrong_realm = proof(challenge, device_id, jwk, device_key, "enroll", realmId=str(uuid4()))
    assert client.post("/v1/devices", json=wrong_realm).status_code == 401
    correct = proof(challenge, device_id, jwk, device_key, "enroll")
    enrolled = client.post("/v1/devices", json=correct)
    assert enrolled.status_code == 201
    certificate = jwt.decode(
        enrolled.json()["deviceCertificate"], server_key, algorithms=["ES256"],
        audience=CERT_AUDIENCE, issuer=issuer,
    )
    assert certificate["publicKeyJwk"] == jwk
    assert certificate["sub"] == device_id
    assert client.post("/v1/devices", json=correct).status_code == 409
    assert request_challenge(client, "enroll", device_id, jwk, invite).status_code == 403

    expired = request_challenge(client, "token", device_id, jwk).json()
    with db.begin() as conn:
        conn.execute(update(device_auth_challenges).where(
            device_auth_challenges.c.id == UUID(expired["challengeId"])
        ).values(expires_at=datetime.now(UTC) - timedelta(seconds=1)))
    assert client.post("/v1/device-auth/tokens", json=proof(
        expired, device_id, jwk, device_key, "token",
    )).status_code == 401

    challenge = request_challenge(client, "token", device_id, jwk).json()
    correct = proof(challenge, device_id, jwk, device_key, "token")
    issued = client.post("/v1/device-auth/tokens", json=correct)
    assert issued.status_code == 200
    assert 0 < issued.json()["expiresIn"] <= 900
    claims = jwt.decode(
        issued.json()["accessToken"], server_key, algorithms=["ES256"],
        audience=API_AUDIENCE, issuer=issuer,
    )
    assert claims["sub"] == device_id
    assert client.post("/v1/device-auth/tokens", json=correct).status_code == 409
    pending = request_challenge(client, "token", device_id, jwk).json()
    with db.begin() as conn:
        conn.execute(update(devices).where(devices.c.id == UUID(device_id)).values(revoked_at=datetime.now(UTC)))
    assert request_challenge(client, "token", device_id, jwk).status_code == 401
    assert client.post("/v1/device-auth/tokens", json=proof(
        pending, device_id, jwk, device_key, "token",
    )).status_code == 401


def test_concurrent_enrollment_consumes_invitation_once(device_api):
    client, db, _, _ = device_api
    invite, _ = new_invite(db)
    attempts = []
    for _ in range(2):
        key = ec.generate_private_key(ec.SECP256R1())
        jwk = public_jwk(key.public_key())
        device_id = str(uuid4())
        challenge = request_challenge(client, "enroll", device_id, jwk, invite)
        assert challenge.status_code == 201
        attempts.append(proof(challenge.json(), device_id, jwk, key, "enroll"))

    with ThreadPoolExecutor(max_workers=2) as pool:
        results = list(pool.map(lambda body: client.post("/v1/devices", json=body), attempts))
    assert sorted(response.status_code for response in results) == [201, 409]

def enrolled_device(client, db, realm=None):
    if realm is None:
        invite, realm = new_invite(db)
    else:
        invite = token_urlsafe(32)
        with db.begin() as conn:
            conn.execute(insert(enrollment_invites).values(
                id=uuid4(), token_hash=digest(invite), realm_id=UUID(realm),
                expires_at=datetime.now(UTC) + timedelta(hours=1),
            ))
    device_id = str(uuid4())
    key = ec.generate_private_key(ec.SECP256R1())
    public = public_jwk(key.public_key())
    challenge = request_challenge(client, "enroll", device_id, public, invite).json()
    enrolled = client.post("/v1/devices", json=proof(challenge, device_id, public, key, "enroll"))
    assert enrolled.status_code == 201
    token_challenge = request_challenge(client, "token", device_id, public).json()
    token = client.post("/v1/device-auth/tokens", json=proof(token_challenge, device_id, public, key, "token"))
    assert token.status_code == 200
    return key, enrolled.json(), {"Authorization": f"Bearer {token.json()['accessToken']}"}


def sign_envelope(fields, key):
    canonical = rfc8785.dumps({
        name: value for name, value in fields.items() if name not in {"hopCount", "originSignatureJws"}
    })
    signature = jws.JWS(canonical)
    signature.add_signature(jwk.JWK.from_pyca(key), protected={"alg": "ES256"})
    signature.detach_payload()
    return {**fields, "originSignatureJws": signature.serialize(compact=True)}


def sos_envelope(origin_key, origin, *, kind=None, **updates):
    encryption = origin["encryptionPublicJwk"]
    payload = {
        "category": "medical",
        "note": "Synthetic case",
        "location": {
            "latitude": 28.6, "longitude": 77.2, "accuracyM": 10,
            "capturedAt": datetime.now(UTC).isoformat(),
        },
    }
    if kind is not None:
        payload["kind"] = kind
    sealed = jwe.JWE(
        json.dumps(payload).encode(),
        protected={"alg": "ECDH-ES", "enc": "A256GCM", "kid": encryption["kid"]},
    )
    sealed.add_recipient(jwk.JWK(**encryption))
    now = datetime.now(UTC).replace(microsecond=0)
    fields = {
        "protocolVersion": 1, "realmId": origin["realmId"], "messageId": str(uuid4()),
        "originDeviceId": origin["deviceId"], "originKeyId": origin["keyId"],
        "createdAt": now.isoformat(), "expiresAt": (now + timedelta(hours=1)).isoformat(),
        "priority": "urgent", "maxHops": 6, "payloadType": "rescuemesh.sos.v1",
        "ciphertextJwe": sealed.serialize(compact=True), "hopCount": 2, **updates,
    }
    return sign_envelope(fields, origin_key)


def test_two_gateways_receive_one_stable_receipt(device_api, monkeypatch):
    client, db, _, _ = device_api
    origin_key, origin, _ = enrolled_device(client, db)
    _, _, first_gateway = enrolled_device(client, db, origin["realmId"])
    _, _, second_gateway = enrolled_device(client, db, origin["realmId"])
    envelope = sos_envelope(origin_key, origin)
    with ThreadPoolExecutor(max_workers=2) as pool:
        first = pool.submit(client.post, "/v1/sos", json=envelope, headers=first_gateway)
        second = pool.submit(client.post, "/v1/sync", json={"items": [
            {**envelope, "hopCount": 3},
        ]}, headers=second_gateway)
        single, batch = first.result(), second.result()
    assert single.status_code == batch.status_code == 200
    receipt = single.json()
    assert receipt == batch.json()["results"][0]["receipt"]
    _, receipt_key, expected_key_id = app.state.ingestion_keys
    assert receipt["signingKeyId"] == expected_key_id
    verifier = jws.JWS()
    verifier.deserialize(receipt["receiptJws"])
    verifier.verify(
        jwk.JWK.from_json(receipt_key.export_public()), alg="ES256",
        detached_payload=rfc8785.dumps({k: v for k, v in receipt.items() if k != "receiptJws"}),
    )
    with db.connect() as conn:
        incident = conn.execute(select(incidents).where(
            incidents.c.message_id == UUID(envelope["messageId"])
        )).mappings().one()
        assert incident["kind"] == "emergency"
        assert incident["note"] == "Synthetic case"
        assert incident["latitude"] == 28.6
        assert len(conn.execute(select(relay_records).where(
            relay_records.c.incident_id == incident["id"]
        )).all()) == 2
        assert conn.execute(select(status_history.c.to_status).where(
            status_history.c.incident_id == incident["id"]
        )).scalar_one() == "received"
        assert conn.execute(select(audit_logs.c.action).where(
            audit_logs.c.target_id == incident["id"]
        )).scalar_one() == "sos_ingest"

    class AfterEnvelopeExpiry(datetime):
        @classmethod
        def now(cls, tz=None):
            return datetime.fromisoformat(envelope["expiresAt"]) + timedelta(seconds=1)

    monkeypatch.setattr(sos, "datetime", AfterEnvelopeExpiry)
    retry = client.post("/v1/sos", json=envelope, headers=first_gateway)
    assert retry.status_code == 200
    assert retry.json() == receipt


def test_sos_checks_auth_and_batch_items_independently(device_api):
    client, db, _, _ = device_api
    key, origin, gateway = enrolled_device(client, db)
    _, _, other_realm = enrolled_device(client, db)
    envelope = sos_envelope(key, origin)
    tampered = {**envelope, "priority": "normal"}
    conflicting = sign_envelope(tampered, key)
    bad_cipher = sos_envelope(key, origin, ciphertextJwe="invalid")
    now = datetime.now(UTC)
    expired = sos_envelope(
        key, origin, createdAt=(now - timedelta(hours=2)).isoformat(timespec="seconds"),
        expiresAt=(now - timedelta(hours=1)).isoformat(timespec="seconds"),
    )

    assert client.post("/v1/sos", json=envelope).status_code == 401
    assert client.post("/v1/sync", content=b" " * (512 * 1024 + 1), headers=gateway).status_code == 413
    assert client.post("/v1/sos", json=envelope, headers=other_realm).status_code == 403
    assert client.post("/v1/sos", json={
        **envelope, "hopCount": 7,
    }, headers=gateway).status_code == 422
    assert client.post("/v1/sync", json={"items": [envelope, {}]}, headers=gateway).status_code == 422

    response = client.post("/v1/sync", headers=gateway, json={"items": [
        tampered, bad_cipher, expired, envelope, conflicting, envelope,
    ]})
    assert response.status_code == 200
    results = response.json()["results"]
    assert [item["outcome"] for item in results] == [
        "rejected", "rejected", "rejected", "accepted", "rejected", "duplicate",
    ]
    assert [item.get("code") for item in results] == [
        "invalid_origin_signature", "invalid_sos_payload", "invalid_message_lifetime",
        None, "message_conflict", None,
    ]
    assert results[3]["receipt"] == results[5]["receipt"]
    assert client.post("/v1/sos", json=conflicting, headers=gateway).status_code == 409


def test_peer_trust_key_verifies_the_enrolled_device_certificate(device_api):
    client, db, issuer, signing_key = device_api
    _, origin, _ = enrolled_device(client, db)

    response = client.get("/v1/device-auth/peer-trust")
    assert response.status_code == 200
    expected = public_jwk(signing_key)
    assert response.json() == {
        "issuer": issuer,
        "signingPublicJwk": {**expected, "kid": key_id(expected)},
    }
    key = jwt.PyJWK(response.json()["signingPublicJwk"], algorithm="ES256").key
    claims = jwt.decode(origin["deviceCertificate"], key, algorithms=["ES256"],
                        audience=CERT_AUDIENCE, issuer=issuer)
    assert claims["sub"] == origin["deviceId"]


def test_origin_can_upload_its_queued_sos_and_retry_without_a_relay(device_api):
    client, db, _, _ = device_api
    key, origin, headers = enrolled_device(client, db)
    envelope = sos_envelope(key, origin, hopCount=0)

    first = client.post("/v1/sos", json=envelope, headers=headers)
    retry = client.post("/v1/sos", json=envelope, headers=headers)
    assert first.status_code == retry.status_code == 200
    assert first.json() == retry.json()

    status = client.get(f"/v1/devices/me/sos/{envelope['messageId']}", headers=headers)
    assert status.status_code == 200
    assert status.json()["status"] == "received"
    assert status.json()["receipt"] == first.json()


def test_origin_status_requires_message_ownership(device_api):
    client, db, _, _ = device_api
    key, origin, origin_headers = enrolled_device(client, db)
    _, _, relay_headers = enrolled_device(client, db, origin["realmId"])
    _, _, foreign_headers = enrolled_device(client, db)
    envelope = sos_envelope(key, origin)
    upload = client.post("/v1/sos", json=envelope, headers=relay_headers)
    assert upload.status_code == 200
    path = f"/v1/devices/me/sos/{envelope['messageId']}"
    assert client.get(path).status_code == 401
    assert client.get(path, headers=relay_headers).status_code == 404
    assert client.get(path, headers=foreign_headers).status_code == 404

    status = client.get(path, headers=origin_headers)
    assert status.status_code == 200
    assert status.headers["Cache-Control"] == "no-store"
    assert status.json() == {
        "messageId": envelope["messageId"], "status": "received", "version": 1, "receipt": upload.json(),
    }
    with db.begin() as conn:
        conn.execute(update(incidents).where(
            incidents.c.message_id == UUID(envelope["messageId"]),
        ).values(status="acknowledged", version=2))
    updated = client.get(path, headers=origin_headers)
    assert updated.json() == {
        "messageId": envelope["messageId"], "status": "acknowledged", "version": 2, "receipt": upload.json(),
    }


def test_synced_sos_is_visible_to_admin_and_acknowledgement_reaches_origin(device_api):
    device, db, _, _ = device_api
    origin_key, origin, origin_headers = enrolled_device(device, db)
    _, gateway, gateway_headers = enrolled_device(device, db, origin["realmId"])
    envelope = sos_envelope(origin_key, origin, kind="drill")
    realm = UUID(origin["realmId"])
    user_id = uuid4()
    with db.begin() as conn:
        conn.execute(insert(users).values(id=user_id, issuer=LOCAL_ADMIN_ISSUER, subject=str(user_id)))
        conn.execute(insert(operators).values(user_id=user_id, realm_id=realm, role="admin"))
        session = Response()
        issue_session(conn, Request({"type": "http", "headers": []}), session, user_id, datetime.now(UTC))
    token = SimpleCookie(session.headers["set-cookie"])[SESSION_COOKIE].value
    with closing(TestClient(app, base_url="https://app.example.test")) as admin:
        admin.cookies.set(SESSION_COOKIE, token, domain="app.example.test", path="/")
        empty = admin.get("/v1/incidents")
        assert empty.status_code == 200
        assert empty.json()["items"] == []
        devices_response = admin.get("/v1/devices/overview")
        assert devices_response.status_code == 200
        before_sync = devices_response.json()
        assert (before_sync["total"], before_sync["active"], before_sync["inactive"]) == (2, 2, 0)
        assert all(item["lastSeenAt"] is None and item["lastSyncAt"] is None for item in before_sync["items"])

        upload = device.post("/v1/sync", json={"items": [envelope]}, headers=gateway_headers)
        assert upload.status_code == 200
        receipt = upload.json()["results"][0]["receipt"]
        retried = device.post("/v1/sync", json={"items": [envelope]}, headers=gateway_headers)
        assert retried.status_code == 200
        assert retried.json()["results"][0]["receipt"] == receipt
        listing = admin.get("/v1/incidents")
        assert listing.status_code == 200
        item, = listing.json()["items"]
        assert item["messageId"] == envelope["messageId"]
        assert item["kind"] == "drill"
        assert item["id"] == receipt["incidentId"]
        assert item["status"] == "received"
        assert item["priority"] == "urgent"
        assert item["reportedHops"] == envelope["hopCount"]
        assert item["location"]["latitude"] == 28.6
        assert admin.get("/v1/incidents/summary").json()["received"] == 1

        synced_devices = admin.get("/v1/devices/overview")
        assert synced_devices.status_code == 200
        overview = {item["id"]: item for item in synced_devices.json()["items"]}
        assert overview[gateway["deviceId"]]["lastSeenAt"] is not None
        assert overview[gateway["deviceId"]]["lastSyncAt"] is not None
        assert overview[gateway["deviceId"]]["reportedHops"] == envelope["hopCount"]
        assert overview[origin["deviceId"]]["lastSeenAt"] is None
        assert overview[origin["deviceId"]]["lastSyncAt"] is None

        detail_path = f"/v1/incidents/{item['id']}"
        csrf = admin.get("/v1/operators/me").json()["csrfToken"]
        update_response = admin.patch(
            f"{detail_path}/status",
            headers={"X-CSRF-Token": csrf},
            json={"status": "acknowledged", "expectedVersion": item["version"]},
        )
        assert update_response.status_code == 200
        assert admin.get(detail_path).json()["incident"]["status"] == "acknowledged"
        assert admin.get("/v1/incidents/summary").json()["acknowledged"] == 1
        origin_status = device.get(f"/v1/devices/me/sos/{envelope['messageId']}", headers=origin_headers)
        assert origin_status.status_code == 200
        assert origin_status.json() == {
            "messageId": envelope["messageId"], "status": "acknowledged", "version": 2, "receipt": receipt,
        }
        for status, version, expected in (
            ("in_progress", 1, 409),
            ("in_progress", 2, 200),
            ("resolved", 3, 200),
        ):
            response = admin.patch(
                f"{detail_path}/status",
                headers={"X-CSRF-Token": csrf},
                json={"status": status, "expectedVersion": version},
            )
            assert response.status_code == expected
        assert admin.get("/v1/incidents/summary").json()["resolved"] == 1

    with closing(TestClient(app, base_url="https://app.example.test")) as reopened:
        reopened.cookies.set(SESSION_COOKIE, token, domain="app.example.test", path="/")
        detail = reopened.get(detail_path).json()
        assert detail["incident"]["version"] == 4
        assert [entry["to"] for entry in detail["history"]] == [
            "received", "acknowledged", "in_progress", "resolved",
        ]

    with db.connect() as conn:
        persisted = conn.execute(select(incidents.c.status, incidents.c.version).where(
            incidents.c.message_id == UUID(envelope["messageId"]),
        )).one()
        assert persisted == ("resolved", 4)
        actions = conn.execute(select(audit_logs.c.action).where(
            audit_logs.c.target_id == UUID(receipt["incidentId"]),
            audit_logs.c.actor_id == user_id,
        )).scalars().all()
        assert actions == ["incident_status_update"] * 3
