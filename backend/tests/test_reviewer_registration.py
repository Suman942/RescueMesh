from concurrent.futures import ThreadPoolExecutor
from contextlib import closing
from datetime import UTC, datetime, timedelta
import os
from uuid import uuid4

from alembic import command
from alembic.config import Config
from fastapi.testclient import TestClient
import pytest
from sqlalchemy import select, update

from rescuemesh.database import create_database_engine
from rescuemesh.device_credentials import digest
from rescuemesh.local_admin import password_hash
from rescuemesh.main import app
from rescuemesh.operator_auth import SESSION_COOKIE
from rescuemesh.operator_models import (
    LOCAL_DEMO_REALM_ID, local_demo_credentials, operator_sessions, operators, reviewer_demo_simulations, users,
)


BASE_URL = "https://app.example.test"
LOGIN_HEADERS = {"Origin": BASE_URL, "X-RescueMesh-Login": "1"}
LOGIN_PATH = "/auth/local/demo/login"
REGISTER_PATH = "/auth/local/demo/register"
REGISTRATION_FLAG = "RESCUEMESH_DEMO_REGISTRATION_ENABLED"
PASSWORD = "fixture-reviewer-password"
REVIEWER_ISSUER = "urn:rescuemesh:demo-reviewer"
SYNTHETIC_INCIDENT_ID = "00000000-0000-4000-8000-000000000001"
DEMO_INCIDENT_ID = "demo-sos-1"
DEMO_STATUS_PATH = f"/v1/demo/incidents/{DEMO_INCIDENT_ID}/status"
DEMO_RESET_PATH = "/v1/demo/reset"


@pytest.fixture
def reviewer_db(monkeypatch):
    test_url = os.environ.get("RESCUEMESH_TEST_DATABASE_URL")
    if not test_url:
        pytest.skip("Set RESCUEMESH_TEST_DATABASE_URL to a disposable PostgreSQL database.")
    monkeypatch.setenv("RESCUEMESH_DATABASE_URL", test_url)
    monkeypatch.setenv("RESCUEMESH_DEMO_ENABLED", "false")
    monkeypatch.delenv("RESCUEMESH_DEMO_PASSWORD", raising=False)
    monkeypatch.setenv(REGISTRATION_FLAG, "true")
    command.upgrade(Config("alembic.ini"), "head")
    engine = create_database_engine(test_url)
    try:
        yield engine
    finally:
        engine.dispose()


def reviewer_client(ip):
    return TestClient(app, base_url=BASE_URL, follow_redirects=False, client=(ip, 50000))


def submit(client, route, email, password=PASSWORD, headers=LOGIN_HEADERS):
    return client.post(route, headers=headers, json={"email": email, "password": password})


def reviewer_profile(client, email):
    response = client.get("/v1/operators/me")
    assert response.status_code == 200
    profile = response.json()
    assert profile["identity"] == "demo"
    assert profile["role"] == "viewer"
    assert profile["email"] == email
    assert profile["verified"] is False
    assert profile["realmId"] == str(LOCAL_DEMO_REALM_ID)
    return profile


def logout(client, profile):
    response = client.post(
        "/auth/logout",
        headers={"Origin": BASE_URL, "X-CSRF-Token": profile["csrfToken"]},
    )
    assert response.status_code == 204
    assert client.get("/v1/operators/me").status_code == 401


def demo_csrf(profile):
    return {"Origin": BASE_URL, "X-CSRF-Token": profile["csrfToken"]}


def demo_incident(client):
    response = client.get("/v1/demo/incidents")
    assert response.status_code == 200
    return next(item for item in response.json()["items"] if item["id"] == DEMO_INCIDENT_ID)


def demo_transition(client, profile, status, version, path=DEMO_STATUS_PATH):
    return client.patch(path, headers=demo_csrf(profile), json={"status": status, "expectedVersion": version})


