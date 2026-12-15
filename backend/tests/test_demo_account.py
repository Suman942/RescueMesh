import os
import subprocess
import sys
from uuid import UUID

from alembic import command
from alembic.config import Config
from alembic.script import ScriptDirectory
from fastapi.testclient import TestClient
import pytest
from sqlalchemy import func, select, text

from rescuemesh.database import create_database_engine, database_url
from rescuemesh.device_auth import credentials
from rescuemesh.main import app
from rescuemesh.models import devices
from rescuemesh.operator_auth import SESSION_COOKIE
from rescuemesh.operator_models import operators, users
from rescuemesh.sos_models import incidents


BASE_URL = "https://app.example.test"
EMAIL = "demo@rescuemesh.example"
USERNAME = "rescuemesh_demo"
PASSWORD = "fixture-demo-password-2026"
OTHER_PASSWORD = "fixture-rejected-replacement-2026"
LOGIN_PATH = "/auth/local/demo/login"
LOGIN_HEADERS = {"X-RescueMesh-Login": "1", "Origin": BASE_URL}
INCIDENT_ID = UUID("00000000-0000-4000-8000-000000000001")


@pytest.fixture
def demo_database(monkeypatch):
    test_url = os.environ.get("RESCUEMESH_TEST_DATABASE_URL")
    if not test_url:
        pytest.skip("Set RESCUEMESH_TEST_DATABASE_URL to a disposable PostgreSQL database.")
    monkeypatch.setenv("RESCUEMESH_DATABASE_URL", test_url)
    monkeypatch.setenv("RESCUEMESH_DEMO_ENABLED", "false")
    monkeypatch.setenv("RESCUEMESH_DEMO_PASSWORD", PASSWORD)
    config = Config("alembic.ini")
    command.upgrade(config, "head")
    engine = create_database_engine(database_url())
    try:
        yield engine, config
    finally:
        engine.dispose()


def table_counts(engine):
    with engine.connect() as connection:
        return {
            table.name: connection.scalar(select(func.count()).select_from(table))
            for table in (users, operators, incidents, devices)
        }


def provision_demo(*, expect_success=True):
    result = subprocess.run(
        [sys.executable, "-m", "rescuemesh.provision_demo"],
        capture_output=True,
        timeout=30,
        check=False,
    )
    if expect_success:
        assert result.returncode == 0, "Demo provisioning CLI failed."
    return result


def login(client, email, password=PASSWORD, **extra_fields):
    return client.post(
        LOGIN_PATH,
        headers=LOGIN_HEADERS,
        json={"email": email, "password": password, **extra_fields},
    )


def operator_profile(client):
    response = client.get("/v1/operators/me")
    assert response.status_code == 200
    profile = response.json()
    assert {
        field: profile[field]
        for field in ("identity", "displayName", "email", "verified", "role")
    } == {
        "identity": "demo",
        "displayName": "RescueMesh Demo",
        "email": EMAIL,
        "verified": True,
        "role": "viewer",
    }
    return profile


def csrf_headers(profile):
    token = profile["csrfToken"]
    assert token
    return {"Origin": BASE_URL, "X-CSRF-Token": token, "X-RescueMesh-CSRF": token}


def demo_items(client, resource):
    response = client.get(f"/v1/demo/{resource}")
    assert response.status_code == 200
    payload = response.json()
    assert set(payload) == {"items"}
    assert isinstance(payload["items"], list)
    assert payload["items"]
    return payload["items"]


