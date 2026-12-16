from collections.abc import AsyncIterator
from contextlib import asynccontextmanager
import os
from pathlib import Path
from typing import Literal
from uuid import UUID, uuid4

from fastapi import FastAPI, HTTPException, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import FileResponse, JSONResponse
from fastapi.staticfiles import StaticFiles
import httpx
from pydantic import BaseModel
from sqlalchemy import text
from sqlalchemy.exc import SQLAlchemyError

from rescuemesh.admin_invite import router as admin_invite_router

from rescuemesh.database import create_database_engine, database_url
from rescuemesh.demo import router as demo_router
from rescuemesh.device_auth import DeviceAuthError, router as device_auth_router
from rescuemesh.device_credentials import DeviceCredentials
from rescuemesh.device_overview import router as device_overview_router
from rescuemesh.incident_queries import router as incident_router
from rescuemesh.local_admin import router as local_admin_router
from rescuemesh.operator_auth import OidcSettings, router as operator_router
from rescuemesh.provision_demo import demo_enabled_from_environment, required_demo_password
from rescuemesh.sos import load_ingestion_keys, router as sos_router


class Health(BaseModel):
    status: Literal["live", "ready"]


class ApiError(BaseModel):
    code: str
    message: str
    requestId: UUID


@asynccontextmanager
async def lifespan(app: FastAPI) -> AsyncIterator[None]:
    app.state.device_credentials = DeviceCredentials.from_environment()
    app.state.ingestion_keys = load_ingestion_keys(app.state.device_credentials)
    app.state.operator_oidc = OidcSettings.from_environment()
    app.state.local_admin_registration_enabled = os.environ.get("RESCUEMESH_ADMIN_REGISTRATION_ENABLED") == "true"
    app.state.local_demo_enabled = demo_enabled_from_environment()
    app.state.demo_registration_enabled = os.environ.get("RESCUEMESH_DEMO_REGISTRATION_ENABLED") == "true"
    if app.state.local_demo_enabled:
        required_demo_password()
    engine = create_database_engine(database_url())
    app.state.database = engine
    try:
        with httpx.Client(timeout=5, follow_redirects=False, trust_env=False) as http:
            app.state.oidc_http = http
            yield
    finally:
        engine.dispose()


app = FastAPI(title="RescueMesh exercise API", version="0.1.0", lifespan=lifespan)
app.include_router(device_auth_router)
app.include_router(sos_router)
app.include_router(operator_router)
app.include_router(local_admin_router)
app.include_router(admin_invite_router)
app.include_router(demo_router)
app.include_router(device_overview_router)
app.include_router(incident_router)

dashboard = Path(os.environ.get("RESCUEMESH_DASHBOARD_DIST", "/app/dashboard"))
if (dashboard / "index.html").is_file() and (dashboard / "assets").is_dir():
    app.mount("/assets", StaticFiles(directory=dashboard / "assets"), name="dashboard-assets")


@app.get("/", include_in_schema=False)
def operator_dashboard() -> FileResponse:
    if not (dashboard / "index.html").is_file():
        raise HTTPException(404, "Operator dashboard is unavailable.")
    return FileResponse(dashboard / "index.html", headers={
        "Cache-Control": "no-store",
        "Referrer-Policy": "no-referrer",
        "X-Content-Type-Options": "nosniff",
        "Content-Security-Policy": (
            "default-src 'self'; object-src 'none'; base-uri 'none'; frame-ancestors 'none'"
        ),
    })


def error_response(status: int, code: str, message: str) -> JSONResponse:
    error = ApiError(code=code, message=message, requestId=uuid4())
    return JSONResponse(
        status_code=status, content=error.model_dump(mode="json"),
        headers={"Cache-Control": "no-store", "Referrer-Policy": "no-referrer"},
    )


@app.exception_handler(DeviceAuthError)
async def handle_device_auth_error(request: Request, error: DeviceAuthError) -> JSONResponse:
    response = error_response(error.status, error.code, error.message)
    if (
        error.status == 429
        and (error.code, request.url.path) in {
            ("demo_login_throttled", "/auth/local/demo/login"),
            ("demo_registration_throttled", "/auth/local/demo/register"),
            ("admin_registration_throttled", "/auth/local/register"),
        }
    ):
        response.headers["Retry-After"] = "60"
    return response


@app.exception_handler(RequestValidationError)
async def handle_validation_error(_: Request, __: RequestValidationError) -> JSONResponse:
    return error_response(422, "invalid_request", "Request did not match the expected schema.")


@app.exception_handler(SQLAlchemyError)
async def handle_database_error(_: Request, __: SQLAlchemyError) -> JSONResponse:
    return error_response(503, "database_unavailable", "Database temporarily unavailable")


@app.get("/health/live", response_model=Health, operation_id="checkLiveness")
def check_liveness() -> Health:
    return Health(status="live")


@app.get(
    "/health/ready",
    response_model=Health,
    operation_id="checkReadiness",
    responses={503: {"model": ApiError, "description": "Database unavailable"}},
)
def check_readiness(request: Request) -> Health | JSONResponse:
    try:
        with request.app.state.database.connect() as connection:
            connection.execute(text("SELECT 1"))
    except SQLAlchemyError:
        return error_response(503, "database_unavailable", "Database temporarily unavailable")

    return Health(status="ready")
