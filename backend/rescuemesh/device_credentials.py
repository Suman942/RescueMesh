import base64
import hashlib
import json
import os
from dataclasses import dataclass
from datetime import datetime
from pathlib import Path

from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import ec


def base64url(value: bytes) -> str:
    return base64.urlsafe_b64encode(value).rstrip(b"=").decode("ascii")


def digest(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def key_id(jwk: dict[str, str]) -> str:
    fields = {field: jwk[field] for field in ("crv", "kty", "x", "y")}
    canonical = json.dumps(fields, sort_keys=True, separators=(",", ":"))
    return base64url(hashlib.sha256(canonical.encode("ascii")).digest())


def public_jwk(key: ec.EllipticCurvePublicKey) -> dict[str, str]:
    numbers = key.public_numbers()
    return {
        "kty": "EC",
        "crv": "P-256",
        "x": base64url(numbers.x.to_bytes(32, "big")),
        "y": base64url(numbers.y.to_bytes(32, "big")),
    }


def private_key(path: str) -> ec.EllipticCurvePrivateKey:
    key = serialization.load_pem_private_key(Path(path).read_bytes(), password=None)
    if not isinstance(key, ec.EllipticCurvePrivateKey) or not isinstance(key.curve, ec.SECP256R1):
        raise ValueError("Expected a P-256 private key.")
    return key


@dataclass(frozen=True)
class DeviceCredentials:
    issuer: str
    signing_key: ec.EllipticCurvePrivateKey
    signing_key_id: str
    encryption_jwk: dict[str, str]
    encryption_expires_at: datetime
    encryption_key: ec.EllipticCurvePrivateKey

    @classmethod
    def from_environment(cls) -> "DeviceCredentials | None":
        issuer = os.environ.get("RESCUEMESH_DEVICE_ISSUER")
        signing_path = os.environ.get("RESCUEMESH_DEVICE_SIGNING_KEY_FILE")
        encryption_path = os.environ.get("RESCUEMESH_SOS_ENCRYPTION_KEY_FILE")
        expires = os.environ.get("RESCUEMESH_SOS_ENCRYPTION_EXPIRES_AT")
        if not any((issuer, signing_path, encryption_path, expires)):
            return None
        if not issuer or not signing_path or not encryption_path or not expires:
            raise ValueError("Device credential configuration is incomplete.")
        signing = private_key(signing_path)
        encryption_key = private_key(encryption_path)
        encryption = public_jwk(encryption_key.public_key())
        if encryption == public_jwk(signing.public_key()):
            raise ValueError("Device signing and SOS encryption require separate keys.")
        expiration = datetime.fromisoformat(expires)
        if expiration.utcoffset() is None:
            raise ValueError("Encryption key expiry must include a timezone.")
        return cls(
            issuer, signing, key_id(public_jwk(signing.public_key())),
            {**encryption, "kid": key_id(encryption)}, expiration, encryption_key,
        )
