from dataclasses import dataclass, field
from datetime import UTC, datetime, timedelta
from hashlib import sha256
from hmac import compare_digest
import os
import re
from secrets import token_urlsafe
from typing import Annotated, Literal
from urllib.parse import quote_plus, urlencode, urlsplit
from uuid import UUID

from fastapi import APIRouter, Depends, Header, Request, Response
from fastapi.responses import RedirectResponse
import httpx
import jwt
from pydantic import BaseModel
from sqlalchemy import and_, delete, func, insert, or_, select, update
from sqlalchemy.engine import Connection

from rescuemesh.device_auth import Database, DeviceAuthError
from rescuemesh.device_credentials import base64url, digest
from rescuemesh.operator_models import (
    INVITED_ADMIN_ISSUER, LOCAL_ADMIN_ISSUERS, LOCAL_DEMO_ISSUER, LOCAL_DEMO_ISSUERS, LOCAL_DEMO_NAME,
    LOCAL_DEMO_REALM_ID, local_admin_invites,
    canonical_demo_conditions, demo_credential_query, local_admin_credentials,
    local_demo_credentials, login_states, operator_sessions, operators, reviewer_demo_conditions,
    reviewer_demo_simulations, users,
)


router = APIRouter()
SESSION_COOKIE = "rescuemesh_session"
LOGIN_COOKIE = "__Host-rescuemesh_login"
LOGIN_LIFETIME = 300
SESSION_LIFETIME = 8 * 3600
OPAQUE_TOKEN = re.compile(r"[A-Za-z0-9_-]{43}")
OperatorRole = Literal["viewer", "operator", "admin"]


@dataclass(frozen=True)
class OidcSettings:
    issuer: str
    authorization_url: str
    token_url: str
    jwks_url: str
    client_id: str
    client_secret: str = field(repr=False)
    callback_url: str

    @classmethod
    def from_environment(cls) -> "OidcSettings | None":
        settings = {
            field: os.environ.get(f"RESCUEMESH_OIDC_{field.upper()}", "")
            for field in cls.__dataclass_fields__
        }
        if not any(settings.values()):
            return None
        if not all(settings.values()):
            raise ValueError("Operator OIDC configuration is incomplete.")

        if settings["issuer"] in (*LOCAL_DEMO_ISSUERS, *LOCAL_ADMIN_ISSUERS):
            raise ValueError("Local authentication issuers are reserved.")

        for field in ("issuer", "authorization_url", "token_url", "jwks_url", "callback_url"):
            url = urlsplit(settings[field])
            if url.scheme != "https" or not url.hostname or url.username is not None or url.fragment:
                raise ValueError(f"RESCUEMESH_OIDC_{field.upper()} must be an HTTPS URL without credentials.")
            if field in {"issuer", "callback_url"} and url.query:
                raise ValueError(f"RESCUEMESH_OIDC_{field.upper()} cannot contain a query.")
            if field == "callback_url" and url.path != "/auth/callback":
                raise ValueError("The OIDC callback URL must use /auth/callback.")
        return cls(**settings)

    def authorization_redirect(self, state: str, nonce: str, verifier: str) -> str:
        params = urlencode({
            "response_type": "code",
            "scope": "openid",
            "client_id": self.client_id,
            "redirect_uri": self.callback_url,
            "state": state,
            "nonce": nonce,
            "code_challenge": base64url(sha256(verifier.encode("ascii")).digest()),
            "code_challenge_method": "S256",
        })
        separator = "&" if urlsplit(self.authorization_url).query else "?"
        return self.authorization_url + separator + params

    def subject_for_code(self, http: httpx.Client, code: str, verifier: str, nonce_hash: str) -> str:
        try:
            exchange = http.post(
                self.token_url,
                data={
                    "grant_type": "authorization_code", "code": code,
                    "redirect_uri": self.callback_url, "code_verifier": verifier,
                },
                auth=httpx.BasicAuth(quote_plus(self.client_id), quote_plus(self.client_secret)),
                headers={"Accept": "application/json"},
            )
            if exchange.status_code in (400, 401, 403):
                raise invalid_callback()
            exchange.raise_for_status()
            id_token = exchange.json()["id_token"]
            if not isinstance(id_token, str) or len(id_token) > 16384:
                raise invalid_callback()
            header = jwt.get_unverified_header(id_token)
            if header.get("alg") != "RS256" or not isinstance(header.get("kid"), str):
                raise invalid_callback()

            jwks = http.get(self.jwks_url, headers={"Accept": "application/json"})
            jwks.raise_for_status()
            candidates = [
                key for key in jwks.json()["keys"]
                if key.get("kid") == header["kid"] and key.get("kty") == "RSA"
                and key.get("use", "sig") == "sig" and key.get("alg", "RS256") == "RS256"
            ]
            if len(candidates) != 1:
                raise invalid_callback()
            key = jwt.PyJWK(candidates[0], algorithm="RS256").key
            claims = jwt.decode(
                id_token, key, algorithms=["RS256"], issuer=self.issuer, audience=self.client_id,
                options={"require": ["iss", "sub", "aud", "iat", "exp", "nonce"]}, leeway=30,
            )
        except httpx.HTTPError as error:
            raise DeviceAuthError(503, "oidc_unavailable", "Identity provider temporarily unavailable.") from error
        except (jwt.PyJWTError, ValueError, TypeError, KeyError, AttributeError) as error:
            raise invalid_callback() from error

        nonce, subject = claims["nonce"], claims["sub"]
        audience = claims["aud"]
        azp = claims.get("azp")
        if (
            not isinstance(nonce, str) or not OPAQUE_TOKEN.fullmatch(nonce)
            or not compare_digest(digest(nonce), nonce_hash)
            or not isinstance(subject, str) or not 1 <= len(subject) <= 255 or not subject.isascii()
            or any(ord(character) < 33 or ord(character) > 126 for character in subject)
            or (isinstance(audience, list) and len(audience) > 1 and azp != self.client_id)
            or ("azp" in claims and azp != self.client_id)
        ):
            raise invalid_callback()
        return subject


