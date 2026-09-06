"""Every knob this service has, in one place.

Read from the environment with defaults that match `docker compose --profile core up`, so
a fresh checkout runs without a .env file. That is a deliberate teaching choice: config
that must be assembled before anything works is config that stops people at step one.
"""

from __future__ import annotations

import os
from dataclasses import dataclass

# S3 requires every part EXCEPT the last to be at least 5 MiB. This is not advice, it is
# enforced -- and it is enforced at CompleteMultipartUpload, not at upload time. Every part
# PUT returns 200, and then completing a 500MB upload fails with EntityTooSmall after all
# 500MB are already across the wire. See docs/patterns/chunked-uploads.md.
S3_MINIMUM_PART_SIZE = 5 * 1024 * 1024


@dataclass(frozen=True)
class Settings:
    """Resolved configuration. Built once, at import, and never mutated."""

    # Where THIS process reaches MinIO.
    minio_endpoint: str
    # Where the CLIENT reaches MinIO. A presigned URL is signed for a specific host, so if
    # these differ (media-service in a container, uploader on the host) signing against the
    # wrong one produces a URL that is either unreachable or fails the signature check.
    minio_public_endpoint: str
    minio_access_key: str
    minio_secret_key: str
    bucket: str

    part_size_bytes: int
    presign_ttl_seconds: int

    jwks_uri: str
    issuer: str

    def __post_init__(self) -> None:
        if self.part_size_bytes < S3_MINIMUM_PART_SIZE:
            # Fail at startup rather than at CompleteMultipartUpload, which is the far end
            # of a 500MB upload. The whole reason this check exists is that S3's own error
            # arrives too late to be useful.
            raise ValueError(
                f"PART_SIZE_BYTES is {self.part_size_bytes}, below S3's {S3_MINIMUM_PART_SIZE} "
                "minimum for every part but the last. Uploads would PUT fine and then fail "
                "at completion with EntityTooSmall."
            )


def _int(name: str, default: int) -> int:
    raw = os.environ.get(name)
    return default if raw is None or raw == "" else int(raw)


settings = Settings(
    minio_endpoint=os.environ.get("MINIO_ENDPOINT", "http://localhost:9000"),
    minio_public_endpoint=os.environ.get(
        "MINIO_PUBLIC_ENDPOINT", os.environ.get("MINIO_ENDPOINT", "http://localhost:9000")
    ),
    minio_access_key=os.environ.get("MINIO_ACCESS_KEY", "xtrimtube"),
    minio_secret_key=os.environ.get("MINIO_SECRET_KEY", "xtrimtube"),
    bucket=os.environ.get("MEDIA_BUCKET", "xtrimtube-media"),
    part_size_bytes=_int("PART_SIZE_BYTES", 16 * 1024 * 1024),
    presign_ttl_seconds=_int("PRESIGN_TTL_SECONDS", 900),
    jwks_uri=os.environ.get("IDENTITY_JWKS_URI", "http://localhost:8081/.well-known/jwks.json"),
    issuer=os.environ.get("JWT_ISSUER", "http://localhost:8081"),
)
