"""Token verification — in Python this time, and for the same reason as everywhere else.

The gateway already checked this token before proxying the request here. This service
checks it again anyway, and that is not waste: ADR-0008 says the gateway is a layer and
never the security boundary. Anything that can reach the network can reach port 8083
directly, so a service that trusts a header from the edge is one misrouted request away
from being open.

The mechanism is identical to what episode 7 established and episode 9 reused — fetch the
public keys from identity-service's JWKS once, cache them, verify the signature locally.
No call to identity-service per request, no shared secret, no session store.
"""

from __future__ import annotations

from dataclasses import dataclass

import jwt
from fastapi import Depends, HTTPException, Request, status
from jwt import PyJWKClient

from .config import settings

# Caches the key set and refetches only on an unknown `kid`, which is what makes both
# offline verification and key rotation work. Same behaviour as jose's createRemoteJWKSet
# and Spring's NimbusJwtDecoder.
_jwks = PyJWKClient(settings.jwks_uri, cache_keys=True)


@dataclass(frozen=True)
class Caller:
    """Who is asking, according to a signature they cannot forge."""

    subject: str
    channel: str
    channel_name: str | None


def _reject(code: int, reason: str, message: str) -> HTTPException:
    # Same body shape the gateway returns, so a caller sees one error format across the
    # platform and `rejectedBy` says which hop actually refused.
    return HTTPException(
        status_code=code,
        detail={
            "status": code,
            "error": "Unauthorized" if code == status.HTTP_401_UNAUTHORIZED else "Forbidden",
            "reason": reason,
            "message": message,
            "rejectedBy": "media-service",
        },
    )


def require_caller(request: Request) -> Caller:
    """FastAPI dependency: the verified caller, or a 401/403 that says why."""
    header = request.headers.get("authorization")
    if not header or not header.startswith("Bearer "):
        raise _reject(
            status.HTTP_401_UNAUTHORIZED,
            "no_bearer_token",
            "This endpoint needs an Authorization: Bearer header.",
        )

    token = header[len("Bearer ") :]
    try:
        signing_key = _jwks.get_signing_key_from_jwt(token)
        claims = jwt.decode(
            token,
            signing_key.key,
            # RS256 only. Listing the algorithm is what stops `alg: none` and the
            # HS256-signed-with-the-public-key confusion — both are accepted by a verifier
            # that lets the token choose its own algorithm.
            algorithms=["RS256"],
            issuer=settings.issuer,
            options={"require": ["exp", "iss", "sub"]},
        )
    except Exception as error:  # noqa: BLE001 — every failure here is the same 401
        raise _reject(status.HTTP_401_UNAUTHORIZED, "invalid_token", str(error)) from error

    channel = claims.get("channel")
    if not channel:
        # Authenticated, but carrying nothing that says which channel they may write to.
        # That is a 403, not a 401: we know who they are, they just cannot do this.
        raise _reject(
            status.HTTP_403_FORBIDDEN,
            "no_channel_claim",
            "This token carries no channel claim, so it cannot start an upload.",
        )

    return Caller(subject=claims["sub"], channel=channel, channel_name=claims.get("channelName"))


CallerDep = Depends(require_caller)
