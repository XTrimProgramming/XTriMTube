"""The upload control plane. Five endpoints, and not one byte of video passes through any
of them.

The client's side of the conversation:

    POST   /api/uploads                  "I have a 500MB file"      -> key, uploadId, part size
    POST   /api/uploads/{id}/urls        "URLs for parts 1..30"     -> 30 signed URLs, ONE call
    (the client PUTs each part straight to storage on :9000 — we never see this)
    GET    /api/uploads/{id}             "what did you actually get?"
    POST   /api/uploads/{id}/complete    "I think I'm done"         -> verified, then assembled
    DELETE /api/uploads/{id}             "never mind"

Three decisions run through all of it, and they are the episode:

**The key is ours, not theirs.** It is built from the `channel` claim in the token. A
client that could name its own key could write over another channel's video — episode 7's
"the channel comes from the token, never the body", now guarding storage instead of a row.

**Every call re-authorizes.** The client holds `key` and `uploadId` and hands them back
each time, because that is how the S3 API works. So every endpoint re-checks that the key
belongs to the caller's channel. Authenticating once and then trusting an identifier the
client supplies is exactly how horizontal privilege escalation happens.

**We ask storage, we do not ask the client.** Both `GET /{id}` and `complete` answer from
ListParts. A client saying "I finished" is a claim, not evidence — see ADR-0010.
"""

from __future__ import annotations

import math
import re
import uuid

from fastapi import APIRouter, Depends, HTTPException, status
from pydantic import BaseModel, Field

from . import storage
from .auth import Caller, require_caller
from .config import S3_MINIMUM_PART_SIZE, settings

router = APIRouter(prefix="/api/uploads", tags=["uploads"])

# Anything outside this is replaced. The filename is the one part of the key a caller
# influences, and it ends up in a URL path — so `../` and control characters go, and the
# length is capped so a 4KB filename cannot make an unusable key.
_UNSAFE = re.compile(r"[^A-Za-z0-9._-]+")


def safe_name(filename: str) -> str:
    cleaned = _UNSAFE.sub("-", filename.strip()).strip("-.")
    return (cleaned or "upload.bin")[:120]


def object_key(channel: str, filename: str) -> str:
    """`uploads/{channel}/{uuid}/{name}` — and the channel comes from the TOKEN.

    The uuid is what stops two uploads of `video.mp4` to the same channel colliding, and
    stops a caller guessing another upload's key by knowing the filename.
    """
    return f"uploads/{channel}/{uuid.uuid4()}/{safe_name(filename)}"


def authorize_key(key: str, caller: Caller) -> None:
    """The check that has to happen on EVERY call, not just the one that made the key."""
    if not key.startswith(f"uploads/{caller.channel}/"):
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail={
                "status": 403,
                "error": "Forbidden",
                "reason": "key_not_yours",
                "message": "That object key belongs to another channel.",
                "rejectedBy": "media-service",
            },
        )


class CreateUploadRequest(BaseModel):
    filename: str = Field(min_length=1)
    contentType: str = "application/octet-stream"
    sizeBytes: int = Field(gt=0)


class CreateUploadResponse(BaseModel):
    key: str
    uploadId: str
    partSizeBytes: int
    partCount: int


@router.post("", status_code=status.HTTP_201_CREATED, response_model=CreateUploadResponse)
def create_upload(body: CreateUploadRequest, caller: Caller = Depends(require_caller)):
    """Open an upload.

    Note what this endpoint does NOT accept: a key. If the request body carried one we
    would be letting the caller choose where their bytes land, and "where" includes
    another channel's prefix. Pydantic drops unknown fields, so a client sending `key`
    gets it silently ignored rather than honoured — which is the right failure.
    """
    key = object_key(caller.channel, body.filename)
    upload_id = storage.create_upload(key, body.contentType)
    return CreateUploadResponse(
        key=key,
        uploadId=upload_id,
        partSizeBytes=settings.part_size_bytes,
        partCount=math.ceil(body.sizeBytes / settings.part_size_bytes),
    )


class PresignRequest(BaseModel):
    key: str
    parts: list[int] = Field(min_length=1, max_length=10_000)


class PresignResponse(BaseModel):
    urls: dict[int, str]
    expiresInSeconds: int


@router.post("/{upload_id}/urls", response_model=PresignResponse)
def presign_parts(upload_id: str, body: PresignRequest, caller: Caller = Depends(require_caller)):
    """Every URL the client needs, in ONE request.

    The obvious design is a URL per part, and it is worse for a reason worth measuring
    rather than asserting. Against episode 10's default bucket (60, refilling 5/s), with
    the uploader parallelising its presign calls as a real one does:

        500MB  ->  33 calls  ->  0 refused
        1GB    ->  63 calls  ->  3 refused
        2GB    -> 123 calls  -> 59 refused

    Sequentially, even 63 calls pass — the client's own latency lets the bucket refill. So
    this is a failure that depends on file size AND concurrency, which is the worst kind:
    it works on every file you test with and breaks on the big one, at the end of a long
    upload, for a user who then has to start again.

    Batched, it is four control-plane calls whatever the file weighs.
    """
    authorize_key(body.key, caller)
    return PresignResponse(
        urls={n: storage.presign_part(body.key, upload_id, n) for n in body.parts},
        expiresInSeconds=settings.presign_ttl_seconds,
    )


