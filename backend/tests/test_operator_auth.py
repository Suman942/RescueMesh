import base64
from concurrent.futures import ThreadPoolExecutor
from contextlib import closing
from datetime import UTC, datetime, timedelta
from hashlib import sha256
import json
import os
from urllib.parse import parse_qs, urlsplit
from uuid import UUID, uuid4

from alembic import command
from alembic.config import Config
from cryptography.hazmat.primitives.asymmetric import rsa
from fastapi.testclient import TestClient
import httpx
import jwt
import pytest
from sqlalchemy import delete, insert, select, update

from rescuemesh.admin_invite import provision_admin_invite
from rescuemesh.database import create_database_engine, database_url
from rescuemesh.device_auth import DeviceAuthError
from rescuemesh.device_credentials import base64url, digest
from rescuemesh.main import app
from rescuemesh.models import devices
from rescuemesh.operator_auth import LOGIN_COOKIE, SESSION_COOKIE, OperatorSession
from rescuemesh.operator_models import (
    INVITED_ADMIN_ISSUER, LOCAL_ADMIN_EMAIL, LOCAL_ADMIN_ISSUER, local_admin_credentials, local_admin_invites, login_states,
    operator_sessions, operators, users,
)
from rescuemesh.provision_local_admin import bootstrap_from_environment
from rescuemesh.sos_models import audit_logs, incidents, relay_records, status_history


@pytest.fixture
def operator_api(monkeypatch):
    test_url = os.environ.get("RESCUEMESH_TEST_DATABASE_URL")
    if not test_url:
        pytest.skip("Set RESCUEMESH_TEST_DATABASE_URL to a disposable PostgreSQL database.")
    monkeypatch.setenv("RESCUEMESH_DATABASE_URL", test_url)
    settings = {
        "ISSUER": "https://idp.example.test",
        "AUTHORIZATION_URL": "https://idp.example.test/authorize",
        "TOKEN_URL": "https://idp.example.test/token",
        "JWKS_URL": "https://idp.example.test/jwks",
        "CLIENT_ID": "rescuemesh",
        "CLIENT_SECRET": "fixture+secret:",
        "CALLBACK_URL": "https://app.example.test/auth/callback",
    }
    for key, value in settings.items():
        monkeypatch.setenv(f"RESCUEMESH_OIDC_{key}", value)
    config = Config("alembic.ini")
    command.upgrade(config, "head")
    command.check(config)
    engine = create_database_engine(database_url())
    private_key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
    provider_jwk = json.loads(jwt.algorithms.RSAAlgorithm.to_jwk(private_key.public_key()))
    provider_jwk.update(kid="fixture-key", use="sig", alg="RS256")
    codes = {}

    def provider(request):
        if request.url.path == "/jwks":
            return httpx.Response(200, json={"keys": [provider_jwk]})
        assert str(request.url) == settings["TOKEN_URL"]
        assert request.method == "POST"
        credentials = base64.b64encode(b"rescuemesh:fixture%2Bsecret%3A").decode()
        assert request.headers["Authorization"] == f"Basic {credentials}"
        form = parse_qs(request.content.decode())
        claims, challenge = codes.pop(form["code"][0])
        assert form["grant_type"] == ["authorization_code"]
        assert form["redirect_uri"] == [settings["CALLBACK_URL"]]
        actual_challenge = base64url(sha256(form["code_verifier"][0].encode()).digest())
        assert actual_challenge == challenge
        token = jwt.encode(claims, private_key, algorithm="RS256", headers={"kid": "fixture-key"})
        return httpx.Response(200, json={"id_token": token})

    try:
        with (
            TestClient(app, base_url="https://app.example.test", follow_redirects=False) as client,
            httpx.Client(transport=httpx.MockTransport(provider)) as http,
        ):
            app.state.oidc_http = http
            yield client, engine, settings, codes
    finally:
        engine.dispose()


def provision(db, issuer, role="operator"):
    user_id, realm, subject = uuid4(), uuid4(), str(uuid4())
    with db.begin() as conn:
        conn.execute(insert(users).values(id=user_id, issuer=issuer, subject=subject))
        conn.execute(insert(operators).values(user_id=user_id, realm_id=realm, role=role))
    return user_id, realm, subject


