"""media-service — the first FastAPI service in the platform, and the first one whose job
is to stay OUT of the request it is serving.

Port 8083. The gateway proxies /api/uploads here for the control plane: create, presign,
status, complete, abort. The bytes of a video never arrive at this process, never pass
through the gateway, and are never buffered by anything we wrote — they go from the client
straight to object storage on :9000, carrying a signature this service minted.

See docs/patterns/chunked-uploads.md and docs/adr/0010-uploads-bypass-the-api.md.
"""

from __future__ import annotations

from contextlib import asynccontextmanager

from fastapi import FastAPI

from . import storage
from .config import settings
from .uploads import router as uploads_router


@asynccontextmanager
async def lifespan(_: FastAPI):
    # Creating the bucket here means `git clone` -> `docker compose up` -> run works with
    # no setup step. The alternative is a README instruction everybody skips.
    storage.ensure_bucket()
    print(f"media-service: bucket {settings.bucket!r} ready at {settings.minio_endpoint}")
    print(f"media-service: presigning against {settings.minio_public_endpoint} "
          f"({settings.presign_ttl_seconds}s TTL, {settings.part_size_bytes // (1024 * 1024)} MiB parts)")
    yield


app = FastAPI(
    title="XTriMTube media-service",
    version="0.11.0",
    description="Chunked uploads and presigned URLs (episode 11)",
    lifespan=lifespan,
)
app.include_router(uploads_router)


@app.get("/api/whoami")
def whoami() -> dict[str, object]:
    """Same self-description every service in this platform answers with."""
    return {
        "service": "media-service",
        "owns": ["uploads"],
        "storage": settings.bucket,
        "note": "mints permission to write; never carries the bytes",
    }