class UploadStatus(BaseModel):
    key: str
    uploadId: str
    # Echoed so a RESUMING client needs nothing but the key and the upload id. Without it
    # the client has to remember the part size across a crash, or guess — and a wrong part
    # size means every byte lands at the wrong offset.
    partSizeBytes: int
    uploaded: list[int]
    missing: list[int]
    uploadedBytes: int


@router.get("/{upload_id}", response_model=UploadStatus)
def upload_status(
    upload_id: str, key: str, partCount: int = 0, caller: Caller = Depends(require_caller)
):
    """What storage actually has. This one endpoint is the entire resume feature.

    We did not build a parts table to answer it, because storage already keeps this and a
    second copy is the copy that goes stale. Resume is not a thing we implemented; it is a
    question we can ask.
    """
    authorize_key(key, caller)
    parts = _list_or_404(key, upload_id)
    uploaded = sorted(p["PartNumber"] for p in parts)
    return UploadStatus(
        key=key,
        uploadId=upload_id,
        partSizeBytes=settings.part_size_bytes,
        uploaded=uploaded,
        missing=[n for n in range(1, partCount + 1) if n not in set(uploaded)],
        uploadedBytes=sum(p["Size"] for p in parts),
    )


class CompleteRequest(BaseModel):
    key: str
    partCount: int = Field(gt=0)


class CompleteResponse(BaseModel):
    key: str
    sizeBytes: int
    etag: str


@router.post("/{upload_id}/complete", response_model=CompleteResponse)
def complete_upload(
    upload_id: str, body: CompleteRequest, caller: Caller = Depends(require_caller)
):
    """Finish the upload — after checking, not because we were told.

    This is the endpoint the whole episode is about. The naive version takes the client's
    word and calls CompleteMultipartUpload, which then either fails with a confusing S3
    error or, worse, succeeds on a partial file and stores a truncated video that looks
    fine in a listing.

    Once your service is off the data path it no longer *knows* what happened. It can only
    *ask*. So we ask, and a short upload is refused with the part numbers that are missing
    — which is also exactly what a resuming client needs to hear.
    """
    authorize_key(body.key, caller)
    parts = _list_or_404(body.key, upload_id)

    present = {p["PartNumber"] for p in parts}
    missing = [n for n in range(1, body.partCount + 1) if n not in present]
    if missing:
        raise HTTPException(
            status_code=status.HTTP_409_CONFLICT,
            detail={
                "status": 409,
                "error": "Conflict",
                "reason": "parts_missing",
                "message": f"Storage has {len(present)} of {body.partCount} parts.",
                "missing": missing[:50],
                "rejectedBy": "media-service",
            },
        )

    try:
        result = storage.complete_upload(body.key, upload_id, parts)
    except storage.ClientError as error:
        if error.response.get("Error", {}).get("Code") != "EntityTooSmall":
            raise
        # Every part is present and at least one of them is under S3's 5 MiB floor. The
        # bytes are already across the wire; S3 only checks at assembly time. Config stops
        # US choosing a bad part size, but a client that PUTs short parts gets here — and
        # it deserves a sentence it can act on rather than a 500.
        raise HTTPException(
            status_code=status.HTTP_409_CONFLICT,
            detail={
                "status": 409,
                "error": "Conflict",
                "reason": "part_too_small",
                "message": (
                    f"Every part except the last must be at least {S3_MINIMUM_PART_SIZE} bytes. "
                    "Storage only checks this at completion, so the upload has to be redone."
                ),
                "rejectedBy": "media-service",
            },
        ) from error

    return CompleteResponse(
        key=body.key,
        sizeBytes=storage.head_object(body.key)["ContentLength"],
        etag=result["ETag"].strip('"'),
    )


@router.delete("/{upload_id}", status_code=status.HTTP_204_NO_CONTENT)
def abort_upload(upload_id: str, key: str, caller: Caller = Depends(require_caller)):
    """Abandon it, and stop paying for the parts.

    Incomplete multipart uploads keep their parts and keep billing for them, and they do
    not show up in a bucket listing — so nobody notices. Giving clients a way to say "never
    mind" is the half of the lifecycle everyone forgets.
    """
    authorize_key(key, caller)
    _list_or_404(key, upload_id)
    storage.abort_upload(key, upload_id)


def _list_or_404(key: str, upload_id: str) -> list[dict]:
    """ListParts, turning "no such upload" into a 404 instead of a boto3 traceback."""
    try:
        return storage.list_parts(key, upload_id)
    except storage.ClientError as error:
        code = error.response.get("Error", {}).get("Code")
        if code in {"NoSuchUpload", "NoSuchKey", "404"}:
            raise HTTPException(
                status_code=status.HTTP_404_NOT_FOUND,
                detail={
                    "status": 404,
                    "error": "Not Found",
                    "reason": "no_such_upload",
                    "message": "No open upload with that id and key.",
                    "rejectedBy": "media-service",
                },
            ) from error
        raise