def test_local_admin_must_replace_temporary_password_before_receiving_session(operator_api, monkeypatch):
    client, db, _, _ = operator_api
    monkeypatch.setattr(app.state, "operator_oidc", None)
    realm = uuid4()
    temporary = "fixture-temporary-password"
    replacement = "fixture-replacement-password"
    monkeypatch.setenv("RESCUEMESH_LOCAL_ADMIN_SETUP_PASSWORD", temporary)
    monkeypatch.setenv("RESCUEMESH_SELF_ENROLL_REALM_ID", str(realm))
    bootstrap_from_environment()
    with db.connect() as conn:
        user_id = conn.execute(select(users.c.id).join(operators).where(
            users.c.issuer == LOCAL_ADMIN_ISSUER, users.c.subject == LOCAL_ADMIN_EMAIL,
            operators.c.realm_id == realm,
        )).scalar_one()

    def sign_in(password, **extra):
        return client.post("/auth/local/login", headers={"X-RescueMesh-Login": "1"}, json={
            "email": LOCAL_ADMIN_EMAIL, "password": password, **extra,
        })

    try:
        assert client.get("/auth/status").json() == {"configured": False, "localConfigured": True}
        assert sign_in("admin").status_code == 401
        assert sign_in(temporary).status_code == 428
        assert SESSION_COOKIE not in client.cookies
        assert client.get("/v1/incidents").status_code == 401
        assert sign_in(temporary, newPassword=replacement).status_code == 204
        profile = client.get("/v1/operators/me").json()
        assert profile["realmId"] == str(realm)
        assert profile["role"] == "admin"
        expected = seed_incidents(db, realm, datetime.now(UTC), records=[
            ("medical", "urgent", "received", None),
            ("medical", "urgent", "received", None),
        ])
        first = client.get("/v1/incidents", params={"limit": 1})
        assert first.status_code == 200
        first_page = first.json()
        second = client.get("/v1/incidents", params={"limit": 1, "cursor": first_page["nextCursor"]})
        assert second.status_code == 200
        assert [first_page["items"][0]["id"], second.json()["items"][0]["id"]] == sorted(
            expected, reverse=True,
        )
        assert "nextCursor" not in second.json()
        assert client.post("/auth/logout", headers={"X-CSRF-Token": profile["csrfToken"]}).status_code == 204
        monkeypatch.setenv("RESCUEMESH_LOCAL_ADMIN_SETUP_PASSWORD", "different-fixture-setup-password")
        bootstrap_from_environment()
        assert sign_in("different-fixture-setup-password").status_code == 401
        assert sign_in(temporary).status_code == 401
        assert sign_in(replacement).status_code == 204
    finally:
        with db.begin() as conn:
            conn.execute(delete(operator_sessions).where(operator_sessions.c.user_id == user_id))
            conn.execute(delete(local_admin_credentials).where(local_admin_credentials.c.user_id == user_id))
            conn.execute(delete(operators).where(operators.c.user_id == user_id))
            conn.execute(delete(users).where(users.c.id == user_id))


@pytest.fixture
def invited_admin(operator_api):
    _, db, _, _ = operator_api
    email = f"admin-{uuid4().hex}@example.test"
    password = uuid4().hex
    try:
        yield email, password
    finally:
        with db.begin() as conn:
            user_id = conn.execute(select(users.c.id).where(
                users.c.issuer == INVITED_ADMIN_ISSUER, users.c.subject == email,
            )).scalar_one_or_none()
            if user_id is not None:
                conn.execute(delete(operator_sessions).where(operator_sessions.c.user_id == user_id))
                conn.execute(delete(local_admin_credentials).where(local_admin_credentials.c.user_id == user_id))
                conn.execute(delete(operators).where(operators.c.user_id == user_id))
                conn.execute(delete(users).where(users.c.id == user_id))
            conn.execute(delete(local_admin_invites).where(local_admin_invites.c.code_digest == digest(password)))