def invalid_callback() -> DeviceAuthError:
    return DeviceAuthError(400, "invalid_operator_login", "Operator sign-in could not be verified.")


def operator_forbidden() -> DeviceAuthError:
    return DeviceAuthError(403, "operator_forbidden", "Operator access is not permitted.")


def oidc_settings(request: Request) -> OidcSettings:
    settings = request.app.state.operator_oidc
    if settings is None:
        raise DeviceAuthError(503, "oidc_unavailable", "Operator sign-in is unavailable.")
    return settings


Oidc = Annotated[OidcSettings, Depends(oidc_settings)]


def csrf_token(session_token: str) -> str:
    return digest("rescuemesh-operator-csrf:" + session_token)


def valid_opaque_token(value: str | None) -> bool:
    return value is not None and OPAQUE_TOKEN.fullmatch(value) is not None


def set_cookie(response: Response, name: str, value: str, lifetime: int) -> None:
    response.set_cookie(
        name, value, max_age=lifetime, path="/", secure=True, httponly=True, samesite="lax",
    )


def revoke_session(conn: Connection, token_hash: str, now: datetime) -> None:
    conn.execute(update(operator_sessions).where(
        operator_sessions.c.token_hash == token_hash,
        operator_sessions.c.revoked_at.is_(None),
    ).values(revoked_at=now))
    conn.execute(delete(reviewer_demo_simulations).where(
        reviewer_demo_simulations.c.session_token_hash == token_hash,
    ))


def issue_session(conn: Connection, request: Request, response: Response, user_id: UUID, now: datetime) -> None:
    session_token = token_urlsafe(32)
    current = request.cookies.get(SESSION_COOKIE)
    if valid_opaque_token(current):
        revoke_session(conn, digest(current), now)
    conn.execute(insert(operator_sessions).values(
        token_hash=digest(session_token), user_id=user_id, csrf_token_hash=digest(csrf_token(session_token)),
        expires_at=now + timedelta(seconds=SESSION_LIFETIME),
    ))
    set_cookie(response, SESSION_COOKIE, session_token, SESSION_LIFETIME)


@router.get("/auth/login", response_class=RedirectResponse, status_code=302, operation_id="startOperatorLogin")
def start_login(config: Oidc, db: Database) -> RedirectResponse:
    state, browser, nonce, verifier = (token_urlsafe(32) for _ in range(4))
    with db.begin() as conn:
        now = datetime.now(UTC)
        conn.execute(delete(login_states).where(login_states.c.expires_at <= now))
        conn.execute(insert(login_states).values(
            state_hash=digest(state), browser_hash=digest(browser), nonce_hash=digest(nonce),
            code_verifier=verifier, expires_at=now + timedelta(seconds=LOGIN_LIFETIME),
        ))
    response = RedirectResponse(config.authorization_redirect(state, nonce, verifier), status_code=302)
    response.headers.update({"Cache-Control": "no-store", "Referrer-Policy": "no-referrer"})
    set_cookie(response, LOGIN_COOKIE, browser, LOGIN_LIFETIME)
    return response


