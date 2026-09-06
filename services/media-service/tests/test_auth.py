"""Verification, proved rather than assumed.

This service sits behind a gateway that already checked the token. It checks again, and
these are the cases that make that second check worth its keystrokes — ADR-0008 says the
gateway is a layer, never the boundary, and a claim like that is only true if the service
actually rejects what reaches it directly.
"""

from __future__ import annotations

import base64
import hashlib
import hmac
import json

import jwt
from cryptography.hazmat.primitives import serialization

from .conftest import CHANNEL


def _b64(obj) -> str:
    """Base64url with the padding stripped, as JWT requires."""
    return base64.urlsafe_b64encode(json.dumps(obj, separators=(",", ":")).encode()).rstrip(b"=").decode()


def _post(client, headers=None):
    return client.post(
        "/api/uploads",
        json={"filename": "clip.mp4", "sizeBytes": 1024},
        headers=headers or {},
    )


def test_valid_token_is_accepted(client, auth_headers):
    assert _post(client, auth_headers).status_code == 201


def test_no_header_is_401(client):
    response = _post(client)
    assert response.status_code == 401
    assert response.json()["detail"]["reason"] == "no_bearer_token"
    # Says who refused, so a caller can tell an edge rejection from a service one.
    assert response.json()["detail"]["rejectedBy"] == "media-service"


def test_token_signed_by_another_key_is_401(client, make_token, wrong_key):
    """The whole point of a signature: a well-formed token from the wrong issuer fails."""
    response = _post(client, {"Authorization": f"Bearer {make_token(key=wrong_key)}"})
    assert response.status_code == 401
    assert response.json()["detail"]["reason"] == "invalid_token"


def test_alg_none_is_401(client, signing_key):
    """`alg: none` is the classic bypass, and it works against any verifier that lets the
    token choose its own algorithm. We pin RS256, so this is refused."""
    unsigned = jwt.encode({"sub": "x", "iss": "http://localhost:8081", "channel": CHANNEL}, None, algorithm="none")
    assert _post(client, {"Authorization": f"Bearer {unsigned}"}).status_code == 401


def test_hs256_signed_with_the_public_key_is_401(client, signing_key):
    """The subtler cousin of `alg: none`: sign with HS256 using the PUBLIC key as the
    shared secret. A verifier that trusts the header's `alg` will happily check it, since
    the public key is exactly the secret it would need.

    Forged by hand, because PyJWT refuses to ENCODE this — a good guard, and not the one
    under test. What matters is that our verifier refuses to decode it.
    """
    public_pem = signing_key.public_key().public_bytes(
        encoding=serialization.Encoding.PEM,
        format=serialization.PublicFormat.SubjectPublicKeyInfo,
    )
    header = _b64({"alg": "HS256", "typ": "JWT"})
    payload = _b64({"sub": "x", "iss": "http://localhost:8081", "channel": CHANNEL, "exp": 9_999_999_999})
    signing_input = f"{header}.{payload}".encode()
    signature = base64.urlsafe_b64encode(
        hmac.new(public_pem, signing_input, hashlib.sha256).digest()
    ).rstrip(b"=").decode()

    forged = f"{header}.{payload}.{signature}"
    assert _post(client, {"Authorization": f"Bearer {forged}"}).status_code == 401


def test_expired_token_is_401(client, make_token):
    assert _post(client, {"Authorization": f"Bearer {make_token(ttl_seconds=-30)}"}).status_code == 401


def test_wrong_issuer_is_401(client, make_token):
    assert _post(client, {"Authorization": f"Bearer {make_token(iss='http://evil.example')}"}).status_code == 401


def test_token_without_channel_claim_is_403(client, make_token):
    """Authenticated, but carrying nothing that says which channel they may write to.

    403 and not 401: we know exactly who they are — they simply cannot do this. Episode 7
    drew that line in VideoController and it is the same line here.
    """
    response = _post(client, {"Authorization": f"Bearer {make_token(channel=None)}"})
    assert response.status_code == 403
    assert response.json()["detail"]["reason"] == "no_channel_claim"