def test_invited_admin_registration_binds_email_realm_and_consumes_once(operator_api, invited_admin, monkeypatch):
    client, db, _, _ = operator_api
    email, password = invited_admin
    realm = uuid4()
    headers = {"Origin": "https://app.example.test", "X-RescueMesh-Login": "1"}
    payload = {"email": email.upper(), "password": password}
    path = "/auth/local/register"

    assert client.post(path, json=payload, headers=headers).status_code == 404
    monkeypatch.setattr(app.state, "local_admin_registration_enabled", True)
    assert not client.get("/auth/status").json().get("localAdminRegistrationEnabled")
    with db.begin() as conn:
        provision_admin_invite(conn, digest(password), email, realm, datetime.now(UTC) + timedelta(minutes=10))
    assert client.get("/auth/status").json()["localAdminRegistrationEnabled"] is True
    bad_email = client.post(path, json={**payload, "email": "unbound@example.test"}, headers=headers)
    assert bad_email.status_code == 403
    wrong_password = client.post(path, json={**payload, "password": uuid4().hex}, headers=headers)
    assert wrong_password.status_code == 403
    assert client.cookies.get(SESSION_COOKIE) is None

    with ThreadPoolExecutor(max_workers=2) as pool:
        results = list(pool.map(lambda _: client.post(path, json=payload, headers=headers), range(2)))
    assert sorted(response.status_code for response in results) == [204, 403]
    assert not client.get("/auth/status").json().get("localAdminRegistrationEnabled")
    with closing(TestClient(app, base_url="https://app.example.test", follow_redirects=False)) as replay:
        assert replay.post(path, json=payload, headers=headers).status_code == 403
        assert replay.cookies.get(SESSION_COOKIE) is None

    profile = client.get("/v1/operators/me").json()
    assert profile["role"] == "admin"
    assert profile["realmId"] == str(realm)
    with db.connect() as conn:
        issuer, subject = conn.execute(select(users.c.issuer, users.c.subject).where(
            users.c.issuer == INVITED_ADMIN_ISSUER, users.c.subject == email,
        )).one()
    assert (issuer, subject) == (INVITED_ADMIN_ISSUER, email)

    incident_id, = seed_incidents(db, realm, datetime.now(UTC), records=[
        ("medical", "urgent", "received", None),
    ])
    foreign_id, = seed_incidents(db, uuid4(), datetime.now(UTC), records=[
        ("medical", "urgent", "received", None),
    ])
    assert client.get(f"/v1/incidents/{incident_id}").status_code == 200
    assert client.get(f"/v1/incidents/{foreign_id}").status_code == 404
    assert client.get("/v1/demo/incidents").status_code == 403
    assert client.post("/auth/logout", headers={**headers, "X-CSRF-Token": profile["csrfToken"]}).status_code == 204
    assert client.get(f"/v1/incidents/{incident_id}").status_code == 401
    assert client.post("/auth/local/login", headers=headers, json={
        "email": email, "password": password,
    }).status_code == 204
    assert client.get("/v1/operators/me").json()["userId"] == profile["userId"]


def login_request(client, settings, codes, subject, **overrides):
    login = client.get("/auth/login")
    assert login.status_code == 302
    assert "Secure" in login.headers["Set-Cookie"]
    query = parse_qs(urlsplit(login.headers["Location"]).query)
    assert query["scope"] == ["openid"]
    assert query["code_challenge_method"] == ["S256"]
    assert query["redirect_uri"] == [settings["CALLBACK_URL"]]
    code = uuid4().hex
    now = datetime.now(UTC)
    claims = {
        "iss": settings["ISSUER"], "sub": subject, "aud": settings["CLIENT_ID"],
        "iat": now, "exp": now + timedelta(minutes=2), "nonce": query["nonce"][0],
        **overrides,
    }
    codes[code] = claims, query["code_challenge"][0]
    return {"code": code, "state": query["state"][0]}