@router.get("/auth/callback", response_class=RedirectResponse, status_code=302, operation_id="completeOperatorLogin")
def complete_login(request: Request, config: Oidc, db: Database) -> RedirectResponse:
    browser = request.cookies.get(LOGIN_COOKIE)
    query = request.query_params
    states, codes, errors = query.getlist("state"), query.getlist("code"), query.getlist("error")
    if len(states) != 1 or not valid_opaque_token(states[0]) or not valid_opaque_token(browser):
        raise invalid_callback()
    if len(errors) > 1 or len(codes) > 1 or bool(errors) == bool(codes):
        raise invalid_callback()
    if codes and not 1 <= len(codes[0]) <= 4096:
        raise invalid_callback()

    with db.begin() as conn:
        state = conn.execute(delete(login_states).where(
            login_states.c.state_hash == digest(states[0]),
            login_states.c.browser_hash == digest(browser),
            login_states.c.expires_at > datetime.now(UTC),
        ).returning(login_states.c.nonce_hash, login_states.c.code_verifier)).mappings().one_or_none()
    if state is None:
        raise invalid_callback()
    if errors:
        raise operator_forbidden() if errors[0] == "access_denied" else invalid_callback()

    subject = config.subject_for_code(
        request.app.state.oidc_http, codes[0], state["code_verifier"], state["nonce_hash"],
    )
    response = RedirectResponse("/", status_code=302)
    with db.begin() as conn:
        identity = conn.execute(select(users.c.id).join(operators).where(
            users.c.issuer == config.issuer, users.c.subject == subject, users.c.disabled_at.is_(None),
        )).scalar_one_or_none()
        if identity is None:
            raise operator_forbidden()
        issue_session(conn, request, response, identity, datetime.now(UTC))

    response.headers.update({"Cache-Control": "no-store", "Referrer-Policy": "no-referrer"})
    response.delete_cookie(LOGIN_COOKIE, path="/", secure=True, httponly=True, samesite="lax")
    return response


@dataclass(frozen=True)
class OperatorSession:
    user_id: UUID
    realm_id: UUID
    role: OperatorRole
    csrf: str
    csrf_hash: str
    is_demo: bool = False
    demo_email: str | None = None
    demo_verified: bool = False

    def require_realm(self, realm_id: UUID) -> None:
        if self.realm_id != realm_id:
            raise operator_forbidden()

    def require_write(self, supplied_csrf: str | None) -> None:
        if self.role not in {"operator", "admin"}:
            raise operator_forbidden()
        self.require_csrf(supplied_csrf)

    def require_csrf(self, supplied_csrf: str | None) -> None:
        if (
            not supplied_csrf
            or len(supplied_csrf) != 64 or not compare_digest(digest(supplied_csrf), self.csrf_hash)
        ):
            raise operator_forbidden()


def demo_enabled(request: Request) -> bool:
    return getattr(request.app.state, "local_demo_enabled", False)


def demo_registration_enabled(request: Request) -> bool:
    return getattr(request.app.state, "demo_registration_enabled", False)


def authenticated_session(request: Request, db: Database) -> OperatorSession:
    cookie = request.cookies.get(SESSION_COOKIE)
    row = None
    is_demo = False
    config = request.app.state.operator_oidc
    issuers = list(LOCAL_ADMIN_ISSUERS)
    if config is not None and config.issuer not in LOCAL_DEMO_ISSUERS:
        issuers.append(config.issuer)
    if valid_opaque_token(cookie):
        identity = operator_sessions.join(operators).join(users)
        query = select(
            operator_sessions.c.user_id, operator_sessions.c.csrf_token_hash,
            operators.c.realm_id, operators.c.role, users.c.issuer, users.c.subject,
        ).where(
            operator_sessions.c.token_hash == digest(cookie),
            operator_sessions.c.revoked_at.is_(None),
            operator_sessions.c.expires_at > datetime.now(UTC),
        )
        with db.connect() as conn:
            row = conn.execute(
                query.select_from(identity).where(
                    users.c.disabled_at.is_(None), users.c.issuer.in_(issuers),
                ),
            ).mappings().one_or_none()
            demo_identities = []
            if demo_enabled(request):
                demo_identities.append(and_(*canonical_demo_conditions()))
            if demo_registration_enabled(request):
                demo_identities.append(and_(*reviewer_demo_conditions()))
            if row is None and demo_identities:
                row = conn.execute(
                    query.select_from(identity.join(local_demo_credentials,
                        operators.c.user_id == local_demo_credentials.c.user_id,
                    )).where(or_(*demo_identities)),
                ).mappings().one_or_none()
                is_demo = row is not None
    if row is None:
        raise DeviceAuthError(401, "invalid_operator_session", "A valid operator session is required.")
    return OperatorSession(
        row["user_id"], row["realm_id"], row["role"], csrf_token(cookie), row["csrf_token_hash"],
        is_demo=is_demo, demo_email=row["subject"] if is_demo else None,
        demo_verified=is_demo and row["issuer"] == LOCAL_DEMO_ISSUER,
    )