def test_simulation_isolated_across_reviewers_and_same_account_sessions(reviewer_db):
    first_email = f"reviewer-{uuid4().hex}@example.test"
    other_email = f"reviewer-{uuid4().hex}@example.test"
    with (
        reviewer_client("192.0.2.31") as first,
        closing(reviewer_client("192.0.2.32")) as parallel,
        closing(reviewer_client("192.0.2.33")) as other,
    ):
        assert submit(first, REGISTER_PATH, first_email).status_code == 204
        assert submit(parallel, LOGIN_PATH, first_email).status_code == 204
        assert submit(other, REGISTER_PATH, other_email).status_code == 204
        first_profile = reviewer_profile(first, first_email)
        parallel_profile = reviewer_profile(parallel, first_email)
        assert first_profile["userId"] == parallel_profile["userId"]
        assert first.cookies[SESSION_COOKIE] != parallel.cookies[SESSION_COOKIE]

        pending = demo_incident(first)
        assert pending["status"] == "received"
        assert pending.get("acknowledgedAt") is None
        assert pending.get("resolvedAt") is None
        assert demo_transition(first, parallel_profile, "acknowledged", pending["version"]).status_code == 403
        assert demo_transition(first, first_profile, "resolved", pending["version"]).status_code == 422
        assert demo_transition(
            first, first_profile, "acknowledged", pending["version"], path="/v1/demo/incidents/missing/status",
        ).status_code == 404
        assert demo_incident(first) == pending

        acked = demo_transition(first, first_profile, "acknowledged", pending["version"])
        assert acked.status_code == 200
        acknowledged = acked.json()
        assert acknowledged["status"] == "acknowledged"
        assert acknowledged["version"] > pending["version"]
        assert acknowledged.get("resolvedAt") is None
        ack_time = datetime.fromisoformat(acknowledged["acknowledgedAt"])
        assert ack_time.utcoffset() == timedelta(0)
        assert demo_transition(first, first_profile, "acknowledged", pending["version"]).status_code == 409

        resolved_response = demo_transition(first, first_profile, "resolved", acknowledged["version"])
        assert resolved_response.status_code == 200
        resolved = resolved_response.json()
        assert resolved["status"] == "resolved"
        assert resolved["version"] > acknowledged["version"]
        assert resolved["acknowledgedAt"] == acknowledged["acknowledgedAt"]
        assert datetime.fromisoformat(resolved["resolvedAt"]) >= ack_time
        assert [event["status"] for event in resolved["history"]] == ["received", "acknowledged", "resolved"]
        assert [event["version"] for event in resolved["history"]][-2:] == [
            acknowledged["version"], resolved["version"],
        ]
        assert [event["changedAt"] for event in resolved["history"]][-2:] == [
            resolved["acknowledgedAt"], resolved["resolvedAt"],
        ]
        assert demo_incident(first) == resolved
        assert demo_incident(parallel) == pending
        assert demo_incident(other) == pending

        for status in ("acknowledged", "resolved"):
            response = demo_transition(
                first, first_profile, status, 1, path=f"/v1/incidents/{SYNTHETIC_INCIDENT_ID}/status",
            )
            assert response.status_code == 403


def test_simulation_reset_discards_overlays_and_rejects_stale_updates(reviewer_db):
    email = f"reviewer-{uuid4().hex}@example.test"
    with reviewer_client("192.0.2.34") as client:
        assert client.post(DEMO_RESET_PATH).status_code == 401
        assert submit(client, REGISTER_PATH, email).status_code == 204
        profile = reviewer_profile(client, email)
        pending = demo_incident(client)
        with ThreadPoolExecutor(max_workers=2) as pool:
            results = list(pool.map(
                lambda _: demo_transition(client, profile, "acknowledged", pending["version"]),
                range(2),
            ))
        assert sorted(item.status_code for item in results) == [200, 409]
        acknowledged = next(item.json() for item in results if item.status_code == 200)
        assert client.post(DEMO_RESET_PATH).status_code == 403
        assert demo_incident(client) == acknowledged
        reset = client.post(DEMO_RESET_PATH, headers=demo_csrf(profile))
        assert reset.status_code == 200
        assert {item["id"] for item in reset.json()["items"]} == {"demo-sos-1", "demo-sos-2"}
        restored = demo_incident(client)
        assert restored["status"] == pending["status"]
        assert restored["receivedAt"] == pending["receivedAt"]
        assert restored.get("acknowledgedAt") is None
        assert restored.get("resolvedAt") is None
        assert [event["status"] for event in restored["history"]] == ["received"]
        assert restored["version"] > acknowledged["version"]
        assert demo_transition(client, profile, "resolved", acknowledged["version"]).status_code == 409

        repeated = client.post(DEMO_RESET_PATH, headers=demo_csrf(profile))
        assert repeated.status_code == 200
        current = demo_incident(client)
        assert current["status"] == "received"
        assert current["version"] >= restored["version"]
        assert not current.get("acknowledgedAt") and not current.get("resolvedAt")
        assert demo_transition(client, profile, "acknowledged", current["version"]).status_code == 200