def test_operator_login_session_and_realm(operator_api):
    client, db, settings, codes = operator_api
    user_id, realm, subject = provision(db, settings["ISSUER"])
    assert client.get("/v1/operators/me").status_code == 401

    params = login_request(client, settings, codes, subject)
    browser = client.cookies.get(LOGIN_COOKIE)
    callback = client.get("/auth/callback", params=params)
    assert callback.status_code == 302
    assert callback.headers["Location"] == "/"
    session_cookie = callback.headers.get_list("set-cookie")[0]
    assert all(flag in session_cookie for flag in ("Secure", "HttpOnly", "SameSite=lax"))
    with db.connect() as conn:
        assert conn.execute(select(login_states.c.state_hash).where(
            login_states.c.state_hash == digest(params["state"])
        )).scalar_one_or_none() is None
    client.cookies.set(LOGIN_COOKIE, browser, domain="app.example.test", path="/")
    assert client.get("/auth/callback", params=params).status_code == 400

    response = client.get("/v1/operators/me")
    assert response.status_code == 200
    assert response.headers["cache-control"] == "no-store"
    profile = response.json()
    assert profile["userId"] == str(user_id)
    assert profile["realmId"] == str(realm)
    assert profile["role"] == "operator"
    csrf = profile["csrfToken"]
    with db.connect() as conn:
        state = conn.execute(select(operator_sessions).where(
            operator_sessions.c.token_hash == digest(client.cookies.get(SESSION_COOKIE))
        )).mappings().one()
    assert state["csrf_token_hash"] == digest(csrf)
    session = OperatorSession(user_id, realm, "operator", csrf, state["csrf_token_hash"])
    session.require_realm(realm)
    session.require_write(csrf)
    with pytest.raises(DeviceAuthError, match="Operator access") as error:
        session.require_realm(uuid4())
    assert error.value.status == 403
    with pytest.raises(DeviceAuthError):
        session.require_write("wrong")
    with pytest.raises(DeviceAuthError):
        OperatorSession(user_id, realm, "viewer", csrf, state["csrf_token_hash"]).require_write(csrf)

    with db.begin() as conn:
        conn.execute(update(operators).where(operators.c.user_id == user_id).values(role="viewer"))
    assert client.get("/v1/operators/me").json()["role"] == "viewer"
    with db.begin() as conn:
        conn.execute(update(users).where(users.c.id == user_id).values(disabled_at=datetime.now(UTC)))
    assert client.get("/v1/operators/me").status_code == 401


def test_operator_logout_revokes_viewer_session_and_requires_csrf(operator_api):
    client, db, settings, codes = operator_api
    _, _, subject = provision(db, settings["ISSUER"], role="viewer")
    assert client.get("/auth/status").json() == {"configured": True}
    params = login_request(client, settings, codes, subject)
    assert client.get("/auth/callback", params=params).status_code == 302
    token = client.cookies.get(SESSION_COOKIE)
    csrf = client.get("/v1/operators/me").json()["csrfToken"]

    assert client.post("/auth/logout").status_code == 403
    assert client.get("/v1/operators/me").status_code == 200
    response = client.post("/auth/logout", headers={"X-CSRF-Token": csrf})
    assert response.status_code == 204
    assert "Max-Age=0" in response.headers["set-cookie"]
    client.cookies.set(SESSION_COOKIE, token, domain="app.example.test", path="/")
    assert client.get("/v1/operators/me").status_code == 401


def test_operator_rejects_wrong_browser_and_unprovisioned_identity(operator_api):
    client, db, settings, codes = operator_api
    _, _, subject = provision(db, settings["ISSUER"])
    params = login_request(client, settings, codes, subject)
    browser = client.cookies.get(LOGIN_COOKIE)
    client.cookies.clear()
    assert client.get("/auth/callback", params=params).status_code == 400
    assert params["code"] in codes
    client.cookies.set(LOGIN_COOKIE, browser, domain="app.example.test", path="/")
    assert client.get("/auth/callback", params=params).status_code == 302

    params = login_request(client, settings, codes, str(uuid4()))
    assert client.get("/auth/callback", params=params).status_code == 403


@pytest.mark.parametrize("overrides", [
    {"nonce": "wrong"},
    {"aud": "other-client"},
    {"iss": "https://other.example.test"},
])
def test_operator_rejects_invalid_id_token(operator_api, overrides):
    client, db, settings, codes = operator_api
    _, _, subject = provision(db, settings["ISSUER"])
    params = login_request(client, settings, codes, subject, **overrides)
    assert client.get("/auth/callback", params=params).status_code == 400
    assert client.get("/v1/operators/me").status_code == 401


def test_operator_rejects_expired_login_and_session(operator_api):
    client, db, settings, codes = operator_api
    user_id, _, subject = provision(db, settings["ISSUER"])
    params = login_request(client, settings, codes, subject)
    expired = datetime.now(UTC) - timedelta(minutes=1)
    with db.begin() as conn:
        conn.execute(update(login_states).where(
            login_states.c.state_hash == digest(params["state"])
        ).values(expires_at=expired))
    assert client.get("/auth/callback", params=params).status_code == 400
    assert params["code"] in codes

    params = login_request(client, settings, codes, subject)
    assert client.get("/auth/callback", params=params).status_code == 302
    with db.begin() as conn:
        conn.execute(update(operator_sessions).where(
            operator_sessions.c.user_id == user_id
        ).values(expires_at=expired))
    assert client.get("/v1/operators/me").status_code == 401


