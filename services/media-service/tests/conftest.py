"""Test fixtures — against a REAL MinIO, and loudly absent if it is not there.

Episode 10 shipped a green gateway suite in which four Redis-dependent tests were quietly
reporting "skipped", so the suite proved almost nothing while looking fine. The rule that
came out of it: a test that needs infrastructure either runs or fails the run. It never
skips.

Everything here talks to the real bucket. Multipart upload semantics — the 5 MiB floor,
what ListParts returns, what CompleteMultipartUpload rejects — are exactly the behaviour
worth testing, and a mock would be us writing down what we believe S3 does.
"""

from __future__ import annotations

import uuid

import jwt
import pytest
from botocore.exceptions import EndpointConnectionError
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import rsa
from fastapi.testclient import TestClient

from app import auth, storage
from app.config import settings
from app.main import app

CHANNEL = "test-channel"
OTHER_CHANNEL = "someone-else"


def pytest_configure(config):  # noqa: ARG001
    """Refuse to run at all if MinIO is down, with the command that fixes it."""
    try:
        storage.ensure_bucket()
    except (EndpointConnectionError, OSError) as error:
        raise pytest.UsageError(
            f"media-service tests need MinIO at {settings.minio_endpoint} ({error}).\n"
            "  fix: cd infra && docker compose --profile core up -d --wait\n"
            "These tests do not mock storage on purpose — multipart behaviour IS the subject."
        ) from error


@pytest.fixture(scope="session")
def signing_key() -> rsa.RSAPrivateKey:
    """Our stand-in for identity-service's signing key."""
    return rsa.generate_private_key(public_exponent=65537, key_size=2048)


@pytest.fixture(scope="session")
def wrong_key() -> rsa.RSAPrivateKey:
    """A key that is perfectly valid and simply is not ours."""
    return rsa.generate_private_key(public_exponent=65537, key_size=2048)


@pytest.fixture(autouse=True)
def _local_jwks(monkeypatch, signing_key):
    """Serve our test key where the JWKS client would fetch identity-service's.

    Patched rather than pointed at a running identity-service so the suite is honest about
    what it covers: this proves media-service's VERIFICATION logic. That a real token from
    the real issuer is accepted is proved by running the demo, not here.
    """

    class _Key:
        key = signing_key.public_key()

    monkeypatch.setattr(auth._jwks, "get_signing_key_from_jwt", lambda _token: _Key())


@pytest.fixture
def make_token(signing_key):
    """Mint an access token shaped exactly like identity-service's (episode 7)."""

    def _make(
        channel: str | None = CHANNEL,
        subject: str = "creator@xtrimtube.dev",
        key: rsa.RSAPrivateKey | None = None,
        ttl_seconds: int = 300,
        **overrides,
    ) -> str:
        import time

        claims = {
            "sub": subject,
            "iss": settings.issuer,
            "iat": int(time.time()),
            "exp": int(time.time()) + ttl_seconds,
            "channelName": "Test Channel",
            **overrides,
        }
        if channel is not None:
            claims["channel"] = channel
        pem = (key or signing_key).private_bytes(
            encoding=serialization.Encoding.PEM,
            format=serialization.PrivateFormat.PKCS8,
            encryption_algorithm=serialization.NoEncryption(),
        )
        return jwt.encode(claims, pem, algorithm="RS256")

    return _make


@pytest.fixture
def client() -> TestClient:
    with TestClient(app) as c:
        yield c


@pytest.fixture
def auth_headers(make_token) -> dict[str, str]:
    return {"Authorization": f"Bearer {make_token()}"}


@pytest.fixture
def opened_upload(client, auth_headers):
    """An open multipart upload, cleaned up afterwards however the test leaves it.

    Aborting in teardown matters: parts of an incomplete upload keep occupying storage and
    do not appear in a bucket listing, so a leaky test suite quietly fills the volume.
    """
    created = []

    def _open(filename: str = "big.bin", size_bytes: int = 40 * 1024 * 1024):
        response = client.post(
            "/api/uploads",
            json={"filename": filename, "sizeBytes": size_bytes},
            headers=auth_headers,
        )
        assert response.status_code == 201, response.text
        body = response.json()
        created.append((body["key"], body["uploadId"]))
        return body

    yield _open

    for key, upload_id in created:
        try:
            storage.abort_upload(key, upload_id)
        except Exception:  # noqa: BLE001 — already completed or aborted is fine
            pass


@pytest.fixture
def put_part():
    """Upload one real part through a presigned URL, as a client would."""
    import requests

    def _put(url: str, payload: bytes) -> str:
        response = requests.put(url, data=payload, timeout=30)
        assert response.status_code == 200, f"{response.status_code} {response.text}"
        return response.headers["ETag"]

    return _put


@pytest.fixture
def unique_name() -> str:
    return f"clip-{uuid.uuid4().hex[:8]}.bin"