def test_logout_replacement_and_expiry_isolate_simulation_state(reviewer_db):
    email = f"reviewer-{uuid4().hex}@example.test"
    with reviewer_client("192.0.2.35") as client:
        assert submit(client, REGISTER_PATH, email).status_code == 204
        profile = reviewer_profile(client, email)
        baseline = demo_incident(client)
        prior_hash = digest(client.cookies[SESSION_COOKIE])
        assert demo_transition(client, profile, "acknowledged", baseline["version"]).status_code == 200
        with reviewer_db.connect() as conn:
            assert conn.execute(select(reviewer_demo_simulations.c.session_token_hash).where(
                reviewer_demo_simulations.c.session_token_hash == prior_hash,
            )).scalar_one() == prior_hash

        assert submit(client, LOGIN_PATH, email).status_code == 204
        replacement_profile = reviewer_profile(client, email)
        assert replacement_profile["userId"] == profile["userId"]
        assert demo_incident(client) == baseline
        with reviewer_db.connect() as conn:
            assert conn.execute(select(reviewer_demo_simulations.c.session_token_hash).where(
                reviewer_demo_simulations.c.session_token_hash == prior_hash,
            )).scalar_one_or_none() is None

        replacement_hash = digest(client.cookies[SESSION_COOKIE])
        assert demo_transition(client, replacement_profile, "acknowledged", baseline["version"]).status_code == 200
        logout(client, replacement_profile)
        with reviewer_db.connect() as conn:
            assert conn.execute(select(reviewer_demo_simulations.c.session_token_hash).where(
                reviewer_demo_simulations.c.session_token_hash == replacement_hash,
            )).scalar_one_or_none() is None
        assert client.get("/v1/demo/incidents").status_code == 401
        assert client.post(DEMO_RESET_PATH, headers=demo_csrf(replacement_profile)).status_code == 401

        assert submit(client, LOGIN_PATH, email).status_code == 204
        expiring = reviewer_profile(client, email)
        expiring_hash = digest(client.cookies[SESSION_COOKIE])
        assert demo_transition(client, expiring, "acknowledged", baseline["version"]).status_code == 200
        with reviewer_db.begin() as conn:
            conn.execute(update(operator_sessions).where(
                operator_sessions.c.token_hash == expiring_hash,
            ).values(expires_at=datetime.now(UTC) - timedelta(seconds=1)))
        assert client.get("/v1/demo/incidents").status_code == 401
        assert demo_transition(client, expiring, "resolved", baseline["version"] + 1).status_code == 401
        assert submit(client, LOGIN_PATH, email).status_code == 204
        assert demo_incident(client) == baseline