def seed_incidents(db, realm, timestamp, *, records):
    created = []
    with db.begin() as conn:
        device_id = uuid4()
        conn.execute(insert(devices).values(
            id=device_id, realm_id=realm, key_id=uuid4().hex, public_key="fixture",
            cert_expires_at=timestamp + timedelta(days=1),
        ))
        for category, priority, status, location in records:
            incident_id = uuid4()
            fields = {}
            if location:
                latitude, longitude = location
                fields = {
                    "latitude": latitude, "longitude": longitude,
                    "accuracy_m": 10, "captured_at": timestamp,
                }
            conn.execute(insert(incidents).values(
                id=incident_id, message_id=uuid4(), digest="1" * 64, realm_id=realm,
                origin_device_id=device_id, category=category, priority=priority, status=status,
                note="Synthetic medical note", version=1, origin_created_at=timestamp,
                received_at=timestamp, signed_receipt={}, **fields,
            ))
            conn.execute(insert(status_history).values(
                id=uuid4(), incident_id=incident_id, to_status=status, version=1, changed_at=timestamp,
            ))
            conn.execute(insert(relay_records).values(
                incident_id=incident_id, gateway_device_id=device_id, reported_hops=2,
                first_seen_at=timestamp, last_seen_at=timestamp,
            ))
            created.append(str(incident_id))
    return created


def test_incident_reads_filter_and_revalidate_in_current_realm(operator_api):
    client, db, settings, codes = operator_api
    _, realm, subject = provision(db, settings["ISSUER"], role="admin")
    _, other_realm, _ = provision(db, settings["ISSUER"])
    now = datetime.now(UTC)
    medical, supplies, missing_location = seed_incidents(db, realm, now, records=[
        ("medical", "urgent", "received", (28.6, 77.2)),
        ("supplies", "normal", "in_progress", (26, 88)),
        ("medical", "urgent", "acknowledged", None),
    ])
    foreign, = seed_incidents(db, other_realm, now, records=[
        ("medical", "urgent", "received", (28.6, 77.2)),
    ])
    assert client.get("/v1/incidents").status_code == 401
    params = login_request(client, settings, codes, subject)
    assert client.get("/auth/callback", params=params).status_code == 302

    filters = {"category": "medical", "priority": "urgent", "bbox": "77,28,78,29"}
    scoped = client.get("/v1/incidents", params=filters)
    assert scoped.status_code == 200
    item, = scoped.json()["items"]
    assert item["id"] == medical
    assert item["location"]["longitude"] == 77.2
    assert item["reportedHops"] == 2
    assert "note" not in item
    assert "nextCursor" not in scoped.json()
    assert client.get("/v1/incidents", params={
        "since": (now + timedelta(seconds=1)).isoformat(),
    }).json()["items"] == []
    assert client.get("/v1/incidents", params={"bbox": "170,5,-170,10"}).status_code == 400
    assert client.get("/v1/incidents/summary", params={"bbox": "NaN,-5,170,10"}).status_code == 400
    assert client.get("/v1/incidents", params={"limit": 101}).status_code == 422

    detail = client.get(f"/v1/incidents/{medical}")
    assert detail.status_code == 200
    assert detail.json()["incident"]["note"] == "Synthetic medical note"
    assert detail.json()["history"][0]["to"] == "received"
    assert "from" not in detail.json()["history"][0]
    assert client.get(f"/v1/incidents/{foreign}").status_code == 404
    assert "location" not in client.get(f"/v1/incidents/{missing_location}").json()["incident"]

    summary = client.get("/v1/incidents/summary")
    assert summary.json() == {"received": 1, "acknowledged": 1, "inProgress": 1, "resolved": 0, "dismissed": 0}
    filtered = client.get("/v1/incidents/summary", params={
        **filters, "status": "received",
    })
    assert filtered.json()["received"] == 1
    assert filtered.json()["acknowledged"] == 0
    for path, query, etag in (
        ("/v1/incidents", filters, scoped.headers["ETag"]),
        ("/v1/incidents/summary", None, summary.headers["ETag"]),
    ):
        unchanged = client.get(path, params=query, headers={"If-None-Match": f'"other", W/{etag}'})
        assert unchanged.status_code == 304
        assert unchanged.content == b""
        assert unchanged.headers["ETag"] == etag
        assert unchanged.headers["Cache-Control"] == "private, no-store"
        assert unchanged.headers["Vary"] == "Cookie"
    seed_incidents(db, realm, now, records=[("medical", "urgent", "received", (28.6, 77.2))])
    changed = client.get("/v1/incidents", params=filters, headers={"If-None-Match": scoped.headers["ETag"]})
    assert changed.status_code == 200
    assert len(changed.json()["items"]) == 2
    assert changed.headers["ETag"] != scoped.headers["ETag"]