AuthenticatedOperator = Annotated[OperatorSession, Depends(authenticated_session)]


def operator_session(session: AuthenticatedOperator) -> OperatorSession:
    if session.is_demo:
        raise operator_forbidden()
    return session


CurrentOperator = Annotated[OperatorSession, Depends(operator_session)]


def admin_operator(operator: CurrentOperator) -> OperatorSession:
    if operator.role != "admin":
        raise operator_forbidden()
    return operator


AdminOperator = Annotated[OperatorSession, Depends(admin_operator)]


class OperatorProfile(BaseModel):
    userId: UUID
    realmId: UUID
    role: OperatorRole
    csrfToken: str


class DemoOperatorProfile(OperatorProfile):
    identity: Literal["demo"]
    displayName: Literal["RescueMesh Demo"]
    email: str
    verified: bool


@router.get("/v1/operators/me", operation_id="getOperatorSession")
def current_operator(
    response: Response, session: AuthenticatedOperator,
) -> DemoOperatorProfile | OperatorProfile:
    response.headers["Cache-Control"] = "no-store"
    profile = OperatorProfile(
        userId=session.user_id, realmId=session.realm_id, role=session.role, csrfToken=session.csrf,
    )
    if session.demo_email is not None:
        return DemoOperatorProfile(
            **profile.model_dump(), identity="demo", displayName=LOCAL_DEMO_NAME,
            email=session.demo_email, verified=session.demo_verified,
        )
    return profile


@router.post("/auth/logout", status_code=204, operation_id="endOperatorSession")
def end_operator_session(
    request: Request, session: AuthenticatedOperator, db: Database,
    csrf: Annotated[str | None, Header(alias="X-CSRF-Token")] = None,
) -> Response:
    session.require_csrf(csrf)
    token = request.cookies[SESSION_COOKIE]
    with db.begin() as conn:
        revoke_session(conn, digest(token), datetime.now(UTC))
    response = Response(status_code=204, headers={"Cache-Control": "no-store"})
    response.delete_cookie(SESSION_COOKIE, path="/", secure=True, httponly=True, samesite="lax")
    return response


@router.get("/auth/status", operation_id="getOperatorAuthStatus")
def operator_auth_status(request: Request, response: Response, db: Database) -> dict[str, bool]:
    response.headers["Cache-Control"] = "no-store"
    result = {"configured": request.app.state.operator_oidc is not None}
    registration_enabled = demo_registration_enabled(request)
    if registration_enabled:
        result["demoRegistrationEnabled"] = True
    with db.connect() as conn:
        if getattr(request.app.state, "local_admin_registration_enabled", False):
            already_registered = select(users.c.id).where(
                users.c.issuer == INVITED_ADMIN_ISSUER, users.c.subject == local_admin_invites.c.email,
            ).exists()
            available = select(local_admin_invites.c.code_digest).where(
                local_admin_invites.c.consumed_at.is_(None),
                local_admin_invites.c.expires_at > func.clock_timestamp(),
                local_admin_invites.c.realm_id != LOCAL_DEMO_REALM_ID,
                ~already_registered,
            ).limit(1)
            if conn.execute(available).first():
                result["localAdminRegistrationEnabled"] = True
        if conn.execute(select(local_admin_credentials.c.user_id).limit(1)).first():
            result["localConfigured"] = True
        if registration_enabled or (demo_enabled(request) and conn.execute(demo_credential_query()).first()):
            result["demoConfigured"] = True
    return result
