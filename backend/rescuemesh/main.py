from collections.abc import AsyncIterator
from contextlib import asynccontextmanager
from typing import Literal
from uuid import UUID, uuid4

from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse
from pydantic import BaseModel
from sqlalchemy import text
from sqlalchemy.exc import SQLAlchemyError

from rescuemesh.database import create_database_engine, database_url


class Health(BaseModel):
    status: Literal["live", "ready"]


class HealthError(BaseModel):
    code: str
    message: str
    requestId: UUID


@asynccontextmanager
async def lifespan(app: FastAPI) -> AsyncIterator[None]:
    engine = create_database_engine(database_url())
    app.state.database = engine
    try:
        yield
    finally:
        engine.dispose()


app = FastAPI(title="RescueMesh exercise API", version="0.1.0", lifespan=lifespan)


@app.get("/health/live", response_model=Health, operation_id="checkLiveness")
def check_liveness() -> Health:
    return Health(status="live")


@app.get(
    "/health/ready",
    response_model=Health,
    operation_id="checkReadiness",
    responses={503: {"model": HealthError, "description": "Database unavailable"}},
)
def check_readiness(request: Request) -> Health | JSONResponse:
    try:
        with request.app.state.database.connect() as connection:
            connection.execute(text("SELECT 1"))
    except SQLAlchemyError:
        error = HealthError(
            code="database_unavailable",
            message="Database temporarily unavailable",
            requestId=uuid4(),
        )
        return JSONResponse(status_code=503, content=error.model_dump(mode="json"))

    return Health(status="ready")