def test_incident_cursor_is_stable_and_bound_to_filters_and_realm(operator_api):
    client, db, settings, codes = operator_api
    _, realm, subject = provision(db, settings["ISSUER"], role="admin")
    _, other_realm, other_subject = provision(db, settings["ISSUER"], role="admin")
    now = datetime.now(UTC)
    expected = seed_incidents(db, realm, now, records=[
        ("medical", "urgent", "received", None),
        ("medical", "urgent", "received", None),
        ("medical", "urgent", "received", None),
    ])
    seed_incidents(db, other_realm, now, records=[("medical", "urgent", "received", None)])
    assert client.get("/auth/callback", params=login_request(client, settings, codes, subject)).status_code == 302

    filters = {"category": "medical", "limit": 1}
    first = client.get("/v1/incidents", params=filters)
    assert first.status_code == 200
    first_cursor = first.json()["nextCursor"]
    assert client.get("/v1/incidents", params=filters).json()["nextCursor"] == first_cursor
    seen = [first.json()["items"][0]["id"]]
    result = first.json()
    while "nextCursor" in result:
        page = client.get("/v1/incidents", params={**filters, "cursor": result["nextCursor"]})
        assert page.status_code == 200
        result = page.json()
        seen.append(result["items"][0]["id"])
        assert len(seen) <= len(expected)
    assert seen == sorted(expected, reverse=True)
    assert client.get("/v1/incidents", params={"cursor": first_cursor}).status_code == 400
    assert client.get("/v1/incidents", params={**filters, "cursor": first_cursor + "A"}).status_code == 400

    other = login_request(client, settings, codes, other_subject)
    assert client.get("/auth/callback", params=other).status_code == 302
    assert client.get("/v1/incidents", params={**filters, "cursor": first_cursor}).status_code == 400


def test_operator_status_updates_are_scoped_versioned_and_audited(operator_api):
    client, db, settings, codes = operator_api
    user_id, realm, subject = provision(db, settings["ISSUER"], role="admin")
    _, other_realm, _ = provision(db, settings["ISSUER"])
    now = datetime.now(UTC)
    incident_id, = seed_incidents(db, realm, now, records=[("medical", "urgent", "received", None)])
    foreign_id, = seed_incidents(db, other_realm, now, records=[("medical", "urgent", "received", None)])
    path = f"/v1/incidents/{incident_id}/status"
    ack = {"status": "acknowledged", "expectedVersion": 1}
    assert client.patch(path, json=ack).status_code == 401
    params = login_request(client, settings, codes, subject)
    assert client.get("/auth/callback", params=params).status_code == 302
    csrf = client.get("/v1/operators/me").json()["csrfToken"]
    headers = {"X-CSRF-Token": csrf}
    assert client.get("/v1/demo/incidents").status_code == 403
    assert client.patch("/v1/demo/incidents/demo-sos-1/status", json=ack, headers=headers).status_code == 403
    assert client.post("/v1/demo/reset", headers=headers).status_code == 403
    assert client.patch(path, json=ack).status_code == 403
    assert client.patch(path, json=ack, headers={"X-CSRF-Token": "a" * 64}).status_code == 403
    assert client.patch(f"/v1/incidents/{foreign_id}/status", json=ack, headers=headers).status_code == 404
    assert client.patch(path, json={"status": "resolved", "expectedVersion": 1}, headers=headers).status_code == 422

    with ThreadPoolExecutor(max_workers=2) as pool:
        responses = list(pool.map(lambda _: client.patch(path, json=ack, headers=headers), range(2)))
    assert sorted(response.status_code for response in responses) == [200, 409]
    accepted = next(response for response in responses if response.status_code == 200)
    changed = accepted.json()
    assert changed["incident"]["status"] == "acknowledged"
    assert changed["incident"]["version"] == 2
    assert [(event.get("from"), event["to"], event["version"]) for event in changed["history"]] == [
        (None, "received", 1), ("received", "acknowledged", 2),
    ]
    assert client.get(f"/v1/incidents/{incident_id}").json() == changed

    with db.begin() as conn:
        history = conn.execute(select(status_history).where(
            status_history.c.incident_id == UUID(incident_id)
        ).order_by(status_history.c.version)).mappings().all()
        audits = conn.execute(select(audit_logs).where(
            audit_logs.c.target_id == UUID(incident_id)
        )).mappings().all()
        assert [event["actor_user_id"] for event in history] == [None, user_id]
        assert len(audits) == 1
        assert audits[0]["actor_id"] == user_id
        assert audits[0]["realm_id"] == realm
        assert audits[0]["action"] == "incident_status_update"
        conn.execute(update(operators).where(operators.c.user_id == user_id).values(role="viewer"))
    work = {"status": "in_progress", "expectedVersion": 2}
    assert client.patch(path, json=work, headers=headers).status_code == 403
    with db.begin() as conn:
        conn.execute(update(operators).where(operators.c.user_id == user_id).values(role="admin"))
    assert client.patch(path, json=work, headers=headers).status_code == 200
    resolved = client.patch(path, json={"status": "resolved", "expectedVersion": 3}, headers=headers)
    assert resolved.json()["incident"]["status"] == "resolved"
    assert client.patch(path, json={"status": "dismissed", "expectedVersion": 4}, headers=headers).status_code == 422