def test_reviewer_registration_persists_independent_read_only_accounts(reviewer_db):
    first_email = f"reviewer-{uuid4().hex}@example.test"
    second_email = f"reviewer-{uuid4().hex}@example.test"
    with reviewer_client("192.0.2.11") as first, closing(reviewer_client("192.0.2.12")) as second:
        status = first.get("/auth/status")
        assert status.status_code == 200
        assert status.json()["demoRegistrationEnabled"] is True
        assert status.json()["demoConfigured"] is True
        assert first.get("/v1/demo/incidents").status_code == 401

        signed_up = submit(first, REGISTER_PATH, first_email.upper())
        assert signed_up.status_code == 204
        attributes = {part.strip().lower() for part in signed_up.headers["set-cookie"].split(";")[1:]}
        assert {"secure", "httponly"} <= attributes
        assert first.cookies.get(SESSION_COOKIE)

        assert submit(second, REGISTER_PATH, first_email).status_code == 409
        assert second.cookies.get(SESSION_COOKIE) is None
        assert submit(second, REGISTER_PATH, second_email).status_code == 204
        assert first.cookies[SESSION_COOKIE] != second.cookies[SESSION_COOKIE]
        first_profile = reviewer_profile(first, first_email)
        second_profile = reviewer_profile(second, second_email)
        assert first_profile["userId"] != second_profile["userId"]

        for resource, expected in (
            ("incidents", {"demo-sos-1", "demo-sos-2"}),
            ("devices", {"demo-device-1", "demo-device-2"}),
        ):
            path = f"/v1/demo/{resource}"
            response = first.get(path)
            assert response.status_code == 200
            assert {item["id"] for item in response.json()["items"]} == expected
            assert second.get(path).json() == response.json()

        incident_path = f"/v1/incidents/{SYNTHETIC_INCIDENT_ID}"
        for path in ("/v1/devices/overview", "/v1/incidents", "/v1/incidents/summary", incident_path):
            assert first.get(path).status_code == 403
        status_change = first.patch(
            f"{incident_path}/status",
            headers={"Origin": BASE_URL, "X-CSRF-Token": first_profile["csrfToken"]},
            json={"status": "acknowledged", "expectedVersion": 1},
        )
        assert status_change.status_code == 403

        logout(first, first_profile)
        assert first.get("/v1/demo/incidents").status_code == 401
        assert reviewer_profile(second, second_email)["userId"] == second_profile["userId"]
        logout(second, second_profile)

    with reviewer_db.connect() as connection:
        rows = connection.execute(
            select(
                users.c.id,
                users.c.subject,
                operators.c.role,
                local_demo_credentials.c.salt,
                local_demo_credentials.c.password_hash,
            )
            .select_from(users.join(operators).join(local_demo_credentials))
            .where(users.c.issuer == REVIEWER_ISSUER, users.c.subject.in_((first_email, second_email)))
        ).mappings().all()
    assert {row["subject"]: str(row["id"]) for row in rows} == {
        first_email: first_profile["userId"],
        second_email: second_profile["userId"],
    }
    assert len({row["salt"] for row in rows}) == 2
    assert len({row["password_hash"] for row in rows}) == 2
    for row in rows:
        assert row["role"] == "viewer"
        assert row["password_hash"] != PASSWORD
        assert row["password_hash"] == password_hash(PASSWORD, row["salt"])

    with reviewer_client("192.0.2.13") as returning:
        incorrect = submit(returning, LOGIN_PATH, first_email, password="not-the-reviewer-password")
        assert incorrect.status_code == 401
        assert submit(returning, LOGIN_PATH, first_email.upper()).status_code == 204
        returning_profile = reviewer_profile(returning, first_email)
        assert returning_profile["userId"] == first_profile["userId"]
        logout(returning, returning_profile)


def test_reviewer_registration_is_disabled_by_default(reviewer_db, monkeypatch):
    monkeypatch.delenv(REGISTRATION_FLAG)
    with reviewer_client("192.0.2.15") as client:
        status = client.get("/auth/status")
        assert status.status_code == 200
        assert not status.json().get("demoRegistrationEnabled")
        assert not status.json().get("demoConfigured")
        assert submit(client, REGISTER_PATH, "disabled-reviewer@example.test").status_code == 404
        assert client.cookies.get(SESSION_COOKIE) is None


def test_reviewer_registration_rejects_bad_input_and_throttles_attempts(reviewer_db):
    with reviewer_client("192.0.2.16") as client:
        email = f"reviewer-{uuid4().hex}@example.test"
        assert submit(
            client, REGISTER_PATH, email,
            headers={**LOGIN_HEADERS, "Origin": "https://different.example.test"},
        ).status_code == 403
        assert submit(
            client, REGISTER_PATH, email, headers={"Origin": BASE_URL},
        ).status_code == 422
        assert submit(
            client, REGISTER_PATH, email, headers={**LOGIN_HEADERS, "X-RescueMesh-Login": "0"},
        ).status_code == 422
        assert submit(client, REGISTER_PATH, "not-an-email").status_code == 422
        assert submit(client, REGISTER_PATH, email, password="a" * 11).status_code == 422
        assert submit(client, REGISTER_PATH, email, password="a" * 129).status_code == 422
        assert client.cookies.get(SESSION_COOKIE) is None

        with closing(reviewer_client("192.0.2.17")) as limited:
            for _ in range(8):
                assert submit(limited, REGISTER_PATH, "DEMO@RESCUEMESH.EXAMPLE").status_code == 409
            assert submit(limited, REGISTER_PATH, email).status_code == 429
            assert limited.cookies.get(SESSION_COOKIE) is None
