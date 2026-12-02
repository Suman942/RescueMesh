import socket
from uuid import UUID

from fastapi.testclient import TestClient

from rescuemesh.main import app


def test_database_outage_only_affects_readiness(monkeypatch):
    with socket.socket() as reserved_port:
        reserved_port.bind(("127.0.0.1", 0))
        port = reserved_port.getsockname()[1]
        monkeypatch.setenv(
            "RESCUEMESH_DATABASE_URL",
            f"postgresql+psycopg://rescuemesh@127.0.0.1:{port}/rescuemesh",
        )

        with TestClient(app) as client:
            readiness = client.get("/health/ready")
            liveness = client.get("/health/live")

    assert readiness.status_code == 503
    assert readiness.json()["code"] == "database_unavailable"
    UUID(readiness.json()["requestId"])
    assert liveness.status_code == 200
    assert liveness.json() == {"status": "live"}