@pytest.mark.parametrize("role", ["operator", "viewer"])
def test_non_admin_cannot_access_production_dashboard(operator_api, role):
    client, db, settings, codes = operator_api
    _, realm, subject = provision(db, settings["ISSUER"], role=role)
    incident_id, = seed_incidents(db, realm, datetime.now(UTC), records=[
        ("medical", "urgent", "received", None),
    ])
    paths = ("/v1/devices/overview", "/v1/incidents", "/v1/incidents/summary", f"/v1/incidents/{incident_id}")
    for path in paths:
        assert client.get(path).status_code == 401

    params = login_request(client, settings, codes, subject)
    assert client.get("/auth/callback", params=params).status_code == 302
    profile = client.get("/v1/operators/me").json()
    assert profile["role"] == role
    for path in paths:
        assert client.get(path).status_code == 403
    response = client.patch(
        f"/v1/incidents/{incident_id}/status",
        headers={"X-CSRF-Token": profile["csrfToken"]},
        json={"status": "acknowledged", "expectedVersion": 1},
    )
    assert response.status_code == 403


def test_device_overview_counts_full_admin_realm_and_bounds_items(operator_api):
    client, db, settings, codes = operator_api
    _, realm, subject = provision(db, settings["ISSUER"], role="admin")
    _, other_realm, _ = provision(db, settings["ISSUER"], role="admin")
    now = datetime.now(UTC)
    rows = [
        {
            "id": uuid4(),
            "realm_id": realm,
            "key_id": uuid4().hex,
            "public_key": "fixture",
            "enrolled_at": now - timedelta(minutes=index + 1),
            "cert_expires_at": now + timedelta(days=1),
            "revoked_at": None,
        }
        for index in range(102)
    ]
    rows[0]["cert_expires_at"] = now - timedelta(seconds=1)
    rows[1]["revoked_at"] = now - timedelta(seconds=1)
    foreign = {**rows[2], "id": uuid4(), "realm_id": other_realm}
    with db.begin() as conn:
        conn.execute(insert(devices), [*rows, foreign])

    params = login_request(client, settings, codes, subject)
    assert client.get("/auth/callback", params=params).status_code == 302
    overview = client.get("/v1/devices/overview")
    assert overview.status_code == 200
    assert overview.headers["Cache-Control"] == "private, no-store"
    data = overview.json()
    assert (data["total"], data["active"], data["inactive"]) == (102, 100, 2)
    items = data["items"]
    assert [item["id"] for item in items] == [str(row["id"]) for row in rows[:100]]
    assert [item["enrollmentStatus"] for item in items[:3]] == ["inactive", "inactive", "active"]
    assert all(
        item[field] is None
        for item in items
        for field in ("lastSeenAt", "lastSyncAt", "reportedHops")
    )