def test_demo_seed_and_independent_read_only_sessions(demo_database, monkeypatch):
    demo_db, config = demo_database
    head = ScriptDirectory.from_config(config).get_current_head()
    with demo_db.connect() as connection:
        assert connection.scalar(text("SELECT version_num FROM alembic_version")) == head

    before = table_counts(demo_db)
    provision_demo(expect_success=False)
    assert table_counts(demo_db) == before
    monkeypatch.setenv("RESCUEMESH_DEMO_ENABLED", "true")
    provision_demo()
    seeded = table_counts(demo_db)
    assert seeded[incidents.name] == before[incidents.name]
    assert seeded[devices.name] == before[devices.name]
    provision_demo()
    assert table_counts(demo_db) == seeded

    # The first context runs the app lifespan. The second client has its own cookie jar.
    with TestClient(app, base_url=BASE_URL, follow_redirects=False) as first:
        second = TestClient(app, base_url=BASE_URL, follow_redirects=False)
        try:
            status = first.get("/auth/status")
            assert status.status_code == 200
            assert status.json()["demoConfigured"] is True
            assert first.get("/v1/demo/incidents").status_code in (401, 403)
            assert first.get("/v1/demo/devices").status_code in (401, 403)

            mismatch = first.post(
                LOGIN_PATH,
                headers={**LOGIN_HEADERS, "Origin": "https://other.example.test"},
                json={"email": EMAIL, "password": PASSWORD},
            )
            assert mismatch.status_code in (401, 403)
            assert first.cookies.get(SESSION_COOKIE) is None

            assert login(first, EMAIL, OTHER_PASSWORD).status_code in (401, 403)
            assert login(first, EMAIL, newPassword=OTHER_PASSWORD).status_code in (400, 422)
            assert login(first, EMAIL, OTHER_PASSWORD).status_code in (401, 403)
            assert first.cookies.get(SESSION_COOKIE) is None

            for client, identity in ((first, EMAIL), (second, USERNAME)):
                response = login(client, identity)
                assert response.status_code == 204
                session_header = next(
                    value
                    for value in response.headers.get_list("set-cookie")
                    if value.startswith(f"{SESSION_COOKIE}=")
                )
                attributes = {part.strip().lower() for part in session_header.split(";")[1:]}
                assert {"secure", "httponly"} <= attributes

            assert first.cookies[SESSION_COOKIE] != second.cookies[SESSION_COOKIE]
            first_profile = operator_profile(first)
            second_profile = operator_profile(second)

            fixtures = {
                resource: demo_items(first, resource) for resource in ("incidents", "devices")
            }
            device_ids = {item["id"] for item in fixtures["devices"]}
            assert device_ids == {"demo-device-1", "demo-device-2"}
            assert {
                item["id"]: item["originDeviceId"] for item in fixtures["incidents"]
            } == {"demo-sos-1": "demo-device-1", "demo-sos-2": "demo-device-2"}
            for resource, expected in fixtures.items():
                assert demo_items(second, resource) == expected

            demo_status = first.patch(
                "/v1/demo/incidents/demo-sos-1/status",
                headers=csrf_headers(first_profile),
                json={"status": "acknowledged", "expectedVersion": 1},
            )
            assert demo_status.status_code == 403
            assert first.post("/v1/demo/reset", headers=csrf_headers(first_profile)).status_code == 403

            incident_path = f"/v1/incidents/{INCIDENT_ID}"
            for path in ("/v1/incidents", "/v1/incidents/summary", incident_path):
                assert first.get(path).status_code in (401, 403)
            response = first.patch(
                f"{incident_path}/status",
                headers=csrf_headers(first_profile),
                json={"status": "acknowledged", "expectedVersion": 1},
            )
            assert response.status_code == 403
            with monkeypatch.context() as override:
                override.setitem(app.dependency_overrides, credentials, lambda: object())
                response = first.get(f"/v1/devices/me/sos/{INCIDENT_ID}")
            assert response.status_code == 401
            assert response.json()["code"] == "invalid_gateway"

            for resource, expected in fixtures.items():
                assert demo_items(first, resource) == expected

            demo_was_enabled = app.state.local_demo_enabled
            app.state.local_demo_enabled = False
            try:
                for resource in fixtures:
                    assert second.get(f"/v1/demo/{resource}").status_code in (401, 403)
            finally:
                app.state.local_demo_enabled = demo_was_enabled

            assert first.post("/auth/logout", headers=csrf_headers(first_profile)).status_code in (
                200, 204, 302, 303
            )
            assert first.get("/v1/operators/me").status_code in (401, 403)
            assert operator_profile(second) == second_profile
            assert second.post("/auth/logout", headers=csrf_headers(second_profile)).status_code in (
                200, 204, 302, 303
            )
            assert second.get("/v1/operators/me").status_code in (401, 403)
        finally:
            second.close()

    assert table_counts(demo_db) == seeded
